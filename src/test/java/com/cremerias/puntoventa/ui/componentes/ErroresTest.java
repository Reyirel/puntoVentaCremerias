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
