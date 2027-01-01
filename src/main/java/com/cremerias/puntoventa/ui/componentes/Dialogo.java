package com.cremerias.puntoventa.ui.componentes;

import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Toggle;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Tarjeta de diálogo que se muestra dentro de la ventana (ver {@link Dialogos}).
 * Enter confirma y Esc cancela.
 *
 * <p>Para guardar, {@link #enviar} hace el trabajo fuera del hilo de la interfaz con el diálogo
 * ocupado (botones desactivados: no hay doble envío). Si falla, el error se muestra arriba del
 * formulario y lo capturado se conserva. Con {@link #vigilarCambios} el diálogo pregunta antes de
 * descartar lo capturado.
 */
public class Dialogo extends VBox {

    public enum Tono { ACENTO, EXITO, PELIGRO, ADVERTENCIA, INFO }

    /** Tiempo en que un Enter todavía es el que manda el lector al terminar el código. */
    private static final long ENTER_DEL_LECTOR_MS = 400;
    /** Lo más que tarda el lector entre letra y letra; ocho números así de seguidos no los escribe una persona. */
    private static final long ENTRE_LETRAS_DEL_LECTOR_MS = 100;
    private static final int LARGO_DE_CODIGO = 8;
    private static final double ENTER_TARDE_MS = 250;
    /** Lo que ocupan el encabezado, los botones y el margen de la ventana. */
    private static final double ALTO_MARCO = 170;
    /** Por debajo de este alto (Windows al 125 % en una laptop) la ventana se aprieta. */
    private static final double ALTO_BAJA = 640;
    private static final javafx.css.PseudoClass BAJA = javafx.css.PseudoClass.getPseudoClass("baja");
    private static long codigoLeido;

    private final VBox cuerpo = new VBox(16);
    private final ScrollPane desplazable = new CuerpoDesplazable(cuerpo);
    private final HBox error = new HBox(8);
    private final Label textoError = new Label();
    private final HBox pie = new HBox(8);
    private final Button botonCerrar = new Button();
    private final HBox encabezado = new HBox(12);
    private final List<Button> botones = new ArrayList<>();
    private Button principal;
    private Runnable alConfirmar;
    private Consumer<String> alEscanear;
    private final StringBuilder leido = new StringBuilder();
    private final javafx.animation.PauseTransition sinEnter =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(ENTER_TARDE_MS));
    private TextField campoLeido;
    private String antesDeLeer;
    private long ultimaLetra;
    private Runnable alCancelar;
    private Runnable cerrador = () -> { };
    private Dialogos dialogos;
    private Node focoInicial;
    private boolean ocupado;
    /** El error sale arriba: al poner el cursor en el campo que falta no se quita de la vista. */
    private long errorMostrado;
    private boolean cambios;
    /** Ya se pidió cerrar: mientras se desvanece no acepta más clics (no hay doble envío). */
    private boolean cerrado;

    public Dialogo(String titulo, String subtitulo, String icono, Tono tono) {
        getStyleClass().addAll("dialogo", "tono-" + tono.name().toLowerCase());
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        setPrefWidth(480);

        Label etiquetaTitulo = new Label(titulo);
        etiquetaTitulo.getStyleClass().add("dialogo-titulo");
        etiquetaTitulo.setWrapText(true);
        VBox textos = new VBox(3, etiquetaTitulo);
        boolean conSubtitulo = subtitulo != null && !subtitulo.isBlank();
        if (conSubtitulo) {
            Label etiquetaSubtitulo = new Label(subtitulo);
            etiquetaSubtitulo.getStyleClass().add("dialogo-subtitulo");
            etiquetaSubtitulo.setWrapText(true);
            textos.getChildren().add(etiquetaSubtitulo);
        }
        textos.setAlignment(Pos.CENTER_LEFT);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);

        botonCerrar.setGraphic(new FontIcon("mdi2c-close"));
        botonCerrar.getStyleClass().addAll("flat", "boton-icono");
        botonCerrar.setAccessibleText("Cerrar");
        botonCerrar.setTooltip(new Tooltip("Cerrar (Esc)"));
        botonCerrar.setFocusTraversable(false);
        botonCerrar.setOnAction(e -> cancelar());

        encabezado.getChildren().addAll(textos, botonCerrar);
        encabezado.setAlignment(conSubtitulo ? Pos.TOP_LEFT : Pos.CENTER_LEFT); // solo título: el ícono va a su altura
        encabezado.getStyleClass().add("dialogo-encabezado");
        // Solo los tonos que avisan algo llevan ícono; los formularios no lo necesitan.
        if (tono == Tono.PELIGRO || tono == Tono.ADVERTENCIA || tono == Tono.EXITO) {
            HBox caja = new HBox(new FontIcon(icono));
            caja.getStyleClass().add("dialogo-icono");
            caja.setAlignment(encabezado.getAlignment());
            encabezado.getChildren().addFirst(caja);
        }

        textoError.setWrapText(true);
        textoError.setMinWidth(0);
        HBox.setHgrow(textoError, Priority.ALWAYS);
        error.getStyleClass().add("dialogo-error");
        error.getChildren().addAll(new FontIcon("mdi2a-alert-circle-outline"), textoError);
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);

        cuerpo.getStyleClass().add("dialogo-cuerpo");
        desplazable.setFitToWidth(true);
        desplazable.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        desplazable.getStyleClass().add("scroll-dialogo");
        // En pantallas bajas el formulario se desplaza en lugar de salirse de la ventana.
        sceneProperty().addListener((o, a, escena) -> {
            if (escena != null) {
                desplazable.maxHeightProperty().bind(alto(escena).subtract(ALTO_MARCO));
                pseudoClassStateChanged(BAJA, alto(escena).get() < ALTO_BAJA);
            }
        });
        mientrasSeVe(this, Dialogo::alto, (x, y, alto) -> pseudoClassStateChanged(BAJA, alto.doubleValue() < ALTO_BAJA));
        mientrasSeVe(this, javafx.scene.Scene::focusOwnerProperty, (x, y, foco) ->
                javafx.application.Platform.runLater(() -> mostrarCampo(foco)));

        pie.getStyleClass().add("dialogo-pie");
        pie.setAlignment(Pos.CENTER_RIGHT);
        pie.managedProperty().bind(pie.visibleProperty());
        pie.setVisible(false);

        getChildren().addAll(encabezado, desplazable, pie);
        addEventFilter(KeyEvent.KEY_PRESSED, this::teclas);
        addEventFilter(KeyEvent.KEY_TYPED, this::vigilarLector);
        sinEnter.setOnFinished(e -> codigoEnNumero());
        // Después de que el campo atendió la tecla: el que tiene su propio Enter lo consume y aquí ya no llega.
        addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            Node foco = getScene() == null ? null : getScene().getFocusOwner();
            if (e.getCode() == KeyCode.ENTER && alConfirmar == null && !listaAbierta()
                    && (foco instanceof TextField t && t.getOnAction() == null || foco instanceof ComboBoxBase<?>)) {
                avanzar(foco);
                e.consume();
            }
        });
        setAlCancelar(null);
    }

    /** Ya quedó hecho: el encabezado lleva la palomita verde que se dibuja sola, en lugar del ícono. */
    public Dialogo hecho() {
        encabezado.getChildren().removeIf(n -> n.getStyleClass().contains("dialogo-icono"));
        encabezado.getChildren().addFirst(new Palomita(38));
        encabezado.setAlignment(Pos.CENTER_LEFT);
        return this;
    }

    /**
     * Escucha algo de la ventana principal solo mientras {@code nodo} está en ella. La principal vive todo el día: sin
     * dejar de escucharla, cada ventana ya cerrada se quedaba en la memoria y la caja se hacía lenta venta tras venta.
     */
    static <T> void mientrasSeVe(Node nodo, java.util.function.Function<javafx.scene.Scene,
            javafx.beans.value.ObservableValue<T>> que, javafx.beans.value.ChangeListener<? super T> alCambiar) {
        List<javafx.beans.value.ObservableValue<T>> escuchado = new java.util.ArrayList<>(1);
        nodo.sceneProperty().addListener((o, antes, escena) -> {
            escuchado.forEach(x -> x.removeListener(alCambiar));
            escuchado.clear();
            if (escena != null) {
                escuchado.add(que.apply(escena));
                escuchado.getFirst().addListener(alCambiar);
            }
        });
    }

    /** El alto que de verdad hay: con la letra más grande, la ventana mide menos de lo que dice la escena. */
    private static javafx.beans.property.ReadOnlyDoubleProperty alto(javafx.scene.Scene escena) {
        return escena.getRoot().lookup(".app-raiz") instanceof Region r ? r.heightProperty() : escena.heightProperty();
    }

    /**
     * La tabla de la ventana se encoge en pantallas bajas para que lo que va debajo de ella quede a la vista.
     *
     * @param resto lo que ocupa el resto del contenido
     */
    public void ajustarAlto(Region tabla, double resto, double minimo, double maximo) {
        tabla.setPrefHeight(maximo);
        sceneProperty().addListener((o, a, escena) -> {
            if (escena != null) {
                tabla.prefHeightProperty().bind(Bindings.createDoubleBinding(
                        () -> Math.clamp(alto(escena).get() - ALTO_MARCO - resto, minimo, maximo), alto(escena)));
            }
        });
    }

    /** Una lista larga se desplaza por dentro; la corta se ve completa y sin barra. */
    public void ajustarLista(ScrollPane lista, Region contenido, double resto, double minimo, double maximo) {
        sceneProperty().addListener((o, a, escena) -> {
            if (escena != null) {
                lista.prefViewportHeightProperty().bind(Bindings.createDoubleBinding(
                        () -> Math.min(contenido.getHeight() + 2,
                                Math.clamp(alto(escena).get() - ALTO_MARCO - resto, minimo, maximo)),
                        contenido.heightProperty(), alto(escena)));
            }
        });
    }

    /**
     * Avisa que se acaba de atender un código del lector. El Enter que el lector manda después no es de
     * quien captura: ni confirma la ventana ni avanza de campo (en una compra pasaría la cantidad pagada
     * a «Bonificado»).
     */
    public static void codigoLeido() {
        codigoLeido = System.currentTimeMillis();
    }

    /** Avisa si la pantalla es baja, al abrir y cada vez que cambia, para que la ventana acomode sus partes. */
    public void setEnPantallaBaja(Consumer<Boolean> acomodar) {
        getPseudoClassStates().addListener((javafx.collections.SetChangeListener<javafx.css.PseudoClass>) c -> {
            if (BAJA.equals(c.getElementAdded()) || BAJA.equals(c.getElementRemoved())) {
                acomodar.accept(c.wasAdded());
            }
        });
    }

    /** Un renglón que se queda fijo arriba de los botones aunque el contenido se desplace. */
    public void setAntesDelPie(Region nodo) {
        HBox marco = new HBox(nodo);
        HBox.setHgrow(nodo, Priority.ALWAYS);
        marco.getStyleClass().add("dialogo-antes-del-pie");
        getChildren().add(getChildren().indexOf(pie), marco);
        sceneProperty().addListener((o, a, escena) -> {
            if (escena != null) {
                desplazable.maxHeightProperty().bind(alto(escena).subtract(ALTO_MARCO)
                        .subtract(marco.heightProperty()));
            }
        });
    }

    /** Un campo al que se llega con el teclado (o por un error) se ve completo aunque la ventana no quepa. */
    private void mostrarCampo(Node foco) {
        if (foco != null && desciende(foco, cuerpo)) {
            // La lista de adentro también se mueve: el cursor pasaba a un renglón escondido y se escribía a ciegas
            javafx.application.Platform.runLater(() -> aLaVista(foco, false));
        }
        if (foco == null || System.currentTimeMillis() - errorMostrado < 400 || !desciende(foco, cuerpo)) {
            return;
        }
        javafx.geometry.Bounds b = cuerpo.sceneToLocal(foco.localToScene(foco.getBoundsInLocal()));
        double visible = desplazable.getViewportBounds().getHeight();
        double sobra = cuerpo.getHeight() - visible;
        if (sobra <= 1 || b == null || visible <= 0) {
            return;
        }
        double arriba = desplazable.getVvalue() * sobra;
        double nuevo = b.getMinY() - 12 < arriba ? b.getMinY() - 12
                : b.getMaxY() + 32 > arriba + visible ? b.getMaxY() + 32 - visible : arriba;
        desplazable.setVvalue(Math.clamp(nuevo / sobra, 0, 1));
    }

    private static boolean desciende(Node n, Node de) {
        for (Node x = n; x != null; x = x.getParent()) {
            if (x == de) {
                return true;
            }
        }
        return false;
    }

    /**
     * El formulario con su resumen al lado; en una ventana angosta el resumen baja, para que la tabla quepa completa
     * (con el botón de quitar incluido).
     */
    public static Node conResumen(Region formulario, Region resumen, double anchoParaLosDos) {
        javafx.scene.layout.StackPane caja = new javafx.scene.layout.StackPane();
        double anchoResumen = resumen.getPrefWidth();
        boolean[] junto = {true};
        Runnable acomodar = () -> {
            caja.getChildren().clear();
            resumen.setMaxWidth(junto[0] ? anchoResumen : Double.MAX_VALUE);
            if (junto[0]) {
                HBox fila = new HBox(20, formulario, resumen);
                HBox.setHgrow(formulario, Priority.ALWAYS);
                caja.getChildren().setAll(fila);
            } else {
                caja.getChildren().setAll(new VBox(16, formulario, resumen));
            }
        };
        acomodar.run();
        javafx.beans.value.ChangeListener<Number> alCambiar = (x, y, ancho) -> {
            boolean caben = ancho.doubleValue() >= anchoParaLosDos;
            if (caben != junto[0]) {
                junto[0] = caben;
                acomodar.run();
            }
        };
        mientrasSeVe(caja, javafx.scene.Scene::widthProperty, alCambiar);
        caja.sceneProperty().addListener((o, a, escena) -> {
            if (escena != null) {
                alCambiar.changed(null, null, escena.getWidth());
            }
        });
        return caja;
    }

    /**
     * Qué hacer con un código leído mientras el cursor estaba en un campo de números. Sin esto, escanear dos productos
     * seguidos dejaba el segundo código como cantidad del primero (750,123,400 piezas).
     */
    public void setAlEscanear(Consumer<String> alEscanear) {
        this.alEscanear = alEscanear;
    }

    /** El código leído se pasa al campo del escáner de la ventana, como si el cursor hubiera estado ahí. */
    public void setAlEscanear(TextField escaner) {
        setAlEscanear(codigo -> {
            escaner.requestFocus();
            escaner.setText(codigo);
            escaner.fireEvent(new javafx.event.ActionEvent());
        });
    }

    /** El lector escribe mucho más rápido que una persona: así se sabe que lo que entra es un código y no una cantidad. */
    private void vigilarLector(KeyEvent e) {
        String letra = e.getCharacter();
        Node foco = getScene() == null ? null : getScene().getFocusOwner();
        if (!Campos.deNumeros(foco) || letra == null || letra.length() != 1 || Character.isISOControl(letra.charAt(0))) {
            return;
        }
        long ahora = System.currentTimeMillis();
        if (foco != campoLeido || ahora - ultimaLetra > ENTRE_LETRAS_DEL_LECTOR_MS) {
            campoLeido = (TextField) foco;
            antesDeLeer = campoLeido.getText();
            leido.setLength(0);
        }
        ultimaLetra = ahora;
        leido.append(letra);
        sinEnter.playFromStart(); // hay lectores que no mandan Enter
    }

    /** @return si lo último que entró al campo de números era un código: el campo queda como estaba y se usa el código. */
    private boolean codigoEnNumero() {
        sinEnter.stop();
        TextField campo = campoLeido;
        String codigo = leido.toString();
        campoLeido = null;
        leido.setLength(0);
        if (campo == null || codigo.length() < LARGO_DE_CODIGO || cerrado || ocupado) {
            return false;
        }
        campo.setText(antesDeLeer);
        if (alEscanear == null) {
            mostrarError("Se leyó un código de barras donde va un número. No se anotó: escribe el número.");
        } else {
            alEscanear.accept(codigo);
        }
        return true;
    }

    void teclas(KeyEvent e) {
        if (e.getCode() == KeyCode.ENTER && codigoEnNumero()) {
            e.consume();
            return;
        }
        if (listaAbierta()) {
            return; // Esc/Enter los maneja la lista desplegada (ComboBox, calendario...).
        }
        if (e.getCode() == KeyCode.ENTER && System.currentTimeMillis() - codigoLeido < ENTER_DEL_LECTOR_MS) {
            codigoLeido = 0;
            e.consume();
            return;
        }
        if ((ocupado || cerrado) && (e.getCode() == KeyCode.ESCAPE || e.getCode() == KeyCode.ENTER)) {
            e.consume();
            return;
        }
        if (e.getCode() == KeyCode.ESCAPE) {
            e.consume();
            cancelar();
        } else if (e.getCode() == KeyCode.ENTER) {
            Node foco = getScene() == null ? null : getScene().getFocusOwner();
            if (foco instanceof ButtonBase boton && isAncestor(boton)) {
                boton.fire();
                e.consume();
            } else if (foco instanceof javafx.scene.control.TextArea) {
                return; // Enter es un salto de línea
            } else if (alConfirmar != null) {
                Node falta = obligatorioVacio(foco);
                if (falta == null) {
                    alConfirmar.run();
                } else {
                    falta.requestFocus();
                    aLaVista(falta);
                }
                e.consume();
            }
        }
    }

    /** Al capturar con el teclado, Enter pasa al siguiente campo; del último, al botón principal. */
    private void avanzar(Node desde) {
        List<Node> campos = new ArrayList<>();
        juntarCampos(cuerpo, campos);
        int i = campos.indexOf(desde);
        if (i >= 0 && i < campos.size() - 1) {
            campos.get(i + 1).requestFocus();
            aLaVista(campos.get(i + 1));
        } else if (principal != null) {
            principal.requestFocus();
        }
    }

    /**
     * El siguiente campo obligatorio sin llenar. Con Enter en el primero de varios se intentaba guardar y salían en rojo los
     * que todavía no tocaba escribir. En un campo vacío no se busca: Enter ahí confirma y la ventana dice qué falta.
     */
    private Node obligatorioVacio(Node desde) {
        if (!(desde instanceof TextInputControl t) || t.getText() == null || t.getText().isBlank()) {
            return null;
        }
        List<Node> campos = new ArrayList<>();
        juntarCampos(cuerpo, campos);
        int i = campos.indexOf(desde);
        return i < 0 ? null : campos.stream().skip(i + 1L).filter(Dialogo::vacio).filter(this::obligatorio).findFirst().orElse(null);
    }

    private static boolean vacio(Node n) {
        if (n instanceof TextInputControl t) {
            return t.getText() == null || t.getText().isBlank();
        }
        return n instanceof ComboBoxBase<?> c && c.getValue() == null
                && !(c instanceof javafx.scene.control.ComboBox<?> lista && lista.isEditable() && !vacio(lista.getEditor()));
    }

    private boolean obligatorio(Node campo) {
        for (Node n = campo.getParent(); n != null && n != this; n = n.getParent()) {
            if (n instanceof Formulario.Campo c) {
                return !c.esOpcional();
            }
        }
        return false;
    }

    private static void juntarCampos(Parent padre, List<Node> campos) {
        for (Node n : padre.getChildrenUnmodifiable()) {
            if (!n.isVisible() || n.isDisabled()) {
                continue;
            }
            if (n instanceof TextInputControl t) {
                if (t.isEditable() && t.isFocusTraversable()) {
                    campos.add(t);
                }
            } else if (n instanceof ComboBoxBase<?>) {
                campos.add(n);
            } else if (n instanceof Parent p) {
                juntarCampos(p, campos);
            }
        }
    }

    /** Un campo que quedó abajo de una lista larga se sube solo, como al usar Tab. */
    private void aLaVista(Node campo) {
        aLaVista(campo, true);
    }

    private void aLaVista(Node campo, boolean tambienLaVentana) {
        for (Node n = campo.getParent(); n != null && n != this; n = n.getParent()) {
            if (!(n instanceof ScrollPane scroll) || scroll.getContent() == null || !tambienLaVentana && scroll == desplazable) {
                continue;
            }
            Node contenido = scroll.getContent();
            double visible = scroll.getViewportBounds().getHeight();
            double sobra = contenido.getLayoutBounds().getHeight() - visible;
            if (sobra <= 0 || visible <= 0) {
                continue;
            }
            javafx.geometry.Bounds b = contenido.sceneToLocal(campo.localToScene(campo.getLayoutBounds()));
            double arriba = scroll.getVvalue() * sobra;
            if (b.getMaxY() + 20 <= visible) {
                scroll.setVvalue(0); // cabe desde el principio: así se ven también los títulos de la lista
            } else if (b.getMinY() - 20 < arriba) {
                scroll.setVvalue(Math.max(0, (b.getMinY() - 20) / sobra));
            } else if (b.getMaxY() + 20 > arriba + visible) {
                scroll.setVvalue(Math.min(1, (b.getMaxY() + 20 - visible) / sobra));
            }
        }
    }

    private boolean listaAbierta() {
        if (getScene() == null) {
            return false;
        }
        for (Node n = getScene().getFocusOwner(); n != null && n != this; n = n.getParent()) {
            if (n instanceof ComboBoxBase<?> combo && combo.isShowing()) {
                return true;
            }
        }
        return false;
    }

    boolean isAncestor(Node nodo) {
        for (Node n = nodo; n != null; n = n.getParent()) {
            if (n == this) {
                return true;
            }
        }
        return false;
    }

    public VBox cuerpo() {
        return cuerpo;
    }

    public void setContenido(Node... nodos) {
        cuerpo.getChildren().setAll(error);
        cuerpo.getChildren().addAll(nodos);
    }

    public Button agregarBoton(String texto, String icono, Runnable accion, String... clases) {
        Button boton = new Button(texto);
        if (icono != null) {
            boton.setGraphic(new FontIcon(icono));
        }
        // Los botones nunca se recortan: si no caben, el diálogo se ensancha.
        boton.setMinWidth(Region.USE_PREF_SIZE);
        boton.getStyleClass().addAll(clases);
        boton.setOnAction(e -> {
            if (!ocupado && !cerrado) {
                accion.run();
            }
        });
        for (String c : clases) {
            if (c.equals("accent") || c.equals("danger") || c.equals("success")) {
                principal = boton;
            }
        }
        botones.add(boton);
        pie.getChildren().add(boton);
        pie.setVisible(true);
        return boton;
    }

    /** Espacio flexible en el pie: los botones siguientes quedan a la derecha. */
    public void separarBotones() {
        Region espacio = new Region();
        HBox.setHgrow(espacio, Priority.ALWAYS);
        pie.getChildren().add(espacio);
    }

    /** Acción al presionar Enter. */
    public void setAlConfirmar(Runnable accion) {
        this.alConfirmar = accion;
    }

    /** Acción al presionar Esc o la X; {@code null} = el diálogo no se puede cerrar así. */
    public void setAlCancelar(Runnable accion) {
        this.alCancelar = accion;
        botonCerrar.setVisible(accion != null);
    }

    public void setFocoInicial(Node nodo) {
        this.focoInicial = nodo;
    }

    public void cancelar() {
        if (ocupado || alCancelar == null) {
            return;
        }
        if (cambios && dialogos != null) {
            DialogoConfirmacion.mostrar(dialogos, "¿Descartar lo que capturaste?",
                    "Tienes cambios sin guardar en este formulario. Si sales ahora, se pierden.",
                    "Descartar cambios", true, alCancelar);
            return;
        }
        alCancelar.run();
    }

    void setCerrador(Runnable cerrador) {
        this.cerrador = cerrador;
    }

    void setDialogos(Dialogos dialogos) {
        this.dialogos = dialogos;
    }

    public void cerrar() {
        cerrado = true;
        cerrador.run();
    }

    void enfocar() {
        Node foco = focoInicial != null ? focoInicial : this;
        foco.requestFocus();
        // Al abrir, la lista todavía no tiene su alto y quedaba recorrida, con el primer renglón a la mitad.
        javafx.animation.PauseTransition acomodada = new javafx.animation.PauseTransition(javafx.util.Duration.millis(120));
        acomodada.setOnFinished(e -> {
            if (foco.isFocused()) {
                aLaVista(foco, false);
            }
        });
        acomodada.play();
    }

    // ------------------------------------------------------------------ error, ocupado y envío

    /** Error arriba del formulario; lo capturado se conserva para corregirlo. */
    public void mostrarError(String mensaje) {
        errorMostrado = System.currentTimeMillis();
        textoError.setText(mensaje);
        error.setVisible(mensaje != null && !mensaje.isBlank());
        if (!cuerpo.getChildren().contains(error)) {
            cuerpo.getChildren().addFirst(error);
        }
        desplazable.setVvalue(0);
    }

    public void limpiarError() {
        error.setVisible(false);
    }

    /** Desactiva los botones mientras se guarda (no hay doble envío). */
    public void ocupado(boolean ocupado) {
        this.ocupado = ocupado;
        botones.forEach(b -> b.setDisable(ocupado));
        botonCerrar.setDisable(ocupado);
        if (principal != null) {
            if (ocupado) {
                principal.getProperties().put("grafico", principal.getGraphic());
                ProgressIndicator progreso = new ProgressIndicator();
                progreso.setMaxSize(16, 16);
                progreso.setPrefSize(16, 16);
                progreso.setStyle("-fx-progress-color: white;");
                principal.setGraphic(progreso);
            } else if (principal.getProperties().containsKey("grafico")) {
                principal.setGraphic((Node) principal.getProperties().remove("grafico"));
            }
        }
    }

    /**
     * Guarda en segundo plano. Al terminar bien se llama a {@code alTerminar} (normalmente cierra el
     * diálogo y avisa); si falla, se muestra el error en el diálogo y se puede corregir y reintentar.
     */
    public <R> void enviar(Callable<R> accion, Consumer<R> alTerminar) {
        if (ocupado || cerrado) {
            return;
        }
        limpiarError();
        ocupado(true);
        Cargador.ejecutar(accion, r -> {
            ocupado(false);
            cambios = false;
            alTerminar.accept(r);
        }, e -> {
            ocupado(false);
            mostrarError(Errores.mensaje(e));
        });
    }

    /**
     * Cuerpo que se desplaza solo cuando no cabe. Calcula su alto para el ancho real del diálogo:
     * así un texto que se ajusta en varias líneas no provoca una barra de desplazamiento de más.
     */
    private static final class CuerpoDesplazable extends ScrollPane {

        private final VBox contenido;

        CuerpoDesplazable(VBox contenido) {
            super(contenido);
            this.contenido = contenido;
        }

        @Override
        public javafx.geometry.Orientation getContentBias() {
            return javafx.geometry.Orientation.HORIZONTAL;
        }

        @Override
        protected double computePrefHeight(double ancho) {
            double w = ancho > 0 ? ancho : getWidth();
            double interior = w > 0 ? w - snappedLeftInset() - snappedRightInset() : -1;
            return contenido.prefHeight(interior) + snappedTopInset() + snappedBottomInset();
        }
    }

    /** Pregunta antes de cerrar si alguno de estos controles cambió después de abrir el diálogo. */
    public void vigilarCambios(Node... controles) {
        for (Node n : controles) {
            vigilar(n);
        }
    }

    boolean conCambios() {
        return cambios && !cerrado;
    }

    public void marcarCambios() {
        cambios = true;
        if (System.currentTimeMillis() - errorMostrado > ENTER_DEL_LECTOR_MS) {
            limpiarError(); // ya se está corrigiendo
        }
    }

    private void vigilar(Node n) {
        ObservableValue<?> valor = switch (n) {
            case TextInputControl t -> t.textProperty();
            case ComboBoxBase<?> c -> c.valueProperty();
            case CheckBox c -> c.selectedProperty();
            case Toggle t -> t.selectedProperty();
            default -> null;
        };
        if (valor != null) {
            valor.addListener((o, a, b) -> {
                if (getScene() != null) {
                    marcarCambios();
                }
            });
        } else if (n instanceof Parent p) {
            for (Node h : p.getChildrenUnmodifiable()) {
                vigilar(h);
            }
        }
    }
}
