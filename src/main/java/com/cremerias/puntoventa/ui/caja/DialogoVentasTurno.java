package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.VentaResumen;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.util.Busqueda;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.FechaEscrita;
import atlantafx.base.controls.CustomTextField;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;

import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Ventas del turno con opción de reimprimir, cancelar o registrar una devolución. */
final class DialogoVentasTurno {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private DialogoVentasTurno() {
    }

    /**
     * @param producto el nombre del producto de un código escaneado, o nulo
     * @return acción para refrescar el listado después de cancelar.
     */
    static Runnable mostrar(Dialogos dialogos, Supplier<List<VentaResumen>> cargar,
                            java.util.function.UnaryOperator<String> producto, Consumer<VentaResumen> verTicket,
                            Consumer<VentaResumen> cancelar, Consumer<VentaResumen> devolver) {
        Dialogo d = new Dialogo("Ventas del turno", "Enter o doble clic para ver el ticket", "mdi2h-history",
                Dialogo.Tono.INFO);
        d.setPrefWidth(940);

        // El cliente que no trae ticket dice qué llevó o cuánto pagó: con cientos de ventas, eso es lo que se busca.
        CustomTextField buscar = new CustomTextField();
        buscar.setLeft(new FontIcon("mdi2m-magnify"));
        buscar.setPromptText("Escanea o escribe lo que llevó, el total, la hora o el folio");
        buscar.setAccessibleText("Buscar por lo que llevó, el total, la hora o el folio");
        buscar.setId("ventas-buscar");
        buscar.getStyleClass().add("campo-grande");

        TableView<VentaResumen> tabla = new TableView<>();
        tabla.getStyleClass().addAll("tabla-ventas", "striped");
        tabla.setFixedCellSize(40); // sin esto, con la letra grande el renglón elegido salía aplastado
        d.ajustarAlto(tabla, 110, 160, 420); // con lugar para el buscador
        tabla.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tabla.setPlaceholder(new EstadoVacio("mdi2r-receipt-text-outline",
                "Aún no hay ventas en este turno.", "Aquí sale cada venta que cobres, con su ticket."));

        TableColumn<VentaResumen, String> folio = columna("Folio", v -> v.folio());
        folio.setPrefWidth(190);
        folio.setMinWidth(178); // el final es lo que distingue una venta de otra
        TableColumn<VentaResumen, String> hora = columna("Hora", v -> FechaEscrita.horaODia(v.fecha(), LocalDate.now()));
        hora.setPrefWidth(112);
        hora.setMinWidth(112); // un turno que pasó de la medianoche dice también el día
        TableColumn<VentaResumen, String> llevo = columna("Qué llevó", VentaResumen::productos);
        llevo.setPrefWidth(270);
        llevo.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean vacio) {
                super.updateItem(item, vacio);
                setText(vacio || item == null ? null : primeroLoBuscado(item, Busqueda.de(buscar.getText())));
                setTooltip(vacio || item == null || item.isEmpty() ? null : new Tooltip(item.replace(", ", "\n")));
            }
        });
        TableColumn<VentaResumen, String> metodo = columna("Pago", VentaResumen::metodos);
        metodo.setPrefWidth(145);
        metodo.setMinWidth(145); // «Transferencia» completa
        TableColumn<VentaResumen, String> total = columna("Total", v -> Dinero.formatear(v.totalCentavos()));
        total.setPrefWidth(110);
        total.getStyleClass().add("columna-derecha");
        TableColumn<VentaResumen, String> estado = columna("Estado", v -> v.cancelada() ? "Cancelada" : "Pagada");
        estado.setMinWidth(110); // «Cancelada» completa
        estado.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean vacio) {
                super.updateItem(item, vacio);
                if (vacio || item == null) {
                    setGraphic(null);
                    return;
                }
                Label chip = new Label(item);
                chip.getStyleClass().addAll("chip-estado-venta", "Cancelada".equals(item) ? "cancelada" : "pagada");
                setGraphic(chip);
            }
        });
        tabla.getColumns().addAll(List.of(folio, hora, llevo, metodo, total, estado));

        List<VentaResumen> todas = new ArrayList<>();
        Node vacia = tabla.getPlaceholder();
        Runnable filtrar = () -> {
            VentaResumen elegida = tabla.getSelectionModel().getSelectedItem();
            Busqueda b = Busqueda.de(buscar.getText());
            tabla.setPlaceholder(todas.isEmpty() ? vacia : EstadoVacio.sinResultados(
                    "Ninguna venta de este turno coincide. Si fue otro día, se busca con su folio en Devolución (F7).",
                    buscar::clear));
            tabla.setItems(FXCollections.observableArrayList(todas.stream().filter(v -> responde(v, b)).toList()));
            tabla.getItems().stream().filter(v -> elegida != null && v.id().equals(elegida.id())).findFirst()
                    .ifPresentOrElse(tabla.getSelectionModel()::select, tabla.getSelectionModel()::selectFirst);
        };
        Runnable refrescar = () -> {
            todas.clear();
            todas.addAll(cargar.get());
            filtrar.run();
        };
        refrescar.run();
        buscar.textProperty().addListener((o, x, y) -> filtrar.run());
        buscar.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            int paso = e.getCode() == KeyCode.DOWN ? 1 : e.getCode() == KeyCode.UP ? -1 : 0;
            if (paso != 0 && !tabla.getItems().isEmpty()) {
                int i = Math.clamp(tabla.getSelectionModel().getSelectedIndex() + paso, 0, tabla.getItems().size() - 1);
                tabla.getSelectionModel().select(i);
                tabla.scrollTo(Math.max(0, i - 2));
                e.consume();
            }
        });
        com.cremerias.puntoventa.ui.componentes.BarraHerramientas.alEscanear(buscar, codigo -> {
            String nombre = producto.apply(codigo);
            if (nombre == null) {
                return false;
            }
            buscar.setText(nombre); // las ventas dicen qué llevaron por su nombre
            buscar.end();
            return true; // el Enter del lector abría el primer ticket
        });
        tabla.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && tabla.getSelectionModel().getSelectedItem() != null) {
                verTicket.accept(tabla.getSelectionModel().getSelectedItem());
            }
        });
        d.setContenido(buscar, tabla);

        Button cancelarVenta = d.agregarBoton("Cancelar venta", "mdi2c-close-circle-outline",
                () -> cancelar.accept(tabla.getSelectionModel().getSelectedItem()), "danger", "flat");
        Button devolverVenta = d.agregarBoton("Devolución", "mdi2k-keyboard-return",
                () -> devolver.accept(tabla.getSelectionModel().getSelectedItem()), "flat");
        d.separarBotones();
        Button ver = d.agregarBoton("Ver ticket", "mdi2r-receipt-text-outline",
                () -> verTicket.accept(tabla.getSelectionModel().getSelectedItem()), "accent"); // lo mismo que hace Enter
        d.agregarBoton("Cerrar", null, d::cerrar, "flat");
        cancelarVenta.disableProperty().bind(tabla.getSelectionModel().selectedItemProperty().isNull()
                .or(javafx.beans.binding.Bindings.createBooleanBinding(() -> {
                    VentaResumen v = tabla.getSelectionModel().getSelectedItem();
                    return v != null && v.cancelada();
                }, tabla.getSelectionModel().selectedItemProperty())));
        devolverVenta.disableProperty().bind(cancelarVenta.disableProperty());
        ver.disableProperty().bind(tabla.getSelectionModel().selectedItemProperty().isNull());
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(() -> {
            if (tabla.getSelectionModel().getSelectedItem() != null) {
                verTicket.accept(tabla.getSelectionModel().getSelectedItem());
            }
        });
        d.setFocoInicial(buscar);
        dialogos.mostrar(d);
        return refrescar;
    }

    /** Lo que se busca va al principio: al final de la lista quedaba escondido en los puntos suspensivos. */
    static String primeroLoBuscado(String productos, Busqueda b) {
        if (b.vacia()) {
            return productos;
        }
        List<Busqueda> palabras = Stream.of(b.frase().split(" ")).filter(p -> p.length() > 2).map(Busqueda::de).toList();
        return Stream.of(productos.split(", "))
                .sorted(Comparator.comparing(p -> palabras.stream().noneMatch(x -> x.en(p))))
                .collect(Collectors.joining(", "));
    }

    /** «Bolillo leche», «90.75», «$1,250», «11:54» o el número del final del folio. */
    static boolean responde(VentaResumen v, Busqueda b) {
        return b.en(v.productos(), v.folio(), HORA.format(v.fecha().atZone(ZoneId.systemDefault())), v.metodos(),
                Dinero.formatear(v.totalCentavos()), Dinero.formatear(v.totalCentavos()).replace(",", ""),
                v.cancelada() ? "Cancelada" : "Pagada");
    }

    private static TableColumn<VentaResumen, String> columna(String titulo,
                                                             java.util.function.Function<VentaResumen, String> valor) {
        TableColumn<VentaResumen, String> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new SimpleStringProperty(valor.apply(f.getValue())));
        c.setSortable(false);
        return c;
    }
}
