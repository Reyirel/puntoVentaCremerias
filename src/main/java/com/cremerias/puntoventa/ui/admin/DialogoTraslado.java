package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.ToggleSwitch;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.ui.componentes.UnaSolaComputadora;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** A una tienda le sobra y a otra le falta: se manda directo, sin regresarlo antes al almacén. */
final class DialogoTraslado {

    private record Datos(List<Sucursal> tiendas, List<ProductoCatalogo> productos, Map<String, Long> deudas) {
    }

    private DialogoTraslado() {
    }

    /** Un envío ya llenado: solo falta revisarlo. */
    record Propuesta(String origenId, String destinoId, List<SurtidoService.CantidadSurtida> lineas, Boolean conDeuda) {

        Propuesta(String origenId, String destinoId, String productoId, BigDecimal cantidad) {
            this(origenId, destinoId, List.of(new SurtidoService.CantidadSurtida(productoId, cantidad)), null);
        }
    }

    /** Otra vez lo de un envío que ya se había hecho: de la misma tienda, con lo mismo y con la misma deuda. */
    static void repetir(AdminContexto a, String origenId, SurtidoService.Resumen anterior, Runnable alGuardar) {
        mostrar(a, new Propuesta(origenId, anterior.sucursalId(), a.admin().surtidos().cantidades(anterior.id()),
                anterior.formaPago() == SurtidoService.FormaPago.CREDITO), alGuardar);
    }

    static void mostrar(AdminContexto a, Runnable alGuardar) {
        mostrar(a, null, alGuardar);
    }

    static void mostrar(AdminContexto a, Propuesta propuesta, Runnable alGuardar) {
        Cargador.ejecutar(() -> {
            List<Sucursal> tiendas = a.admin().sucursales().activas();
            Map<String, Long> deudas = tiendas.stream().collect(Collectors.toMap(Sucursal::id,
                    s -> a.admin().credito().saldo(s.id())));
            return new Datos(tiendas, a.admin().productos().listar().stream().filter(ProductoCatalogo::activo).toList(), deudas);
        }, datos -> {
            if (datos.tiendas().size() < 2) {
                a.avisos().info("Hacen falta dos sucursales para mandar de una a otra.");
                return;
            }
            abrir(a, datos, propuesta, alGuardar);
        }, e -> a.avisos().error("No se pudo abrir el envío: " + AdminContexto.mensaje(e)));
    }

    private static void abrir(AdminContexto a, Datos datos, Propuesta propuesta, Runnable alGuardar) {
        Dialogo d = new Dialogo("Mandar de una tienda a otra",
                "Sale de una y entra a la otra. La que recibe lo confirma en «Recepción», como un surtido.",
                "mdi2s-swap-horizontal", Dialogo.Tono.ACENTO);
        d.setPrefWidth(680);
        String id = Ids.nuevo();
        ComboBox<Sucursal> origen = tiendas(datos.tiendas(), "¿De cuál sale?");
        origen.setId("traslado-origen");
        ComboBox<Sucursal> destino = tiendas(datos.tiendas(), "¿A cuál llega?");
        destino.setId("traslado-destino");
        Formulario.Campo campoOrigen = Formulario.campo("Sale de", origen);
        Formulario.Campo campoDestino = Formulario.campo("Llega a", destino);
        if (datos.tiendas().size() == 2) {
            // Con dos tiendas, elegir una ya dice cuál es la otra.
            origen.valueProperty().addListener((o, x, y) -> destino.setValue(otra(datos.tiendas(), y)));
            destino.valueProperty().addListener((o, x, y) -> origen.setValue(otra(datos.tiendas(), y)));
        }

        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(datos.productos());
        producto.setMaxWidth(Double.MAX_VALUE);
        producto.setId("traslado-producto");
        TextField cantidad = new TextField();
        cantidad.setId("traslado-cantidad");
        Campos.soloNumeros(cantidad, 0);
        cantidad.setPrefColumnCount(6);
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        cantidad.setPromptText("Cantidad");
        UnidadCaptura unidad = new UnidadCaptura(cantidad, null);
        Label hay = Ui.texto("", "campo-ayuda");
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        HBox fila = new HBox(8, cantidad, unidad, agregar, hay);
        fila.setAlignment(Pos.CENTER_LEFT);
        Label error = Ui.texto("", "campo-error");
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);

        Map<String, TrasladoService.Linea> lineas = new LinkedHashMap<>();
        VBox lista = new VBox(4);
        ToggleSwitch deuda = new ToggleSwitch("Pasar también lo que se debe");
        Runnable[] dibujar = new Runnable[1];
        dibujar[0] = () -> {
            lista.getChildren().clear();
            for (TrasladoService.Linea l : lineas.values()) {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setAccessibleText("Quitar " + l.producto().nombre());
                quitar.setOnAction(e -> {
                    lineas.remove(l.producto().id());
                    dibujar[0].run();
                });
                Button cambiar = Ui.boton(null, "mdi2p-pencil-outline", "flat", "boton-icono");
                cambiar.setAccessibleText("Cambiar la cantidad de " + l.producto().nombre());
                cambiar.setTooltip(new javafx.scene.control.Tooltip("Cambiar la cantidad"));
                cambiar.setOnAction(e -> {
                    lineas.remove(l.producto().id());
                    dibujar[0].run();
                    producto.setValue(l.producto());
                    cantidad.setText(Cantidades.aCaptura(l.producto().unidad(), l.cantidad()));
                    cantidad.requestFocus();
                    cantidad.selectAll();
                });
                Map<String, Long> precios = a.admin().traslados().precios(origen.getValue(), destino.getValue(), l.producto());
                Presentacion principal = l.producto().principal();
                Long precio = principal == null ? null : precios.get(principal.id());
                lista.getChildren().add(PanelDetalle.filaLista(l.producto().nombre(),
                        precio == null ? "Sin precio" : "Allá se vende a " + Dinero.formatear(precio),
                        Cantidades.formatear(l.producto().unidad(), l.cantidad()), new HBox(4, cambiar, quitar)));
            }
            if (lineas.isEmpty()) {
                lista.getChildren().add(Ui.texto("Agrega lo que se manda.", "campo-ayuda"));
            }
            // Cambiar de tienda con productos puestos cambiaría lo que hay y los precios.
            origen.setDisable(!lineas.isEmpty());
            destino.setDisable(!lineas.isEmpty());
        };
        dibujar[0].run();
        Runnable verExistencia = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            unidad.setUnidad(p == null ? null : p.unidad());
            hay.setText(p == null || origen.getValue() == null ? "" : "Hay " + Cantidades.formatear(p.unidad(),
                    a.admin().almacen().paraMandar(p.id(), origen.getValue().id())) + " en " + origen.getValue().nombre());
        };
        producto.valueProperty().addListener((o, x, y) -> verExistencia.run());
        origen.valueProperty().addListener((o, x, y) -> {
            campoOrigen.setError(null);
            verExistencia.run();
            deuda.setSelected(y != null && datos.deudas().getOrDefault(y.id(), 0L) > 0);
        });
        destino.valueProperty().addListener((o, x, y) -> campoDestino.setError(null));

        java.util.function.BooleanSupplier tiendasListas = () -> {
            campoOrigen.setError(origen.getValue() == null ? "Elige de dónde sale." : null);
            campoDestino.setError(destino.getValue() == null ? "Elige a dónde llega."
                    : destino.getValue().equals(origen.getValue()) ? "Elige otra tienda: es la misma." : null);
            return origen.getValue() != null && destino.getValue() != null && !destino.getValue().equals(origen.getValue());
        };
        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] otraVez = new Runnable[1];
        Runnable accionAgregar = () -> {
            if (!tiendasListas.getAsBoolean()) {
                return;
            }
            ProductoCatalogo p = SelectorProducto.valor(producto);
            BigDecimal c = p == null ? null : DialogoCompra.base(p, cantidad.getText()).orElse(null);
            String problema = p == null ? SelectorProducto.falta(producto) : c == null ? "Escribe la cantidad." : null;
            if (problema == null) {
                BigDecimal total = lineas.containsKey(p.id()) ? lineas.get(p.id()).cantidad().add(c) : c;
                BigDecimal existencia = a.admin().almacen().paraMandar(p.id(), origen.getValue().id());
                Map<String, Long> precios = a.admin().traslados().precios(origen.getValue(), destino.getValue(), p);
                if (total.compareTo(existencia) > 0) {
                    problema = "No alcanza: en " + origen.getValue().nombre() + " hay "
                            + Cantidades.formatear(p.unidad(), existencia) + " sin caducar.";
                } else if (p.presentaciones().stream().anyMatch(x -> x.activo() && !precios.containsKey(x.id()))) {
                    problema = p.nombre() + " no tiene precio en ninguna de las dos tiendas: mándalo con «Nuevo surtido».";
                } else {
                    lineas.put(p.id(), new TrasladoService.Linea(p, total));
                }
            }
            error.setText(problema == null ? "" : problema);
            error.setVisible(problema != null);
            if (problema != null) {
                return;
            }
            d.limpiarError();
            producto.getEditor().clear();
            producto.setValue(null);
            cantidad.clear();
            d.marcarCambios();
            dibujar[0].run();
            producto.requestFocus();
        };
        Runnable agregarRevisando = () -> {
            if (!peso.pregunta(SelectorProducto.valor(producto), cantidad.textProperty(), accionAgregar)) {
                accionAgregar.run();
            }
        };
        agregar.setOnAction(e -> agregarRevisando.run());
        cantidad.setOnAction(e -> agregarRevisando.run());

        d.setContenido(Formulario.fila(campoOrigen, campoDestino), Formulario.seccionSeparada("Qué se manda",
                        "Sale primero lo más antiguo.", new VBox(8, producto, fila), error, lista),
                new VBox(6, deuda, Ui.texto("A la que manda se le descuenta de su deuda y a la que recibe se le carga.",
                        "campo-ayuda")));
        Runnable guardar = () -> {
            if (!tiendasListas.getAsBoolean()) {
                return;
            }
            if (SelectorProducto.pendiente(producto)) {
                if (peso.pregunta(SelectorProducto.valor(producto), cantidad.textProperty(), otraVez[0])) {
                    return;
                }
                accionAgregar.run();
                if (SelectorProducto.pendiente(producto)) {
                    return; // ahí mismo dice qué falta
                }
            }
            if (lineas.isEmpty()) {
                d.mostrarError("Agrega al menos un producto.");
                return;
            }
            Sucursal de = origen.getValue();
            Sucursal hacia = destino.getValue();
            boolean conDeuda = deuda.isSelected();
            List<TrasladoService.Linea> enviadas = List.copyOf(lineas.values());
            // También atiende lo que esa tienda había pedido: el almacén se lo puede estar mandando en este momento.
            List<String> pedidos = a.admin().ordenes().pendientesDe(hacia.id(),
                    enviadas.stream().map(l -> l.producto().id()).toList());
            UnaSolaComputadora.revisar(a.ctx().sincronizador(), a.dialogos(), d, pedidos.stream().map(com.cremerias.puntoventa.sync.Apartados::pedido).toList(),
                    () -> a.admin().ordenes().sinSubir(pedidos), "Mandar", "a la tienda le llega dos veces lo que pidió",
                    () -> a.guardar(d, "Va en camino a " + hacia.nombre() + ": falta que lo confirmen al recibir",
                            () -> a.admin().traslados().enviar(id, de, hacia, enviadas, conDeuda, a.usuario()), alGuardar));
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        otraVez[0] = guardar;
        d.agregarBoton("Mandar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        SelectorProducto.alLeer(d, producto, cantidad);
        d.setFocoInicial(origen);
        if (propuesta != null) {
            datos.tiendas().stream().filter(s -> s.id().equals(propuesta.origenId())).findFirst().ifPresent(origen::setValue);
            datos.tiendas().stream().filter(s -> s.id().equals(propuesta.destinoId())).findFirst().ifPresent(destino::setValue);
            for (SurtidoService.CantidadSurtida x : propuesta.lineas()) {
                datos.productos().stream().filter(p -> p.id().equals(x.productoId())).findFirst().ifPresent(p -> {
                    producto.setValue(p);
                    cantidad.setText(Cantidades.aCaptura(p.unidad(), x.cantidad()));
                    accionAgregar.run();
                });
            }
            if (propuesta.conDeuda() != null) {
                deuda.setSelected(propuesta.conDeuda());
            }
        }
        d.vigilarCambios(origen, destino, deuda);
        a.dialogos().mostrar(d);
    }

    private static ComboBox<Sucursal> tiendas(List<Sucursal> tiendas, String ayuda) {
        ComboBox<Sucursal> combo = new ComboBox<>(FXCollections.observableArrayList(tiendas));
        combo.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(combo);
        combo.setMaxWidth(Double.MAX_VALUE);
        combo.setPromptText(ayuda);
        return combo;
    }

    private static Sucursal otra(List<Sucursal> dos, Sucursal una) {
        return una == null ? null : dos.get(dos.get(0).equals(una) ? 1 : 0);
    }
}
