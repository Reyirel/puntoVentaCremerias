package com.cremerias.puntoventa.sync;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Si el internet se corta a media respuesta, la caja lo deja y lo vuelve a intentar; no se queda esperando. */
class PeticionesTest {

    @Test
    void unaRespuestaAMediasNoDejaEsperandoParaSiempre() throws Exception {
        // Un servidor mínimo: contesta «/media» con media respuesta y se queda callado, y lo demás completo.
        ServerSocket nube = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        List<Socket> abiertos = new CopyOnWriteArrayList<>();
        Thread.ofVirtual().start(() -> {
            while (!nube.isClosed()) {
                try {
                    Socket s = nube.accept();
                    abiertos.add(s);
                    Thread.ofVirtual().start(() -> contestar(s));
                } catch (IOException e) {
                    return;
                }
            }
        });
        try (HttpClient http = HttpClient.newHttpClient()) {
            String url = "http://127.0.0.1:" + nube.getLocalPort();
            HttpRequest media = HttpRequest.newBuilder(URI.create(url + "/media")).timeout(Duration.ofSeconds(1)).build();
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThrows(HttpTimeoutException.class,
                    () -> Peticiones.enviar(http, media, Duration.ofMillis(1500))));
            // Y la siguiente petición sale normal.
            assertEquals("[]", Peticiones.enviar(http, HttpRequest.newBuilder(URI.create(url + "/bien")).build()).body());
        } finally {
            nube.close();
            for (Socket s : abiertos) {
                s.close();
            }
        }
        assertThrows(IOException.class, () -> Peticiones.enviar(HttpClient.newHttpClient(),
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:1/")).build()));
    }

    private static void contestar(Socket s) {
        try {
            BufferedReader entrada = new BufferedReader(new InputStreamReader(s.getInputStream()));
            String pide = entrada.readLine();
            for (String l = pide; l != null && !l.isEmpty(); l = entrada.readLine()) {
                // Se leen los encabezados completos antes de contestar.
            }
            boolean aMedias = pide != null && pide.contains("/media");
            s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + (aMedias ? 100 : 2)
                    + "\r\nConnection: close\r\n\r\n" + (aMedias ? "[1," : "[]")).getBytes());
            s.getOutputStream().flush();
        } catch (IOException e) {
            // El cliente cerró: es lo que se espera al cancelar.
        }
    }
}
