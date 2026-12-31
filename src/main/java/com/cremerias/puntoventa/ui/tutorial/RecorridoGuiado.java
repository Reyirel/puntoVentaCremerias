package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.scene.transform.Scale;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Recorrido guiado sobre la pantalla real: oscurece todo menos la parte que explica, pone una burbuja
 * junto a ella y, en los pasos «hazlo tú», espera a que la persona pulse lo resaltado para seguir.
 * Fuera del hueco no se puede hacer clic, así nadie se pierde a mitad del recorrido.
 *
 * <p>Cada paso busca su objetivo en vivo (puede aparecer después, por ejemplo dentro del diálogo que
 * abrió el paso anterior). Si un paso «hazlo tú» ya mostró su objetivo y este desaparece (se cerró la
 * ventana), el recorrido sigue solo.
 */
public final class RecorridoGuiado {

    public enum Modo { VER, HACER }

    /** Un paso. {@code objetivo} puede ser null (burbuja al centro) y {@code escena} un dibujo animado opcional. */
    public record Paso(Function<Parent, Node> objetivo, String icono, String titulo, String texto, Modo modo,
                       Supplier<Ilustraciones.Escena> escena, boolean enVentana, Runnable alEntrar) {
        public Paso(Function<Parent, Node> objetivo, String icono, String titulo, String texto, Modo modo,
                    Supplier<Ilustraciones.Escena> escena) {
            this(objetivo, icono, titulo, texto, modo, escena, false, null);
        }

        /** El mismo paso, marcado como parte de una ventana (alta, surtido…) que la persona abrió. */
        public Paso dentroDeVentana() {
            return new Paso(objetivo, icono, titulo, texto, modo, escena, true, alEntrar);
        }

        /** El mismo paso, que antes de mostrarse hace algo (ir a su pantalla). */
        public Paso alEntrar(Runnable accion) {
            return new Paso(objetivo, icono, titulo, texto, modo, escena, enVentana, accion);
        }
    }

    private static final double MARGEN = 6;
    private static final double ANCHO_BURBUJA = 360;
    /** Lo que la burbuja le suma de ancho al dibujo (sus orillas), y de alto lo que va debajo de él. */
    private static final double ORILLAS = 38;
    private static final double ALTO_TEXTOS = 260;
    private static final PseudoClass PUNTO_ACTUAL = PseudoClass.getPseudoClass("actual");
    /** Si un objetivo no aparece en este tiempo, el paso se muestra al centro y se puede seguir. */
    private static final long ESPERA_NS = 2_500_000_000L;

    private static RecorridoGuiado actual;

    private final StackPane raiz;
    private final List<Paso> pasos;
    private final Runnable alTerminar;
    /** Solo si la persona llegó al final o si ella lo dejó; no corren si se cierra por otra cosa (cerrar sesión). */
    private Runnable alCompletar;
    private Runnable alSalir;
    private final Pane capa = new Pane();
    private final Rectangle anillo = new Rectangle();
    private final VBox burbuja = new VBox(8);
    private final Pane lienzo = new Pane();
    private final Scale escala = new Scale(1, 1);
    private final HBox puntos = new HBox(5);
    private final String textoFinal;
    private final double ancho;
    private Animation animacion;
    private final Label contador = new Label();
    private final Label titulo = new Label();
    private final Label texto = new Label();
    private final HBox pista = new HBox(6);
    private final Label pistaTexto = new Label();
    private final Button atras = new Button("Anterior", new FontIcon("mdi2c-chevron-left"));
    private final Button siguiente = new Button("Siguiente");
    private Button botonSalir;
    private final Button saltar = new Button("Saltar este paso");
    private final ListChangeListener<Node> alCambiarCapas = c -> Platform.runLater(this::alFrente);
    private final AnimationTimer reloj;
    private Shape sombra;
    private int indice = -1;
    private final javafx.event.EventHandler<KeyEvent> guardia;
    private Node objetivo;
    private boolean objetivoVisto;
    private long inicioPaso;
    private boolean alCentro;
    private EventHandler<ActionEvent> alAccion;
    private ChangeListener<Object> alElegir;
    private double hx, hy, hw, hh;
    private double sx = -1, sy, sw, sh;
    private boolean terminado;
    private FadeTransition latido;
    private int ventanasAlEmpezar;
    /** Ventanas abiertas al empezar el paso (sin el truco de {@link #ventanasAlEmpezar}). */
    private int ventanasAlEntrar;

    private static java.util.function.Predicate<String> alLeerCodigo;
    private final com.cremerias.puntoventa.ui.componentes.LecturaSuelta leido = new com.cremerias.puntoventa.ui.componentes.LecturaSuelta();

    private RecorridoGuiado(StackPane raiz, List<Paso> pasos, String textoSalir, String textoFinal,
                            Runnable alTerminar) {
        this.raiz = raiz;
        this.pasos = List.copyOf(pasos);
        this.textoFinal = textoFinal;
        this.alTerminar = alTerminar;
        capa.getStyleClass().add("recorrido-capa");
        capa.setPickOnBounds(false);
        // Los ModalPane de los diálogos se ponen al frente con viewOrder (-15): el recorrido va más arriba.
        capa.setViewOrder(-1000);
        anillo.getStyleClass().add("recorrido-anillo");
        anillo.setMouseTransparent(true);
        anillo.setArcWidth(14);
        anillo.setArcHeight(14);

        burbuja.getStyleClass().add("recorrido-burbuja");
        contador.getStyleClass().add("recorrido-contador");
        titulo.getStyleClass().add("recorrido-titulo");
        titulo.setWrapText(true);
        texto.getStyleClass().add("recorrido-texto");
        texto.setWrapText(true);
        texto.setMinHeight(Region.USE_PREF_SIZE);
        pistaTexto.setWrapText(true);
        pistaTexto.getStyleClass().add("recorrido-pista-texto");
        pista.getStyleClass().add("recorrido-pista");
        pista.setAlignment(Pos.CENTER_LEFT);
        pista.getChildren().addAll(new FontIcon("mdi2g-gesture-tap"), pistaTexto);
        pista.managedProperty().bind(pista.visibleProperty());
        lienzo.managedProperty().bind(lienzo.visibleProperty());

        Button salir = new Button(textoSalir);
        salir.getStyleClass().add("flat");
        salir.setOnAction(e -> {
            terminar();
            if (alSalir != null) {
                alSalir.run();
            }
        });
        atras.getStyleClass().add("flat");
        atras.setOnAction(e -> ir(indice - 1));
        saltar.getStyleClass().addAll("flat", "recorrido-saltar");
        saltar.setOnAction(e -> ir(despuesDeSaltar()));
        siguiente.getStyleClass().add("accent");
        siguiente.setOnAction(e -> ir(indice + 1));
        botonSalir = salir;
        salir.managedProperty().bind(salir.visibleProperty());
        saltar.managedProperty().bind(saltar.visibleProperty());
        siguiente.managedProperty().bind(siguiente.visibleProperty());
        // Con nombres largos («Ver las guías», «Probarlo ahora») la burbuja se ensancha en lugar de cortarlos.
        ancho = textoSalir.length() > 6 ? ANCHO_BURBUJA + 76 : ANCHO_BURBUJA;
        burbuja.setPrefWidth(ancho);
        burbuja.setMaxWidth(Math.max(ancho, Ilustraciones.ANCHO + ORILLAS));
        for (Button b : List.of(salir, atras, saltar, siguiente)) {
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        Region hueco = new Region();
        HBox.setHgrow(hueco, Priority.ALWAYS);
        HBox botones = new HBox(6, salir, hueco, atras, saltar, siguiente);
        botones.setAlignment(Pos.CENTER_RIGHT);
        siguiente.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
        puntos.setAlignment(Pos.CENTER);
        puntos.setPadding(new javafx.geometry.Insets(6, 0, 2, 0));
        puntos.managedProperty().bind(puntos.visibleProperty());
        puntos.setVisible(pasos.size() > 1);
        for (int i = 0; i < pasos.size(); i++) {
            Circle c = new Circle(4);
            c.getStyleClass().add("tut-punto");
            int destino = i;
            // A lo que está dentro de una ventana solo se llega abriéndola.
            if (!pasos.get(i).enVentana()) {
                c.setOnMouseClicked(e -> ir(destino));
            }
            puntos.getChildren().add(c);
        }
        burbuja.getChildren().addAll(lienzo, contador, titulo, texto, pista, puntos, botones);
        burbuja.addEventFilter(KeyEvent.KEY_PRESSED, e -> conTeclado(e, salir));
        // La pantalla de atrás puede quitarle el cursor (la caja lo regresa siempre a la búsqueda): mientras se lee un
        // paso, lo que se teclee afuera no llega a la venta.
        guardia = e -> {
            if (codigoDelLector(e, salir)) {
                e.consume();
                return;
            }
            if (!leyendo() || dialogo().apply(raiz) != null || dentroDeLaBurbuja(e.getTarget())) {
                return;
            }
            if (e.getEventType() == KeyEvent.KEY_PRESSED) {
                siguiente.requestFocus();
                conTeclado(e, salir);
            }
            e.consume();
        };
        burbuja.setManaged(false);

        capa.getChildren().addAll(anillo, burbuja);
        if (!Diseno.movimientoReducido()) {
            // El anillo «respira» para que la vista vaya directo a lo que hay que tocar.
            latido = new FadeTransition(Duration.millis(900), anillo);
            latido.setFromValue(1);
            latido.setToValue(0.45);
            latido.setAutoReverse(true);
            latido.setCycleCount(Animation.INDEFINITE);
            latido.play();
        }
        reloj = new AnimationTimer() {
            @Override
            public void handle(long ahora) {
                cuadro(ahora);
            }
        };
    }

    // ------------------------------------------------------------------ uso

    /** Empieza un recorrido encima de todo lo que hay en {@code raiz}; cierra el que hubiera. */
    public static void iniciar(StackPane raiz, List<Paso> pasos, Runnable alTerminar) {
        iniciar(raiz, pasos, "Cerrar guía", "Terminar", alTerminar);
    }

    /** Igual, diciendo cómo se llaman el botón para dejarlo y el del último paso. */
    public static void iniciar(StackPane raiz, List<Paso> pasos, String textoSalir, String textoFinal,
                               Runnable alTerminar) {
        iniciar(raiz, pasos, textoSalir, textoFinal, alTerminar, null, null);
    }

    /** Igual, distinguiendo si se completó o si la persona lo dejó antes. */
    static void iniciar(StackPane raiz, List<Paso> pasos, String textoSalir, String textoFinal, Runnable alTerminar,
                        Runnable alCompletar, Runnable alSalir) {
        cerrarActual();
        if (raiz == null || pasos.isEmpty()) {
            return;
        }
        RecorridoGuiado r = new RecorridoGuiado(raiz, pasos, textoSalir, textoFinal, alTerminar);
        r.alCompletar = alCompletar;
        r.alSalir = alSalir;
        actual = r;
        raiz.getChildren().add(r.capa);
        raiz.addEventFilter(KeyEvent.ANY, r.guardia);
        raiz.getChildren().addListener(r.alCambiarCapas);
        r.reloj.start();
        r.ir(0);
    }

    public static void cerrarActual() {
        if (actual != null) {
            actual.terminar();
        }
    }

    public static boolean activo() {
        return actual != null;
    }

    /** Hay un paso que solo se lee tapando la pantalla: lo que se teclee es para él, no para lo de atrás. */
    public static boolean leyendo() {
        return actual != null && !actual.terminado && actual.indice >= 0 && actual.capa.isVisible()
                && actual.pasos.get(actual.indice).modo() == Modo.VER;
    }

    // ------------------------------------------------------------------ pasos

    private boolean dentroDeLaBurbuja(Object n) {
        for (Node x = n instanceof Node nodo ? nodo : null; x != null; x = x.getParent()) {
            if (x == burbuja) {
                return true;
            }
        }
        return false;
    }

    /** Quien atiende y escanea ya quiere vender: la guía se cierra y el código va a la venta, en vez de pasar de paso. */
    private boolean codigoDelLector(KeyEvent e, Button salir) {
        long ahora = System.currentTimeMillis();
        if (e.getEventType() == KeyEvent.KEY_TYPED) {
            leido.tecla(e.getCharacter(), ahora);
            return false;
        }
        if (e.getEventType() != KeyEvent.KEY_PRESSED || e.getCode() != KeyCode.ENTER || !leyendo()
                || alLeerCodigo == null || dialogo().apply(raiz) != null) {
            return false;
        }
        java.util.function.Predicate<String> aDonde = alLeerCodigo;
        String codigo = leido.tomar(ahora);
        if (codigo == null || !aDonde.test(codigo)) {
            return false;
        }
        salir.fire();
        return true;
    }

    /** @param aDonde recibe lo que se escanee con una guía abierta; responde si lo tomó */
    public static void setAlLeerCodigo(java.util.function.Predicate<String> aDonde) {
        alLeerCodigo = aDonde;
    }

    /** Flechas para ir y venir, Enter para seguir y Esc para salir, sin soltar el teclado. */
    private void conTeclado(KeyEvent e, Button salir) {
        if (e.getCode() == KeyCode.RIGHT && siguiente.isVisible()) {
            siguiente.fire();
        } else if (e.getCode() == KeyCode.LEFT && !atras.isDisabled()) {
            atras.fire();
        } else if (e.getCode() == KeyCode.ESCAPE) {
            salir.fire();
        } else if (e.getCode() == KeyCode.ENTER && e.getTarget() instanceof Button b) {
            b.fire();
        } else {
            return;
        }
        e.consume();
    }

    /** Pone el dibujo del paso y lo echa a andar; con «Reducir animaciones» se queda quieto y completo. */
    private void ponerEscena(Supplier<Ilustraciones.Escena> escena) {
        detenerEscena();
        lienzo.setVisible(escena != null);
        if (escena == null) {
            return;
        }
        Ilustraciones.Escena nueva = escena.get();
        nueva.lienzo().getTransforms().setAll(escala);
        lienzo.getChildren().setAll(nueva.lienzo());
        animacion = nueva.animacion();
        if (!Diseno.movimientoReducido()) {
            animacion.playFromStart();
        }
    }

    private void detenerEscena() {
        if (animacion != null) {
            animacion.stop();
            animacion = null;
        }
        lienzo.getChildren().clear();
    }

    /** El dibujo se achica en ventanas chicas para que siempre quepan el texto y los botones. */
    private double anchoBurbuja(double w, double h) {
        if (!lienzo.isVisible()) {
            return Math.min(ancho, w - 24);
        }
        double e = Math.min(1, Math.min((w - 24 - ORILLAS) / Ilustraciones.ANCHO,
                (h - ALTO_TEXTOS) / Ilustraciones.ALTO));
        e = Math.max(0.55, e);
        if (Math.abs(escala.getX() - e) > 0.001 || lienzo.getPrefWidth() <= 0) {
            escala.setX(e);
            escala.setY(e);
            lienzo.setMinSize(Ilustraciones.ANCHO * e, Ilustraciones.ALTO * e);
            lienzo.setPrefSize(Ilustraciones.ANCHO * e, Ilustraciones.ALTO * e);
            lienzo.setMaxSize(Ilustraciones.ANCHO * e, Ilustraciones.ALTO * e);
        }
        return Math.min(w - 24, Ilustraciones.ANCHO * e + ORILLAS);
    }

    /** Si lo que se señala quedó fuera de la vista (menú o página larga), se recorre hasta que se vea. */
    private static void traerALaVista(Node nodo) {
        for (Node p = nodo.getParent(); p != null; p = p.getParent()) {
            if (p instanceof ScrollPane s && s.getContent() != null) {
                Bounds b = s.getContent().sceneToLocal(nodo.localToScene(nodo.getBoundsInLocal()));
                double visible = s.getViewportBounds().getHeight();
                double sobra = s.getContent().getBoundsInLocal().getHeight() - visible;
                double desde = s.getVvalue() * Math.max(0, sobra);
                if (sobra > 1 && (b.getMinY() < desde || b.getMaxY() > desde + visible)) {
                    double arriba = b.getHeight() > visible ? b.getMinY() : b.getCenterY() - visible / 2;
                    s.setVvalue(Math.max(0, Math.min(1, arriba / sobra)));
                }
                return;
            }
        }
    }

    /** Si se salta el «hazlo tú» que abre una ventana, tampoco tiene caso explicar lo que hay en ella. */
    private int despuesDeSaltar() {
        int siguientePaso = indice + 1;
        while (!pasos.get(indice).enVentana() && siguientePaso < pasos.size() && pasos.get(siguientePaso).enVentana()) {
            siguientePaso++;
        }
        return siguientePaso;
    }

    private void ir(int nuevo) {
        if (terminado) {
            return;
        }
        if (nuevo >= 0 && nuevo < pasos.size() && pasos.get(nuevo).enVentana() && pasos.get(nuevo).modo() == Modo.HACER
                && ventanasAbiertas() == 0) {
            // «Pulsa Cancelar» sin ninguna ventana abierta: no hay qué pulsar.
            ir(nuevo > indice ? nuevo + 1 : nuevo - 1);
            return;
        }
        if (nuevo >= pasos.size()) {
            terminar();
            if (alCompletar != null) {
                alCompletar.run();
            }
            return;
        }
        if (nuevo < 0) {
            return;
        }
        soltarObjetivo();
        indice = nuevo;
        objetivoVisto = false;
        ventanasAlEmpezar = ventanasAbiertas();
        ventanasAlEntrar = ventanasAlEmpezar;
        alCentro = false;
        inicioPaso = System.nanoTime();
        Paso p = pasos.get(indice);
        if (p.alEntrar() != null) {
            p.alEntrar().run();
        }
        contador.setText(pasos.size() > 1 ? "Paso " + (indice + 1) + " de " + pasos.size() : "");
        titulo.setText(p.titulo());
        titulo.setGraphic(p.icono() == null ? null : new FontIcon(p.icono()));
        texto.setText(p.texto());
        ponerEscena(p.escena());
        // Con dibujo, el texto aparta siempre el mismo alto para que los botones no brinquen.
        texto.setMinHeight(p.escena() == null ? Region.USE_PREF_SIZE : 84);
        texto.setAlignment(Pos.TOP_LEFT);
        for (int i = 0; i < puntos.getChildren().size(); i++) {
            puntos.getChildren().get(i).pseudoClassStateChanged(PUNTO_ACTUAL, i == indice);
        }
        boolean hacer = p.modo() == Modo.HACER && p.objetivo() != null;
        pista.setVisible(hacer);
        pistaTexto.setText("Hazlo tú: pulsa lo que está resaltado para seguir.");
        siguiente.setVisible(!hacer);
        saltar.setVisible(hacer);
        boolean ultimo = indice == pasos.size() - 1;
        // En el último ya no hay qué saltar: quedaba junto a «Empezar a trabajar», que hace lo mismo.
        botonSalir.setVisible(!ultimo || pasos.size() == 1);
        siguiente.setText(ultimo ? textoFinal : "Siguiente");
        siguiente.setGraphic(new FontIcon(ultimo ? "mdi2c-check" : "mdi2c-chevron-right"));
        atras.setDisable(indice == 0);
        burbuja.setAccessibleText(titulo.getText() + ". " + texto.getText());
        animarEntrada();
        // Con una ventana abierta el foco se queda en ella (para escribir en el campo que se señala).
        Platform.runLater(() -> {
            if (dialogo().apply(raiz) == null) {
                (hacer ? saltar : siguiente).requestFocus();
            }
        });
    }

    private void cuadro(long ahora) {
        if (terminado) {
            return;
        }
        // Las ventanas se ponen al frente al abrirse: el recorrido siempre queda encima de ellas.
        alFrente();
        Paso p = pasos.get(indice);
        // Se abrió una ventana que el recorrido no pidió (la persona pulsó algo justo antes de que
        // saliera): se hace a un lado y vuelve cuando la cierre, para no taparla.
        // También cuando lo que se explica quedó detrás de una ventana que ya estaba («¿Con cuánto empiezas?»).
        boolean estorba = p.modo() == Modo.VER && !p.enVentana()
                && (ventanasAbiertas() > ventanasAlEntrar || detrasDeUnaVentana(p));
        if (capa.isVisible() == estorba) {
            capa.setVisible(!estorba);
        }
        if (estorba) {
            return;
        }
        if (p.modo() == Modo.HACER && p.objetivo() != null && ventanasAbiertas() > ventanasAlEmpezar) {
            // Lo que pulsó abrió una ventana (aunque haya sido otro botón igual): sigue dentro de ella.
            ventanasAlEmpezar = Integer.MAX_VALUE;
            int esperado = indice;
            javafx.animation.PauseTransition espera = new javafx.animation.PauseTransition(Duration.millis(380));
            espera.setOnFinished(x -> {
                if (indice == esperado) {
                    ir(indice + 1);
                }
            });
            espera.play();
        }
        if (p.enVentana() && ventanasAbiertas() < ventanasAlEntrar) {
            // Cerró la ventana a la mitad (X, Esc o «Cancelar»): ya no tiene caso explicar sus campos.
            int siguientePaso = indice + 1;
            while (siguientePaso < pasos.size() && pasos.get(siguientePaso).enVentana()) {
                siguientePaso++;
            }
            ir(siguientePaso);
            return;
        }
        Node nodo = p.objetivo() == null ? null : buscarVisible(p.objetivo());
        if (nodo != objetivo) {
            if (objetivo != null && objetivoVisto && nodo == null && p.modo() == Modo.HACER) {
                // Se cerró la ventana del paso «hazlo tú» (guardó o canceló): sigue el recorrido.
                ir(indice + 1);
                return;
            }
            soltarObjetivo();
            objetivo = nodo;
            if (nodo != null) {
                objetivoVisto = true;
                traerALaVista(nodo);
                engancharObjetivo(nodo, p);
            }
        }
        double w = capa.getWidth();
        double h = capa.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (objetivo != null) {
            Bounds b = capa.sceneToLocal(objetivo.localToScene(objetivo.getLayoutBounds()));
            hx = Math.max(4, b.getMinX() - MARGEN);
            hy = Math.max(4, b.getMinY() - MARGEN);
            hw = Math.min(w - 8, b.getWidth() + 2 * MARGEN);
            hh = Math.min(h - 8, b.getHeight() + 2 * MARGEN);
            alCentro = false;
        } else {
            // Un paso «mira» que no encuentra su objetivo se explica al centro de una vez; uno «hazlo tú»
            // espera un momento por si su objetivo está por aparecer (la ventana que se acaba de abrir).
            boolean venció = p.modo() == Modo.VER || ahora - inicioPaso > ESPERA_NS;
            if (p.objetivo() != null && venció && !alCentro) {
                // No apareció: se explica al centro y se puede seguir.
                alCentro = true;
                siguiente.setVisible(true);
                pista.setVisible(false);
            }
            hx = w / 2;
            hy = h / 2;
            hw = 0;
            hh = 0;
        }
        // El hueco se mueve suave hacia su lugar (sin animación con movimiento reducido).
        double f = Diseno.movimientoReducido() || sx < 0 ? 1 : 0.28;
        double nx = sx + (hx - sx) * f, ny = sy + (hy - sy) * f, nw = sw + (hw - sw) * f, nh = sh + (hh - sh) * f;
        boolean cambio = sombra == null || Math.abs(nx - sx) + Math.abs(ny - sy) + Math.abs(nw - sw) + Math.abs(nh - sh) > 0.3
                || sombra.getUserData() == null || !sombra.getUserData().equals(w + "x" + h);
        sx = nx;
        sy = ny;
        sw = nw;
        sh = nh;
        if (cambio) {
            dibujarSombra(w, h);
        }
        colocarBurbuja(w, h);
    }

    private void dibujarSombra(double w, double h) {
        Rectangle todo = new Rectangle(0, 0, w, h);
        Shape nueva;
        if (sw > 1 && sh > 1) {
            Rectangle hueco = new Rectangle(sx, sy, sw, sh);
            hueco.setArcWidth(14);
            hueco.setArcHeight(14);
            nueva = Shape.subtract(todo, hueco);
        } else {
            nueva = todo;
        }
        nueva.getStyleClass().add("recorrido-sombra");
        nueva.setUserData(w + "x" + h);
        // Fuera del hueco no pasa ningún clic a la pantalla de atrás.
        nueva.addEventHandler(MouseEvent.ANY, Event::consume);
        nueva.addEventHandler(javafx.scene.input.ScrollEvent.ANY, Event::consume);
        if (sombra != null) {
            capa.getChildren().remove(sombra);
        }
        sombra = nueva;
        capa.getChildren().add(0, sombra);
        anillo.setVisible(sw > 1 && sh > 1);
        anillo.setX(sx);
        anillo.setY(sy);
        anillo.setWidth(Math.max(0, sw));
        anillo.setHeight(Math.max(0, sh));
    }

    private void colocarBurbuja(double w, double h) {
        double bw = anchoBurbuja(w, h);
        double bh = burbuja.prefHeight(bw);
        burbuja.resize(bw, bh);
        double x, y;
        if (sw <= 1 || sh <= 1) {
            x = (w - bw) / 2;
            y = (h - bh) / 2;
        } else {
            double abajo = sy + sh + 14;
            double arriba = sy - bh - 14;
            boolean delMenu = sx < 40 && sw < w / 3 && sx + sw + 14 + bw <= w - 12;
            if (delMenu) {
                // Una opción del menú: al lado, para no tapar las demás.
                x = sx + sw + 14;
                y = Math.min(Math.max(12, sy + sh / 2 - bh / 2), h - bh - 12);
            } else if (abajo + bh <= h - 12) {
                y = abajo;
                x = sx + sw / 2 - bw / 2;
            } else if (arriba >= 12) {
                y = arriba;
                x = sx + sw / 2 - bw / 2;
            } else {
                // Objetivo muy alto (una tabla, un diálogo): la burbuja va a un lado.
                y = Math.min(Math.max(12, sy + 12), h - bh - 12);
                x = sx + sw + 14 + bw <= w - 12 ? sx + sw + 14 : sx - bw - 14;
                if (x < 12) {
                    x = w - bw - 24;
                    y = h - bh - 24;
                }
            }
            x = Math.min(Math.max(12, x), w - bw - 12);
        }
        burbuja.relocate(Math.round(x), Math.round(y));
    }

    private void engancharObjetivo(Node nodo, Paso p) {
        if (p.modo() != Modo.HACER) {
            return;
        }
        if (nodo instanceof TableView<?> tabla) {
            alElegir = (o, a, b) -> {
                if (b != null) {
                    Platform.runLater(() -> ir(indice + 1));
                }
            };
            tabla.getSelectionModel().selectedItemProperty().addListener(alElegir);
            return;
        }
        int esperado = indice;
        alAccion = e -> {
            // Se deja que la acción abra su ventana antes de buscar el siguiente objetivo.
            javafx.animation.PauseTransition espera = new javafx.animation.PauseTransition(Duration.millis(380));
            espera.setOnFinished(x -> {
                if (indice == esperado) {
                    ir(indice + 1);
                }
            });
            espera.play();
        };
        nodo.addEventHandler(ActionEvent.ACTION, alAccion);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void soltarObjetivo() {
        if (objetivo != null && alAccion != null) {
            objetivo.removeEventHandler(ActionEvent.ACTION, alAccion);
        }
        if (objetivo instanceof TableView tabla && alElegir != null) {
            tabla.getSelectionModel().selectedItemProperty().removeListener(alElegir);
        }
        alAccion = null;
        alElegir = null;
        objetivo = null;
    }

    private void alFrente() {
        if (!terminado && raiz.getChildren().contains(capa)
                && raiz.getChildren().indexOf(capa) != raiz.getChildren().size() - 1) {
            capa.toFront();
        }
    }

    private void animarEntrada() {
        if (Diseno.movimientoReducido()) {
            burbuja.setOpacity(1);
            return;
        }
        FadeTransition fade = new FadeTransition(Duration.millis(220), burbuja);
        fade.setFromValue(0);
        fade.setToValue(1);
        TranslateTransition mover = new TranslateTransition(Duration.millis(220), burbuja);
        mover.setFromY(10);
        mover.setToY(0);
        mover.setInterpolator(Interpolator.EASE_OUT);
        new ParallelTransition(fade, mover).play();
    }

    private void terminar() {
        if (terminado) {
            return;
        }
        terminado = true;
        reloj.stop();
        if (latido != null) {
            latido.stop();
        }
        soltarObjetivo();
        detenerEscena();
        raiz.getChildren().removeListener(alCambiarCapas);
        raiz.getChildren().remove(capa);
        raiz.removeEventFilter(KeyEvent.ANY, guardia);
        if (actual == this) {
            actual = null;
        }
        if (alTerminar != null) {
            alTerminar.run();
        }
    }

    // ------------------------------------------------------------------ búsqueda de objetivos

    private Node buscarVisible(Function<Parent, Node> buscar) {
        try {
            Node n = buscar.apply(raiz);
            return n != null && visible(n) && !dentroDeCapa(n) ? n : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean dentroDeCapa(Node n) {
        for (Node p = n; p != null; p = p.getParent()) {
            if (p == capa) {
                return true;
            }
        }
        return false;
    }

    static boolean visible(Node n) {
        if (n.getScene() == null) {
            return false;
        }
        for (Node p = n; p != null; p = p.getParent()) {
            if (!p.isVisible() || p.getOpacity() == 0) {
                return false;
            }
        }
        Bounds b = n.localToScene(n.getBoundsInLocal());
        return b.getWidth() > 2 && b.getHeight() > 2;
    }

    /** Todos los nodos visibles en orden de dibujo: el último es el que está más arriba. */
    private static List<Node> todos(Parent raiz) {
        List<Node> lista = new ArrayList<>();
        recorrer(raiz, lista);
        return lista;
    }

    private static void recorrer(Node n, List<Node> lista) {
        // El menú lateral se salta: repite nombres de la pantalla («Rutas», «Productos») y no es lo que se explica.
        if (!n.isVisible() || n.getStyleClass().contains("recorrido-capa") || n.getStyleClass().contains("nav-lateral")) {
            return;
        }
        lista.add(n);
        if (n instanceof Parent p) {
            for (Node h : p.getChildrenUnmodifiable()) {
                recorrer(h, lista);
            }
        }
    }

    /**
     * El nodo que cumple: si hay una ventana abierta, el de esa ventana (lo de atrás no se puede tocar);
     * si no, el primero de la pantalla (el botón del encabezado antes que el de una lista vacía).
     */
    private static Node ultimo(Parent raiz, java.util.function.Predicate<Node> cumple) {
        List<Node> nodos = todos(raiz);
        Node ventana = null;
        for (Node n : nodos) {
            if (n.getStyleClass().contains("dialogo") && visible(n)) {
                ventana = n;
            }
        }
        for (Node n : nodos) {
            if (cumple.test(n) && visible(n) && (ventana == null || n == ventana || dentro(n, ventana))) {
                return n;
            }
        }
        return null;
    }

    /** Lo que señala el paso está en la pantalla de atrás y hay una ventana abierta encima. */
    private boolean detrasDeUnaVentana(Paso p) {
        Node ventana = p.objetivo() == null ? null : dialogo().apply(raiz);
        if (ventana == null) {
            return false;
        }
        Node nodo = buscarVisible(p.objetivo());
        return nodo != null && nodo != ventana && !dentro(nodo, ventana);
    }

    private static boolean dentro(Node n, Node padre) {
        for (Node p = n.getParent(); p != null; p = p.getParent()) {
            if (p == padre) {
                return true;
            }
        }
        return false;
    }

    private int ventanasAbiertas() {
        int total = 0;
        for (Node n : todos(raiz)) {
            if (n.getStyleClass().contains("dialogo") && visible(n)) {
                total++;
            }
        }
        return total;
    }

    private static String sinMarcas(String s) {
        return s == null ? "" : com.cremerias.puntoventa.ui.componentes.Texto.normalizar(s).strip();
    }

    /**
     * Botón (o pestaña, menú) cuyo texto empieza con {@code texto}; el de más arriba si hay varios. Los
     * que solo tienen ícono, como los de cada renglón, se buscan por su descripción («Ver lotes»).
     */
    public static Function<Parent, Node> boton(String texto) {
        String buscado = sinMarcas(texto);
        return r -> ultimo(r, n -> n instanceof ButtonBase b && (sinMarcas(b.getText()).startsWith(buscado)
                || sinMarcas(b.getAccessibleText()).startsWith(buscado)));
    }

    /** Cualquier texto visible (botón, etiqueta, pestaña) que empiece con {@code texto}. */
    public static Function<Parent, Node> texto(String texto) {
        String buscado = sinMarcas(texto);
        return r -> ultimo(r, n -> n instanceof Labeled l && sinMarcas(l.getText()).startsWith(buscado));
    }

    /** El campo de un formulario por su etiqueta («Nombre», «Sucursal»...). */
    public static Function<Parent, Node> campo(String etiqueta) {
        String buscado = sinMarcas(etiqueta);
        return r -> ultimo(r, n -> n instanceof Formulario.Campo c && c.getChildrenUnmodifiable().stream()
                .anyMatch(h -> h instanceof Label l && sinMarcas(l.getText()).startsWith(buscado)));
    }

    /** Un campo de texto o lista por lo que dice cuando está vacío (o por su descripción, si es una lista). */
    public static Function<Parent, Node> indicacion(String inicio) {
        String buscado = sinMarcas(inicio);
        return r -> ultimo(r, n -> (n instanceof TextInputControl t && sinMarcas(t.getPromptText()).startsWith(buscado))
                || (n instanceof ComboBoxBase<?> c && (sinMarcas(c.getPromptText()).startsWith(buscado)
                || sinMarcas(com.cremerias.puntoventa.ui.componentes.Accesibilidad.nombreDe(c)).startsWith(buscado))));
    }

    public static Function<Parent, Node> id(String id) {
        return r -> r.lookup("#" + id);
    }

    /**
     * Una opción del menú de la izquierda. Si su grupo está plegado se señala el título del grupo, que es
     * lo que hay que tocar para verla; con {@code grupo} null no hay a dónde más apuntar.
     */
    public static Function<Parent, Node> menu(String clave, String grupo) {
        return r -> {
            Node opcion = r.lookup("#nav-" + clave);
            if (opcion != null && visible(opcion)) {
                return opcion;
            }
            return grupo == null ? null : r.lookupAll(".nav-grupo").stream()
                    .filter(n -> visible(n) && sinMarcas(n.getAccessibleText()).startsWith(sinMarcas(grupo)))
                    .findFirst().orElse(null);
        };
    }

    /** Una parte fija de la ventana (el menú completo, la conexión, la cuenta) por su clase. */
    public static Function<Parent, Node> fija(String clase) {
        return r -> r.lookup("." + clase);
    }

    public static Function<Parent, Node> clase(String clase) {
        return r -> ultimo(r, n -> n.getStyleClass().contains(clase));
    }

    /** La tabla principal de la pantalla (la más grande visible). */
    public static Function<Parent, Node> tabla() {
        return r -> todos(r).stream().filter(n -> n instanceof TableView<?> && visible(n))
                .max(java.util.Comparator.comparingDouble(n -> n.getBoundsInLocal().getWidth() * n.getBoundsInLocal().getHeight()))
                .orElse(null);
    }

    /** El diálogo abierto de hasta arriba. */
    public static Function<Parent, Node> dialogo() {
        return clase("dialogo");
    }

    /** Un objetivo u otro: el primero que exista. */
    @SafeVarargs
    public static Function<Parent, Node> primero(Function<Parent, Node>... opciones) {
        return r -> {
            for (Function<Parent, Node> o : opciones) {
                Node n = o.apply(r);
                if (n != null && visible(n)) {
                    return n;
                }
            }
            return null;
        };
    }

    /** El contenedor de un objetivo (por ejemplo la tarjeta entera en vez de solo su texto). */
    public static Function<Parent, Node> padre(Function<Parent, Node> hijo) {
        return r -> {
            Node n = hijo.apply(r);
            return n == null ? null : n.getParent();
        };
    }
}
