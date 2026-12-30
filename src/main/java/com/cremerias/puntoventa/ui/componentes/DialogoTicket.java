package com.cremerias.puntoventa.ui.componentes;

import atlantafx.base.controls.ToggleSwitch;
import com.cremerias.puntoventa.ui.Fuentes;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;

/** Vista previa de un ticket con opción de imprimirlo. */
public final class DialogoTicket {

    private DialogoTicket() {
    }

    public static void mostrar(Dialogos dialogos, Avisos avisos, String titulo, String subtitulo,
                               List<TicketTexto.Linea> lineas, Runnable alCerrar) {
        mostrar(dialogos, avisos, titulo, subtitulo, lineas, alCerrar, false);
    }

    /** El comprobante de algo que se acaba de hacer (un corte, un surtido): con la palomita de «ya quedó». */
    public static void mostrarHecho(Dialogos dialogos, Avisos avisos, String titulo, String subtitulo,
                                    List<TicketTexto.Linea> lineas, Runnable alCerrar) {
        mostrar(dialogos, avisos, titulo, subtitulo, lineas, alCerrar, true);
    }

    private static void mostrar(Dialogos dialogos, Avisos avisos, String titulo, String subtitulo,
                                List<TicketTexto.Linea> lineas, Runnable alCerrar, boolean hecho) {
        Dialogo d = new Dialogo(titulo, subtitulo, "mdi2r-receipt-text-outline", Dialogo.Tono.INFO);
        if (hecho) {
            d.hecho();
        }
        d.setPrefWidth(460);
        VBox papel = new VBox();
        papel.setMaxWidth(Region.USE_PREF_SIZE);
        for (TicketTexto.Linea linea : lineas) {
            if (linea.texto().equals(TicketTexto.SEPARADOR)) {
                Region raya = new Region();
                raya.getStyleClass().add("ticket-raya");
                papel.getChildren().add(raya);
                continue;
            }
            Label l = new Label(linea.texto().isEmpty() ? " " : linea.texto());
            l.setMinWidth(Region.USE_PREF_SIZE);
            l.getStyleClass().add("ticket-texto");
            Fuentes.deAnchoFijo(l);
            // Igual que en el papel: negritas y, el total, más grande.
            if (linea.enfasis() != TicketTexto.Enfasis.NORMAL) {
                l.getStyleClass().add(linea.enfasis() == TicketTexto.Enfasis.GRANDE ? "ticket-grande" : "ticket-fuerte");
            }
            papel.getChildren().add(l);
        }
        StackPane hoja = new StackPane(papel);
        hoja.getStyleClass().add("ticket-papel");
        ScrollPane scroll = new ScrollPane(hoja);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(Math.min(460, 18 * lineas.size() + 60));
        scroll.getStyleClass().add("ticket-scroll");
        ToggleSwitch negritas = new ToggleSwitch("Imprimir todo en negritas (más oscuro)");
        negritas.setSelected(Impresion.todoEnNegritas());
        negritas.selectedProperty().addListener((o, antes, ahora) -> Impresion.setTodoEnNegritas(ahora));
        d.setContenido(scroll, negritas);

        Runnable cerrar = () -> {
            d.cerrar();
            if (alCerrar != null) {
                alCerrar.run();
            }
        };
        d.agregarBoton("Imprimir", "mdi2p-printer-outline", () -> {
            String error = Impresion.imprimir(lineas);
            if (error == null) {
                avisos.exito("Ticket enviado a la impresora.");
            } else {
                avisos.error(error);
            }
        }, "");
        Button listo = d.agregarBoton("Listo", null, cerrar, "accent");
        d.setAlCancelar(cerrar);
        d.setAlConfirmar(cerrar);
        d.setFocoInicial(listo);
        dialogos.mostrar(d);
    }
}
