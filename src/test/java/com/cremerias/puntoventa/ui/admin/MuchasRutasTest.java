package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.sync.Nube;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La nube entrega hasta mil renglones por consulta: con muchas rutas hay que pedir el resto. */
class MuchasRutasTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final class NubeGrande implements Nube {
        final List<String> consultas = new ArrayList<>();
        final int jornadas;

        NubeGrande(int jornadas) {
            this.jornadas = jornadas;
        }

        @Override
        public JsonNode rpc(String funcion, ObjectNode p) {
            return null;
        }

        @Override
        public ArrayNode consultar(String consulta) {
            consultas.add(consulta);
            ArrayNode filas = JSON.createArrayNode();
            if (consulta.startsWith("vehiculos")) {
                filas.addObject().put("id", "v1").put("activo", true).putArray("chequeos").addObject()
                        .put("fecha", "2026-10-01T14:00:00+00:00").put("resultado", "BIEN");
                filas.addObject().put("id", "v2").put("activo", true).putArray("chequeos");
                return filas;
            }
            int desde = Integer.parseInt(consulta.replaceAll(".*&offset=(\\d+).*", "$1"));
            for (int i = desde; i < Math.min(jornadas, desde + 1000); i++) {
                filas.addObject().put("jornada_id", "j" + i).put("sucursal_id", "s").put("ruta", "Ruta")
                        .put("salida", "2026-12-01T14:00:00+00:00").put("estado", "CERRADA");
            }
            return filas;
        }
    }

    private static List<RutasDatos.Jornada> pedir(NubeGrande nube) throws Exception {
        return RutasDatos.jornadas(nube, Instant.parse("2026-10-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"), null);
    }

    @Test
    void seTraenTodasLasJornadasDelPeriodo() throws Exception {
        NubeGrande nube = new NubeGrande(2350);
        assertEquals(2350, pedir(nube).stream().map(RutasDatos.Jornada::id).distinct().count());
        assertEquals(3, nube.consultas.size());
        assertEquals(1000, pedir(new NubeGrande(1000)).size());
        assertTrue(pedir(new NubeGrande(0)).isEmpty());
    }

    @Test
    void cadaCamionTraeSuUltimoChequeoAunqueSeaViejo() throws Exception {
        var camiones = RutasDatos.vehiculos(new NubeGrande(0));
        assertEquals("BIEN", camiones.get(0).ultimoResultado());
        assertNull(camiones.get(1).ultimoResultado());
    }
}
