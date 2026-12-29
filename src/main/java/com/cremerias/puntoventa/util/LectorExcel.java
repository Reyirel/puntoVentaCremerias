package com.cremerias.puntoventa.util;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Lee la primera hoja de un archivo de Excel (.xlsx) como texto. No se confía en el archivo: no se aceptan DTD, ni
 * partes enormes, ni más filas de las que alguien capturaría a mano.
 */
public final class LectorExcel {

    private static final int MAX_BYTES = 30_000_000;
    private static final int MAX_FILAS = 10_000;
    private static final int MAX_COLUMNAS = 60;
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private LectorExcel() {
    }

    /** Cada fila con sus celdas; la fila n de Excel es la n − 1 de la lista. Una celda vacía es "". */
    public static List<List<String>> leer(Path archivo) throws IOException {
        try (ZipFile zip = new ZipFile(archivo.toFile())) {
            Document hoja = parte(zip, primeraHoja(zip));
            if (hoja == null) {
                throw new IllegalArgumentException("Ese archivo de Excel no tiene ninguna hoja.");
            }
            List<String> compartidos = compartidos(zip);
            List<List<String>> filas = new ArrayList<>();
            NodeList renglones = hoja.getElementsByTagNameNS("*", "row");
            for (int i = 0; i < renglones.getLength(); i++) {
                Element renglon = (Element) renglones.item(i);
                int numero = entero(renglon.getAttribute("r"), filas.size() + 1);
                if (numero > MAX_FILAS) {
                    if (renglon.getElementsByTagNameNS("*", "v").getLength() == 0) {
                        continue; // Excel deja filas con formato y sin nada escrito
                    }
                    throw new IllegalArgumentException("Son demasiadas filas: sube hasta " + MAX_FILAS + " por archivo.");
                }
                while (filas.size() < numero) {
                    filas.add(new ArrayList<>());
                }
                List<String> fila = filas.get(numero - 1);
                NodeList celdas = renglon.getElementsByTagNameNS("*", "c");
                for (int k = 0; k < celdas.getLength(); k++) {
                    Element celda = (Element) celdas.item(k);
                    int col = columna(celda.getAttribute("r"), fila.size());
                    if (col >= MAX_COLUMNAS) {
                        continue;
                    }
                    while (fila.size() <= col) {
                        fila.add("");
                    }
                    fila.set(col, valor(celda, compartidos));
                }
            }
            return filas;
        } catch (ZipException e) {
            throw new IllegalArgumentException("Ese archivo no es de Excel (.xlsx). Si tiene contraseña, quítasela; si no, ábrelo en Excel y "
                    + "guárdalo como «Libro de Excel».");
        }
    }

    /** «#DIV/0!», «#N/A»…: la fórmula de esa celda no dio nada. */
    public static boolean esError(String celda) {
        return celda.matches("#[¡¿]?(DIV/0|N/[AD]|REF|VALUE|VALOR|NAME|NOMBRE|NUM|NULL|NULO|SPILL|DESBORDAMIENTO|CALC)[!?]?");
    }

    private static String valor(Element celda, List<String> compartidos) {
        String tipo = celda.getAttribute("t");
        if (tipo.equals("inlineStr")) {
            return textos(celda);
        }
        NodeList v = celda.getElementsByTagNameNS("*", "v");
        String crudo = v.getLength() == 0 ? "" : v.item(0).getTextContent().strip();
        return switch (tipo) {
            case "s" -> {
                int i = entero(crudo, -1);
                yield i >= 0 && i < compartidos.size() ? compartidos.get(i) : "";
            }
            // Un «#N/A» se pasa tal cual: en blanco parecía que no habían escrito nada y el renglón se saltaba sin avisar.
            case "str", "e" -> crudo;
            case "b" -> crudo.equals("1") ? "VERDADERO" : "FALSO";
            default -> numero(crudo);
        };
    }

    /** Excel guarda los códigos largos como 7.501E+12: se regresan completos. */
    private static String numero(String crudo) {
        try {
            BigDecimal n = new BigDecimal(crudo);
            return Math.abs(n.scale()) > 40 ? crudo : n.signum() == 0 ? "0" : n.stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return crudo;
        }
    }

    private static List<String> compartidos(ZipFile zip) throws IOException {
        List<String> lista = new ArrayList<>();
        Document d = parte(zip, "xl/sharedStrings.xml");
        if (d != null) {
            NodeList si = d.getElementsByTagNameNS("*", "si");
            for (int i = 0; i < si.getLength(); i++) {
                lista.add(textos((Element) si.item(i)));
            }
        }
        return lista;
    }

    /** Todo el texto de una celda: puede venir partido por colores o negritas. */
    private static String textos(Element e) {
        StringBuilder s = new StringBuilder();
        NodeList t = e.getElementsByTagNameNS("*", "t");
        for (int i = 0; i < t.getLength(); i++) {
            if (!"rPh".equals(t.item(i).getParentNode().getLocalName())) {
                s.append(t.item(i).getTextContent());
            }
        }
        return s.toString().strip();
    }

    private static String primeraHoja(ZipFile zip) throws IOException {
        Document libro = parte(zip, "xl/workbook.xml");
        Document relaciones = parte(zip, "xl/_rels/workbook.xml.rels");
        if (libro == null || relaciones == null) {
            throw new IllegalArgumentException("Ese archivo no es de Excel (.xlsx).");
        }
        NodeList hojas = libro.getElementsByTagNameNS("*", "sheet");
        if (hojas.getLength() > 0) {
            String id = ((Element) hojas.item(0)).getAttributeNS(REL, "id");
            NodeList r = relaciones.getElementsByTagNameNS("*", "Relationship");
            for (int i = 0; i < r.getLength(); i++) {
                Element uno = (Element) r.item(i);
                if (uno.getAttribute("Id").equals(id)) {
                    String destino = uno.getAttribute("Target");
                    return destino.startsWith("/") ? destino.substring(1) : "xl/" + destino;
                }
            }
        }
        return "xl/worksheets/sheet1.xml";
    }

    private static Document parte(ZipFile zip, String nombre) throws IOException {
        ZipEntry entrada = zip.getEntry(nombre);
        if (entrada == null) {
            return null;
        }
        byte[] datos;
        try (InputStream in = zip.getInputStream(entrada)) {
            datos = in.readNBytes(MAX_BYTES + 1);
        }
        if (datos.length > MAX_BYTES) {
            throw new IllegalArgumentException("El archivo es demasiado grande.");
        }
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            var lector = f.newDocumentBuilder();
            lector.setErrorHandler(null);
            return lector.parse(new ByteArrayInputStream(datos));
        } catch (SAXException e) {
            throw new IllegalArgumentException("El archivo está dañado. Ábrelo en Excel y guárdalo otra vez.");
        } catch (ParserConfigurationException e) {
            throw new IOException("No se pudo preparar el lector de Excel", e);
        }
    }

    /** «C12» → 2. */
    private static int columna(String celda, int siFalta) {
        int col = 0;
        for (int i = 0; i < celda.length() && Character.isLetter(celda.charAt(i)) && i < 4; i++) {
            col = col * 26 + Character.toUpperCase(celda.charAt(i)) - 'A' + 1;
        }
        return col == 0 ? siFalta : col - 1;
    }

    private static int entero(String t, int siNo) {
        try {
            return Integer.parseInt(t.strip());
        } catch (NumberFormatException e) {
            return siNo;
        }
    }
}
