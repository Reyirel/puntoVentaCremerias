package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.InventarioInicialService;
import com.cremerias.puntoventa.service.admin.InventarioInicialService.Linea;
import com.cremerias.puntoventa.service.admin.InventarioInicialService.Sugerencia;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.InicialExcelService;
import com.cremerias.puntoventa.ui.componentes.ArchivoListo;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.HojaExcel;
import com.cremerias.puntoventa.util.LectorExcel;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Cargar lo que el almacén o una tienda ya tenían antes de usar el sistema. Se puede guardar por partes. */
final class DialogoInventarioInicial {

    private record Datos(List<Sucursal> lugares, List<ProductoCatalogo> productos) {
    }

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.of("es", "MX"));

    private DialogoInventarioInicial() {
    }

    static void mostrar(AdminContexto a, Runnable alGuardar) {
        Cargador.ejecutar(() -> {
            List<Sucursal> lugares = new ArrayList<>();
            a.admin().sucursales().almacen().ifPresent(lugares::add);
            lugares.addAll(a.admin().sucursales().tiendas());
            return new Datos(lugares.stream().distinct().toList(),
                    a.admin().productos().listar().stream().filter(ProductoCatalogo::activo).toList());
        }, datos -> abrir(a, datos, alGuardar),
                e -> a.avisos().error("No se pudo abrir: " + AdminContexto.mensaje(e)));
    }

    private static void abrir(AdminContexto a, Datos datos, Runnable alGuardar) {
        Dialogo d = new Dialogo("Lo que ya tenía",
                "La mercancía que había antes de usar el sistema. No cuenta como compra ni se le debe a nadie.",
                "mdi2p-package-down", Dialogo.Tono.ACENTO);
        d.setPrefWidth(680);
        ComboBox<Sucursal> lugar = new ComboBox<>(FXCollections.observableArrayList(datos.lugares()));
        lugar.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(lugar);
        lugar.setMaxWidth(Double.MAX_VALUE);
        lugar.setPromptText("Elige el lugar");
        lugar.setId("inicial-lugar");
        Formulario.Campo campoLugar = Formulario.campo("¿Dónde está?", lugar);

        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(datos.productos());
        producto.setMaxWidth(Double.MAX_VALUE);
        producto.setId("inicial-producto");
        TextField cantidad = new TextField();
        cantidad.setId("inicial-cantidad");
        Campos.soloNumeros(cantidad, 0);
        cantidad.setPrefColumnCount(6);
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        UnidadCaptura unidad = new UnidadCaptura(cantidad, null);
        CampoDinero costo = new CampoDinero().normal();
        costo.setId("inicial-costo");
        costo.setPrefColumnCount(8);
        DatePicker caduca = new DatePicker();
        caduca.setEditable(false);
        caduca.setPromptText("Fecha");
        caduca.setPrefWidth(150);
        Formulario.Campo campoCosto = Formulario.campo("Lo que costó cada uno", costo);
        FlowPane precios = new FlowPane(12, 8);
        Map<Presentacion, CampoDinero> camposPrecio = new LinkedHashMap<>();
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        HBox fila = new HBox(12, Formulario.campo("Cuánto hay", Formulario.conUnidad(cantidad, unidad)), campoCosto,
                Formulario.opcional("Cuándo caduca", caduca));
        fila.setAlignment(Pos.BOTTOM_LEFT);
        // Lo que ya se cargó y nadie ha movido se corrige aquí mismo.
        InventarioInicialService.Cargado[] corrige = new InventarioInicialService.Cargado[1];
        Label yaCargado = Ui.texto("Ya lo habías cargado así. Cambia lo que está mal y guarda.", "campo-ayuda");
        Button noEsDeAqui = Ui.boton("No está aquí: quitarlo", "mdi2t-trash-can-outline", "flat");
        noEsDeAqui.setTooltip(new javafx.scene.control.Tooltip("Por si lo cargaste en otro lugar por error"));
        yaCargado.managedProperty().bind(yaCargado.visibleProperty());
        noEsDeAqui.managedProperty().bind(noEsDeAqui.visibleProperty());
        VBox capturar = new VBox(10, yaCargado, fila, precios, new HBox(8, agregar, noEsDeAqui));
        capturar.setVisible(false);
        capturar.managedProperty().bind(capturar.visibleProperty());
        Label error = Ui.texto("", "campo-error");
        error.setWrapText(true);
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);

        Map<String, Linea> lineas = new LinkedHashMap<>();
        VBox lista = new VBox(4);
        Runnable[] dibujar = new Runnable[1];
        dibujar[0] = () -> {
            lista.getChildren().clear();
            for (Linea l : lineas.values()) {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setAccessibleText("Quitar " + l.producto().nombre());
                quitar.setOnAction(e -> {
                    lineas.remove(l.producto().id());
                    dibujar[0].run();
                });
                lista.getChildren().add(PanelDetalle.filaLista(l.producto().nombre(), "Costó "
                                + Dinero.formatear(l.costoCentavos()) + Formatos.porUnidad(l.producto().unidad())
                                + (l.caduca() == null ? "" : " · Caduca " + FECHA.format(l.caduca()))
                                + (l.corrige() == null ? "" : " · Antes: " + Cantidades.formatear(l.producto().unidad(),
                                l.corrige().cantidad()) + " a " + Dinero.formatear(l.corrige().costoCentavos())),
                        Cantidades.formatear(l.producto().unidad(), l.cantidad()), quitar));
            }
            if (lineas.isEmpty()) {
                lista.getChildren().add(Ui.texto("Agrega lo que ya hay. Puedes guardar una parte y seguir después.",
                        "campo-ayuda"));
            }
            lugar.setDisable(!lineas.isEmpty());
        };
        dibujar[0].run();

        // Con la ganancia ya puesta, el precio sale solo al escribir el costo; lo que se escriba a mano se respeta.
        Map<CampoDinero, Long> calculados = new HashMap<>();
        Runnable sugerir = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            long costoAhora = costo.centavosOCero();
            if (p == null || camposPrecio.isEmpty()) {
                return;
            }
            Map<String, Long> salen = costoAhora <= 0 ? Map.of() : a.admin().precios().preciosPublicosSugeridos(p, costoAhora,
                    lugar.getValue().id(), LocalDate.now());
            camposPrecio.forEach((x, campo) -> {
                long puesto = campo.centavosOCero();
                if (puesto > 0 && !Long.valueOf(puesto).equals(calculados.get(campo))) {
                    return;
                }
                Long sale = salen.get(x.id());
                calculados.put(campo, sale);
                if (sale == null) {
                    campo.clear();
                } else {
                    campo.setCentavos(sale);
                }
            });
        };
        costo.textProperty().addListener((o, x, y) -> sugerir.run());

        String[] revisado = new String[1];
        Runnable preparar = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            precios.getChildren().clear();
            camposPrecio.clear();
            calculados.clear();
            cantidad.clear();
            costo.clear();
            caduca.setValue(null);
            revisado[0] = null;
            error.setVisible(false);
            if (p != null && lugar.getValue() == null) {
                campoLugar.setError("Elige dónde está la mercancía.");
            }
            Sugerencia s = p == null || lugar.getValue() == null ? null
                    : a.admin().inventarioInicial().sugerencia(lugar.getValue(), p.id());
            corrige[0] = s == null ? null : s.cargado();
            yaCargado.setVisible(corrige[0] != null);
            noEsDeAqui.setVisible(corrige[0] != null);
            if (s != null && s.yaTiene() && corrige[0] == null) {
                error.setText(InventarioInicialService.yaSeMovio(p, lugar.getValue()));
                error.setVisible(true);
            }
            capturar.setVisible(s != null && (!s.yaTiene() || corrige[0] != null));
            if (!capturar.isVisible()) {
                return;
            }
            unidad.setUnidad(p.unidad());
            campoCosto.etiqueta().setText(p.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? "Costó cada kilo" : "Costó cada pieza");
            if (corrige[0] != null) {
                cantidad.setText(Cantidades.aCaptura(p.unidad(), corrige[0].cantidad()));
                costo.setCentavos(corrige[0].costoCentavos());
                caduca.setValue(corrige[0].caduca());
            } else if (s.costoCentavos() > 0) {
                costo.setCentavos(s.costoCentavos());
            }
            if (!lugar.getValue().esAlmacen()) {
                // Si el precio salió solo de un costo mal puesto, también se arregla al corregir el costo.
                Map<String, Long> salian = corrige[0] == null ? Map.of() : a.admin().precios().preciosPublicosSugeridos(p,
                        corrige[0].costoCentavos(), lugar.getValue().id(), LocalDate.now());
                for (Presentacion x : p.presentaciones()) {
                    if (x.activo()) {
                        CampoDinero precio = new CampoDinero().normal();
                        precio.setPrefColumnCount(8);
                        Long antes = (corrige[0] == null ? s.precios() : corrige[0].precios()).get(x.id());
                        calculados.put(precio, salian.get(x.id()));
                        if (antes != null && antes > 0) {
                            precio.setCentavos(antes);
                        }
                        camposPrecio.put(x, precio);
                        precios.getChildren().add(Formulario.campo("Se vende a · " + x.nombreClaro(), precio));
                    }
                }
                sugerir.run();
            }
        };
        producto.valueProperty().addListener((o, x, y) -> preparar.run());
        lugar.valueProperty().addListener((o, x, y) -> {
            campoLugar.setError(null);
            preparar.run();
        });

        noEsDeAqui.setOnAction(e -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            Sucursal donde = lugar.getValue();
            InventarioInicialService.Cargado x = corrige[0];
            if (p == null || donde == null || x == null) {
                return;
            }
            com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(a.dialogos(), "¿Quitar " + p.nombre() + "?",
                    Cantidades.formatear(p.unidad(), x.cantidad()) + " dejan de estar en " + donde.nombre()
                            + ". Si están en otro lugar, cárgalos ahí.", "Quitarlo", true,
                    () -> a.enFondo(p.nombre() + " ya no está en " + donde.nombre(),
                            () -> a.admin().inventarioInicial().quitar(donde, p, x, a.usuario()), () -> {
                                lineas.remove(p.id());
                                dibujar[0].run();
                                producto.getEditor().clear();
                                producto.setValue(null);
                                alGuardar.run();
                            }));
        });

        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] otraVez = new Runnable[1];
        Runnable accionAgregar = () -> {
            if (lugar.getValue() == null) {
                campoLugar.setError("Elige dónde está la mercancía.");
                return;
            }
            ProductoCatalogo p = SelectorProducto.valor(producto);
            if (p != null && !capturar.isVisible()) {
                return; // ya tiene entradas: el aviso sigue a la vista
            }
            BigDecimal c = p == null ? null : DialogoCompra.base(p, cantidad.getText()).orElse(null);
            Map<String, Long> nuevos = new HashMap<>();
            camposPrecio.forEach((x, campo) -> nuevos.put(x.id(), campo.centavosOCero()));
            String problema = p == null ? SelectorProducto.falta(producto)
                    : lineas.containsKey(p.id()) ? p.nombre() + " ya está en la lista: quítalo para cambiarlo."
                    : c == null ? "Escribe cuánto hay."
                    : costo.centavosOCero() <= 0 ? "Escribe cuánto costó."
                    : nuevos.containsValue(0L) ? "Escribe a cuánto se vende."
                    : caduca.getValue() == null && a.admin().caducidades().obligatorios().contains(p.id())
                    ? "Falta cuándo caduca " + p.nombre() + "."
                    : corrige[0] != null && c.compareTo(corrige[0].cantidad()) == 0 && costo.centavosOCero() == corrige[0].costoCentavos()
                    && java.util.Objects.equals(caduca.getValue(), corrige[0].caduca())
                    && nuevos.entrySet().stream().allMatch(x -> x.getValue().equals(corrige[0].precios().get(x.getKey())))
                    ? "Todavía no has cambiado nada de " + p.nombre() + "."
                    : caduca.getValue() != null && caduca.getValue().isBefore(LocalDate.now()) ? "Esa fecha ya pasó. Revisa cuándo caduca."
                    : null;
            if (problema == null) {
                List<String> pierde = SurtidoService.bajoCosto(p, nuevos, costo.centavosOCero());
                String clave = costo.centavosOCero() + ":" + nuevos;
                if (!pierde.isEmpty() && !clave.equals(revisado[0])) {
                    revisado[0] = clave;
                    problema = "Así pierdes dinero: " + String.join(", ", pierde) + ". Si es correcto, pulsa «Agregar» otra vez.";
                }
            }
            error.setText(problema == null ? "" : problema);
            error.setVisible(problema != null);
            if (problema != null) {
                return;
            }
            lineas.put(p.id(), new Linea(p, c, costo.centavosOCero(), nuevos, caduca.getValue(), corrige[0]));
            d.limpiarError();
            producto.getEditor().clear();
            producto.setValue(null);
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
        costo.setOnAction(e -> agregarRevisando.run());

        VBox deExcel = new VBox(6);
        deExcel.managedProperty().bind(Bindings.isNotEmpty(deExcel.getChildren()));
        Button bajar = Ui.boton("Bajar la lista", "mdi2d-download-outline");
        bajar.setOnAction(e -> {
            if (lugar.getValue() == null) {
                campoLugar.setError("Elige dónde está la mercancía.");
            } else {
                bajar(a, d, lugar.getValue());
            }
        });
        Button subir = Ui.boton("Subir mi archivo", "mdi2f-folder-open-outline");
        subir.setId("inicial-subir");
        subir.setOnAction(e -> {
            if (lugar.getValue() == null) {
                campoLugar.setError("Elige dónde está la mercancía.");
                return;
            }
            Sucursal donde = lugar.getValue();
            DialogoSubirProductos.elegirArchivo(d, archivo -> leer(a, d, donde, archivo, r -> {
                if (!donde.equals(lugar.getValue())) {
                    return; // cambió de lugar mientras se leía
                }
                r.lineas().forEach(l -> lineas.put(l.producto().id(), l));
                if (!r.lineas().isEmpty()) {
                    d.marcarCambios();
                }
                dibujar[0].run();
                deExcel.getChildren().setAll(resultado(r));
            }));
        });
        HBox excel = new HBox(8, bajar, subir);
        Label ayudaExcel = Ui.texto("Baja la lista de ese lugar, escribe cuánto hay y lo que costó, y súbela. El precio puede "
                + "ir vacío: sale de tu ganancia. Lo que dejes sin cantidad no se carga.", "campo-ayuda");
        ayudaExcel.setWrapText(true);
        d.setContenido(campoLugar, Formulario.seccionSeparada("Qué hay", null, new VBox(10, producto, capturar), error),
                Formulario.seccionSeparada("¿Son muchos? Con Excel", null, ayudaExcel, excel, deExcel), lista);
        Runnable guardar = () -> {
            if (SelectorProducto.pendiente(producto) || lugar.getValue() == null) {
                if (peso.pregunta(SelectorProducto.valor(producto), cantidad.textProperty(), otraVez[0])) {
                    return;
                }
                accionAgregar.run();
                if (SelectorProducto.pendiente(producto) || lugar.getValue() == null) {
                    return; // ahí mismo dice qué falta
                }
            }
            if (lineas.isEmpty()) {
                d.mostrarError("Agrega al menos un producto.");
                return;
            }
            Sucursal donde = lugar.getValue();
            List<Linea> todas = List.copyOf(lineas.values());
            a.guardar(d, Texto.plural(todas.size(), "producto cargado", "productos cargados") + " en " + donde.nombre(),
                    () -> a.admin().inventarioInicial().registrar(donde, todas, a.usuario()), alGuardar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        otraVez[0] = guardar;
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        SelectorProducto.alLeer(d, producto, cantidad);
        d.setFocoInicial(lugar);
        a.dialogos().mostrar(d);
    }

    private static void bajar(AdminContexto a, Dialogo d, Sucursal lugar) {
        d.mostrarError(null);
        Cargador.ejecutar(() -> {
            List<List<String>> filas = a.admin().inicialExcel().lista(lugar, a.usuario());
            if (filas.size() == 1) {
                throw new IllegalArgumentException("No falta nada: todos tus productos ya tienen entradas en " + lugar.nombre() + ".");
            }
            Path archivo = ArchivoListo.nuevo("Lo que ya tenía " + lugar.nombre(), "xlsx");
            HojaExcel.escribir(archivo, "Lo que ya tenía", filas, InicialExcelService.COLUMNAS_DE_TEXTO,
                    InicialExcelService.PARA_LLENAR);
            return archivo;
        }, archivo -> ArchivoListo.mostrar(a.dialogos(), archivo, "Escribe cuánto hay de cada uno, guárdala y súbela."),
                e -> d.mostrarError(e instanceof IllegalArgumentException ? e.getMessage()
                        : "No se pudo guardar la lista. Revisa que haya espacio en la computadora."));
    }

    private static void leer(AdminContexto a, Dialogo d, Sucursal lugar, Path archivo,
                             Consumer<InicialExcelService.Revision> alLeer) {
        d.mostrarError(null);
        Cargador.ejecutar(() -> a.admin().inicialExcel().revisar(lugar, LectorExcel.leer(archivo), a.usuario()), alLeer,
                e -> d.mostrarError(e instanceof IllegalArgumentException ? e.getMessage()
                        : "No se pudo abrir ese archivo. Si lo tienes abierto en Excel, ciérralo e intenta otra vez."));
    }

    private static List<Node> resultado(InicialExcelService.Revision r) {
        int n = r.lineas().size();
        List<Node> nodos = new ArrayList<>();
        nodos.add(Formulario.nota(n > 0 ? "mdi2c-check-circle-outline" : "mdi2i-information-outline",
                (n > 0 ? Texto.plural(n, "producto listo", "productos listos") + " en la lista de abajo. Falta «Guardar»."
                        : "No hay nada nuevo que cargar en ese archivo.")
                        + (r.yaEstaban() == 0 ? "" : " " + Texto.plural(r.yaEstaban(), "ya estaba cargado", "ya estaban cargados")
                        + " y no se toca" + (r.yaEstaban() == 1 ? "." : "n.")), n > 0 ? "exito" : "info"));
        if (!r.raros().isEmpty()) {
            nodos.add(DialogoSubirProductos.conBarra("Revisa antes de guardar: " + Texto.plural(r.raros().size(), "producto",
                    "productos"), r.raros()));
        }
        if (!r.problemas().isEmpty()) {
            nodos.add(DialogoSubirProductos.problemas(r.problemas(), "por corregir. Esos no se cargan."));
        }
        return nodos;
    }
}
