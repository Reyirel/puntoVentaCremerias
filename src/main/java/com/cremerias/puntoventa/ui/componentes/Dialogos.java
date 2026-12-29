package com.cremerias.puntoventa.ui.componentes;

import atlantafx.base.controls.ModalPane;
import atlantafx.base.util.Animations;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/**
 * Muestra diálogos sobre la ventana principal; se pueden apilar (ej. autorización sobre un listado).
 * Mientras haya uno abierto, el teclado solo llega al diálogo de hasta arriba.
 */
public class Dialogos {

    /** @param desde lo que tenía el cursor al abrirla: ahí regresa al cerrarla */
    private record Abierto(ModalPane modal, Dialogo dialogo, Node desde) {
    }

    /** Lo que tarda Windows, cuando más, en empezar a repetir una tecla apretada. */
    private static final long REPETICION_MS = 1200;

    private final StackPane raiz;
    /** Cuándo llegó el último Enter que todavía no se suelta; 0 si no hay ninguno apretado. */
    private long enterDesde;
    private final List<Abierto> abiertos = new ArrayList<>();
    private java.util.function.Consumer<Boolean> alCambiarAbiertos = x -> { };
    private final List<Runnable> alQuedarSinAbiertos = new ArrayList<>();

    public Dialogos(StackPane raiz) {
        this.raiz = raiz;
        raiz.getProperties().put(Dialogos.class, this);
        raiz.addEventFilter(KeyEvent.ANY, this::redirigirTeclado);
    }

    /** Los de la ventana donde está {@code nodo} (para componentes que no los reciben). */
    public static java.util.Optional<Dialogos> de(Node nodo) {
        for (Node n = nodo; n != null; n = n.getParent()) {
            if (n.getProperties().get(Dialogos.class) instanceof Dialogos d) {
                return java.util.Optional.of(d);
            }
        }
        return java.util.Optional.empty();
    }

    /** Capa de la ventana donde se ponen los diálogos (y el recorrido guiado, encima de todo). */
    public StackPane raiz() {
        return raiz;
    }

    public void mostrar(Dialogo dialogo) {
        ModalPane modal = new ModalPane();
        modal.setPersistent(true);
        modal.getStyleClass().add("modal-app");
        // Aparición breve; sin animación con movimiento reducido.
        Duration entrada = Diseno.movimientoReducido() ? Duration.ONE : Diseno.MOVIMIENTO;
        Duration salida = Diseno.movimientoReducido() ? Duration.ONE : Diseno.MOVIMIENTO_CORTO;
        modal.setInTransitionFactory(n -> Diseno.llegada(n, entrada));
        modal.setOutTransitionFactory(n -> Animations.fadeOut(n, salida));
        raiz.getChildren().add(modal);
        // El skin del ModalPane debe existir antes de show(); si no, el diálogo no se muestra.
        modal.applyCss();
        Abierto abierto = new Abierto(modal, dialogo, raiz.getScene() == null ? null : raiz.getScene().getFocusOwner());
        abiertos.add(abierto);
        alCambiarAbiertos.accept(true);
        dialogo.setCerrador(() -> cerrar(abierto));
        dialogo.setDialogos(this);
        modal.show(dialogo);
        // Si la ventana cambia de tamaño mientras aparece, la animación se corta y el diálogo se quedaba
        // transparente: pasado su tiempo siempre queda visible.
        PauseTransition completa = new PauseTransition(entrada.add(Duration.millis(80)));
        completa.setOnFinished(e -> {
            if (abiertos.contains(abierto)) {
                dialogo.setOpacity(1);
                dialogo.setTranslateY(0);
                // A veces se pidió el cursor antes de que la ventana se viera y se quedó en la pantalla de atrás.
                if (deArriba() == dialogo && !tieneElCursor(dialogo)) {
                    dialogo.enfocar();
                }
            }
        });
        completa.play();
        Platform.runLater(dialogo::enfocar);
    }

    private void cerrar(Abierto abierto) {
        if (!abiertos.remove(abierto)) {
            return;
        }
        // Quien usa solo el teclado sigue donde estaba, y no desde el principio de la pantalla.
        Node desde = abierto.desde();
        if (abiertos.isEmpty() && desde != null && desde.getScene() == raiz.getScene() && desde.isFocusTraversable()
                && tieneElCursor(abierto.dialogo())) {
            desde.requestFocus();
        }
        alCambiarAbiertos.accept(!abiertos.isEmpty());
        abierto.modal().hide(true);
        if (abiertos.isEmpty() && !alQuedarSinAbiertos.isEmpty()) {
            List<Runnable> pendientes = new ArrayList<>(alQuedarSinAbiertos);
            alQuedarSinAbiertos.clear();
            // Después de la animación de salida, para no encimar una ventana sobre la que se va.
            PauseTransition despues = new PauseTransition(Duration.millis(Diseno.movimientoReducido() ? 0 : 260));
            despues.setOnFinished(e -> pendientes.forEach(Runnable::run));
            despues.play();
        }
        PauseTransition espera = new PauseTransition(Duration.millis(Diseno.movimientoReducido() ? 0 : 250));
        espera.setOnFinished(e -> raiz.getChildren().remove(abierto.modal()));
        espera.play();
        if (!abiertos.isEmpty()) {
            Dialogo anterior = abiertos.getLast().dialogo();
            Platform.runLater(anterior::enfocar);
        }
    }

    /** Si el foco quedó fuera del diálogo activo, las teclas se mandan a él y no a la pantalla de atrás. */
    private void redirigirTeclado(KeyEvent e) {
        if (enterSostenido(e, System.currentTimeMillis()) && !abiertos.isEmpty()
                && !(raiz.getScene().getFocusOwner() instanceof javafx.scene.control.TextArea)) {
            e.consume();
            return;
        }
        if (abiertos.isEmpty() || raiz.getScene() == null) {
            return;
        }
        Dialogo activo = abiertos.getLast().dialogo();
        if (tieneElCursor(activo)) {
            if (e.getCode() == javafx.scene.input.KeyCode.TAB && e.getEventType() == KeyEvent.KEY_PRESSED) {
                boolean atras = e.isShiftDown();
                Platform.runLater(() -> darLaVuelta(activo, atras));
            }
            return;
        }
        e.consume();
        // El resto de la misma tecla Tab (la letra y soltarla) llega antes de dar la vuelta: no regresa el cursor.
        if (e.getCode() == javafx.scene.input.KeyCode.TAB && e.getEventType() == KeyEvent.KEY_RELEASED
                || "\t".equals(e.getCharacter()) && e.getEventType() == KeyEvent.KEY_TYPED) {
            return;
        }
        if (e.getEventType() == KeyEvent.KEY_PRESSED) {
            activo.teclas(e);
        }
        activo.enfocar();
    }

    /** Después del último botón, el tabulador sigue en el primer campo de la ventana (y al revés). */
    private void darLaVuelta(Dialogo dialogo, boolean atras) {
        if (deArriba() != dialogo || tieneElCursor(dialogo)) {
            return;
        }
        List<Node> paradas = new ArrayList<>();
        paradas(dialogo, paradas);
        if (!paradas.isEmpty()) {
            (atras ? paradas.getLast() : paradas.getFirst()).requestFocus();
        }
    }

    private static void paradas(javafx.scene.Parent de, List<Node> lista) {
        for (Node n : de.getChildrenUnmodifiable()) {
            if (!n.isVisible() || n.isDisabled()) {
                continue;
            }
            if (n.isFocusTraversable()) {
                lista.add(n);
            } else if (n instanceof javafx.scene.Parent p) {
                paradas(p, lista);
            }
        }
    }

    /**
     * Con Enter apretado, Windows lo repite muchas veces: cobraba y cerraba el cambio antes de poder leerlo. Cuenta
     * solo la primera vez, hasta que se suelta la tecla. Si nunca se supo que se soltó (se cambió de programa), un
     * Enter que llega más tarde vuelve a valer.
     */
    boolean enterSostenido(KeyEvent e, long ahora) {
        if (e.getCode() != javafx.scene.input.KeyCode.ENTER) {
            return false;
        }
        if (e.getEventType() == KeyEvent.KEY_RELEASED) {
            enterDesde = 0;
            return false;
        }
        if (e.getEventType() != KeyEvent.KEY_PRESSED) {
            return false;
        }
        boolean repetido = enterDesde != 0 && ahora - enterDesde < REPETICION_MS;
        enterDesde = ahora;
        return repetido;
    }

    /** El cursor está en la ventana, o en la burbuja del recorrido que va encima. */
    private boolean tieneElCursor(Dialogo dialogo) {
        Node foco = raiz.getScene() == null ? null : raiz.getScene().getFocusOwner();
        return foco != null && (dialogo.isAncestor(foco) || enRecorrido(foco));
    }

    /** La burbuja del recorrido guiado maneja sus propias teclas: no se mandan al diálogo de atrás. */
    private static boolean enRecorrido(Node foco) {
        for (Node n = foco; n != null; n = n.getParent()) {
            if (n.getStyleClass().contains("recorrido-capa")) {
                return true;
            }
        }
        return false;
    }

    /** Hay algo capturado sin guardar en alguna de las ventanas abiertas. */
    public boolean hayCambios() {
        return abiertos.stream().anyMatch(x -> x.dialogo().conCambios());
    }

    /** La ventana de hasta arriba, o nulo si no hay ninguna. */
    public Dialogo deArriba() {
        return abiertos.isEmpty() ? null : abiertos.getLast().dialogo();
    }

    public boolean hayAbierto() {
        return !abiertos.isEmpty();
    }

    /** Olvida los diálogos abiertos (al cambiar de pantalla se retiran de la vista). */
    public void limpiar() {
        abiertos.clear();
        alQuedarSinAbiertos.clear();
        alCambiarAbiertos.accept(false);
    }

    /** Corre la acción ahora si no hay ventanas abiertas, o en cuanto se cierre la última (no se encima). */
    public void cuandoNoHayaAbiertos(Runnable accion) {
        if (abiertos.isEmpty()) {
            accion.run();
        } else {
            alQuedarSinAbiertos.add(accion);
        }
    }

    /** Avisa cuando se abre el primer diálogo o se cierra el último (true: hay alguno abierto). */
    public void setAlCambiarAbiertos(java.util.function.Consumer<Boolean> accion) {
        this.alCambiarAbiertos = accion == null ? x -> { } : accion;
    }
}
