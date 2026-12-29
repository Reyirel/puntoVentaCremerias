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
        boolean[] otras = {false};
        String[] elegido = {null};
        LocalDate[] calculado = {LocalDate.now()};
        Node[] calendarios = {del, desde, al, hasta};
        Runnable pintar = () -> {
            String nombre = null;
            for (var e : periodos(LocalDate.now()).entrySet()) {
                // El día 1, «Hoy» y «Este mes» son las mismas fechas: se queda el que se tocó.
                if (e.getValue()[0].equals(desde.getValue()) && e.getValue()[1].equals(hasta.getValue())
                        && (nombre == null || e.getKey().equals(elegido[0]))) {
                    nombre = e.getKey();
                }
            }
            elegido[0] = nombre;
            calculado[0] = LocalDate.now();
            boolean verCalendarios = otras[0] || nombre == null;
            for (Node n : calendarios) {
                n.setVisible(verCalendarios);
                n.setManaged(verCalendarios);
            }
            boton.setText(nombre != null && !otras[0] ? nombre : "Otras fechas");
        };
        for (String periodo : periodos(LocalDate.now()).keySet()) {
            MenuItem item = new MenuItem(periodo);
            item.setOnAction(ev -> {
                otras[0] = false;
                LocalDate[] fechas = periodos(LocalDate.now()).get(periodo);
                fijar(desde, hasta, fechas[0], fechas[1]);
                elegido[0] = periodo;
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
        // Con la caja abierta de un día para otro, al volver a la pantalla «Hoy» es hoy, no ayer.
        fila.sceneProperty().addListener((o, antes, ahora) -> {
            String periodo = elegido[0];
            if (ahora != null && periodo != null && !otras[0] && !LocalDate.now().equals(calculado[0])) {
                LocalDate[] fechas = periodos(LocalDate.now()).get(periodo);
                fijar(desde, hasta, fechas[0], fechas[1]);
                elegido[0] = periodo;
                pintar.run();
            }
        });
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

    /** Se calculan al usarlos: con el sistema abierto desde ayer, «Hoy» seguía siendo ayer. */
    static Map<String, LocalDate[]> periodos(LocalDate hoy) {
        LocalDate inicioMesPasado = hoy.minusMonths(1).withDayOfMonth(1);
        Map<String, LocalDate[]> periodos = new LinkedHashMap<>();
        periodos.put("Hoy", new LocalDate[]{hoy, hoy});
        periodos.put("Ayer", new LocalDate[]{hoy.minusDays(1), hoy.minusDays(1)});
        periodos.put("Últimos 7 días", new LocalDate[]{hoy.minusDays(6), hoy});
        periodos.put("Este mes", new LocalDate[]{hoy.withDayOfMonth(1), hoy});
        periodos.put("Mes pasado", new LocalDate[]{inicioMesPasado, inicioMesPasado.with(TemporalAdjusters.lastDayOfMonth())});
        periodos.put("Últimos 30 días", new LocalDate[]{hoy.minusDays(29), hoy});
        return periodos;
    }
}
