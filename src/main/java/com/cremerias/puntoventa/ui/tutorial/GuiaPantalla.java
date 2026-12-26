package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.service.PreferenciasService;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import java.util.ArrayList;
import java.util.List;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Guía de una pantalla: la primera vez que alguien entra a una pantalla le explica, en pasos
 * sencillos, para qué sirve, cómo es el trabajo de principio a fin y qué hace cada botón. Se vuelve a
 * abrir con «¿Cómo se usa?» del encabezado o desde el menú de la cuenta.
 *
 * <p>Vive en el hilo de JavaFX: la pantalla actual y la sesión se guardan aquí para que el botón del
 * encabezado de cualquier página la encuentre sin tener que pasarla por cada constructor.
 */
public final class GuiaPantalla {

    private static final PseudoClass ACTUAL = PseudoClass.getPseudoClass("actual");

    private static Dialogos dialogos;
    private static PreferenciasService preferencias;
    private static String usuarioId;
    private static String pantallaActual;
    /** Mientras el recorrido de bienvenida está abierto no se encima otra guía. */
    private static boolean enEspera;
    /**
     * La pantalla actual nunca se ha explicado a esta persona: el botón «¿Cómo se usa?» lo dice. Antes la
     * guía se abría sola en cada pantalla nueva y, con 30 pantallas, eso era lo que más abrumaba a quien
     * empezaba: cada clic en el menú le tapaba el trabajo con una explicación.
     */
    private static final javafx.beans.property.BooleanProperty NUEVA = new javafx.beans.property.SimpleBooleanProperty(false);
    /** Las pantallas que son todo el trabajo de alguien (la caja): ahí sí se explica sola la primera vez. */
    private static final java.util.Set<String> SE_ABRE_SOLA = java.util.Set.of("caja", "sup.caja");

    private final GuiasPantallas.Guia guia;
    /** La guía que está en pantalla y de qué pantalla es: al cambiar de pantalla se cierra. */
    private static GuiaPantalla abierta;
    private static String claveAbierta;
    private final Dialogo dialogo;
    private final StackPane escenario = new StackPane();
    private final Label contador = new Label();
    private final Label titulo = new Label();
    private final Label texto = new Label();
    private final VBox textos = new VBox(6, contador, titulo, texto);
    private final List<Circle> puntos = new ArrayList<>();
    private final Button anterior;
    private final Button siguiente;
    private SequentialTransition animacion;
    private int actual = -1;
    private boolean cerrada;

    private GuiaPantalla(GuiasPantallas.Guia guia) {
        this.guia = guia;
        dialogo = new Dialogo("Cómo se usa: " + guia.pantalla(), "Guía de la pantalla",
                "mdi2h-help-circle-outline", Dialogo.Tono.ACENTO);
        dialogo.getStyleClass().addAll("tutorial", "guia-pantalla");
        dialogo.setPrefWidth(Ilustraciones.ANCHO + 48);

        escenario.getStyleClass().add("tut-escenario");
        escenario.setMinHeight(190);
        contador.getStyleClass().add("tut-paso");
        titulo.getStyleClass().add("tut-titulo");
        titulo.setWrapText(true);
        texto.getStyleClass().add("tut-texto");
        texto.setWrapText(true);
        texto.setMinHeight(96);
        texto.setPrefHeight(96);
        texto.setAlignment(Pos.TOP_LEFT);

        HBox indicador = new HBox(6);
        indicador.setAlignment(Pos.CENTER);
        indicador.getStyleClass().add("tut-indicador");
        for (int i = 0; i < total(); i++) {
            Circle c = new Circle(4);
            c.getStyleClass().add("tut-punto");
            int destino = i;
            c.setOnMouseClicked(e -> ir(destino));
            puntos.add(c);
            indicador.getChildren().add(c);
        }
        indicador.setAccessibleText(total() + " pasos");

        dialogo.setContenido(escenario, textos, indicador);
        dialogo.agregarBoton("Cerrar", null, this::cerrar, "flat");
        dialogo.separarBotones();
        anterior = dialogo.agregarBoton("Anterior", "mdi2c-chevron-left", () -> ir(actual - 1));
        siguiente = dialogo.agregarBoton("Siguiente", null, this::avanzar, "accent");
        siguiente.setContentDisplay(ContentDisplay.RIGHT);
        dialogo.setAlConfirmar(this::avanzar);
        dialogo.setAlCancelar(this::cerrar);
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

    // ------------------------------------------------------------------ uso desde las pantallas

    /** Al iniciar sesión: a quién se le guardan las guías ya vistas y dónde se muestran. */
    public static void configurar(Dialogos dialogos, PreferenciasService preferencias, String usuarioId) {
        RecorridoGuiado.cerrarActual();
        GuiaPantalla.claveRecorrido = null;
        GuiaPantalla.dialogos = dialogos;
        GuiaPantalla.preferencias = preferencias;
        GuiaPantalla.usuarioId = usuarioId;
        GuiaPantalla.pantallaActual = null;
        GuiaPantalla.abierta = null;
        GuiaPantalla.claveAbierta = null;
        GuiaPantalla.enEspera = false;
    }

    /** Si hay una sesión con guías (para mostrar el botón «¿Cómo se usa?»). */
    public static boolean disponible() {
        return dialogos != null;
    }

    /** El recorrido de bienvenida se abrió: las guías esperan a que termine. */
    public static void esperarBienvenida() {
        enEspera = true;
    }

    /** Terminó la bienvenida: si la pantalla en la que está nunca se había explicado, se explica. */
    public static void terminoBienvenida() {
        enEspera = false;
        if ("avisos".equals(pantallaActual)) {
            // La bienvenida ya la explicó y ahí están los «Primeros pasos»: otra guía encima los taparía.
            if (preferencias != null && usuarioId != null) {
                preferencias.guardarGuiaVista(usuarioId, pantallaActual);
            }
        } else if (pantallaActual != null) {
            entrar(pantallaActual);
        }
    }

    /** Si la pantalla actual nunca se le ha explicado a esta persona (el botón de ayuda lo resalta). */
    public static javafx.beans.property.ReadOnlyBooleanProperty pantallaNuevaProperty() {
        return NUEVA;
    }

    /**
     * Se entró a una pantalla: queda como la actual. Si esta persona nunca había visto su guía, el botón
     * «¿Cómo se usa?» la ofrece; solo la caja la abre sola, porque es todo el trabajo de quien la usa.
     */
    public static void entrar(String clave) {
        situar(clave);
        if (dialogos == null || enEspera || GuiasPantallas.de(clave) == null) {
            return;
        }
        if (yaVista(clave)) {
            return;
        }
        if (!SE_ABRE_SOLA.contains(clave)) {
            NUEVA.set(true);
            return;
        }
        // Después de que la pantalla se dibuja, y sin encimarse a otra ventana (ej. «Caja con turno
        // abierto»): sale en cuanto esa se cierra, si la persona sigue en la misma pantalla.
        javafx.application.Platform.runLater(() -> {
            if (dialogos == null || !clave.equals(pantallaActual)) {
                return;
            }
            Dialogos d = dialogos;
            d.cuandoNoHayaAbiertos(() -> {
                if (d != dialogos || enEspera || !clave.equals(pantallaActual) || yaVista(clave)) {
                    return;
                }
                if (preferencias != null && usuarioId != null) {
                    preferencias.guardarGuiaVista(usuarioId, clave);
                }
                mostrar(clave);
            });
        });
    }

    /**
     * Se llegó a la pantalla a hacer algo concreto (con su ventana abierta): queda como la actual, pero la
     * guía espera a la siguiente visita para no encimarse a lo que se está haciendo.
     */
    public static void situar(String clave) {
        pantallaActual = clave;
        NUEVA.set(false);
        if (abierta != null && !clave.equals(claveAbierta)) {
            abierta.cerrar();
        }
        if (RecorridoGuiado.activo() && !clave.equals(claveRecorrido)) {
            RecorridoGuiado.cerrarActual();
        }
    }

    private static boolean yaVista(String clave) {
        return preferencias != null && usuarioId != null && preferencias.guiaVista(usuarioId, clave);
    }

    /** «¿Cómo se usa?»: vuelve a abrir la guía de la pantalla en la que está. */
    public static void mostrarActual() {
        if (pantallaActual != null) {
            if (preferencias != null && usuarioId != null) {
                preferencias.guardarGuiaVista(usuarioId, pantallaActual);
            }
            NUEVA.set(false);
            mostrar(pantallaActual);
        }
    }

    /** Si hay una guía para la pantalla en la que está (para el menú de la cuenta). */
    public static boolean hayGuiaActual() {
        return pantallaActual != null && GuiasPantallas.de(pantallaActual) != null;
    }

    /** Arma la guía y pasa por todos sus pasos sin mostrarla (para pruebas); devuelve cuántos tiene. */
    static int recorrerSinMostrar(String clave) {
        GuiaPantalla g = new GuiaPantalla(GuiasPantallas.de(clave));
        while (g.actual < g.total() - 1) {
            g.avanzar();
        }
        g.detenerAnimacion();
        return g.total();
    }

    /** De qué pantalla es el recorrido guiado abierto (null si no hay). */
    private static String claveRecorrido;

    /**
     * La guía es un recorrido sobre la pantalla real: señala cada parte y en los trabajos principales
     * la persona lo hace ella misma. Si no hay ventana donde ponerlo, se usa la guía en ventana.
     */
    private static void mostrar(String clave) {
        java.util.List<RecorridoGuiado.Paso> pasos = RecorridosGuiados.de(clave);
        if (!pasos.isEmpty() && dialogos != null) {
            if (abierta != null) {
                abierta.cerrar();
            }
            claveRecorrido = clave;
            RecorridoGuiado.iniciar(dialogos.raiz(), pasos, () -> claveRecorrido = null);
            return;
        }
        mostrarEnVentana(clave);
    }

    private static void mostrarEnVentana(String clave) {
        GuiasPantallas.Guia guia = GuiasPantallas.de(clave);
        if (guia != null && dialogos != null) {
            if (abierta != null) {
                abierta.cerrar();
            }
            GuiaPantalla g = new GuiaPantalla(guia);
            abierta = g;
            claveAbierta = clave;
            dialogos.mostrar(g.dialogo);
        }
    }

    // ------------------------------------------------------------------ pasos

    private int total() {
        return 1 + guia.puntos().size();
    }

    private void avanzar() {
        if (actual >= total() - 1) {
            cerrar();
        } else {
            ir(actual + 1);
        }
    }

    private void ir(int indice) {
        if (indice < 0 || indice >= total() || indice == actual) {
            return;
        }
        boolean adelante = indice > actual;
        actual = indice;
        detenerAnimacion();

        Node lienzo;
        if (indice == 0) {
            lienzo = flujo();
            titulo.setText("¿Para qué sirve esta pantalla?");
            texto.setText(guia.paraQue());
        } else {
            GuiasPantallas.Punto punto = guia.puntos().get(indice - 1);
            lienzo = iconoGrande(punto.icono(), indice);
            titulo.setText(punto.titulo());
            texto.setText(punto.texto());
        }
        escenario.getChildren().setAll(lienzo);
        contador.setText(indice == 0 ? "Así es el trabajo en esta pantalla"
                : "Paso " + indice + " de " + guia.puntos().size());
        dialogo.setAccessibleText(titulo.getText() + ". " + texto.getText());
        if (adelante) {
            Diseno.entrarDesdeDerecha(textos);
        } else {
            Diseno.aparecer(textos);
        }
        if (animacion != null && !Diseno.movimientoReducido()) {
            animacion.playFromStart();
        } else {
            Diseno.aparecer(lienzo);
        }

        for (int i = 0; i < puntos.size(); i++) {
            puntos.get(i).pseudoClassStateChanged(ACTUAL, i == indice);
        }
        anterior.setDisable(indice == 0);
        boolean ultimo = indice == total() - 1;
        siguiente.setText(ultimo ? "Entendido" : indice == 0 ? "Ver paso a paso" : "Siguiente");
        siguiente.setGraphic(new FontIcon(ultimo ? "mdi2c-check" : "mdi2c-chevron-right"));
        siguiente.requestFocus();
    }

    /** Las etapas del trabajo, numeradas y unidas con flechas; van apareciendo una tras otra. */
    private Node flujo() {
        FlowPane fila = new FlowPane(6, 10);
        fila.setAlignment(Pos.CENTER);
        fila.getStyleClass().add("guia-flujo");
        fila.setPrefWrapLength(Ilustraciones.ANCHO - 16);
        animacion = new SequentialTransition();
        List<GuiasPantallas.Etapa> etapas = guia.flujo();
        for (int i = 0; i < etapas.size(); i++) {
            GuiasPantallas.Etapa etapa = etapas.get(i);
            Label numero = new Label(String.valueOf(i + 1));
            numero.getStyleClass().add("guia-etapa-numero");
            FontIcon icono = new FontIcon(etapa.icono());
            icono.getStyleClass().add("guia-etapa-icono");
            Label nombre = new Label(etapa.texto());
            nombre.getStyleClass().add("guia-etapa-texto");
            nombre.setWrapText(true);
            nombre.setMaxWidth(118);
            nombre.setAlignment(Pos.CENTER);
            nombre.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
            VBox tarjeta = new VBox(4, numero, icono, nombre);
            tarjeta.setAlignment(Pos.TOP_CENTER);
            tarjeta.getStyleClass().add("guia-etapa");
            tarjeta.setPrefWidth(126);
            fila.getChildren().add(tarjeta);
            animacion.getChildren().add(entrada(tarjeta));
            if (i < etapas.size() - 1) {
                FontIcon flecha = new FontIcon("mdi2a-arrow-right-thick");
                flecha.getStyleClass().add("guia-flecha");
                fila.getChildren().add(flecha);
                animacion.getChildren().add(entrada(flecha));
            }
        }
        StackPane lienzo = new StackPane(fila);
        lienzo.getStyleClass().add("tut-lienzo");
        lienzo.setPrefWidth(Ilustraciones.ANCHO);
        lienzo.setMinHeight(180);
        return lienzo;
    }

    private static ParallelTransition entrada(Node nodo) {
        if (!Diseno.movimientoReducido()) {
            nodo.setOpacity(0);
        }
        FadeTransition aparece = new FadeTransition(Duration.millis(260), nodo);
        aparece.setFromValue(0);
        aparece.setToValue(1);
        TranslateTransition sube = new TranslateTransition(Duration.millis(260), nodo);
        sube.setFromY(10);
        sube.setToY(0);
        return new ParallelTransition(aparece, sube);
    }

    /** El ícono del paso, grande y con su número, para ubicarlo de un vistazo. */
    private Node iconoGrande(String icono, int numero) {
        FontIcon figura = new FontIcon(icono);
        figura.getStyleClass().add("guia-icono-grande");
        Circle fondo = new Circle(58);
        fondo.getStyleClass().add("guia-icono-fondo");
        Label marca = new Label(String.valueOf(numero));
        marca.getStyleClass().add("guia-icono-numero");
        StackPane.setAlignment(marca, Pos.TOP_RIGHT);
        StackPane circulo = new StackPane(fondo, figura, marca);
        circulo.setMaxSize(130, 130);
        StackPane lienzo = new StackPane(circulo);
        lienzo.getStyleClass().add("tut-lienzo");
        lienzo.setPrefWidth(Ilustraciones.ANCHO);
        lienzo.setMinHeight(180);

        javafx.animation.ScaleTransition crece = new javafx.animation.ScaleTransition(Duration.millis(320), circulo);
        crece.setFromX(0.7);
        crece.setFromY(0.7);
        crece.setToX(1);
        crece.setToY(1);
        animacion = new SequentialTransition(new ParallelTransition(crece, entrada(circulo)));
        return lienzo;
    }

    private void detenerAnimacion() {
        if (animacion != null) {
            animacion.stop();
            animacion = null;
        }
    }

    private void cerrar() {
        if (abierta == this) {
            abierta = null;
            claveAbierta = null;
        }
        if (cerrada) {
            return;
        }
        cerrada = true;
        detenerAnimacion();
        dialogo.cerrar();
    }
}
