package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.repository.ConfigLocalRepository;
import com.cremerias.puntoventa.repository.SyncOutboxRepository;
import com.cremerias.puntoventa.util.Tiempo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Baja de Supabase lo que cambió y lo guarda en la base local.
 *
 * <ul>
 *   <li>Por cada tabla se recuerda la última fila bajada ({@code sincronizado_en} del servidor y
 *       su llave) en {@code config_local} y se pide lo que vino después.</li>
 *   <li>Normalmente basta una llamada a {@code bajar_cambios} con todas las tablas. Si una tabla
 *       trae más de una página, de ahí en adelante se baja tabla por tabla, en orden, para que los
 *       padres siempre lleguen antes que los hijos (la base local revisa las llaves foráneas).</li>
 *   <li>Un registro con cambios locales que todavía no suben no se toca: primero se sube lo de la
 *       caja y la siguiente vuelta trae la versión de la nube.</li>
 *   <li>Lo que encolan los triggers al guardar lo bajado se quita en la misma transacción: vino de
 *       la nube, no hay que regresarlo.</li>
 * </ul>
 */
class Bajada {

    private static final Logger log = LoggerFactory.getLogger(Bajada.class);
    static final int PAGINA = 500;
    /**
     * Una transacción del servidor puede terminar después de otra que empezó más tarde (y quedar
     * con una hora anterior). En Supabase una petición de la API no dura más de 8 s, así que si lo
     * último que se bajó es reciente se repasan los últimos 15 s. «Reciente» aguanta que el reloj de la
     * computadora ande unos minutos adelantado: con 2 minutos justos, así se perdía un cambio para siempre.
     */
    private static final Duration MARGEN = Duration.ofSeconds(15);
    private static final Duration RECIENTE = Duration.ofMinutes(10);
    static final String PREFIJO_CURSOR = "nube.bajada.";

    private static final Pattern FECHA_HORA =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?([+-]\\d{2}:\\d{2}|Z)");
    private static final Pattern HORA = Pattern.compile("\\d{2}:\\d{2}:\\d{2}");

    private final Database database;
    private final SyncOutboxRepository outbox = new SyncOutboxRepository();
    private final com.cremerias.puntoventa.repository.VersionNubeRepository versiones =
            new com.cremerias.puntoventa.repository.VersionNubeRepository();
    private final ConfigLocalRepository config = new ConfigLocalRepository();
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, List<Columna>> columnas = new HashMap<>();
    /**
     * Marca en {@code config_local} de que la nube ya tiene una tabla de {@link TablasNube#QUIZA_NO_ESTAN}. No lleva
     * {@link #PREFIJO_CURSOR}: con eso se sabe si la caja ya bajó datos.
     */
    static final String PREFIJO_EXISTE = "nube.existe.";
    /**
     * Lo último que ya se guardó de cada tabla (registro -> hora en que cambió en la nube). Al repasar los últimos 15 s
     * vienen otra vez los mismos: sin esto se guardaban de nuevo y las pantallas se refrescaban cada 10 s sin cambios.
     */
    private final Map<String, Map<String, String>> yaGuardados = new HashMap<>();
    private static final int RECORDAR = 1000;
    private static final Duration VOLVER_A_BUSCAR = Duration.ofMinutes(30);
    private final Map<String, java.time.Instant> noEstan = new HashMap<>();
    private final Set<String> confirmadas = new java.util.HashSet<>();

    /** Columna de la base local (PRAGMA table_info). */
    private record Columna(String nombre, String tipo, boolean obligatoria, boolean conDefault) {
    }

    /** Última fila bajada de una tabla. */
    record Cursor(String desde, String llave) {
    }

    Bajada(Database database) {
        this.database = database;
    }

    /** @return cuántas filas nuevas o cambiadas se guardaron. */
    int bajar(Nube nube) throws IOException, ErrorNube {
        Map<String, Cursor> guardados = database.con(this::leerCursores);
        // Sin cursor se pidió bajar la tabla completa otra vez: ahí sí se guarda todo.
        yaGuardados.keySet().removeIf(tabla -> !guardados.containsKey(tabla));
        List<String> orden = lasQueEstan();
        JsonNode respuesta;
        while (true) {
            ObjectNode todas = json.createObjectNode();
            for (String tabla : orden) {
                todas.set(tabla, desde(guardados.get(tabla), nube.desfaseReloj()));
            }
            try {
                respuesta = pedir(nube, todas);
                break;
            } catch (ErrorNube e) {
                String falta = laQueFalta(e, orden);
                if (falta == null) {
                    throw e;
                }
                log.info("La nube todavía no tiene {}: se sincroniza lo demás", falta);
                noEstan.put(falta, java.time.Instant.now());
                orden = lasQueEstan();
            }
        }
        confirmar(orden);

        int total = 0;
        for (int i = 0; i < orden.size(); i++) {
            String tabla = orden.get(i);
            JsonNode filas = respuesta.path(tabla);
            total += guardar(tabla, filas);
            if (filas.size() >= PAGINA) {
                // Esta tabla trae más: se termina y las siguientes se piden una por una, en orden.
                total += bajarCompleta(nube, tabla, ultimoCursor(tabla, filas));
                for (String siguiente : orden.subList(i + 1, orden.size())) {
                    total += bajarCompleta(nube, siguiente, desde(guardados.get(siguiente), nube.desfaseReloj()));
                }
                break;
            }
        }
        return total + database.enTransaccionInmediata(this::reintentarEnEspera);
    }

    private List<String> lasQueEstan() {
        java.time.Instant limite = java.time.Instant.now().minus(VOLVER_A_BUSCAR);
        noEstan.values().removeIf(desde -> desde.isBefore(limite));
        return TablasNube.ORDEN.stream().filter(t -> !noEstan.containsKey(t) && !TablasNube.SOLO_SUBEN.containsKey(t))
                .toList();
    }

    private static String laQueFalta(ErrorNube e, List<String> pedidas) {
        String mensaje = String.valueOf(e.getMessage());
        return !mensaje.contains("No se puede sincronizar la tabla") ? null : TablasNube.QUIZA_NO_ESTAN.stream()
                .filter(t -> pedidas.contains(t) && mensaje.contains(t)).findFirst().orElse(null);
    }

    /** Ya se pueden subir los cambios de estas tablas (ver {@link Subida}). */
    private void confirmar(List<String> pedidas) {
        for (String tabla : TablasNube.QUIZA_NO_ESTAN) {
            if (pedidas.contains(tabla) && confirmadas.add(tabla)) {
                database.enTransaccion(c -> {
                    config.guardar(c, PREFIJO_EXISTE + tabla, "1");
                    return null;
                });
            }
        }
    }

    private int bajarCompleta(Nube nube, String tabla, ObjectNode cursor) throws IOException, ErrorNube {
        int total = 0;
        while (true) {
            JsonNode filas = pedir(nube, json.createObjectNode().set(tabla, cursor)).path(tabla);
            total += guardar(tabla, filas);
            if (filas.size() < PAGINA) {
                return total;
            }
            cursor = ultimoCursor(tabla, filas);
        }
    }

    private JsonNode pedir(Nube nube, ObjectNode cursores) throws IOException, ErrorNube {
        ObjectNode parametros = json.createObjectNode();
        parametros.set("p_cursores", cursores);
        parametros.put("p_limite", PAGINA);
        return nube.rpc("bajar_cambios", parametros);
    }

    private int guardar(String tabla, JsonNode filas) throws ErrorNube {
        if (filas.isEmpty()) {
            return 0;
        }
        Map<String, String> nuevos = new java.util.LinkedHashMap<>();
        Resultado resultado = database.enTransaccionInmediata(c -> guardar(c, tabla, filas, nuevos));
        // Hasta aquí quedó escrito en la caja: antes no se recuerda.
        yaGuardados.computeIfAbsent(tabla, t -> new java.util.LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> masVieja) {
                return size() > RECORDAR;
            }
        }).putAll(nuevos);
        if (resultado.error() != null) {
            // Se guardó hasta antes de la fila que falló; la siguiente vuelta se reintenta desde ahí.
            throw new ErrorNube(0, "No se pudo guardar en la caja un cambio de " + tabla + ": " + resultado.error());
        }
        return resultado.guardadas();
    }

    /** Filas guardadas y, si se detuvo, por qué (se guardó hasta antes de esa fila). */
    record Resultado(int guardadas, String error) {
    }

    /** @param nuevos recibe lo que sí se guardó, para no guardarlo otra vez en el repaso */
    private Resultado guardar(Connection c, String tabla, JsonNode filas, Map<String, String> nuevos) throws SQLException {
        boolean credenciales = TablasNube.CREDENCIALES.equals(tabla);
        String tablaLocal = credenciales ? "usuarios" : tabla;
        String llave = TablasNube.llave(tabla);
        long ultimoEncolado = outbox.ultimoId(c);
        Set<String> sinSubir = outbox.registrosSinSubir(c, tablaLocal);

        int guardadas = 0;
        String error = null;
        JsonNode ultima = null;
        List<String> repetidos = new ArrayList<>();
        List<String> volverASubir = new ArrayList<>();
        List<com.cremerias.puntoventa.service.admin.InventarioInicialService.Distinto> distintos = new ArrayList<>();
        for (JsonNode fila : enOrden(tabla, filas)) {
            String id = fila.path(llave).asText();
            String cambio = fila.path("sincronizado_en").asText();
            boolean esLaMisma = !cambio.isEmpty() && cambio.equals(yaGuardados.getOrDefault(tabla, Map.of()).get(id));
            if (!sinSubir.contains(id) && !esLaMisma) {
                Savepoint punto = c.setSavepoint();
                try {
                    if (credenciales) {
                        guardarCredencial(c, id, fila.path("password_hash").asText(null));
                    } else {
                        var distinto = tabla.equals("lotes") && fila.path("origen").asText().equals("INICIAL")
                                ? com.cremerias.puntoventa.service.admin.InventarioInicialService.distinto(c, id,
                                        fila.path("cantidad_inicial").decimalValue(),
                                        fila.path("costo_unitario_centavos").asLong()) : null;
                        guardarFila(c, tabla, llave, fila);
                        versiones.anotar(c, tabla, id, fecha(fila));
                        if (distinto != null) {
                            distintos.add(distinto);
                        }
                    }
                    c.releaseSavepoint(punto);
                    quitarDeEspera(c, tabla, id);
                    nuevos.put(id, cambio);
                    guardadas++;
                } catch (SQLException e) {
                    c.rollback(punto);
                    if (!esRestriccion(e)) {
                        error = e.getMessage();
                        if ("turnos_caja".equals(tabla)) {
                            ultima = null; // no van en su orden: la página completa se pide otra vez
                        }
                        break;
                    }
                    // Una fila que no cabe nunca detiene a las demás: si es lo mismo capturado dos veces se une; si no,
                    // queda en espera y se vuelve a intentar.
                    if (esDuplicado(e) && Repetidos.unirPorLlaveNatural(c, this, tabla, fila, volverASubir)) {
                        quitarDeEspera(c, tabla, id);
                        guardadas++;
                    } else {
                        log.warn("Queda en espera {} {} de la nube: {}", tabla, id, e.getMessage());
                        ponerEnEspera(c, tabla, id, fila, e.getMessage());
                        if (esDuplicado(e)) {
                            guardarSinElDatoRepetido(c, tabla, llave, fila);
                            repetidos.addAll(Repetidos.choques(c, tabla, fila));
                        }
                    }
                }
            }
            ultima = fila;
        }
        if (error == null && !filas.isEmpty()) {
            ultima = filas.get(filas.size() - 1);
        }
        outbox.borrarPosteriores(c, ultimoEncolado);
        for (String repetido : repetidos) {
            outbox.encolarRepetido(c, tabla, repetido, Tiempo.ahora());
        }
        for (String registro : volverASubir) {
            outbox.encolar(c, tabla, registro, Tiempo.ahora());
        }
        // Después de quitar lo encolado: este aviso sí nació aquí y tiene que subir.
        for (var distinto : distintos) {
            com.cremerias.puntoventa.service.admin.InventarioInicialService.anotar(c, distinto);
        }
        if (ultima != null) {
            config.guardar(c, PREFIJO_CURSOR + tabla,
                    ultima.path("sincronizado_en").asText() + "|" + ultima.path(llave).asText());
        }
        return new Resultado(guardadas, error);
    }

    /**
     * Los turnos ya cerrados van primero: si una caja hizo su corte y volvió a abrir, su turno nuevo no cabe mientras
     * aquí siga abierto el anterior.
     */
    private static Iterable<JsonNode> enOrden(String tabla, JsonNode filas) {
        if (!"turnos_caja".equals(tabla)) {
            return filas;
        }
        List<JsonNode> lista = new ArrayList<>();
        filas.forEach(lista::add);
        lista.sort(java.util.Comparator.comparing(f -> !"CERRADO".equals(f.path("estado").asText())));
        return lista;
    }

    /**
     * El registro de la nube choca con otro distinto de aquí (el mismo código de barras en dos productos): se guarda sin
     * ese dato, para que lo que depende de él sí quepa. El dato completo sigue en espera hasta que se corrija.
     */
    private void guardarSinElDatoRepetido(Connection c, String tabla, String llave, JsonNode fila) throws SQLException {
        ObjectNode ajustada = Repetidos.sinRepetir(c, tabla, fila);
        if (ajustada == null) {
            return;
        }
        Savepoint punto = c.setSavepoint();
        try {
            guardarFila(c, tabla, llave, ajustada);
            c.releaseSavepoint(punto);
        } catch (SQLException e) {
            c.rollback(punto);
            log.warn("Tampoco cupo {} {} sin el dato repetido: {}", tabla, fila.path(llave).asText(), e.getMessage());
        }
    }

    private static void ponerEnEspera(Connection c, String tabla, String id, JsonNode fila, String motivo)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO bajada_en_espera (tabla, registro_id, fila, motivo, desde) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tabla, registro_id) DO UPDATE SET fila = excluded.fila, motivo = excluded.motivo""")) {
            ps.setString(1, tabla);
            ps.setString(2, id);
            ps.setString(3, fila.toString());
            ps.setString(4, motivo);
            ps.setString(5, Tiempo.ahora());
            ps.executeUpdate();
        }
    }

    private static void quitarDeEspera(Connection c, String tabla, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM bajada_en_espera WHERE tabla = ? AND registro_id = ?")) {
            ps.setString(1, tabla);
            ps.setString(2, id);
            ps.executeUpdate();
        }
    }

    /** Vuelve a intentar lo que no cupo, primero lo que otros necesitan. */
    private int reintentarEnEspera(Connection c) throws SQLException {
        List<String[]> enEspera = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT tabla, registro_id, fila FROM bajada_en_espera");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                enEspera.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3)});
            }
        }
        if (enEspera.isEmpty()) {
            return 0;
        }
        enEspera.sort(java.util.Comparator.comparingInt(f -> TablasNube.ORDEN.indexOf(f[0])));
        long ultimoEncolado = outbox.ultimoId(c);
        int guardadas = 0;
        for (String[] f : enEspera) {
            if (outbox.registrosSinSubir(c, f[0]).contains(f[1])) {
                continue; // aquí hay un cambio más nuevo por subir
            }
            Savepoint punto = c.setSavepoint();
            try {
                JsonNode fila = json.readTree(f[2]);
                guardarFila(c, f[0], TablasNube.llave(f[0]), fila);
                versiones.anotar(c, f[0], f[1], fecha(fila));
                c.releaseSavepoint(punto);
                quitarDeEspera(c, f[0], f[1]);
                guardadas++;
            } catch (SQLException e) {
                c.rollback(punto);
                if (!esRestriccion(e)) {
                    throw e;
                }
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                c.rollback(punto);
                quitarDeEspera(c, f[0], f[1]);
            }
        }
        outbox.borrarPosteriores(c, ultimoEncolado);
        return guardadas;
    }

    private static String fecha(JsonNode fila) {
        return aLocal("", fila.get("actualizado_en")) instanceof String fecha ? fecha : null;
    }

    void guardarFila(Connection c, String tabla, String llave, JsonNode fila) throws SQLException {
        List<Columna> locales = columnas(c, tabla);
        Map<String, Object> valores = new LinkedHashMap<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = fila.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> campo = it.next();
            if (locales.stream().anyMatch(col -> col.nombre().equals(campo.getKey()))) {
                valores.put(campo.getKey(), aLocal(tabla, campo.getValue()));
            }
        }
        List<String> desdeNube = new ArrayList<>(valores.keySet());
        desdeNube.remove(llave);
        // Columnas que solo existen en la caja y no pueden quedar vacías al dar de alta (p. ej. el
        // precio obsoleto de productos, o el hash de un usuario cuya contraseña llega aparte).
        for (Columna col : locales) {
            if (col.obligatoria() && !col.conDefault() && !valores.containsKey(col.nombre())) {
                valores.put(col.nombre(), col.tipo().contains("INT") || col.tipo().contains("REAL") ? 0 : "");
            }
        }

        StringBuilder sql = new StringBuilder("INSERT INTO ").append(tabla).append(" (")
                .append(String.join(", ", valores.keySet())).append(") VALUES (")
                .append("?, ".repeat(valores.size() - 1)).append("?) ON CONFLICT (").append(llave).append(") DO ");
        if (desdeNube.isEmpty()) {
            sql.append("NOTHING");
        } else {
            sql.append("UPDATE SET ");
            sql.append(String.join(", ", desdeNube.stream().map(col -> col + " = excluded." + col).toList()));
        }
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            for (Object valor : valores.values()) {
                ps.setObject(i++, valor);
            }
            ps.executeUpdate();
        }
    }

    private static void guardarCredencial(Connection c, String usuarioId, String hash) throws SQLException {
        if (hash == null) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE usuarios SET password_hash = ? WHERE id = ? AND password_hash IS NOT ?")) {
            ps.setString(1, hash);
            ps.setString(2, usuarioId);
            ps.setString(3, hash);
            ps.executeUpdate();
        }
    }

    /** Convierte un valor de la nube al formato de la base local. */
    static Object aLocal(String tabla, JsonNode valor) {
        if (valor == null || valor.isNull() || valor.isContainerNode()) {
            return null;
        }
        if (valor.isBoolean()) {
            return valor.booleanValue() ? 1 : 0;
        }
        if (valor.isIntegralNumber()) {
            return valor.longValue();
        }
        if (valor.isNumber()) {
            return valor.doubleValue();
        }
        String texto = valor.asText();
        if (FECHA_HORA.matcher(texto).matches()) {
            // La caja guarda y compara fechas como texto, siempre en UTC con milisegundos.
            return Tiempo.formatear(OffsetDateTime.parse(texto).toInstant());
        }
        if (("horarios".equals(tabla) || "dias_especiales".equals(tabla)) && HORA.matcher(texto).matches()) {
            return texto.substring(0, 5);
        }
        return texto;
    }

    private List<Columna> columnas(Connection c, String tabla) throws SQLException {
        List<Columna> lista = columnas.get(tabla);
        if (lista == null) {
            lista = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT name, type, \"notnull\", dflt_value FROM pragma_table_info(?)")) {
                ps.setString(1, tabla);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        lista.add(new Columna(rs.getString(1), rs.getString(2).toUpperCase(java.util.Locale.ROOT),
                                rs.getInt(3) == 1, rs.getString(4) != null));
                    }
                }
            }
            if (lista.isEmpty()) {
                throw new SQLException("La tabla " + tabla + " no existe en la base local");
            }
            columnas.put(tabla, lista);
        }
        return lista;
    }

    /** La base no la admite (repetida, le falta su padre…), a diferencia de un problema del disco o de la base. */
    private static boolean esRestriccion(SQLException e) {
        return (e.getErrorCode() & 0xff) == 19 || String.valueOf(e.getMessage()).contains("constraint failed");
    }

    private static boolean esDuplicado(SQLException e) {
        String mensaje = String.valueOf(e.getMessage());
        return mensaje.contains("UNIQUE constraint failed");
    }

    private Map<String, Cursor> leerCursores(Connection c) throws SQLException {
        Map<String, Cursor> cursores = new HashMap<>();
        for (String tabla : TablasNube.ORDEN) {
            Optional<String> valor = config.obtener(c, PREFIJO_CURSOR + tabla);
            valor.ifPresent(v -> {
                int separador = v.lastIndexOf('|');
                cursores.put(tabla, new Cursor(v.substring(0, separador), v.substring(separador + 1)));
            });
        }
        return cursores;
    }

    /** Desde lo último que se bajó (o desde el principio). */
    private ObjectNode desde(Cursor cursor, Duration desfase) {
        ObjectNode nodo = json.createObjectNode();
        if (cursor == null) {
            return nodo;
        }
        OffsetDateTime ultima = OffsetDateTime.parse(cursor.desde());
        if (ultima.toInstant().isAfter(Instant.now().minus(desfase).minus(RECIENTE))) {
            nodo.put("desde", ultima.minus(MARGEN).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            nodo.put("llave", "");
        } else {
            nodo.put("desde", cursor.desde());
            nodo.put("llave", cursor.llave());
        }
        return nodo;
    }

    private ObjectNode ultimoCursor(String tabla, JsonNode filas) {
        JsonNode ultima = filas.get(filas.size() - 1);
        return json.createObjectNode()
                .put("desde", ultima.path("sincronizado_en").asText())
                .put("llave", ultima.path(TablasNube.llave(tabla)).asText());
    }
}
