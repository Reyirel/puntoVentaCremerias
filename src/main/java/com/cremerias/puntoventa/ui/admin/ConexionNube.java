package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.PasswordTextField;
import com.cremerias.puntoventa.sync.ErrorNube;
import com.cremerias.puntoventa.sync.NubeAdmin;
import com.cremerias.puntoventa.sync.PanelNube;
import com.cremerias.puntoventa.sync.ProyectoNube;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Lo que cambia datos de las rutas (rutas, vehículos, chequeo, choferes, la app) lo hace la nube
 * solo para una persona administradora, igual que en el panel web. La primera vez se confirma la
 * contraseña de la caja y la sesión queda en memoria mientras la app esté abierta.
 */
final class ConexionNube {

    private static NubeAdmin actual;

    private ConexionNube() {
    }

    /** Solo pruebas: usa esta sesión (o ninguna, con {@code null}) en lugar de pedir la contraseña. */
    static void usarSesion(NubeAdmin sesion) {
        actual = sesion;
    }

    /** Ejecuta {@code accion} con la sesión del administrador (la pide si no la hay). */
    static void conAdmin(AdminContexto a, Consumer<NubeAdmin> accion) {
        NubeAdmin sesion = actual;
        if (sesion != null && sesion.usuario().equalsIgnoreCase(a.usuario().usuario())) {
            accion.accept(sesion);
            return;
        }
        Optional<ProyectoNube> proyecto = a.ctx().proyectoNube();
        if (proyecto.isEmpty()) {
            a.avisos().error("Esta computadora no está conectada a la nube: las rutas se manejan en la nube.");
            return;
        }
        Dialogo d = new Dialogo("Confirma que eres tú", "Para hacer cambios en la nube", "mdi2s-shield-key-outline",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(460);
        PasswordTextField clave = new PasswordTextField();
        d.setContenido(Formulario.nota("mdi2i-information-outline",
                        "Los cambios de rutas, vehículos, choferes y la app del camión los hace solo un administrador. "
                                + "Lo pedimos una vez: mientras no cierres el sistema ya no se vuelve a pedir.", "info"),
                Formulario.campo("Tu contraseña (" + a.usuario().usuario() + ")", clave)
                        .ayuda("La misma con la que entras a la caja."));
        Runnable continuar = () -> {
            if (clave.getPassword().isBlank()) {
                d.mostrarError("Escribe tu contraseña.");
                return;
            }
            char[] texto = clave.getPassword().toCharArray();
            d.enviar(() -> PanelNube.abrir(proyecto.get(), a.usuario().usuario(), texto), s -> {
                actual = s;
                d.cerrar();
                accion.accept(s);
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Continuar", "mdi2a-arrow-right", continuar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(continuar);
        d.setFocoInicial(clave);
        a.dialogos().mostrar(d);
    }

    /**
     * Guarda algo en la nube como administrador. Muestra el error en el diálogo (o en un aviso si no
     * hay diálogo) y, si la sesión venció, la vuelve a pedir.
     */
    static <R> void guardar(AdminContexto a, Dialogo dialogo, Trabajo<R> trabajo, Consumer<R> listo) {
        conAdmin(a, sesion -> {
            Callable<R> paso = () -> trabajo.hacer(sesion);
            Consumer<R> fin = r -> listo.accept(r);
            if (dialogo != null) {
                dialogo.ocupado(true);
            }
            Cargador.ejecutar(paso, r -> {
                if (dialogo != null) {
                    dialogo.ocupado(false);
                }
                fin.accept(r);
            }, e -> {
                if (dialogo != null) {
                    dialogo.ocupado(false);
                }
                if (e instanceof PanelNube.SesionVencida) {
                    actual = null;
                }
                String m = explicar(e);
                if (dialogo != null) {
                    dialogo.mostrarError(m);
                } else {
                    a.avisos().error(m);
                }
            });
        });
    }

    @FunctionalInterface
    interface Trabajo<R> {
        R hacer(NubeAdmin sesion) throws Exception;
    }

    /** Mensaje claro de un error al hablar con la nube. */
    static String explicar(Throwable e) {
        if (e instanceof IllegalStateException) {
            return "Esta computadora trabaja solo local: las rutas se consultan desde una caja conectada a la nube.";
        }
        if (e instanceof IOException) {
            return "No hay conexión con la nube. Revisa el internet de esta computadora e intenta de nuevo.";
        }
        if (e instanceof ErrorNube n) {
            String m = n.getMessage() == null ? "" : n.getMessage();
            if (m.contains("does not exist") || m.contains("Could not find") || n.estado() == 404) {
                return "La nube todavía no tiene lo necesario para las rutas (falta aplicar su migración). "
                        + "Avisa a quien administra Supabase.";
            }
            if (n.estado() == 403 || m.contains("Solo el administrador")) {
                return "Solo un administrador puede hacer esto.";
            }
            return m.isBlank() ? "La nube no aceptó el cambio." : m;
        }
        return AdminContexto.mensaje(e);
    }
}
