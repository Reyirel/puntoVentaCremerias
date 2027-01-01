package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.DevolucionService;
import com.cremerias.puntoventa.ui.componentes.Avisos;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoTicket;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Devolución de un cliente sobre un ticket: qué regresa, en qué estado y cómo se le reembolsa. Lo
 * que vuelve en buen estado regresa al inventario; lo dañado o caducado no. Lo autoriza un
 * supervisor (si quien atiende es cajero) y se entrega un comprobante.
 */
final class DialogoDevolucion {


    /** Renglón del ticket con lo que se captura para devolver. */
    private static final class Renglon {
        final DevolucionService.RenglonDevolvible r;
        final TextField cantidad = new TextField();
        final ComboBox<DevolucionService.EstadoProducto> estado = new ComboBox<>(FXCollections.observableArrayList(
                DevolucionService.EstadoProducto.values()));
        final Label importe = new Label("—");
        private boolean estadoElegido;
        private boolean sugiriendo;

        Renglon(DevolucionService.RenglonDevolvible r) {
            this.r = r;
            estado.setConverter(new javafx.util.StringConverter<>() {
                @Override
                public String toString(DevolucionService.EstadoProducto e) {
                    return e == null ? "" : e.corto();
                }

                @Override
                public DevolucionService.EstadoProducto fromString(String s) {
                    return estado.getValue();
                }
            });
            estado.setValue(DevolucionService.EstadoProducto.VENDIBLE);
            estado.setMaxWidth(Double.MAX_VALUE);
            estado.valueProperty().addListener((o, a, b) -> estadoElegido |= !sugiriendo);
        }

        /** El estado que corresponde al motivo; si quien atiende ya eligió otro a mano, se respeta. */
        void sugerir(DevolucionService.EstadoProducto e) {
            if (!estadoElegido) {
                sugiriendo = true;
                estado.setValue(e);
                sugiriendo = false;
            }
        }

        /** Cantidad en las unidades del ticket (kilos o piezas de la presentación). */
        Optional<BigDecimal> capturada() {
            return Cantidades.desdeCaptura(r.unidad(), cantidad.getText()).filter(c -> c.signum() > 0);
        }

        /** Reembolso de este renglón como lo calcula el servicio (el último resto, exacto). */
        long reembolso() {
            Optional<BigDecimal> c = capturada();
            if (c.isEmpty() || c.get().compareTo(r.disponible()) > 0) {
                return 0;
            }
            return r.reembolso(c.get());
        }
    }

    private DialogoDevolucion() {
    }

    /** Lo que regresa se puede escanear: cada lectura suma una pieza, o el peso si es una etiqueta de la báscula. */
    private static void escanear(Dialogo d, List<Renglon> renglones, Optional<DevolucionService.Leido> leido) {
        List<Renglon> suyos = leido.isEmpty() ? List.of()
                : renglones.stream().filter(x -> x.r.productoId().equals(leido.get().productoId())).toList();
        if (suyos.isEmpty()) {
            d.mostrarError("Lo que escaneaste no viene en este ticket.");
            return;
        }
        BigDecimal suma = leido.get().kilos() == null ? BigDecimal.ONE : leido.get().kilos();
        Unidad unidad = leido.get().kilos() == null ? Unidad.PZA : Unidad.KG;
        List<Renglon> iguales = suyos.stream().filter(x -> x.r.unidad() == unidad
                && (unidad == Unidad.KG || x.r.basePorUnidad().compareTo(leido.get().factor()) == 0)).toList();
        if (iguales.isEmpty()) {
            Renglon x = suyos.stream().filter(y -> !y.cantidad.isDisabled()).findFirst().orElse(suyos.getFirst());
            x.cantidad.requestFocus();
            d.mostrarError("En el ticket viene como «" + x.r.descripcion() + "»: escribe cuánto regresa.");
            return;
        }
        for (Renglon x : iguales) {
            BigDecimal nueva = x.capturada().orElse(BigDecimal.ZERO).add(suma);
            if (nueva.compareTo(x.r.disponible()) <= 0) {
                x.cantidad.setText(Cantidades.aCaptura(x.r.unidad(), nueva));
                x.cantidad.requestFocus();
                x.cantidad.end();
                return;
            }
        }
        Renglon x = iguales.getFirst();
        x.cantidad.requestFocus();
        d.mostrarError(x.r.disponible().signum() <= 0 ? "De " + x.r.descripcion() + " ya se devolvió todo."
                : "De " + x.r.descripcion() + " solo se pueden devolver " + Cantidades.formatear(x.r.unidad(), x.r.disponible()) + ".");
    }

    /**
     * @param autorizar pide la autorización de un supervisor (o la da quien ya lo es) y continúa
     * @param alTerminar al registrar (para refrescar la caja); recibe el resultado
     */
    static void mostrar(Dialogos dialogos, Avisos avisos, DevolucionService servicio, DevolucionService.VentaDevolvible venta,
                        DevolucionService.Leido leido, Turno turno, Usuario usuario, String sucursal, BiConsumer<String, Consumer<Usuario>> autorizar,
                        java.util.function.BiConsumer<Dialogo, Runnable> unaSolaVez,
                        Consumer<DevolucionService.Resultado> alTerminar) {
        Dialogo d = new Dialogo("Devolución del ticket " + venta.folio(),
                com.cremerias.puntoventa.util.FechaEscrita.conHora(venta.fecha()) + " · Total " + Dinero.formatear(venta.totalCentavos())
                        + (venta.devueltoCentavos() > 0 ? " · Ya se devolvió " + Dinero.formatear(venta.devueltoCentavos()) : ""),
                "mdi2k-keyboard-return", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(860);
        String devolucionId = Ids.nuevo();

        List<Renglon> renglones = new ArrayList<>();
        GridPane grid = new GridPane(12, 8);
        grid.getStyleClass().add("grid-surtido");
        for (double ancho : new double[]{220, 110, 150, 170, 104}) {
            ColumnConstraints col = new ColumnConstraints();
            col.setPrefWidth(ancho);
            col.setMinWidth(Region.USE_PREF_SIZE);
            grid.getColumnConstraints().add(col);
        }
        grid.getColumnConstraints().getFirst().setHgrow(Priority.ALWAYS);
        String[] titulos = {"Producto", "Se puede", "Devuelve", "Estado", "Reembolso"};
        for (int i = 0; i < titulos.length; i++) {
            Label t = new Label(titulos[i]);
            t.getStyleClass().add("grid-surtido-encabezado");
            grid.add(t, i, 0);
        }
        Label total = new Label("$0.00");
        Runnable recalcular = () -> {
            long suma = 0;
            for (Renglon x : renglones) {
                long importe = x.reembolso();
                boolean deMas = x.capturada().filter(c -> c.compareTo(x.r.disponible()) > 0).isPresent();
                // Se dice al escribirlo: «$0.00» no explicaba nada.
                x.importe.setText(deMas ? "Máx. " + Cantidades.formatear(x.r.unidad(), x.r.disponible())
                        : x.capturada().isEmpty() ? "—" : Dinero.formatear(importe));
                x.cantidad.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("error"), deMas);
                suma += importe;
            }
            total.setText(Dinero.formatear(suma));
        };
        int fila = 1;
        for (DevolucionService.RenglonDevolvible r : venta.renglones()) {
            Renglon x = new Renglon(r);
            renglones.add(x);
            Label nombre = new Label(r.descripcion());
            nombre.getStyleClass().add("celda-principal");
            nombre.setWrapText(true);
            Label precio = new Label(Dinero.formatear(r.precioCentavos()) + (r.unidad() == Unidad.KG ? " / kg" : " c/u"));
            precio.getStyleClass().add("celda-secundaria");
            Label disponible = new Label(r.disponible().signum() > 0 ? Cantidades.formatear(r.unidad(), r.disponible())
                    : "Ya se devolvió");
            disponible.getStyleClass().add("celda-secundaria");
            Campos.soloNumeros(x.cantidad, 0);
            x.cantidad.setPrefColumnCount(5);
            x.cantidad.setAlignment(Pos.CENTER_RIGHT);
            x.cantidad.setPromptText("0");
            x.cantidad.getStyleClass().add("devolucion-cantidad");
            x.cantidad.setDisable(r.disponible().signum() <= 0);
            x.cantidad.setAccessibleText("Cantidad a devolver de " + r.descripcion());
            x.cantidad.setTooltip(new javafx.scene.control.Tooltip("Escanea lo que te regresan y se cuenta solo, o escribe cuánto."));
            x.cantidad.textProperty().addListener((o, a, b) -> {
                recalcular.run();
                d.limpiarError();
            });
            HBox cantidad = new HBox(6, x.cantidad, new UnidadCaptura(x.cantidad, r.unidad()));
            cantidad.setAlignment(Pos.CENTER_LEFT);
            x.estado.setAccessibleText("Cómo regresa " + r.descripcion());
            x.estado.setDisable(r.disponible().signum() <= 0);
            x.importe.getStyleClass().add("celda-principal");
            grid.addRow(fila++, new VBox(1, nombre, precio), disponible, cantidad, x.estado, x.importe);
        }
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        d.ajustarLista(scroll, grid, 370, 160, 260);
        scroll.getStyleClass().add("scroll-surtido");

        // Lo más común es que regrese todo lo que se llevó: un clic llena lo que falta por devolver.
        javafx.scene.control.Button todo = new javafx.scene.control.Button("Devolver todo lo del ticket",
                new org.kordamp.ikonli.javafx.FontIcon("mdi2s-select-all"));
        todo.getStyleClass().addAll("flat", "small");
        todo.setOnAction(e -> {
            for (Renglon x : renglones) {
                if (!x.cantidad.isDisabled()) {
                    x.cantidad.setText(Cantidades.aCaptura(x.r.unidad(), x.r.disponible()));
                }
            }
        });
        todo.setVisible(renglones.stream().filter(x -> !x.cantidad.isDisabled()).count() > 0);
        todo.setManaged(todo.isVisible());
        // Un ticket de una sola pieza no deja duda de qué regresa.
        if (renglones.size() == 1 && venta.renglones().getFirst().unidad() == Unidad.PZA
                && venta.renglones().getFirst().disponible().compareTo(java.math.BigDecimal.ONE) == 0) {
            todo.fire();
            todo.setVisible(false);
            todo.setManaged(false);
        }

        Segmentado<DevolucionService.Tipo> tipo = new Segmentado<DevolucionService.Tipo>()
                .opcion(DevolucionService.Tipo.DEVOLUCION, "Devolución", "mdi2c-cash-refund")
                .opcion(DevolucionService.Tipo.CAMBIO, "Cambio por otros productos", "mdi2s-swap-horizontal");
        Label ayudaTipo = new Label("Se le regresa su dinero al cliente.");
        ayudaTipo.getStyleClass().add("campo-ayuda");
        ayudaTipo.setWrapText(true);
        Segmentado<DevolucionService.Metodo> metodo = new Segmentado<>();
        for (DevolucionService.Metodo m : DevolucionService.Metodo.values()) {
            metodo.opcion(m, m.nombre());
        }
        // Se regresa como pagó: antes siempre proponía efectivo y descuadraba la caja si había sido con tarjeta.
        if (venta.pagoUnico() != null) {
            metodo.setValor(venta.pagoUnico());
        }
        metodo.valorProperty().addListener((o, a, b) -> d.limpiarError());
        tipo.valorProperty().addListener((o, a, b) -> {
            boolean cambio = b == DevolucionService.Tipo.CAMBIO;
            ayudaTipo.setText(cambio ? "Registra lo que regresa; luego cobra los productos nuevos como una venta normal y "
                    + "se ligará a este cambio. El reembolso se entrega como de costumbre." : "Se le regresa su dinero al cliente.");
        });
        TextField motivo = new TextField();
        motivo.setId("devolucion-motivo");
        motivo.setPromptText("Ej. Venía echado a perder");
        Formulario.Campo campoMotivo = Formulario.campo("Motivo", motivo);
        motivo.textProperty().addListener((o, a, b) -> campoMotivo.setError(null));
        // Motivos frecuentes: un clic en vez de escribirlo (se puede completar después). Ponen también el
        // estado: lo que venía echado a perder no debe regresar al inventario por no haberlo cambiado.
        Map<String, DevolucionService.EstadoProducto> frecuentes = new LinkedHashMap<>();
        frecuentes.put("Caducado", DevolucionService.EstadoProducto.CADUCADO);
        frecuentes.put("Venía echado a perder", DevolucionService.EstadoProducto.DANADO);
        frecuentes.put("Empaque dañado", DevolucionService.EstadoProducto.DANADO);
        frecuentes.put("No era lo que pidió", DevolucionService.EstadoProducto.VENDIBLE);
        frecuentes.put("Se cobró de más", DevolucionService.EstadoProducto.VENDIBLE);
        javafx.scene.layout.FlowPane motivos = new javafx.scene.layout.FlowPane(6, 6);
        frecuentes.forEach((m, estado) -> {
            javafx.scene.control.Button chip = new javafx.scene.control.Button(m);
            chip.getStyleClass().addAll("small", "chip-motivo");
            chip.setAccessibleText("Motivo: " + m);
            chip.setOnAction(e -> {
                motivo.setText(m);
                renglones.forEach(x -> x.sugerir(estado));
                motivo.requestFocus();
                motivo.end();
            });
            motivos.getChildren().add(chip);
        });
        // Lo que se le entrega al cliente se ve siempre, aunque la venta tenga muchos productos.
        VBox resumen = Formulario.resumen("Reembolso al cliente", total);
        d.setAntesDelPie(resumen);

        d.setContenido(scroll, todo, Formulario.campo("Tipo", new VBox(6, tipo, ayudaTipo)),
                Formulario.campo("Cómo se reembolsa", metodo), campoMotivo, motivos,
                etiqueta("Lo que regresa en buen estado vuelve al inventario; lo dañado o caducado no se vuelve a vender "
                        + "y queda como pérdida al costo."));

        Runnable registrar = () -> {
            List<DevolucionService.LineaDevolucion> lineas = new ArrayList<>();
            for (Renglon x : renglones) {
                Optional<BigDecimal> c = x.capturada();
                if (c.isPresent()) {
                    if (c.get().compareTo(x.r.disponible()) > 0) {
                        d.mostrarError("De " + x.r.descripcion() + " solo se pueden devolver "
                                + Cantidades.formatear(x.r.unidad(), x.r.disponible()) + ".");
                        x.cantidad.requestFocus();
                        return;
                    }
                    lineas.add(new DevolucionService.LineaDevolucion(x.r.ventaDetalleId(), c.get(), x.estado.getValue()));
                }
            }
            if (lineas.isEmpty()) {
                d.mostrarError("Escribe cuánto devuelve de al menos un producto.");
                return;
            }
            if (motivo.getText() == null || motivo.getText().isBlank()) {
                campoMotivo.setError("Escribe por qué devuelve.");
                motivo.requestFocus();
                return;
            }
            String textoMotivo = motivo.getText();
            DevolucionService.Tipo t = tipo.getValor();
            DevolucionService.Metodo m = metodo.getValor();
            // Antes de pedirle la clave al supervisor.
            String problema = venta.problema(m, renglones.stream().mapToLong(Renglon::reembolso).sum());
            if (problema != null) {
                d.mostrarError(problema);
                return;
            }
            autorizar.accept("devolución del ticket " + venta.folio(), autorizador -> unaSolaVez.accept(d, () -> d.enviar(
                    () -> servicio.registrar(devolucionId, venta.ventaId(), lineas, t, m, textoMotivo, turno, usuario, autorizador),
                    resultado -> {
                        d.cerrar();
                        avisos.exito("Devolución " + resultado.folio() + " registrada"
                                + (resultado.reembolsoCentavos() > 0 ? ". Entrega " + Dinero.formatear(resultado.reembolsoCentavos())
                                + " (" + resultado.metodo().nombre().toLowerCase() + ")." : "."));
                        alTerminar.accept(resultado);
                        DialogoTicket.mostrar(dialogos, avisos, "Comprobante " + resultado.folio(),
                                "Reembolso " + Dinero.formatear(resultado.reembolsoCentavos()),
                                TicketTexto.lineasDevolucion(resultado, sucursal), null);
                    })));
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.separarBotones();
        d.agregarBoton("Registrar devolución", "mdi2c-check", registrar, "accent");
        d.setAlCancelar(d::cerrar);
        // Enter: de una cantidad a la siguiente, de la última al motivo y del motivo a registrar
        // (que de todos modos pide la autorización del supervisor).
        d.setAlConfirmar(() -> {
            javafx.scene.Node foco = d.getScene() == null ? null : d.getScene().getFocusOwner();
            List<Renglon> activos = renglones.stream().filter(x -> !x.cantidad.isDisabled()).toList();
            for (int i = 0; i < activos.size(); i++) {
                if (foco == activos.get(i).cantidad) {
                    if (i + 1 < activos.size()) {
                        activos.get(i + 1).cantidad.requestFocus();
                    } else {
                        motivo.requestFocus();
                    }
                    return;
                }
            }
            if (foco == motivo) {
                registrar.run();
            }
        });
        d.setAlEscanear(codigo -> escanear(d, renglones, servicio.leer(codigo)));
        renglones.stream().filter(x -> !x.cantidad.isDisabled()).findFirst().ifPresent(x -> d.setFocoInicial(x.cantidad));
        if (leido != null && renglones.stream().allMatch(x -> x.capturada().isEmpty())) {
            escanear(d, renglones, Optional.of(leido));
            renglones.stream().filter(x -> x.capturada().isPresent()).findFirst().ifPresent(x -> d.setFocoInicial(x.cantidad));
        }
        d.vigilarCambios(motivo);
        renglones.forEach(x -> d.vigilarCambios(x.cantidad));
        dialogos.mostrar(d);
    }

    private static Label etiqueta(String texto) {
        Label l = new Label(texto);
        l.getStyleClass().add("campo-ayuda");
        l.setWrapText(true);
        return l;
    }
}
