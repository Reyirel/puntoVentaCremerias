package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * «¿Dónde se vende?»: un producto en todas las sucursales de una vez, con su mínimo y su máximo en cada
 * una. Es lo mismo que {@link DialogoAsignar} visto desde el producto: lo natural al dar de alta uno nuevo.
 */
final class DialogoDondeSeVende {

    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    private record Datos(ProductoCatalogo producto, List<LimitesService.EnSucursal> sucursales, BigDecimal enAlmacen) {
    }

    /** Renglón de una sucursal. */
    private static final class Fila {
        final LimitesService.EnSucursal dato;
        final CheckBox casilla;
        final TextField minimo;
        final TextField maximo;

        Fila(LimitesService.EnSucursal dato, ProductoCatalogo p) {
            this.dato = dato;
            casilla = new CheckBox(Formatos.sucursal(dato.sucursal()));
            casilla.setWrapText(true);
            casilla.setSelected(dato.loVende());
            minimo = campo(p, dato.asignado() ? dato.minimo() : null, "Mínimo en " + dato.sucursal().nombre());
            maximo = campo(p, dato.asignado() ? dato.maximo() : null, "Máximo en " + dato.sucursal().nombre());
            // Escribirle un número es decir que sí se vende ahí.
            for (TextField t : List.of(minimo, maximo)) {
                t.textProperty().addListener((o, x, y) -> {
                    maximo.pseudoClassStateChanged(ERROR, false);
                    if (y != null && !y.isBlank()) {
                        casilla.setSelected(true);
                    }
                });
            }
        }

        private static TextField campo(ProductoCatalogo p, BigDecimal valor, String descripcion) {
            TextField t = new TextField(valor == null ? "" : Cantidades.aCaptura(p.unidad(), valor));
            Campos.soloNumeros(t, 0);
            t.setPrefColumnCount(5);
            t.setMinWidth(84); // que un nombre de sucursal largo no corte el número
            t.setAlignment(Pos.CENTER_RIGHT);
            t.setPromptText("0");
            t.setAccessibleText(descripcion);
            return t;
        }
    }

    private DialogoDondeSeVende() {
    }

    static void mostrar(AdminContexto a, ProductoCatalogo p, Runnable alTerminar) {
        cargar(a, () -> p, false, alTerminar);
    }

    /** Al crear un producto es lo que sigue: se pregunta enseguida, y se puede dejar para después. */
    static void recienCreado(AdminContexto a, String productoId, Runnable alTerminar) {
        cargar(a, () -> a.admin().productos().listar().stream().filter(p -> p.id().equals(productoId)).findFirst()
                .orElseThrow(() -> new IllegalStateException("El producto ya no está en el catálogo.")), true, alTerminar);
    }

    private static void cargar(AdminContexto a, Supplier<ProductoCatalogo> producto, boolean recien, Runnable alTerminar) {
        Cargador.ejecutar(() -> {
            ProductoCatalogo p = producto.get();
            return new Datos(p, a.admin().limites().enSucursales(p.id()),
                    a.admin().almacen().existencia(p.id(), a.admin().almacen().almacenId()));
        }, datos -> {
            if (datos.sucursales().isEmpty()) {
                a.avisos().conAccion("Todavía no hay sucursales donde venderlo.", "Nueva sucursal",
                        () -> a.irA().accept("sucursales#nueva"));
                return;
            }
            abrir(a, datos, recien, alTerminar);
        }, e -> a.avisos().error("No se pudo abrir: " + AdminContexto.mensaje(e)));
    }

    private static void abrir(AdminContexto a, Datos datos, boolean recien, Runnable alTerminar) {
        ProductoCatalogo p = datos.producto();
        Dialogo d = new Dialogo(recien ? "¿Dónde se va a vender?" : "¿Dónde se vende?", p.nombre()
                + (recien ? " · ya están marcadas todas: quita las que no lo vendan y guarda."
                : " · marca las sucursales que lo venden y desmarca la que ya no."),
                "mdi2s-storefront-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(720);
        String unidad = p.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? "kilos" : "piezas";
        List<Fila> filas = datos.sucursales().stream().map(x -> new Fila(x, p)).toList();
        boolean unicaSinMarcar = filas.size() == 1 && !filas.getFirst().dato.loVende();
        if (unicaSinMarcar) {
            filas.getFirst().casilla.setSelected(true); // no hay otra que elegir
        }
        if (recien) {
            filas.forEach(f -> f.casilla.setSelected(true)); // lo normal es venderlo en todas
        }

        GridPane grid = new GridPane(14, 10);
        grid.getStyleClass().add("grid-surtido");
        ColumnConstraints nombre = new ColumnConstraints();
        nombre.setHgrow(Priority.ALWAYS);
        nombre.setMinWidth(180);
        grid.getColumnConstraints().add(nombre);
        String[] titulos = {"Sucursal", "Tiene ahora", "Mínimo", "Máximo"};
        for (int i = 0; i < titulos.length; i++) {
            Label t = new Label(titulos[i]);
            t.getStyleClass().add("grid-surtido-encabezado");
            t.setMinWidth(Region.USE_PREF_SIZE);
            grid.add(t, i, 0);
        }
        int r = 1;
        for (Fila f : filas) {
            Label tiene = Ui.texto(f.dato.loVende() ? Cantidades.formatear(p.unidad(), f.dato.existencia())
                    + (f.dato.enCamino().signum() > 0 ? " · vienen " + Cantidades.formatear(p.unidad(), f.dato.enCamino()) : "")
                    : f.dato.asignado() ? "Ya no lo vende" + (f.dato.existencia().signum() > 0 ? " · quedan "
                    + Cantidades.formatear(p.unidad(), f.dato.existencia()) : "") : "Todavía no lo vende", "celda-secundaria");
            tiene.setMinWidth(Region.USE_PREF_SIZE);
            if (f.dato.loVende()) {
                String ahora = tiene.getText();
                f.casilla.selectedProperty().addListener((o, x, si) -> tiene.setText(si ? ahora : "Dejará de venderlo"));
            }
            grid.addRow(r++, f.casilla, tiene, Formulario.conUnidad(f.minimo, p.unidad()),
                    Formulario.conUnidad(f.maximo, p.unidad()));
        }

        List<Node> contenido = new ArrayList<>();
        if (!recien) {
            contenido.add(Ui.texto("Hay " + Cantidades.formatear(p.unidad(), datos.enAlmacen())
                    + " en el almacén para surtir.", "campo-ayuda"));
        }
        List<Fila> libres = filas.stream().filter(f -> !f.dato.loVende()).toList();
        if (libres.size() > 1) {
            CheckBox todas = new CheckBox("Todas las sucursales");
            todas.setOnAction(e -> {
                // Se lee antes: al marcar la primera, «Todas» se apaga sola mientras faltan las demás.
                boolean marcar = todas.isSelected();
                libres.forEach(f -> f.casilla.setSelected(marcar));
            });
            libres.forEach(f -> f.casilla.selectedProperty().addListener((o, x, y) ->
                    todas.setSelected(libres.stream().allMatch(l -> l.casilla.isSelected()))));
            todas.setSelected(recien);
            contenido.add(todas);
        }
        contenido.add(grid);
        if (filas.size() > 1) {
            HBox mismo = new MismoParaTodos("A las marcadas ponles:", unidad, (minimo, maximo) -> {
                List<Fila> marcadas = filas.stream().filter(f -> f.casilla.isSelected()).toList();
                if (marcadas.isEmpty()) {
                    d.mostrarError("Marca primero las sucursales.");
                    return;
                }
                d.limpiarError();
                marcadas.forEach(f -> {
                    // Igual que en «Poner mínimos y máximos»: 5 son 5 kilos, no 5 gramos.
                    f.minimo.setText(Cantidades.aCaptura(p.unidad(), new java.math.BigDecimal(minimo)));
                    f.maximo.setText(Cantidades.aCaptura(p.unidad(), new java.math.BigDecimal(maximo)));
                });
            });
            contenido.add(mismo);
        }
        contenido.add(Ui.texto("Mínimo y máximo no son obligatorios: los puedes poner después. Al llegar al mínimo, la sucursal pide sola lo que le falta para el máximo. Con el máximo "
                + "en 0 lo vende, pero no lo pide sola." + (libres.size() < filas.size()
                ? " Las que ya lo venden aparecen marcadas: desmarca una para que deje de venderlo. Lo que le quede sigue en su inventario." : ""), "campo-ayuda"));
        d.setContenido(contenido.toArray(Node[]::new));

        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable guardar = () -> {
            Runnable seguir = () -> guardar(a, d, p, filas, datos.enAlmacen(), alTerminar);
            if (!peso.pregunta(porRevisar(p, filas), seguir)) {
                seguir.run();
            }
        };
        d.agregarBoton(recien ? "Después" : "Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(unicaSinMarcar || libres.isEmpty() ? filas.getFirst().minimo : libres.getFirst().casilla);
        d.vigilarCambios(grid);
        a.dialogos().mostrar(d);
    }

    /** Lo que se escribió o se cambió; lo que ya estaba guardado no se pregunta. */
    private static List<com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito> porRevisar(ProductoCatalogo p, List<Fila> filas) {
        List<com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito> lista = new ArrayList<>();
        for (Fila f : filas) {
            if (f.casilla.isSelected()) {
                String s = f.dato.sucursal().nombre();
                if (!f.minimo.getText().equals(Cantidades.aCaptura(p.unidad(), f.dato.minimo()))) {
                    lista.add(new com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito("Mínimo en " + s, p, f.minimo.textProperty()));
                }
                if (!f.maximo.getText().equals(Cantidades.aCaptura(p.unidad(), f.dato.maximo()))) {
                    lista.add(new com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito("Máximo en " + s, p, f.maximo.textProperty()));
                }
            }
        }
        return lista;
    }

    private static void guardar(AdminContexto a, Dialogo d, ProductoCatalogo p, List<Fila> filas, BigDecimal enAlmacen,
                                Runnable alTerminar) {
        List<LimitesService.CambioSucursal> cambios = new ArrayList<>();
        List<Sucursal> nuevas = new ArrayList<>();
        List<Fila> dejan = new ArrayList<>();
        for (Fila f : filas) {
            if (!f.casilla.isSelected()) {
                if (f.dato.loVende()) {
                    dejan.add(f);
                }
                continue;
            }
            BigDecimal minimo = Cantidades.desdeCaptura(p.unidad(), f.minimo.getText()).orElse(BigDecimal.ZERO);
            BigDecimal maximo = Cantidades.desdeCaptura(p.unidad(), f.maximo.getText()).orElse(BigDecimal.ZERO);
            if (maximo.compareTo(minimo) < 0) {
                f.maximo.pseudoClassStateChanged(ERROR, true);
                f.maximo.requestFocus();
                d.mostrarError(f.dato.sucursal().nombre() + ": el máximo debe ser mayor o igual al mínimo.");
                return;
            }
            if (!f.dato.loVende()) {
                nuevas.add(f.dato.sucursal());
            } else if (minimo.compareTo(f.dato.minimo()) == 0 && maximo.compareTo(f.dato.maximo()) == 0) {
                continue; // ya lo vende y no cambió nada
            }
            cambios.add(new LimitesService.CambioSucursal(f.dato.sucursal(), minimo, maximo, 
                    new LimitesService.Antes(f.dato.minimo(), f.dato.maximo())));
        }
        if (cambios.isEmpty() && dejan.isEmpty()) {
            if (filas.stream().anyMatch(f -> f.dato.asignado())) {
                d.cerrar();
            } else {
                d.mostrarError("Marca al menos una sucursal.");
            }
            return;
        }
        d.enviar(() -> a.admin().limites().guardarEnSucursales(p, cambios,
                dejan.stream().map(f -> f.dato.sucursal()).toList(), a.usuario()), g -> {
            d.cerrar();
            if (!dejan.isEmpty()) {
                List<String> conMercancia = dejan.stream().filter(f -> f.dato.existencia().signum() > 0)
                        .map(f -> f.dato.sucursal().nombre() + " (" + Cantidades.formatear(p.unidad(), f.dato.existencia()) + ")")
                        .toList();
                a.avisos().exito(p.nombre() + " ya no se vende en "
                        + String.join(", ", dejan.stream().map(f -> f.dato.sucursal().nombre()).toList())
                        + (conMercancia.isEmpty() ? "" : ". Todavía queda en " + String.join(", ", conMercancia)
                        + ": regrésalo al almacén o mándalo a otra tienda"));
                a.refrescarContadores().run();
                alTerminar.run();
                if (cambios.isEmpty()) {
                    return;
                }
            }
            a.avisos().exito((nuevas.isEmpty() ? p.nombre() + ": mínimos y máximos actualizados en "
                    + Texto.plural(cambios.size(), "sucursal", "sucursales")
                    : p.nombre() + " ya se puede surtir a " + (nuevas.size() == 1 ? nuevas.getFirst().nombre()
                    : nuevas.size() + (nuevas.size() == filas.size() ? " sucursales" : " sucursales más"))));
            a.refrescarContadores().run();
            alTerminar.run();
            SiguientePaso.trasDecirDondeSeVende(a, p, nuevas, enAlmacen, g.ordenesGeneradas(), alTerminar);
        });
    }
}
