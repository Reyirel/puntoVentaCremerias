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
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Impresión de tickets en la impresora predeterminada del sistema.
 *
 * <p>Pensada para impresoras térmicas de recibo de 80 mm (p. ej. Epson TM-T20IV-SP): en vez
 * de usar el papel por defecto del controlador (a veces carta, pensado para hojas sueltas),
 * se busca entre los papeles que reporta la propia impresora el que corresponde al rollo, para
 * que el ticket no salga recortado por un lado ni se imprima más chico de lo necesario.</p>
 *
 * <p>Una impresora térmica solo tiene un color (el del papel al quemarse), así que el
 * contraste se logra con negritas: lo que marca {@link TicketTexto.Enfasis#DESTACADO} sale en
 * negrita (y {@code GRANDE}, además, con letra más grande) y el resto en regular, ambos en negro puro, en vez de un gris parejo y desvaído.</p>
 *
 * <p>Si aun así sale tenue (cabezal gastado, papel de baja sensibilidad o densidad baja en el
 * controlador), se puede pedir todo en negritas: es una preferencia del equipo. La densidad del
 * controlador y el tipo de papel no se pueden corregir desde aquí.</p>
 */
public final class Impresion {

    private static final Logger log = LoggerFactory.getLogger(Impresion.class);

    private static final double PUNTOS_POR_PULGADA = 72.0;
    private static final double ANCHO_ROLLO_MM = 80;
    private static final double TOLERANCIA_ANCHO_MM = 15;
    /** Los papeles del mismo rollo difieren en décimas de milímetro. */
    private static final double MISMO_ANCHO_PT = 3;
    private static final double TAMANO_FUENTE = 9;
    /** 30 letras de este tamaño miden lo mismo que 40 de las normales. */
    private static final double TAMANO_GRANDE = 12;

    private static volatile boolean todoEnNegritas;
    private static volatile Consumer<Boolean> guardarPreferencia = valor -> { };

    private Impresion() {
    }

    /** Preferencia del equipo al arrancar y cómo guardarla cuando se cambie desde un ticket. */
    public static void configurar(boolean negritas, Consumer<Boolean> guardar) {
        todoEnNegritas = negritas;
        guardarPreferencia = guardar == null ? valor -> { } : guardar;
    }

    public static boolean todoEnNegritas() {
        return todoEnNegritas;
    }

    public static void setTodoEnNegritas(boolean negritas) {
        todoEnNegritas = negritas;
        guardarPreferencia.accept(negritas);
    }

    /** @return mensaje de error, o {@code null} si se envió a imprimir. */
    public static String imprimir(List<TicketTexto.Linea> lineas) {
        PrinterJob trabajo = PrinterJob.createPrinterJob();
        if (trabajo == null) {
            return "No hay ninguna impresora instalada en este equipo.";
        }
        Contenido contenido = construirContenido(lineas);
        PageLayout pagina = paginaPara(trabajo.getPrinter(), contenido);
        // JavaFX imprime cada unidad del dibujo como un punto (1/72"), comprobado midiendo lo impreso. Antes se
        // convertía como si fueran px de pantalla y, con 72 mm útiles, los centavos quedaban fuera del papel.
        double escala = escala(pagina.getPrintableWidth(), contenido.anchoPx);
        try {
            for (Group hoja : hojas(contenido, pagina.getPrintableHeight() / escala)) {
                // Desde la esquina: encogido desde el centro, quedaba corrido a la derecha y se cortaba igual.
                hoja.getTransforms().add(new javafx.scene.transform.Scale(escala, escala));
                if (!trabajo.printPage(pagina, hoja)) {
                    trabajo.cancelJob();
                    return "La impresora no respondió.";
                }
            }
            trabajo.endJob();
            return null;
        } catch (RuntimeException e) {
            log.error("Error al imprimir", e);
            return "Error al imprimir: " + e.getMessage();
        }
    }

    /** Cuánto se encoge el ticket para caber en el papel; nunca se agranda. */
    static double escala(double anchoUtil, double anchoTicket) {
        return anchoTicket <= 0 ? 1 : Math.min(1, anchoUtil / anchoTicket);
    }

    /** @param finales dónde termina cada renglón, de arriba abajo */
    private record Contenido(List<Node> renglones, List<Double> finales, double anchoPx) {
        double alto() {
            return finales.isEmpty() ? 0 : finales.getLast();
        }
    }

    /** El ticket en las hojas que haga falta: en una sola, a uno largo se le perdía el final, donde va el total. */
    private static List<Group> hojas(Contenido contenido, double altoUtil) {
        List<Group> hojas = new ArrayList<>();
        List<Integer> cortes = cortes(contenido.finales, altoUtil);
        for (int i = 0; i < cortes.size(); i++) {
            int desde = cortes.get(i);
            int hasta = i + 1 < cortes.size() ? cortes.get(i + 1) : contenido.renglones.size();
            double arriba = desde == 0 ? 0 : contenido.finales.get(desde - 1);
            List<Node> suyos = contenido.renglones.subList(desde, hasta);
            suyos.forEach(n -> n.setLayoutY(-arriba));
            hojas.add(new Group(suyos));
        }
        return hojas;
    }

    /** Con qué renglón empieza cada hoja. */
    static List<Integer> cortes(List<Double> finales, double altoUtil) {
        List<Integer> cortes = new ArrayList<>(List.of(0));
        double arriba = 0;
        for (int i = 0; i < finales.size(); i++) {
            if (finales.get(i) - arriba > altoUtil + 0.01 && i > cortes.getLast()) {
                cortes.add(i);
                arriba = finales.get(i - 1);
            }
        }
        return cortes;
    }

    /**
     * El papel del rollo; si el ticket no cabe, el más corto del mismo ancho donde sí quepa (o el más largo que haya). No se
     * usa siempre el más largo porque algunas impresoras sacan todo el papel aunque vaya en blanco.
     */
    private static PageLayout paginaPara(Printer impresora, Contenido contenido) {
        PageLayout normal = paginaDeRollo(impresora);
        if (cabe(normal, contenido)) {
            return normal;
        }
        try {
            List<PageLayout> largos = impresora.getPrinterAttributes().getSupportedPapers().stream()
                    .filter(p -> Math.abs(p.getWidth() - normal.getPaper().getWidth()) <= MISMO_ANCHO_PT
                            && p.getHeight() > normal.getPaper().getHeight())
                    .sorted(java.util.Comparator.comparingDouble(Paper::getHeight))
                    .map(p -> impresora.createPageLayout(p, PageOrientation.PORTRAIT, Printer.MarginType.HARDWARE_MINIMUM)).toList();
            return largos.stream().filter(p -> cabe(p, contenido)).findFirst()
                    .orElse(largos.isEmpty() ? normal : largos.getLast());
        } catch (RuntimeException e) {
            log.warn("No se pudo buscar un papel más largo; el ticket sale en varias hojas", e);
            return normal;
        }
    }

    private static boolean cabe(PageLayout pagina, Contenido contenido) {
        return contenido.alto() * escala(pagina.getPrintableWidth(), contenido.anchoPx) <= pagina.getPrintableHeight();
    }

    /** Un nodo de texto por línea (en vez de uno solo con todo el ticket) para poder variar la
     *  negrita línea por línea; se posicionan a mano, acumulando el alto de cada una. */
    private static Contenido construirContenido(List<TicketTexto.Linea> lineas) {
        List<Node> nodos = new ArrayList<>();
        List<Double> finales = new ArrayList<>();
        double y = 0;
        double anchoMaximo = 0;
        for (TicketTexto.Linea linea : lineas) {
            if (linea.texto().equals(TicketTexto.SEPARADOR)) {
                // Una raya de verdad en lugar de cuarenta guiones.
                Text ancho = new Text(linea.texto());
                ancho.setFont(fuente(linea.enfasis()));
                javafx.scene.shape.Line raya = new javafx.scene.shape.Line(0, y + 5, ancho.getLayoutBounds().getWidth(), y + 5);
                raya.setStroke(Color.BLACK);
                raya.setStrokeWidth(0.8);
                nodos.add(raya);
                anchoMaximo = Math.max(anchoMaximo, ancho.getLayoutBounds().getWidth());
                y += 10;
                finales.add(y);
                continue;
            }
            Text t = new Text(linea.texto());
            t.setFont(fuente(linea.enfasis()));
            t.setFill(Color.BLACK);
            // El origen por defecto es la línea base: si no se fija arriba, la parte superior
            // de cada línea queda fuera del área imprimible y se corta al imprimir.
            t.setTextOrigin(VPos.TOP);
            t.setY(y);
            y += t.getLayoutBounds().getHeight();
            anchoMaximo = Math.max(anchoMaximo, t.getLayoutBounds().getWidth());
            nodos.add(t);
            finales.add(y);
        }
        return new Contenido(nodos, finales, anchoMaximo);
    }

    private static Font fuente(TicketTexto.Enfasis enfasis) {
        boolean negrita = todoEnNegritas || enfasis != TicketTexto.Enfasis.NORMAL;
        return Font.font("Monospaced", negrita ? FontWeight.BOLD : FontWeight.NORMAL,
                enfasis == TicketTexto.Enfasis.GRANDE ? TAMANO_GRANDE : TAMANO_FUENTE);
    }

    /** Busca, entre los papeles que reporta la impresora, el más parecido al rollo térmico de
     *  80 mm y arma una página con el menor margen posible. Si no hay ninguno parecido (por
     *  ejemplo, una impresora normal sin rollo), se usa el papel por defecto de la impresora. */
    static PageLayout paginaDeRollo(Printer impresora) {
        try {
            double anchoObjetivoPt = ANCHO_ROLLO_MM * PUNTOS_POR_PULGADA / 25.4;
            double toleranciaPt = TOLERANCIA_ANCHO_MM * PUNTOS_POR_PULGADA / 25.4;
            Paper mejor = null;
            double mejorDiferencia = Double.MAX_VALUE;
            for (Paper candidato : impresora.getPrinterAttributes().getSupportedPapers()) {
                double diferencia = Math.abs(candidato.getWidth() - anchoObjetivoPt);
                if (diferencia < mejorDiferencia) {
                    mejorDiferencia = diferencia;
                    mejor = candidato;
                }
            }
            if (mejor != null && mejorDiferencia <= toleranciaPt) {
                return impresora.createPageLayout(mejor, PageOrientation.PORTRAIT, Printer.MarginType.HARDWARE_MINIMUM);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo buscar el papel del rollo térmico; se usa el de la impresora", e);
        }
        return impresora.getDefaultPageLayout();
    }
}
