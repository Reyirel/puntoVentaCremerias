package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Un cambio que la nube terminó de guardar tarde (con una hora un poco anterior a lo último que ya bajó) llega
 * igual, aunque el reloj de la computadora ande adelantado.
 */
class RelojAdelantadoTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path carpeta;

    @ParameterizedTest
    @ValueSource(ints = {0, 3, 60})
    void loQueTerminoTardeTambienLlega(int minutos) throws Exception {
        Database db = new Database(carpeta.resolve("caja.db"));
        new Migraciones(db).aplicar();
        OffsetDateTime horaDeLaNube = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(minutos);
        Nube nube = new Nube() {
            @Override
            public Duration desfaseReloj() {
                // Unos minutos no se avisan ni se corrigen; una hora sí.
                return minutos < 5 ? Duration.ZERO : Duration.ofMinutes(minutos);
            }

            @Override
            public JsonNode rpc(String funcion, ObjectNode parametros) {
                ObjectNode respuesta = JSON.createObjectNode();
                ArrayNode filas = respuesta.putArray("categorias");
                String desde = parametros.path("p_cursores").path("categorias").path("desde").asText("");
                if (desde.isEmpty()) {
                    filas.addObject().put("id", "11111111-1111-4111-8111-111111111111").put("nombre", "Llegó primero")
                            .put("sincronizado_en", horaDeLaNube.toString());
                } else if (OffsetDateTime.parse(desde).isBefore(horaDeLaNube.minusSeconds(3))) {
                    filas.addObject().put("id", "22222222-2222-4222-8222-222222222222").put("nombre", "Terminó tarde")
                            .put("sincronizado_en", horaDeLaNube.minusSeconds(3).toString());
                }
                return respuesta;
            }

            @Override
            public ArrayNode consultar(String consulta) {
                return JSON.createArrayNode();
            }
        };
        Bajada bajada = new Bajada(db);
        bajada.bajar(nube);
        bajada.bajar(nube);
        int hay = db.con(c -> {
            try (var ps = c.prepareStatement("SELECT COUNT(*) FROM categorias WHERE nombre IN ('Llegó primero', 'Terminó tarde')");
                 var rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        });
        assertEquals(2, hay);
    }
}
