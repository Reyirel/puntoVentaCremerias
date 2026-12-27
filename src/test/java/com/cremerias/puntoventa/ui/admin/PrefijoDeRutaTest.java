package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PrefijoDeRutaTest {

    @Test
    void saleDelNombreYNoSeRepite() {
        assertEquals("RNORTE", RutasPagina.prefijoPara("Ruta Norte", List.of()));
        assertEquals("RNORTE2", RutasPagina.prefijoPara("Ruta Norte", List.of("RNORTE")));
        assertEquals("CAMION", RutasPagina.prefijoPara("Camión", List.of()));
        assertEquals("", RutasPagina.prefijoPara("  ", List.of()));
    }
}
