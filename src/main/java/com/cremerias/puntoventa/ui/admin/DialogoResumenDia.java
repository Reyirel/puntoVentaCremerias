package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.ResumenDiaService;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;

import java.time.LocalDate;

/** Cómo le fue a cada sucursal en el día, ya redactado: se copia y se pega en WhatsApp. */
final class DialogoResumenDia {

    private DialogoResumenDia() {
    }

    static void abrir(AdminContexto a) {
        Dialogo d = new Dialogo("Resumen del día", "Cuánto vendió cada sucursal y si cuadró su caja.",
                "mdi2c-clipboard-text-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);
        Segmentado<Integer> dia = new Segmentado<Integer>().opcion(0, "Hoy").opcion(1, "Ayer");
        TextArea texto = new TextArea();
        texto.setEditable(false);
        texto.setWrapText(true);
        texto.setAccessibleText("Resumen del día");
        d.ajustarAlto(texto, 70, 200, 380);
        d.setContenido(dia, texto);
        d.agregarBoton("Cerrar", null, d::cerrar);
        Button copiar = d.agregarBoton("Copiar para WhatsApp", "mdi2c-content-copy", () -> {
            DialogoQuePedir.alPortapapeles(texto.getText());
            a.avisos().exito("Resumen copiado: pégalo en WhatsApp.");
        }, "accent");
        Cargador carga = new Cargador();
        Runnable cargar = () -> {
            copiar.setDisable(true);
            LocalDate fecha = LocalDate.now().minusDays(dia.getValor());
            ResumenDiaService resumen = new ResumenDiaService(a.ctx().database());
            carga.cargar(() -> ResumenDiaService.texto(fecha, resumen.tiendas(fecha), fecha.isBefore(LocalDate.now()),
                    resumen.camiones(fecha, fecha)), t -> {
                        texto.setText(t);
                        copiar.setDisable(false);
                    }, e -> d.mostrarError(AdminContexto.mensaje(e)));
        };
        dia.valorProperty().addListener((o, x, y) -> cargar.run());
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
        cargar.run();
    }
}
