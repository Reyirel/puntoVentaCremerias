package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Dinero;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
import com.google.zxing.oned.EAN13Writer;
import javafx.geometry.Pos;
import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.Paper;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

/**
 * La etiqueta que se pone en el anaquel o en el refrigerador: el nombre, el precio en grande y el código de
 * barras. Negro sobre blanco, para que salga igual de clara en la impresora de tickets y en una normal.
 */
public final class EtiquetaPrecio {

    /** 64 × 37 mm, en puntos (1/72 de pulgada): tres a lo ancho en una hoja carta y una en el rollo de tickets. */
    static final double ANCHO = 181;
    static final double ALTO = 104;
    private static final double SEPARACION = 6;

    private EtiquetaPrecio() {
    }

    public static Region crear(Producto p) {
        Label nombre = new Label(p.nombre());
        nombre.setWrapText(true);
        nombre.setMaxHeight(32);
        nombre.setMinHeight(0);
        nombre.setAlignment(Pos.CENTER);
        nombre.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: black; -fx-text-alignment: center;");
        Label precio = new Label(Dinero.formatear(p.precioCentavos()));
        precio.setMinHeight(Region.USE_PREF_SIZE);
        precio.setStyle("-fx-font-family: 'Inter Bold'; -fx-font-size: 28px; -fx-font-weight: bold; -fx-text-fill: black;"
                + " -fx-padding: -6 0 -6 0;");
        VBox caja = new VBox(1, nombre, precio);
        if (p.unidad() == Unidad.KG) {
            Label por = new Label("por kilo");
            por.setMinHeight(Region.USE_PREF_SIZE);
            por.setStyle("-fx-font-size: 10px; -fx-text-fill: black;");
            caja.getChildren().add(por);
        }
        if (p.codigoBarras() != null && !p.codigoBarras().isBlank()) {
            Node barras = barras(p.codigoBarras());
            if (barras != null) {
                Label numero = new Label(p.codigoBarras());
                numero.setMinHeight(Region.USE_PREF_SIZE);
                numero.setStyle("-fx-font-size: 7px; -fx-text-fill: black;");
                caja.getChildren().addAll(barras, numero);
            }
        }
        caja.setAlignment(Pos.CENTER);
        caja.setMinSize(ANCHO, ALTO);
        caja.setPrefSize(ANCHO, ALTO);
        caja.setMaxSize(ANCHO, ALTO);
        caja.setStyle("-fx-background-color: white; -fx-border-color: black; -fx-border-width: 0.6; -fx-padding: 4 6 4 6;");
        return caja;
    }

    /** Las barras como dibujo (no como imagen): el lector las lee aunque la impresora sea de poca calidad. */
    private static Node barras(String codigo) {
        BitMatrix m;
        try {
            m = new EAN13Writer().encode(codigo, BarcodeFormat.EAN_13, 0, 1);
        } catch (IllegalArgumentException noEsEan) {
            try {
                m = new Code128Writer().encode(codigo, BarcodeFormat.CODE_128, 0, 1);
            } catch (IllegalArgumentException e) {
                return null; // trae letras que un código de barras no admite
            }
        }
        double modulo = Math.min(1.2, (ANCHO - 16) / m.getWidth());
        Pane dibujo = new Pane();
        dibujo.setPrefSize(m.getWidth() * modulo, 20);
        dibujo.setMinSize(m.getWidth() * modulo, 20);
        dibujo.setMaxSize(m.getWidth() * modulo, 20);
        for (int x = 0; x < m.getWidth(); x++) {
            int fin = x;
            while (fin < m.getWidth() && m.get(fin, 0)) {
                fin++;
            }
            if (fin > x) {
                dibujo.getChildren().add(new Rectangle(x * modulo, 0, (fin - x) * modulo, 20));
                x = fin;
            }
        }
        return dibujo;
    }

    /** Cuántas caben a lo ancho y a lo alto en una hoja con ese espacio (siempre al menos una). */
    static int[] caben(double ancho, double alto) {
        return new int[]{Math.max(1, (int) ((ancho + SEPARACION) / (ANCHO + SEPARACION))),
                Math.max(1, (int) ((alto + SEPARACION) / (ALTO + SEPARACION)))};
    }

    /**
     * Las manda a imprimir, acomodadas para no desperdiciar papel. Windows pregunta en cuál impresora.
     *
     * @param rollo en el papel de los tickets; si no, en hojas
     * @return el problema, o null si se imprimieron; vacío si la persona canceló
     */
    public static String imprimir(List<Producto> productos, boolean rollo, Window ventana) {
        PrinterJob trabajo = PrinterJob.createPrinterJob();
        if (trabajo == null) {
            return "No hay ninguna impresora instalada en este equipo.";
        }
        if (!trabajo.showPrintDialog(ventana)) {
            trabajo.cancelJob();
            return "";
        }
        PageLayout hoja = rollo ? Impresion.paginaDeRollo(trabajo.getPrinter()) : carta(trabajo.getPrinter());
        for (Node pagina : paginas(productos, hoja.getPrintableWidth(), hoja.getPrintableHeight())) {
            if (!trabajo.printPage(hoja, pagina)) {
                trabajo.cancelJob();
                return "La impresora no respondió.";
            }
        }
        trabajo.endJob();
        return null;
    }

    private static PageLayout carta(Printer impresora) {
        return impresora.getPrinterAttributes().getSupportedPapers().contains(Paper.NA_LETTER)
                ? impresora.createPageLayout(Paper.NA_LETTER, PageOrientation.PORTRAIT, Printer.MarginType.HARDWARE_MINIMUM)
                : impresora.getDefaultPageLayout();
    }

    static List<Node> paginas(List<Producto> productos, double ancho, double alto) {
        int[] caben = caben(ancho, alto);
        double escala = Math.min(1, ancho / ANCHO); // un rollo más angosto las encoge en lugar de cortarlas
        List<Node> paginas = new ArrayList<>();
        for (int i = 0; i < productos.size(); i += caben[0] * caben[1]) {
            Group grupo = new Group();
            List<Producto> estas = productos.subList(i, Math.min(productos.size(), i + caben[0] * caben[1]));
            for (int j = 0; j < estas.size(); j++) {
                Region e = crear(estas.get(j));
                e.relocate((j % caben[0]) * (ANCHO + SEPARACION), (j / caben[0]) * (ALTO + SEPARACION));
                grupo.getChildren().add(e);
            }
            grupo.getTransforms().add(new Scale(escala, escala));
            Group pagina = new Group(grupo);
            // Sin una ventana, los textos no toman su letra ni su tamaño.
            new Scene(pagina);
            pagina.applyCss();
            pagina.layout();
            paginas.add(pagina);
        }
        return paginas;
    }
}
