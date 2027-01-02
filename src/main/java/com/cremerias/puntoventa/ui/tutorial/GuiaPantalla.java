package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.service.PreferenciasService;
import com.cremerias.puntoventa.ui.componentes.Dialogos;

/**
 * Guía de una pantalla: la primera vez que alguien entra a una pantalla le explica, en pasos
 * sencillos, para qué sirve, cómo es el trabajo de principio a fin y qué hace cada botón. Se vuelve a
 * abrir con «¿Cómo se usa?» del encabezado o desde el menú de la cuenta.
 *
 * <p>Vive en el hilo de JavaFX: la pantalla actual y la sesión se guardan aquí para que el botón del
 * encabezado de cualquier página la encuentre sin tener que pasarla por cada constructor.
 */
public final class GuiaPantalla {

    private static Dialogos dialogos;
    private static PreferenciasService preferencias;
    private static String usuarioId;
    private static String pantallaActual;
    private static Rol rol;
    /** Cómo se va a otra pantalla en este puesto; null si solo tiene la caja. */
    private static java.util.function.Consumer<String> navegar;
    /** Una guía por tarea va de pantalla en pantalla: cambiar de pantalla no la cierra. */
    private static boolean enTarea;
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

    private GuiaPantalla() {
    }

    // ------------------------------------------------------------------ uso desde las pantallas

    /** Al iniciar sesión: a quién se le guardan las guías ya vistas y dónde se muestran. */
    public static void configurar(Dialogos dialogos, PreferenciasService preferencias, String usuarioId, Rol rol) {
        RecorridoGuiado.cerrarActual();
        GuiaPantalla.claveRecorrido = null;
        GuiaPantalla.dialogos = dialogos;
        GuiaPantalla.preferencias = preferencias;
        GuiaPantalla.usuarioId = usuarioId;
        GuiaPantalla.rol = rol;
        GuiaPantalla.navegar = null;
        GuiaPantalla.enTarea = false;
        GuiaPantalla.pantallaActual = null;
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
        if ("avisos".equals(pantallaActual) || "caja".equals(pantallaActual) || "sup.caja".equals(pantallaActual)) {
            // La bienvenida ya la explicó señalando sus partes: otra guía encima repetiría lo mismo.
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
        if (dialogos == null || enEspera || enTarea || GuiasPantallas.de(clave) == null) {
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
                if (d != dialogos || enEspera || enTarea || !clave.equals(pantallaActual) || yaVista(clave)) {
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
        if (!enEspera && !enTarea && RecorridoGuiado.activo() && !clave.equals(claveRecorrido)) {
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

    // ------------------------------------------------------------------ guías por tarea

    /** Lo pone el panel de cada puesto al abrirse. */
    public static void navegarCon(java.util.function.Consumer<String> ir) {
        navegar = ir;
    }

    /** «Guías»: la lista de lo que se puede hacer, para elegir una. */
    public static void elegirTarea() {
        if (dialogos == null || dialogos.hayAbierto()) {
            return;
        }
        RecorridoGuiado.cerrarActual();
        VentanaGuias.mostrar(dialogos, rol, GuiaPantalla::yaVista, GuiaPantalla::mostrarTarea, GuiaPantalla::mostrarVideo, false);
    }

    private static void mostrarVideo(VideosGuia.Video v) {
        Dialogos d = dialogos;
        d.cuandoNoHayaAbiertos(() -> {
            if (d != dialogos) {
                return;
            }
            VentanaVideo.mostrar(d, rol, v, () -> {
                if (d == dialogos) {
                    VentanaGuias.mostrar(d, rol, GuiaPantalla::yaVista, GuiaPantalla::mostrarTarea,
                            GuiaPantalla::mostrarVideo, true);
                }
            }, visto -> {
                if (preferencias != null && usuarioId != null) {
                    preferencias.guardarGuiaVista(usuarioId, visto.clave());
                }
            });
        });
    }

    private static void mostrarTarea(GuiasTareas.Tarea t) {
        Dialogos d = dialogos;
        String inicio = RecorridosTareas.inicio(t);
        d.cuandoNoHayaAbiertos(() -> {
            if (d != dialogos) {
                return;
            }
            RecorridoGuiado.cerrarActual();
            enTarea = true;
            RecorridoGuiado.iniciar(d.raiz(), RecorridosTareas.de(t, rol, navegar), "Ver las guías",
                    inicio == null ? "Entendido" : "Probarlo ahora", () -> enTarea = false, () -> {
                        if (preferencias != null && usuarioId != null) {
                            preferencias.guardarGuiaVista(usuarioId, "tarea." + t.id());
                        }
                        if (inicio != null && navegar != null) {
                            navegar.accept(inicio);
                        }
                    }, GuiaPantalla::elegirTarea);
        });
    }

    /** De qué pantalla es el recorrido guiado abierto (null si no hay). */
    private static String claveRecorrido;

    /** Un recorrido sobre la pantalla real: empieza con su dibujo, señala cada parte y deja practicar. */
    private static void mostrar(String clave) {
        java.util.List<RecorridoGuiado.Paso> pasos = RecorridosGuiados.de(clave);
        if (!pasos.isEmpty() && dialogos != null) {
            RecorridoGuiado.cerrarActual();
            claveRecorrido = clave;
            RecorridoGuiado.iniciar(dialogos.raiz(), pasos, () -> claveRecorrido = null);
        }
    }
}
