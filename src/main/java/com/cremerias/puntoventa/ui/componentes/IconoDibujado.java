package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import javafx.scene.shape.QuadCurveTo;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Text;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;

/**
 * Un ícono que se dibuja solo al aparecer: primero se traza su contorno, como a mano, y luego se rellena. Sirve con
 * cualquier ícono, porque el contorno sale de la misma letra. Se dibuja una vez y se queda quieto; si la lista se
 * pone al día mientras se está viendo, no vuelve a empezar. Con las animaciones apagadas sale ya dibujado.
 */
final class IconoDibujado extends StackPane {

    private static final Duration ESPERA = Duration.millis(140);
    private static final Duration TRAZO = Duration.millis(900);
    private static final Duration RELLENO = Duration.millis(260);
    /** Se quitó y se volvió a poner antes de esto: es la misma pantalla que se actualizó, no una visita nueva. */
    private static final long MISMA_VISITA_MS = 5_000;

    private final FontIcon icono;
    private Group trazos;
    private Timeline dibujo;
    private long ultimaVez;

    IconoDibujado(String literal) {
        icono = new FontIcon(literal);
        getChildren().add(icono);
        sceneProperty().addListener((o, antes, escena) -> {
            if (escena == null) {
                terminar();
                ultimaVez = System.currentTimeMillis();
            } else if (!Diseno.movimientoReducido() && System.currentTimeMillis() - ultimaVez > MISMA_VISITA_MS) {
                icono.setOpacity(0);
                // Ya con los estilos puestos: de ahí salen el tamaño y el color.
                Platform.runLater(this::dibujar);
            }
        });
    }

    private void dibujar() {
        if (getScene() == null || dibujo != null) {
            icono.setOpacity(1);
            return;
        }
        applyCss();
        List<Path> lineas = contorno(icono);
        trazos = new Group();
        trazos.setManaged(false);
        trazos.setMouseTransparent(true);
        trazos.layoutXProperty().bind(icono.layoutXProperty());
        trazos.layoutYProperty().bind(icono.layoutYProperty());
        dibujo = new Timeline();
        double fin = ESPERA.toMillis() + TRAZO.toMillis();
        for (Path linea : lineas) {
            double largo = largo(linea);
            linea.setFill(null);
            linea.strokeProperty().bind(icono.fillProperty());
            linea.setStrokeWidth(1.2);
            linea.setStrokeLineCap(StrokeLineCap.BUTT);
            linea.setStrokeLineJoin(StrokeLineJoin.ROUND);
            linea.getStrokeDashArray().setAll(largo, largo);
            linea.setStrokeDashOffset(largo);
            trazos.getChildren().add(linea);
            dibujo.getKeyFrames().addAll(
                    new KeyFrame(ESPERA, new KeyValue(linea.strokeDashOffsetProperty(), largo)),
                    new KeyFrame(Duration.millis(fin), new KeyValue(linea.strokeDashOffsetProperty(), 0,
                            Interpolator.EASE_BOTH)));
        }
        dibujo.getKeyFrames().addAll(
                new KeyFrame(Duration.millis(fin - 120), new KeyValue(icono.opacityProperty(), 0),
                        new KeyValue(trazos.opacityProperty(), 1)),
                new KeyFrame(Duration.millis(fin - 120 + RELLENO.toMillis()),
                        new KeyValue(icono.opacityProperty(), 1, Interpolator.EASE_BOTH),
                        new KeyValue(trazos.opacityProperty(), 0, Interpolator.EASE_IN)));
        dibujo.setOnFinished(e -> terminar());
        getChildren().add(trazos);
        dibujo.play();
    }

    private void terminar() {
        if (dibujo != null) {
            dibujo.stop();
            dibujo = null;
        }
        if (trazos != null) {
            getChildren().remove(trazos);
            trazos = null;
        }
        icono.setOpacity(1);
    }

    /** Las líneas que forman la letra del ícono, cada una por separado para que todas acaben al mismo tiempo. */
    static List<Path> contorno(Text letra) {
        Text suelta = new Text(letra.getText());
        suelta.setFont(letra.getFont());
        Path todo = (Path) Shape.union(suelta, new Path());
        List<Path> lineas = new ArrayList<>();
        for (PathElement e : todo.getElements()) {
            if (e instanceof MoveTo) {
                lineas.add(new Path());
            }
            lineas.getLast().getElements().add(e);
        }
        lineas.removeIf(l -> largo(l) < 1);
        return lineas;
    }

    static double largo(Path linea) {
        double total = 0, x = 0, y = 0, inicioX = 0, inicioY = 0;
        for (PathElement e : linea.getElements()) {
            double antesX = x, antesY = y;
            switch (e) {
                case MoveTo m -> {
                    x = inicioX = m.getX();
                    y = inicioY = m.getY();
                    continue;
                }
                case LineTo l -> {
                    x = l.getX();
                    y = l.getY();
                    total += Math.hypot(x - antesX, y - antesY);
                }
                case QuadCurveTo q -> {
                    x = q.getX();
                    y = q.getY();
                    total += curva(antesX, antesY, antesX + (q.getControlX() - antesX) * 2 / 3,
                            antesY + (q.getControlY() - antesY) * 2 / 3, x + (q.getControlX() - x) * 2 / 3,
                            y + (q.getControlY() - y) * 2 / 3, x, y);
                }
                case CubicCurveTo c -> {
                    x = c.getX();
                    y = c.getY();
                    total += curva(antesX, antesY, c.getControlX1(), c.getControlY1(), c.getControlX2(),
                            c.getControlY2(), x, y);
                }
                case ClosePath c -> {
                    x = inicioX;
                    y = inicioY;
                    total += Math.hypot(x - antesX, y - antesY);
                }
                default -> {
                }
            }
        }
        return total;
    }

    private static double curva(double x0, double y0, double x1, double y1, double x2, double y2, double x3, double y3) {
        double total = 0, px = x0, py = y0;
        for (int i = 1; i <= 12; i++) {
            double t = i / 12.0, u = 1 - t;
            double x = u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3;
            double y = u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3;
            total += Math.hypot(x - px, y - py);
            px = x;
            py = y;
        }
        return total;
    }
}
