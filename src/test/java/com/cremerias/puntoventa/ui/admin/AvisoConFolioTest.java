package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** El folio se dice cuando es de mercancía o de dinero; al dar de alta algo solo estorba. */
class AvisoConFolioTest {

    @Test
    void soloLosMovimientosDicenSuFolio() {
        assertEquals("Ajuste registrado · Folio AJU-1A2B-000001",
                AdminContexto.conFolio("Ajuste registrado", "AJU-1A2B-000001"));
        assertEquals("Producto creado: Queso", AdminContexto.conFolio("Producto creado: Queso", "PRD-1A2B-000001"));
        assertEquals("Sucursal creada: Norte", AdminContexto.conFolio("Sucursal creada: Norte", "SUC-1A2B-000001"));
        assertEquals("Listo", AdminContexto.conFolio("Listo", null));
    }
}
