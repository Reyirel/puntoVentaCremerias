package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import javafx.animation.Animation;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;

/**
 * Recorrido de bienvenida: unos pasos con una ilustración animada cada uno, distintos para cada
 * rol. Aparece la primera vez que alguien entra en esta caja y se puede repetir desde el menú de la
 * cuenta. Se avanza con los botones, con las flechas o con Enter; Esc lo cierra.
 */
public final class Tutorial {

    private static final PseudoClass ACTUAL = PseudoClass.getPseudoClass("actual");

    private final List<PasosTutorial.Paso> pasos;
    private final Runnable alTerminar;
    private final Dialogo dialogo;
    private final StackPane escenario = new StackPane();
    private final Label contador = new Label();
    private final Label titulo = new Label();
    private final Label texto = new Label();
    private final VBox textos = new VBox(6, contador, titulo, texto);
    private final List<Circle> puntos = new ArrayList<>();
    private final Button anterior;
    private final Button siguiente;
    private Animation animacion;
    private int actual = -1;
    private boolean terminado;

    private Tutorial(Rol rol, Runnable alTerminar) {
        this.pasos = PasosTutorial.para(rol);
        this.alTerminar = alTerminar;
        dialogo = new Dialogo("Conoce el sistema", "Recorrido para " + rol.nombre().toLowerCase(),
                "mdi2s-school-outline", Dialogo.Tono.ACENTO);
        dialogo.getStyleClass().add("tutorial");
        dialogo.setPrefWidth(Ilustraciones.ANCHO + 48);

        escenario.getStyleClass().add("tut-escenario");
        escenario.setMinHeight(Ilustraciones.ALTO);
        contador.getStyleClass().add("tut-paso");
        titulo.getStyleClass().add("tut-titulo");
        titulo.setWrapText(true);
        texto.getStyleClass().add("tut-texto");
        texto.setWrapText(true);
        // Alto fijo para que los botones no brinquen de un paso a otro.
        texto.setMinHeight(78);
        texto.setPrefHeight(78);
        texto.setAlignment(Pos.TOP_LEFT);

        HBox indicador = new HBox(6);
        indicador.setAlignment(Pos.CENTER);
        indicador.getStyleClass().add("tut-indicador");
        for (int i = 0; i < pasos.size(); i++) {
            Circle c = new Circle(4);
            c.getStyleClass().add("tut-punto");
            int destino = i;
            c.setOnMouseClicked(e -> ir(destino));
            puntos.add(c);
            indicador.getChildren().add(c);
        }
        indicador.setAccessibleText(pasos.size() + " pasos");

        dialogo.setContenido(escenario, textos, indicador);
        dialogo.agregarBoton("Saltar tutorial", null, this::terminar, "flat");
        dialogo.separarBotones();
        anterior = dialogo.agregarBoton("Anterior", "mdi2c-chevron-left", () -> ir(actual - 1));
        siguiente = dialogo.agregarBoton("Siguiente", null, this::avanzar, "accent");
        siguiente.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
        siguiente.setGraphic(new FontIcon("mdi2c-chevron-right"));
        dialogo.setAlConfirmar(this::avanzar);
        dialogo.setAlCancelar(this::terminar);
        dialogo.setFocoInicial(siguiente);
        dialogo.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.RIGHT) {
                e.consume();
                avanzar();
            } else if (e.getCode() == KeyCode.LEFT) {
                e.consume();
                ir(actual - 1);
            }
        });
        ir(0);
    }

    /** Muestra el recorrido del rol; {@code alTerminar} corre al terminarlo o saltarlo (una sola vez). */
    public static void mostrar(Dialogos dialogos, Rol rol, Runnable alTerminar) {
        dialogos.mostrar(new Tutorial(rol, alTerminar).dialogo);
    }

    /** Paso que se está mostrando (para pruebas). */
    int pasoActual() {
        return actual;
    }

    private void avanzar() {
        if (actual >= pasos.size() - 1) {
            terminar();
        } else {
            ir(actual + 1);
        }
    }

    private void ir(int indice) {
        if (indice < 0 || indice >= pasos.size() || indice == actual) {
            return;
        }
        boolean adelante = indice > actual;
        actual = indice;
        PasosTutorial.Paso paso = pasos.get(indice);
        detenerAnimacion();

        Ilustraciones.Escena escena = paso.ilustracion().get();
        escenario.getChildren().setAll(escena.lienzo());
        animacion = escena.animacion();
        if (!Diseno.movimientoReducido()) {
            animacion.playFromStart();
        }

        contador.setText("Paso " + (indice + 1) + " de " + pasos.size());
        titulo.setText(paso.titulo());
        texto.setText(paso.texto());
        dialogo.setAccessibleText(paso.titulo() + ". " + paso.texto());
        if (adelante) {
            Diseno.entrarDesdeDerecha(textos);
        } else {
            Diseno.aparecer(textos);
        }
        Diseno.aparecer(escena.lienzo());

        for (int i = 0; i < puntos.size(); i++) {
            puntos.get(i).pseudoClassStateChanged(ACTUAL, i == indice);
        }
        anterior.setDisable(indice == 0);
        boolean ultimo = indice == pasos.size() - 1;
        siguiente.setText(ultimo ? "Empezar a trabajar" : "Siguiente");
        siguiente.setGraphic(new FontIcon(ultimo ? "mdi2c-check" : "mdi2c-chevron-right"));
        siguiente.requestFocus();
    }

    private void detenerAnimacion() {
        if (animacion != null) {
            animacion.stop();
            animacion = null;
        }
    }

    private void terminar() {
        if (terminado) {
            return;
        }
        terminado = true;
        detenerAnimacion();
        dialogo.cerrar();
        alTerminar.run();
    }
}
