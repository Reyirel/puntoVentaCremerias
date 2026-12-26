package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.service.admin.ProductoAdminService.Antes;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * «Marcar varios» en Productos: una casilla por renglón y, abajo, una barra que dice cuántos van marcados
 * con lo que se les puede hacer de un jalón (categoría, marca, habilitar). Todo trae «Deshacer».
 */
final class MarcarVarios {

    private final AdminContexto a;
    private final TablaDatos<ProductoCatalogo> tabla;
    private final Runnable recargar;
    private final Set<String> marcados = new LinkedHashSet<>();
    private final TableColumn<ProductoCatalogo, ?> columna;
    private final Button boton = Ui.secundario("Marcar varios", "mdi2c-checkbox-multiple-marked-outline");
    private final HBox barra = new HBox(8);
    private final Label cuantos = new Label();
    private final Button todos = Ui.boton("", "mdi2c-checkbox-multiple-outline", "flat");
    private final List<Button> acciones = new ArrayList<>();
    private boolean activo;
    private final Button deshabilitar;
    private final Button habilitar;

    MarcarVarios(AdminContexto a, TablaDatos<ProductoCatalogo> tabla, Runnable recargar) {
        this.a = a;
        this.tabla = tabla;
        this.recargar = recargar;

        var col = tabla.nodo("", this::casilla).ancho(44);
        columna = col.columna();
        columna.setReorderable(false);
        columna.setResizable(false);
        columna.setVisible(false);
        tabla.tabla().getColumns().remove(columna);
        tabla.tabla().getColumns().add(0, columna);

        boton.setTooltip(new javafx.scene.control.Tooltip(
                "Marca varios productos para imprimir sus etiquetas o cambiarles la categoría o la marca de un jalón"));
        boton.setOnAction(e -> setActivo(!activo));

        cuantos.getStyleClass().add("barra-seleccion-cuantos");
        Button categoria = Ui.secundario("Categoría", "mdi2s-shape-outline");
        categoria.setTooltip(new javafx.scene.control.Tooltip("Ponerles la misma categoría a los marcados"));
        categoria.setOnAction(e -> ponerCategoria());
        Button marca = Ui.secundario("Marca", "mdi2t-tag-outline");
        marca.setTooltip(new javafx.scene.control.Tooltip("Ponerles la misma marca a los marcados"));
        marca.setOnAction(e -> ponerMarca());
        deshabilitar = Ui.secundario("Deshabilitar", "mdi2e-eye-off-outline");
        deshabilitar.setOnAction(e -> cambiarActivo(false));
        habilitar = Ui.secundario("Habilitar", "mdi2e-eye-outline");
        habilitar.setOnAction(e -> cambiarActivo(true));
        Button etiquetas = Ui.secundario("Etiquetas", "mdi2t-tag-text-outline");
        etiquetas.setTooltip(new javafx.scene.control.Tooltip("Imprimir la etiqueta de precio de los marcados"));
        etiquetas.setOnAction(e -> DialogoEtiquetas.abrir(a, elegidos()));
        acciones.addAll(List.of(etiquetas, categoria, marca, deshabilitar, habilitar));

        todos.setOnAction(e -> {
            for (ProductoCatalogo p : tabla.visibles()) {
                marcados.add(p.id());
            }
            pintar();
        });
        Button quitar = Ui.boton("Quitar", "mdi2c-close-circle-outline", "flat");
        quitar.setTooltip(new javafx.scene.control.Tooltip("Quitar todas las marcas"));
        quitar.setOnAction(e -> {
            marcados.clear();
            pintar();
        });
        Button terminar = Ui.boton("Terminar", "mdi2c-check", "flat");
        terminar.setOnAction(e -> setActivo(false));

        Region espacio = new Region();
        HBox.setHgrow(espacio, Priority.ALWAYS);
        FontIcon icono = new FontIcon("mdi2c-checkbox-multiple-marked");
        icono.getStyleClass().add("barra-seleccion-icono");
        barra.getChildren().addAll(icono, cuantos);
        barra.getChildren().addAll(acciones);
        barra.getChildren().addAll(espacio, todos, quitar, terminar);
        barra.setAlignment(Pos.CENTER_LEFT);
        for (javafx.scene.Node n : barra.getChildren()) {
            if (n instanceof Button b) {
                b.setMinWidth(Region.USE_PREF_SIZE);
            }
        }
        cuantos.setMinWidth(Region.USE_PREF_SIZE);
        deshabilitar.managedProperty().bind(deshabilitar.visibleProperty());
        habilitar.managedProperty().bind(habilitar.visibleProperty());
        barra.getStyleClass().add("barra-seleccion");
        barra.setVisible(false);
        barra.managedProperty().bind(barra.visibleProperty());
    }

    Button boton() {
        return boton;
    }

    HBox barra() {
        return barra;
    }

    boolean activo() {
        return activo;
    }

    /** Tras recargar la lista se olvidan los que ya no existen. */
    void alRecargar() {
        Set<String> existen = new java.util.HashSet<>();
        tabla.datos().forEach(p -> existen.add(p.id()));
        marcados.retainAll(existen);
        pintar();
    }

    private void setActivo(boolean si) {
        activo = si;
        if (!si) {
            marcados.clear();
        }
        columna.setVisible(si);
        barra.setVisible(si);
        boton.setText(si ? "Dejar de marcar" : "Marcar varios");
        pintar();
    }

    private CheckBox casilla(ProductoCatalogo p) {
        CheckBox c = new CheckBox();
        c.setSelected(marcados.contains(p.id()));
        c.setAccessibleText("Marcar " + p.nombre());
        c.setOnAction(e -> {
            if (c.isSelected()) {
                marcados.add(p.id());
            } else {
                marcados.remove(p.id());
            }
            pintar();
        });
        return c;
    }

    private void pintar() {
        int n = marcados.size();
        cuantos.setText(n == 0 ? "Palomea los productos" : Texto.plural(n, "marcado", "marcados"));
        acciones.forEach(b -> b.setDisable(n == 0));
        // Los de siempre no se deshabilitan a mano: el botón solo sale si alguno de los marcados se puede.
        List<ProductoCatalogo> elegidos = elegidos();
        deshabilitar.setVisible(elegidos.stream().anyMatch(p -> p.disponibilidad() != Disponibilidad.REGULAR && p.activo()));
        habilitar.setVisible(elegidos.stream().anyMatch(p -> p.disponibilidad() != Disponibilidad.REGULAR && !p.activo()));
        int visibles = tabla.visibles().size();
        todos.setText("Todos los que se ven (" + Texto.numero(visibles) + ")");
        todos.setDisable(visibles == 0);
        tabla.redibujar();
    }

    private List<ProductoCatalogo> elegidos() {
        List<ProductoCatalogo> lista = new ArrayList<>();
        for (ProductoCatalogo p : tabla.datos()) {
            if (marcados.contains(p.id())) {
                lista.add(p);
            }
        }
        return lista;
    }

    private void ponerCategoria() {
        List<String> opciones = new ArrayList<>();
        for (ProductoRepository.Categoria c : a.admin().productos().categorias()) {
            opciones.add(c.nombre());
        }
        pedirValor("Ponerles categoría", "mdi2s-shape-outline", "Elige o escribe la categoría", opciones, true,
                "Si no existe, se crea.", valor -> {
                    List<ProductoCatalogo> lista = elegidos();
                    AtomicReference<List<Antes>> antes = new AtomicReference<>(List.of());
                    a.enFondoConDeshacer(Texto.plural(lista.size(), "producto quedó", "productos quedaron")
                                    + " en «" + valor.strip() + "»",
                            () -> {
                                antes.set(a.admin().productos().ponerCategoria(lista, valor, a.usuario()));
                                return null;
                            }, recargar, "Se regresaron sus categorías",
                            () -> {
                                a.admin().productos().regresarCategorias(antes.get(), a.usuario());
                                return null;
                            });
                });
    }

    private void ponerMarca() {
        List<String> opciones = tabla.datos().stream().map(ProductoCatalogo::marca)
                .filter(m -> m != null && !m.isBlank()).distinct().sorted(Texto.ORDEN).toList();
        pedirValor("Ponerles marca", "mdi2t-tag-outline", "Elige o escribe la marca", opciones, false,
                "Déjalo vacío para quitarles la marca.", valor -> {
                    List<ProductoCatalogo> lista = elegidos();
                    AtomicReference<List<Antes>> antes = new AtomicReference<>(List.of());
                    String texto = valor.isBlank()
                            ? Texto.plural(lista.size(), "producto quedó", "productos quedaron") + " sin marca"
                            : Texto.plural(lista.size(), "producto quedó", "productos quedaron") + " con la marca «"
                            + valor.strip() + "»";
                    a.enFondoConDeshacer(texto,
                            () -> {
                                antes.set(a.admin().productos().ponerMarca(lista, valor, a.usuario()));
                                return null;
                            }, recargar, "Se regresaron sus marcas",
                            () -> {
                                a.admin().productos().regresarMarcas(antes.get(), a.usuario());
                                return null;
                            });
                });
    }

    private void cambiarActivo(boolean habilitar) {
        List<ProductoCatalogo> lista = elegidos();
        List<ProductoCatalogo> cambian = lista.stream()
                .filter(p -> p.disponibilidad() != Disponibilidad.REGULAR && p.activo() != habilitar).toList();
        long regulares = lista.stream().filter(p -> p.disponibilidad() == Disponibilidad.REGULAR).count();
        if (cambian.isEmpty()) {
            a.avisos().info(regulares == lista.size()
                    ? "Los productos de siempre no se deshabilitan a mano: edita uno y cambia «Disponibilidad» "
                    + "si ya no se vende."
                    : habilitar ? "Los marcados ya están habilitados." : "Los marcados ya están deshabilitados.");
            return;
        }
        String saltados = regulares == 0 ? ""
                : " " + Texto.plural((int) regulares, "producto de siempre se queda", "productos de siempre se quedan")
                + " como está" + (regulares == 1 ? "" : "n") + ".";
        Runnable hacer = () -> {
            AtomicReference<List<String>> ids = new AtomicReference<>(List.of());
            a.enFondoConDeshacer(Texto.plural(cambian.size(), "producto", "productos")
                            + (habilitar ? " habilitado" : " deshabilitado") + (cambian.size() == 1 ? "" : "s"),
                    () -> {
                        ids.set(a.admin().productos().cambiarActivo(cambian, habilitar, a.usuario()));
                        return null;
                    }, recargar, "Se deshizo el cambio",
                    () -> {
                        a.admin().productos().regresarActivo(ids.get(), !habilitar, a.usuario());
                        return null;
                    });
        };
        if (habilitar) {
            if (!saltados.isEmpty()) {
                a.avisos().info(saltados.strip());
            }
            hacer.run();
        } else {
            DialogoConfirmacion.mostrar(a.dialogos(),
                    "¿Deshabilitar " + Texto.plural(cambian.size(), "producto", "productos") + "?",
                    "Dejan de venderse en las cajas y no se pueden surtir. No se borran: puedes habilitarlos después."
                            + saltados,
                    "Deshabilitar", true, hacer);
        }
    }

    private void pedirValor(String titulo, String icono, String ayuda, List<String> opciones, boolean obligatorio,
                            String nota, java.util.function.Consumer<String> alAceptar) {
        int n = marcados.size();
        Dialogo d = new Dialogo(titulo, "A " + Texto.plural(n, "producto marcado", "productos marcados"), icono,
                Dialogo.Tono.ACENTO);
        ComboBox<String> campo = new ComboBox<>();
        campo.setEditable(true);
        campo.getItems().setAll(opciones);
        campo.setPromptText(ayuda);
        campo.setMaxWidth(Double.MAX_VALUE);
        campo.setAccessibleText(ayuda);
        Label pie = new Label(nota);
        pie.getStyleClass().add("texto-secundario");
        pie.setWrapText(true);
        d.setContenido(campo, pie);
        d.setFocoInicial(campo);
        Runnable aceptar = () -> {
            String valor = Objects.requireNonNullElse(campo.getEditor().getText(), "");
            if (obligatorio && valor.isBlank()) {
                d.mostrarError("Escribe o elige una opción.");
                return;
            }
            d.cerrar();
            alAceptar.accept(valor);
        };
        d.setAlConfirmar(aceptar);
        d.agregarBoton("Cancelar", null, d::cerrar);
        d.agregarBoton("Aplicar a " + n, "mdi2c-check", aceptar, "accent");
        a.dialogos().mostrar(d);
    }
}
