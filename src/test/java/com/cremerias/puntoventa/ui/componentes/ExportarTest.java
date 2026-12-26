package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExportarTest {

    @Test
    void elArchivoExportadoSeAbreEnWindowsYEnMac() {
        assertEquals(List.of("cmd", "/c", "start", "", "C:\\ventas.csv"),
                BarraHerramientas.ordenAbrir("Windows 11", "C:\\ventas.csv"));
        assertEquals(List.of("open", "/tmp/ventas.csv"), BarraHerramientas.ordenAbrir("Mac OS X", "/tmp/ventas.csv"));
        assertEquals(List.of("xdg-open", "/tmp/ventas.csv"), BarraHerramientas.ordenAbrir("Linux", "/tmp/ventas.csv"));
    }
}
