package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.Node;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.Region;
import javafx.scene.transform.Scale;
import javafx.util.Duration;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Los totales que suben hasta su número y las barras que crecen. Todo dura lo mismo para que la pantalla se mueva
 * junta, y solo pasa cuando el dato cambia. Con las animaciones apagadas se ve el resultado de una vez.
 */
public final class Cifras {

    private static final Duration DURACION = Duration.millis(600);
    private static final Interpolator FRENANDO = Interpolator.SPLINE(.2, .7, .3, 1);
    private static final String ANIMACION = "cifras.animacion";
    private static final String MOSTRADO = "cifras.mostrado";
    private static final String LUGAR = "cifras.lugar";
    private static final double HOLGURA = 6;
    /** Un solo número con su signo o «$» antes y su unidad después; una hora, un folio o «3 de 5» no son para contar. */
    private static final Pattern NUMERO = Pattern.compile("([-−+]?\\$?[-−]?)(\\d[\\d,]*)(\\.\\d+)?(\\s?%|\\s?\\p{L}{1,10})?");
    private static final Pattern MES = Pattern.compile("(?i)\\s?(ene|feb|mar|abr|may|jun|jul|ago|sep|oct|nov|dic).*");

    /** Lo que trae escrito una cifra: con esto se escribe igual cualquier número intermedio. */
    record Partes(String antes, double numero, int decimales, String despues) {

        String con(double valor) {
            return antes + String.format(Locale.US, "%,." + decimales + "f", valor) + despues;
        }

        double conSigno() {
            return antes.contains("-") || antes.contains("−") ? -numero : numero;
        }
    }

    private Cifras() {
    }

    static Partes partes(String texto) {
        Matcher m = NUMERO.matcher(texto == null ? "" : texto);
        if (!m.matches()) {
            return null;
        }
        String entero = m.group(2);
        String despues = m.group(4) == null ? "" : m.group(4);
        if (entero.length() > 1 && entero.startsWith("0") || MES.matcher(despues).matches()) {
            return null; // un código o una fecha
        }
        String decimales = m.group(3) == null ? "" : m.group(3);
        Partes p = new Partes(m.group(1), Double.parseDouble(entero.replace(",", "") + decimales),
                Math.max(0, decimales.length() - 1), despues);
        return p.con(p.numero()).equals(texto) ? p : null; // si no se puede escribir igual, mejor no moverlo
    }

    /** Pone el total: sube (o baja) desde lo que se estaba viendo hasta el número nuevo. */
    public static void poner(Label etiqueta, String texto) {
        Partes p = partes(texto);
        double desde = etiqueta.getProperties().get(MOSTRADO) instanceof Double d ? d : 0;
        detener(etiqueta);
        etiqueta.setMinWidth(Region.USE_PREF_SIZE);
        etiqueta.setText(texto);
        double hasta = p == null ? 0 : p.conSigno();
        etiqueta.getProperties().put(MOSTRADO, hasta);
        if (p == null || desde == hasta || !seMueve(etiqueta)) {
            return;
        }
        // Su lugar se aparta desde el principio, con holgura porque un 8 es más ancho que un 1: lo de al lado no tiembla.
        etiqueta.setMinWidth(Math.ceil(etiqueta.prefWidth(-1)) + HOLGURA);
        if (etiqueta.getProperties().put(LUGAR, Boolean.TRUE) == null) { // con otro tamaño de letra ese lugar ya no sirve
            etiqueta.fontProperty().addListener((o, a, b) -> etiqueta.setMinWidth(Region.USE_PREF_SIZE));
        }
        double inicio = desde * hasta < 0 ? 0 : Math.abs(desde); // al cambiar de signo se cuenta desde cero
        DoubleProperty valor = new SimpleDoubleProperty(inicio);
        valor.addListener((o, a, v) -> {
            etiqueta.setText(p.con(v.doubleValue()));
            etiqueta.getProperties().put(MOSTRADO, hasta < 0 ? -v.doubleValue() : v.doubleValue());
        });
        etiqueta.setText(p.con(inicio));
        Timeline subir = new Timeline(new KeyFrame(DURACION, new KeyValue(valor, p.numero(), FRENANDO)));
        subir.setOnFinished(e -> {
            etiqueta.setText(texto);
            etiqueta.getProperties().put(MOSTRADO, hasta);
        });
        empezar(etiqueta, subir);
    }

    /** Una barra de avance que se llena hasta donde va. */
    public static void llenar(ProgressBar barra, double avance) {
        detener(barra);
        if (!seMueve(barra)) {
            barra.setProgress(avance);
            return;
        }
        empezar(barra, new Timeline(new KeyFrame(DURACION, new KeyValue(barra.progressProperty(), avance, FRENANDO))));
    }

    /** Las barras de la gráfica crecen desde su base; el eje y los letreros no se mueven. */
    public static void crecer(XYChart<?, ?> grafica, boolean acostadas) {
        detener(grafica);
        DoubleProperty parte = new SimpleDoubleProperty(1);
        for (XYChart.Series<?, ?> serie : grafica.getData()) {
            for (XYChart.Data<?, ?> dato : serie.getData()) {
                Node nodo = dato.getNode();
                Number monto = (Number) (acostadas ? dato.getXValue() : dato.getYValue());
                if (!(nodo instanceof Region barra) || monto == null) {
                    continue;
                }
                Scale escala = new Scale(1, 1);
                boolean abajoDeCero = monto.doubleValue() < 0;
                if (acostadas) {
                    escala.xProperty().bind(parte);
                    if (abajoDeCero) {
                        escala.pivotXProperty().bind(barra.widthProperty());
                    }
                } else {
                    escala.yProperty().bind(parte);
                    if (!abajoDeCero) {
                        escala.pivotYProperty().bind(barra.heightProperty());
                    }
                }
                barra.getTransforms().setAll(escala);
            }
        }
        if (Diseno.movimientoReducido()) {
            return;
        }
        parte.set(0);
        empezar(grafica, new Timeline(new KeyFrame(DURACION, new KeyValue(parte, 1, FRENANDO))));
    }

    private static boolean seMueve(Node nodo) {
        return !Diseno.movimientoReducido() && nodo.getScene() != null && nodo.getScene().getWindow() != null
                && nodo.getScene().getWindow().isShowing();
    }

    private static void empezar(Node nodo, Animation animacion) {
        nodo.getProperties().put(ANIMACION, animacion);
        animacion.play();
    }

    private static void detener(Node nodo) {
        if (nodo.getProperties().remove(ANIMACION) instanceof Animation antes) {
            antes.stop();
        }
    }
}
