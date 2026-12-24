package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.scene.control.ComboBox;
import javafx.util.StringConverter;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * ComboBox de productos que filtra mientras se escribe (sin importar acentos), por nombre, clave,
 * código de inventario o código de barras de cualquier presentación. Con el lector: al escanear un
 * código que es de un solo producto, queda elegido sin abrir la lista.
 */
final class SelectorProducto {

    private SelectorProducto() {
    }

    static ComboBox<ProductoCatalogo> crear(List<ProductoCatalogo> productos) {
        FilteredList<ProductoCatalogo> filtrados = new FilteredList<>(FXCollections.observableArrayList(productos));
        ComboBox<ProductoCatalogo> combo = new ComboBox<>(filtrados);
        combo.setEditable(true);
        combo.setPromptText("Escribe o escanea un producto");
        combo.setVisibleRowCount(12);
        combo.setConverter(new StringConverter<>() {
            @Override
            public String toString(ProductoCatalogo p) {
                return p == null ? "" : p.nombre();
            }

            @Override
            public ProductoCatalogo fromString(String texto) {
                return productos.stream().filter(p -> p.nombre().equals(texto)).findFirst().orElse(null);
            }
        });
        // Cada opción con el ícono de su categoría y, debajo, la categoría y la clave: se distinguen
        // de un vistazo «Queso Oaxaca 1 kg» y «Queso Oaxaca a granel».
        combo.setCellFactory(l -> new javafx.scene.control.ListCell<>() {
            private final javafx.scene.control.Label nombre = new javafx.scene.control.Label();
            private final javafx.scene.control.Label detalle = new javafx.scene.control.Label();
            private final javafx.scene.layout.VBox textos = new javafx.scene.layout.VBox(1, nombre, detalle);

            {
                nombre.getStyleClass().add("celda-principal");
                detalle.getStyleClass().add("celda-secundaria");
            }

            @Override
            protected void updateItem(ProductoCatalogo p, boolean vacio) {
                super.updateItem(p, vacio);
                setText(null);
                if (vacio || p == null) {
                    setGraphic(null);
                    return;
                }
                nombre.setText(p.nombre());
                String d = java.util.stream.Stream.of(p.categoria(),
                                p.clave() == null ? null : "Clave " + p.clave(),
                                p.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? "a granel" : null)
                        .filter(v -> v != null && !v.isBlank())
                        .collect(java.util.stream.Collectors.joining(" · "));
                detalle.setText(d);
                detalle.setVisible(!d.isEmpty());
                detalle.setManaged(!d.isEmpty());
                javafx.scene.layout.HBox fila = new javafx.scene.layout.HBox(10,
                        com.cremerias.puntoventa.ui.componentes.IconoCategoria.crear(p.categoria(), p.nombre(), 28), textos);
                fila.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                setGraphic(fila);
            }
        });
        combo.getEditor().textProperty().addListener((o, antes, texto) -> {
            ProductoCatalogo elegido = combo.getSelectionModel().getSelectedItem();
            if (elegido != null && elegido.nombre().equals(texto)) {
                return;
            }
            String t = normalizar(texto);
            Platform.runLater(() -> {
                filtrados.setPredicate(p -> t.isEmpty() || normalizar(p.nombre()).contains(t) || porCodigo(p, t));
                // Un código de barras exacto (el lector lo escribe completo de golpe) que es de un solo
                // producto: se elige solo. Las claves cortas no, para no interrumpir a quien teclea "201".
                List<ProductoCatalogo> exactos = t.length() < 6 ? List.of()
                        : productos.stream().filter(p -> porCodigoBarras(p, t)).toList();
                if (exactos.size() == 1 && combo.getValue() != exactos.getFirst()) {
                    ProductoCatalogo elegido1 = exactos.getFirst();
                    // La presentación del código (ej. la caja de 12): quien use el selector puede tomarla.
                    combo.getProperties().put(PRESENTACION_ESCANEADA, elegido1.presentaciones().stream()
                            .filter(pr -> pr.codigoBarras() != null && pr.codigoBarras().equalsIgnoreCase(t))
                            .findFirst().orElse(null));
                    combo.hide();
                    filtrados.setPredicate(p -> true);
                    combo.setValue(elegido1);
                    combo.getEditor().setText(elegido1.nombre());
                    combo.getEditor().end();
                    return;
                }
                if (!t.isEmpty() && !combo.isShowing() && combo.isFocused() && !filtrados.isEmpty()) {
                    combo.show();
                }
            });
        });
        return combo;
    }

    /** Clave de la presentación cuyo código se escaneó (en {@code combo.getProperties()}). */
    static final String PRESENTACION_ESCANEADA = "selector.presentacionEscaneada";

    /** Presentación del último código escaneado, si el producto se eligió así; la consume (una vez). */
    static com.cremerias.puntoventa.model.Presentacion presentacionEscaneada(ComboBox<ProductoCatalogo> combo) {
        Object pr = combo.getProperties().remove(PRESENTACION_ESCANEADA);
        return pr instanceof com.cremerias.puntoventa.model.Presentacion p ? p : null;
    }

    /** Producto elegido (aunque el usuario solo haya escrito el nombre completo). */
    static ProductoCatalogo valor(ComboBox<ProductoCatalogo> combo) {
        ProductoCatalogo p = combo.getValue();
        if (p == null) {
            p = combo.getConverter().fromString(combo.getEditor().getText());
        }
        return p;
    }

    /** El texto es la clave, el código de inventario o el código de barras de una presentación. */
    private static boolean porCodigo(ProductoCatalogo p, String t) {
        return (p.clave() != null && p.clave().equalsIgnoreCase(t))
                || (p.codigoInventario() != null && p.codigoInventario().equalsIgnoreCase(t))
                || (p.presentaciones() != null && p.presentaciones().stream()
                .anyMatch(pr -> pr.codigoBarras() != null && pr.codigoBarras().equalsIgnoreCase(t)));
    }

    private static boolean porCodigoBarras(ProductoCatalogo p, String t) {
        return p.presentaciones() != null && p.presentaciones().stream()
                .anyMatch(pr -> pr.codigoBarras() != null && pr.codigoBarras().equalsIgnoreCase(t));
    }

    private static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
    }
}
