package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** En Productos, una búsqueda sin resultados que es un código de barras ofrece darlo de alta con él. */
class CodigoDeBarrasTest {

    @Test
    void soloLosCodigosDelLectorCuentanComoCodigoDeBarras() {
        assertTrue(ProductosPagina.esCodigoDeBarras("7501055300075"));
        assertTrue(ProductosPagina.esCodigoDeBarras(" 750105 "));
        assertFalse(ProductosPagina.esCodigoDeBarras("201"));
        assertFalse(ProductosPagina.esCodigoDeBarras("queso"));
        assertFalse(ProductosPagina.esCodigoDeBarras(null));
    }
}
