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
    private static final long SALTO_FOLIOS = 1000;

    private final Database database;
    private final Path carpeta;
    private volatile Exception falla;

    public Respaldos(Database database, Path carpeta) {
        this.database = database;
        this.carpeta = carpeta;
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
            respaldar();
            depurar();
            falla = null;
        } catch (Exception e) {
            falla = e;
            // Un respaldo fallido no debe impedir que la caja opere.
            log.warn("No se pudo crear el respaldo automático", e);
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
            Path nueva = base.resolveSibling(base.getFileName() + ".restaurando");
            Files.copy(copia, nueva, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            // Antes de ponerla en su lugar: si se va la luz a la mitad, no queda una base que repita folios.
            saltarFolios(nueva, SALTO_FOLIOS * (1 + vecesRestaurada(base, carpeta)));
            String marca = "danada_" + LocalDateTime.now().format(FORMATO) + "_";
            // Con los archivos auxiliares de la base dañada, la restaurada también se dañaría.
            for (String fin : new String[] {"", "-wal", "-shm"}) {
                Path viejo = base.resolveSibling(base.getFileName() + fin);
                if (Files.exists(viejo)) {
                    Files.move(viejo, carpeta.resolve(marca + viejo.getFileName()));
                }
            }
            Files.move(nueva, base);
            String fecha = copia.getFileName().toString().replaceAll("\\D+(\\d{8}_\\d{6}).*", "$1");
            log.warn("La base estaba dañada: se puso el respaldo {}", copia);
            return java.util.Optional.of(LocalDateTime.parse(fecha, FORMATO));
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
        java.util.Set<java.time.LocalDate> semanas = new java.util.HashSet<>();
        for (Path viejo : existentes.subList(Math.min(RECIENTES, existentes.size()), existentes.size())) {
            java.time.LocalDate lunes = java.time.LocalDate.parse(viejo.getFileName().toString().substring(10, 18),
                            DateTimeFormatter.BASIC_ISO_DATE)
                    .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            // Vienen de la más nueva a la más vieja: de cada semana se queda la última.
            if (semanas.size() >= SEMANAS || !semanas.add(lunes)) {
                Files.deleteIfExists(viejo);
            }
        }
    }
}
