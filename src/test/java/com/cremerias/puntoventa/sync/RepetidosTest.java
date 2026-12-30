package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.repository.SyncOutboxRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo mismo dado de alta aquí y en la nube, con identificadores distintos. */
class RepetidosTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String T = "2026-12-26T00:00:00.000Z";

    @TempDir
    Path carpeta;
    private Database db;
    private final NubeEstricta nube = new NubeEstricta();
    private final SyncOutboxRepository outbox = new SyncOutboxRepository();

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("caja.db"));
        new Migraciones(db).aplicar();
        sql("INSERT INTO sucursales (id, codigo, nombre, activo, es_almacen, creado_en, actualizado_en)"
                + " VALUES ('alm', 'ALM', 'Almacén', 1, 1, '" + T + "', '" + T + "')");
        sql("DELETE FROM sync_outbox");
        nube.poner("sucursales", "alm", "codigo", "ALM", "nombre", "Almacén");
        usuario("u-aqui", "hjared", "Hazel Almaraz");
        sql("INSERT INTO categorias (id, nombre, activo, creado_en, actualizado_en) VALUES ('c-aqui', 'Papeleria', 1, '"
                + T + "', '" + T + "')");
        producto("p-aqui", "LA_001", "Lapicero");
        producto("clips", "CL_001", "Clips");
        presentacion("caja-aqui", "p-aqui", "Caja", 20);
        sql("INSERT INTO bitacora_accesos (id, usuario_id, usuario_texto, exitoso, fecha)"
                + " VALUES ('b1', 'u-aqui', 'hjared', 1, '" + T + "')");
        sql("INSERT INTO config_local (clave, valor) VALUES ('ui.tutorial_visto.u-aqui', '1')");
        nube.poner("categorias", "c-nube", "nombre", "papeleria", "activo", true);
    }

    @Test
    void loRepetidoSeUneConElDeLaNubeYTodoLoDemasSube() throws Exception {
        nube.poner("usuarios", "u-nube", "usuario", "hjared", "nombre_completo", "Hazel Almaraz", "rol", "ADMINISTRADOR",
                "activo", true, "sucursal_id", "alm");
        nube.poner("productos", "p-nube", "clave", "LA_001", "nombre", "Lapicero", "unidad", "PZA", "categoria_id", "c-nube", "activo", true);
        nube.poner("presentaciones", "caja-nube", "producto_id", "p-nube", "nombre", "Caja", "factor", 20, "tipo", "UNIDAD",
                "activo", true);

        for (int i = 0; i < 5; i++) {
            vuelta();
        }

        assertEquals(0, (int) db.con(outbox::contarPendientes));
        assertEquals("u-nube", uno("SELECT id FROM usuarios WHERE usuario = 'hjared'"));
        assertEquals("u-nube", nube.tablas.get("bitacora_accesos").get("b1").path("usuario_id").asText());
        assertEquals("p-nube", uno("SELECT id FROM productos WHERE clave = 'LA_001'"));
        assertEquals("caja-nube", uno("SELECT group_concat(id) FROM presentaciones WHERE producto_id = 'p-nube'"));
        assertEquals("c-nube", nube.tablas.get("productos").get("clips").path("categoria_id").asText());
        assertEquals("1", uno("SELECT valor FROM config_local WHERE clave = 'ui.tutorial_visto.u-nube'"));
        assertEquals("0", uno("SELECT COUNT(*) FROM pragma_foreign_key_check"));
        assertEquals(1, nube.tablas.get("usuarios").size());
    }

    @Test
    void alRepasarLoRecienteNoSeVuelveAGuardarLoMismo() throws Exception {
        Bajada bajada = new Bajada(db);
        bajada.bajar(nube);
        ObjectNode categoria = nube.tablas.get("categorias").get("c-nube");
        categoria.put("nombre", "Quesos").put("sincronizado_en", hace(20));

        assertEquals(1, bajada.bajar(nube));
        assertEquals(0, bajada.bajar(nube), "nadie cambió nada: las pantallas no se refrescan");

        categoria.put("nombre", "Quesos frescos").put("sincronizado_en", hace(10));
        assertEquals(1, bajada.bajar(nube));
        assertEquals("Quesos frescos", uno("SELECT nombre FROM categorias WHERE id = 'c-nube'"));

        // Al pedir la tabla completa otra vez, sí se guarda todo.
        sql("DELETE FROM config_local WHERE clave = 'nube.bajada.categorias'");
        assertEquals(1, bajada.bajar(nube));
    }

    private static String hace(int segundos) {
        return java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(segundos)
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS)
                .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    @Test
    void dosPersonasDistintasNoSeUnenDosProductosTomanClavesDistintasYLaColaNoCrece() throws Exception {
        nube.poner("usuarios", "u-nube", "usuario", "hjared", "nombre_completo", "Otra Persona", "rol", "CAJERO",
                "activo", true, "sucursal_id", "alm");
        nube.poner("productos", "p-nube", "clave", "LA_001", "nombre", "Lata de chile", "unidad", "PZA", "categoria_id", "c-nube",
                "activo", true);
        nube.poner("presentaciones", "lata", "producto_id", "p-nube", "nombre", "Pieza", "factor", 1, "tipo", "UNIDAD",
                "activo", true);

        for (int i = 0; i < 5; i++) {
            vuelta();
        }
        int filas = Integer.parseInt(uno("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL"));
        for (int i = 0; i < 6; i++) {
            vuelta();
        }

        assertEquals("u-aqui", uno("SELECT id FROM usuarios WHERE usuario = 'hjared'"));
        assertEquals("Lapicero", uno("SELECT nombre FROM productos WHERE clave = 'LA_001-2'"));
        assertEquals("Lata de chile", uno("SELECT nombre FROM productos WHERE clave = 'LA_001'"));
        assertEquals("LA_001-2", nube.tablas.get("productos").get("p-aqui").path("clave").asText());
        assertEquals("p-nube", uno("SELECT producto_id FROM presentaciones WHERE id = 'lata'"));
        assertEquals(filas, Integer.parseInt(uno("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL")));
        assertTrue(db.con(outbox::contarConProblema) > 0);
    }

    @Test
    void alAbrirSeQuitanLosDoblesDeLaCola() {
        int antes = db.con(outbox::contarPendientes);
        sql("INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en) SELECT tabla, registro_id, operacion,"
                + " creado_en FROM sync_outbox");
        assertEquals(antes, (int) db.con(outbox::contarPendientes));
        assertEquals(antes, (int) db.con(outbox::quitarDobles));
        assertEquals(antes, (int) db.con(outbox::contarPendientes));
    }

    private void vuelta() throws Exception {
        Bajada bajada = new Bajada(db);
        new Repetidos(db, bajada).unir(nube);
        new Subida(db).subir(nube);
        try {
            bajada.bajar(nube);
        } catch (ErrorNube e) {
            // Falta su producto, que choca con el de aquí: se une en la siguiente vuelta.
            assertTrue(e.getMessage().contains("FOREIGN"), e.getMessage());
        }
    }

    private void usuario(String id, String usuario, String nombre) {
        sql("INSERT INTO usuarios (id, sucursal_id, nombre_completo, usuario, password_hash, rol, activo, creado_en,"
                + " actualizado_en) VALUES ('" + id + "', 'alm', '" + nombre + "', '" + usuario
                + "', 'x', 'ADMINISTRADOR', 1, '" + T + "', '" + T + "')");
    }

    private void producto(String id, String clave, String nombre) {
        sql("INSERT INTO productos (id, clave, nombre, categoria_id, unidad, precio_centavos, activo, creado_en,"
                + " actualizado_en) VALUES ('" + id + "', '" + clave + "', '" + nombre + "', 'c-aqui', 'PZA', 0, 1, '"
                + T + "', '" + T + "')");
    }

    private void presentacion(String id, String producto, String nombre, int factor) {
        sql("INSERT INTO presentaciones (id, producto_id, nombre, tipo, factor, activo, creado_en, actualizado_en) VALUES ('"
                + id + "', '" + producto + "', '" + nombre + "', 'UNIDAD', " + factor + ", 1, '" + T + "', '" + T + "')");
    }

    private void sql(String sql) {
        db.con(c -> c.createStatement().executeUpdate(sql));
    }

    private String uno(String sql) {
        return db.con(c -> {
            try (var rs = c.createStatement().executeQuery(sql)) {
                return rs.next() ? rs.getString(1) : null;
            }
        });
    }

    /** Rechaza lo repetido y lo que apunta a algo que no tiene, como Postgres. */
    static final class NubeEstricta implements Nube {
        final Map<String, Map<String, ObjectNode>> tablas = new LinkedHashMap<>();
        private static final Map<String, String> UNICO = Map.of("usuarios", "usuario", "categorias", "nombre",
                "productos", "clave");
        private static final Map<String, String> PADRES = Map.of("usuario_id", "usuarios", "producto_id", "productos",
                "categoria_id", "categorias", "presentacion_id", "presentaciones", "sucursal_id", "sucursales");
        int reloj;

        void poner(String tabla, String id, Object... campos) {
            ObjectNode fila = JSON.createObjectNode().put("id", id).put("creado_en", T).put("actualizado_en", T);
            for (int i = 0; i < campos.length; i += 2) {
                fila.set((String) campos[i], JSON.valueToTree(campos[i + 1]));
            }
            guardar(tablas, tabla, fila);
        }

        private void guardar(Map<String, Map<String, ObjectNode>> donde, String tabla, ObjectNode fila) {
            fila.put("sincronizado_en", "2026-12-26T00:%02d:%02d+00:00".formatted(reloj / 60, reloj++ % 60));
            donde.computeIfAbsent(tabla, t -> new LinkedHashMap<>()).put(fila.path("id").asText(), fila);
        }

        private static String simple(String s) {
            return s.toLowerCase().replace("í", "i");
        }

        @Override
        public JsonNode rpc(String funcion, ObjectNode p) throws ErrorNube {
            if (funcion.equals("bajar_cambios")) {
                ObjectNode r = JSON.createObjectNode();
                p.path("p_cursores").fields().forEachRemaining(e -> {
                    ArrayNode filas = JSON.createArrayNode();
                    tablas.getOrDefault(e.getKey(), Map.of()).values().stream()
                            .filter(f -> f.path("sincronizado_en").asText().compareTo(e.getValue().path("desde").asText("")) > 0)
                            .sorted(java.util.Comparator.comparing(f -> f.path("sincronizado_en").asText()))
                            .forEach(filas::add);
                    r.set(e.getKey(), filas);
                });
                return r;
            }
            Map<String, Map<String, ObjectNode>> copia = new LinkedHashMap<>();
            tablas.forEach((t, f) -> copia.put(t, new LinkedHashMap<>(f)));
            for (JsonNode cambio : p.path("p_cambios")) {
                guardar(copia, cambio.path("tabla").asText(), cambio.path("fila").deepCopy());
            }
            for (JsonNode cambio : p.path("p_cambios")) {
                String tabla = cambio.path("tabla").asText();
                JsonNode fila = cambio.path("fila");
                String unico = UNICO.get(tabla);
                if (unico != null && fila.hasNonNull(unico) && copia.get(tabla).values().stream().filter(f ->
                        simple(f.path(unico).asText()).equals(simple(fila.path(unico).asText()))).count() > 1) {
                    throw new ErrorNube(409, "duplicate key value violates unique constraint \"ux_" + tabla + "\"");
                }
                for (var padre : PADRES.entrySet()) {
                    if (fila.hasNonNull(padre.getKey()) && !copia.getOrDefault(padre.getValue(), Map.of())
                            .containsKey(fila.path(padre.getKey()).asText())) {
                        throw new ErrorNube(409, "insert or update on table \"" + tabla + "\" violates foreign key constraint"
                                + " \"x\" (Key is not present in table \"" + padre.getValue() + "\".)");
                    }
                }
            }
            tablas.putAll(copia);
            return JSON.createObjectNode();
        }

        @Override
        public ArrayNode consultar(String consulta) {
            String tabla = consulta.substring(0, consulta.indexOf('?'));
            ArrayNode filas = JSON.createArrayNode();
            for (ObjectNode fila : tablas.getOrDefault(tabla, Map.of()).values()) {
                boolean va = true;
                for (String filtro : consulta.substring(consulta.indexOf('?') + 1).split("&")) {
                    String campo = filtro.substring(0, filtro.indexOf('='));
                    String valor = URLDecoder.decode(filtro.substring(filtro.indexOf('=') + 1), StandardCharsets.UTF_8);
                    if (valor.startsWith("ilike.")) {
                        va &= simple(fila.path(campo).asText()).equals(simple(valor.substring(6)));
                    } else if (valor.startsWith("eq.")) {
                        va &= fila.path(campo).asText().equals(valor.substring(3));
                    } else if (valor.startsWith("in.(")) {
                        va &= java.util.List.of(valor.substring(4, valor.length() - 1).split(","))
                                .contains(fila.path(campo).asText());
                    }
                }
                if (va) {
                    filas.add(fila);
                }
            }
            return filas;
        }
    }
}
