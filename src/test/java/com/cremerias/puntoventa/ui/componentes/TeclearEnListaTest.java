package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TeclearEnListaTest {

    private static final List<String> TIENDAS = List.of("Todas las sucursales", "Almacén (ALM)", "Cremería Centro (CEN)",
            "Cremería Mérida (MER)", "Ruta 12 (R12)");

    @Test
    void saltaALaPalabraQueEmpiezaAsiSinAcentos() {
        assertEquals(3, TeclearEnLista.buscar(TIENDAS, "mer"));
        assertEquals(1, TeclearEnLista.buscar(TIENDAS, "ALM"));
        assertEquals(4, TeclearEnLista.buscar(TIENDAS, "12"));
        assertEquals(2, TeclearEnLista.buscar(TIENDAS, "entro"), "También en medio");
        assertEquals(-1, TeclearEnLista.buscar(TIENDAS, "xyz"));
        assertEquals(-1, TeclearEnLista.buscar(TIENDAS, ""));
    }
}
