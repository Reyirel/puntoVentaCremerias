package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.db.DatabaseException;
import com.cremerias.puntoventa.sync.ErrorNube;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ErroresTest {

    @Test
    void losMensajesDelSistemaPasanTalCual() {
        assertEquals("No hay existencia suficiente de Queso Oaxaca.",
                Errores.mensaje(new IllegalStateException("No hay existencia suficiente de Queso Oaxaca.")));
    }

    @Test
    void loDeLaBaseDeDatosSeDiceEnPalabras() {
        assertEquals(Errores.REPETIDO, Errores.mensaje(new DatabaseException("Error en la base de datos local",
                new SQLException("[SQLITE_CONSTRAINT_UNIQUE] A UNIQUE constraint failed (UNIQUE constraint failed: productos.codigo)"))));
        assertEquals(Errores.LIGADO, Errores.mensaje(new DatabaseException("Error en la base de datos local",
                new SQLException("[SQLITE_CONSTRAINT_FOREIGNKEY] FOREIGN KEY constraint failed"))));
        assertEquals(Errores.DATO_INVALIDO, Errores.mensaje(new SQLException("CHECK constraint failed: cantidad > 0")));
        assertEquals(Errores.OCUPADA, Errores.mensaje(new SQLException("[SQLITE_BUSY] The database file is locked")));
    }

    /** Un disco lleno de verdad (la base con tope de tamaño): se dice, y lo que iba a medias no queda. */
    @Test
    void sinEspacioSeDiceQuePasoYNoQuedaNadaAMedias(@org.junit.jupiter.api.io.TempDir java.nio.file.Path carpeta) {
        var db = new com.cremerias.puntoventa.db.Database(carpeta.resolve("llena.db"));
        db.con(c -> c.createStatement().executeUpdate("CREATE TABLE t (x BLOB)"));
        DatabaseException e = org.junit.jupiter.api.Assertions.assertThrows(DatabaseException.class, () -> db.enTransaccion(c -> {
            c.createStatement().execute("PRAGMA max_page_count = 4");
            c.createStatement().executeUpdate("INSERT INTO t VALUES (zeroblob(100))");
            return c.createStatement().executeUpdate("INSERT INTO t VALUES (zeroblob(200000))");
        }));
        assertEquals(Errores.SIN_ESPACIO, Errores.mensaje(e));
        assertEquals(true, Errores.esDelDisco(e));
        assertEquals(0, db.<Integer>con(c -> c.createStatement().executeQuery("SELECT COUNT(*) FROM t").getInt(1)));
        for (String m : java.util.List.of("There is not enough space on the disk", "No space left on device",
                "Espacio en disco insuficiente")) {
            assertEquals(Errores.SIN_ESPACIO, Errores.mensaje(new java.io.UncheckedIOException(new java.io.IOException(m))));
        }
        assertEquals(Errores.SIN_ESCRITURA, Errores.mensaje(new SQLException("[SQLITE_READONLY] Attempt to write a readonly database")));
        assertEquals(Errores.FALLO_DISCO, Errores.mensaje(new SQLException("[SQLITE_IOERR_WRITE] disk I/O error")));
        assertEquals(false, Errores.esDelDisco(new SQLException("[SQLITE_BUSY] The database file is locked")));
    }

    @Test
    void sinInternetDiceQueHacer() {
        assertEquals(Errores.SIN_CONEXION, Errores.mensaje(new RuntimeException(new java.net.ConnectException("Connection refused"))));
        assertEquals(Errores.TARDO, Errores.mensaje(new java.net.http.HttpTimeoutException("request timed out")));
    }

    @Test
    void laNubeSeTraduceSalvoSusPropiosMensajes() {
        assertEquals(Errores.SIN_PERMISO, Errores.mensaje(new ErrorNube(403, "new row violates row-level security policy for table \"rutas\"")));
        assertEquals(Errores.REPETIDO, Errores.mensaje(new ErrorNube(409, "duplicate key value violates unique constraint \"rutas_prefijo_key\"")));
        assertEquals(Errores.SESION, Errores.mensaje(new ErrorNube(401, "JWT expired")));
        assertEquals("Ese PIN no es válido: deben ser 4 números.", Errores.mensaje(new ErrorNube(400, "Ese PIN no es válido: deben ser 4 números.")));
    }

    @Test
    void loTecnicoQueNoSeReconoceNoSeEnsena() {
        assertEquals(Errores.GENERICO, Errores.mensaje(new NullPointerException("Cannot invoke \"String.trim()\" because \"s\" is null")));
        assertEquals(Errores.GENERICO, Errores.mensaje(new RuntimeException("java.lang.IllegalArgumentException: bad")));
        assertEquals(Errores.GENERICO, Errores.mensaje(new RuntimeException((String) null)));
    }
}
