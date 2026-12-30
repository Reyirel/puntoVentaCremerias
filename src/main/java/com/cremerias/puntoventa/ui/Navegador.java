package com.cremerias.puntoventa.ui;

import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.Avisos;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.Impresion;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.transform.Scale;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;

/** Cambia entre pantallas dentro de la única ventana de la aplicación. */
public class Navegador {

    private static final Logger log = LoggerFactory.getLogger(Navegador.class);
    private static final String VISTAS = "/com/cremerias/puntoventa/views/";

    private final Stage stage;
    private AppContext contexto;
    /** Tamaños de la interfaz (porcentaje): las pantallas suelen estar lejos de quien atiende. */
    private static final int[] TAMANOS = {100, 115, 130, 150};
    /**
     * Espacio mínimo que necesita la interfaz (la caja completa, con el botón «Cobrar» a la vista).
     * Si al agrandar ya no cabría en el monitor, se agranda solo hasta donde cabe.
     */
    private static final double ANCHO_MINIMO = 1000;
    private static final double ALTO_MINIMO = 560;

    private final StackPane raiz = new StackPane();
    /** Raíz de la escena: la interfaz va dentro, escalada al tamaño elegido (diálogos y avisos incluidos). */
    private final Pane lienzo = new Pane(raiz);
    private final Scale escala = new Scale(1, 1, 0, 0);
    private int tamano = 100;
    private final Dialogos dialogos = new Dialogos(raiz);
    private final Avisos avisos = new Avisos();

    {
        dialogos.setAlCambiarAbiertos(avisos::setSobreDialogo);
    }
    private boolean temaOscuro;

    public Navegador(Stage stage, AppContext contexto) {
        this.stage = stage;
        this.contexto = contexto;
        raiz.getStyleClass().add("app-raiz");
        raiz.getTransforms().add(escala);
        lienzo.getStyleClass().add("app-lienzo");
        lienzo.widthProperty().addListener((o, a, b) -> ajustarLienzo());
        lienzo.heightProperty().addListener((o, a, b) -> ajustarLienzo());
        Scene scene = new Scene(lienzo, 1200, 760);
        com.cremerias.puntoventa.ui.componentes.Accesibilidad.instalar(scene);
        com.cremerias.puntoventa.ui.componentes.TextoCompleto.instalar(scene);
        // Ctrl + / Ctrl − / Ctrl 0 en cualquier pantalla, como en un navegador.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (!e.isShortcutDown()) {
                return;
            }
            KeyCode tecla = e.getCode();
            if (tecla == KeyCode.PLUS || tecla == KeyCode.ADD || tecla == KeyCode.EQUALS) {
                cambiarTamano(1);
            } else if (tecla == KeyCode.MINUS || tecla == KeyCode.SUBTRACT) {
                cambiarTamano(-1);
            } else if (tecla == KeyCode.DIGIT0 || tecla == KeyCode.NUMPAD0) {
                fijarTamano(100);
            } else if (tecla == KeyCode.Z && !e.isShiftDown() && !dialogos.hayAbierto()
                    && !(scene.getFocusOwner() instanceof javafx.scene.control.TextInputControl campo
                    && campo.isUndoable())) {
                // Donde se está escribiendo, Ctrl + Z sigue corrigiendo lo escrito.
                if (!avisos.deshacer()) {
                    return;
                }
            } else {
                return;
            }
            e.consume();
        });
        stage.setScene(scene);
        temaOscuro = contexto.preferencias().temaOscuro();
        Temas.aplicar(scene, temaOscuro);
        BarraVentana.icono(stage);
        stage.showingProperty().addListener((o, a, visible) -> BarraVentana.pintar(stage, temaOscuro));
        BarraVentana.pintar(stage, temaOscuro);
        revisarMovimiento();
        Impresion.configurar(contexto.preferencias().ticketEnNegritas(),
                negritas -> this.contexto.preferencias().guardarTicketEnNegritas(negritas));
        tamano = Math.max(TAMANOS[0], Math.min(TAMANOS[TAMANOS.length - 1], contexto.preferencias().tamano()));
        fijarTamano(tamano);
    }

    public AppContext contexto() {
        return contexto;
    }

    private final javafx.beans.property.IntegerProperty tamanoVisible = new javafx.beans.property.SimpleIntegerProperty(100);

    /** El tamaño de la interfaz, para quien lo muestre (el botón «Letra» de arriba). */
    public javafx.beans.property.ReadOnlyIntegerProperty tamanoProperty() {
        return tamanoVisible;
    }

    /** Tamaño actual de la interfaz, en porcentaje. */
    public int tamano() {
        return tamano;
    }

    /** Un tamaño más grande (pasos > 0) o más chico. */
    public void cambiarTamano(int pasos) {
        int actual = 0;
        for (int i = 0; i < TAMANOS.length; i++) {
            if (TAMANOS[i] <= tamano) {
                actual = i;
            }
        }
        fijarTamano(TAMANOS[Math.max(0, Math.min(TAMANOS.length - 1, actual + pasos))]);
    }

    /** Si ese tamaño se ve más grande que el anterior en esta pantalla: en una chica, los últimos salían iguales. */
    public boolean cabeTamano(int porcentaje) {
        int antes = TAMANOS[0];
        for (int t : TAMANOS) {
            if (t < porcentaje) {
                antes = t;
            }
        }
        return porcentaje == TAMANOS[0] || factorMaximo() > antes / 100.0 + 0.02;
    }

    public void fijarTamano(int porcentaje) {
        int nuevo = Math.max(TAMANOS[0], Math.min(TAMANOS[TAMANOS.length - 1], porcentaje));
        boolean cambio = nuevo != tamano;
        if (cambio) {
            tamano = nuevo;
            contexto.preferencias().guardarTamano(nuevo);
        }
        tamanoVisible.set(tamano);
        ajustarLienzo();
        if (cambio) {
            int aplicado = (int) Math.round(escala.getX() * 100);
            avisos.infoUnico("tamano", aplicado < tamano
                    ? "Letra al " + aplicado + " %: es lo más grande que cabe en este monitor"
                    : "Letra: " + InicioController.nombreTamano(tamano));
        }
    }

    /** Lo más que se puede agrandar sin que la interfaz se salga de la ventana. */
    private double factorMaximo() {
        if (lienzo.getWidth() <= 0 || lienzo.getHeight() <= 0) {
            return TAMANOS[TAMANOS.length - 1] / 100.0;
        }
        return Math.max(1, Math.min(lienzo.getWidth() / ANCHO_MINIMO, lienzo.getHeight() / ALTO_MINIMO));
    }

    /** Cuánto cabe a lo ancho contando el tamaño de la letra: con letra grande cabe menos en la misma ventana. */
    private final javafx.beans.property.ReadOnlyDoubleWrapper anchoUtil = new javafx.beans.property.ReadOnlyDoubleWrapper();

    public javafx.beans.property.ReadOnlyDoubleProperty anchoUtilProperty() {
        return anchoUtil.getReadOnlyProperty();
    }

    /**
     * Aplica el tamaño elegido (limitado a lo que cabe) y hace que la interfaz escalada ocupe justo
     * la ventana: mide ventana ÷ escala. Se recalcula al cambiar el tamaño de la ventana.
     */
    private void ajustarLienzo() {
        double factor = Math.min(tamano / 100.0, factorMaximo());
        escala.setX(factor);
        escala.setY(factor);
        double ancho = lienzo.getWidth() / factor;
        double alto = lienzo.getHeight() / factor;
        raiz.setMinSize(ancho, alto);
        raiz.setPrefSize(ancho, alto);
        raiz.setMaxSize(ancho, alto);
        anchoUtil.set(ancho);
    }

    /** La caja se acaba de conectar a la nube: las pantallas siguen con los servicios nuevos. */
    public void cambiarContexto(AppContext nuevo) {
        contexto = nuevo;
    }

    public Dialogos dialogos() {
        return dialogos;
    }

    /** Si algo falla por dentro al pulsar un botón, se dice: antes la pantalla se quedaba callada. */
    public void avisarFallas() {
        long[] ultimo = {0};
        Thread.currentThread().setUncaughtExceptionHandler((hilo, e) -> {
            org.slf4j.LoggerFactory.getLogger(Navegador.class).error("Falló una acción de la pantalla", e);
            long ahora = System.nanoTime();
            if (ultimo[0] == 0 || ahora - ultimo[0] > 5_000_000_000L) {
                ultimo[0] = ahora;
                avisos.error(com.cremerias.puntoventa.ui.componentes.Errores.mensaje(e));
            }
        });
    }

    public Avisos avisos() {
        return avisos;
    }

    public void mostrarLogin() {
        corteAlSalir = null;
        sePierdeAlSalir = null;
        seGuardaAlSalir = null;
        stage.setTitle("Cremería · Iniciar sesión");
        mostrar(cargar("login-view.fxml"));
    }

    public void mostrarInicio(Sesion sesion) {
        contexto.sesionActual().establecer(sesion);
        contexto.sincronizador().revisarAhora();
        stage.setTitle("Cremería · " + sesion.usuario().rol().nombre());
        stage.setMaximized(true);
        // En la caja los avisos van arriba del botón «Cobrar»; en el panel, en la esquina.
        boolean enCaja = sesion.usuario().rol() != Rol.ADMINISTRADOR;
        avisos.setMargenInferior(enCaja ? 185 : 24);
        avisos.setUnoALaVez(true);
        mostrar(cargar("inicio-view.fxml"));
    }

    private boolean conCortina;

    /**
     * Entra con la animación de bienvenida.
     *
     * @param desde el lado de la marca en la entrada, de donde sale
     * @param luego lo que sigue ya con la pantalla puesta (avisos)
     */
    public void entrar(Sesion sesion, javafx.scene.Node desde, Runnable luego) {
        Cortina.pasar(raiz, desde, () -> {
            conCortina = !Diseno.movimientoReducido(); // la cortina ya hace la entrada: sin otro desvanecido encima
            try {
                mostrarInicio(sesion);
            } finally {
                conCortina = false;
            }
            luego.run();
        }, fluida -> {
            contexto.preferencias().anotarMovimiento(fluida, java.time.LocalDate.now());
            revisarMovimiento();
        });
    }

    /**
     * Cierra la sesión, siempre preguntando: un clic de más sacaba a la persona. Una sola pregunta, la que
     * importe: lo que se perdería, su caja abierta, la hora o, si no hay nada de eso, solo «¿Cerrar sesión?».
     */
    public void cerrarSesion() {
        String pierde = sePierdeAlSalir == null ? null : sePierdeAlSalir.get();
        if (pierde != null) {
            com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(dialogos, "¿Cerrar sesión?", pierde,
                    "Cerrar sesión", true, this::salirRevisando);
        } else if (faltaSuCorte() || horaDeSalida().isPresent()) {
            salirRevisando();
        } else {
            com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(dialogos, "¿Cerrar sesión?",
                    seGuarda().orElse("Para volver a entrar tocas tu nombre y pones tu contraseña."),
                    "Cerrar sesión", false, this::salir);
        }
    }

    /** Para quien ya dijo que se va (después de su corte): no se le pregunta otra vez. */
    public void cerrarSesionSinPreguntar() {
        salirRevisando();
    }

    private boolean faltaSuCorte() {
        return corteAlSalir != null && dejaSuCajaAbierta();
    }

    private void salirRevisando() {
        Runnable seguir = () -> avisarSalidaAntes("Cerrar sesión", this::salir);
        if (!faltaSuCorte()) {
            seguir.run();
            return;
        }
        var d = new com.cremerias.puntoventa.ui.componentes.Dialogo("¿Ya terminaste por hoy?",
                seGuarda().map(v -> v + " ").orElse("") + "Tu caja sigue abierta. Si vas a regresar, no pasa nada.",
                "mdi2c-calculator-variant-outline",
                com.cremerias.puntoventa.ui.componentes.Dialogo.Tono.INFO);
        d.agregarBoton("Voy a regresar", null, () -> {
            d.cerrar();
            seguir.run();
        }, "flat");
        d.agregarBoton("Hacer mi corte", "mdi2c-calculator-variant-outline", () -> {
            d.cerrar();
            corteAlSalir.run();
        }, "accent");
        d.setAlCancelar(d::cerrar);
        dialogos.mostrar(d);
    }

    /** Lo que queda a medias pero guardado (la venta sin cobrar), para decirlo sin asustar; nulo si no hay nada. */
    private java.util.function.Supplier<String> seGuardaAlSalir;

    public void setSeGuardaAlSalir(java.util.function.Supplier<String> que) {
        this.seGuardaAlSalir = que;
    }

    private java.util.Optional<String> seGuarda() {
        return java.util.Optional.ofNullable(seGuardaAlSalir == null ? null : seGuardaAlSalir.get());
    }

    /** Lo que se perdería al salir («Tienes cambios sin guardar…»), o nulo si no hay nada a medias. */
    private java.util.function.Supplier<String> sePierdeAlSalir;

    public void setSePierdeAlSalir(java.util.function.Supplier<String> que) {
        this.sePierdeAlSalir = que;
    }

    /** El corte de la pantalla de caja, para ofrecerlo a quien se va con su turno abierto. */
    private Runnable corteAlSalir;

    public void setCorteAlSalir(Runnable corte) {
        this.corteAlSalir = corte;
    }

    /** Quien vende y se va sin su corte: al día siguiente la caja amanecía ocupada por su turno. */
    private boolean dejaSuCajaAbierta() {
        try {
            var sesion = contexto.sesionActual().obtener().orElse(null);
            return sesion != null && sesion.usuario().rol() != Rol.ADMINISTRADOR && contexto.caja().turnoAbierto()
                    .filter(t -> t.usuarioId().equals(sesion.usuario().id()))
                    .filter(t -> contexto.caja().resumen(t).numeroVentas() > 0).isPresent();
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(Navegador.class).warn("No se pudo revisar el turno al salir", e);
            return false;
        }
    }

    /**
     * Salir antes de la hora bloquea el acceso. Antes nadie se enteraba hasta que ya no podía entrar.
     *
     * @return falso si se mostró el aviso y hay que esperar la respuesta
     */
    public boolean avisarSalidaAntes(String accion, Runnable seguir) {
        java.util.Optional<java.time.LocalTime> hora = horaDeSalida();
        if (hora.isEmpty()) {
            seguir.run();
            return true;
        }
        com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(dialogos, "¿Salir antes de tu hora?",
                "Según tu horario puedes salir a las " + hora.get() + ". Si sales ahora, para volver a entrar "
                        + "el administrador tendrá que darte acceso.", accion, true, seguir);
        return false;
    }

    /** Su hora de salida, si todavía no llega; vacío si puede irse sin problema. */
    private java.util.Optional<java.time.LocalTime> horaDeSalida() {
        try {
            return contexto.sesionActual().obtener()
                    .flatMap(s -> contexto.auth().accesos().saleAntesDe(s.usuario()));
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(Navegador.class).warn("No se pudo revisar el horario al salir", e);
            return java.util.Optional.empty();
        }
    }

    /** El aviso de cierre que ya está en pantalla: pulsar la X otra vez no encima otro. */
    private com.cremerias.puntoventa.ui.componentes.Dialogo avisoDeCierre;

    /**
     * La X de la ventana: primero avisa si se va a perder algo a medio capturar y luego si es antes de su hora.
     *
     * @return falso si hay que esperar la respuesta
     */
    public boolean avisarCierre(Runnable cerrar) {
        if (avisoDeCierre != null && dialogos.deArriba() == avisoDeCierre) {
            return false;
        }
        boolean cierra;
        if (dialogos.hayCambios()) {
            com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(dialogos,
                    "¿Cerrar y perder lo que capturaste?",
                    "Tienes una ventana abierta con datos sin guardar. Regresa para guardarlos.",
                    "Cerrar sin guardar", true, () -> {
                        if (!avisarSalidaAntes("Cerrar el programa", cerrar)) {
                            avisoDeCierre = dialogos.deArriba();
                        }
                    });
            cierra = false;
        } else {
            cierra = avisarSalidaAntes("Cerrar el programa", cerrar);
        }
        avisoDeCierre = cierra ? null : dialogos.deArriba();
        return cierra;
    }

    /**
     * Le cambiaron el usuario desde otra computadora (deshabilitado, otro puesto u otra tienda): sale sin preguntar.
     * Con otro motivo de cierre, para que no cuente como que se fue antes de su hora.
     */
    void salirPorCambioDeUsuario() {
        salir("CAMBIO_USUARIO");
        avisos.advertencia("El administrador cambió tu usuario. Vuelve a entrar; si no puedes, habla con el administrador.");
    }

    private void salir() {
        salir("CIERRE_USUARIO");
    }

    private void salir(String motivo) {
        contexto.sesionActual().obtener().ifPresent(s -> contexto.auth().cerrarSesion(s, motivo));
        contexto.sesionActual().limpiar();
        com.cremerias.puntoventa.ui.admin.ConexionNube.olvidar();
        contexto.sincronizador().revisarAhora();
        mostrarLogin();
    }

    public boolean temaOscuro() {
        return temaOscuro;
    }

    public void alternarTema() {
        temaOscuro = !temaOscuro;
        Temas.aplicar(stage.getScene(), temaOscuro);
        BarraVentana.pintar(stage, temaOscuro);
        contexto.preferencias().guardarTemaOscuro(temaOscuro);
    }

    public boolean movimientoReducido() {
        return Diseno.movimientoReducido();
    }

    /** Animado o tranquilo: lo que eligió la persona o, en automático, lo que aguanta la computadora. */
    private void revisarMovimiento() {
        boolean reducido = Boolean.getBoolean("cremerias.movimientoReducido")
                || contexto.preferencias().movimientoElegido().orElseGet(() -> BarraVentana.windowsSinAnimaciones()
                        || !contexto.preferencias().aguantaAnimaciones());
        Diseno.movimientoReducidoProperty().set(reducido);
        aplicarModoLigero();
    }

    /** Las sombras son lo que más tarda en dibujarse en una computadora lenta. */
    private void aplicarModoLigero() {
        lienzo.getStyleClass().remove("modo-ligero");
        if (Diseno.movimientoReducido()) {
            lienzo.getStyleClass().add("modo-ligero");
        }
    }

    /** Vacío si la caja decide sola; si no, si la persona pidió la versión tranquila. */
    public java.util.Optional<Boolean> movimientoElegido() {
        return contexto.preferencias().movimientoElegido();
    }

    /** @param tranquilo nulo para que la caja decida sola */
    public void elegirMovimiento(Boolean tranquilo) {
        if (tranquilo == null) {
            contexto.preferencias().movimientoAutomatico();
        } else {
            contexto.preferencias().guardarMovimientoReducido(tranquilo);
        }
        revisarMovimiento();
    }

    /** Vista cargada junto con su controlador. */
    public record Vista<C>(Parent nodo, C controlador) {
    }

    /** Carga una vista FXML; los controladores reciben este navegador en su constructor. */
    public Parent cargar(String vista) {
        return cargarVista(vista).nodo();
    }

    public <C> Vista<C> cargarVista(String vista) {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(VISTAS + vista));
        loader.setControllerFactory(this::crearControlador);
        try {
            Parent nodo = loader.load();
            return new Vista<>(nodo, loader.getController());
        } catch (IOException e) {
            log.error("No se pudo cargar la vista {}", vista, e);
            throw new UncheckedIOException(e);
        }
    }

    private Object crearControlador(Class<?> tipo) {
        try {
            for (Constructor<?> constructor : tipo.getConstructors()) {
                if (constructor.getParameterCount() == 1 && constructor.getParameterTypes()[0] == Navegador.class) {
                    return constructor.newInstance(this);
                }
            }
            return tipo.getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("No se pudo crear el controlador " + tipo.getName(), e);
        }
    }

    private void mostrar(Parent vista) {
        dialogos.limpiar();
        avisos.contenedor().getChildren().clear();
        raiz.getChildren().setAll(vista, avisos.contenedor());
        if (!conCortina) {
            Diseno.aparecer(vista);
        }
    }
}
