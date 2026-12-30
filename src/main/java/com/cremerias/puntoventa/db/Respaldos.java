package com.cremerias.puntoventa.db;

import com.cremerias.puntoventa.repository.ContadorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Copias de seguridad automáticas de la base local, para no depender solo de la nube.
 * Se crea una al iniciar si la última tiene más de un día y se conservan las más recientes y una por semana.
 */
public class Respaldos {

    private static final Logger log = LoggerFactory.getLogger(Respaldos.class);
    private static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final Duration FRECUENCIA = Duration.ofHours(24);
    /** Copias completas en el mismo disco: las de estos días y una por semana del último mes. */
    private static final int RECIENTES = 7;
    private static final int SEMANAS = 4;
    /**
     * Desde este tamaño, revisar y copiar la base ya no se hace antes de abrir: con decenas de tiendas pesa gigas y la
     * caja tardaría minutos en dejar entrar. Se hace un rato después, mientras se trabaja, y se guardan menos copias.
     */
    static final long GRANDE = 500L * 1024 * 1024;
    private static final int RECIENTES_GRANDE = 3;
    private static final int SEMANAS_GRANDE = 2;
    /** Aunque falte lugar en el disco, las copias más nuevas no se quitan. */
    private static final int MINIMAS = 2;
    /** Señal de que la revisión de fondo encontró la base dañada: al volver a abrir se ofrece el respaldo. */
    private static final String REVISAR = "revisar_al_abrir";
    private static final long SALTO_FOLIOS = 1000;

    private final Database database;
    private final Path carpeta;
    private final long grande;
    private volatile Exception falla;

    public Respaldos(Database database, Path carpeta) {
        this(database, carpeta, GRANDE);
    }

    /** @param grande desde cuántos bytes la base se revisa y se copia ya con la caja abierta */
    Respaldos(Database database, Path carpeta, long grande) {
        this.database = database;
        this.carpeta = carpeta;
        this.grande = grande;
    }

    /** Pesa tanto que revisarla y copiarla antes de abrir haría esperar a quien va a cobrar. */
    public boolean esGrande() {
        try {
            return Files.size(database.archivo()) >= grande;
        } catch (IOException e) {
            return false;
        }
    }

    /** Lo que se hace antes de abrir. Con una base grande solo se revisa si la última revisión de fondo la encontró mal. */
    public void revisarAlAbrir() throws IOException {
        Path marca = carpeta.resolve(REVISAR);
        if (esGrande() && !Files.exists(marca)) {
            return;
        }
        exigirSana(database.archivo());
        Files.deleteIfExists(marca);
    }

    public void respaldarSiCorresponde() {
        try {
            List<Path> existentes = deVerdad();
            if (!existentes.isEmpty()) {
                Instant ultimo = Files.getLastModifiedTime(existentes.getFirst()).toInstant();
                Duration hace = Duration.between(ultimo, Instant.now());
                // Un respaldo «del futuro» es que el reloj estuvo mal: no debe detener los siguientes.
                if (!hace.isNegative() && hace.compareTo(FRECUENCIA) < 0) {
                    return;
                }
            }
            // También antes: con el disco lleno, quitar las que sobran es lo que hace lugar.
            depurar();
            hacerLugar();
            if (esGrande()) {
                exigirSana(database.archivo());
            }
            respaldar();
            depurar();
            falla = null;
        } catch (Exception e) {
            falla = e;
            if (estaDanada(e)) {
                anotarDano();
            }
            // Un respaldo fallido no debe impedir que la caja opere.
            log.warn("No se pudo crear el respaldo automático", e);
        }
    }

    private void anotarDano() {
        try {
            Files.writeString(carpeta.resolve(REVISAR), "");
        } catch (IOException e) {
            log.warn("No se pudo anotar que la base está dañada", e);
        }
    }

    /** Si la copia de hoy no cabe, se quitan las más viejas: la de hoy sirve más. */
    private void hacerLugar() throws IOException {
        List<Path> existentes = deVerdad();
        long hacenFalta = Files.size(database.archivo()) / 10 * 11;
        for (int i = existentes.size() - 1; i >= MINIMAS && Files.getFileStore(carpeta).getUsableSpace() < hacenFalta; i--) {
            Files.deleteIfExists(existentes.get(i));
            log.warn("Se quitó el respaldo {} para hacer lugar al de hoy", existentes.get(i));
        }
    }

    public Path respaldar() {
        Path destino = carpeta.resolve("cremerias_" + LocalDateTime.now().format(FORMATO) + ".db");
        // Se escribe con otro nombre y se renombra al terminar: una copia a medias (se fue la luz, se llenó el
        // disco) no debe contar como el último respaldo.
        Path parcial = carpeta.resolve("respaldo_en_curso.tmp");
        try {
            Files.deleteIfExists(parcial);
            database.con(conexion -> {
                try (Statement st = conexion.createStatement()) {
                    st.execute("VACUUM INTO '" + parcial.toAbsolutePath().toString().replace("'", "''") + "'");
                }
                return null;
            });
            // Que de verdad quede escrito en el disco antes de contarlo: si se va la luz, no debe quedar vacío.
            try (var canal = java.nio.channels.FileChannel.open(parcial, java.nio.file.StandardOpenOption.WRITE)) {
                canal.force(true);
            }
            Files.move(parcial, destino);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo guardar el respaldo", e);
        } finally {
            try {
                // Una copia a medias también ocupa lugar.
                Files.deleteIfExists(parcial);
            } catch (IOException e) {
                log.warn("No se pudo quitar la copia a medias", e);
            }
        }
        log.info("Respaldo creado en {}", destino);
        return destino;
    }

    /** Cuándo se hizo el último respaldo, o vacío si no hay ninguno. */
    public java.util.Optional<Instant> ultimo() {
        try {
            List<Path> existentes = deVerdad();
            return existentes.isEmpty() ? java.util.Optional.empty()
                    : java.util.Optional.of(Files.getLastModifiedTime(existentes.getFirst()).toInstant());
        } catch (IOException e) {
            return java.util.Optional.empty();
        }
    }

    /** Por qué no se ha podido respaldar y qué hacer, para quien administra. */
    public String causa() {
        try {
            if (falla != null && estaDanada(falla)) {
                return "Su archivo de datos está dañado: cierra la caja, vuelve a abrirla y usa el último respaldo.";
            }
            if (Files.getFileStore(carpeta).getUsableSpace() < Files.size(database.archivo()) * 11 / 10) {
                return "Su disco está casi lleno: borra lo que ya no sirva en esa computadora.";
            }
        } catch (IOException e) {
            log.warn("No se pudo ver cuánto lugar queda para los respaldos", e);
        }
        return "Pide a quien instala el sistema que revise esa computadora.";
    }

    /** Antes de actualizar la base se guarda una copia aunque haya otra de hoy: es la que sirve si algo sale mal. */
    public void respaldarAntesDeActualizar() {
        try {
            respaldar();
            depurar();
        } catch (Exception e) {
            log.warn("No se pudo crear el respaldo antes de actualizar la base", e);
        }
    }

    /** La base abre, pero una parte está dañada: se puede seguir un rato, pero ya no se respalda. */
    public static class DanoParcial extends RuntimeException {
        DanoParcial(String detalle) {
            super("SQLITE_CORRUPT: " + detalle);
        }
    }

    /**
     * Revisa el archivo al arrancar: con unas páginas dañadas la caja abría como si nada y los respaldos fallaban
     * en silencio, hasta que un día ya no se podía leer.
     */
    public static void exigirSana(Path base) {
        try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + base.toAbsolutePath());
             var st = c.createStatement(); var rs = st.executeQuery("PRAGMA quick_check(1)")) {
            String r = rs.next() ? rs.getString(1) : "ok";
            if (!"ok".equalsIgnoreCase(r)) {
                throw new DanoParcial(r);
            }
        } catch (java.sql.SQLException e) {
            if (String.valueOf(e.getMessage()).contains("SQLITE_NOTADB")) {
                // Ya ni abre: no se ofrece «Seguir por ahora».
                throw new IllegalStateException(e);
            }
            if (estaDanada(e)) {
                throw new DanoParcial(e.getMessage());
            }
            // Ocupada o sin permiso: no es un daño, y al abrirla se verá qué pasa.
            log.warn("No se pudo revisar la base al arrancar", e);
        }
    }

    /** Si el problema es que el archivo de la base se dañó (se fue la luz, falló el disco). */
    public static boolean estaDanada(Throwable e) {
        for (Throwable x = e; x != null; x = x.getCause()) {
            String m = String.valueOf(x.getMessage());
            if (m.contains("SQLITE_CORRUPT") || m.contains("SQLITE_NOTADB")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Pone el respaldo sano más reciente en lugar de la base dañada, que se guarda aparte por si se puede rescatar.
     *
     * @return de cuándo es el respaldo, o vacío si no hay ninguno que sirva (y entonces no se toca nada)
     */
    public static java.util.Optional<LocalDateTime> restaurar(Path base, Path carpeta) throws IOException {
        for (Path copia : new Respaldos(null, carpeta).deVerdad()) {
            if (!sana(copia)) {
                continue;
            }
            String fecha = copia.getFileName().toString().replaceAll("\\D+(\\d{8}_\\d{6}).*", "$1");
            Path nueva = base.resolveSibling(base.getFileName() + ".restaurando");
            Files.copy(copia, nueva, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            // Antes de ponerla en su lugar: si se va la luz a la mitad, no queda una base que repita folios.
            saltarFolios(nueva, SALTO_FOLIOS * (1 + vecesRestaurada(base, carpeta)));
            try (var canal = java.nio.channels.FileChannel.open(nueva, java.nio.file.StandardOpenOption.WRITE)) {
                canal.force(true);
            }
            // Con este nombre ya está completa: si se va la luz de aquí en adelante, al abrir se termina de poner.
            Path lista = base.resolveSibling(base.getFileName() + LISTA + fecha);
            Files.move(nueva, lista, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            apartarDanada(base, carpeta, lista);
            Files.move(lista, base);
            log.warn("La base estaba dañada: se puso el respaldo {}", copia);
            return java.util.Optional.of(LocalDateTime.parse(fecha, FORMATO));
        }
        return java.util.Optional.empty();
    }

    private static final String LISTA = ".lista_";

    /**
     * Guarda aparte la base dañada con sus archivos auxiliares (con ellos la restaurada también se dañaría). La base
     * va al final, y si Windows no deja mover uno (lo tiene otro programa) todo regresa a su lugar.
     */
    private static void apartarDanada(Path base, Path carpeta, Path lista) throws IOException {
        String marca = "danada_" + LocalDateTime.now().format(FORMATO) + "_";
        java.util.Deque<Path[]> movidos = new java.util.ArrayDeque<>();
        try {
            for (String fin : new String[] {"-wal", "-shm", ""}) {
                Path viejo = base.resolveSibling(base.getFileName() + fin);
                Path aparte = carpeta.resolve(marca + viejo.getFileName());
                if (Files.exists(viejo)) {
                    Files.move(viejo, aparte);
                    movidos.push(new Path[] {viejo, aparte});
                } else if (fin.isEmpty()) {
                    // No había base: la marca cuenta esta restauración, para que los folios salten más la próxima vez.
                    Files.createFile(aparte);
                }
            }
        } catch (IOException e) {
            for (Path[] m : movidos) {
                try {
                    Files.move(m[1], m[0]);
                } catch (IOException x) {
                    e.addSuppressed(x);
                }
            }
            Files.deleteIfExists(lista);
            throw e;
        }
    }

    /** Falta el archivo de la caja, pero hay respaldos: abrir una vacía escondería que algo se perdió. */
    public static class FaltaBase extends RuntimeException {
        FaltaBase() {
            super("No está el archivo donde la caja guarda sus datos.");
        }
    }

    /**
     * Al arrancar, antes de abrir la base: si al poner un respaldo se fue la luz a la mitad, lo termina de poner.
     *
     * @return de cuándo es el respaldo que se terminó de poner, si había uno
     */
    public static java.util.Optional<LocalDateTime> terminarRestauracion(Path base, Path carpeta) throws IOException {
        List<Path> listas;
        try (Stream<Path> archivos = Files.list(base.toAbsolutePath().getParent())) {
            listas = archivos.filter(p -> p.getFileName().toString().startsWith(base.getFileName() + LISTA))
                    .filter(p -> !p.getFileName().toString().matches(".*-(wal|shm|journal)"))
                    .sorted(Comparator.reverseOrder()).toList();
        }
        if (!Files.exists(base)) {
            for (Path lista : listas) {
                if (sana(lista)) {
                    Files.move(lista, base);
                    log.warn("Se terminó de poner el respaldo {}", lista);
                    return java.util.Optional.of(LocalDateTime.parse(lista.getFileName().toString()
                            .substring((base.getFileName() + LISTA).length()), FORMATO));
                }
            }
            if (new Respaldos(null, carpeta).deVerdad().stream().anyMatch(Respaldos::sana)) {
                throw new FaltaBase();
            }
            return java.util.Optional.empty();
        }
        // La base sigue en su lugar: esa copia quedó de un intento que no se hizo.
        for (Path lista : listas) {
            Files.deleteIfExists(lista);
        }
        return java.util.Optional.empty();
    }

    /**
     * Lo vendido después del respaldo ya tiene folio (y quizá está en la nube): no se vuelven a usar. También salta el
     * punto de partida de los folios que se estrenaron después del respaldo.
     */
    private static void saltarFolios(Path archivo, long salto) throws IOException {
        try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + archivo.toAbsolutePath());
             var st = c.createStatement()) {
            c.setAutoCommit(false);
            st.executeUpdate("INSERT OR IGNORE INTO contadores (clave, valor) VALUES ('" + ContadorRepository.BASE + "', 0)");
            st.executeUpdate("UPDATE contadores SET valor = valor + " + salto);
            c.commit();
        } catch (java.sql.SQLException e) {
            throw new IOException("No se pudieron apartar los folios ya usados", e);
        }
    }

    /** Cada base dañada se guarda aparte: si se pone dos veces el mismo respaldo, la segunda tiene que saltar más. */
    private static long vecesRestaurada(Path base, Path carpeta) throws IOException {
        try (Stream<Path> archivos = Files.list(carpeta)) {
            return archivos.map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith("danada_") && n.endsWith("_" + base.getFileName())).count();
        }
    }

    private static boolean sana(Path archivo) {
        try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + archivo.toAbsolutePath());
             var st = c.createStatement(); var rs = st.executeQuery("PRAGMA quick_check")) {
            if (!rs.next() || !"ok".equalsIgnoreCase(rs.getString(1))) {
                return false;
            }
        } catch (java.sql.SQLException e) {
            return false;
        }
        // Un archivo vacío también «está bien» para SQLite: tiene que traer las tablas de la caja.
        try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + archivo.toAbsolutePath());
             var st = c.createStatement(); var rs = st.executeQuery(
                     "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN ('contadores', 'usuarios')")) {
            return rs.next() && rs.getInt(1) == 2;
        } catch (java.sql.SQLException e) {
            return false;
        }
    }

    private List<Path> listar() throws IOException {
        if (!Files.isDirectory(carpeta)) {
            return List.of();
        }
        try (Stream<Path> archivos = Files.list(carpeta)) {
            return archivos
                    .filter(p -> p.getFileName().toString().matches("cremerias_\\d{8}_\\d{6}\\.db"))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                    .toList();
        }
    }

    /** Sin los «del futuro» (el reloj estuvo mal): contarlos haría borrar los buenos. */
    private List<Path> deVerdad() throws IOException {
        String ahora = "cremerias_" + LocalDateTime.now().plusMinutes(1).format(FORMATO);
        return listar().stream().filter(p -> p.getFileName().toString().compareTo(ahora) <= 0).toList();
    }

    private void depurar() throws IOException {
        List<Path> existentes = deVerdad();
        int recientes = esGrande() ? RECIENTES_GRANDE : RECIENTES;
        int guardar = esGrande() ? SEMANAS_GRANDE : SEMANAS;
        java.util.Set<java.time.LocalDate> semanas = new java.util.HashSet<>();
        for (Path viejo : existentes.subList(Math.min(recientes, existentes.size()), existentes.size())) {
            java.time.LocalDate lunes = java.time.LocalDate.parse(viejo.getFileName().toString().substring(10, 18),
                            DateTimeFormatter.BASIC_ISO_DATE)
                    .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            // Vienen de la más nueva a la más vieja: de cada semana se queda la última.
            if (semanas.size() >= guardar || !semanas.add(lunes)) {
                Files.deleteIfExists(viejo);
            }
        }
    }
}
