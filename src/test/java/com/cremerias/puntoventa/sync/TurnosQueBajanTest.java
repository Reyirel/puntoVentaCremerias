package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Una caja hizo su corte y volvió a abrir entre dos vueltas: el turno nuevo cabe aunque venga antes que el cierre del otro. */
class TurnosQueBajanTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path carpeta;

    private static ObjectNode turno(String id, String estado, String abierto, String sincronizado) {
        ObjectNode t = JSON.createObjectNode().put("id", id).put("dispositivo_id", "d").put("sucursal_id", "s")
                .put("usuario_id", "u").put("abierto_en", abierto).put("fondo_inicial_centavos", 0).put("estado", estado);
        if (estado.equals("CERRADO")) {
            t.put("cerrado_en", "2026-12-31T20:00:00.000Z").put("efectivo_esperado_centavos", 0)
                    .put("efectivo_contado_centavos", 0).put("cerrado_por", "u");
        }
        return t.put("sincronizado_en", sincronizado);
    }

    @Test
    void elTurnoNuevoNoSeQuedaEsperando() throws Exception {
        Database db = new Database(carpeta.resolve("caja.db"));
        new Migraciones(db).aplicar();
        db.enTransaccion(c -> {
            var s = c.createStatement();
            s.executeUpdate("INSERT INTO sucursales (id, codigo, nombre, creado_en, actualizado_en) VALUES ('s', 'S', 'Centro', 'x', 'x')");
            s.executeUpdate("INSERT INTO dispositivo (id, nombre, sucursal_id, creado_en) VALUES ('d', 'Caja 1', 's', 'x')");
            s.executeUpdate("INSERT INTO usuarios (id, sucursal_id, nombre_completo, usuario, password_hash, rol,"
                    + " creado_en, actualizado_en) VALUES ('u', 's', 'Ana', 'ana', 'x', 'CAJERO', 'x', 'x')");
            return null;
        });
        ArrayNode[] pagina = {JSON.createArrayNode().add(turno("viejo", "ABIERTO", "2026-12-31T14:00:00.000Z", "2026-12-31T14:00:01+00:00"))};
        Nube nube = new Nube() {
            @Override
            public JsonNode rpc(String funcion, ObjectNode parametros) {
                return JSON.createObjectNode().set("turnos_caja", pagina[0]);
            }

            @Override
            public ArrayNode consultar(String consulta) {
                return JSON.createArrayNode();
            }
        };
        Bajada bajada = new Bajada(db);
        bajada.bajar(nube);
        pagina[0] = JSON.createArrayNode()
                .add(turno("nuevo", "ABIERTO", "2026-12-31T20:05:00.000Z", "2026-12-31T20:05:01+00:00"))
                .add(turno("viejo", "CERRADO", "2026-12-31T14:00:00.000Z", "2026-12-31T20:05:02+00:00"));
        bajada.bajar(nube);
        String estados = db.con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT (SELECT group_concat(id || ' ' || estado, ', ') FROM"
                    + " (SELECT * FROM turnos_caja ORDER BY id)) || ' / ' || (SELECT COUNT(*) FROM bajada_en_espera)")) {
                rs.next();
                return rs.getString(1);
            }
        });
        assertEquals("nuevo ABIERTO, viejo CERRADO / 0", estados);
    }
}
