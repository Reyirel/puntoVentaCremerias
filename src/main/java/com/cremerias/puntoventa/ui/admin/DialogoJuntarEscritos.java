package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.EscritosDosFormas;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.util.EnPalabras;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** La misma marca o categoría escrita de dos formas: se elige cómo queda y los productos se juntan. */
final class DialogoJuntarEscritos {

    private record Eleccion(EscritosDosFormas grupo, CheckBox juntar, ToggleGroup forma) {
    }

    private record Cambio(boolean marca, List<ProductoAdminService.Antes> antes) {
    }

    private DialogoJuntarEscritos() {
    }

    static void abrir(AdminContexto a, List<EscritosDosFormas> grupos, Runnable alTerminar) {
        Dialogo d = new Dialogo("Escritas de dos formas", "Elige cómo debe quedar cada una.",
                "mdi2c-call-merge", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);
        List<Eleccion> elecciones = new ArrayList<>();
        VBox lista = new VBox(18);
        for (EscritosDosFormas g : grupos) {
            CheckBox juntar = new CheckBox((g.esMarca() ? "Marca «" : "Categoría «") + g.principal().texto() + "»");
            juntar.setSelected(true);
            juntar.getStyleClass().add("celda-principal");
            ToggleGroup forma = new ToggleGroup();
            VBox v = new VBox(8, juntar);
            for (EscritosDosFormas.Forma f : g.formas()) {
                RadioButton r = new RadioButton(f.texto() + "  (" + EnPalabras.plural(f.productos().size(), "producto", "productos") + ")");
                r.setUserData(f.texto());
                r.setToggleGroup(forma);
                r.setSelected(f == g.principal());
                r.disableProperty().bind(juntar.selectedProperty().not());
                VBox.setMargin(r, new javafx.geometry.Insets(0, 0, 0, 26));
                v.getChildren().add(r);
            }
            elecciones.add(new Eleccion(g, juntar, forma));
            lista.getChildren().add(v);
        }
        Label nota = new Label("Si no son lo mismo, quítale la palomita.");
        nota.getStyleClass().add("texto-secundario");
        javafx.scene.control.ScrollPane rollo = new javafx.scene.control.ScrollPane(lista);
        rollo.setFitToWidth(true);
        rollo.setMaxHeight(420);
        d.setContenido(rollo, nota);
        Runnable aceptar = () -> {
            List<Eleccion> van = elecciones.stream().filter(e -> e.juntar().isSelected()).toList();
            if (van.isEmpty()) {
                d.mostrarError("Palomea al menos una.");
                return;
            }
            record Hacer(boolean marca, String queda, List<ProductoCatalogo> productos) {
            }
            List<Hacer> hacer = van.stream().map(e -> {
                String queda = (String) e.forma().getSelectedToggle().getUserData();
                return new Hacer(e.grupo().esMarca(), queda, e.grupo().cambian(queda));
            }).toList();
            d.cerrar();
            AtomicReference<List<Cambio>> hechos = new AtomicReference<>(List.of());
            int n = hacer.stream().mapToInt(h -> h.productos().size()).sum();
            var servicio = a.admin().productos();
            a.enFondoConDeshacer("Listo: " + EnPalabras.plural(n, "producto corregido", "productos corregidos"), () -> {
                List<Cambio> cambios = new ArrayList<>();
                hechos.set(cambios);
                for (Hacer h : hacer) {
                    cambios.add(new Cambio(h.marca(), h.marca() ? servicio.ponerMarca(h.productos(), h.queda(), a.usuario())
                            : servicio.ponerCategoria(h.productos(), h.queda(), a.usuario())));
                }
                return null;
            }, alTerminar, "Quedaron como estaban", () -> {
                int cambiadosDespues = 0;
                for (Cambio c : hechos.get()) {
                    cambiadosDespues += c.marca() ? servicio.regresarMarcas(c.antes(), a.usuario())
                            : servicio.regresarCategorias(c.antes(), a.usuario());
                }
                a.avisarCambiadosDespues(cambiadosDespues);
                return null;
            });
        };
        d.agregarBoton("Cancelar", null, d::cerrar);
        d.agregarBoton("Juntar", "mdi2c-check", aceptar, "accent");
        d.setAlConfirmar(aceptar);
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
    }
}
