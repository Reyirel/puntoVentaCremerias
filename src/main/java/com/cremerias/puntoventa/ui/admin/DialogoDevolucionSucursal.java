package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.ToggleSwitch;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.DevolucionService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Ids;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Una sucursal regresa mercancía: lo vendible vuelve al almacén y se le acredita su precio interno. */
final class DialogoDevolucionSucursal {

    private record Datos(List<Sucursal> sucursales, List<ProductoCatalogo> productos) {
    }

    private DialogoDevolucionSucursal() {
    }

    /** Lo que ya se sabe al abrirla desde otra pantalla: solo falta revisarlo. */
    record Propuesta(String sucursalId, ProductoCatalogo producto, BigDecimal cantidad, String motivo) {
    }

    static void mostrar(AdminContexto a, Runnable alGuardar) {
        mostrar(a, null, alGuardar);
    }

    static void mostrar(AdminContexto a, Propuesta propuesta, Runnable alGuardar) {
        Cargador.ejecutar(() -> new Datos(a.admin().sucursales().activas(),
                a.admin().productos().conMercanciaOActivos()), datos -> {
            if (datos.sucursales().isEmpty()) {
                a.avisos().conAccion("Todavía no hay sucursales.", "Nueva sucursal",
                        () -> a.irA().accept("sucursales#nueva"));
                return;
            }
            abrir(a, datos, propuesta, alGuardar);
        }, e -> a.avisos().error("No se pudo abrir la devolución: " + AdminContexto.mensaje(e)));
    }

    private static void abrir(AdminContexto a, Datos datos, Propuesta propuesta, Runnable alGuardar) {
        Dialogo d = new Dialogo("Devolución de una sucursal",
                "Lo vendible regresa al almacén; lo dañado o caducado solo sale de la sucursal.", "mdi2k-keyboard-return",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(680);
        String devolucionId = Ids.nuevo();
        ComboBox<Sucursal> origen = new ComboBox<>(FXCollections.observableArrayList(datos.sucursales()));
        origen.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(origen);
        origen.setMaxWidth(Double.MAX_VALUE);
        origen.setPromptText("Elige la sucursal");
        if (datos.sucursales().size() == 1) {
            origen.setValue(datos.sucursales().getFirst()); // no hay otra que elegir
        }
        Formulario.Campo campoOrigen = Formulario.campo("Sucursal que devuelve", origen);
        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(datos.productos());
        producto.setMaxWidth(Double.MAX_VALUE);
        TextField cantidad = new TextField();
        Campos.soloNumeros(cantidad, 0);
        cantidad.setPrefColumnCount(6);
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        cantidad.setPromptText("Cantidad");
        UnidadCaptura unidad = new UnidadCaptura(cantidad, null);
        Label hay = Ui.texto("", "campo-ayuda");
        ComboBox<DevolucionService.EstadoProducto> estado = new ComboBox<>(FXCollections.observableArrayList(
                DevolucionService.EstadoProducto.values()));
        estado.setConverter(Combos.de(DevolucionService.EstadoProducto::corto));
        estado.setValue(DevolucionService.EstadoProducto.VENDIBLE);
        estado.setPrefWidth(150);
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        HBox detalleCaptura = new HBox(8, cantidad, unidad, estado, agregar, hay);
        detalleCaptura.setAlignment(Pos.CENTER_LEFT);
        VBox captura = new VBox(8, producto, detalleCaptura);
        Label error = Ui.texto("", "campo-error");
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);

        List<DevolucionSucursalService.Linea> lineas = new ArrayList<>();
        VBox lista = new VBox(4);
        Runnable[] dibujar = new Runnable[1];
        dibujar[0] = () -> {
            lista.getChildren().clear();
            for (DevolucionSucursalService.Linea l : lineas) {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setAccessibleText("Quitar " + l.producto().nombre());
                quitar.setOnAction(e -> {
                    lineas.remove(l);
                    dibujar[0].run();
                });
                lista.getChildren().add(PanelDetalle.filaLista(l.producto().nombre(), l.estado().nombre(),
                        Cantidades.formatear(l.producto().unidad(), l.cantidad()), quitar));
            }
            if (lineas.isEmpty()) {
                lista.getChildren().add(Ui.texto("Agrega lo que regresa la sucursal.", "campo-ayuda"));
            }
            // Cambiar de sucursal con productos puestos cambiaría lo que hay.
            origen.setDisable(!lineas.isEmpty() && origen.getValue() != null);
        };
        if (propuesta != null) {
            datos.sucursales().stream().filter(s -> s.id().equals(propuesta.sucursalId())).findFirst().ifPresent(origen::setValue);
            if (propuesta.producto() != null) {
                lineas.add(new DevolucionSucursalService.Linea(propuesta.producto(), propuesta.cantidad(),
                        DevolucionService.EstadoProducto.VENDIBLE));
            }
        }
        dibujar[0].run();
        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] otraVez = new Runnable[1];
        java.util.function.Function<ProductoCatalogo, BigDecimal> queda = p -> {
            boolean bueno = estado.getValue() == DevolucionService.EstadoProducto.VENDIBLE;
            BigDecimal tiene = bueno ? a.admin().almacen().paraMandar(p.id(), origen.getValue().id())
                    : a.admin().almacen().existencia(p.id(), origen.getValue().id());
            return lineas.stream().filter(l -> l.producto().id().equals(p.id()) && (!bueno || l.estado() == estado.getValue()))
                    .map(DevolucionSucursalService.Linea::cantidad).reduce(tiene, BigDecimal::subtract).max(BigDecimal.ZERO);
        };
        Runnable verExistencia = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            unidad.setUnidad(p == null ? null : p.unidad());
            hay.setText(p == null || origen.getValue() == null ? "" : "Hay " + Cantidades.formatear(p.unidad(), queda.apply(p)));
        };
        producto.valueProperty().addListener((o, x, y) -> verExistencia.run());
        origen.valueProperty().addListener((o, x, y) -> verExistencia.run());
        estado.valueProperty().addListener((o, x, y) -> verExistencia.run());
        Runnable accionAgregar = () -> {
            if (origen.getValue() == null) {
                campoOrigen.setError("Elige la sucursal.");
                return;
            }
            ProductoCatalogo p = SelectorProducto.valor(producto);
            BigDecimal c = p == null ? null : DialogoCompra.base(p, cantidad.getText()).orElse(null);
            BigDecimal puede = p == null || c == null ? null : queda.apply(p);
            if (puede == null || c.compareTo(puede) > 0) {
                error.setText(p == null ? SelectorProducto.falta(producto) : c == null ? "Escribe la cantidad."
                        : "No alcanza: en " + origen.getValue().nombre() + " hay " + Cantidades.formatear(p.unidad(), puede)
                        + (estado.getValue() == DevolucionService.EstadoProducto.VENDIBLE ? " en buen estado." : "."));
                error.setVisible(true);
                return;
            }
            error.setVisible(false);
            d.limpiarError();
            lineas.add(new DevolucionSucursalService.Linea(p, c, estado.getValue()));
            producto.getEditor().clear();
            producto.setValue(null);
            cantidad.clear();
            d.marcarCambios();
            dibujar[0].run();
        };
        Runnable agregarRevisando = () -> {
            if (!peso.pregunta(SelectorProducto.valor(producto), cantidad.textProperty(), accionAgregar)) {
                accionAgregar.run();
            }
        };
        agregar.setOnAction(e -> agregarRevisando.run());
        cantidad.setOnAction(e -> agregarRevisando.run());

        TextField motivo = new TextField();
        motivo.setPromptText("Ej. No se vendió, cerca de caducar");
        if (propuesta != null && propuesta.motivo() != null) {
            motivo.setText(propuesta.motivo());
        }
        Formulario.Campo campoMotivo = Formulario.campo("Motivo", motivo);
        motivo.textProperty().addListener((o, x, y) -> campoMotivo.setError(null));
        // Lo de siempre, con un clic en vez de escribirlo.
        javafx.scene.layout.FlowPane motivos = new javafx.scene.layout.FlowPane(6, 6);
        for (String m : new String[]{"No se vendió", "Cerca de caducar", "Se mandó de más", "Llegó equivocado"}) {
            javafx.scene.control.Button chip = new javafx.scene.control.Button(m);
            chip.getStyleClass().addAll("small", "chip-motivo");
            chip.setAccessibleText("Motivo: " + m);
            chip.setOnAction(e -> motivo.setText(m));
            motivos.getChildren().add(chip);
        }
        ToggleSwitch acreditar = new ToggleSwitch("Descontarle a la sucursal lo que devuelve");
        acreditar.setSelected(true);
        d.setContenido(campoOrigen, Formulario.seccionSeparada("Qué regresa", "Sale primero lo más antiguo de la sucursal.",
                        captura, error, lista), campoMotivo, motivos,
                new VBox(6, acreditar, Ui.texto("Su deuda baja lo que se le cobró por esa mercancía. Si ya la había pagado, le "
                        + "queda a favor para su próximo surtido. Lo que ya tenía al empezar y lo que apareció de más "
                        + "en un conteo nunca se le cobró: no se descuenta.", "campo-ayuda")));
        Runnable guardar = () -> {
            boolean valido = true;
            if (origen.getValue() == null) {
                campoOrigen.setError("Elige la sucursal.");
                valido = false;
            }
            if (motivo.getText() == null || motivo.getText().isBlank()) {
                campoMotivo.setError("Escribe por qué se devuelve.");
                valido = false;
            }
            // Lo que ya se eligió sin pulsar «Agregar» también va: antes se perdía sin avisar.
            if (valido && SelectorProducto.pendiente(producto)) {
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
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            Sucursal s = origen.getValue();
            String m = motivo.getText();
            boolean conNota = acreditar.isSelected();
            List<DevolucionSucursalService.Linea> registradas = List.copyOf(lineas);
            a.guardar(d, "Devolución de " + s.nombre() + " registrada", () -> a.admin().devolucionesSucursal().registrar(
                    devolucionId, s, registradas, m, conNota, a.usuario()), alGuardar);
        };
        origen.valueProperty().addListener((o, x, y) -> campoOrigen.setError(null));
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        otraVez[0] = guardar;
        d.agregarBoton("Registrar devolución", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        SelectorProducto.alLeer(d, producto, cantidad);
        d.setFocoInicial(origen.getValue() == null ? origen : producto);
        d.vigilarCambios(origen, motivo, acreditar);
        a.dialogos().mostrar(d);
    }
}
