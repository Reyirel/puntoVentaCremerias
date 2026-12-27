package com.cremerias.puntoventa.sync;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Manda una petición con un límite para la respuesta completa. El tiempo de espera de {@link HttpRequest} solo cuenta
 * hasta que empieza a llegar: si el internet se cortaba a media respuesta, la caja se quedaba esperando para siempre
 * y no volvía a sincronizar hasta cerrar el programa.
 */
final class Peticiones {

    /** Lo que se le da de más para terminar de bajar, con internet lento. */
    private static final Duration PARA_BAJAR = Duration.ofMinutes(2);

    private Peticiones() {
    }

    static HttpResponse<String> enviar(HttpClient http, HttpRequest peticion) throws IOException {
        return enviar(http, peticion, peticion.timeout().orElse(Duration.ofSeconds(60)).plus(PARA_BAJAR));
    }

    static HttpResponse<String> enviar(HttpClient http, HttpRequest peticion, Duration limite) throws IOException {
        CompletableFuture<HttpResponse<String>> respuesta =
                http.sendAsync(peticion, HttpResponse.BodyHandlers.ofString());
        try {
            return respuesta.get(limite.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            respuesta.cancel(true);
            throw new HttpTimeoutException("La nube tardó demasiado en responder");
        } catch (InterruptedException e) {
            respuesta.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException("Conexión con la nube interrumpida", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException causa) {
                throw causa;
            }
            throw new IOException("No se pudo hablar con la nube", e.getCause());
        }
    }
}
