package com.cremerias.puntoventa.util;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Un archivo de Excel (.xlsx) con una sola hoja: los títulos en color y fijos arriba, los renglones alternados, las
 * columnas de buen ancho, los importes y las fechas de verdad, y listo para imprimirse en hojas carta. Los códigos de
 * barras quedan como texto: en un CSV, Excel los convertía en «7.50E+12».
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

    /** Una lista para llenar y volver a subir: los títulos van en la primera fila. */
    public static void escribir(Path archivo, String nombreHoja, List<List<String>> filas) throws IOException {
        escribir(archivo, nombreHoja, filas, Set.of());
    }

    /** @param deTexto columnas (desde 0) que Excel guarda tal cual se escriben, con sus ceros de adelante */
    public static void escribir(Path archivo, String nombreHoja, List<List<String>> filas, Set<Integer> deTexto)
            throws IOException {
        escribir(archivo, nombreHoja, filas, deTexto, Set.of());
    }

    /** @param paraLlenar columnas que toca escribir: salen en amarillo para que se vea dónde */
    public static void escribir(Path archivo, String nombreHoja, List<List<String>> filas, Set<Integer> deTexto,
                                Set<Integer> paraLlenar) throws IOException {
        guardar(archivo, nombreHoja, null, null, filas, deTexto, paraLlenar);
    }

    /** Un reporte: arriba dice qué es, de qué fechas y cuándo se sacó; abajo, la tabla. */
    public static void reporte(Path archivo, String titulo, String detalle, List<List<String>> filas) throws IOException {
        guardar(archivo, titulo, titulo, (detalle == null || detalle.isBlank() ? "" : detalle + "  ·  ") + "Sacado el "
                + DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").format(LocalDateTime.now()), filas, deCodigos(filas), Set.of());
    }

    /** Donde hay códigos de barras, también las claves cortas van como texto: todas del mismo lado. */
    private static Set<Integer> deCodigos(List<List<String>> filas) {
        return java.util.stream.IntStream.range(0, filas.isEmpty() ? 0 : filas.getFirst().size()).filter(c -> filas.stream()
                .skip(1).anyMatch(f -> f.get(c) != null && f.get(c).matches("0\\d+|\\d{11,}"))).boxed()
                .collect(java.util.stream.Collectors.toSet());
    }

    // Estilos de xl/styles.xml, en su orden.
    private static final int TITULO_COLUMNA = 1;
    private static final int DECIMAL = 2;
    private static final int TEXTO = 3;
    private static final int DINERO = 4;
    private static final int FECHA_HORA = 5;
    private static final int FECHA = 6;
    private static final int TITULO = 7;
    private static final int DETALLE = 8;
    private static final int TITULO_NUMERO = 9;
    private static final int TITULO_LLENAR = 10;
    private static final int TEXTO_LARGO = 11;
    private static final int CANTIDAD = 12;
    private static final int NORMAL = 13;
    private static final int ENTERO = 14;
    /** De aquí en adelante, el texto se acomoda en varios renglones. */
    private static final int LARGO = 46;

    /** Con su aire: pegados a la orilla, un importe y el texto de al lado se leen juntos. */
    private static final String DERECHA = " horizontal=\"right\" indent=\"1\"";
    private static final String IZQUIERDA = " horizontal=\"left\" indent=\"1\"";
    /** Cómo se ve cada unidad: el número se puede sumar y en la celda se sigue leyendo «1.5 kg». */
    private static final List<String> UNIDADES = List.of("kg", "g", "pza", "pzas", "%", "día", "días", "/ kg", "/ pza");
    private static final int PRIMERA_UNIDAD = 15;
    private static final String FORMATOS = java.util.stream.IntStream.range(0, UNIDADES.size()).mapToObj(i ->
            "<numFmt numFmtId=\"" + (167 + i) + "\" formatCode=\"" + (UNIDADES.get(i).startsWith("/") ? "&quot;$&quot;#,##0.00"
                    : "General") + "&quot; " + UNIDADES.get(i) + "&quot;\"/>").collect(java.util.stream.Collectors.joining());
    private static final String CON_UNIDAD = java.util.stream.IntStream.range(0, UNIDADES.size())
            .mapToObj(i -> estilo(167 + i, 0, 0, DERECHA)).collect(java.util.stream.Collectors.joining());
    private static final String ESTILOS = XML + "<styleSheet xmlns=\"" + HOJA + "\">"
            + "<numFmts count=\"12\"><numFmt numFmtId=\"164\" formatCode=\"&quot;$&quot;#,##0.00;[Red]\\-&quot;$&quot;#,##0.00\"/>"
            + "<numFmt numFmtId=\"165\" formatCode=\"dd/mm/yyyy\\ hh:mm\"/><numFmt numFmtId=\"166\" formatCode=\"dd/mm/yyyy\"/>" + FORMATOS + "</numFmts>"
            + "<fonts count=\"5\"><font><sz val=\"11\"/><color rgb=\"FF20242A\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"18\"/><color rgb=\"FFB45309\"/><name val=\"Calibri\"/></font>"
            + "<font><sz val=\"10\"/><color rgb=\"FF59636F\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><color rgb=\"FF20242A\"/><name val=\"Calibri\"/></font></fonts>"
            + "<fills count=\"4\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>"
            + relleno("FFB45309") + relleno("FFFFD966") + "</fills>"
            + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
            + "<cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"24\">"
            + estilo(0, 0, 0, "") + estilo(0, 1, 2, IZQUIERDA + " wrapText=\"1\"") + estilo(4, 0, 0, DERECHA) + estilo(49, 0, 0, IZQUIERDA)
            + estilo(164, 0, 0, DERECHA) + estilo(165, 0, 0, IZQUIERDA) + estilo(166, 0, 0, IZQUIERDA)
            + estilo(0, 2, 0, "") + estilo(0, 3, 0, "") + estilo(0, 1, 2, DERECHA + " wrapText=\"1\"")
            + estilo(0, 4, 3, IZQUIERDA + " wrapText=\"1\"") + estilo(0, 0, 0, IZQUIERDA + " wrapText=\"1\"")
            + estilo(0, 0, 0, DERECHA) + estilo(0, 0, 0, IZQUIERDA) + estilo(0, 0, 0, DERECHA) + CON_UNIDAD + "</cellXfs>"
            + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
            + "<dxfs count=\"3\">" + pinta("FFFFF6D6", "FFE5D48A") + pinta("FFFBF5EF", "FFDDD5CC") + pinta("FFFFFFFF", "FFDDD5CC")
            + "</dxfs></styleSheet>";

    private static String relleno(String color) {
        return "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"" + color + "\"/></patternFill></fill>";
    }

    private static String estilo(int formato, int letra, int relleno, String acomodo) {
        return "<xf numFmtId=\"" + formato + "\" fontId=\"" + letra + "\" fillId=\"" + relleno
                + "\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\"><alignment vertical=\"center\""
                + acomodo + "/></xf>";
    }

    private static String pinta(String fondo, String raya) {
        return "<dxf><fill><patternFill patternType=\"solid\"><bgColor rgb=\"" + fondo + "\"/></patternFill></fill>"
                + "<border><bottom style=\"thin\"><color rgb=\"" + raya + "\"/></bottom></border></dxf>";
    }

    private static void guardar(Path archivo, String nombreHoja, String titulo, String detalle, List<List<String>> filas,
                                Set<Integer> deTexto, Set<Integer> paraLlenar) throws IOException {
        int encabezado = titulo == null ? 1 : 4;
        String nombre = nombreDeHoja(nombreHoja);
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
            // Al imprimir, los títulos de las columnas salen en cada hoja.
            poner(zip, "xl/workbook.xml", XML + "<workbook xmlns=\"" + HOJA + "\" xmlns:r=\"" + REL
                    + "\"><sheets><sheet name=\"" + escapar(nombre) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                    + "<definedNames><definedName name=\"_xlnm.Print_Titles\" localSheetId=\"0\">'" + escapar(nombre) + "'!$"
                    + encabezado + ":$" + encabezado + "</definedName></definedNames></workbook>");
            poner(zip, "xl/styles.xml", ESTILOS);
            poner(zip, "xl/worksheets/sheet1.xml", hoja(titulo, detalle, filas, deTexto, paraLlenar, encabezado));
        }
    }

    private static String hoja(String titulo, String detalle, List<List<String>> filas, Set<Integer> deTexto,
                               Set<Integer> paraLlenar, int encabezado) {
        int columnas = filas.isEmpty() ? 0 : filas.getFirst().size();
        int ultima = encabezado + filas.size() - 1;
        int[] anchos = new int[columnas];
        for (int c = 0; c < columnas; c++) {
            int col = c;
            // Los títulos llevan al lado la flechita de filtrar.
            int largo = filas.stream().skip(1).mapToInt(f -> f.get(col) == null ? 0 : f.get(col).length()).max().orElse(0);
            anchos[c] = Math.max(12, Math.min(LARGO + 5, Math.max(largo + 5, Math.min(26, filas.getFirst().get(c).length() + 7))));
        }
        StringBuilder s = new StringBuilder(XML).append("<worksheet xmlns=\"").append(HOJA)
                .append("\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr><sheetViews>")
                .append("<sheetView showGridLines=\"").append(titulo == null ? 1 : 0).append("\" workbookViewId=\"0\"><pane ySplit=\"")
                .append(encabezado).append("\" topLeftCell=\"A").append(encabezado + 1).append("\" state=\"frozen\"/>")
                .append("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"20\" customHeight=\"1\"/>");
        if (columnas > 0) {
            s.append("<cols>");
            for (int c = 0; c < columnas; c++) {
                s.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"").append(anchos[c])
                        .append(deTexto.contains(c) ? "\" style=\"" + TEXTO : "").append("\" customWidth=\"1\"/>");
            }
            s.append("</cols>");
        }
        s.append("<sheetData>");
        if (titulo != null) {
            s.append("<row r=\"1\" ht=\"28\" customHeight=\"1\">");
            texto(s, "A1", titulo, TITULO);
            s.append("</row><row r=\"2\">");
            texto(s, "A2", detalle, DETALLE);
            s.append("</row>");
        }
        for (int f = 0; f < filas.size(); f++) {
            int r = encabezado + f;
            boolean largo = f > 0 && filas.get(f).stream().anyMatch(v -> v != null && v.length() > LARGO);
            s.append("<row r=\"").append(r).append(f == 0 ? "\" ht=\"32\" customHeight=\"1" : "\" ht=\""
                    + (largo ? 15.5 * renglones(filas.get(f)) + 5 : 20) + "\" customHeight=\"1").append("\">");
            for (int c = 0; c < filas.get(f).size(); c++) {
                String donde = columna(c) + r;
                String v = filas.get(f).get(c);
                if (f == 0) {
                    texto(s, donde, v == null ? "" : v, paraLlenar.contains(c) ? TITULO_LLENAR
                            : !deTexto.contains(c) && esNumerica(filas, c) ? TITULO_NUMERO : TITULO_COLUMNA);
                } else {
                    celda(s, donde, titulo == null ? v : paraReporte(v), titulo != null, deTexto.contains(c) && (titulo == null || !PESOS.matcher(v == null ? "" : v).matches()));
                }
            }
            s.append("</row>");
        }
        s.append("</sheetData>");
        if (columnas > 0) {
            String fin = columna(columnas - 1);
            s.append("<autoFilter ref=\"A").append(encabezado).append(":").append(fin).append(ultima).append("\"/>");
            if (filas.size() > 1) {
                // Con regla y no pintadas a mano: al ordenar o filtrar, los renglones siguen alternados.
                int primera = encabezado + 1;
                int orden = 1;
                for (int c : new java.util.TreeSet<>(paraLlenar)) {
                    pintar(s, columna(c) + primera + ":" + columna(c) + ultima, "TRUE", 0, orden++);
                }
                String todo = "A" + primera + ":" + fin + ultima;
                pintar(s, todo, "MOD(ROW(),2)=" + (primera + 1) % 2, 1, orden++);
                pintar(s, todo, "TRUE", 2, orden);
            }
        }
        int ancho = java.util.Arrays.stream(anchos).sum();
        return s.append("<pageMargins left=\"0.4\" right=\"0.4\" top=\"0.5\" bottom=\"0.6\" header=\"0.3\" footer=\"0.3\"/>")
                .append("<pageSetup orientation=\"").append(ancho > 95 ? "landscape" : "portrait")
                .append("\" fitToWidth=\"1\" fitToHeight=\"0\"/><headerFooter><oddFooter>&amp;LCremería&amp;RHoja &amp;P de &amp;N")
                .append("</oddFooter></headerFooter>")
                .append(columnas == 0 ? "" : "<ignoredErrors><ignoredError sqref=\"A1:" + columna(columnas - 1) + ultima
                        + "\" numberStoredAsText=\"1\"/></ignoredErrors>").append("</worksheet>").toString();
    }

    private static void pintar(StringBuilder s, String donde, String cuando, int pinta, int orden) {
        s.append("<conditionalFormatting sqref=\"").append(donde).append("\"><cfRule type=\"expression\" dxfId=\"").append(pinta)
                .append("\" priority=\"").append(orden).append("\" stopIfTrue=\"1\"><formula>").append(cuando)
                .append("</formula></cfRule></conditionalFormatting>");
    }

    private static int renglones(List<String> fila) {
        return fila.stream().mapToInt(v -> v == null ? 1 : v.length() / LARGO + 1).max().orElse(1);
    }

    private static boolean esNumerica(List<List<String>> filas, int c) {
        List<String> llenas = filas.stream().skip(1).map(f -> f.get(c)).filter(v -> v != null && !v.isBlank() && !v.equals("—")).toList();
        // Alguna puede decir «Sin mínimo»: la columna sigue siendo de números.
        return !llenas.isEmpty() && llenas.stream().filter(v -> NUMERO.matcher(v).matches() || PESOS.matcher(v).matches()
                || MEDIDA.matcher(v).matches()).count() * 10 >= llenas.size() * 6L;
    }

    /** «$1,234.50», «-$20.00»: en Excel va como número para poder sumarlo. */
    private static final Pattern PESOS = Pattern.compile("-?\\$\\d{1,3}(,\\d{3})*\\.\\d{2}");
    /** «1.075 kg», «24 pzas»: lleva su unidad y va a la derecha, como los números. */
    private static final Pattern MEDIDA = Pattern.compile("-?[\\d,.]+ ?(kg|g|pzas?|%|días?)");
    private static final Pattern DIA = Pattern.compile("\\d{4}-\\d{2}-\\d{2}( \\d{2}:\\d{2})?");

    private static final Pattern CON_SU_UNIDAD =
            Pattern.compile("(-?)(\\$?)(\\d{1,3}(?:,\\d{3})+|\\d+)(\\.\\d+)? ?(kg|g|pzas?|%|días?|/ (?:kg|pza))");
    private static final Pattern DIA_ESCRITO = Pattern.compile("(\\d{2})/(\\d{2})/(\\d{4})");

    private static final Pattern GRAMOS = Pattern.compile("([−-]?)([\\d,]+(?:\\.\\d+)?) ?g");

    /**
     * Los gramos van en kilos: en la pantalla «500 g» y «2 kg» se leen bien, pero en Excel 500 quedaba arriba de 2 al
     * ordenar y no se podían sumar. «−$22.00» con el signo largo de la pantalla y «31/12/2026» también son un importe y una fecha. */
    private static String paraReporte(String valor) {
        if (valor == null) {
            return null;
        }
        java.util.regex.Matcher dia = DIA_ESCRITO.matcher(valor);
        if (dia.matches()) {
            return dia.group(3) + "-" + dia.group(2) + "-" + dia.group(1);
        }
        java.util.regex.Matcher gramos = GRAMOS.matcher(valor);
        if (gramos.matches()) {
            java.math.BigDecimal kilos = new java.math.BigDecimal(gramos.group(2).replace(",", "")).movePointLeft(3);
            return (gramos.group(1).isEmpty() ? "" : "-")
                    + (kilos.signum() == 0 ? "0" : kilos.stripTrailingZeros().toPlainString()) + " kg";
        }
        return valor.matches("−\\$?[\\d,.]+.*") ? "-" + valor.substring(1) : valor;
    }

    private static void celda(StringBuilder s, String donde, String valor, boolean reporte, boolean deTexto) {
        if (valor == null || valor.isBlank() || valor.equals("—")) {
            return; // el guion de «sin dato» de la pantalla queda como celda vacía
        }
        if (deTexto) {
            texto(s, donde, valor, TEXTO);
        } else if (PESOS.matcher(valor).matches()) {
            numero(s, donde, valor.replace("$", "").replace(",", ""), DINERO);
        } else if (reporte && CON_SU_UNIDAD.matcher(valor).matches()) {
            java.util.regex.Matcher m = CON_SU_UNIDAD.matcher(valor);
            m.matches();
            int unidad = UNIDADES.indexOf(m.group(5));
            if (m.group(2).isEmpty() == m.group(5).startsWith("/")) {
                texto(s, donde, valor, CANTIDAD); // «$5 kg» o «5 / kg»: no se sabe qué es
            } else {
                numero(s, donde, m.group(1) + m.group(3).replace(",", "") + (m.group(4) == null ? "" : m.group(4)),
                        PRIMERA_UNIDAD + unidad);
            }
        } else if (NUMERO.matcher(valor).matches()) {
            numero(s, donde, valor, valor.matches(".*\\.\\d{2}") ? DECIMAL : ENTERO);
        } else if (DIA.matcher(valor).matches()) {
            // Fecha de verdad: se ordena y se filtra por mes. Excel cuenta los días desde 1900.
            boolean conHora = valor.length() > 10;
            LocalDateTime m = LocalDateTime.parse(conHora ? valor.replace(' ', 'T') : valor + "T00:00");
            double dias = ChronoUnit.MINUTES.between(LocalDateTime.of(1899, 12, 30, 0, 0), m) / 1440.0;
            numero(s, donde, String.format(Locale.ROOT, "%.6f", dias), conHora ? FECHA_HORA : FECHA);
        } else {
            // Como texto nunca es una fórmula, aunque empiece con «=».
            texto(s, donde, valor, valor.length() > LARGO ? TEXTO_LARGO : MEDIDA.matcher(valor).matches() ? CANTIDAD : NORMAL);
        }
    }

    private static void numero(StringBuilder s, String donde, String valor, int estilo) {
        s.append("<c r=\"").append(donde).append(estilo == 0 ? "" : "\" s=\"" + estilo).append("\"><v>").append(valor).append("</v></c>");
    }

    private static void texto(StringBuilder s, String donde, String valor, int estilo) {
        s.append("<c r=\"").append(donde).append(estilo == 0 ? "" : "\" s=\"" + estilo)
                .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escapar(valor)).append("</t></is></c>");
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
