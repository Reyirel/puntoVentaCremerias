package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.VentaEspera;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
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

/** Ventas puestas en espera para retomarlas. */
final class DialogoVentasEspera {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("d 'de' MMMM",
            java.util.Locale.forLanguageTag("es-MX"));

    private DialogoVentasEspera() {
    }

    static void mostrar(Dialogos dialogos, List<VentaEspera> ventas, Consumer<VentaEspera> alRecuperar,
                        Consumer<VentaEspera> alDescartar) {
        Dialogo d = new Dialogo("Ventas en espera", ventas.size() == 1 ? "1 venta pausada" : ventas.size() + " ventas pausadas",
                "mdi2p-pause-circle-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);

        ListView<VentaEspera> lista = new ListView<>(FXCollections.observableArrayList(ventas));
        lista.getStyleClass().add("lista-espera");
        lista.setFixedCellSize(62);
        lista.setPrefHeight(Math.min(6, ventas.size()) * 62 + 2);
        lista.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(VentaEspera v, boolean vacio) {
                super.updateItem(v, vacio);
                if (vacio || v == null) {
                    setGraphic(null);
                    setTooltip(null);
                    return;
                }
                StackPane icono = new StackPane(new FontIcon("mdi2c-cart-outline"));
                icono.getStyleClass().add("espera-icono");
                // Sin nota, todas decían «Venta en espera» y había que abrirlas para saber cuál era la del cliente.
                Label nota = new Label(v.comoSeReconoce());
                nota.getStyleClass().add("texto-negrita");
                Label detalle = new Label((v.creadoEn().atZone(ZoneId.systemDefault()).toLocalDate()
                        .equals(java.time.LocalDate.now()) ? "Pausada a las " : "Pausada el "
                        + DIA.format(v.creadoEn().atZone(ZoneId.systemDefault())) + " a las ")
                        + HORA.format(v.creadoEn().atZone(ZoneId.systemDefault()))
                        + " · " + v.renglones() + (v.renglones() == 1 ? " producto" : " productos")
                        + (v.conNota() && !v.productos().isEmpty() ? ": " + String.join(", ", v.productos()) : ""));
                detalle.getStyleClass().add("texto-secundario");
                Label total = new Label(Dinero.formatear(v.totalCentavos()));
                total.getStyleClass().add("espera-total");
                total.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                icono.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                VBox textos = new VBox(2, nota, detalle);
                textos.setMinWidth(0);
                HBox.setHgrow(textos, javafx.scene.layout.Priority.ALWAYS);
                HBox fila = new HBox(12, icono, textos, total);
                fila.setAlignment(Pos.CENTER_LEFT);
                fila.setPrefWidth(0); // lo que no cabe se corta con puntos, sin barra para moverse a los lados
                setTooltip(v.productos().isEmpty() ? null : new javafx.scene.control.Tooltip(String.join("\n", v.productos())));
                setGraphic(fila);
            }
        });
        lista.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && lista.getSelectionModel().getSelectedItem() != null) {
                d.cerrar();
                alRecuperar.accept(lista.getSelectionModel().getSelectedItem());
            }
        });
        d.setContenido(lista);

        Button descartar = d.agregarBoton("Descartar", "mdi2t-trash-can-outline", () -> {
            VentaEspera v = lista.getSelectionModel().getSelectedItem();
            d.cerrar();
            alDescartar.accept(v);
        }, "danger", "flat");
        d.separarBotones();
        d.agregarBoton("Cerrar", null, d::cerrar, "flat");
        Button recuperar = d.agregarBoton("Recuperar", "mdi2p-playlist-play", () -> {
            VentaEspera v = lista.getSelectionModel().getSelectedItem();
            d.cerrar();
            alRecuperar.accept(v);
        }, "accent");
        descartar.disableProperty().bind(lista.getSelectionModel().selectedItemProperty().isNull());
        recuperar.disableProperty().bind(lista.getSelectionModel().selectedItemProperty().isNull());
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(recuperar::fire);
        d.setFocoInicial(lista);
        dialogos.mostrar(d);
        lista.getSelectionModel().selectFirst();
    }
}
