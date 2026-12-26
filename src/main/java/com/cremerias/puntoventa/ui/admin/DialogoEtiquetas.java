package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.CatalogoService;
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
import javafx.scene.layout.StackPane;
import javafx.scene.transform.Scale;
import javafx.util.StringConverter;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Imprimir la etiqueta de precio de uno o varios productos, con el precio de la sucursal que se elija. */
final class DialogoEtiquetas {

    private DialogoEtiquetas() {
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
        StackPane muestra = new StackPane();
        muestra.setMinHeight(170);
        muestra.setAlignment(Pos.CENTER);
        Label nota = new Label();
        nota.setWrapText(true);
        nota.getStyleClass().add("texto-secundario");
        d.setContenido(Ui.campo("Con el precio de", sucursal), Ui.campo("¿En qué papel?", papel), cajas, muestra, nota);

        List<Producto> etiquetas = new java.util.ArrayList<>();
        d.agregarBoton("Cancelar", null, d::cerrar);
        Button imprimir = d.agregarBoton("Imprimir", "mdi2p-printer-outline", () -> {
            if (etiquetas.isEmpty()) {
                return;
            }
            String problema = EtiquetaPrecio.imprimir(etiquetas, papel.getValor(), d.getScene().getWindow());
            if (problema == null) {
                d.cerrar();
                a.avisos().exito(etiquetas.size() == 1 ? "Etiqueta enviada a la impresora"
                        : etiquetas.size() + " etiquetas enviadas a la impresora");
            } else if (!problema.isEmpty()) {
                d.mostrarError(problema);
            }
        }, "accent");
        List<Producto> conPrecio = new java.util.ArrayList<>();
        Runnable pintar = () -> {
            etiquetas.clear();
            conPrecio.stream().filter(p -> cajas.isSelected() || principales.contains(p.id())).forEach(etiquetas::add);
            muestra.getChildren().clear();
            if (!etiquetas.isEmpty()) {
                Group etiqueta = new Group(EtiquetaPrecio.crear(etiquetas.getFirst()));
                etiqueta.getTransforms().add(new Scale(1.6, 1.6));
                muestra.getChildren().add(new Group(etiqueta));
            }
            long sinPrecio = productos.stream().filter(p -> conPrecio.stream().noneMatch(x -> x.productoId().equals(p.id()))).count();
            nota.setText(etiquetas.isEmpty() ? "Todavía no tienen precio en esta sucursal: aparece cuando se los surtes."
                    : sinPrecio > 0 ? EnPalabras.plural(sinPrecio, "producto no sale porque no tiene", "productos no salen porque no tienen")
                    + " precio en esta sucursal." : etiquetas.size() > 1 ? "Así sale la primera." : "");
            imprimir.setText(etiquetas.size() > 1 ? "Imprimir " + etiquetas.size() : "Imprimir");
            imprimir.setDisable(etiquetas.isEmpty());
        };
        Cargador carga = new Cargador();
        Runnable cargar = () -> {
            imprimir.setDisable(true);
            String id = sucursal.getValue().id();
            carga.cargar(() -> {
                CatalogoService c = new CatalogoService(a.ctx().database(), id);
                c.recargar();
                return c.todos().stream().filter(p -> ids.contains(p.productoId())).toList();
            }, lista -> {
                conPrecio.clear();
                conPrecio.addAll(lista);
                pintar.run();
            }, e -> d.mostrarError(AdminContexto.mensaje(e)));
        };
        sucursal.valueProperty().addListener((o, x, y) -> cargar.run());
        cajas.selectedProperty().addListener((o, x, y) -> pintar.run());
        d.setAlConfirmar(imprimir::fire);
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
        cargar.run();
    }
}
