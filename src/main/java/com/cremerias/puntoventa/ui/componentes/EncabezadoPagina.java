package com.cremerias.puntoventa.ui.componentes;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Título de la pantalla con una línea de contexto y, a la derecha, sus acciones (la principal al
 * final). Los botones nunca se recortan: si falta espacio, se ajusta la descripción.
 */
public class EncabezadoPagina extends HBox {

    private final Label titulo = new Label();
    private final Label descripcion = new Label();
    private final HBox acciones = new HBox(8);

    public EncabezadoPagina(String titulo, String descripcion) {
        getStyleClass().add("encabezado-pagina");
        // Nunca se aplasta: si la tabla de abajo pide espacio, el encabezado conserva su alto completo.
        setMinHeight(Region.USE_PREF_SIZE);
        setAlignment(Pos.CENTER_LEFT);
        this.titulo.getStyleClass().add("pagina-titulo");
        this.titulo.setMinWidth(Region.USE_PREF_SIZE);
        this.descripcion.getStyleClass().add("pagina-descripcion");
        this.descripcion.setWrapText(true);
        this.descripcion.managedProperty().bind(this.descripcion.visibleProperty());
        VBox textos = new VBox(2, this.titulo, this.descripcion);
        textos.setMinWidth(0);
        textos.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(textos, Priority.ALWAYS);
        // El ícono de la sección (el mismo del menú) en un cuadro naranja: cada pantalla se reconoce de un vistazo.
        StackPane icono = new StackPane();
        icono.getStyleClass().add("pagina-icono");
        icono.managedProperty().bind(icono.visibleProperty());
        var iconoActual = MenuLateral.iconoActualProperty();
        Runnable pintarIcono = () -> {
            String literal = iconoActual.get();
            icono.setVisible(literal != null && !literal.isBlank());
            if (icono.isVisible()) {
                icono.getChildren().setAll(new org.kordamp.ikonli.javafx.FontIcon(literal));
            }
        };
        javafx.beans.value.ChangeListener<String> alCambiarIcono = (o, x, y) -> pintarIcono.run();
        iconoActual.addListener(new javafx.beans.value.WeakChangeListener<>(alCambiarIcono));
        icono.getProperties().put("alCambiarIcono", alCambiarIcono);
        pintarIcono.run();
        getChildren().add(icono);
        setSpacing(Math.max(getSpacing(), 12));
        acciones.setAlignment(Pos.CENTER_RIGHT);
        acciones.setMinWidth(Region.USE_PREF_SIZE);
        getChildren().add(textos);
        // «¿Cómo se usa?»: abre la guía de la pantalla.
        if (com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.disponible()) {
            javafx.scene.control.Button ayuda = new javafx.scene.control.Button("¿Cómo se usa?",
                    new org.kordamp.ikonli.javafx.FontIcon("mdi2h-help-circle-outline"));
            ayuda.getStyleClass().addAll("flat", "boton-ayuda-pantalla");
            ayuda.setMinWidth(Region.USE_PREF_SIZE);
            ayuda.setFocusTraversable(false);
            ayuda.setTooltip(new javafx.scene.control.Tooltip("Explica para qué sirve esta pantalla y cómo se usa"));
            ayuda.setOnAction(e -> com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.mostrarActual());
            // La primera vez en la pantalla, el botón se ofrece en lugar de que la guía tape el trabajo.
            var nueva = com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.pantallaNuevaProperty();
            Runnable pintar = () -> {
                boolean n = nueva.get();
                ayuda.setText(n ? "¿Primera vez aquí? Mira cómo se usa" : "¿Cómo se usa?");
                ayuda.getStyleClass().remove("nueva");
                if (n) {
                    ayuda.getStyleClass().add("nueva");
                }
            };
            javafx.beans.value.ChangeListener<Boolean> alCambiar = (o, x, y) -> pintar.run();
            nueva.addListener(new javafx.beans.value.WeakChangeListener<>(alCambiar));
            ayuda.getProperties().put("alCambiarNueva", alCambiar);
            pintar.run();
            getChildren().add(ayuda);
        }
        getChildren().add(acciones);
        setTitulo(titulo);
        setDescripcion(descripcion);
    }

    public EncabezadoPagina acciones(Node... nodos) {
        for (Node n : nodos) {
            if (n instanceof Region r) {
                r.setMinWidth(Region.USE_PREF_SIZE);
            }
        }
        acciones.getChildren().addAll(nodos);
        return this;
    }

    public HBox zonaAcciones() {
        return acciones;
    }

    public final void setTitulo(String texto) {
        titulo.setText(texto);
    }

    public final void setDescripcion(String texto) {
        descripcion.setText(texto == null ? "" : texto);
        descripcion.setVisible(texto != null && !texto.isBlank());
    }
}
