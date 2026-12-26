package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Unidad;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Al capturar, la presentación dice cuánto trae una sola vez y en su unidad. */
class FormatosTest {

    @Test
    void laPresentacionDiceCuantoTrae() {
        assertEquals("Caja (12 pzas)", texto("Caja", "12", Unidad.PZA));
        assertEquals("Medio kilo (500 g)", texto("Medio kilo", "0.5", Unidad.KG));
        assertEquals("Paquete 2 (24 pzas)", texto("Paquete 2", "24", Unidad.PZA));
        assertEquals("Caja 120 (12 pzas)", texto("Caja 120", "12", Unidad.PZA));
    }

    @Test
    void noRepiteLoQueElNombreYaDice() {
        assertEquals("Caja 12 pzas", texto("Caja 12 pzas", "12", Unidad.PZA));
        assertEquals("Bola 1 kg", texto("Bola 1 kg", "1.0", Unidad.KG));
        assertEquals("Pieza 400 g", texto("Pieza 400 g", "0.4", Unidad.KG));
        assertEquals("Pieza", texto("Pieza", "1", Unidad.PZA));
    }

    @Test
    void aGranelSeCuentaPorKilo() {
        assertEquals("A granel (por kilo)", Formatos.presentacion(granel("A granel"), Unidad.KG));
        assertEquals("Kilo", Formatos.presentacion(granel("Kilo"), Unidad.KG));
        assertEquals("Venta por KG", Formatos.presentacion(granel("Venta por KG"), Unidad.KG));
    }

    @Test
    void unSoloDiaNoRepiteLaFecha() {
        LocalDate navidad = LocalDate.of(2026, 12, 25);
        String fecha = Formatos.FECHA_CORTA.format(navidad);
        assertEquals(fecha, Formatos.periodo(navidad, navidad));
        assertEquals(Formatos.FECHA_CORTA.format(navidad.withDayOfMonth(1)) + " – " + fecha,
                Formatos.periodo(navidad.withDayOfMonth(1), navidad));
        assertEquals("", Formatos.periodo(null, navidad));
    }

    private static String texto(String nombre, String factor, Unidad unidad) {
        return Formatos.presentacion(new Presentacion("pr", "p", nombre, false, new BigDecimal(factor), null, true, true), unidad);
    }

    private static Presentacion granel(String nombre) {
        return new Presentacion("pr", "p", nombre, true, BigDecimal.ONE, null, true, true);
    }
}
