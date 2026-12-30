package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.repository.SyncOutboxRepository;
import com.cremerias.puntoventa.repository.VersionNubeRepository;
import com.cremerias.puntoventa.repository.SyncOutboxRepository.Pendiente;
import com.cremerias.puntoventa.util.Tiempo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sube a Supabase los cambios locales de {@code sync_outbox}.
 *
 * <p>Se manda el estado actual de cada fila (con sus filas hijas: detalle y pagos de una venta,
 * precios de un lote, detalle de un surtido) a {@code subir_cambios}, que aplica el lote completo en
 * una transacción. Si la nube rechaza un lote por sus datos, se parte en mitades hasta aislar el
 * cambio que falla; los demás sí se suben.
 */
class Subida {

    private static final Logger log = LoggerFactory.getLogger(Subida.class);
    static final int LOTE = 200;
    /** Un envío más grande que esto (muchas fotos) se parte: con internet lento no terminaría a tiempo. */
    static final int LETRAS_POR_ENVIO = 1_500_000;
    /** Tantos cambios seguidos con error de la nube: es ella la que está mal, no los datos. */
    private static final int FALLAS_SEGUIDAS = 10;
    /**
     * Postgres al faltar el registro padre: {@code insert or update on table "surtidos" violates
     * foreign key constraint "…" (Key … is not present in table "sucursales".)}.
     */
    private static final Pattern PADRE_FALTANTE = Pattern.compile(
            "on table \"(\\w+)\" violates foreign key constraint .*not present in table \"(\\w+)\"");

    private final Database database;
    private final SyncOutboxRepository outbox = new SyncOutboxRepository();
    private final com.cremerias.puntoventa.repository.ConfigLocalRepository config =
            new com.cremerias.puntoventa.repository.ConfigLocalRepository();
    private final VersionNubeRepository versiones = new VersionNubeRepository();
    private final ObjectMapper json = new ObjectMapper();
    /** Cada cuánto se vuelve a intentar lo que la nube ya rechazó muchas veces. */
    Duration insistirCada = Duration.ofMinutes(5);
    private long ultimaInsistencia = System.nanoTime();
    private boolean seguirInsistiendo;
    /** Si la nube contesta aunque haya fallado un envío; nulo mientras no se haya necesitado saber. */
    private Boolean nubeResponde;
    private int fallasSeguidas;
    /** La nube rechazó algo porque le falta el registro del que depende, que puede ir más atrás en la cola. */
    private boolean faltabaPadre;

    /** Un cambio de la cola con las filas que se mandan por él ({@code {tabla, fila}}). */
    record Cambio(long outboxId, List<ObjectNode> filas, Set<ObjectNode> aLaHora) {
        Cambio(long outboxId, List<ObjectNode> filas) {
            this(outboxId, filas, java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
        }
    }

    /** Lo que se tomó de la cola: los cambios por mandar y hasta qué id se llegó (0 = la cola está vacía). */
    private record Reclamo(List<Cambio> cambios, long hastaId) {
    }

    Subida(Database database) {
        this.database = database;
    }

    /** @return cuántos cambios se subieron. Los rechazados quedan en la cola con su error. */
    int subir(Nube nube) throws IOException, ErrorNube {
        faltabaPadre = false;
        int subidos = darVuelta(nube);
        if (faltabaPadre && subidos > 0) {
            // Un surtido grande no cabe en un envío y llega antes que sus lotes: ya subieron, así que entra ahora y la
            // tienda no espera a la siguiente revisión.
            subidos += subir(nube, false);
        }
        return subidos;
    }

    private int darVuelta(Nube nube) throws IOException, ErrorNube {
        boolean insistir = seguirInsistiendo || System.nanoTime() - ultimaInsistencia >= insistirCada.toNanos();
        if (!insistir) {
            return subir(nube, false);
        }
        ultimaInsistencia = System.nanoTime();
        seguirInsistiendo = false;
        int antes = database.con(outbox::contarRechazados);
        int subidos = subir(nube, true);
        // Si ya entró alguno, los que dependían de él (las ventas de ese turno) van en la siguiente vuelta.
        seguirInsistiendo = database.con(outbox::contarRechazados) < antes;
        return subidos;
    }

    private int subir(Nube nube, boolean insistir) throws IOException, ErrorNube {
        nubeResponde = null;
        fallasSeguidas = 0;
        int subidos = 0;
        long ultimo = 0;
        while (true) {
            long desde = ultimo;
            Reclamo reclamo = database.enTransaccionInmediata(c -> reclamar(c, desde, insistir));
            if (reclamo.hastaId() == 0) {
                return subidos;
            }
            ultimo = reclamo.hastaId();
            List<Cambio> lote = reclamo.cambios();
            if (lote.isEmpty()) {
                continue;
            }
            try {
                subidos += enviar(nube, lote);
            } catch (IOException | ErrorNube | RuntimeException e) {
                database.enTransaccion(c -> {
                    outbox.devolver(c, ids(lote));
                    return null;
                });
                throw e;
            }
        }
    }

    private Reclamo reclamar(Connection c, long despuesDe, boolean insistir) throws SQLException {
        List<Cambio> cambios = new ArrayList<>();
        List<Long> sinNadaQueSubir = new ArrayList<>();
        List<Pendiente> pendientes = outbox.reclamar(c, despuesDe, LOTE, insistir);
        for (Pendiente p : pendientes) {
            if (!TablasNube.seSincroniza(p.tabla())) {
                outbox.marcarError(c, p.id(), "La tabla " + p.tabla() + " no se sincroniza con la nube");
                continue;
            }
            String testigo = TablasNube.SOLO_SUBEN.getOrDefault(p.tabla(), p.tabla());
            if (TablasNube.QUIZA_NO_ESTAN.contains(testigo)
                    && config.obtener(c, Bajada.PREFIJO_EXISTE + testigo).isEmpty()) {
                // La nube aún no la tiene: espera su turno sin gastar intentos ni detener a los demás.
                outbox.devolver(c, List.of(p.id()));
                continue;
            }
            List<ObjectNode> filas = leer(c, p.tabla(), TablasNube.llave(p.tabla()), p.registroId());
            if (filas.isEmpty()) {
                sinNadaQueSubir.add(p.id());
                continue;
            }
            for (TablasNube.Hija hija : TablasNube.HIJAS.getOrDefault(p.tabla(), List.of())) {
                filas.addAll(leer(c, hija.tabla(), hija.columnaPadre(), p.registroId()));
            }
            cambios.add(new Cambio(p.id(), filas));
        }
        // El registro ya no existe en la base local: no hay nada que mandar.
        outbox.marcarEnviados(c, sinNadaQueSubir, Tiempo.ahora());
        return new Reclamo(cambios, pendientes.isEmpty() ? 0 : pendientes.getLast().id());
    }

    /** Filas de {@code tabla} con {@code columna = valor}, como {@code {tabla, fila}}. */
    private List<ObjectNode> leer(Connection c, String tabla, String columna, String valor) throws SQLException {
        List<ObjectNode> filas = new ArrayList<>();
        // tabla y columna vienen de TablasNube, no de datos.
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM " + tabla + " WHERE " + columna + " = ? ORDER BY rowid")) {
            ps.setString(1, valor);
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                while (rs.next()) {
                    ObjectNode fila = json.createObjectNode();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        poner(fila, meta.getColumnName(i), rs.getObject(i));
                    }
                    fila.remove("milesimas"); // se calcula aquí con la cantidad (V38)
                    if ("sucursales".equals(tabla)) {
                        // El tipo (tienda o ruta) lo decide la nube; la caja nunca lo cambia.
                        fila.remove("tipo");
                    }
                    ObjectNode cambio = json.createObjectNode().put("tabla", tabla);
                    if (VersionNubeRepository.TABLAS.contains(tabla)) {
                        String conocida = versiones.conocida(c, tabla, fila.path("id").asText());
                        if (conocida != null) {
                            cambio.put("base", conocida);
                        }
                    }
                    filas.add(cambio.set("fila", fila));
                }
            }
        }
        return filas;
    }

    private static void poner(ObjectNode fila, String columna, Object valor) {
        switch (valor) {
            case null -> fila.putNull(columna);
            case Integer n -> fila.put(columna, n);
            case Long n -> fila.put(columna, n);
            case Double n -> fila.put(columna, n);
            case Float n -> fila.put(columna, n);
            default -> fila.put(columna, valor.toString());
        }
    }

    /** Manda el lote; si la nube lo rechaza por sus datos, lo parte para subir lo que sí entra. */
    private int enviar(Nube nube, List<Cambio> lote) throws IOException, ErrorNube {
        ponerALaHora(lote, nube.desfaseReloj());
        ArrayNode cambios = json.createArrayNode();
        lote.forEach(cambio -> cambios.addAll(cambio.filas()));
        if (lote.size() > 1 && cambios.toString().length() > LETRAS_POR_ENVIO) {
            return enviarPorMitades(nube, lote);
        }
        try {
            nube.rpc("subir_cambios", json.createObjectNode().set("p_cambios", cambios));
        } catch (ErrorNube e) {
            // Un registro que la nube no puede procesar también responde «error del servidor»: si ella contesta lo
            // demás, se aparta ese registro en vez de detener todo lo que falta por subir.
            boolean delServidor = e.estado() == 413 || e.estado() >= 500;
            if (e instanceof CuentaDeCajaInvalida || !e.esDeLosDatos() && !(delServidor && responde(nube))) {
                throw e;
            }
            if (lote.size() == 1) {
                Cambio rechazado = lote.getFirst();
                log.warn("La nube rechazó el cambio {} de {}: {}", rechazado.outboxId(),
                        rechazado.filas().getFirst().path("tabla").asText(), e.getMessage());
                faltabaPadre |= PADRE_FALTANTE.matcher(String.valueOf(e.getMessage())).find();
                Padres faltantes = padresFaltantes(nube, rechazado, e.getMessage());
                database.enTransaccion(c -> {
                    outbox.marcarError(c, rechazado.outboxId(), e.getMessage());
                    for (String id : faltantes.ids()) {
                        outbox.encolarPadre(c, faltantes.tabla(), id, Tiempo.ahora());
                    }
                    return null;
                });
                fallasSeguidas = delServidor ? fallasSeguidas + 1 : 0;
                if (fallasSeguidas >= FALLAS_SEGUIDAS) {
                    throw e;
                }
                return 0;
            }
            return enviarPorMitades(nube, lote);
        }
        fallasSeguidas = 0;
        database.enTransaccion(c -> {
            outbox.marcarEnviados(c, ids(lote), Tiempo.ahora());
            for (Cambio cambio : lote) {
                for (ObjectNode f : cambio.filas()) {
                    versiones.anotar(c, f.path("tabla").asText(), f.path("fila").path("id").asText(),
                            f.path("fila").path("actualizado_en").asText(null));
                }
            }
            return null;
        });
        return lote.size();
    }

    /**
     * Con la hora de la computadora mal puesta, la nube creería que un cambio de ahora es viejo (y lo ignoraría) o que es
     * del futuro (y ganaría siempre): se manda con la hora buena.
     */
    private static void ponerALaHora(List<Cambio> lote, Duration desfase) {
        if (desfase.isZero()) {
            return;
        }
        for (Cambio cambio : lote) {
            for (ObjectNode f : cambio.filas()) {
                String fecha = f.path("fila").path("actualizado_en").asText(null);
                // Lo que no se ha tocado aquí conserva su fecha; y al partir un lote no se corrige dos veces.
                if (fecha == null || fecha.equals(f.path("base").asText(null)) || cambio.aLaHora().contains(f)) {
                    continue;
                }
                ((ObjectNode) f.get("fila")).put("actualizado_en", Tiempo.formatear(Tiempo.leer(fecha).minus(desfase)));
                cambio.aLaHora().add(f);
            }
        }
    }

    private int enviarPorMitades(Nube nube, List<Cambio> lote) throws IOException, ErrorNube {
        int mitad = lote.size() / 2;
        return enviar(nube, lote.subList(0, mitad)) + enviar(nube, lote.subList(mitad, lote.size()));
    }

    /** La nube contesta una consulta sencilla: lo que falla es el envío, no todo el servicio. */
    private boolean responde(Nube nube) throws IOException {
        if (nubeResponde == null) {
            try {
                nube.consultar("sucursales?select=id&id=eq.00000000-0000-0000-0000-000000000000");
                nubeResponde = true;
            } catch (ErrorNube e) {
                nubeResponde = false;
            }
        }
        return nubeResponde;
    }

    /** Registros de {@code tabla} que la nube no tiene y la caja sí: se vuelven a subir. */
    record Padres(String tabla, List<String> ids) {
        static final Padres NINGUNO = new Padres(null, List.of());
    }

    /**
     * Si la nube rechazó el cambio porque le falta el registro al que apunta (p. ej. una sucursal
     * que se borró a mano en Supabase, pero que esta caja tiene y ya había subido), devuelve esos
     * registros para volver a encolarlos: en la siguiente vuelta viajan junto con el cambio. Solo se
     * reenvían los que de verdad faltan en la nube, para no pisar una versión más nueva.
     */
    private Padres padresFaltantes(Nube nube, Cambio rechazado, String error) throws IOException {
        Matcher m = PADRE_FALTANTE.matcher(String.valueOf(error));
        if (!m.find() || !TablasNube.seSincroniza(m.group(2))) {
            return Padres.NINGUNO;
        }
        String hija = m.group(1);
        String padre = m.group(2);
        String llave = TablasNube.llave(padre);
        List<String> referidos = database.con(c -> {
            List<String> columnas = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT \"from\" FROM pragma_foreign_key_list(?) WHERE \"table\" = ? COLLATE NOCASE")) {
                ps.setString(1, hija);
                ps.setString(2, padre);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        columnas.add(rs.getString(1));
                    }
                }
            }
            Set<String> valores = new LinkedHashSet<>();
            for (ObjectNode cambio : rechazado.filas()) {
                if (cambio.path("tabla").asText().equals(hija)) {
                    for (String columna : columnas) {
                        String valor = cambio.path("fila").path(columna).asText(null);
                        if (valor != null && !valor.isBlank() && existe(c, padre, llave, valor)) {
                            valores.add(valor);
                        }
                    }
                }
            }
            return new ArrayList<>(valores);
        });
        if (referidos.isEmpty()) {
            return Padres.NINGUNO;
        }
        Set<String> enLaNube = new HashSet<>();
        try {
            nube.consultar(padre + "?select=" + llave + "&" + llave + "=in.(" + String.join(",", referidos) + ")")
                    .forEach(fila -> enLaNube.add(fila.path(llave).asText()));
        } catch (ErrorNube e) {
            log.warn("No se pudo revisar si la nube tiene {} {}: {}", padre, referidos, e.getMessage());
            return Padres.NINGUNO;
        }
        List<String> faltan = referidos.stream().filter(id -> !enLaNube.contains(id)).toList();
        if (!faltan.isEmpty()) {
            log.warn("A la nube le falta {} {} (lo usa {}): se vuelve a subir desde la caja", padre, faltan, hija);
        }
        return new Padres(padre, faltan);
    }

    private static boolean existe(Connection c, String tabla, String llave, String valor) throws SQLException {
        // tabla y llave vienen de TablasNube, no de datos.
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + tabla + " WHERE " + llave + " = ?")) {
            ps.setString(1, valor);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static List<Long> ids(List<Cambio> lote) {
        return lote.stream().map(Cambio::outboxId).toList();
    }
}
