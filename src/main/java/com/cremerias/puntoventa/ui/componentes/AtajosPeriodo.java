package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.control.DatePicker;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/**
 * Botón «Periodo» junto a las fechas «Del … al …»: llena las dos de un clic (hoy, últimos 7 días,
 * este mes, mes pasado, últimos 30 días) en lugar de abrir dos calendarios.
 */
public final class AtajosPeriodo {

    private AtajosPeriodo() {
    }

    public static MenuButton crear(DatePicker desde, DatePicker hasta) {
        MenuButton boton = new MenuButton("Periodo", new FontIcon("mdi2c-calendar-range"));
        boton.getStyleClass().add("boton-periodo");
        boton.setTooltip(new Tooltip("Elegir un periodo de un clic"));
        boton.setAccessibleText("Elegir un periodo");
        boton.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        LocalDate hoy = LocalDate.now();
        agregar(boton, "Hoy", desde, hasta, hoy, hoy);
        agregar(boton, "Últimos 7 días", desde, hasta, hoy.minusDays(6), hoy);
        agregar(boton, "Este mes", desde, hasta, hoy.withDayOfMonth(1), hoy);
        LocalDate inicioMesPasado = hoy.minusMonths(1).withDayOfMonth(1);
        agregar(boton, "Mes pasado", desde, hasta, inicioMesPasado, inicioMesPasado.with(TemporalAdjusters.lastDayOfMonth()));
        agregar(boton, "Últimos 30 días", desde, hasta, hoy.minusDays(29), hoy);
        return boton;
    }

    private static void agregar(MenuButton boton, String texto, DatePicker desde, DatePicker hasta,
                                LocalDate inicio, LocalDate fin) {
        MenuItem item = new MenuItem(texto);
        item.setOnAction(e -> {
            // Primero el extremo que no deja el rango al revés, para no consultar un periodo vacío.
            if (desde.getValue() != null && inicio.isAfter(desde.getValue())) {
                hasta.setValue(fin);
                desde.setValue(inicio);
            } else {
                desde.setValue(inicio);
                hasta.setValue(fin);
            }
        });
        boton.getItems().add(item);
    }
}
