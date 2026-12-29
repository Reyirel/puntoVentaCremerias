package com.cremerias.puntoventa.ui.componentes;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.util.StringConverter;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Elegir una opción viéndolas todas, sin abrir una lista: un botón por opción, en los renglones que hagan
 * falta. Con más de {@value #A_LA_VISTA} (muchas sucursales) los botones se amontonan: entonces es una lista.
 * Sin elegir, el valor es {@code null}.
 */
public final class ElegirUno<T> extends FlowPane {

    private static final int A_LA_VISTA = 6;

    private final ObjectProperty<T> valor = new SimpleObjectProperty<>();
    private final ToggleGroup grupo = new ToggleGroup();
    private final Function<T, String> texto;
    private final Function<T, String> icono;
    /** Solo cuando son muchas opciones. */
    private ComboBox<T> lista;

    public ElegirUno(Function<T, String> texto, Function<T, String> icono) {
        super(8, 8);
        this.texto = texto;
        this.icono = icono;
        getStyleClass().add("elegir-uno");
        // Un segundo clic no deja la pregunta sin contestar.
        grupo.selectedToggleProperty().addListener((o, antes, ahora) -> {
            if (ahora == null && antes != null && grupo.getToggles().contains(antes) && valor.get() != null) {
                antes.setSelected(true);
            } else if (ahora != null) {
                valor.set((T) ahora.getUserData()); // también cuando se elige con las flechas del teclado
            }
        });
        valor.addListener((o, antes, ahora) -> marcar());
    }

    /** Cambia las opciones; lo elegido se conserva si sigue entre ellas. */
    public void setOpciones(List<T> opciones) {
        T elegido = valor.get();
        valor.set(null);
        grupo.getToggles().clear();
        getChildren().clear();
        lista = null;
        if (opciones.size() > A_LA_VISTA) {
            ponerLista(opciones);
            valor.set(elegido != null && opciones.contains(elegido) ? elegido : null);
            return;
        }
        for (T t : opciones) {
            ToggleButton b = new ToggleButton(texto.apply(t), new FontIcon(icono.apply(t)));
            b.getStyleClass().add("elegir-opcion");
            b.setUserData(t);
            b.setToggleGroup(grupo);
            b.setOnAction(e -> valor.set(t));
            getChildren().add(b);
        }
        valor.set(elegido != null && opciones.contains(elegido) ? elegido : null);
    }

    private void ponerLista(List<T> opciones) {
        ComboBox<T> combo = new ComboBox<>(FXCollections.observableArrayList(opciones));
        combo.setConverter(new StringConverter<>() {
            @Override
            public String toString(T t) {
                return t == null ? "" : texto.apply(t);
            }

            @Override
            public T fromString(String s) {
                return null;
            }
        });
        TeclearEnLista.en(combo);
        combo.setPromptText("Elige de la lista");
        combo.setVisibleRowCount(10);
        combo.setPrefWidth(320);
        combo.valueProperty().addListener((o, antes, ahora) -> {
            if (lista == combo && ahora != null) {
                valor.set(ahora);
            }
        });
        lista = combo;
        getChildren().add(combo);
    }

    private void marcar() {
        if (lista != null) {
            lista.setValue(valor.get());
            return;
        }
        grupo.getToggles().stream().filter(t -> Objects.equals(t.getUserData(), valor.get())).findFirst()
                .ifPresentOrElse(t -> t.setSelected(true), () -> grupo.selectToggle(null));
    }

    public T getValor() {
        return valor.get();
    }

    public void setValor(T t) {
        valor.set(t);
    }

    public ObjectProperty<T> valorProperty() {
        return valor;
    }
}
