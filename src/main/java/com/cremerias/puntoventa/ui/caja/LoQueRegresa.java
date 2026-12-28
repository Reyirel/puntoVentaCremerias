package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.repository.VentaRepository.ProductoVendido;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Al cancelar una venta: si los productos se pueden volver a vender o alguno se perdió. Lo normal es que sí. */
final class LoQueRegresa extends VBox {

    private final Segmentado<Boolean> seVende = new Segmentado<Boolean>().opcion(true, "Sí, regresa").opcion(false, "No, se perdió");
    private final Map<String, CheckBox> perdidos = new LinkedHashMap<>();

    LoQueRegresa(List<ProductoVendido> productos) {
        super(8);
        Label pregunta = new Label("¿Se puede volver a vender?");
        pregunta.getStyleClass().add("campo-etiqueta");
        Label ayuda = new Label();
        ayuda.getStyleClass().add("texto-ayuda");
        ayuda.setWrapText(true);
        VBox lista = new VBox(8);
        for (ProductoVendido p : productos) {
            CheckBox marca = new CheckBox(p.nombre() + " · " + Cantidades.formatear(p.unidad(), p.cantidad()));
            perdidos.put(p.productoId(), marca);
            lista.getChildren().add(marca);
        }
        // Con un solo producto no hay nada que elegir: es ese.
        boolean uno = productos.size() == 1;
        ScrollPane rollo = new ScrollPane(lista);
        rollo.setFitToWidth(true);
        rollo.setPrefViewportHeight(Math.min(150, 28 * productos.size()));
        seVende.valorProperty().addListener((o, x, si) -> pintar(ayuda, rollo, uno, Boolean.TRUE.equals(si)));
        pintar(ayuda, rollo, uno, true);
        getChildren().addAll(pregunta, seVende, ayuda, rollo);
        boolean hay = !productos.isEmpty();
        setVisible(hay);
        setManaged(hay);
    }

    private void pintar(Label ayuda, ScrollPane rollo, boolean uno, boolean si) {
        ayuda.setText(si ? "Los productos regresan al inventario."
                : uno ? "No regresa al inventario: queda como merma." : "Marca lo que se perdió. Lo demás regresa al inventario.");
        rollo.setVisible(!si && !uno);
        rollo.setManaged(!si && !uno);
        if (uno) {
            perdidos.values().forEach(c -> c.setSelected(!si));
        }
    }

    /** Qué falta contestar, o nulo. */
    String problema() {
        return !Boolean.TRUE.equals(seVende.getValor()) && perdidos().isEmpty() && !perdidos.isEmpty() ? "Marca qué se perdió." : null;
    }

    /** Para que quien autoriza sepa que algo no regresa; vacío si todo regresa. */
    String paraAutorizar() {
        Set<String> ids = perdidos();
        return ids.isEmpty() ? "" : " y dar por perdido: " + perdidos.entrySet().stream().filter(e -> ids.contains(e.getKey()))
                .map(e -> e.getValue().getText()).collect(Collectors.joining(", "));
    }

    Set<String> perdidos() {
        return Boolean.TRUE.equals(seVende.getValor()) ? Set.of() : perdidos.entrySet().stream()
                .filter(e -> e.getValue().isSelected()).map(Map.Entry::getKey).collect(Collectors.toSet());
    }
}
