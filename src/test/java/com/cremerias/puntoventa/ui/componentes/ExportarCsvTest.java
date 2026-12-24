package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExportarCsvTest {

    @Test
    void losCamposSeEscapanParaExcel() {
        assertEquals("Bolillo", TablaDatos.campoCsv("Bolillo"));
        assertEquals("", TablaDatos.campoCsv(null));
        assertEquals("\"Queso, Oaxaca\"", TablaDatos.campoCsv("Queso, Oaxaca"));
        assertEquals("\"Crema \"\"de rancho\"\"\"", TablaDatos.campoCsv("Crema \"de rancho\""));
        assertEquals("Línea uno línea dos", TablaDatos.campoCsv("Línea uno\nlínea dos"));
    }

    @Test
    void unTextoQueEmpiezaComoFormulaNoSeEjecutaEnExcel() {
        assertEquals("'=HYPERLINK(1)", TablaDatos.campoCsv("=HYPERLINK(1)"));
        assertEquals("'@SUMA", TablaDatos.campoCsv("@SUMA"));
        assertEquals("-125.50", TablaDatos.campoCsv("-125.50"));
        assertEquals("-3 pzas", TablaDatos.campoCsv("-3 pzas"));
    }
}
