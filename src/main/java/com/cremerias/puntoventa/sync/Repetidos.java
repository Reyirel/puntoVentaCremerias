package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.repository.SyncOutboxRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Une lo que se dio de alta dos veces: el mismo usuario, categoría, proveedor o producto existe aquí y en la nube
 * con identificadores distintos (se capturó en dos computadoras sin internet, o la nube se rehízo).
 *
 * <p>La nube rechaza el de aquí por repetido y, con él, todo lo que lo usa. Se queda el de la nube: lo de esta caja
 * pasa a apuntar a ese y ya puede subir. Solo se unen si de verdad son lo mismo: si dos productos distintos comparten
 * clave, el de aquí toma otra; si dos personas comparten usuario, no se tocan y el aviso sigue.
 */
class Repetidos {

    private static final Logger log = LoggerFactory.getLogger(Repetidos.class);

    /** Por tabla: el dato que la nube no deja repetir y el que confirma que son lo mismo. */
    private record Regla(String unico, String confirma) {
    }

    private static final Map<String, Regla> REGLAS = Map.of(
            "usuarios", new Regla("usuario", "nombre_completo"),
            "categorias", new Regla("nombre", "nombre"),
            "proveedores", new Regla("nombre", "nombre"),
            "productos", new Regla("clave", "nombre"));

    static final String ERROR_REPETIDO = "duplicate key";

    /**
     * Tablas donde solo puede haber un registro por cada combinación de estos datos (un mínimo por producto y tienda):
     * si dos cajas lo capturaron, es el mismo. La columna de fecha dice cuál es el más nuevo.
     */
    private record Natural(List<String> llave, String fecha, String solo) {
    }

    private static final Map<String, Natural> NATURALES = Map.of(
            "limites_sucursal", new Natural(List.of("sucursal_id", "producto_id"), "actualizado_en", null),
            "metas_sucursal", new Natural(List.of("sucursal_id", "anio", "mes"), "actualizado_en", null),
            "nomina_semanal", new Natural(List.of("sucursal_id", "usuario_id", "semana_inicio"), "actualizado_en", null),
            "horarios", new Natural(List.of("usuario_id", "dia_semana"), "actualizado_en", null),
            "lote_precios", new Natural(List.of("lote_id", "presentacion_id"), "cambiado_en", null),
            "ordenes_reabastecimiento", new Natural(List.of("sucursal_id", "producto_id"), "creado_en",
                    "estado = 'PENDIENTE'"));

    /** Datos que no se pueden repetir: los que se dejan vacíos y los que toman un número al final. */
    private static final Map<String, List<String>> SE_VACIAN = Map.of(
            "productos", List.of("codigo_inventario", "codigo_barras"), "presentaciones", List.of("codigo_barras"));
    private static final Map<String, String> SE_NUMERAN = Map.of("productos", "clave", "usuarios", "usuario",
            "proveedores", "nombre", "sucursales", "codigo");

    private final Database database;
    private final Bajada bajada;
    private final SyncOutboxRepository outbox = new SyncOutboxRepository();

    /** Una fila de aquí y la de la nube por la que se cambia. */
    private record Par(String tabla, String local, JsonNode nube) {
    }

    Repetidos(Database database, Bajada bajada) {
        this.database = database;
        this.bajada = bajada;
    }

    /** @return cuántos se unieron */
    int unir(Nube nube) throws IOException, ErrorNube {
        int unidos = 0;
        for (String[] rechazado : database.con(this::rechazados)) {
            String tabla = rechazado[0];
            String id = rechazado[1];
            Regla regla = REGLAS.get(tabla);
            Map<String, String> local = database.con(c -> leer(c, tabla, id));
            if (local == null || vacio(local.get(regla.unico()))) {
                continue;
            }
            JsonNode igual = buscar(nube, tabla, regla, local);
            if (igual == null && tabla.equals("productos")) {
                if (claveOcupada(nube, id, local.get("clave")) && claveNueva(nube, id, local.get("clave"))) {
                    unidos++;
                }
                continue;
            }
            if (igual == null) {
                continue;
            }
            if (igual.path("id").asText().equals(id)) {
                // El de aquí es el que se queda y ya está en la nube: no hay nada que corregir.
                database.enTransaccion(c -> {
                    ejecutar(c, "UPDATE sync_outbox SET ultimo_error = NULL, intentos = 0 WHERE tabla = ?"
                            + " AND registro_id = ? AND enviado_en IS NULL", tabla, id);
                    return null;
                });
                continue;
            }
            List<Par> pares = new ArrayList<>();
            pares.add(new Par(tabla, id, igual));
            if (tabla.equals("productos")) {
                pares.addAll(presentaciones(nube, id, igual.path("id").asText()));
            }
            try {
                database.enTransaccionInmediata(c -> {
                    // Las referencias se revisan hasta el final: por un momento apuntan al que todavía no está.
                    ejecutar(c, "PRAGMA defer_foreign_keys = ON");
                    for (Par par : pares) {
                        cambiar(c, par);
                    }
                    return null;
                });
                unidos++;
                log.info("{} «{}» ya estaba en la nube: se unió con ese registro", tabla, local.get(regla.unico()));
            } catch (RuntimeException e) {
                log.warn("No se pudo unir {} {} con el de la nube: {}", tabla, id, e.getMessage());
            }
        }
        return unidos;
    }

    /**
     * Dos productos distintos con la misma clave (se arma con las letras del nombre: Lapicero y Lata son LA_001): el de
     * aquí toma otra. Si no, ninguno de los dos llega a la otra computadora y se detiene lo que viene detrás.
     */
    private boolean claveNueva(Nube nube, String id, String clave) throws IOException, ErrorNube {
        for (int n = 2; n < 100; n++) {
            String otra = clave + "-" + n;
            if (!nube.consultar("productos?select=id&clave=ilike." + codificar(otra)).isEmpty()) {
                continue;
            }
            boolean cambio = database.enTransaccionInmediata(c -> {
                try (PreparedStatement ps = c.prepareStatement("UPDATE productos SET clave = ? WHERE id = ?"
                        + " AND NOT EXISTS (SELECT 1 FROM productos WHERE clave = ? COLLATE NOCASE)")) {
                    ps.setString(1, otra);
                    ps.setString(2, id);
                    ps.setString(3, otra);
                    if (ps.executeUpdate() == 0) {
                        return false;
                    }
                }
                ejecutar(c, "UPDATE sync_outbox SET ultimo_error = NULL, intentos = 0 WHERE tabla = 'productos'"
                        + " AND registro_id = ? AND enviado_en IS NULL", id);
                // El de la nube no había cabido: se vuelven a bajar los productos.
                ejecutar(c, "DELETE FROM config_local WHERE clave = ?", Bajada.PREFIJO_CURSOR + "productos");
                return true;
            });
            if (cambio) {
                log.info("La clave {} ya es de otro producto en la nube: el de esta caja queda con {}", clave, otra);
                return true;
            }
        }
        return false;
    }

    private static boolean claveOcupada(Nube nube, String id, String clave) throws IOException, ErrorNube {
        for (JsonNode fila : nube.consultar("productos?select=id,clave&clave=ilike." + codificar(clave))) {
            if (!fila.path("id").asText().equals(id) && clave.equalsIgnoreCase(fila.path("clave").asText())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Lo mismo capturado en dos cajas, cada una con su identificador: se queda el de la nube con los datos más nuevos.
     *
     * @param volverASubir recibe el registro si los datos que ganaron son los de aquí
     * @return falso si la tabla no es de estas o no hay con quién unir
     */
    static boolean unirPorLlaveNatural(Connection c, Bajada bajada, String tabla, JsonNode fila,
                                       List<String> volverASubir) throws SQLException {
        Natural natural = NATURALES.get(tabla);
        if (natural == null) {
            return false;
        }
        String id = fila.path("id").asText();
        String local = null;
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + tabla + " WHERE id <> ? AND "
                + String.join(" AND ", natural.llave().stream().map(col -> col + " = ?").toList())
                + (natural.solo() == null ? "" : " AND " + natural.solo()))) {
            ps.setString(1, id);
            for (int i = 0; i < natural.llave().size(); i++) {
                ps.setObject(i + 2, Bajada.aLocal(tabla, fila.path(natural.llave().get(i))));
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    local = rs.getString(1);
                }
            }
        }
        if (local == null) {
            return false;
        }
        String fechaAqui = leer(c, tabla, local).get(natural.fecha());
        Object fechaNube = Bajada.aLocal(tabla, fila.path(natural.fecha()));
        boolean ganaElDeAqui = natural.solo() == null && fechaAqui != null
                && (fechaNube == null || fechaAqui.compareTo(fechaNube.toString()) > 0);
        java.sql.Savepoint punto = c.setSavepoint();
        try {
            if (leer(c, tabla, id) != null) {
                ejecutar(c, "DELETE FROM " + tabla + " WHERE id = ?", local);
                ganaElDeAqui = false;
            } else {
                ejecutar(c, "UPDATE " + tabla + " SET id = ? WHERE id = ?", id, local);
            }
            if (ganaElDeAqui) {
                volverASubir.add(id);
            } else {
                bajada.guardarFila(c, tabla, "id", fila);
            }
            ejecutar(c, "DELETE FROM sync_outbox WHERE tabla = ? AND registro_id = ?", tabla, local);
            c.releaseSavepoint(punto);
            return true;
        } catch (SQLException e) {
            c.rollback(punto);
            volverASubir.remove(id);
            log.warn("No se pudo unir {} {} con el de la nube: {}", tabla, local, e.getMessage());
            return false;
        }
    }

    /** La fila sin los datos que aquí ya usa otro registro, o nulo si no hay qué ajustar. */
    static com.fasterxml.jackson.databind.node.ObjectNode sinRepetir(Connection c, String tabla, JsonNode fila)
            throws SQLException {
        com.fasterxml.jackson.databind.node.ObjectNode ajustada = fila.deepCopy();
        String id = fila.path("id").asText();
        boolean cambio = false;
        for (String col : SE_VACIAN.getOrDefault(tabla, List.of())) {
            if (loUsaOtro(c, tabla, col, fila.path(col).asText(null), id)) {
                ajustada.putNull(col);
                cambio = true;
            }
        }
        String col = SE_NUMERAN.get(tabla);
        String valor = col == null ? null : fila.path(col).asText(null);
        if (col != null && loUsaOtro(c, tabla, col, valor, id)) {
            int n = 2;
            while (loUsaOtro(c, tabla, col, valor + "-" + n, id)) {
                n++;
            }
            ajustada.put(col, valor + "-" + n);
            cambio = true;
        }
        return cambio ? ajustada : null;
    }

    private static boolean loUsaOtro(Connection c, String tabla, String col, String valor, String id)
            throws SQLException {
        if (valor == null) {
            return false;
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + tabla + " WHERE " + col
                + " = ? COLLATE NOCASE AND id <> ?")) {
            ps.setString(1, valor);
            ps.setString(2, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static String codificar(String valor) {
        return URLEncoder.encode(valor, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private List<String[]> rechazados(Connection c) throws SQLException {
        List<String[]> lista = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT DISTINCT tabla, registro_id FROM sync_outbox"
                + " WHERE enviado_en IS NULL AND ultimo_error LIKE '%" + ERROR_REPETIDO + "%'");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                if (REGLAS.containsKey(rs.getString(1))) {
                    lista.add(new String[] {rs.getString(1), rs.getString(2)});
                }
            }
        }
        return lista;
    }

    private static JsonNode buscar(Nube nube, String tabla, Regla regla, Map<String, String> local)
            throws IOException, ErrorNube {
        String valor = local.get(regla.unico());
        // «ilike» no distingue mayúsculas pero trata _ y % como comodines: aquí se compara otra vez, exacto.
        // Si en la nube hay dos iguales (los proveedores se pueden repetir), todas las cajas eligen el mismo: el primero.
        JsonNode elegido = null;
        for (JsonNode fila : nube.consultar(tabla + "?select=*&eliminado_en=is.null&" + regla.unico() + "=ilike."
                + codificar(valor))) {
            if (igual(fila.path(regla.unico()).asText(null), valor)
                    && igual(fila.path(regla.confirma()).asText(null), local.get(regla.confirma()))
                    && (elegido == null || orden(fila).compareTo(orden(elegido)) < 0)) {
                elegido = fila;
            }
        }
        return elegido;
    }

    /** La «Pieza» y la «Caja» del producto también están dos veces; si no traen lo mismo, se quedan separadas. */
    private List<Par> presentaciones(Nube nube, String local, String enNube) throws IOException, ErrorNube {
        List<Par> pares = new ArrayList<>();
        Map<String, Map<String, String>> deAqui = database.con(c -> {
            Map<String, Map<String, String>> filas = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT id FROM presentaciones WHERE producto_id = ?")) {
                ps.setString(1, local);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        filas.put(rs.getString(1), leer(c, "presentaciones", rs.getString(1)));
                    }
                }
            }
            return filas;
        });
        for (JsonNode fila : nube.consultar("presentaciones?select=*&producto_id=eq." + enNube)) {
            if (deAqui.containsKey(fila.path("id").asText())) {
                continue;
            }
            deAqui.entrySet().stream().filter(e -> igual(e.getValue().get("nombre"), fila.path("nombre").asText(null))
                            && Double.parseDouble(e.getValue().get("factor")) == fila.path("factor").asDouble())
                    .findFirst().ifPresent(e -> {
                        pares.add(new Par("presentaciones", e.getKey(), fila));
                        deAqui.remove(e.getKey());
                    });
        }
        return pares;
    }

    private void cambiar(Connection c, Par par) throws SQLException {
        String nuevo = par.nube().path("id").asText();
        for (String[] ref : referencias(c, par.tabla())) {
            ejecutar(c, "UPDATE " + ref[0] + " SET " + ref[1] + " = ? WHERE " + ref[1] + " = ?", nuevo, par.local());
            if (ref[1].equals("id")) {
                // Una tabla que usa la llave de su padre (la clave del SAT de un producto): también está en la cola.
                ejecutar(c, "UPDATE sync_outbox SET registro_id = ? WHERE tabla = ? AND registro_id = ?",
                        nuevo, ref[0], par.local());
            }
        }
        if (leer(c, par.tabla(), nuevo) != null) {
            ejecutar(c, "DELETE FROM " + par.tabla() + " WHERE id = ?", par.local());
        } else {
            ejecutar(c, "UPDATE " + par.tabla() + " SET id = ? WHERE id = ?", nuevo, par.local());
        }
        bajada.guardarFila(c, par.tabla(), "id", par.nube());
        // Manda lo de la nube: no hay nada que subir de este registro.
        ejecutar(c, "DELETE FROM sync_outbox WHERE tabla = ? AND registro_id IN (?, ?)", par.tabla(), par.local(), nuevo);
        if (par.tabla().equals("usuarios")) {
            ejecutar(c, "UPDATE OR REPLACE config_local SET clave = replace(clave, ?, ?) WHERE instr(clave, ?) > 0",
                    par.local(), nuevo, par.local());
            // Su contraseña también es la de la nube: se vuelven a bajar.
            ejecutar(c, "DELETE FROM config_local WHERE clave = ?", Bajada.PREFIJO_CURSOR + TablasNube.CREDENCIALES);
        }
    }

    /** Un registro de la nube no cupo porque aquí hay otro igual: se anota el de aquí para unirlos. */
    static List<String> choques(Connection c, String tabla, JsonNode fila) throws SQLException {
        List<String> ids = new ArrayList<>();
        Regla regla = REGLAS.get(tabla);
        if (regla != null) {
            try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + tabla + " WHERE " + regla.unico()
                    + " = ? COLLATE NOCASE AND id <> ?")) {
                ps.setString(1, fila.path(regla.unico()).asText(null));
                ps.setString(2, fila.path("id").asText());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ids.add(rs.getString(1));
                    }
                }
            }
        }
        return ids;
    }

    private static List<String[]> referencias(Connection c, String padre) throws SQLException {
        List<String[]> lista = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT m.name, f.\"from\" FROM sqlite_master m,"
                + " pragma_foreign_key_list(m.name) f WHERE m.type = 'table' AND f.\"table\" = ? COLLATE NOCASE")) {
            ps.setString(1, padre);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(new String[] {rs.getString(1), rs.getString(2)});
                }
            }
        }
        return lista;
    }

    private static String orden(JsonNode fila) {
        return fila.path("creado_en").asText() + fila.path("id").asText();
    }

    private static Map<String, String> leer(Connection c, String tabla, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + tabla + " WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Map<String, String> fila = new HashMap<>();
                for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
                    fila.put(rs.getMetaData().getColumnName(i), rs.getString(i));
                }
                return fila;
            }
        }
    }

    private static void ejecutar(Connection c, String sql, String... valores) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < valores.length; i++) {
                ps.setString(i + 1, valores[i]);
            }
            ps.executeUpdate();
        }
    }

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }

    private static boolean igual(String a, String b) {
        return !vacio(a) && !vacio(b) && simple(a).equals(simple(b));
    }

    private static String simple(String s) {
        return Normalizer.normalize(s.strip().replaceAll("\\s+", " "), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
