package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.PagoProveedor;
import com.cremerias.puntoventa.service.CajaService.TipoMovimiento;
import com.cremerias.puntoventa.service.admin.CreditoService.Cuenta;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Formulario;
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
        /**
         * @param cerrar   se llama cuando ya quedó anotado: si no se autoriza, lo escrito sigue ahí
         * @param corregir se llama si no se pudo anotar: regresa al monto, ya marcado para escribir otro encima
         */
        void aceptar(TipoMovimiento tipo, long monto, String concepto, Runnable cerrar, Runnable corregir);
    }

    /** Cien mil pesos: más que eso es un código escaneado por error, y descuadraba el corte. */
    private static final long ENTRADA_RARA = 10_000_000;

    private DialogoMovimientoCaja() {
    }

    /** @param cuenta lo que debe la tienda; nulo si quien está en la caja no lo puede ver */
    static void mostrar(Dialogos dialogos, long efectivoDisponible, boolean ciego, boolean pideAutorizacion,
                        java.util.List<String> proveedores, Cuenta cuenta,
                        Resultado alAceptar) {
        Dialogo d = new Dialogo("Meter o sacar efectivo",
                ciego ? "Queda anotado para tu corte." : "Efectivo en caja: " + Dinero.formatear(efectivoDisponible), "mdi2s-swap-horizontal",
                Dialogo.Tono.ACENTO);

        ToggleGroup tipo = new ToggleGroup();
        ToggleButton entrada = new ToggleButton("Meter", new FontIcon("mdi2t-tray-arrow-down"));
        ToggleButton retiro = new ToggleButton("Sacar", new FontIcon("mdi2t-tray-arrow-up"));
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
            monto.requestFocus();
        });
        concepto.setPromptText("Elige o escribe para qué");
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
        Formulario.Campo campoProveedor = Formulario.campo("¿A quién le pagas?", proveedor);
        VBox pago = new VBox(8, campoProveedor, Formulario.campo("Número de su nota o factura", numeroNota));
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

        Label nota = new Label("Para sacar dinero, un supervisor pone su usuario y contraseña.");
        nota.getStyleClass().add("texto-ayuda");
        nota.visibleProperty().bind(retiro.selectedProperty().and(new javafx.beans.property.SimpleBooleanProperty(pideAutorizacion)));
        nota.managedProperty().bind(nota.visibleProperty());
        Formulario.Campo campoMonto = Formulario.campo("Monto", monto);
        Formulario.Campo campoConcepto = Formulario.campo("¿Para qué?", concepto);
        concepto.getEditor().textProperty().addListener((o, x, y) -> campoConcepto.setError(null));
        monto.textProperty().addListener((o, x, y) -> campoMonto.setError(null));
        proveedor.getEditor().textProperty().addListener((o, x, y) -> campoProveedor.setError(null));

        d.setContenido(new HBox(entrada, retiro),
                campoMonto,
                campoConcepto, pago, alAlmacen,
                nota);

        Runnable aceptar = () -> {
            String texto = concepto.getEditor().getText();
            long valor = monto.centavosOCero();
            if (valor <= 0) {
                campoMonto.setError("Escribe un monto mayor a cero.");
                monto.requestFocus();
                return;
            }
            if (entrada.isSelected() && valor > ENTRADA_RARA) {
                campoMonto.setError("Es demasiado dinero para la caja: revisa lo que escribiste.");
                monto.requestFocus();
                return;
            }
            // Quien cuenta la caja a ciegas no debe averiguar aquí cuánto hay probando montos: si no alcanza, se le dice
            // al registrarlo, ya con autorización y con su nombre.
            if (!ciego && retiro.isSelected() && valor > efectivoDisponible) {
                campoMonto.setError("Solo hay " + Dinero.formatear(efectivoDisponible) + " en efectivo en la caja.");
                monto.requestFocus();
                return;
            }
            if (texto == null || texto.isBlank()) {
                campoConcepto.setError("Escribe para qué es.");
                concepto.requestFocus();
                return;
            }
            if (pago.isVisible()) {
                PagoProveedor datos = PagoProveedor.de(proveedor.getEditor().getText(), numeroNota.getText());
                if (datos.proveedor() == null) {
                    campoProveedor.setError("Escribe a qué proveedor le pagas.");
                    proveedor.requestFocus();
                    return;
                }
                texto = datos.concepto();
            }
            alAceptar.aceptar(retiro.isSelected() ? TipoMovimiento.RETIRO : TipoMovimiento.ENTRADA, valor, texto.strip(), d::cerrar,
                    // Después, porque la ventana de la autorización apenas se está quitando.
                    () -> javafx.application.Platform.runLater(() -> {
                        monto.requestFocus();
                        monto.selectAll();
                    }));
        };
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        d.agregarBoton("Registrar", "mdi2c-check", aceptar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(() -> {
            // Enter en el monto pasa a «¿Para qué?» con la lista abierta; antes salía un error sin haber hecho nada mal.
            String para = concepto.getEditor().getText();
            if (monto.isFocused() && monto.centavosOCero() > 0 && (para == null || para.isBlank())) {
                concepto.requestFocus();
                concepto.show();
                return;
            }
            aceptar.run();
        });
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
}
