package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.repository.ConfigLocalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Animaciones en automático: la caja se pone tranquila sola cuando la computadora no las aguanta. */
class MovimientoTest {

    private static final LocalDate HOY = LocalDate.of(2026, 12, 29);

    @TempDir
    Path carpeta;
    private Database db;
    private PreferenciasService preferencias;

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("caja.db"));
        new Migraciones(db).aplicar();
        preferencias = new PreferenciasService(db);
    }

    @Test
    void unaVezTrabadaNoBastaDosSeguidasSi() {
        assertFalse(preferencias.seVeTrabado(HOY));
        preferencias.anotarMovimiento(false, HOY);
        assertFalse(preferencias.seVeTrabado(HOY));
        preferencias.anotarMovimiento(false, HOY);
        assertTrue(preferencias.seVeTrabado(HOY));
    }

    @Test
    void siEntreMedioSeVioBienSeEmpiezaDeNuevo() {
        preferencias.anotarMovimiento(false, HOY);
        preferencias.anotarMovimiento(true, HOY);
        preferencias.anotarMovimiento(false, HOY);
        assertFalse(preferencias.seVeTrabado(HOY));
    }

    @Test
    void aLasDosSemanasSeVuelveAProbarYSiSigueTrabadaBastaUna() {
        preferencias.anotarMovimiento(false, HOY);
        preferencias.anotarMovimiento(false, HOY);
        assertTrue(preferencias.seVeTrabado(HOY.plusDays(13)));
        assertFalse(preferencias.seVeTrabado(HOY.plusDays(14)));
        preferencias.anotarMovimiento(false, HOY.plusDays(14));
        assertTrue(preferencias.seVeTrabado(HOY.plusDays(15)));
    }

    @Test
    void loQueEligeLaPersonaMandaYAutomaticoLoOlvida() {
        assertEquals(Optional.empty(), preferencias.movimientoElegido());
        preferencias.anotarMovimiento(false, LocalDate.now());
        preferencias.anotarMovimiento(false, LocalDate.now());
        preferencias.guardarMovimientoReducido(false);
        assertEquals(Optional.of(false), preferencias.movimientoElegido());
        assertFalse(preferencias.movimientoReducido());
        preferencias.movimientoAutomatico();
        assertEquals(Optional.empty(), preferencias.movimientoElegido());
        assertFalse(preferencias.seVeTrabado(LocalDate.now()));
    }

    @Test
    void unDatoEstropeadoNoImpideEntrar() {
        ConfigLocalRepository config = new ConfigLocalRepository();
        db.con(c -> {
            config.guardar(c, ConfigLocalRepository.MOVIMIENTO_TRABADO, "basura");
            return null;
        });
        assertFalse(preferencias.seVeTrabado(HOY));
    }
}
