package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.PaqueteService.Componente;
import com.cremerias.puntoventa.service.admin.PaqueteService.Paquete;
import com.cremerias.puntoventa.service.admin.PaqueteService.Parte;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Ids;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Productos que se arman con otros: qué llevan, para cuántos alcanza y armarlos. */
public class PaquetesPagina extends Pagina {

    private final Cargador carga = new Cargador();
    private BarraHerramientas barra;
    private TablaDatos<Paquete> tabla;

    public PaquetesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Paquetes";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button nuevo = Ui.principal("Nuevo paquete", "mdi2p-plus");
        nuevo.setOnAction(e -> editar(null));
        VBox pagina = Ui.pagina("Paquetes", "Productos que armas con otros, como una despensa o una charola. Al armarlos sale lo "
                + "que llevan y entra el paquete, listo para surtir.", nuevo);
        barra = new BarraHerramientas();
        barra.buscador("Buscar paquete o lo que lleva");
        barra.setAlCambiar(this::filtrar);
        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.tabla().setAccessibleText("Paquetes");
        tabla.setClave(Paquete::productoId);
        tabla.dosLineas("Paquete", Paquete::nombre, PaquetesPagina::lleva).flexible(280);
        tabla.cantidad("Hay armados", Paquete::hay, p -> Unidad.PZA).ancho(124).ayuda("En el almacén.");
        tabla.etiqueta("Alcanza para", Paquete::alcanza, v -> v == 0 ? "Ninguno" : Texto.plural(v, "paquete", "paquetes"),
                v -> v == 0 ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.EXITO).ancho(150)
                .ayuda("Cuántos puedes armar con lo que hay en el almacén.");
        tabla.acciones(Accion.<Paquete>boton("mdi2p-package-variant", "Armar", this::armar).si(p -> p.alcanza() > 0),
                Accion.<Paquete>boton("mdi2p-pencil-outline", "Cambiar lo que lleva", this::editar),
                Accion.<Paquete>boton("mdi2t-trash-can-outline", "Dejar de armarlo", this::quitar).peligrosa());
        tabla.setAlActivar(p -> {
            if (p.alcanza() > 0) {
                armar(p);
            } else {
                a.avisos().info("No alcanza para armar " + p.nombre() + ": falta algo de lo que lleva en el almacén.");
            }
        });
        tabla.setVacio(new EstadoVacio("mdi2p-package-variant", "Todavía no hay paquetes.",
                "Di qué producto es el paquete y qué lleva. Si todavía no existe, ahí mismo lo das de alta.")
                .accion("Nuevo paquete", "mdi2p-plus", () -> editar(null)));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos ese paquete.", () -> barra.limpiar()));
        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().add(panel);
        return Ui.ajustable(pagina, panel, 320);
    }

    private static String lleva(Paquete p) {
        return p.componentes().stream().map(c -> Cantidades.formatear(c.unidad(), c.cantidad()) + " " + c.nombre())
                .collect(Collectors.joining(" · "));
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        tabla.cargando("Cargando paquetes…");
        carga.cargar(() -> a.admin().paquetes().listar(a.usuario()), lista -> {
            tabla.setDatos(lista);
            filtrar();
        }, e -> tabla.error("No se pudieron cargar los paquetes.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(p -> Texto.contiene(t, p.nombre(), lleva(p)));
        barra.setResultados(tabla.cuantos("paquete", "paquetes"));
    }

    private void quitar(Paquete p) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Dejar de armar " + p.nombre() + "?",
                "Se borra la lista de lo que lleva. El producto y los que ya armaste se quedan.", "Dejar de armarlo", true,
                () -> a.enFondo(p.nombre() + " ya no se arma", () -> {
                    a.admin().paquetes().quitar(a.usuario(), p.productoId());
                    return null;
                }, this::cargar));
    }

    private void armar(Paquete p) {
        Dialogo d = new Dialogo("Armar " + p.nombre(), "Sale del almacén lo que lleva y entra el paquete.",
                "mdi2p-package-variant", Dialogo.Tono.ACENTO);
        d.setPrefWidth(540);
        TextField cuantos = new TextField();
        cuantos.setId("paquete-cuantos");
        Campos.soloNumeros(cuantos, 0);
        cuantos.setMaxWidth(140);
        cuantos.setPromptText("Ej. 10");
        cuantos.setAlignment(Pos.CENTER_RIGHT);
        VBox sale = new VBox(4);
        Runnable dibujar = () -> {
            int n = entero(cuantos.getText());
            sale.getChildren().setAll(p.componentes().stream().map(c -> {
                BigDecimal total = c.cantidad().multiply(BigDecimal.valueOf(Math.max(1, n)));
                boolean falta = total.compareTo(c.hay()) > 0;
                return (Node) PanelDetalle.filaLista(c.nombre(), "Hay " + Cantidades.formatear(c.unidad(), c.hay()),
                        Cantidades.formatear(c.unidad(), total), falta ? Etiqueta.de("No alcanza", Etiqueta.Tono.PELIGRO) : null);
            }).toList());
        };
        cuantos.textProperty().addListener((o, x, y) -> {
            d.limpiarError();
            dibujar.run();
        });
        dibujar.run();
        d.setContenido(Formulario.campo("¿Cuántos armas?", cuantos).ayuda(p.alcanza() == 0 ? "Ahora no alcanza para ninguno."
                        : "Alcanza para " + p.alcanza() + "."),
                Formulario.seccionSeparada("Lo que sale del almacén", null, sale));
        String id = Ids.nuevo();
        Runnable guardar = () -> {
            int n = entero(cuantos.getText());
            if (n <= 0) {
                d.mostrarError("Escribe cuántos vas a armar.");
                return;
            }
            if (n > p.alcanza()) {
                d.mostrarError(p.alcanza() == 0 ? "No alcanza ni para uno: falta mercancía en el almacén."
                        : "Solo alcanza para " + p.alcanza() + ".");
                return;
            }
            a.guardar(d, "Listo: " + Texto.plural(n, "paquete armado", "paquetes armados") + ". Ya se pueden surtir",
                    () -> a.admin().paquetes().armar(a.usuario(), id, p.productoId(), n), this::cargar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Armar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(cuantos);
        a.dialogos().mostrar(d);
    }

    private static int entero(String texto) {
        try {
            return texto == null || texto.isBlank() ? 0 : Integer.parseInt(texto.strip());
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private void editar(Paquete actual) {
        Cargador.ejecutar(() -> a.admin().productos().listar().stream().filter(ProductoCatalogo::activo).toList(),
                productos -> formulario(actual, productos), e -> a.avisos().error(AdminContexto.mensaje(e)));
    }

    private void formulario(Paquete actual, List<ProductoCatalogo> productos) {
        Dialogo d = new Dialogo(actual == null ? "Nuevo paquete" : "Lo que lleva " + actual.nombre(),
                "Di qué lleva un solo paquete.", "mdi2p-package-variant", Dialogo.Tono.ACENTO);
        d.setPrefWidth(620);
        ComboBox<ProductoCatalogo> paquete = SelectorProducto.crear(productos.stream()
                .filter(p -> p.unidad() == Unidad.PZA).toList());
        paquete.setMaxWidth(Double.MAX_VALUE);
        paquete.setId("paquete-producto");
        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(productos);
        producto.setMaxWidth(Double.MAX_VALUE);
        producto.setId("paquete-componente");
        TextField cantidad = new TextField();
        cantidad.setId("paquete-cantidad");
        Campos.soloNumeros(cantidad, 0);
        cantidad.setPrefColumnCount(6);
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        cantidad.setPromptText("Cantidad");
        UnidadCaptura unidad = new UnidadCaptura(cantidad, null);
        producto.valueProperty().addListener((o, x, p) -> unidad.setUnidad(p == null ? null : p.unidad()));
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        HBox fila = new HBox(8, cantidad, unidad, agregar);
        fila.setAlignment(Pos.CENTER_LEFT);
        Label error = Ui.texto("", "campo-error");
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);

        Map<String, Componente> partes = new LinkedHashMap<>();
        if (actual != null) {
            actual.componentes().forEach(c -> partes.put(c.productoId(), c));
        }
        VBox lista = new VBox(4);
        Runnable[] dibujar = new Runnable[1];
        dibujar[0] = () -> {
            lista.getChildren().clear();
            for (Componente c : partes.values()) {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setAccessibleText("Quitar " + c.nombre());
                quitar.setOnAction(e -> {
                    partes.remove(c.productoId());
                    d.marcarCambios();
                    dibujar[0].run();
                });
                lista.getChildren().add(PanelDetalle.filaLista(c.nombre(), null,
                        Cantidades.formatear(c.unidad(), c.cantidad()), quitar));
            }
            if (partes.isEmpty()) {
                lista.getChildren().add(Ui.texto("Agrega cada producto que lleva.", "campo-ayuda"));
            }
        };
        dibujar[0].run();
        Runnable accionAgregar = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            BigDecimal c = p == null ? null : DialogoCompra.base(p, cantidad.getText()).orElse(null);
            ProductoCatalogo elPaquete = SelectorProducto.valor(paquete);
            String problema = p == null ? SelectorProducto.falta(producto) : c == null ? "Escribe cuánto lleva."
                    : elPaquete != null && elPaquete.id().equals(p.id()) || actual != null && actual.productoId().equals(p.id())
                    ? "Un paquete no puede llevarse a sí mismo." : null;
            error.setText(problema == null ? "" : problema);
            error.setVisible(problema != null);
            if (problema != null) {
                return;
            }
            partes.put(p.id(), new Componente(p.id(), p.nombre(), p.unidad(), c, BigDecimal.ZERO));
            producto.getEditor().clear();
            producto.setValue(null);
            cantidad.clear();
            d.limpiarError();
            d.marcarCambios();
            dibujar[0].run();
            producto.requestFocus();
        };
        agregar.setOnAction(e -> accionAgregar.run());
        cantidad.setOnAction(e -> accionAgregar.run());
        VBox componentes = Formulario.seccionSeparada("Qué lleva", null, new VBox(8, producto, fila), error, lista);
        if (actual == null) {
            // Si todavía no existe se da de alta aquí mismo y queda elegido.
            Button productoNuevo = Ui.secundario("Producto nuevo", "mdi2p-plus-box-outline");
            productoNuevo.setMinWidth(Region.USE_PREF_SIZE);
            productoNuevo.setOnAction(x -> DialogoProducto.nuevoSinSalir(a, paquete.getValue() == null
                    ? paquete.getEditor().getText() : null, () -> {
                List<ProductoCatalogo> yaEstaban = SelectorProducto.todos(paquete);
                a.admin().productos().listar().stream().filter(p -> p.activo() && p.unidad() == Unidad.PZA)
                        .filter(n -> yaEstaban.stream().noneMatch(v -> v.id().equals(n.id())))
                        .findFirst().ifPresent(n -> SelectorProducto.agregarYElegir(paquete, n));
            }));
            HBox.setHgrow(paquete, javafx.scene.layout.Priority.ALWAYS);
            HBox filaPaquete = new HBox(8, paquete, productoNuevo);
            filaPaquete.setAlignment(Pos.CENTER_LEFT);
            d.setContenido(Formulario.campo("Paquete", filaPaquete).ayuda("Es un producto por pieza. Si es nuevo, su peso es lo que suma todo lo que lleva; puede ser aproximado."), componentes);
        } else {
            d.setContenido(componentes);
        }
        Runnable guardar = () -> {
            ProductoCatalogo elegido = actual == null ? SelectorProducto.valor(paquete) : null;
            if (actual == null && elegido == null) {
                d.mostrarError("Paquete: " + SelectorProducto.falta(paquete));
                return;
            }
            // Lo elegido sin pulsar «Agregar» también cuenta.
            if (SelectorProducto.pendiente(producto)) {
                accionAgregar.run();
                if (SelectorProducto.pendiente(producto)) {
                    return;
                }
            }
            if (partes.isEmpty()) {
                d.mostrarError("Agrega al menos un producto de los que lleva.");
                return;
            }
            String id = actual == null ? elegido.id() : actual.productoId();
            String nombre = actual == null ? elegido.nombre() : actual.nombre();
            List<Parte> datos = partes.values().stream().map(c -> new Parte(c.productoId(), c.cantidad())).toList();
            a.guardar(d, nombre + " guardado", () -> {
                a.admin().paquetes().guardar(a.usuario(), id, datos);
                return null;
            }, this::cargar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        SelectorProducto.alLeer(paquete, producto);
        SelectorProducto.alLeer(d, producto, cantidad);
        d.setFocoInicial(actual == null ? paquete : producto);
        a.dialogos().mostrar(d);
    }
}
