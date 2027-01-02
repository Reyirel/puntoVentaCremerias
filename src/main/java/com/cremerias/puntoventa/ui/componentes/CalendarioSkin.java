package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.skin.DatePickerSkin;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * El calendario de la caja: el de JavaFX con nuestro estilo y, abajo, «Hoy», que es lo que más se elige y antes había
 * que buscar mes por mes. La hoja de estilos lo pone en todas las fechas.
 */
public final class CalendarioSkin extends DatePickerSkin {

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("EEE d 'de' MMMM", Locale.of("es", "MX"));

    /** Sin valor inicial a propósito: si se pide abrir antes de dibujarse, {@code show()} corre dentro de {@code super}. */
    private Button hoy;

    public CalendarioSkin(DatePicker fecha) {
        super(fecha);
    }

    @Override
    public Node getPopupContent() {
        Node contenido = super.getPopupContent();
        if (hoy == null && contenido instanceof Pane caja) {
            hoy = new Button();
            hoy.getStyleClass().addAll("flat", "accent", "small", "calendario-hoy");
            hoy.setOnAction(e -> {
                fecha().setValue(LocalDate.now());
                fecha().hide();
            });
            Region hueco = new Region();
            HBox.setHgrow(hueco, Priority.ALWAYS);
            HBox pie = new HBox(hueco, hoy);
            pie.getStyleClass().add("calendario-pie");
            caja.getChildren().add(pie);
        }
        return contenido;
    }

    @Override
    public void show() {
        super.show();
        if (hoy != null) {
            hoy.setText("Hoy, " + DIA.format(LocalDate.now()).replace(".", ""));
            hoy.setDisable(!sePuede(LocalDate.now()));
        }
    }

    private DatePicker fecha() {
        return (DatePicker) getSkinnable();
    }

    /** Si la pantalla apagó ese día (p. ej. una fecha que ya pasó), «Hoy» tampoco lo deja. */
    private boolean sePuede(LocalDate dia) {
        DatePicker fecha = fecha();
        if (fecha.getDayCellFactory() == null) {
            return true;
        }
        DateCell celda = fecha.getDayCellFactory().call(fecha);
        celda.updateItem(dia, false);
        return !celda.isDisabled();
    }
}
