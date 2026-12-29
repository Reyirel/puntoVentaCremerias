package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FolioTest {

    @Test
    void unFolioTraeNumerosYNoEspacios() {
        assertTrue(RutasPagina.pareceFolio("R12-0045"));
        assertFalse(RutasPagina.pareceFolio("Ruta 12"));
        assertFalse(RutasPagina.pareceFolio("Juan"));
        assertFalse(RutasPagina.pareceFolio("R1"));
    }
}
