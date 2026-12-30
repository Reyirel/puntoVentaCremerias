package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Celda con un campo numérico y su unidad (piezas o kilos: son mínimos y máximos), ligada al texto de su
 * renglón. El campo se crea una vez por celda y se vuelve a ligar al desplazarse la tabla.
 */
final class CeldaCantidad<T> extends TableCell<T, T> {

    private final TextField campo = new TextField();
    private final UnidadCaptura etiquetaUnidad = UnidadCaptura.enKilos(campo, Unidad.PZA);
    private final HBox caja = new HBox(6, campo, etiquetaUnidad);
    private final Function<T, StringProperty> propiedad;
    private final Function<T, Unidad> unidad;
    private final Function<T, String> descripcion;
    private final BiConsumer<CeldaCantidad<T>, T> alPintar;
    private StringProperty ligada;
    private T actual;

    /**
     * @param descripcion lo que dice el lector de pantalla («Mínimo de Queso Oaxaca»)
     * @param alEscribir  el renglón cuyo valor cambió
     * @param alPintar    para marcar el campo o la fila según cómo quedó el renglón
     */
    CeldaCantidad(Function<T, StringProperty> propiedad, Function<T, Unidad> unidad, Function<T, String> descripcion,
                  Consumer<T> alEscribir, BiConsumer<CeldaCantidad<T>, T> alPintar) {
        this.propiedad = propiedad;
        this.unidad = unidad;
        this.descripcion = descripcion;
        this.alPintar = alPintar;
        Campos.soloNumeros(campo, 0);
        campo.getStyleClass().add("campo-celda");
        campo.setPrefColumnCount(6);
        campo.setPromptText("0");
        caja.setAlignment(Pos.CENTER_LEFT);
        ChangeListener<String> cambio = (o, x, y) -> {
            if (actual != null) {
                alEscribir.accept(actual);
                pintarRenglon();
            }
        };
        campo.textProperty().addListener(cambio);
    }

    /** El máximo decide si el mínimo está bien, y al revés: al cambiar uno se pintan los dos. */
    private void pintarRenglon() {
        alPintar.accept(this, actual);
        if (getTableRow() != null) {
            for (javafx.scene.Node n : getTableRow().getChildrenUnmodifiable()) {
                if (n instanceof CeldaCantidad<?> otra && otra != this) {
                    otra.pintar();
                }
            }
        }
    }

    private void pintar() {
        if (actual != null) {
            alPintar.accept(this, actual);
        }
    }

    TextField campo() {
        return campo;
    }

    @Override
    protected void updateItem(T item, boolean vacio) {
        super.updateItem(item, vacio);
        if (ligada != null) {
            campo.textProperty().unbindBidirectional(ligada);
            ligada = null;
        }
        actual = null;
        if (vacio || item == null) {
            setGraphic(null);
            return;
        }
        // Primero la unidad: de ella depende que el campo acepte el punto.
        etiquetaUnidad.setUnidad(unidad.apply(item));
        ligada = propiedad.apply(item);
        campo.textProperty().bindBidirectional(ligada);
        campo.setAccessibleText(descripcion.apply(item));
        actual = item;
        alPintar.accept(this, item);
        setGraphic(caja);
    }
}
