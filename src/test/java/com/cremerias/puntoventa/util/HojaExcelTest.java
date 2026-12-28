package com.cremerias.puntoventa.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HojaExcelTest {

    @TempDir
    Path carpeta;

    @Test
    void losImportesSonNumerosYLosCodigosTexto() throws Exception {
        Path archivo = carpeta.resolve("ventas.xlsx");
        HojaExcel.escribir(archivo, "Ventas: hoy/ayer", List.of(List.of("Producto", "Código", "Total"),
                List.of("Crema \"de rancho\" <1 L> & más", "7501055300075", "1234.50"),
                List.of("=SUMA(A1)", "0012", "—"), List.of("Pérdida", "-$1,234.50", "$99.40 / kg")));
        try (ZipFile zip = new ZipFile(archivo.toFile())) {
            for (var parte : zip.stream().toList()) {
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.getInputStream(parte)); // XML válido
            }
            String hoja = new String(zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).readAllBytes(), "UTF-8");
            assertTrue(hoja.contains("<c r=\"C2\" s=\"2\"><v>1234.50</v></c>"));
            assertTrue(hoja.contains(">7501055300075</t>"), "un código de barras no se vuelve 7.50E+12");
            assertTrue(hoja.contains(">0012</t>"), "ni pierde sus ceros");
            assertTrue(hoja.contains(">=SUMA(A1)</t>"), "un texto nunca es una fórmula");
            assertTrue(hoja.contains("<c r=\"B4\" s=\"4\"><v>-1234.50</v></c>"), "el dinero escrito se puede sumar");
            assertTrue(hoja.contains(">$99.40 / kg</t>"));
            assertFalse(hoja.contains("r=\"C3\""), "sin dato, la celda va vacía");
        }
    }

    @Test
    void elReporteDiceQueEsYSusDatosSePuedenSumar() throws Exception {
        Path archivo = carpeta.resolve("reporte.xlsx");
        HojaExcel.reporte(archivo, "Ventas", "Del 1 al 27", List.of(List.of("Producto", "Código", "Existencia", "Total"),
                List.of("Queso", "401", "1.5 kg", "$44.50"), List.of("Agua", "7501234000314", "50 pzas", "$1,000.00")));
        try (ZipFile zip = new ZipFile(archivo.toFile())) {
            for (var parte : zip.stream().toList()) {
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.getInputStream(parte));
            }
            String hoja = new String(zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).readAllBytes(), "UTF-8");
            assertTrue(hoja.contains(">Ventas</t>") && hoja.contains(">Del 1 al 27  ·  Sacado el "));
            assertTrue(hoja.contains("<c r=\"D6\" s=\"4\"><v>1000.00</v></c>"));
            assertTrue(hoja.contains(">401</t>"), "la clave corta queda igual que los códigos de barras");
        }
    }

    @Test
    void lasColumnasSiguenDespuesDeLaZ() {
        assertEquals("A", HojaExcel.columna(0));
        assertEquals("Z", HojaExcel.columna(25));
        assertEquals("AA", HojaExcel.columna(26));
        assertEquals("BA", HojaExcel.columna(52));
    }
}
