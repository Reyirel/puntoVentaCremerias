package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.util.VersionApp;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EstadoCajasTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Nube falsa: guarda lo que avisa cada caja y responde estado_cajas con filas fijas. */
    private static final class NubeFalsa implements Nube {
        final List<ObjectNode> avisos = new ArrayList<>();
        ArrayNode filas = JSON.createArrayNode();

        @Override
        public JsonNode rpc(String funcion, ObjectNode p) {
            if (funcion.equals("reportar_estado_caja")) {
                avisos.add(p);
                return null;
            }
            return filas;
        }

        @Override
        public ArrayNode consultar(String consulta) {
            return JSON.createArrayNode();
        }
    }

    private static ObjectNode fila(String nombre, String contacto, int pendientes, int rechazados, String version) {
        ObjectNode f = JSON.createObjectNode()
                .put("dispositivo_id", nombre.toLowerCase().replace(' ', '-'))
                .put("nombre", nombre)
                .put("sucursal", "Cremería Centro")
                .put("activo", true)
                .put("pendientes", pendientes)
                .put("rechazados", rechazados)
                .put("ahora", "2026-12-23T12:00:00.123456+00:00");
        if (contacto == null) {
            f.putNull("ultimo_contacto");
        } else {
            f.put("ultimo_contacto", contacto);
        }
        if (version != null) {
            f.put("version", version);
        }
        return f;
    }

    @Test
    void cadaCajaAvisaSusPendientesRechazadosYVersion() throws Exception {
        NubeFalsa nube = new NubeFalsa();
        EstadoCajas.reportar(nube, 7, 1, "1.2.0");
        assertEquals(1, nube.avisos.size());
        assertEquals(7, nube.avisos.getFirst().path("p_pendientes").asInt());
        assertEquals(1, nube.avisos.getFirst().path("p_rechazados").asInt());
        assertEquals("1.2.0", nube.avisos.getFirst().path("p_version").asText());
    }

    @Test
    void antesDeGuardarUnConteoSeSabeQueCajasDeEsaTiendaPuedenTenerVentasSinSubir() throws Exception {
        NubeFalsa nube = new NubeFalsa();
        String ahorita = "2026-12-23T11:59:30+00:00";
        String hace2Horas = "2026-12-23T10:00:00+00:00";
        nube.filas.add(fila("Mia", hace2Horas, 90, 0, null).put("sucursal_id", "centro"));
        nube.filas.add(fila("Al dia", ahorita, 6, 0, null).put("sucursal_id", "centro").put("turno_de", "Ana"));
        nube.filas.add(fila("Atrasada", ahorita, 300, 0, null).put("sucursal_id", "centro"));
        nube.filas.add(fila("Sin internet vendiendo", hace2Horas, 0, 0, null).put("sucursal_id", "centro").put("turno_de", "Luz"));
        nube.filas.add(fila("Apagada con corte", hace2Horas, 0, 0, null).put("sucursal_id", "centro"));
        nube.filas.add(fila("Otra tienda", hace2Horas, 50, 0, null).put("sucursal_id", "norte"));
        nube.filas.add(fila("Baja", hace2Horas, 50, 0, null).put("sucursal_id", "centro").put("activo", false));
        assertEquals(List.of("Atrasada", "Sin internet vendiendo"), EstadoCajas.conVentasSinSubir(
                EstadoCajas.consultar(nube), "centro", "mia").stream().map(EstadoCajas.Caja::nombre).toList());
    }

    @Test
    void laConexionSeCalculaConLaHoraDelServidor() throws Exception {
        NubeFalsa nube = new NubeFalsa();
        nube.filas.add(fila("Caja 1", "2026-12-23T11:59:00+00:00", 0, 0, "1.0.0"));
        nube.filas.add(fila("Caja 2", "2026-12-23T11:30:00+00:00", 4, 0, "1.0.0"));
        nube.filas.add(fila("Caja 3", "2026-12-21T09:00:00+00:00", 12, 2, "0.9.0"));
        nube.filas.add(fila("Caja 4", null, 0, 0, null));
        ObjectNode apagada = fila("Caja 5", "2026-12-23T11:59:30+00:00", 0, 0, "1.0.0");
        apagada.put("activo", false);
        nube.filas.add(apagada);

        List<EstadoCajas.Caja> cajas = EstadoCajas.consultar(nube);

        assertEquals(5, cajas.size());
        assertEquals(EstadoCajas.Conexion.EN_LINEA, cajas.get(0).conexion());
        assertEquals(EstadoCajas.Conexion.RECIENTE, cajas.get(1).conexion());
        assertEquals(EstadoCajas.Conexion.DESCONECTADA, cajas.get(2).conexion());
        assertEquals(2, cajas.get(2).rechazados());
        assertEquals(EstadoCajas.Conexion.NUNCA, cajas.get(3).conexion());
        assertNull(cajas.get(3).version());
        assertEquals(EstadoCajas.Conexion.DESHABILITADA, cajas.get(4).conexion());
        assertEquals(30, cajas.get(1).sinAviso().toMinutes());
    }

    @Test
    void lasVersionesSeComparanNumeroPorNumero() {
        assertTrue(VersionApp.comparar("1.2.10", "1.2.9") > 0, "10 es más nuevo que 9");
        assertTrue(VersionApp.comparar("1.0", "1.0.1") < 0);
        assertEquals(0, VersionApp.comparar("1.0", "1.0.0"));
        assertTrue(VersionApp.comparar("1.0.1-SNAPSHOT", "1.0.1") < 0, "la de prueba es más vieja que la final");
        assertTrue(VersionApp.comparar("desconocida", "0.1.0") < 0, "una versión rara nunca gana");
        assertFalse(VersionApp.esValida("desconocida"));
        assertTrue(VersionApp.esValida("1.0.1-SNAPSHOT"));
        assertFalse(VersionApp.actual().isBlank());
        assertNotEquals("desconocida", VersionApp.actual(), "la versión sale del pom");
    }
}
