package com.cremerias.puntoventa.ui.componentes;

import java.util.ArrayList;
import java.util.List;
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
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.stage.Window;

/** Una lista en hojas tamaño carta: título, columnas parejas, renglones con raya y número de hoja. */
public final class ListaImpresa {

    private static final Font TITULO = Font.font("Inter", FontWeight.BOLD, 14);
    private static final Font ENCABEZADO = Font.font("Inter", FontWeight.BOLD, 8);
    private static final Font LETRA = Font.font("Inter", FontWeight.NORMAL, 8);
    private static final double ALTO_RENGLON = 17;
    private static final double ARRIBA = 46;
    private static final double ABAJO = 18;
    private static final double SEPARACION = 8;

    private ListaImpresa() {
    }

    /**
     * Windows pregunta en cuál impresora.
     *
     * @param filas la primera son los encabezados
     * @return el problema, o null si se imprimió; vacío si la persona canceló
     */
    public static String imprimir(String titulo, String detalle, List<List<String>> filas, Window ventana) {
        PrinterJob trabajo = PrinterJob.createPrinterJob();
        if (trabajo == null) {
            return "No hay ninguna impresora instalada en este equipo.";
        }
        if (!trabajo.showPrintDialog(ventana)) {
            trabajo.cancelJob();
            return "";
        }
        PageLayout hoja = hoja(trabajo.getPrinter(), filas);
        for (Node pagina : paginas(titulo, detalle, filas, hoja.getPrintableWidth(), hoja.getPrintableHeight())) {
            if (!trabajo.printPage(hoja, pagina)) {
                trabajo.cancelJob();
                return "La impresora no respondió.";
            }
        }
        trabajo.endJob();
        return null;
    }

    /** Parada si las columnas caben; acostada si son muchas. */
    private static PageLayout hoja(Printer impresora, List<List<String>> filas) {
        double necesario = 0;
        for (double ancho : anchos(filas)) {
            necesario += ancho + SEPARACION;
        }
        Paper papel = impresora.getPrinterAttributes().getSupportedPapers().contains(Paper.NA_LETTER) ? Paper.NA_LETTER
                : impresora.getDefaultPageLayout().getPaper();
        return impresora.createPageLayout(papel, necesario > papel.getWidth() - 72 ? PageOrientation.LANDSCAPE
                : PageOrientation.PORTRAIT, 36, 36, 36, 36);
    }

    private static double[] anchos(List<List<String>> filas) {
        double[] anchos = new double[filas.getFirst().size()];
        for (int f = 0; f < filas.size(); f++) {
            for (int i = 0; i < anchos.length; i++) {
                anchos[i] = Math.max(anchos[i], ancho(filas.get(f).get(i), f == 0 ? ENCABEZADO : LETRA));
            }
        }
        return anchos;
    }

    private static double ancho(String texto, Font letra) {
        Text t = new Text(texto);
        t.setFont(letra);
        return t.getLayoutBounds().getWidth();
    }

    static List<Node> paginas(String titulo, String detalle, List<List<String>> filas, double ancho, double alto) {
        double[] anchos = anchos(filas);
        double libre = ancho - SEPARACION * (anchos.length - 1);
        double suma = java.util.Arrays.stream(anchos).sum();
        if (suma > libre) {
            // Solo ceden las columnas largas (nombres, notas): los números no se pueden cortar.
            double parejo = libre / anchos.length;
            double cortas = java.util.Arrays.stream(anchos).filter(a -> a <= parejo).sum();
            double factor = (libre - cortas) / (suma - cortas);
            for (int i = 0; i < anchos.length; i++) {
                anchos[i] = anchos[i] <= parejo ? anchos[i] : anchos[i] * factor;
            }
        } else {
            for (int i = 0; i < anchos.length; i++) {
                anchos[i] += (libre - suma) / anchos.length;
            }
        }
        boolean[] numeros = new boolean[anchos.length];
        for (int i = 0; i < anchos.length; i++) {
            int columna = i;
            numeros[i] = filas.size() > 1 && filas.stream().skip(1).map(f -> f.get(columna)).allMatch(
                    v -> v.isEmpty() || v.equals("—") || v.matches("[−+-]?\\$?[\\d,.]+( ?(%|kg|g|pzas?|días?))?"))
                    && filas.stream().skip(1).anyMatch(f -> !f.get(columna).isEmpty());
        }
        int caben = Math.max(1, (int) ((alto - ARRIBA - ABAJO) / ALTO_RENGLON) - 1);
        int renglones = filas.size() - 1;
        int hojas = Math.max(1, (renglones + caben - 1) / caben);
        List<Node> paginas = new ArrayList<>();
        for (int h = 0; h < hojas; h++) {
            Group g = new Group();
            g.getChildren().add(texto(titulo, TITULO, 0, 0, ancho, false));
            g.getChildren().add(texto(detalle, LETRA, 0, 22, ancho, false));
            double y = ARRIBA;
            renglon(g, filas.getFirst(), ENCABEZADO, anchos, numeros, y, 1);
            for (int r = h * caben; r < Math.min(renglones, (h + 1) * caben); r++) {
                y += ALTO_RENGLON;
                renglon(g, filas.get(r + 1), LETRA, anchos, numeros, y, 0.4);
            }
            g.getChildren().add(texto("Hoja " + (h + 1) + " de " + hojas, LETRA, 0, alto - 12, ancho, true));
            paginas.add(g);
        }
        return paginas;
    }

    private static void renglon(Group g, List<String> valores, Font letra, double[] anchos, boolean[] numeros, double y,
                                double raya) {
        double x = 0;
        for (int i = 0; i < anchos.length; i++) {
            g.getChildren().add(texto(valores.get(i), letra, x, y, anchos[i], numeros[i]));
            x += anchos[i] + SEPARACION;
        }
        Line linea = new Line(0, y + ALTO_RENGLON - 4, x - SEPARACION, y + ALTO_RENGLON - 4);
        linea.setStrokeWidth(raya);
        linea.setStroke(Color.gray(raya == 1 ? 0 : 0.6));
        g.getChildren().add(linea);
    }

    private static Text texto(String valor, Font letra, double x, double y, double ancho, boolean derecha) {
        String v = valor;
        while (v.length() > 1 && ancho(v, letra) > ancho + 0.5) {
            v = v.substring(0, v.length() - (v.endsWith("…") ? 2 : 1)).stripTrailing() + "…";
        }
        Text t = new Text(v);
        t.setFont(letra);
        t.setFill(Color.BLACK);
        t.setTextOrigin(VPos.TOP);
        t.setX(derecha ? x + ancho - t.getLayoutBounds().getWidth() : x);
        t.setY(y);
        return t;
    }
}
