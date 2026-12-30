package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.UltimasPiezas.Escaso;
import com.cremerias.puntoventa.sync.MercanciaApartada.Estado;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MercanciaApartadaTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<Escaso> UNA = List.of(new Escaso("p1", "Leche", Unidad.PZA, BigDecimal.ONE, BigDecimal.ONE,
            new BigDecimal("-2")));

    private interface Contesta {
        String a(ObjectNode p) throws IOException, ErrorNube;
    }

    private static Nube nube(Contesta contesta) {
        return new Nube() {
            @Override
            public JsonNode rpc(String funcion, ObjectNode p) throws IOException, ErrorNube {
                return JSON.readTree(contesta.a(p));
            }

            @Override
            public ArrayNode consultar(String consulta) {
                return JSON.createArrayNode();
            }
        };
    }

    private static MercanciaApartada.Resultado apartar(Contesta contesta) {
        return MercanciaApartada.apartar(nube(contesta), "caja", "tienda", "venta", UNA, 300);
    }

    @Test
    void loQueContestaLaNube() {
        var bien = apartar(p -> {
            assertEquals(-2, p.path("p_lineas").get(0).path("por_subir").asInt());
            return "{\"apartado\":true,\"faltan\":[],\"sin_senal\":[]}";
        });
        assertEquals(Estado.APARTADA, bien.estado());
        var no = apartar(p -> "{\"apartado\":false,\"faltan\":[{\"producto\":\"p1\",\"hay\":0,\"otra\":\"Caja 2\"}],\"sin_senal\":[]}");
        assertEquals(Estado.NO_ALCANZA, no.estado());
        assertEquals("Caja 2", no.faltan().getFirst().otraCaja());
        var senal = apartar(p -> "{\"apartado\":true,\"faltan\":[],\"sin_senal\":[\"Caja 2\"]}");
        assertEquals(Estado.SIN_COMPROBAR, senal.estado());
    }

    @Test
    void siNoSePuedeRevisarSePreguntaYNuncaSeEsperaDeMas() {
        assertEquals(Estado.SIN_COMPROBAR, apartar(p -> { throw new IOException("sin red"); }).estado());
        assertEquals(Estado.SIN_COMPROBAR, apartar(p -> { throw new ErrorNube(500, "falla"); }).estado());
        long inicio = System.nanoTime();
        assertEquals(Estado.SIN_COMPROBAR, apartar(p -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "{}";
        }).estado());
        assertTrue(System.nanoTime() - inicio < 3_000_000_000L);
    }

    @Test
    void sinNubeOConLaNubeSinActualizarSeCobraComoSiempre() {
        assertEquals(Estado.NO_APLICA, MercanciaApartada.apartar(null, "caja", "tienda", "venta", UNA).estado());
        assertEquals(Estado.NO_APLICA, apartar(p -> { throw new ErrorNube(404, "no existe"); }).estado());
    }
}
