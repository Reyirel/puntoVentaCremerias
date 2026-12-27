package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.PasswordTextField;
import com.cremerias.puntoventa.sync.DatosPorDecidir;
import com.cremerias.puntoventa.ui.componentes.EleccionDatosNube;
import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.service.ResultadoLogin;
import com.cremerias.puntoventa.sync.CuentaDeCajaInvalida;
import com.cremerias.puntoventa.sync.ErrorNube;
import com.cremerias.puntoventa.sync.NubeAdmin;
import com.cremerias.puntoventa.sync.PanelNube;
import com.cremerias.puntoventa.sync.ProyectoNube;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Errores;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import javafx.scene.control.TextField;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Lo que cambia datos de las rutas (rutas, vehículos, chequeo, choferes, la app) lo hace la nube
 * solo para una persona administradora, igual que en el panel web. La primera vez se confirma la
 * contraseña de la caja y la sesión queda en memoria mientras la app esté abierta.
 */
public final class ConexionNube {

    private static volatile NubeAdmin actual;
    /** Cambia al cerrar sesión: una conexión que terminó tarde ya no se guarda para quien entró después. */
    private static final java.util.concurrent.atomic.AtomicInteger TURNO = new java.util.concurrent.atomic.AtomicInteger();

    private ConexionNube() {
    }

    /** Solo pruebas: usa esta sesión (o ninguna, con {@code null}) en lugar de pedir la contraseña. */
    static void usarSesion(NubeAdmin sesion) {
        actual = sesion;
    }

    /**
     * Un administrador acaba de entrar: con esa misma contraseña se abre su sesión de la nube, sin que espere,
     * para no volver a pedírsela al mover rutas o choferes. Si no se puede, se pide cuando haga falta. Se guarda
     * la sesión, nunca la contraseña.
     */
    public static void alEntrar(com.cremerias.puntoventa.AppContext ctx, String usuario, String clave) {
        olvidar();
        if (ctx.porConectarALaNube() || !ctx.sincronizador().enLinea() || ctx.proyectoNube().isEmpty()) {
            return;
        }
        int turno = TURNO.get();
        ProyectoNube proyecto = ctx.proyectoNube().get();
        Thread.ofVirtual().name("sesion-nube").start(() -> {
            try {
                NubeAdmin sesion = PanelNube.abrir(proyecto, usuario, clave.toCharArray());
                if (turno == TURNO.get()) {
                    actual = sesion;
                }
            } catch (IOException | ErrorNube | RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(ConexionNube.class)
                        .info("La sesión de la nube se pedirá cuando haga falta: {}", e.getMessage());
            }
        });
    }

    /** Se cerró la sesión: quien entre después no usa la conexión del administrador anterior. */
    public static void olvidar() {
        TURNO.incrementAndGet();
        actual = null;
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
            d.enviar(() -> {
                try {
                    return PanelNube.abrir(proyecto.get(), a.usuario().usuario(), texto);
                } catch (ErrorNube e) {
                    if (e.estado() == 401) {
                        // Sin la causa: con ella el aviso decía que «la conexión se venció».
                        throw new IllegalStateException(noReconoce(a.usuario().usuario()));
                    }
                    throw e;
                }
            }, s -> {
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

    /**
     * No se pudo consultar la nube. Si es porque la nube no reconoce a esta computadora, reintentar no
     * sirve: en su lugar sale el botón para conectarla de nuevo ahí mismo.
     */
    static void errorEnTabla(AdminContexto a, TablaDatos<?> tabla, String titulo, String detalle, Throwable e,
                             Runnable reintentar) {
        EstadoVacio conectar = porConectar(a, e);
        if (conectar != null) {
            tabla.error(conectar);
            return;
        }
        tabla.error(titulo, detalle, reintentar);
    }

    static void errorEnTabla(AdminContexto a, TablaDatos<?> tabla, String titulo, Throwable e, Runnable reintentar) {
        errorEnTabla(a, tabla, titulo, explicar(e), e, reintentar);
    }

    /** El aviso con «Conectar de nuevo» si la falla es que la nube no reconoce esta computadora; si no, null. */
    static EstadoVacio porConectar(AdminContexto a, Throwable e) {
        boolean rechazada = e instanceof CuentaDeCajaInvalida;
        if (rechazada) {
            a.ctx().sincronizador().avisarCuentaRechazada();
        }
        if (!(rechazada || e instanceof IllegalStateException) || !a.ctx().porConectarALaNube()) {
            return null;
        }
        return EstadoVacio.error("Esta computadora no está conectada a la nube.", rechazada ? Errores.CUENTA_CAJA
                        : "Las rutas se consultan en la nube. Conéctala con un usuario que ya esté en la nube.", null)
                .accion("Conectar de nuevo", "mdi2c-cloud-sync-outline", () -> reconectar(a));
    }

    /** {@code decidir}: no se conectó todavía, falta que el administrador diga qué hacer con los datos de antes. */
    private record Ingreso(AppContext contexto, ResultadoLogin resultado, DatosPorDecidir decidir) {
    }

    /** Conecta esta computadora a la nube sin salir a la pantalla de entrada; se sigue con el usuario con que se conectó. */
    static void reconectar(AdminContexto a) {
        reconectar(a.navegador(), a.usuario().usuario());
    }

    /** Lo mismo desde la barra de arriba, donde no hay una pantalla de administración abierta. */
    public static void reconectar(com.cremerias.puntoventa.ui.Navegador navegador, String usuarioActual) {
        Dialogo d = new Dialogo("Conectar con la nube", "Se hace una sola vez en esta computadora",
                "mdi2c-cloud-sync-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(460);
        TextField usuario = new TextField();
        PasswordTextField clave = new PasswordTextField();
        Formulario.Campo campoUsuario = Formulario.campo("Usuario", usuario)
                .ayuda("Al entrar ya se intentó con «" + usuarioActual + "» y su contraseña de aquí no sirve en la nube. "
                        + "Escribe un administrador que sí entre en otra caja; seguirás con ese usuario.");
        Formulario.Campo campoClave = Formulario.campo("Contraseña", clave);
        d.setContenido(campoUsuario, campoClave);
        usuario.textProperty().addListener((o, x, y) -> campoUsuario.setError(null));
        clave.textProperty().addListener((o, x, y) -> campoClave.setError(null));
        Runnable conectar = () -> {
            if (usuario.getText().isBlank()) {
                campoUsuario.setError("Escribe el usuario.");
                return;
            }
            if (clave.getPassword().isBlank()) {
                campoClave.setError("Escribe la contraseña.");
                return;
            }
            String quien = usuario.getText().strip();
            String texto = clave.getPassword();
            d.enviar(() -> conectarYEntrar(navegador.contexto(), quien, texto, null), i -> {
                d.cerrar();
                if (i.decidir() != null) {
                    EleccionDatosNube.mostrar(navegador.dialogos(), i.decidir(),
                            conservar -> conectarYEntrar(navegador.contexto(), quien, texto, conservar),
                            x -> alConectar(navegador, x), () -> { });
                } else {
                    alConectar(navegador, i);
                }
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Conectar", "mdi2c-cloud-check-outline", conectar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(conectar);
        d.setFocoInicial(usuario);
        navegador.dialogos().mostrar(d);
    }

    private static void alConectar(com.cremerias.puntoventa.ui.Navegador navegador, Ingreso i) {
        actual = null;
        navegador.cambiarContexto(i.contexto());
        if (i.resultado() instanceof ResultadoLogin.Exitoso exitoso) {
            navegador.mostrarInicio(exitoso.sesion());
            navegador.avisos().exito("Listo: esta computadora ya está conectada a la nube.");
        } else {
            navegador.mostrarLogin();
            navegador.avisos().info("Esta computadora ya está conectada a la nube. Espera unos segundos a que "
                    + "bajen los usuarios y entra.");
        }
    }

    private static Ingreso conectarYEntrar(AppContext ctx, String usuario, String clave, Boolean conservar)
            throws IOException {
        AppContext nuevo;
        try {
            nuevo = ctx.conectarALaNube(usuario, clave.toCharArray(), conservar);
        } catch (DatosPorDecidir e) {
            if (e.administrador()) {
                return new Ingreso(ctx, null, e);
            }
            throw new IllegalStateException(e.getMessage());
        } catch (ErrorNube e) {
            throw new IllegalStateException(e.estado() == 401 ? noReconoce(usuario) : Errores.mensaje(e));
        } catch (RuntimeException e) {
            // La cuenta nueva ya se guardó y los datos de antes ya se cerraron: hay que volver a abrir.
            throw new IllegalStateException("La computadora se conectó, pero no se pudieron preparar los datos. "
                    + "Cierra el sistema y vuelve a abrirlo.", e);
        }
        return new Ingreso(nuevo, nuevo.auth().iniciarSesion(usuario, clave.toCharArray(), ModoConexion.ONLINE), null);
    }

    private static String noReconoce(String usuario) {
        return "La nube no reconoce a «" + usuario + "» con esa contraseña. Revísala, o usa un administrador que sí "
                + "entre en otra caja o en la página web.";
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
        if (e instanceof CuentaDeCajaInvalida) {
            return Errores.CUENTA_CAJA;
        }
        if (e instanceof ErrorNube n) {
            String m = n.getMessage() == null ? "" : n.getMessage();
            if (m.contains("does not exist") || m.contains("Could not find") || n.estado() == 404) {
                return "La nube todavía no tiene lo necesario para las rutas. "
                        + "Avisa a quien les da soporte.";
            }
            if (n.estado() == 403 || m.contains("Solo el administrador")) {
                return "Solo un administrador puede hacer esto.";
            }
            return m.isBlank() ? "La nube no aceptó el cambio." : m;
        }
        return AdminContexto.mensaje(e);
    }
}
