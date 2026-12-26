package com.cremerias.puntoventa.ui.componentes;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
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

    /**
     * El periodo en un solo botón con su nombre («Este mes ▾»). Los dos calendarios «Del … al …» solo
     * aparecen al elegir «Otras fechas…» (o si las fechas no son de un periodo conocido): así la barra de
     * filtros cabe en una fila y nadie tiene que abrir dos calendarios para lo de todos los días.
     */
    public static HBox fila(Label del, DatePicker desde, Label al, DatePicker hasta, Node... extras) {
        MenuButton boton = new MenuButton();
        boton.setGraphic(new FontIcon("mdi2c-calendar-range"));
        boton.getStyleClass().add("boton-periodo");
        boton.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        boton.setAccessibleText("Elegir el periodo");
        boton.setTooltip(new Tooltip("Elegir el periodo"));
        LocalDate hoy = LocalDate.now();
        LocalDate inicioMesPasado = hoy.minusMonths(1).withDayOfMonth(1);
        Map<String, LocalDate[]> periodos = new LinkedHashMap<>();
        periodos.put("Hoy", new LocalDate[]{hoy, hoy});
        periodos.put("Ayer", new LocalDate[]{hoy.minusDays(1), hoy.minusDays(1)});
        periodos.put("Últimos 7 días", new LocalDate[]{hoy.minusDays(6), hoy});
        periodos.put("Este mes", new LocalDate[]{hoy.withDayOfMonth(1), hoy});
        periodos.put("Mes pasado", new LocalDate[]{inicioMesPasado, inicioMesPasado.with(TemporalAdjusters.lastDayOfMonth())});
        periodos.put("Últimos 30 días", new LocalDate[]{hoy.minusDays(29), hoy});
        boolean[] otras = {false};
        Node[] calendarios = {del, desde, al, hasta};
        Runnable pintar = () -> {
            String nombre = null;
            for (var e : periodos.entrySet()) {
                if (e.getValue()[0].equals(desde.getValue()) && e.getValue()[1].equals(hasta.getValue())) {
                    nombre = e.getKey();
                    break;
                }
            }
            boolean verCalendarios = otras[0] || nombre == null;
            for (Node n : calendarios) {
                n.setVisible(verCalendarios);
                n.setManaged(verCalendarios);
            }
            boton.setText(nombre != null && !otras[0] ? nombre : "Otras fechas");
        };
        for (var e : periodos.entrySet()) {
            MenuItem item = new MenuItem(e.getKey());
            item.setOnAction(ev -> {
                otras[0] = false;
                fijar(desde, hasta, e.getValue()[0], e.getValue()[1]);
                pintar.run();
            });
            boton.getItems().add(item);
        }
        MenuItem elegir = new MenuItem("Otras fechas…");
        elegir.setOnAction(ev -> {
            otras[0] = true;
            pintar.run();
            desde.requestFocus();
        });
        boton.getItems().addAll(new SeparatorMenuItem(), elegir);
        desde.valueProperty().addListener((o, a, b) -> pintar.run());
        hasta.valueProperty().addListener((o, a, b) -> pintar.run());
        pintar.run();
        HBox fila = new HBox(8, boton, del, desde, al, hasta);
        fila.getChildren().addAll(extras);
        fila.setAlignment(Pos.CENTER_LEFT);
        return fila;
    }

    private static void fijar(DatePicker desde, DatePicker hasta, LocalDate inicio, LocalDate fin) {
        if (desde.getValue() != null && inicio.isAfter(desde.getValue())) {
            hasta.setValue(fin);
            desde.setValue(inicio);
        } else {
            desde.setValue(inicio);
            hasta.setValue(fin);
        }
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
