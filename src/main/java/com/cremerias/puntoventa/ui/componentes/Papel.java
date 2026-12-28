package com.cremerias.puntoventa.ui.componentes;

import javafx.geometry.VPos;
import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.Paper;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.stage.Window;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;

/**
 * Las hojas que saca el sistema (reportes, listas, guías): el mismo encabezado, los mismos colores y el mismo pie. Una hoja
 * es un {@link Group} con textos de un solo renglón, rectángulos y líneas; la misma se manda a la impresora o se guarda
 * en PDF, así que las dos salen iguales.
 */
public final class Papel {

    public static final Color MARCA = Color.web("#B45309");
    public static final Color TINTA = Color.web("#20242A");
    public static final Color GRIS = Color.web("#59636F");
    public static final Color RAYA = Color.web("#DDD5CC");
    public static final Color FONDO = Color.web("#FBF5EF");
    /** Lo que ocupa el encabezado de la primera hoja sin contar su detalle. */
    private static final double ALTO_TITULO = 44;
    private static final double MARGEN = 36;
    /** Arial mide igual que la Helvetica que ya trae todo lector de PDF: no hay que meter la letra en el archivo. */
    private static final String LETRA = "Arial";
    private static final Charset LATINO = Charset.forName("windows-1252");
    private static final DateTimeFormatter MOMENTO = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy, HH:mm",
            Locale.of("es", "MX"));

    private Papel() {
    }

    public static Font normal(double tamano) {
        return Font.font(LETRA, FontWeight.NORMAL, tamano);
    }

    public static Font negrita(double tamano) {
        return Font.font(LETRA, FontWeight.BOLD, tamano);
    }

    public static double ancho(String texto, Font letra) {
        Text t = new Text(limpio(texto));
        t.setFont(letra);
        return t.getLayoutBounds().getWidth();
    }

    /** Lo que mide un renglón de esa letra, con su aire. */
    public static double alto(Font letra) {
        return letra.getSize() * 1.25;
    }

    /** Parte el texto en los renglones que haga falta; si pasa de {@code maximo}, el último termina en «…». */
    public static List<String> partir(String texto, Font letra, double ancho, int maximo) {
        List<String> renglones = new ArrayList<>();
        String actual = "";
        for (String palabra : limpio(texto).strip().split("\\s+")) {
            String junto = actual.isEmpty() ? palabra : actual + " " + palabra;
            if (ancho(junto, letra) <= ancho) {
                actual = junto;
                continue;
            }
            if (!actual.isEmpty()) {
                renglones.add(actual);
            }
            // Un folio o un código más largo que la columna se parte donde alcance.
            while (palabra.length() > 1 && ancho(palabra, letra) > ancho) {
                int n = palabra.length() - 1;
                while (n > 1 && ancho(palabra.substring(0, n), letra) > ancho) {
                    n--;
                }
                int guion = palabra.lastIndexOf('-', n - 1);
                n = guion > 2 ? guion + 1 : n;
                renglones.add(palabra.substring(0, n));
                palabra = palabra.substring(n);
            }
            actual = palabra;
        }
        renglones.add(actual);
        if (renglones.size() <= maximo) {
            return renglones;
        }
        String ultimo = renglones.get(maximo - 1);
        while (ultimo.length() > 1 && ancho(ultimo + "…", letra) > ancho) {
            ultimo = ultimo.substring(0, ultimo.length() - 1).stripTrailing();
        }
        List<String> cortados = new ArrayList<>(renglones.subList(0, maximo - 1));
        cortados.add(ultimo + "…");
        return cortados;
    }

    /** Un renglón de texto; {@code y} es su borde de arriba. */
    public static Text texto(String valor, Font letra, Color color, double x, double y) {
        Text t = new Text(limpio(valor));
        t.setFont(letra);
        t.setFill(color);
        t.setTextOrigin(VPos.TOP);
        t.setX(x);
        t.setY(y);
        return t;
    }

    public static Text aLaDerecha(String valor, Font letra, Color color, double derecha, double y) {
        Text t = texto(valor, letra, color, 0, y);
        t.setX(derecha - t.getLayoutBounds().getWidth());
        return t;
    }

    public static Rectangle bloque(double x, double y, double ancho, double alto, Color color) {
        Rectangle r = new Rectangle(x, y, ancho, alto);
        r.setFill(color);
        return r;
    }

    public static Line raya(double x, double y, double hasta, double grueso, Color color) {
        Line l = new Line(x, y, hasta, y);
        l.setStrokeWidth(grueso);
        l.setStroke(color);
        return l;
    }

    /** El título grande con el nombre del negocio y cuándo se sacó. @return dónde sigue lo demás */
    public static double encabezado(Group hoja, String titulo, String detalle, double ancho) {
        hoja.getChildren().addAll(bloque(0, 0, 4, 34, MARCA),
                texto("CREMERÍA", negrita(8), MARCA, 12, 0),
                aLaDerecha(MOMENTO.format(LocalDateTime.now()), normal(8), GRIS, ancho, 0),
                texto(partir(titulo, negrita(18), ancho - 12, 1).getFirst(), negrita(18), TINTA, 12, 12));
        double y = ALTO_TITULO;
        if (detalle != null && !detalle.isBlank()) {
            for (String r : partir(detalle, normal(9.5), ancho, 3)) {
                hoja.getChildren().add(texto(r, normal(9.5), GRIS, 0, y));
                y += alto(normal(9.5));
            }
            y += 8;
        }
        return y;
    }

    /** Las hojas de después solo repiten el título en chico. @return dónde sigue lo demás */
    public static double encabezadoCorto(Group hoja, String titulo, double ancho) {
        hoja.getChildren().addAll(texto(partir(titulo, negrita(9), ancho, 1).getFirst(), negrita(9), GRIS, 0, 0));
        return 18;
    }

    public static void pies(List<Group> hojas, String titulo, double ancho, double alto) {
        for (int i = 0; i < hojas.size(); i++) {
            hojas.get(i).getChildren().addAll(raya(0, alto - 16, ancho, 0.5, RAYA),
                    texto(partir("Cremería · " + titulo, normal(8), ancho - 90, 1).getFirst(), normal(8), GRIS, 0, alto - 11),
                    aLaDerecha("Hoja " + (i + 1) + " de " + hojas.size(), normal(8), GRIS, ancho, alto - 11));
        }
    }

    /**
     * Windows pregunta en cuál impresora.
     *
     * @param hojas las hojas que salen con ese ancho y ese alto útiles
     * @return el problema, o null si se imprimió; vacío si la persona canceló
     */
    public static String imprimir(boolean acostada, BiFunction<Double, Double, List<Group>> hojas, Window ventana) {
        PrinterJob trabajo = PrinterJob.createPrinterJob();
        if (trabajo == null) {
            return "No hay ninguna impresora instalada en este equipo.";
        }
        if (!trabajo.showPrintDialog(ventana)) {
            trabajo.cancelJob();
            return "";
        }
        Printer impresora = trabajo.getPrinter();
        Paper papel = impresora.getPrinterAttributes().getSupportedPapers().contains(Paper.NA_LETTER) ? Paper.NA_LETTER
                : impresora.getDefaultPageLayout().getPaper();
        PageLayout hoja = impresora.createPageLayout(papel, acostada ? PageOrientation.LANDSCAPE : PageOrientation.PORTRAIT,
                MARGEN, MARGEN, MARGEN, MARGEN);
        for (Node pagina : hojas.apply(hoja.getPrintableWidth(), hoja.getPrintableHeight())) {
            if (!trabajo.printPage(hoja, pagina)) {
                trabajo.cancelJob();
                return "La impresora no respondió.";
            }
        }
        trabajo.endJob();
        return null;
    }

    /** Las mismas hojas, tamaño carta, en un archivo PDF. */
    public static void pdf(Path archivo, String titulo, boolean acostada, BiFunction<Double, Double, List<Group>> hojas)
            throws IOException {
        double ancho = acostada ? 792 : 612;
        double alto = acostada ? 612 : 792;
        List<Group> paginas = hojas.apply(ancho - 2 * MARGEN, alto - 2 * MARGEN);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        List<Integer> donde = new ArrayList<>();
        escribir(pdf, "%PDF-1.4\n%âãÏÓ\n");
        StringBuilder hijas = new StringBuilder();
        for (int i = 0; i < paginas.size(); i++) {
            hijas.append(6 + i * 2).append(" 0 R ");
        }
        objeto(pdf, donde, "<< /Type /Catalog /Pages 2 0 R /Lang (es-MX) >>");
        objeto(pdf, donde, "<< /Type /Pages /Count " + paginas.size() + " /Kids [" + hijas + "] >>");
        objeto(pdf, donde, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
        objeto(pdf, donde, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
        objeto(pdf, donde, "<< /Title (" + escapar(titulo) + ") /Creator (Cremer\u00eda) >>");
        for (int i = 0; i < paginas.size(); i++) {
            objeto(pdf, donde, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + n(ancho) + " " + n(alto)
                    + "] /Resources << /Font << /N 3 0 R /B 4 0 R >> >> /Contents " + (7 + i * 2) + " 0 R >>");
            String dibujo = dibujo(paginas.get(i), alto - MARGEN);
            objeto(pdf, donde, "<< /Length " + dibujo.getBytes(LATINO).length + " >>\nstream\n" + dibujo + "\nendstream");
        }
        int tabla = pdf.size();
        StringBuilder fin = new StringBuilder("xref\n0 " + (donde.size() + 1) + "\n0000000000 65535 f \n");
        donde.forEach(d -> fin.append(String.format(Locale.ROOT, "%010d 00000 n \n", d)));
        escribir(pdf, fin.append("trailer\n<< /Size ").append(donde.size() + 1).append(" /Root 1 0 R /Info 5 0 R >>\nstartxref\n")
                .append(tabla).append("\n%%EOF\n").toString());
        Files.write(archivo, pdf.toByteArray());
    }

    private static String dibujo(Group pagina, double arriba) {
        StringBuilder s = new StringBuilder();
        for (Node nodo : pagina.getChildren()) {
            switch (nodo) {
                case Rectangle r -> s.append(color((Color) r.getFill())).append(" rg ").append(n(MARGEN + r.getX())).append(' ')
                        .append(n(arriba - r.getY() - r.getHeight())).append(' ').append(n(r.getWidth())).append(' ')
                        .append(n(r.getHeight())).append(" re f\n");
                case Line l -> s.append(color((Color) l.getStroke())).append(" RG ").append(n(l.getStrokeWidth())).append(" w ")
                        .append(n(MARGEN + l.getStartX())).append(' ').append(n(arriba - l.getStartY())).append(" m ")
                        .append(n(MARGEN + l.getEndX())).append(' ').append(n(arriba - l.getEndY())).append(" l S\n");
                case Text t -> s.append("BT /").append(t.getFont().getStyle().toLowerCase(Locale.ROOT).contains("bold") ? 'B' : 'N')
                        .append(' ').append(n(t.getFont().getSize())).append(" Tf ").append(color((Color) t.getFill()))
                        .append(" rg ").append(n(MARGEN + t.getX())).append(' ')
                        .append(n(arriba - t.getY() - t.getBaselineOffset())).append(" Td (").append(escapar(t.getText()))
                        .append(") Tj ET\n");
                default -> throw new IllegalStateException("No se puede pasar a PDF: " + nodo);
            }
        }
        return s.toString();
    }

    private static void objeto(ByteArrayOutputStream pdf, List<Integer> donde, String contenido) throws IOException {
        donde.add(pdf.size());
        escribir(pdf, donde.size() + " 0 obj\n" + contenido + "\nendobj\n");
    }

    private static void escribir(ByteArrayOutputStream pdf, String texto) throws IOException {
        pdf.write(texto.getBytes(LATINO));
    }

    /** Signos que no existen en la letra del PDF: se cambian por el que se les parece, también en la impresora. */
    private static String limpio(String t) {
        String s = (t == null ? "" : t).replace('\u2212', '-').replace("→", "a").replace("≤", "hasta ").replace("≥", "desde ").replace("⋯", "…")
                .replaceAll("[\\u00A0\\u202F\\u2009]", " ").replaceAll("\\p{Cntrl}", " ");
        return StandardCharsets.US_ASCII.newEncoder().canEncode(s) || LATINO.newEncoder().canEncode(s) ? s
                : new String(s.getBytes(LATINO), LATINO);
    }

    private static String escapar(String t) {
        return limpio(t).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }

    private static String color(Color c) {
        return n(c.getRed()) + " " + n(c.getGreen()) + " " + n(c.getBlue());
    }

    private static String n(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
