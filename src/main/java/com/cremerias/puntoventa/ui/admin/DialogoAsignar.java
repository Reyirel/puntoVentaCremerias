package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.theme.Styles;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.IconoCategoria;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * «Agregar productos a una tienda»: qué va a vender una sucursal, con su mínimo y su máximo de una vez. Se marcan
 * del catálogo o se copian los de otra sucursal. Al guardar, lo que tiene máximo se pide solo.
 */
final class DialogoAsignar {

    private static final String TODAS = "Todas las categorías";

    /** Producto que se puede marcar, con lo que se le va escribiendo. */
    private static final class Renglon {
        final ProductoCatalogo producto;
        final BigDecimal enAlmacen;
        final BooleanProperty marcado = new SimpleBooleanProperty();
        final StringProperty minimo = new SimpleStringProperty("");
        final StringProperty maximo = new SimpleStringProperty("");

        /** Tal como vinieron de otra sucursal: ahí ya estaban bien, no se preguntan. */
        String minimoCopiado;
        String maximoCopiado;

        Renglon(LimitesService.PorAsignar p) {
            this.producto = p.producto();
            this.enAlmacen = p.enAlmacen();
        }

        Unidad unidad() {
            return producto.unidad();
        }

        BigDecimal minimo() {
            return valor(minimo);
        }

        BigDecimal maximo() {
            return valor(maximo);
        }

        private BigDecimal valor(StringProperty p) {
            return Cantidades.desdeCapturaKilos(unidad(), p.get()).orElse(BigDecimal.ZERO);
        }

        boolean alReves() {
            return maximo().compareTo(minimo()) < 0;
        }
    }

    private final AdminContexto a;
    private final com.cremerias.puntoventa.ui.componentes.KilosOGramos peso;
    private final Runnable alTerminar;
    private final Dialogo d;
    private final ComboBox<Sucursal> sucursal;
    private final Formulario.Campo campoSucursal;
    private final MenuButton copiar = new MenuButton("Copiar de otra sucursal", new FontIcon("mdi2c-content-copy"));
    private final BarraHerramientas barra = new BarraHerramientas();
    private final ComboBox<String> categoria;
    private final TablaDatos<Renglon> tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
    private final Button marcarTodos = Ui.boton("Marcar todos", "mdi2c-checkbox-multiple-marked-outline", "small");
    private final MismoParaTodos mismo;
    private final Label resumen = Ui.texto("", "campo-ayuda");
    private final Button asignar;
    private final Cargador carga = new Cargador();
    /** Lo marcado y escrito se conserva si se cambia de sucursal a la mitad. */
    private final Map<String, Renglon> recordados = new HashMap<>();
    private List<Renglon> renglones = List.of();
    private boolean enBloque;

    /**
     * @param sucursal   la sucursal que se está viendo, o null para elegirla en la ventana
     * @param alTerminar se llama al guardar, para recargar la pantalla de atrás
     */
    static void mostrar(AdminContexto a, Sucursal sucursal, Runnable alTerminar) {
        Cargador.ejecutar(() -> a.admin().sucursales().activas(), activas -> {
            if (activas.isEmpty()) {
                a.avisos().conAccion("Primero crea la sucursal; después eliges qué va a vender.", "Nueva sucursal",
                        () -> a.irA().accept("sucursales#nueva"));
                return;
            }
            Sucursal elegida = sucursal == null ? (activas.size() == 1 ? activas.getFirst() : null)
                    : activas.stream().filter(s -> s.id().equals(sucursal.id())).findFirst().orElse(null);
            new DialogoAsignar(a, activas, elegida, alTerminar).abrir();
        }, e -> a.avisos().error("No se pudo abrir: " + AdminContexto.mensaje(e)));
    }

    private DialogoAsignar(AdminContexto a, List<Sucursal> activas, Sucursal elegida, Runnable alTerminar) {
        this.a = a;
        this.peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        this.alTerminar = alTerminar;
        d = new Dialogo("Agregar productos a una tienda", "Marca lo que va a vender. Con su mínimo y su máximo, la tienda pide sola "
                + "lo que le falta.", "mdi2v-view-list-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(940);

        sucursal = new ComboBox<>(FXCollections.observableArrayList(activas));
        sucursal.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setPromptText("Elige la sucursal");
        sucursal.setMaxWidth(Double.MAX_VALUE);
        sucursal.setId("asignar-sucursal");
        sucursal.setValue(elegida);
        campoSucursal = Formulario.campo("Sucursal", sucursal);
        campoSucursal.setMaxWidth(420);
        HBox.setHgrow(campoSucursal, Priority.ALWAYS);
        copiar.setMinWidth(Region.USE_PREF_SIZE);
        copiar.setTooltip(new Tooltip("Marca lo mismo que vende otra sucursal, con sus mínimos y máximos. Después "
                + "puedes quitar o cambiar lo que quieras."));
        VBox abajo = new VBox(copiar);
        abajo.setAlignment(Pos.BOTTOM_LEFT);
        HBox cabecera = new HBox(12, campoSucursal, abajo);

        barra.buscador("Buscar o escanear un producto");
        categoria = barra.filtro("Categoría", new ComboBox<>(FXCollections.observableArrayList(TODAS)), TODAS, c -> c);
        categoria.setValue(TODAS);
        IconoCategoria.enLista(categoria, TODAS);
        marcarTodos.setMinWidth(Region.USE_PREF_SIZE);
        marcarTodos.setOnAction(e -> marcarVisibles());
        barra.agregar(marcarTodos);
        barra.setAlCambiar(this::filtrar);

        columnaMarca();
        tabla.setClave(r -> r.producto.id());
        tabla.producto("Producto", r -> r.producto.nombre(), r -> Formatos.codigos(r.producto, true),
                r -> r.producto.categoria()).flexible(240);
        tabla.cantidad("En el almacén", r -> r.enAlmacen, Renglon::unidad).ancho(130)
                .ayuda("Lo que hay para surtirle. Si no hay, primero registra su compra.");
        columnaCantidad("Mínimo", r -> r.minimo, "Al llegar aquí, la sucursal pide lo que le falta.");
        columnaCantidad("Máximo", r -> r.maximo, "Hasta aquí se pide. Vacío o en 0: se vende, pero no se pide solo.");
        tabla.marcar("modificada", r -> r.marcado.get());
        tabla.setAlActivar(r -> r.marcado.set(!r.marcado.get()));
        tabla.setSinResultados(EstadoVacio.sinResultados("No está entre los que le faltan: si ya lo diste de alta, esta tienda ya lo vende.", barra::limpiar));
        tabla.tabla().setMinHeight(180);
        d.ajustarAlto(tabla.tabla(), 264, 180, 330);
        VBox panel = Ui.panelTabla(barra, tabla);

        mismo = new MismoParaTodos("A los marcados ponles:", "piezas o kilos", true, this::ponerATodos);
        d.setContenido(cabecera, panel, mismo, resumen);

        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.separarBotones();
        asignar = d.agregarBoton("Agregar", "mdi2c-check", this::guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(this::enter);
        // También si el lector no manda Enter, o si se escanea el que sigue con el cursor en un mínimo.
        barra.setAlEscanear(this::enter);
        d.setAlEscanear(barra::buscarCodigo);
        d.setFocoInicial(elegida == null ? sucursal : barra.campoBusqueda());
        sucursal.valueProperty().addListener((o, x, s) -> {
            campoSucursal.setError(null);
            cargar();
        });
    }

    private void abrir() {
        cargar();
        a.dialogos().mostrar(d);
    }

    // ------------------------------------------------------------------ columnas

    private void columnaMarca() {
        TableColumn<Renglon, Renglon> c = new TableColumn<>("");
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue()));
        c.setPrefWidth(48);
        c.setMinWidth(48);
        c.setMaxWidth(48);
        c.setSortable(false);
        c.setCellFactory(col -> new TableCell<>() {
            private final CheckBox casilla = new CheckBox();
            private Renglon ligado;

            {
                setAlignment(Pos.CENTER);
            }

            @Override
            protected void updateItem(Renglon r, boolean vacio) {
                super.updateItem(r, vacio);
                if (ligado != null) {
                    casilla.selectedProperty().unbindBidirectional(ligado.marcado);
                    ligado = null;
                }
                if (vacio || r == null) {
                    setGraphic(null);
                    return;
                }
                casilla.selectedProperty().bindBidirectional(r.marcado);
                casilla.setAccessibleText("Asignar " + r.producto.nombre());
                ligado = r;
                setGraphic(casilla);
            }
        });
        tabla.tabla().getColumns().add(c);
    }

    private void columnaCantidad(String titulo, Function<Renglon, StringProperty> propiedad, String ayuda) {
        TableColumn<Renglon, Renglon> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue()));
        c.setSortable(false);
        c.getProperties().put("ayuda", ayuda);
        c.setCellFactory(col -> new CeldaCantidad<>(propiedad, Renglon::unidad,
                r -> titulo + " de " + r.producto.nombre(), r -> {
                    // Escribirle un número es decir que sí se va a vender ahí.
                    if (!r.marcado.get() && propiedad.apply(r).get() != null && !propiedad.apply(r).get().isBlank()) {
                        r.marcado.set(true);
                    }
                    actualizar();
                }, (celda, r) -> celda.campo().pseudoClassStateChanged(Styles.STATE_DANGER,
                        r.marcado.get() && r.alReves())));
        tabla.agregar(c).ancho(178).minimo(174);
    }

    // ------------------------------------------------------------------ datos

    private void cargar() {
        Sucursal s = sucursal.getValue();
        if (s == null) {
            renglones = List.of();
            tabla.setVacio(new EstadoVacio("mdi2s-storefront-outline", "Elige la sucursal.",
                    "Aquí aparecen los productos que todavía no tiene.").compacto());
            tabla.setDatos(List.of());
            actualizar();
            return;
        }
        tabla.cargando("Cargando productos…");
        carga.cargar(() -> new Object[]{a.admin().limites().porAsignar(s.id()),
                a.admin().productos().listar().stream().anyMatch(ProductoCatalogo::activo)}, datos -> {
            @SuppressWarnings("unchecked")
            List<LimitesService.PorAsignar> lista = (List<LimitesService.PorAsignar>) datos[0];
            boolean hayCatalogo = (boolean) datos[1];
            renglones = lista.stream().map(p -> recordados.computeIfAbsent(p.producto().id(), k -> nuevo(p))).toList();
            tabla.setVacio(hayCatalogo
                    ? new EstadoVacio("mdi2c-check-circle-outline", s.nombre() + " ya tiene todos los productos.",
                    "Sus mínimos y máximos se cambian en «Mínimos y máximos».").compacto()
                    : new EstadoVacio("mdi2p-package-variant", "Aún no hay productos en el catálogo.",
                    "Da de alta el primero y aquí mismo se lo asignas.").compacto()
                    .accion("Nuevo producto", "mdi2p-plus", () -> DialogoProducto.nuevosSinSalir(a, this::cargar)));
            ProductosPagina.actualizarOpciones(categoria, TODAS,
                    renglones.stream().map(r -> r.producto.categoria()).toList());
            tabla.setDatos(renglones);
            filtrar();
        }, e -> tabla.error("No se pudieron cargar los productos.", AdminContexto.mensaje(e), this::cargar));
        cargarOtras(s);
    }

    private Renglon nuevo(LimitesService.PorAsignar p) {
        Renglon r = new Renglon(p);
        r.marcado.addListener((o, x, y) -> {
            d.marcarCambios();
            actualizar();
        });
        return r;
    }

    /** Las demás sucursales que ya venden algo, con cuántos productos tiene cada una. */
    private void cargarOtras(Sucursal destino) {
        List<Sucursal> otras = sucursal.getItems().stream().filter(x -> !x.id().equals(destino.id())).toList();
        copiar.getItems().clear();
        copiar.setDisable(true);
        Cargador.ejecutar(() -> {
            Map<Sucursal, List<LimitesService.Fila>> porSucursal = new java.util.LinkedHashMap<>();
            for (Sucursal otra : otras) {
                List<LimitesService.Fila> suyos = a.admin().limites().listar(otra.id());
                if (!suyos.isEmpty()) {
                    porSucursal.put(otra, suyos);
                }
            }
            return porSucursal;
        }, porSucursal -> {
            if (sucursal.getValue() == null || !sucursal.getValue().id().equals(destino.id())) {
                return; // cambiaron de sucursal mientras cargaba
            }
            porSucursal.forEach((otra, suyos) -> {
                MenuItem opcion = new MenuItem(Formatos.sucursal(otra) + " · "
                        + Texto.plural(suyos.size(), "producto", "productos"));
                opcion.setOnAction(e -> copiarDe(otra, suyos));
                copiar.getItems().add(opcion);
            });
            copiar.setDisable(porSucursal.isEmpty());
            copiar.setVisible(!porSucursal.isEmpty());
        }, e -> copiar.setVisible(false));
    }

    private void copiarDe(Sucursal otra, List<LimitesService.Fila> suyos) {
        Map<String, LimitesService.Fila> porProducto = new HashMap<>();
        suyos.forEach(f -> porProducto.put(f.producto().id(), f));
        int copiados = 0;
        enBloque = true;
        try {
            for (Renglon r : renglones) {
                LimitesService.Fila f = porProducto.get(r.producto.id());
                if (f != null) {
                    r.minimoCopiado = Cantidades.aCapturaKilos(r.unidad(), f.minimo());
                    r.maximoCopiado = Cantidades.aCapturaKilos(r.unidad(), f.maximo());
                    r.minimo.set(r.minimoCopiado);
                    r.maximo.set(r.maximoCopiado);
                    r.marcado.set(true);
                    copiados++;
                }
            }
        } finally {
            enBloque = false;
        }
        barra.limpiar();
        tabla.redibujar();
        actualizar();
        if (copiados == 0) {
            a.avisos().info(sucursal.getValue().nombre() + " ya tiene todo lo que vende " + otra.nombre() + ".");
        } else {
            a.avisos().exito(Texto.plural(copiados, "producto marcado", "productos marcados")
                    + " con los mínimos y máximos de " + otra.nombre() + ". Quita o cambia lo que quieras y pulsa «Asignar».");
        }
    }

    private void filtrar() {
        String t = barra.busqueda();
        String cat = categoria.getValue() == null ? TODAS : categoria.getValue();
        tabla.setFiltro(r -> AlmacenPagina.coincide(r.producto, t) && (TODAS.equals(cat) || cat.equals(r.producto.categoria())));
        actualizar();
    }

    // ------------------------------------------------------------------ marcar

    private void marcarVisibles() {
        List<Renglon> visibles = tabla.visibles();
        boolean marcar = visibles.stream().anyMatch(r -> !r.marcado.get());
        enBloque = true;
        try {
            visibles.forEach(r -> r.marcado.set(marcar));
        } finally {
            enBloque = false;
        }
        tabla.redibujar();
        actualizar();
    }

    /** Lo escrito vale igual para piezas que para kilos: 5 son 5 piezas o 5 kilos. */
    private void ponerATodos(String minimo, String maximo) {
        List<Renglon> marcados = marcados();
        if (marcados.isEmpty()) {
            d.mostrarError("Marca primero los productos; luego pones su mínimo y su máximo de una vez.");
            return;
        }
        BigDecimal min = new BigDecimal(minimo);
        BigDecimal max = new BigDecimal(maximo);
        boolean partido = min.stripTrailingZeros().scale() > 0 || max.stripTrailingZeros().scale() > 0;
        Renglon porPieza = !partido ? null : marcados.stream().filter(r -> r.unidad() != Unidad.KG).findFirst().orElse(null);
        if (porPieza != null) {
            d.mostrarError(porPieza.producto.nombre() + " va por piezas completas: pon números sin punto.");
            return;
        }
        d.limpiarError();
        for (Renglon r : marcados) {
            r.minimo.set(Cantidades.aCapturaKilos(r.unidad(), min));
            r.maximo.set(Cantidades.aCapturaKilos(r.unidad(), max));
        }
        tabla.redibujar();
        actualizar();
    }

    /** Enter en la búsqueda marca el producto encontrado (sirve igual para el lector de códigos). */
    private void enter() {
        if (d.getScene() == null || d.getScene().getFocusOwner() != barra.campoBusqueda() || barra.busqueda().isEmpty()) {
            return;
        }
        List<Renglon> visibles = tabla.visibles();
        if (visibles.size() == 1) {
            visibles.getFirst().marcado.set(true);
            barra.campoBusqueda().clear();
            tabla.redibujar();
        }
    }

    private List<Renglon> marcados() {
        return renglones.stream().filter(r -> r.marcado.get()).toList();
    }

    private void actualizar() {
        if (enBloque) {
            return;
        }
        List<Renglon> marcados = marcados();
        List<Renglon> visibles = tabla.visibles();
        boolean todos = !visibles.isEmpty() && visibles.stream().allMatch(r -> r.marcado.get());
        marcarTodos.setText(todos ? "Desmarcar todos" : visibles.size() == renglones.size() ? "Marcar todos"
                : "Marcar los " + visibles.size() + " que se ven");
        marcarTodos.setDisable(visibles.isEmpty());
        barra.setResultados(marcados.isEmpty() ? Texto.plural(renglones.size(), "producto", "productos")
                : Texto.numero(marcados.size()) + " de " + Texto.numero(renglones.size()));
        asignar.setText(marcados.isEmpty() ? "Agregar" : "Agregar "
                + Texto.plural(marcados.size(), "producto", "productos"));
        mismo.setDisable(marcados.isEmpty());
        long sinControl = marcados.stream().filter(r -> r.maximo().signum() == 0 && !r.alReves()).count();
        Renglon alReves = marcados.stream().filter(Renglon::alReves).findFirst().orElse(null);
        resumen.setText(alReves != null ? "Revisa " + alReves.producto.nombre() + ": el máximo es menor que el mínimo."
                : marcados.isEmpty() ? "Marca los productos con su casilla, o escribe directo su mínimo y su máximo."
                : sinControl == 0 ? "Al agregarlos se pide solo lo que falta para llegar al máximo de cada uno."
                : (sinControl == 1 ? "1 no tiene máximo: se vende, pero no se pide solo."
                : sinControl + " no tienen máximo: se venden, pero no se piden solos.")
                + " Lo puedes poner ahora o después.");
        resumen.getStyleClass().setAll("label", alReves != null ? "campo-error" : "campo-ayuda");
    }

    // ------------------------------------------------------------------ guardar

    private void guardar() {
        Sucursal s = sucursal.getValue();
        if (s == null) {
            campoSucursal.setError("Elige la sucursal.");
            sucursal.requestFocus();
            return;
        }
        List<Renglon> marcados = marcados();
        if (marcados.isEmpty()) {
            d.mostrarError("Marca al menos un producto.");
            return;
        }
        Renglon alReves = marcados.stream().filter(Renglon::alReves).findFirst().orElse(null);
        if (alReves != null) {
            d.mostrarError(alReves.producto.nombre() + ": el máximo debe ser mayor o igual al mínimo.");
            return;
        }
        if (peso.pregunta(marcados.stream().flatMap(r -> java.util.stream.Stream.of(
                r.minimo.get().equals(r.minimoCopiado) ? null : com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito.limite("Mínimo de " + r.producto.nombre(), r.producto, r.minimo),
                r.maximo.get().equals(r.maximoCopiado) ? null : com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito.limite("Máximo de " + r.producto.nombre(), r.producto, r.maximo)))
                .filter(java.util.Objects::nonNull).toList(), this::guardar)) {
            return;
        }
        List<LimitesService.Cambio> cambios = new ArrayList<>();
        marcados.forEach(r -> cambios.add(new LimitesService.Cambio(r.producto, r.minimo(), r.maximo())));
        boolean hayEnAlmacen = marcados.stream().anyMatch(r -> r.enAlmacen.signum() > 0);
        d.enviar(() -> a.admin().limites().asignar(s, cambios, a.usuario()), g -> {
            d.cerrar();
            a.avisos().exito(Texto.plural(cambios.size(), "producto agregado", "productos agregados") + " a "
                    + s.nombre());
            a.refrescarContadores().run();
            alTerminar.run();
            SiguientePaso.trasAsignar(a, s, hayEnAlmacen, alTerminar);
        });
    }
}
