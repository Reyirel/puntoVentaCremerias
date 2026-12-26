package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.Encargados;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;

import java.util.List;

/** Quién preparó un surtido y quién lo lleva: se elige un nombre ya usado o se escribe otro. */
final class EncargadosSurtido {

    final ComboBox<String> preparo;
    final ComboBox<String> llevo;

    EncargadosSurtido(List<String> nombres, Encargados actuales) {
        preparo = campo(nombres, "¿Quién lo preparó?", actuales.preparo());
        llevo = campo(nombres, "¿Quién lo lleva?", actuales.llevo());
    }

    private static ComboBox<String> campo(List<String> nombres, String pregunta, String valor) {
        ComboBox<String> c = new ComboBox<>(FXCollections.observableArrayList(nombres));
        c.setEditable(true);
        c.setPromptText(pregunta);
        c.setMaxWidth(Double.MAX_VALUE);
        c.setAccessibleText(pregunta);
        c.setValue(valor);
        return c;
    }

    /** Lo escrito cuenta aunque no se haya elegido de la lista ni pulsado Enter. */
    Encargados valor() {
        return new Encargados(preparo.getEditor().getText(), llevo.getEditor().getText());
    }

    static void editar(AdminContexto a, SurtidoService.Resumen s, Runnable alGuardar) {
        EncargadosSurtido campos = new EncargadosSurtido(a.admin().llegadas().nombres(), a.admin().llegadas().encargados(s.id()));
        Dialogo d = new Dialogo("Quién lo preparó y quién lo llevó", "Surtido " + s.folio() + " · " + s.sucursal(),
                "mdi2a-account-switch-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);
        d.setContenido(Formulario.campo("Lo preparó", campos.preparo), Formulario.campo("Lo llevó", campos.llevo));
        Runnable guardar = () -> {
            Encargados e = campos.valor();
            a.guardar(d, "Guardado", () -> {
                a.admin().llegadas().guardarEncargados(s.id(), e, a.usuario());
                return null;
            }, alGuardar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(campos.preparo);
        d.vigilarCambios(campos.preparo.getEditor(), campos.llevo.getEditor());
        a.dialogos().mostrar(d);
    }
}
