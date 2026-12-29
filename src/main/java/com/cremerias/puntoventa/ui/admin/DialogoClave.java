package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.PasswordTextField;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.service.ResultadoAutorizacion;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import javafx.scene.control.Label;

import java.util.EnumSet;

/**
 * Segundo paso para lo que no tiene vuelta o abre todo el sistema: quien ya entró escribe otra vez su contraseña.
 * Así no lo hace alguien que encontró la computadora abierta. Solo para eso: en lo de diario estorbaría.
 */
final class DialogoClave {

    private DialogoClave() {
    }

    static void mostrar(AdminContexto a, String titulo, String mensaje, String textoConfirmar, Runnable alConfirmar) {
        Dialogo d = new Dialogo(titulo, null, "mdi2s-shield-lock-outline", Dialogo.Tono.PELIGRO);
        d.setPrefWidth(460);
        Label texto = new Label(mensaje);
        texto.setWrapText(true);
        texto.getStyleClass().add("dialogo-texto");
        PasswordTextField clave = new PasswordTextField();
        clave.setId("clave-confirmar");
        clave.setAccessibleText("Tu contraseña");
        Formulario.Campo campo = Formulario.campo("Tu contraseña, " + a.usuario().nombreCompleto(), clave);
        clave.passwordProperty().addListener((o, x, y) -> campo.setError(null));
        d.setContenido(texto, campo);
        Runnable confirmar = () -> {
            if (clave.getPassword() == null || clave.getPassword().isEmpty()) {
                campo.setError("Escribe tu contraseña para seguir.");
                clave.requestFocus();
                return;
            }
            char[] escrita = clave.getPassword().toCharArray();
            d.enviar(() -> a.ctx().auth().autorizar(a.usuario().usuario(), escrita, EnumSet.of(Rol.ADMINISTRADOR),
                    textoConfirmar), r -> {
                if (r instanceof ResultadoAutorizacion.Denegado no) {
                    // Primero se vacía: al cambiar lo escrito se borra el aviso anterior.
                    clave.setText("");
                    campo.setError(no.mensaje().replace("Usuario o contraseña incorrectos.", "Esa no es tu contraseña. Escríbela otra vez."));
                    clave.requestFocus();
                    return;
                }
                d.cerrar();
                alConfirmar.run();
            });
        };
        d.agregarBoton("Regresar", null, d::cerrar, "flat");
        d.agregarBoton(textoConfirmar, null, confirmar, "danger");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(confirmar);
        d.setFocoInicial(clave);
        a.dialogos().mostrar(d);
    }
}
