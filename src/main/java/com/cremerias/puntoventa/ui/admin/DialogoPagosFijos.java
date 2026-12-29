package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Gasto;
import com.cremerias.puntoventa.service.admin.ReportesService.PagoPendiente;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.EnPalabras;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** Registra de una vez la renta, la luz y los demás gastos que se repiten cada mes; el monto se puede cambiar. */
final class DialogoPagosFijos {

    private record Fila(CheckBox marca, CampoDinero monto, Gasto gasto) {
    }

    private DialogoPagosFijos() {
    }

    static void abrir(AdminContexto a, List<PagoPendiente> pagos, YearMonth mes, Runnable alTerminar) {
        String nombreMes = EnPalabras.mes(mes.getYear(), mes.getMonthValue());
        boolean varias = pagos.stream().map(PagoPendiente::sucursal).distinct().count() > 1;
        Dialogo d = new Dialogo("Pagos que se repiten cada mes", "Se registran en " + nombreMes + (varias || pagos.isEmpty() ? "" : ", en " + pagos.getFirst().sucursal()) + ". Revisa el monto, por "
                + "ejemplo el de la luz, y quita la palomita de lo que no se ha pagado.", "mdi2c-calendar-sync-outline",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(620);
        VBox lista = new VBox(8);
        List<Fila> filas = new ArrayList<>();
        for (PagoPendiente p : pagos) {
            Gasto g = p.gasto();
            // Uno que no se registró el mes pasado se enseña, pero sin palomita: pudo dejar de pagarse.
            boolean salteado = g.fecha() != null && YearMonth.from(g.fecha().atZone(java.time.ZoneId.systemDefault()))
                    .isBefore(mes.minusMonths(1));
            String concepto = com.cremerias.puntoventa.service.admin.GastoService.conMes(g.concepto().strip(), mes);
            CheckBox marca = new CheckBox(concepto + " · " + (varias ? p.sucursal() : g.categoria().nombre())
                    + (salteado ? " · el mes pasado no se registró" : ""));
            marca.setSelected(!salteado);
            marca.setWrapText(true);
            marca.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(marca, Priority.ALWAYS);
            CampoDinero monto = new CampoDinero().normal();
            monto.setCentavos(g.montoCentavos());
            monto.setPrefWidth(150);
            monto.setMinWidth(150);
            monto.setAccessibleText("Monto de " + g.concepto());
            monto.disableProperty().bind(marca.selectedProperty().not());
            HBox fila = new HBox(12, marca, monto);
            fila.setAlignment(Pos.CENTER_LEFT);
            filas.add(new Fila(marca, monto, g));
            lista.getChildren().add(fila);
        }
        Runnable registrar = () -> {
            List<Fila> elegidas = filas.stream().filter(f -> f.marca().isSelected()).toList();
            if (elegidas.isEmpty()) {
                d.mostrarError("Marca al menos un pago, o pulsa «Cancelar».");
                return;
            }
            for (Fila f : elegidas) {
                if (f.monto().centavosOCero() <= 0) {
                    d.mostrarError("Escribe el monto de «" + f.gasto().concepto().strip() + "».");
                    f.monto().requestFocus();
                    return;
                }
            }
            List<Gasto> gastos = elegidas.stream().map(f -> new Gasto(null, null, f.gasto().sucursalId(), f.gasto().fecha(),
                    f.gasto().categoria(), f.gasto().tipo(), f.gasto().concepto(), f.monto().centavosOCero(),
                    f.gasto().nota(), null, null)).toList();
            d.enviar(() -> a.admin().gastos().repetirFijos(a.usuario(), gastos, mes), hechos -> {
                d.cerrar();
                a.avisos().exito(Texto.plural(hechos, "pago registrado", "pagos registrados") + " en " + nombreMes);
                alTerminar.run();
            });
        };
        if (pagos.size() > 8) {
            ScrollPane rollo = new ScrollPane(lista);
            rollo.setFitToWidth(true);
            rollo.setPrefViewportHeight(340);
            d.setContenido(rollo);
        } else {
            d.setContenido(lista);
        }
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Registrarlos", "mdi2c-check", registrar, "accent");
        d.setAlCancelar(d::cerrar);
        d.vigilarCambios(filas.stream().map(Fila::monto).toArray(javafx.scene.Node[]::new));
        a.dialogos().mostrar(d);
    }
}
