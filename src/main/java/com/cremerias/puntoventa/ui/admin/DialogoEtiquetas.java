package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.CatalogoService;
import com.cremerias.puntoventa.service.admin.CaducidadService;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.EtiquetaPrecio;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.util.EnPalabras;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.transform.Scale;
import javafx.util.StringConverter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Imprimir la etiqueta de precio de uno o varios productos, con el precio de la sucursal que se elija. */
final class DialogoEtiquetas {

    private static final int MAXIMO = 200;

    private record Datos(List<Producto> productos, Map<String, CaducidadService.Entrada> entradas) {
    }

    private DialogoEtiquetas() {
    }

    private static int copias(TextField campo) {
        String texto = campo.getText() == null ? "" : campo.getText().strip();
        return texto.isEmpty() || texto.length() > 6 ? 0 : Integer.parseInt(texto);
    }

    static void abrir(AdminContexto a, List<ProductoCatalogo> productos) {
        List<Sucursal> tiendas = a.admin().sucursales().tiendas();
        if (tiendas.isEmpty()) {
            a.avisos().info("Primero da de alta una sucursal: de ahí sale el precio.");
            return;
        }
        Dialogo d = new Dialogo("Etiquetas de precio", productos.size() == 1 ? productos.getFirst().nombre()
                : EnPalabras.plural(productos.size(), "producto", "productos"), "mdi2t-tag-text-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);
        ComboBox<Sucursal> sucursal = new ComboBox<>(FXCollections.observableArrayList(tiendas));
        sucursal.setConverter(new StringConverter<>() {
            @Override
            public String toString(Sucursal s) {
                return s == null ? "" : s.nombre();
            }

            @Override
            public Sucursal fromString(String s) {
                return null;
            }
        });
        sucursal.setMaxWidth(Double.MAX_VALUE);
        sucursal.setValue(tiendas.getFirst());
        Segmentado<Boolean> papel = new Segmentado<Boolean>()
                .opcion(false, "Hoja normal", "mdi2f-file-outline").opcion(true, "Papel de tickets", "mdi2r-receipt-text-outline");
        Set<String> ids = new HashSet<>();
        Set<String> principales = new HashSet<>();
        for (ProductoCatalogo p : productos) {
            ids.add(p.id());
            Presentacion pr = p.principal();
            if (pr != null) {
                principales.add(pr.id());
            }
        }
        CheckBox cajas = new CheckBox("También sus cajas y paquetes");
        boolean hayCajas = productos.stream().anyMatch(p -> p.presentaciones().stream().filter(Presentacion::activo).count() > 1);
        cajas.setVisible(hayCajas);
        cajas.setManaged(hayCajas);
        CheckBox caducidad = new CheckBox("Con su caducidad y su lote");
        TextField copias = new TextField("1");
        Campos.soloNumeros(copias, 0);
        copias.setMaxWidth(90);
        copias.setAlignment(Pos.CENTER_RIGHT);
        StackPane muestra = new StackPane();
        muestra.setMinHeight(170);
        muestra.setAlignment(Pos.CENTER);
        Label nota = new Label();
        nota.setWrapText(true);
        nota.getStyleClass().add("texto-secundario");
        d.setContenido(Ui.campo("Con el precio de", sucursal), Ui.campo("¿En qué papel?", papel), cajas, caducidad,
                Ui.campo("Cuántas de cada una", copias), muestra, nota);

        List<EtiquetaPrecio.Etiqueta> etiquetas = new java.util.ArrayList<>();
        d.agregarBoton("Cancelar", null, d::cerrar);
        Button imprimir = d.agregarBoton("Imprimir", "mdi2p-printer-outline", () -> {
            if (etiquetas.isEmpty()) {
                return;
            }
            int cuantas = copias(copias);
            if (cuantas < 1 || cuantas > MAXIMO) {
                d.mostrarError("Escribe cuántas de cada una: de 1 a " + MAXIMO + ".");
                return;
            }
            List<EtiquetaPrecio.Etiqueta> todas = etiquetas.stream()
                    .flatMap(e -> java.util.Collections.nCopies(cuantas, e).stream()).toList();
            String problema = EtiquetaPrecio.imprimir(todas, papel.getValor(), d.getScene().getWindow());
            if (problema == null) {
                d.cerrar();
                a.avisos().exito(todas.size() == 1 ? "Etiqueta enviada a la impresora"
                        : todas.size() + " etiquetas enviadas a la impresora");
            } else if (!problema.isEmpty()) {
                d.mostrarError(problema);
            }
        }, "accent");
        List<Producto> conPrecio = new java.util.ArrayList<>();
        Map<String, CaducidadService.Entrada> entradas = new HashMap<>();
        Runnable pintar = () -> {
            etiquetas.clear();
            List<Producto> elegidos = conPrecio.stream().filter(p -> cajas.isSelected() || principales.contains(p.id())).toList();
            etiquetas.addAll(caducidad.isSelected() ? EtiquetaPrecio.conCaducidad(elegidos, entradas)
                    : elegidos.stream().map(EtiquetaPrecio.Etiqueta::sencilla).toList());
            muestra.getChildren().clear();
            if (!etiquetas.isEmpty()) {
                Group etiqueta = new Group(EtiquetaPrecio.crear(etiquetas.stream().filter(e -> e.caduca() != null).findFirst()
                        .orElse(etiquetas.getFirst())));
                etiqueta.getTransforms().add(new Scale(1.6, 1.6));
                muestra.getChildren().add(new Group(etiqueta));
            }
            long sinPrecio = productos.stream().filter(p -> conPrecio.stream().noneMatch(x -> x.productoId().equals(p.id()))).count();
            nota.setText(etiquetas.isEmpty() ? "Todavía no tienen precio en esta sucursal: aparece cuando se los surtes."
                    : sinPrecio > 0 ? EnPalabras.plural(sinPrecio, "producto no sale porque no tiene", "productos no salen porque no tienen")
                    + " precio en esta sucursal." : etiquetas.size() > 1 ? caducidad.isSelected()
                    ? "Sale una por cada entrada que queda en la tienda, con su fecha." : "Así sale la primera." : "");
            long sinFecha = etiquetas.stream().filter(e -> e.caduca() == null).count();
            if (caducidad.isSelected() && sinFecha > 0) {
                nota.setText((nota.getText() + " " + EnPalabras.plural(sinFecha, "etiqueta sale sin fecha: anótala",
                        "etiquetas salen sin fecha: anótala") + " en «Caducidades», pestaña «Sin fecha».").strip());
            }
            int total = etiquetas.size() * Math.max(1, copias(copias));
            imprimir.setText(total > 1 ? "Imprimir " + total : "Imprimir");
            imprimir.setDisable(etiquetas.isEmpty());
        };
        Cargador carga = new Cargador();
        Runnable cargar = () -> {
            imprimir.setDisable(true);
            String id = sucursal.getValue().id();
            carga.cargar(() -> {
                CatalogoService c = new CatalogoService(a.ctx().database(), id);
                c.recargar();
                Map<String, CaducidadService.Entrada> deLaTienda = new HashMap<>();
                a.admin().caducidades().listar(a.usuario()).stream().filter(e -> id.equals(e.lugarId())).forEach(e -> deLaTienda.put(e.loteId(), e));
                return new Datos(c.todos().stream().filter(p -> ids.contains(p.productoId())).toList(), deLaTienda);
            }, datos -> {
                conPrecio.clear();
                conPrecio.addAll(datos.productos());
                entradas.clear();
                entradas.putAll(datos.entradas());
                pintar.run();
            }, e -> d.mostrarError(AdminContexto.mensaje(e)));
        };
        sucursal.valueProperty().addListener((o, x, y) -> cargar.run());
        cajas.selectedProperty().addListener((o, x, y) -> pintar.run());
        caducidad.selectedProperty().addListener((o, x, y) -> pintar.run());
        copias.textProperty().addListener((o, x, y) -> pintar.run());
        d.setAlConfirmar(imprimir::fire);
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
        cargar.run();
    }
}
