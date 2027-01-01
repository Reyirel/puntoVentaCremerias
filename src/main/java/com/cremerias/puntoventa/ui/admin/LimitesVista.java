package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.theme.Styles;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.ui.componentes.BarraCambios;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import javafx.scene.control.Tooltip;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Vista «Mínimos y máximos» de {@link ProductosSucursalPagina}: los de cada producto que ya es de la
 * sucursal. Cuando la existencia llega al mínimo se genera una orden de reabasto por
 * (máximo − existencia). Un máximo en 0 significa que el producto no se controla (no se piden órdenes
 * solas): así funcionaba y así sigue. Los productos que todavía no son suyos se agregan con
 * {@link DialogoAsignar}.
 */
final class LimitesVista {

    private static final PseudoClass MODIFICADA = PseudoClass.getPseudoClass("modificada");
    private static final Tooltip AYUDA_SIN_CONTROL =
            new Tooltip("Máximo en 0: este producto no se pide solo. Pon un mínimo y un máximo para que la sucursal pida sola.");
    private static final PseudoClass MODIFICADO = PseudoClass.getPseudoClass("modificado");

    /** Qué pasa con la reposición del producto con los valores capturados. */
    private enum Reposicion {
        REVISAR("Máximo menor que el mínimo", Etiqueta.Tono.PELIGRO),
        EN_MINIMO("En su mínimo", Etiqueta.Tono.AVISO),
        CONTROLADO("Con reposición", Etiqueta.Tono.EXITO),
        SIN_CONTROL("Sin mínimo", Etiqueta.Tono.NEUTRO);

        final String texto;
        final Etiqueta.Tono tono;

        Reposicion(String texto, Etiqueta.Tono tono) {
            this.texto = texto;
            this.tono = tono;
        }
    }

    private enum Filtro {
        TODOS("Todos los productos"), CON_CONTROL("Con mínimo"), SIN_CONTROL("Sin mínimo"),
        EN_MINIMO("En su mínimo"), MODIFICADOS("Con cambios sin guardar");

        final String texto;

        Filtro(String texto) {
            this.texto = texto;
        }
    }

    /** Renglón editable. */
    private static final class Editable {
        final LimitesService.Fila fila;
        final StringProperty minimo = new SimpleStringProperty();
        final StringProperty maximo = new SimpleStringProperty();
        final String minimoOriginal;
        final String maximoOriginal;
        /** Lo que había al abrir, o lo que puso otra persona y ya se vio. */
        LimitesService.Antes antes;

        Editable(LimitesService.Fila fila) {
            this.fila = fila;
            minimoOriginal = Cantidades.aCapturaKilos(fila.producto().unidad(), fila.minimo());
            maximoOriginal = Cantidades.aCapturaKilos(fila.producto().unidad(), fila.maximo());
            minimo.set(minimoOriginal);
            maximo.set(maximoOriginal);
            antes = new LimitesService.Antes(fila.minimo(), fila.maximo());
        }

        boolean modificado() {
            return !igual(minimoOriginal, minimo) || !igual(maximoOriginal, maximo);
        }

        void descartar() {
            minimo.set(minimoOriginal);
            maximo.set(maximoOriginal);
        }

        Unidad unidad() {
            return fila.producto().unidad();
        }

        BigDecimal valor(StringProperty p) {
            return Cantidades.desdeCapturaKilos(unidad(), p.get()).orElse(BigDecimal.ZERO);
        }

        /** Vacío cuenta como 0, y «13.0» es lo mismo que «13». */
        private boolean igual(String original, StringProperty p) {
            return original.equals(p.get())
                    || Cantidades.desdeCapturaKilos(unidad(), original).orElse(BigDecimal.ZERO).compareTo(valor(p)) == 0;
        }

        Reposicion reposicion() {
            BigDecimal min = valor(minimo);
            BigDecimal max = valor(maximo);
            if (max.signum() == 0) {
                return Reposicion.SIN_CONTROL;
            }
            if (max.compareTo(min) < 0) {
                return Reposicion.REVISAR;
            }
            return fila.conLoQueViene().compareTo(min) <= 0 ? Reposicion.EN_MINIMO : Reposicion.CONTROLADO;
        }
    }

    private final AdminContexto a;
    private final Consumer<Sucursal> alAsignar;
    private final com.cremerias.puntoventa.ui.componentes.KilosOGramos peso;
    private final Cargador carga = new Cargador();
    private final VBox contenedor = new VBox(12);
    private BarraHerramientas barra;
    private ComboBox<Sucursal> sucursal;
    private ComboBox<Filtro> filtro;
    private TablaDatos<Editable> tabla;
    private BarraCambios barraCambios;
    private List<Editable> filas = List.of();
    private Sucursal sucursalCargada;
    private boolean revirtiendo;

    /** @param alAsignar abre «Agregar productos a una tienda» para la sucursal que se está viendo */
    LimitesVista(AdminContexto a, Consumer<Sucursal> alAsignar) {
        this.a = a;
        this.peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        this.alAsignar = alAsignar;
        construir();
    }

    VBox nodo() {
        return contenedor;
    }

    /** La sucursal que se está viendo (para que las demás vistas sigan en la misma). */
    Sucursal sucursal() {
        return sucursal.getValue();
    }

    TextField busqueda() {
        return barra.campoBusqueda();
    }

    boolean cambiosPendientes() {
        return filas.stream().anyMatch(Editable::modificado);
    }

    void descartarCambios() {
        filas.forEach(Editable::descartar);
        tabla.redibujar();
        actualizarCambios();
    }

    private void construir() {
        Label ayuda = Ui.texto("Al llegar al mínimo, la sucursal pide sola lo que le falta para su máximo. "
                + "Con el máximo en 0 el producto se vende, pero no se pide solo.", "campo-ayuda");

        barra = new BarraHerramientas();
        sucursal = new ComboBox<>();
        sucursal.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setPromptText("Elige la sucursal");
        sucursal.setAccessibleText("Sucursal");
        barra.agregar(sucursal);
        sucursal.setPrefWidth(260);
        sucursal.valueProperty().addListener((o, antes, ahora) -> cambiarSucursal(antes, ahora));
        javafx.scene.control.Button copiar = Ui.boton("Copiar de otra sucursal…", "mdi2c-content-copy", "small");
        copiar.setTooltip(new javafx.scene.control.Tooltip(
                "Llena estos mínimos y máximos con los de otra sucursal; revisas y guardas."));
        copiar.setOnAction(e -> copiarDeOtra());
        barra.buscador("Buscar producto");
        filtro = barra.filtro("Mostrar", new ComboBox<>(FXCollections.observableArrayList(Filtro.values())), Filtro.TODOS,
                f -> f.texto);
        filtro.setValue(Filtro.TODOS);
        barra.setAlCambiar(this::filtrar);
        barra.setAlEscanear(() -> javafx.application.Platform.runLater(this::alMinimo));

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(e -> e.fila.producto().id());
        tabla.producto("Producto", e -> e.fila.producto().nombre(), e -> Formatos.codigos(e.fila.producto(), true), e -> e.fila.producto().categoria())
                .flexible(240);
        tabla.cantidad("Existencia", e -> e.fila.existencia(), Editable::unidad,
                e -> e.fila.enCamino().signum() <= 0 ? null // corto: aquí hace falta el espacio para el nombre
                        : "vienen " + Cantidades.formatear(e.unidad(), e.fila.enCamino())).ancho(150).minimo(136);
        editable("Mínimo", e -> e.minimo, "Al llegar aquí, la sucursal pide lo que le falta.");
        editable("Máximo", e -> e.maximo, "Se pide lo que falta para llegar aquí. En 0 no se pide solo.");
        TableColumn<Editable, Editable> estado = new TableColumn<>("Reposición");
        estado.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue()));
        estado.setSortable(false);
        estado.setCellFactory(c -> new CeldaReposicion());
        tabla.agregar(estado).ancho(230).minimo(210);
        tabla.marcar("modificada", Editable::modificado);
        tabla.setVacio(new EstadoVacio("mdi2t-tune-vertical", "Esta sucursal aún no tiene productos.",
                "Elige cuáles va a vender; ahí mismo les pones su mínimo y su máximo.")
                .accion("Agregar productos a una tienda", "mdi2p-plus", () -> alAsignar.accept(sucursal.getValue())));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos productos con estos filtros.", barra::limpiar));

        barraCambios = new BarraCambios(this::confirmarDescartar, this::guardar);
        VBox panel = Ui.panelTabla(barra, tabla);
        VBox.setVgrow(panel, Priority.ALWAYS);
        ayuda.setMaxWidth(Double.MAX_VALUE);
        ayuda.setMinHeight(Region.USE_PREF_SIZE); // con la letra grande baja de renglón, no se corta
        HBox arriba = new HBox(16, ayuda, copiar);
        arriba.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(ayuda, Priority.ALWAYS);
        copiar.setMinWidth(Region.USE_PREF_SIZE);
        contenedor.getChildren().addAll(arriba, panel, barraCambios);
        contenedor.setAlignment(Pos.TOP_CENTER);
        com.cremerias.puntoventa.ui.componentes.LectorEnNumeros.en(contenedor, barra::buscarCodigo);
    }

    /** Se escaneó un producto: el cursor pasa a su mínimo, para escribirlo y escanear el que sigue. */
    private void alMinimo() {
        contenedor.applyCss();
        contenedor.layout();
        List<TextField> campos = contenedor.lookupAll(".campo-celda").stream()
                .filter(n -> n instanceof TextField && n.isVisible() && n.getParent() != null && n.getParent().getParent() != null
                        && String.valueOf(n.getAccessibleText()).startsWith("Mínimo de "))
                .map(TextField.class::cast).filter(t -> {
                    javafx.scene.Node celda = t.getParent().getParent();
                    return celda instanceof TableCell<?, ?> c && !c.isEmpty() && c.getTableRow() != null && !c.getTableRow().isEmpty();
                }).toList();
        if (campos.size() == 1) {
            campos.getFirst().requestFocus();
            com.cremerias.puntoventa.ui.componentes.Campos.seleccionar(campos.getFirst());
        }
    }

    /** Columna con un campo numérico y su unidad. */
    private void editable(String titulo, Function<Editable, StringProperty> propiedad, String ayuda) {
        TableColumn<Editable, Editable> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue()));
        c.setSortable(false);
        c.getProperties().put("ayuda", ayuda);
        TablaDatos.exportarColumna(c, e -> {
            String v = propiedad.apply(e).get();
            return v == null || v.isBlank() ? "" : v + (e.unidad() == Unidad.KG ? " kg" : " pzas");
        });
        c.setCellFactory(col -> new CeldaCantidad<>(propiedad, Editable::unidad,
                e -> titulo + " de " + e.fila.producto().nombre(), e -> actualizarCambios(), (celda, e) -> {
                    celda.campo().pseudoClassStateChanged(MODIFICADO, e.modificado());
                    celda.campo().pseudoClassStateChanged(Styles.STATE_DANGER, e.reposicion() == Reposicion.REVISAR);
                    if (celda.getTableRow() != null) {
                        celda.getTableRow().pseudoClassStateChanged(MODIFICADA, e.modificado());
                    }
                }));
        tabla.agregar(c).ancho(182).minimo(176);
    }

    /** Estado de reposición que cambia mientras se escribe (escucha los dos campos de su fila). */
    private final class CeldaReposicion extends TableCell<Editable, Editable> {
        private final Label etiqueta = Etiqueta.de("", Etiqueta.Tono.NEUTRO);
        private final Label nota = new Label();
        // Barra de nivel: cuánto hay contra el máximo, con una marca donde está el mínimo.
        private final javafx.scene.layout.Region relleno = new javafx.scene.layout.Region();
        private final javafx.scene.layout.Region marcaMinimo = new javafx.scene.layout.Region();
        private final javafx.scene.layout.Pane barra = new javafx.scene.layout.Pane(relleno, marcaMinimo);
        private final HBox arriba = new HBox(8, etiqueta, barra);
        private final VBox caja = new VBox(2, arriba, nota);
        private final ChangeListener<String> alCambiar = (o, x, y) -> pintar();
        private Editable actual;

        CeldaReposicion() {
            nota.getStyleClass().add("celda-secundaria");
            nota.managedProperty().bind(nota.visibleProperty());
            caja.setAlignment(Pos.CENTER_LEFT);
            arriba.setAlignment(Pos.CENTER_LEFT);
            // Sin que el contenedor los reacomode: se colocan a mano según el nivel.
            relleno.setManaged(false);
            marcaMinimo.setManaged(false);
            barra.getStyleClass().add("barra-nivel");
            relleno.getStyleClass().add("barra-nivel-relleno");
            marcaMinimo.getStyleClass().add("barra-nivel-minimo");
            barra.setMinSize(ANCHO_BARRA, 6);
            barra.setPrefSize(ANCHO_BARRA, 6);
            barra.setMaxSize(ANCHO_BARRA, 6);
            barra.managedProperty().bind(barra.visibleProperty());
            barra.setFocusTraversable(false);
        }

        @Override
        protected void updateItem(Editable item, boolean vacio) {
            super.updateItem(item, vacio);
            if (actual != null) {
                actual.minimo.removeListener(alCambiar);
                actual.maximo.removeListener(alCambiar);
                actual = null;
            }
            if (vacio || item == null) {
                setGraphic(null);
                return;
            }
            actual = item;
            item.minimo.addListener(alCambiar);
            item.maximo.addListener(alCambiar);
            pintar();
            setGraphic(caja);
        }

        private void pintar() {
            Reposicion r = actual.reposicion();
            Etiqueta.aplicar(etiqueta, r.texto, r.tono);
            etiqueta.setTooltip(r == Reposicion.SIN_CONTROL ? AYUDA_SIN_CONTROL : null);
            String texto = switch (r) {
                case SIN_CONTROL -> null;
                case EN_MINIMO -> actual.modificado() ? "Al guardar se genera su orden" : "Ya tiene o tendrá su orden";
                case REVISAR -> "Corrige antes de guardar";
                case CONTROLADO -> null;
            };
            nota.setText(texto == null ? "" : texto);
            nota.setVisible(texto != null);
            pintarBarra(r);
        }

        private void pintarBarra(Reposicion r) {
            BigDecimal maximo = actual.valor(actual.maximo);
            if (r == Reposicion.SIN_CONTROL || r == Reposicion.REVISAR || maximo.signum() <= 0) {
                barra.setVisible(false);
                return;
            }
            BigDecimal existencia = actual.fila.conLoQueViene().max(BigDecimal.ZERO);
            double nivel = Math.min(1, existencia.doubleValue() / maximo.doubleValue());
            double minimo = Math.min(1, actual.valor(actual.minimo).doubleValue() / maximo.doubleValue());
            relleno.resizeRelocate(0, 0, Math.max(nivel > 0 ? 3 : 0, ANCHO_BARRA * nivel), 6);
            marcaMinimo.resizeRelocate(Math.min(ANCHO_BARRA - 2, ANCHO_BARRA * minimo), -2, 2, 10);
            relleno.pseudoClassStateChanged(BAJO, r == Reposicion.EN_MINIMO);
            int porcentaje = (int) Math.round(nivel * 100);
            barra.setAccessibleText("Tiene el " + porcentaje + " % de su máximo");
            Tooltip.install(barra, new Tooltip("Tiene el " + porcentaje + " % de su máximo; la marca es el mínimo"));
            barra.setVisible(true);
        }
    }

    private static final double ANCHO_BARRA = 80;
    private static final javafx.css.PseudoClass BAJO = javafx.css.PseudoClass.getPseudoClass("bajo");

    /** Recarga la vista. {@code preferida}: la sucursal que se venía viendo en otra vista, o null. */
    void mostrar(Sucursal preferida) {
        Cargador.ejecutar(() -> a.admin().sucursales().activas(), activas -> {
            // Con cambios sin guardar no se mueve de sucursal: se perderían.
            Sucursal actual = preferida == null || cambiosPendientes() ? sucursal.getValue() : preferida;
            revirtiendo = true;
            sucursal.setItems(FXCollections.observableArrayList(activas));
            Sucursal elegida = actual == null ? (activas.isEmpty() ? null : activas.getFirst())
                    : activas.stream().filter(s -> s.id().equals(actual.id())).findFirst().orElse(activas.isEmpty() ? null : activas.getFirst());
            sucursal.setValue(elegida);
            revirtiendo = false;
            // Al volver a la página no se pisan los cambios sin guardar.
            if (!cambiosPendientes()) {
                cargar();
            }
        }, e -> tabla.error("No se pudieron cargar las sucursales.", AdminContexto.mensaje(e), () -> mostrar(preferida)));
    }

    private void cambiarSucursal(Sucursal antes, Sucursal ahora) {
        if (revirtiendo || ahora == null || (antes != null && antes.id().equals(ahora.id()))) {
            return;
        }
        if (cambiosPendientes() && sucursalCargada != null) {
            revirtiendo = true;
            sucursal.setValue(antes);
            revirtiendo = false;
            DialogoConfirmacion.mostrar(a.dialogos(), "¿Cambiar de sucursal sin guardar?",
                    "Tienes cambios sin guardar en " + sucursalCargada.nombre() + ". Si cambias de sucursal, se descartan.",
                    "Descartar y cambiar", true, () -> {
                        descartarCambios();
                        revirtiendo = true;
                        sucursal.setValue(ahora);
                        revirtiendo = false;
                        cargar();
                    });
            return;
        }
        cargar();
    }

    /**
     * Sucursales parecidas suelen manejar los mismos límites: se copian los de otra a los productos
     * que esta ya tiene. Quedan como cambios sin guardar para revisarlos antes.
     */
    private void copiarDeOtra() {
        Sucursal destino = sucursalCargada;
        if (destino == null) {
            a.avisos().info("Elige primero la sucursal.");
            return;
        }
        if (filas.isEmpty()) {
            // Todavía no tiene productos: lo que hace falta es asignárselos (ahí también se copian).
            alAsignar.accept(destino);
            return;
        }
        List<Sucursal> otras = sucursal.getItems().stream().filter(x -> !x.id().equals(destino.id())).toList();
        if (otras.isEmpty()) {
            a.avisos().info("No hay otra sucursal de la cual copiar.");
            return;
        }
        Dialogo d = new Dialogo("Copiar mínimos y máximos", "A " + destino.nombre()
                + ": solo a los productos que ya tiene. Puedes revisarlos antes de guardar.",
                "mdi2c-content-copy", Dialogo.Tono.ACENTO);
        d.setPrefWidth(480);
        ComboBox<Sucursal> origen = new ComboBox<>(FXCollections.observableArrayList(otras));
        origen.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(origen);
        origen.setMaxWidth(Double.MAX_VALUE);
        origen.setValue(otras.getFirst());
        d.setContenido(Formulario.campo("Copiar los de", origen));
        Runnable copiar = () -> {
            Sucursal de = origen.getValue();
            if (de == null) {
                return;
            }
            d.cerrar();
            Cargador.ejecutar(() -> a.admin().limites().listar(de.id()), lista -> {
                if (sucursalCargada == null || !sucursalCargada.id().equals(destino.id())) {
                    return; // cambiaron de sucursal mientras cargaba
                }
                java.util.Map<String, LimitesService.Fila> porProducto = new java.util.HashMap<>();
                lista.stream().filter(f -> f.maximo().signum() > 0).forEach(f -> porProducto.put(f.producto().id(), f));
                int copiados = 0;
                for (Editable e : filas) {
                    LimitesService.Fila f = porProducto.get(e.fila.producto().id());
                    if (f != null) {
                        e.minimo.set(Cantidades.aCapturaKilos(e.unidad(), f.minimo()));
                        e.maximo.set(Cantidades.aCapturaKilos(e.unidad(), f.maximo()));
                        copiados++;
                    }
                }
                tabla.redibujar();
                filtrar();
                actualizarCambios();
                if (copiados == 0) {
                    a.avisos().info(de.nombre() + " no tiene mínimos ni máximos en los productos de "
                            + destino.nombre() + ".");
                } else {
                    a.avisos().exito(Texto.plural(copiados, "producto", "productos") + " con los mínimos y máximos de "
                            + de.nombre() + ". Revisa y guarda.");
                }
                java.util.Set<String> suyos = new java.util.HashSet<>();
                filas.forEach(e -> suyos.add(e.fila.producto().id()));
                long faltan = lista.stream().filter(f -> !suyos.contains(f.producto().id())).count();
                if (faltan > 0) {
                    a.avisos().conAccion(de.nombre() + " vende " + Texto.plural(faltan, "producto", "productos") + " que "
                            + destino.nombre() + " todavía no tiene.", "Agregar productos a una tienda", () -> alAsignar.accept(destino));
                }
            }, e -> a.avisos().error(AdminContexto.mensaje(e)));
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Copiar", "mdi2c-content-copy", copiar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(copiar);
        d.setFocoInicial(origen);
        a.dialogos().mostrar(d);
    }

    private void cargar() {
        Sucursal s = sucursal.getValue();
        if (s == null) {
            filas = List.of();
            tabla.setDatos(filas);
            actualizarCambios();
            return;
        }
        tabla.cargando("Cargando productos de " + s.nombre() + "…");
        carga.cargar(() -> a.admin().limites().listar(s.id()), lista -> {
            sucursalCargada = s;
            filas = lista.stream().map(Editable::new).toList();
            tabla.setDatos(filas);
            filtrar();
            actualizarCambios();
        }, e -> tabla.error("No se pudieron cargar los mínimos y máximos.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        Filtro f = filtro.getValue() == null ? Filtro.TODOS : filtro.getValue();
        tabla.setFiltro(e -> AlmacenPagina.coincide(e.fila.producto(), t)
                && switch (f) {
                    case TODOS -> true;
                    case CON_CONTROL -> e.reposicion() != Reposicion.SIN_CONTROL;
                    case SIN_CONTROL -> e.reposicion() == Reposicion.SIN_CONTROL;
                    case EN_MINIMO -> e.reposicion() == Reposicion.EN_MINIMO;
                    case MODIFICADOS -> e.modificado();
                });
        long sinControl = filas.stream().filter(e -> e.reposicion() == Reposicion.SIN_CONTROL).count();
        barra.exportar(tabla, "Mínimos y máximos");
        barra.setResultados(tabla.cuantos("producto", "productos") + " · " + sinControl + " sin mínimo");
    }

    private void actualizarCambios() {
        int cambios = (int) filas.stream().filter(Editable::modificado).count();
        long invalidos = filas.stream().filter(e -> e.modificado() && e.reposicion() == Reposicion.REVISAR).count();
        barraCambios.setCambios(cambios, invalidos == 0 ? null
                : "Revisa " + Texto.plural(invalidos, "producto", "productos") + ": el máximo es menor que el mínimo");
    }

    private void confirmarDescartar() {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Descartar los cambios?",
                "Los mínimos y máximos vuelven a como estaban guardados.", "Descartar", true, this::descartarCambios);
    }

    private void guardar() {
        Sucursal s = sucursalCargada;
        if (s == null) {
            return;
        }
        List<com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito> escritos = new ArrayList<>();
        for (Editable e : filas) {
            if (porGuardar(e) && e.valor(e.minimo).compareTo(e.antes.minimo()) != 0) {
                escritos.add(com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito.limite("Mínimo de " + e.fila.producto().nombre(), e.fila.producto(), e.minimo));
            }
            if (porGuardar(e) && e.valor(e.maximo).compareTo(e.antes.maximo()) != 0) {
                escritos.add(com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito.limite("Máximo de " + e.fila.producto().nombre(), e.fila.producto(), e.maximo));
            }
        }
        if (peso.pregunta(escritos, this::guardar)) {
            return;
        }
        List<LimitesService.Cambio> cambios = new ArrayList<>();
        for (Editable e : filas) {
            if (porGuardar(e)) {
                cambios.add(new LimitesService.Cambio(e.fila.producto(), e.valor(e.minimo), e.valor(e.maximo),
                        e.antes));
            }
        }
        if (cambios.isEmpty()) {
            return;
        }
        barraCambios.ocupado(true);
        Cargador.ejecutar(() -> a.admin().limites().guardar(s, cambios, a.usuario()), g -> {
            barraCambios.ocupado(false);
            a.avisos().exito(Texto.plural(cambios.size(), "producto actualizado", "productos actualizados") + " en "
                    + s.nombre());
            if (g.ordenesGeneradas() > 0) {
                a.avisos().conAccion(Texto.plural(g.ordenesGeneradas(), "producto ya está", "productos ya están")
                        + " en su mínimo: ya se hizo su pedido.", "Ver pedidos",
                        () -> a.irA().accept("ordenes"));
            }
            a.refrescarContadores().run();
            cargar();
        }, e -> {
            barraCambios.ocupado(false);
            if (e instanceof LimitesService.CambiadoPorOtro otro) {
                decidir(s, otro.cambios());
                return;
            }
            a.avisos().error("No se guardaron los cambios: " + AdminContexto.mensaje(e));
        });
    }

    /** Otra persona cambió lo mismo: se enseñan los dos y se elige. Lo demás que se capturó sigue ahí. */
    private void decidir(Sucursal s, List<LimitesService.DeOtro> cambios) {
        java.util.Map<String, LimitesService.DeOtro> porProducto = new java.util.HashMap<>();
        cambios.forEach(x -> porProducto.put(x.id(), x));
        List<Editable> suyos = filas.stream().filter(x -> porProducto.containsKey(x.fila.producto().id())).toList();
        Dialogo d = new Dialogo("Otra persona ya lo cambió", s.nombre() + ": mientras escribías, alguien guardó otros números. "
                + "Todavía no se guarda nada.", "mdi2a-account-multiple-outline", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(560);
        VBox lista = new VBox(10);
        for (Editable x : suyos) {
            LimitesService.DeOtro o = porProducto.get(x.fila.producto().id());
            lista.getChildren().add(new VBox(2, Ui.texto(o.nombre(), "celda-principal"),
                    Ui.texto("La otra persona: " + limites(x.unidad(), o.minimo(), o.maximo()), "celda-secundaria"),
                    Ui.texto("Tú: " + limites(x.unidad(), x.valor(x.minimo), x.valor(x.maximo)), "celda-secundaria")));
        }
        d.setContenido(lista);
        d.agregarBoton("Regresar", null, d::cerrar, "flat");
        d.agregarBoton("Dejar lo de la otra persona", null, () -> {
            d.cerrar();
            for (Editable x : suyos) {
                poner(x, porProducto.get(x.fila.producto().id()));
                x.minimo.set(Cantidades.aCapturaKilos(x.unidad(), x.antes.minimo()));
                x.maximo.set(Cantidades.aCapturaKilos(x.unidad(), x.antes.maximo()));
            }
            // Lo que no chocó sí se guarda; si no queda nada, se vuelve a cargar con lo de la otra persona.
            if (filas.stream().anyMatch(LimitesVista::porGuardar)) {
                guardar();
            } else {
                cargar();
            }
        });
        d.agregarBoton("Guardar lo mío", "mdi2c-check", () -> {
            d.cerrar();
            suyos.forEach(x -> poner(x, porProducto.get(x.fila.producto().id())));
            guardar();
        }, "accent");
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
    }

    private static void poner(Editable x, LimitesService.DeOtro o) {
        x.antes = new LimitesService.Antes(o.minimo(), o.maximo());
    }

    /** Cambió y no es lo mismo que ya está guardado. */
    private static boolean porGuardar(Editable x) {
        return x.modificado() && (x.valor(x.minimo).compareTo(x.antes.minimo()) != 0
                || x.valor(x.maximo).compareTo(x.antes.maximo()) != 0);
    }

    private static String limites(Unidad unidad, BigDecimal minimo, BigDecimal maximo) {
        return maximo.signum() == 0 ? "sin mínimo"
                : "mínimo " + Cantidades.formatear(unidad, minimo) + ", máximo " + Cantidades.formatear(unidad, maximo);
    }
}
