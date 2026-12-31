package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.CaducidadService;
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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * La etiqueta que se pone en el anaquel o en el refrigerador: el nombre, el precio en grande y el código de
 * barras. Negro sobre blanco, para que salga igual de clara en la impresora de tickets y en una normal.
 */
public final class EtiquetaPrecio {

    /** 64 × 37 mm, en puntos (1/72 de pulgada): tres a lo ancho en una hoja carta y una en el rollo de tickets. */
    static final double ANCHO = 181;
    static final double ALTO = 104;
    private static final double SEPARACION = 6;

    /**
     * Lo que dice una etiqueta.
     *
     * @param lote   folio de la entrada; nulo si no se imprime
     * @param caduca nulo si no se imprime o no se sabe
     */
    public record Etiqueta(Producto producto, long precioCentavos, String lote, LocalDate caduca) {
        public static Etiqueta sencilla(Producto p) {
            return new Etiqueta(p, p.precioCentavos(), null, null);
        }
    }

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("es-MX"));

    private EtiquetaPrecio() {
    }

    /**
     * Una por cada entrada que todavía tiene la tienda, con su precio y su fecha. Lo que no tiene existencia lleva
     * una sencilla.
     *
     * @param entradas lo que hay en esa tienda, por lote
     */
    public static List<Etiqueta> conCaducidad(List<Producto> productos, Map<String, CaducidadService.Entrada> entradas) {
        List<Etiqueta> etiquetas = new ArrayList<>();
        for (Producto p : productos) {
            List<Etiqueta> suyas = p.tramos().stream().filter(t -> entradas.containsKey(t.loteId())).map(t -> {
                CaducidadService.Entrada e = entradas.get(t.loteId());
                return new Etiqueta(p, t.precioCentavos(), e.folio(), e.caduca());
            }).toList();
            etiquetas.addAll(suyas.isEmpty() ? List.of(Etiqueta.sencilla(p)) : suyas);
        }
        return etiquetas;
    }

    public static Region crear(Etiqueta etiqueta) {
        Producto p = etiqueta.producto();
        Label nombre = new Label(p.nombre());
        nombre.setWrapText(true);
        // Con caducidad hay un renglón más: con la letra más chica, el nombre sigue cabiendo en dos.
        boolean apretada = etiqueta.caduca() != null;
        double letra = letraDelNombre(p.nombre(), apretada ? 9 : 11, apretada ? 23 : 32);
        nombre.setMaxHeight(32);
        nombre.setMinHeight(0);
        nombre.setAlignment(Pos.CENTER);
        nombre.setStyle("-fx-font-size: " + letra + "px; -fx-font-weight: bold; -fx-text-fill: black; -fx-text-alignment: center;");
        Label precio = new Label(Dinero.formatear(etiqueta.precioCentavos()));
        precio.setMinHeight(Region.USE_PREF_SIZE);
        precio.setStyle("-fx-font-family: 'Inter Bold'; -fx-font-size: " + (apretada ? 23 : 28) + "px; -fx-font-weight: bold; -fx-text-fill: black;"
                + " -fx-padding: -6 0 -6 0;");
        VBox caja = new VBox(1, nombre, precio);
        // En un renglón, para que quepa junto con el código de barras.
        String detalle = (p.unidad() == Unidad.KG ? "por kilo" : "")
                + (etiqueta.caduca() == null ? "" : (p.unidad() == Unidad.KG ? " · " : "") + "Caduca " + FECHA.format(etiqueta.caduca()).replace(".", ""));
        if (!detalle.isEmpty()) {
            Label por = new Label(detalle);
            por.setMinHeight(Region.USE_PREF_SIZE);
            por.setStyle("-fx-font-size: 10px; -fx-text-fill: black;" + (etiqueta.caduca() == null ? "" : " -fx-font-weight: bold;"));
            caja.getChildren().add(por);
        }
        String pie = etiqueta.lote() == null ? "" : "Lote " + etiqueta.lote();
        if (p.codigoBarras() != null && !p.codigoBarras().isBlank()) {
            Node barras = barras(p.codigoBarras());
            if (barras != null) {
                caja.getChildren().add(barras);
                pie = p.codigoBarras() + (pie.isEmpty() ? "" : "  ·  " + pie);
            }
        }
        if (!pie.isEmpty()) {
            Label numero = new Label(pie);
            numero.setMinHeight(Region.USE_PREF_SIZE);
            numero.setStyle("-fx-font-size: 7px; -fx-text-fill: black;");
            caja.getChildren().add(numero);
        }
        caja.setAlignment(Pos.CENTER);
        caja.setMinSize(ANCHO, ALTO);
        caja.setPrefSize(ANCHO, ALTO);
        caja.setMaxSize(ANCHO, ALTO);
        caja.setStyle("-fx-background-color: white; -fx-border-color: black; -fx-border-width: 0.6; -fx-padding: 4 6 4 6;");
        return caja;
    }

    /** Un nombre largo achica su letra antes de cortarse: al final viene lo que distingue una presentación de otra. */
    static double letraDelNombre(String nombre, double normal, double alto) {
        javafx.scene.text.Text medida = new javafx.scene.text.Text(nombre);
        medida.setWrappingWidth(ANCHO - 14);
        for (double letra = normal; letra > 6; letra -= 0.5) {
            medida.setFont(javafx.scene.text.Font.font("Inter", javafx.scene.text.FontWeight.BOLD, letra));
            if (medida.getLayoutBounds().getHeight() <= alto) {
                return letra;
            }
        }
        return 6;
    }

    /**
     * Las rayas de ese código, o null si trae letras que no se admiten. Solo con 13 números va como los de fábrica: con 12,
     * esa forma le agrega uno al final y la caja no lo encontraba.
     */
    static BitMatrix rayas(String codigo) {
        if (codigo.length() == 13) {
            try {
                return new EAN13Writer().encode(codigo, BarcodeFormat.EAN_13, 0, 1);
            } catch (IllegalArgumentException noEsDeFabrica) {
                // sigue abajo
            }
        }
        try {
            return new Code128Writer().encode(codigo, BarcodeFormat.CODE_128, 0, 1);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Las barras como dibujo (no como imagen): el lector las lee aunque la impresora sea de poca calidad. */
    private static Node barras(String codigo) {
        BitMatrix m = rayas(codigo);
        if (m == null) {
            return null;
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
    public static String imprimir(List<Etiqueta> productos, boolean rollo, Window ventana) {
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

    static List<Node> paginas(List<Etiqueta> productos, double ancho, double alto) {
        int[] caben = caben(ancho, alto);
        double escala = Math.min(1, ancho / ANCHO); // un rollo más angosto las encoge en lugar de cortarlas
        List<Node> paginas = new ArrayList<>();
        for (int i = 0; i < productos.size(); i += caben[0] * caben[1]) {
            Group grupo = new Group();
            List<Etiqueta> estas = productos.subList(i, Math.min(productos.size(), i + caben[0] * caben[1]));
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
