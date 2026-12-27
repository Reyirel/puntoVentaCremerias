package com.cremerias.puntoventa.util;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Un archivo de Excel (.xlsx) con una sola hoja: los títulos en negritas y fijos arriba, las columnas de buen
 * ancho y los importes como números. Los códigos de barras quedan como texto: en un CSV, Excel los convertía
 * en «7.50E+12».
 */
public final class HojaExcel {

    /** Hasta diez cifras y sin ceros por delante; lo demás (códigos) es texto. */
    private static final Pattern NUMERO = Pattern.compile("-?(0|[1-9]\\d{0,9})(\\.\\d+)?");
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final String HOJA = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String TIPO = "application/vnd.openxmlformats-officedocument.spreadsheetml.";

    private HojaExcel() {
    }

    /** @param filas la primera son los títulos */
    public static void escribir(Path archivo, String nombreHoja, List<List<String>> filas) throws IOException {
        escribir(archivo, nombreHoja, filas, Set.of());
    }

    /** @param deTexto columnas (desde 0) que Excel guarda tal cual se escriben, con sus ceros de adelante */
    public static void escribir(Path archivo, String nombreHoja, List<List<String>> filas, Set<Integer> deTexto)
            throws IOException {
        try (OutputStream salida = Files.newOutputStream(archivo); ZipOutputStream zip = new ZipOutputStream(salida)) {
            poner(zip, "[Content_Types].xml", XML
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + TIPO + "sheet.main+xml\"/>"
                    + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + TIPO + "worksheet+xml\"/>"
                    + "<Override PartName=\"/xl/styles.xml\" ContentType=\"" + TIPO + "styles+xml\"/></Types>");
            poner(zip, "_rels/.rels", relaciones("officeDocument", "xl/workbook.xml"));
            poner(zip, "xl/_rels/workbook.xml.rels",
                    relaciones("worksheet", "worksheets/sheet1.xml", "styles", "styles.xml"));
            poner(zip, "xl/workbook.xml", XML + "<workbook xmlns=\"" + HOJA + "\" xmlns:r=\"" + REL
                    + "\"><sheets><sheet name=\"" + escapar(nombreDeHoja(nombreHoja))
                    + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            poner(zip, "xl/styles.xml", XML + "<styleSheet xmlns=\"" + HOJA + "\">"
                    + "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
                    + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                    + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill>"
                    + "<fill><patternFill patternType=\"gray125\"/></fill></fills>"
                    + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                    + "<cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"4\"><xf/>"
                    + "<xf fontId=\"1\" applyFont=\"1\"/><xf numFmtId=\"4\" applyNumberFormat=\"1\"/><xf numFmtId=\"49\" applyNumberFormat=\"1\"/></cellXfs>"
                    + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>");
            poner(zip, "xl/worksheets/sheet1.xml", hoja(filas, deTexto));
        }
    }

    private static String hoja(List<List<String>> filas, Set<Integer> deTexto) {
        int columnas = filas.isEmpty() ? 0 : filas.getFirst().size();
        StringBuilder s = new StringBuilder(XML).append("<worksheet xmlns=\"").append(HOJA).append("\"><sheetViews>")
                .append("<sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" state=\"frozen\"/>")
                .append("</sheetView></sheetViews>");
        if (columnas > 0) {
            s.append("<cols>");
            for (int c = 0; c < columnas; c++) {
                int col = c;
                int largo = filas.stream().mapToInt(f -> f.get(col) == null ? 0 : f.get(col).length()).max().orElse(0);
                s.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"")
                        .append(Math.max(9, Math.min(50, largo + 3)))
                        .append(deTexto.contains(c) ? "\" style=\"3" : "").append("\" customWidth=\"1\"/>");
            }
            s.append("</cols>");
        }
        s.append("<sheetData>");
        for (int f = 0; f < filas.size(); f++) {
            s.append("<row r=\"").append(f + 1).append("\">");
            for (int c = 0; c < filas.get(f).size(); c++) {
                celda(s, columna(c) + (f + 1), filas.get(f).get(c), f == 0, deTexto.contains(c));
            }
            s.append("</row>");
        }
        s.append("</sheetData>");
        if (columnas > 0) {
            s.append("<autoFilter ref=\"A1:").append(columna(columnas - 1)).append(filas.size()).append("\"/>");
        }
        return s.append("</worksheet>").toString();
    }

    /** «$1,234.50», «-$20.00»: en Excel va como número para poder sumarlo. */
    private static final Pattern PESOS = Pattern.compile("-?\\$\\d{1,3}(,\\d{3})*\\.\\d{2}");

    private static void celda(StringBuilder s, String donde, String valor, boolean titulo, boolean deTexto) {
        if (!titulo && !deTexto && valor != null && PESOS.matcher(valor).matches()) {
            valor = valor.replace("$", "").replace(",", "");
        }
        if (valor == null || valor.isBlank() || valor.equals("—")) {
            return; // el guion de «sin dato» de la pantalla queda como celda vacía
        }
        if (!titulo && !deTexto && NUMERO.matcher(valor).matches()) {
            boolean dosDecimales = valor.matches(".*\\.\\d{2}");
            s.append("<c r=\"").append(donde).append(dosDecimales ? "\" s=\"2\"><v>" : "\"><v>").append(valor).append("</v></c>");
        } else {
            // Como texto nunca es una fórmula, aunque empiece con «=».
            s.append("<c r=\"").append(donde).append(titulo ? "\" s=\"1\"" : deTexto ? "\" s=\"3\"" : "\"")
                    .append(" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escapar(valor)).append("</t></is></c>");
        }
    }

    /** 0 → A, 25 → Z, 26 → AA. */
    static String columna(int i) {
        return i < 26 ? String.valueOf((char) ('A' + i)) : columna(i / 26 - 1) + (char) ('A' + i % 26);
    }

    /** Excel no acepta más de 31 letras ni ciertos signos en el nombre de una hoja. */
    private static String nombreDeHoja(String nombre) {
        String n = nombre.replaceAll("[\\\\/?*\\[\\]:']", " ").strip();
        return n.isEmpty() ? "Hoja" : n.substring(0, Math.min(31, n.length()));
    }

    private static String escapar(String t) {
        return t.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "").replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String relaciones(String... tipoYDestino) {
        StringBuilder s = new StringBuilder(XML)
                .append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        for (int i = 0; i < tipoYDestino.length; i += 2) {
            s.append("<Relationship Id=\"rId").append(i / 2 + 1).append("\" Type=\"").append(REL).append('/')
                    .append(tipoYDestino[i]).append("\" Target=\"").append(tipoYDestino[i + 1]).append("\"/>");
        }
        return s.append("</Relationships>").toString();
    }

    private static void poner(ZipOutputStream zip, String nombre, String contenido) throws IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(contenido.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
