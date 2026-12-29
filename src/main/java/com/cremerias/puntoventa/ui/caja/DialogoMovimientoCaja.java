package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.PagoProveedor;
import com.cremerias.puntoventa.service.CajaService.TipoMovimiento;
import com.cremerias.puntoventa.service.admin.CreditoService.Cuenta;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.util.Dinero;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

/** Entrada o retiro de efectivo de la caja (pago a proveedor, morralla, retiro parcial...). */
final class DialogoMovimientoCaja {

    interface Resultado {
        void aceptar(TipoMovimiento tipo, long monto, String concepto);
    }

    /** Cien mil pesos: más que eso es un código escaneado por error, y descuadraba el corte. */
    private static final long ENTRADA_RARA = 10_000_000;

    private DialogoMovimientoCaja() {
    }

    /** @param cuenta lo que debe la tienda; nulo si quien está en la caja no lo puede ver */
    static void mostrar(Dialogos dialogos, long efectivoDisponible, boolean ciego, boolean pideAutorizacion,
                        java.util.List<String> proveedores, Cuenta cuenta,
                        Resultado alAceptar) {
        Dialogo d = new Dialogo("Entrada / retiro de efectivo",
                ciego ? "Queda anotado para tu corte." : "Efectivo en caja: " + Dinero.formatear(efectivoDisponible), "mdi2s-swap-horizontal",
                Dialogo.Tono.ACENTO);

        ToggleGroup tipo = new ToggleGroup();
        ToggleButton entrada = new ToggleButton("Entrada", new FontIcon("mdi2t-tray-arrow-down"));
        ToggleButton retiro = new ToggleButton("Retiro", new FontIcon("mdi2t-tray-arrow-up"));
        entrada.getStyleClass().addAll("left-pill", "tipo-movimiento");
        retiro.getStyleClass().addAll("right-pill", "tipo-movimiento");
        entrada.setToggleGroup(tipo);
        retiro.setToggleGroup(tipo);
        retiro.setSelected(true);
        entrada.setMaxWidth(Double.MAX_VALUE);
        retiro.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(entrada, Priority.ALWAYS);
        HBox.setHgrow(retiro, Priority.ALWAYS);
        tipo.selectedToggleProperty().addListener((o, antes, ahora) -> {
            if (ahora == null) {
                antes.setSelected(true);
            }
        });

        CampoDinero monto = new CampoDinero();
        monto.setPromptText("0.00");
        ComboBox<String> concepto = new ComboBox<>();
        concepto.setEditable(true);
        concepto.setMaxWidth(Double.MAX_VALUE);
        // Cada quien con lo suyo: al meter dinero no se ofrece «Pago a proveedor».
        java.util.List<String> deRetiro = java.util.List.of("Retiro parcial de efectivo",
                com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO, PagoProveedor.CONCEPTO,
                "Compra de insumos", "Cambio / morralla", "Gastos del local");
        java.util.List<String> deEntrada = java.util.List.of("Cambio / morralla");
        concepto.getItems().setAll(deRetiro);
        entrada.selectedProperty().addListener((o, x, esEntrada) -> {
            String escrito = concepto.getEditor().getText();
            boolean propio = escrito != null && !escrito.isBlank() && !deRetiro.contains(escrito);
            concepto.getItems().setAll(esEntrada ? deEntrada : deRetiro);
            if (!propio) {
                concepto.setValue(esEntrada ? deEntrada.getFirst() : null);
                concepto.getEditor().setText(esEntrada ? deEntrada.getFirst() : "");
            }
        });
        concepto.setPromptText("Concepto");
        concepto.setAccessibleText("Concepto");
        concepto.getStyleClass().add("campo-grande");

        // Al pagarle a un proveedor se dice a cuál: así la sede ve si el pago tiene su compra.
        ComboBox<String> proveedor = new ComboBox<>();
        proveedor.setEditable(true);
        proveedor.setMaxWidth(Double.MAX_VALUE);
        proveedor.getItems().addAll(proveedores);
        proveedor.setPromptText("Elige o escribe quién es");
        proveedor.setId("pago-proveedor");
        TextField numeroNota = new TextField();
        numeroNota.setPromptText("Ej. 4521 (opcional)");
        numeroNota.setId("pago-nota");
        VBox pago = new VBox(8, etiqueta("¿A quién le pagas?"), proveedor, etiqueta("Número de su nota o factura"), numeroNota);
        pago.visibleProperty().bind(retiro.selectedProperty().and(concepto.getEditor().textProperty()
                .isEqualTo(PagoProveedor.CONCEPTO)));
        pago.managedProperty().bind(pago.visibleProperty());

        Label alAlmacen = new Label((cuenta == null ? "" : textoDeCuenta(cuenta) + "\n")
                + "La sede confirma cuando lo reciba y entonces baja lo que debe la tienda.");
        alAlmacen.getStyleClass().add("texto-ayuda");
        alAlmacen.setWrapText(true);
        alAlmacen.visibleProperty().bind(retiro.selectedProperty().and(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> com.cremerias.puntoventa.model.PagoAlmacen.es(concepto.getEditor().getText()),
                concepto.getEditor().textProperty())));
        alAlmacen.managedProperty().bind(alAlmacen.visibleProperty());

        Label nota = new Label("Los retiros requieren autorización de un supervisor.");
        nota.getStyleClass().add("texto-ayuda");
        nota.visibleProperty().bind(retiro.selectedProperty().and(new javafx.beans.property.SimpleBooleanProperty(pideAutorizacion)));
        nota.managedProperty().bind(nota.visibleProperty());
        Label error = new Label();
        error.getStyleClass().add("texto-error");
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);
        concepto.getEditor().textProperty().addListener((o, x, y) -> error.setVisible(false));
        monto.textProperty().addListener((o, x, y) -> error.setVisible(false));

        d.setContenido(new HBox(entrada, retiro),
                new VBox(8, etiqueta("Monto"), monto),
                new VBox(8, etiqueta("Concepto"), concepto), pago, alAlmacen,
                nota, error);

        Runnable aceptar = () -> {
            String texto = concepto.getEditor().getText();
            long valor = monto.centavosOCero();
            if (valor <= 0) {
                error.setText("Escribe un monto mayor a cero.");
                error.setVisible(true);
                monto.requestFocus();
                return;
            }
            if (entrada.isSelected() && valor > ENTRADA_RARA) {
                error.setText("Es demasiado dinero para la caja: revisa lo que escribiste.");
                error.setVisible(true);
                monto.requestFocus();
                return;
            }
            // Quien cuenta la caja a ciegas no debe averiguar aquí cuánto hay probando montos: si no alcanza, se le dice
            // al registrarlo, ya con autorización y con su nombre.
            if (!ciego && retiro.isSelected() && valor > efectivoDisponible) {
                error.setText("Solo hay " + Dinero.formatear(efectivoDisponible) + " en efectivo en la caja.");
                error.setVisible(true);
                monto.requestFocus();
                return;
            }
            if (texto == null || texto.isBlank()) {
                error.setText("Escribe el concepto.");
                error.setVisible(true);
                concepto.requestFocus();
                return;
            }
            if (pago.isVisible()) {
                PagoProveedor datos = PagoProveedor.de(proveedor.getEditor().getText(), numeroNota.getText());
                if (datos.proveedor() == null) {
                    error.setText("Escribe a qué proveedor le pagas.");
                    error.setVisible(true);
                    proveedor.requestFocus();
                    return;
                }
                texto = datos.concepto();
            }
            d.cerrar();
            alAceptar.aceptar(retiro.isSelected() ? TipoMovimiento.RETIRO : TipoMovimiento.ENTRADA, valor, texto.strip());
        };
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        d.agregarBoton("Registrar", "mdi2c-check", aceptar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(aceptar);
        d.setFocoInicial(monto);
        dialogos.mostrar(d);
    }

    /** «La tienda debe $1,200.00. En camino: $300.00. Ya mandaste $500.00…»: solo lo que hay. */
    static String textoDeCuenta(Cuenta c) {
        StringBuilder t = new StringBuilder(c.saldo() > 0 ? "La tienda debe " + Dinero.formatear(c.saldo()) + "."
                : c.saldo() < 0 ? "La tienda tiene " + Dinero.formatear(-c.saldo()) + " a favor." : "La tienda no debe nada.");
        if (c.sinConfirmar() > 0) {
            t.append("\nYa mandaste ").append(Dinero.formatear(c.sinConfirmar())).append(" que la sede todavía no confirma.");
        }
        if (c.enCamino() > 0) {
            t.append("\nVienen en camino ").append(Dinero.formatear(c.enCamino())).append(": se deben hasta que los recibas.");
        }
        return t.toString();
    }

    private static Label etiqueta(String texto) {
        Label l = new Label(texto);
        l.getStyleClass().add("campo-etiqueta");
        return l;
    }
}
