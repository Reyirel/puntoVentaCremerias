package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Código que se propone al escribir el nombre de una sucursal: la palabra que la distingue, sin repetirse. */
class SugerirCodigoTest {

    @Test
    void tomaLaPalabraQueDistingueALaSucursal() {
        assertEquals("ESPERANZA", SucursalesPagina.sugerirCodigo("Cremería La Esperanza", List.of()));
        assertEquals("CENTRO", SucursalesPagina.sugerirCodigo("  centro ", List.of()));
        assertEquals("NINO", SucursalesPagina.sugerirCodigo("Abarrotes El Niño", List.of()));
        assertEquals("CREMERIA", SucursalesPagina.sugerirCodigo("Cremería", List.of())); // no hay otra palabra
        assertEquals("", SucursalesPagina.sugerirCodigo("   ", List.of()));
    }

    @Test
    void siYaSeUsaLeAgregaUnNumero() {
        assertEquals("CENTRO2", SucursalesPagina.sugerirCodigo("Centro", List.of("CENTRO")));
        assertEquals("CENTRO3", SucursalesPagina.sugerirCodigo("Centro", List.of("CENTRO", "CENTRO2")));
    }

    @Test
    void siempreCumpleLoQueSeLePideAUnCodigo() {
        String codigo = SucursalesPagina.sugerirCodigo("Tlalnepantla de Baz", List.of("TLALNEPANT"));
        assertTrue(codigo.matches("[A-Z0-9]{2,12}"), codigo);
    }
}
