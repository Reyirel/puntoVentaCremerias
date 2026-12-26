package com.cremerias.puntoventa.ui.caja;

import atlantafx.base.controls.Spacer;
import com.cremerias.puntoventa.service.DevolucionService.VentaDevolvible;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;

/** Cada caja lleva su propia numeración: si dos tickets terminan igual, aquí se elige el del cliente. */
final class DialogoElegirTicket {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private DialogoElegirTicket() {
    }

    static void mostrar(Dialogos dialogos, List<VentaDevolvible> tickets, Consumer<VentaDevolvible> alElegir) {
        Dialogo d = new Dialogo("¿Cuál es el ticket?", "Hay " + tickets.size()
                + " con ese número. Compara la fecha y el total con el que trae el cliente.",
                "mdi2r-receipt-text-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);

        ListView<VentaDevolvible> lista = new ListView<>(FXCollections.observableArrayList(tickets));
        lista.getStyleClass().add("lista-espera");
        lista.setPrefHeight(Math.min(360, tickets.size() * 62 + 4));
        lista.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(VentaDevolvible t, boolean vacio) {
                super.updateItem(t, vacio);
                if (vacio || t == null) {
                    setGraphic(null);
                    return;
                }
                StackPane icono = new StackPane(new FontIcon("mdi2r-receipt-text-outline"));
                icono.getStyleClass().add("espera-icono");
                Label folio = new Label(t.folio());
                folio.getStyleClass().add("texto-negrita");
                Label detalle = new Label(FECHA.format(t.fecha().atZone(ZoneId.systemDefault())) + " · "
                        + (t.cancelada() ? "Cancelada" : Texto.plural(t.renglones().size(), "producto", "productos")));
                detalle.getStyleClass().add("texto-secundario");
                Label total = new Label(Dinero.formatear(t.totalCentavos()));
                total.getStyleClass().add("espera-total");
                HBox fila = new HBox(12, icono, new VBox(2, folio, detalle), new Spacer(), total);
                fila.setAlignment(Pos.CENTER_LEFT);
                setGraphic(fila);
            }
        });
        d.setContenido(lista);

        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        Button elegir = d.agregarBoton("Es este", "mdi2c-check", () -> {
            VentaDevolvible t = lista.getSelectionModel().getSelectedItem();
            d.cerrar();
            alElegir.accept(t);
        }, "accent");
        elegir.disableProperty().bind(lista.getSelectionModel().selectedItemProperty().isNull());
        lista.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                elegir.fire();
            }
        });
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(elegir::fire);
        d.setFocoInicial(lista);
        dialogos.mostrar(d);
        lista.getSelectionModel().selectFirst();
    }
}
