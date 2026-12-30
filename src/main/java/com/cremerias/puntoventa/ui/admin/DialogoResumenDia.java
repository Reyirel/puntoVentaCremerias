package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.ResumenDiaService;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import javafx.scene.control.Button;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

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
        TextFlow vista = new TextFlow();
        vista.getStyleClass().add("resumen-dia");
        vista.setFocusTraversable(true); // con el teclado, el lector de pantalla lo dice completo
        String[] mensaje = {""};
        d.setContenido(dia, vista);
        d.agregarBoton("Cerrar", null, d::cerrar);
        Button copiar = d.agregarBoton("Copiar para WhatsApp", "mdi2c-content-copy", () -> {
            DialogoQuePedir.alPortapapeles(mensaje[0]);
            a.avisos().exito("Resumen copiado: pégalo en WhatsApp.");
        }, "accent");
        Cargador carga = new Cargador();
        Runnable cargar = () -> {
            copiar.setDisable(true);
            LocalDate fecha = LocalDate.now().minusDays(dia.getValor());
            ResumenDiaService resumen = new ResumenDiaService(a.ctx().database());
            carga.cargar(() -> ResumenDiaService.texto(fecha, resumen.tiendas(fecha), fecha.isBefore(LocalDate.now()),
                    resumen.camiones(fecha, fecha)), t -> {
                        mensaje[0] = t;
                        pintar(vista, t);
                        copiar.setDisable(false);
                    }, e -> d.mostrarError(AdminContexto.mensaje(e)));
        };
        dia.valorProperty().addListener((o, x, y) -> cargar.run());
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
        cargar.run();
    }

    /** Como se verá en WhatsApp: lo que va entre asteriscos sale en negritas, sin los asteriscos. */
    private static void pintar(TextFlow vista, String mensaje) {
        vista.getChildren().clear();
        String[] partes = mensaje.split("\\*", -1);
        for (int i = 0; i < partes.length; i++) {
            Text t = new Text(partes[i]);
            t.getStyleClass().add(i % 2 == 1 ? "resumen-dia-fuerte" : "resumen-dia-texto");
            vista.getChildren().add(t);
        }
        vista.setAccessibleText("Resumen del día. " + mensaje.replace("*", ""));
    }
}
