package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.Administracion;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.ui.componentes.Avisos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Errores;

import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Lo que necesitan las páginas del panel del administrador. */
public record AdminContexto(Navegador navegador, AppContext ctx, Administracion admin, Usuario usuario,
                            Dialogos dialogos, Avisos avisos, Runnable refrescarContadores, Consumer<String> irA) {

    /**
     * Ejecuta una acción que devuelve un folio y avisa el resultado.
     * @return true si se hizo
     */
    public boolean ejecutar(String exito, Supplier<String> accion) {
        try {
            String folio = accion.get();
            avisos.exito(conFolio(exito, folio));
            refrescarContadores.run();
            return true;
        } catch (RuntimeException e) {
            avisos.error(mensaje(e));
            return false;
        }
    }

    /**
     * Guarda lo capturado en un diálogo sin bloquear la pantalla: el diálogo queda ocupado (sin
     * doble envío); si falla, el error aparece en el mismo diálogo con los datos intactos.
     */
    public void guardar(Dialogo dialogo, String exito, Callable<String> accion, Runnable despues) {
        guardar(dialogo, () -> exito, accion, despues);
    }

    /** @param exito se arma al terminar, para decir algo que solo se sabe después de guardar */
    public void guardar(Dialogo dialogo, java.util.function.Supplier<String> exito, Callable<String> accion, Runnable despues) {
        dialogo.enviar(accion, folio -> {
            dialogo.cerrar();
            avisos.exito(conFolio(exito.get(), folio));
            refrescarContadores.run();
            despues.run();
        });
    }

    /** Acción confirmada (deshabilitar, eliminar...) en segundo plano; avisa cómo terminó. */
    public void enFondo(String exito, Callable<String> accion, Runnable despues) {
        Cargador.ejecutar(accion, folio -> {
            avisos.exito(conFolio(exito, folio));
            refrescarContadores.run();
            despues.run();
        }, e -> avisos.error(mensaje(e)));
    }

    /**
     * Como {@link #enFondo}, pero el aviso trae «Deshacer» unos segundos: borrar por error ya no obliga a
     * volver a capturar todo.
     */
    public void enFondoConDeshacer(String exito, Callable<String> accion, Runnable despues,
                                   String recuperado, Callable<String> deshacer) {
        enFondoConDeshacer(() -> exito, accion, despues, recuperado, deshacer);
    }

    public void enFondoConDeshacer(java.util.function.Supplier<String> exito, Callable<String> accion, Runnable despues,
                                   String recuperado, Callable<String> deshacer) {
        Cargador.ejecutar(accion, folio -> {
            avisos.conAccion(exito.get(), "Deshacer", () -> enFondo(recuperado, deshacer, despues));
            refrescarContadores.run();
            despues.run();
        }, e -> avisos.error(mensaje(e)));
    }

    /** Al deshacer, lo que otra persona cambió después se queda como está: se dice, para que no parezca que falló. */
    void avisarCambiadosDespues(int cuantos) {
        if (cuantos > 0) {
            javafx.application.Platform.runLater(() -> avisos.info(cuantos == 1
                    ? "Un producto se quedó como está: alguien lo cambió después."
                    : cuantos + " productos se quedaron como están: alguien los cambió después."));
        }
    }

    /** Movimientos de mercancía o dinero: su folio va en un papel o se busca después. */
    private static final java.util.Set<String> CON_FOLIO = java.util.Set.of("ENT", "CMP", "DVP", "AJU", "TRA", "MER",
            "SUR", "CSU", "DVS", "ABN", "NCR", "DEV", "CRT", "CAN", "MOV");

    /** El folio solo se dice si sirve de algo: el de dar de alta un producto o una persona queda en el Historial. */
    static String conFolio(String exito, String folio) {
        return folio == null || folio.length() < 3 || !CON_FOLIO.contains(folio.substring(0, 3)) ? exito
                : exito + " · Folio " + folio;
    }

    public static String mensaje(Throwable e) {
        return Errores.mensaje(e);
    }
}
