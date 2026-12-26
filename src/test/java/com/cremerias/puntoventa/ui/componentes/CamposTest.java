package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** «2,5» son dos y medio, no veinticinco. */
class CamposTest {

    @Test
    void laComaValeComoPunto() {
        assertEquals(".", Campos.numero(",", 3));
        assertEquals("2.5", Campos.numero("2,5", 3));
        assertEquals("12.50", Campos.numero("12,50", 2));
    }

    @Test
    void alPegarSeQuitanElSignoYLosMiles() {
        assertEquals("1250.50", Campos.numero("$1,250.50", 2));
        assertEquals("1250", Campos.numero(" 1,250 ", 0));
        assertEquals("1234567", Campos.numero("1,234,567", 2));
    }

    @Test
    void enCamposEnterosLaComaSigueSinEntrar() {
        assertEquals(",", Campos.numero(",", 0));
    }
}
