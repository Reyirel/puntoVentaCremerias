package com.cremerias.puntoventa.db;

import org.sqlite.SQLiteConfig;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Acceso a la base de datos local SQLite.
 *
 * <p>Configurada para no perder datos aunque se vaya la luz o el internet:
 * modo WAL, {@code synchronous=FULL} y llaves foráneas activas.
 */
public class Database {

    private final Path archivo;
    private final SQLiteConfig config;
    private final SQLiteConfig configInmediata;

    /** Cuántas conexiones de lectura se guardan abiertas: las que ocupan a la vez las pantallas y la sincronización. */
    private static final int GUARDADAS = 3;
    private final Deque<Connection> libres = new ArrayDeque<>();
    private boolean reusar;
    /** La transacción de {@link #todoJunto} de este hilo, si hay una. */
    private final ThreadLocal<Connection> juntas = new ThreadLocal<>();

    public Database(Path archivo) {
        this.archivo = archivo;
        this.config = configuracion();
        this.configInmediata = configuracion();
        configInmediata.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
    }

    private static SQLiteConfig configuracion() {
        SQLiteConfig config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        config.setSynchronous(SQLiteConfig.SynchronousMode.FULL);
        config.setBusyTimeout(5_000);
        // 16 MB mientras dura cada consulta (de fábrica son 2): con meses de ventas se relee menos del disco.
        config.setCacheSize(-16_000);
        return config;
    }

    public Path archivo() {
        return archivo;
    }

    public Connection abrir() throws SQLException {
        return config.createConnection("jdbc:sqlite:" + archivo.toAbsolutePath());
    }

    /**
     * Desde aquí las lecturas reutilizan conexiones abiertas: abrir una cuesta más que casi cualquier consulta, y una
     * pantalla de la oficina hace decenas. Guardar sigue abriendo la suya. Se llama ya que la base quedó en su lugar
     * (respaldos y migraciones listos) y se termina con {@link #soltar}.
     */
    public void reusarLecturas() {
        synchronized (libres) {
            reusar = true;
        }
    }

    /** Cierra lo que esté guardado; lo que siga en uso se cierra al terminar. La base se puede seguir usando. */
    public void soltar() {
        synchronized (libres) {
            reusar = false;
            libres.forEach(Database::cerrar);
            libres.clear();
        }
    }

    /** Ejecuta una operación de solo lectura (o de una sola sentencia). */
    public <T> T con(SqlFunction<T> operacion) {
        Connection junta = juntas.get();
        if (junta != null) {
            return enLaJunta(junta, operacion);
        }
        try {
            Connection conexion = tomar();
            boolean bien = false;
            try {
                T resultado = operacion.aplicar(conexion);
                bien = conexion.getAutoCommit();
                return resultado;
            } finally {
                devolver(conexion, bien);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Error en la base de datos local", e);
        }
    }

    private Connection tomar() throws SQLException {
        synchronized (libres) {
            if (!libres.isEmpty()) {
                return libres.pop();
            }
        }
        return abrir();
    }

    /** Una que falló o quedó a medias no se guarda: la siguiente consulta empieza con una limpia. */
    private void devolver(Connection conexion, boolean bien) {
        synchronized (libres) {
            if (bien && reusar && libres.size() < GUARDADAS) {
                libres.push(conexion);
                return;
            }
        }
        cerrar(conexion);
    }

    private static void cerrar(Connection conexion) {
        try {
            conexion.close();
        } catch (SQLException e) {
            // Lo leído ya se leyó: no poder cerrarla no cambia el resultado.
        }
    }

    /**
     * Ejecuta varias sentencias de forma atómica: o se guardan todas o ninguna.
     *
     * <p>Toma el bloqueo de escritura desde el inicio. Con una transacción normal, si lee y luego
     * escribe mientras otra conexión (p. ej. la sincronización) ya guardó algo, SQLite la rechaza
     * al momento ({@code SQLITE_BUSY_SNAPSHOT}) en vez de esperar; así espera su turno.
     */
    public <T> T enTransaccion(SqlFunction<T> operacion) {
        return transaccion(configInmediata, operacion);
    }

    /**
     * Toma el bloqueo de escritura desde el inicio: nadie más escribe mientras dura (lo usa la
     * sincronización para saber qué filas generó ella misma). Hoy es igual a {@link #enTransaccion}.
     */
    public <T> T enTransaccionInmediata(SqlFunction<T> operacion) {
        return transaccion(configInmediata, operacion);
    }

    /**
     * Junta varios guardados en uno: o quedan todos, o ninguno. Lo que se llame adentro, en este mismo hilo,
     * usa la misma transacción. Si uno falla hay que dejar salir el error, para que se deshaga lo demás.
     */
    public <T> T todoJunto(java.util.function.Supplier<T> guardados) {
        if (juntas.get() != null) {
            return guardados.get();
        }
        return enTransaccion(c -> {
            juntas.set(c);
            try {
                return guardados.get();
            } finally {
                juntas.remove();
            }
        });
    }

    private static <T> T enLaJunta(Connection junta, SqlFunction<T> operacion) {
        try {
            return operacion.aplicar(junta);
        } catch (SQLException e) {
            throw new DatabaseException("Error en la base de datos local", e);
        }
    }

    private <T> T transaccion(SQLiteConfig configuracion, SqlFunction<T> operacion) {
        Connection junta = juntas.get();
        if (junta != null) {
            return enLaJunta(junta, operacion);
        }
        try (Connection conexion = configuracion.createConnection("jdbc:sqlite:" + archivo.toAbsolutePath())) {
            conexion.setAutoCommit(false);
            try {
                T resultado = operacion.aplicar(conexion);
                conexion.commit();
                return resultado;
            } catch (SQLException | RuntimeException e) {
                try {
                    conexion.rollback();
                } catch (SQLException yaDeshecha) {
                    // Con el disco lleno SQLite ya la deshizo solo: lo que importa decir es por qué falló.
                    e.addSuppressed(yaDeshecha);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new DatabaseException("Error en la base de datos local", e);
        }
    }
}
