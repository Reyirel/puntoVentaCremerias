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
            if (funcion.equals("soltar_documentos")) {
                p.path("p_claves").forEach(k -> duenos.remove(Apartados.RECEPCION_SURTIDO + "|" + k.asText(),
                        p.path("p_dispositivo").asText()));
                return JSON.valueToTree(1);
            }
            String llave = p.path("p_tipo").asText() + "|" + p.path("p_clave").asText();
            String caja = p.path("p_dispositivo").asText();
            boolean nuevo = !duenos.containsKey(llave);
            String dueno = duenos.computeIfAbsent(llave, k -> caja);
            return JSON.createObjectNode().put("nuevo", nuevo).put("mio", dueno.equals(caja)).put("nombre", nombres.get(dueno));
        }

        @Override
        public ArrayNode consultar(String consulta) {
            return JSON.createArrayNode();
        }
    }

    @Test
    void siUnoYaLoTieneOtraSueltaLosQueAlcanzoAApartar() {
        NubeConApartados nube = new NubeConApartados();
        Apartados.apartarTodos(nube, "caja-1", java.util.List.of("pedido:b"));
        Apartados.apartarTodos(nube, "caja-2", java.util.List.of("pedido:0"));
        var r = Apartados.apartarTodos(nube, "caja-2", java.util.List.of("pedido:0", "pedido:a", "pedido:b", "pedido:c"));
        assertEquals("Matriz · Caja 1", r.otraCaja());
        assertTrue(Apartados.apartarTodos(nube, "caja-1", java.util.List.of("pedido:a", "pedido:b", "pedido:c")).puedeRegistrar());
        assertFalse(Apartados.apartarTodos(nube, "caja-1", java.util.List.of("pedido:0")).puedeRegistrar(),
                "el que ya era suyo de antes no se suelta");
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
    void siDosQuierenLosMismosPedidosUnaSeQuedaConTodos() {
        NubeConApartados nube = new NubeConApartados();
        String a = Apartados.pedido("a");
        String b = Apartados.pedido("b");
        String c = Apartados.pedido("c");
        assertTrue(Apartados.apartarTodos(nube, "caja-1", java.util.List.of(b, a)).puedeRegistrar());
        // Llega en otro orden y con uno más: no se queda con ninguno a medias.
        var otra = Apartados.apartarTodos(nube, "caja-2", java.util.List.of(c, b, a));
        assertEquals(Apartados.Apartado.Estado.DE_OTRA_CAJA, otra.estado());
        assertEquals("Matriz · Caja 1", otra.otraCaja());
        assertEquals(java.util.Set.of("caja-1"), java.util.Set.copyOf(nube.duenos.values()));
        assertTrue(Apartados.apartarTodos(nube, "caja-1", java.util.List.of(a, b, c)).puedeRegistrar()); // reintento
        // Un pedido, una diferencia y la recepción de un surtido con el mismo número no se estorban.
        assertTrue(Apartados.apartarTodos(nube, "caja-2", java.util.List.of("a", Apartados.diferencia("a"),
                Apartados.deMas("a"))).puedeRegistrar());
        nube.sinInternet = true;
        assertEquals(Apartados.Apartado.Estado.SIN_COMPROBAR,
                Apartados.apartarTodos(nube, "caja-1", java.util.List.of(a)).estado());
        assertTrue(Apartados.apartarTodos(null, "caja-1", java.util.List.of(a)).puedeRegistrar());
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
