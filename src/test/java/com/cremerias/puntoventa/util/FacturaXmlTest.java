package com.cremerias.puntoventa.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class FacturaXmlTest {

    private static FacturaXml.Factura leer(String xml) throws IOException {
        return FacturaXml.leer(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String cfdi(String atributos, String conceptos) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <cfdi:Comprobante xmlns:cfdi="http://www.sat.gob.mx/cfd/4" Version="4.0" Fecha="2026-12-20T10:15:00" %s>
                  <cfdi:Emisor Rfc="LSI010101AB1" Nombre="LACTEOS DE LA SIERRA"/>
                  <cfdi:Conceptos>%s</cfdi:Conceptos>
                  <cfdi:Impuestos><cfdi:Traslados><cfdi:Traslado Impuesto="002" Importe="999"/></cfdi:Traslados></cfdi:Impuestos>
                </cfdi:Comprobante>""".formatted(atributos, conceptos);
    }

    @Test
    void traeQuienComoCuandoYCadaRenglonConLoQueSePaga() throws IOException {
        var f = leer(cfdi("Serie=\"A\" Folio=\"1234\" Moneda=\"MXN\" TipoDeComprobante=\"I\"", """
                <cfdi:Concepto NoIdentificacion="7501" ClaveUnidad="H87" Cantidad="12" Descripcion="Leche  entera 1 L" Importe="240.00"/>
                <cfdi:Concepto ClaveUnidad="KGM" Cantidad="10.500" Descripcion="Queso Oaxaca" Importe="1050.00" Descuento="50.00">
                  <cfdi:Impuestos><cfdi:Traslados><cfdi:Traslado Impuesto="002" TasaOCuota="0.16" Importe="160.00"/></cfdi:Traslados></cfdi:Impuestos>
                </cfdi:Concepto>"""));
        assertEquals("A-1234", f.numero());
        assertEquals(LocalDate.of(2026, 12, 20), f.fecha());
        assertEquals("LACTEOS DE LA SIERRA", f.emisor());
        assertEquals("LSI010101AB1", f.rfc());
        assertTrue(f.enPesos());
        assertEquals(2, f.conceptos().size());
        assertEquals("Leche entera 1 L", f.conceptos().getFirst().descripcion());
        assertEquals(2000L, f.conceptos().getFirst().costoCentavos(), "el IVA de toda la factura no se le suma al renglón");
        assertEquals(11048L, f.conceptos().get(1).costoCentavos(), "(1050 − 50 + 160) ÷ 10.5");
    }

    @Test
    void aceptaLaVersionViejaYLoQueFalte() throws IOException {
        var f = leer("""
                <Comprobante xmlns="http://www.sat.gob.mx/cfd/3" folio="77" fecha="2016-01-05T00:00:00" Moneda="USD">
                  <Emisor rfc="XAXX010101000" nombre="Don Beto"/>
                  <Conceptos><Concepto cantidad="0" unidad="PZA" descripcion="Crema" importe="10"/></Conceptos>
                </Comprobante>""");
        assertEquals("77", f.numero());
        assertEquals("Don Beto", f.emisor());
        assertFalse(f.enPesos());
        assertEquals("PZA", f.conceptos().getFirst().unidad());
        assertNull(f.conceptos().getFirst().costoCentavos(), "sin cantidad no hay costo por pieza");
    }

    @Test
    void loQueNoEsUnaFacturaDeVentaSeDiceEnPalabrasNormales() {
        assertThrows(IllegalArgumentException.class, () -> leer("hola"));
        assertThrows(IllegalArgumentException.class, () -> leer("<otra/>"));
        assertThrows(IllegalArgumentException.class, () -> leer(cfdi("", "")));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> leer(cfdi("TipoDeComprobante=\"E\"",
                "<cfdi:Concepto Cantidad=\"1\" Importe=\"1\"/>"))).getMessage().contains("nota de crédito"));
    }

    @Test
    void unArchivoTramposoNoLeeOtrosArchivos() {
        assertThrows(IllegalArgumentException.class, () -> leer("""
                <!DOCTYPE c [<!ENTITY x SYSTEM "file:///C:/Windows/win.ini">]>
                <Comprobante><Conceptos><Concepto Descripcion="&x;"/></Conceptos></Comprobante>"""));
    }
}
