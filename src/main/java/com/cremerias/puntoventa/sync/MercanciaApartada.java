package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.service.UltimasPiezas;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Aparta en la nube lo poco que queda mientras se cobra, para que otra caja de la tienda no venda lo mismo. Nunca
 * impide cobrar: si no se puede revisar, se le pregunta a la persona, que tiene la mercancía enfrente.
 */
public final class MercanciaApartada {

    private static final Logger log = LoggerFactory.getLogger(MercanciaApartada.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    /** El cliente está esperando: con internet lento mejor se pregunta. */
    static final long ESPERA_MS = 3_000;

    public enum Estado {
        /** Quedó a nombre de esta caja. */
        APARTADA,
        /** Otra caja la vendió o la está cobrando. */
        NO_ALCANZA,
        /** Sin internet, la nube tardó, u otra caja con turno abierto lleva rato sin señal. */
        SIN_COMPROBAR,
        /** Caja sin nube, o la nube todavía no sabe apartar: se cobra como siempre. */
        NO_APLICA
    }

    /** @param hay lo que dice la nube que queda libre */
    public record Falta(String productoId, BigDecimal hay, String otraCaja) {
    }

    public record Resultado(Estado estado, List<Falta> faltan, List<String> sinSenal) {

        static Resultado de(Estado estado) {
            return new Resultado(estado, List.of(), List.of());
        }
    }

    private MercanciaApartada() {
    }

    /** No usar desde el hilo de la interfaz. */
    public static Resultado apartar(Nube nube, String dispositivoId, String sucursalId, String ventaId,
                                    List<UltimasPiezas.Escaso> escasos) {
        return apartar(nube, dispositivoId, sucursalId, ventaId, escasos, ESPERA_MS);
    }

    static Resultado apartar(Nube nube, String dispositivoId, String sucursalId, String ventaId,
                             List<UltimasPiezas.Escaso> escasos, long esperaMs) {
        if (nube == null || escasos.isEmpty()) {
            return Resultado.de(Estado.NO_APLICA);
        }
        ArrayNode lineas = JSON.createArrayNode();
        for (UltimasPiezas.Escaso e : escasos) {
            lineas.addObject().put("producto", e.productoId()).put("cantidad", e.pide()).put("por_subir", e.porSubir());
        }
        ObjectNode p = JSON.createObjectNode();
        p.put("p_venta", ventaId);
        p.put("p_sucursal", sucursalId);
        p.put("p_dispositivo", dispositivoId);
        p.set("p_lineas", lineas);
        CompletableFuture<Resultado> respuesta = CompletableFuture.supplyAsync(() -> preguntar(nube, p),
                r -> Thread.ofVirtual().start(r));
        try {
            return respuesta.get(esperaMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return Resultado.de(Estado.SIN_COMPROBAR);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Resultado.de(Estado.SIN_COMPROBAR);
        } catch (java.util.concurrent.ExecutionException e) {
            log.warn("No se pudo revisar lo último que queda", e.getCause());
            return Resultado.de(Estado.SIN_COMPROBAR);
        }
    }

    private static Resultado preguntar(Nube nube, ObjectNode p) {
        try {
            JsonNode r = nube.rpc("apartar_mercancia", p);
            if (r == null || !r.has("apartado")) {
                return Resultado.de(Estado.SIN_COMPROBAR);
            }
            List<Falta> faltan = new ArrayList<>();
            r.path("faltan").forEach(f -> faltan.add(new Falta(f.path("producto").asText(), f.path("hay").decimalValue(),
                    f.path("otra").asText(null))));
            List<String> sinSenal = new ArrayList<>();
            r.path("sin_senal").forEach(n -> sinSenal.add(n.asText()));
            return new Resultado(!r.path("apartado").asBoolean() ? Estado.NO_ALCANZA
                    : sinSenal.isEmpty() ? Estado.APARTADA : Estado.SIN_COMPROBAR, faltan, sinSenal);
        } catch (IOException e) {
            return Resultado.de(Estado.SIN_COMPROBAR);
        } catch (ErrorNube e) {
            // 404: la nube todavía no tiene la función. Se sigue como antes, sin preguntar en cada venta.
            if (e.estado() != 404) {
                log.warn("La nube no pudo apartar la mercancía: {}", e.getMessage());
            }
            return Resultado.de(e.estado() == 404 ? Estado.NO_APLICA : Estado.SIN_COMPROBAR);
        }
    }

    /** No se cobró. Si falla no importa: la nube lo olvida sola en unos minutos. */
    public static void soltar(Nube nube, String dispositivoId, String ventaId) {
        if (nube == null) {
            return;
        }
        try {
            nube.rpc("soltar_mercancia", JSON.createObjectNode().put("p_venta", ventaId).put("p_dispositivo", dispositivoId));
        } catch (IOException | ErrorNube e) {
            log.info("Lo apartado para {} se suelta solo: {}", ventaId, e.getMessage());
        }
    }
}
