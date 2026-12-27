package com.cremerias.puntoventa.util;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * El XML de una factura del proveedor (CFDI 3.2, 3.3 o 4.0): quién la hizo, su número, su fecha y cada renglón
 * con lo que costó. No se confía en el archivo: no se aceptan DTD ni referencias a otros archivos.
 */
public final class FacturaXml {

    private FacturaXml() {
    }

    /**
     * Un renglón de la factura.
     *
     * @param codigo    el que le puso el proveedor (a veces es el código de barras), o null
     * @param unidad    la clave del SAT («H87» pieza, «KGM» kilo, «XBX» caja) o la palabra que traiga
     * @param importe   lo que se paga por el renglón: con descuento y con sus impuestos
     * @param claveSat  la clave de producto del catálogo del SAT, o null si es una factura vieja
     */
    public record Concepto(String codigo, String descripcion, String unidad, BigDecimal cantidad, BigDecimal importe,
                           String claveSat) {

        public Concepto(String codigo, String descripcion, String unidad, BigDecimal cantidad, BigDecimal importe) {
            this(codigo, descripcion, unidad, cantidad, importe, null);
        }

        /** Lo que costó cada unidad, en centavos; null si la factura no lo dice. */
        public Long costoCentavos() {
            return cantidad == null || cantidad.signum() <= 0 || importe == null ? null
                    : importe.movePointRight(2).divide(cantidad, 0, RoundingMode.HALF_UP).longValue();
        }

        /** Lo que se paga por todo el renglón, en centavos. */
        public Long importeCentavos() {
            return importe == null ? null : importe.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
        }
    }

    public record Factura(String numero, LocalDate fecha, String emisor, String rfc, String moneda,
                          List<Concepto> conceptos) {

        public boolean enPesos() {
            return moneda == null || moneda.equalsIgnoreCase("MXN");
        }
    }

    /** @throws IllegalArgumentException con lo que se le dice a la persona si no es una factura */
    public static Factura leer(Path archivo) throws IOException {
        try (InputStream in = Files.newInputStream(archivo)) {
            return leer(in);
        }
    }

    public static Factura leer(InputStream in) throws IOException {
        Document doc;
        try {
            doc = lector().parse(in);
        } catch (SAXException e) {
            throw new IllegalArgumentException("Ese archivo no se puede leer. Busca el que termina en «.xml».");
        }
        Element raiz = doc.getDocumentElement();
        if (raiz == null || !"Comprobante".equals(nombre(raiz))) {
            throw new IllegalArgumentException("Ese archivo no es una factura. Pídele al proveedor el XML de su factura.");
        }
        String tipo = atributo(raiz, "TipoDeComprobante");
        if (tipo != null && !tipo.equalsIgnoreCase("I") && !tipo.equalsIgnoreCase("ingreso")) {
            throw new IllegalArgumentException(
                    "Ese archivo no es de una venta: parece una nota de crédito, un pago o un traslado.");
        }
        List<Concepto> conceptos = new ArrayList<>();
        NodeList lista = raiz.getElementsByTagNameNS("*", "Concepto");
        for (int i = 0; i < lista.getLength(); i++) {
            conceptos.add(concepto((Element) lista.item(i)));
        }
        if (conceptos.isEmpty()) {
            throw new IllegalArgumentException("La factura no trae productos.");
        }
        String serie = atributo(raiz, "Serie");
        String folio = atributo(raiz, "Folio");
        String numero = String.join("-", java.util.stream.Stream.of(serie, folio)
                .filter(java.util.Objects::nonNull).toList());
        String fecha = atributo(raiz, "Fecha");
        NodeList emisores = raiz.getElementsByTagNameNS("*", "Emisor");
        Element emisor = emisores.getLength() == 0 ? null : (Element) emisores.item(0);
        return new Factura(numero.isEmpty() ? sinFolio(raiz) : numero, fecha(fecha),
                emisor == null ? null : atributo(emisor, "Nombre"), emisor == null ? null : atributo(emisor, "Rfc"),
                atributo(raiz, "Moneda"), List.copyOf(conceptos));
    }

    /** Una factura sin serie ni folio se distingue por el principio de su folio fiscal. */
    private static String sinFolio(Element raiz) {
        NodeList timbres = raiz.getElementsByTagNameNS("*", "TimbreFiscalDigital");
        String uuid = timbres.getLength() == 0 ? null : atributo((Element) timbres.item(0), "UUID");
        return uuid == null || uuid.length() < 8 ? null : uuid.substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    }

    private static Concepto concepto(Element c) {
        BigDecimal importe = numero(atributo(c, "Importe"));
        if (importe != null) {
            importe = importe.subtract(oCero(numero(atributo(c, "Descuento"))));
            // Los impuestos del renglón (IVA, IEPS) también se pagan; lo retenido no se le paga al proveedor.
            importe = importe.add(suma(c, "Traslado")).subtract(suma(c, "Retencion"));
        }
        String unidad = atributo(c, "ClaveUnidad");
        return new Concepto(atributo(c, "NoIdentificacion"), atributo(c, "Descripcion"),
                unidad != null ? unidad : atributo(c, "Unidad"), numero(atributo(c, "Cantidad")), importe,
                atributo(c, "ClaveProdServ"));
    }

    private static BigDecimal suma(Element concepto, String impuesto) {
        BigDecimal total = BigDecimal.ZERO;
        NodeList lista = concepto.getElementsByTagNameNS("*", impuesto);
        for (int i = 0; i < lista.getLength(); i++) {
            total = total.add(oCero(numero(atributo((Element) lista.item(i), "Importe"))));
        }
        return total;
    }

    private static DocumentBuilder lector() throws IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder lector = f.newDocumentBuilder();
            lector.setErrorHandler(null);
            return lector;
        } catch (ParserConfigurationException e) {
            throw new IOException("No se pudo preparar el lector de facturas", e);
        }
    }

    private static String nombre(Node n) {
        return n.getLocalName() != null ? n.getLocalName() : n.getNodeName().replaceFirst("^.*:", "");
    }

    /** Sin importar mayúsculas: la versión 3.2 escribía «fecha» y «folio». Null si no está o viene vacío. */
    private static String atributo(Element e, String nombre) {
        NamedNodeMap todos = e.getAttributes();
        for (int i = 0; i < todos.getLength(); i++) {
            if (nombre(todos.item(i)).equalsIgnoreCase(nombre)) {
                String valor = todos.item(i).getNodeValue().strip().replaceAll("\\s+", " ");
                return valor.isEmpty() ? null : valor;
            }
        }
        return null;
    }

    private static LocalDate fecha(String texto) {
        try {
            return texto == null || texto.length() < 10 ? null : LocalDate.parse(texto.substring(0, 10));
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    private static BigDecimal numero(String texto) {
        try {
            return texto == null ? null : new BigDecimal(texto);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BigDecimal oCero(BigDecimal n) {
        return n == null ? BigDecimal.ZERO : n;
    }
}
