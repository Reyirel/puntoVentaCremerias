package com.cremerias.puntoventa.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApartadosTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Nube falsa que se comporta como apartar_documento: la primera caja se queda con el documento. */
    private static final class NubeConApartados implements Nube {
        final Map<String, String> duenos = new HashMap<>();
        final Map<String, String> nombres = Map.of("caja-1", "Matriz · Caja 1", "caja-2", "Matriz · Caja 2");
        boolean sinInternet;

        @Override
        public JsonNode rpc(String funcion, ObjectNode p) throws IOException {
            if (sinInternet) {
                throw new IOException("sin red");
            }
            String llave = p.path("p_tipo").asText() + "|" + p.path("p_clave").asText();
            String caja = p.path("p_dispositivo").asText();
            String dueno = duenos.computeIfAbsent(llave, k -> caja);
            return JSON.createObjectNode().put("mio", dueno.equals(caja)).put("nombre", nombres.get(dueno));
        }

        @Override
        public ArrayNode consultar(String consulta) {
            return JSON.createArrayNode();
        }
    }

    @Test
    void soloUnaComputadoraDeLaSucursalRecibeElSurtido() {
        NubeConApartados nube = new NubeConApartados();
        var primera = Apartados.apartar(nube, "caja-1", Apartados.RECEPCION_SURTIDO, "surtido-1");
        assertTrue(primera.puedeRegistrar());
        // La misma caja lo vuelve a pedir (reintento): sigue siendo suyo.
        assertTrue(Apartados.apartar(nube, "caja-1", Apartados.RECEPCION_SURTIDO, "surtido-1").puedeRegistrar());

        var segunda = Apartados.apartar(nube, "caja-2", Apartados.RECEPCION_SURTIDO, "surtido-1");
        assertFalse(segunda.puedeRegistrar());
        assertEquals(Apartados.Apartado.Estado.DE_OTRA_CAJA, segunda.estado());
        assertEquals("Matriz · Caja 1", segunda.otraCaja());
        // Otro surtido sí lo puede recibir la segunda.
        assertTrue(Apartados.apartar(nube, "caja-2", Apartados.RECEPCION_SURTIDO, "surtido-2").puedeRegistrar());
    }

    @Test
    void sinInternetNoSeComprueba() {
        NubeConApartados nube = new NubeConApartados();
        nube.sinInternet = true;
        assertEquals(Apartados.Apartado.Estado.SIN_COMPROBAR,
                Apartados.apartar(nube, "caja-1", Apartados.RECEPCION_SURTIDO, "surtido-1").estado());
        assertTrue(Apartados.apartar(null, "caja-1", Apartados.RECEPCION_SURTIDO, "surtido-1").puedeRegistrar());
    }
}
