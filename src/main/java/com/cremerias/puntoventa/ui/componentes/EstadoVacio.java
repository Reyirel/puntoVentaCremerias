package com.cremerias.puntoventa.ui.componentes;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Lo que se ve cuando no hay datos que mostrar: sin registros, sin resultados para los filtros,
 * un error recuperable o mientras se carga. Siempre dice qué pasó y, si se puede, qué hacer.
 * En una ventana baja se sacrifica el ícono, nunca el texto ni el botón.
 */
public class EstadoVacio extends VBox {

    /** Alto del círculo del ícono (igual que en la hoja de estilos). */
    private static final double ALTO_ICONO = 48;

    private final Label titulo = new Label();
    private final Label texto = new Label();
    private final HBox acciones = new HBox(8);
    private final StackPane icono;

    public EstadoVacio(String literalIcono, String titulo, String texto) {
        getStyleClass().add("estado-vacio");
        setAlignment(Pos.CENTER);
        setMaxWidth(440);
        icono = new StackPane(new FontIcon(literalIcono));
        icono.getStyleClass().add("estado-vacio-icono");
        // Es lo único que se puede encoger: si no cabe entero, mejor no se dibuja.
        icono.heightProperty().addListener((o, antes, alto) -> icono.setVisible(alto.doubleValue() >= ALTO_ICONO));
        this.titulo.getStyleClass().add("estado-vacio-titulo");
        this.titulo.setWrapText(true);
        this.titulo.setMinHeight(Region.USE_PREF_SIZE);
        this.texto.getStyleClass().add("estado-vacio-texto");
        this.texto.setWrapText(true);
        this.texto.setMinHeight(Region.USE_PREF_SIZE);
        acciones.setMinHeight(Region.USE_PREF_SIZE);
        acciones.setAlignment(Pos.CENTER);
        acciones.managedProperty().bind(acciones.visibleProperty());
        acciones.setVisible(false);
        this.texto.managedProperty().bind(this.texto.visibleProperty());
        getChildren().addAll(icono, this.titulo, this.texto, acciones);
        setTextos(titulo, texto);
    }

    public final void setTextos(String titulo, String texto) {
        this.titulo.setText(titulo);
        this.texto.setText(texto == null ? "" : texto);
        this.texto.setVisible(texto != null && !texto.isBlank());
    }

    public EstadoVacio accion(String textoBoton, String literalIcono, Runnable accion) {
        Button b = new Button(textoBoton, literalIcono == null ? null : new FontIcon(literalIcono));
        b.setOnAction(e -> accion.run());
        acciones.getChildren().add(b);
        acciones.setVisible(true);
        return this;
    }

    /** Los pasos para empezar, numerados y en una fila: quien llega por primera vez sabe qué sigue. */
    public EstadoVacio pasos(String... pasos) {
        javafx.scene.layout.FlowPane fila = new javafx.scene.layout.FlowPane(8, 8);
        fila.getStyleClass().add("estado-vacio-pasos");
        fila.setMinHeight(Region.USE_PREF_SIZE);
        for (int i = 0; i < pasos.length; i++) {
            Label numero = new Label(String.valueOf(i + 1));
            numero.getStyleClass().add("guia-etapa-numero");
            HBox paso = new HBox(numero, new Label(pasos[i]));
            paso.getStyleClass().add("estado-vacio-paso");
            fila.getChildren().add(paso);
        }
        setMaxWidth(720);
        getChildren().add(getChildren().indexOf(acciones), fila);
        return this;
    }

    public EstadoVacio compacto() {
        getStyleClass().add("compacto");
        return this;
    }

    public EstadoVacio tono(String clase) {
        getStyleClass().add(clase);
        return this;
    }

    /** "No encontramos productos con estos filtros." + Limpiar filtros. */
    public static EstadoVacio sinResultados(String titulo, Runnable limpiar) {
        EstadoVacio e = new EstadoVacio("mdi2f-filter-remove-outline", titulo,
                "Prueba con otra búsqueda o quita algún filtro.");
        if (limpiar != null) {
            e.accion("Limpiar filtros", "mdi2f-filter-off-outline", limpiar);
        }
        return e;
    }

    /** "No se pudo cargar…" + Reintentar. */
    public static EstadoVacio error(String titulo, String detalle, Runnable reintentar) {
        EstadoVacio e = new EstadoVacio("mdi2a-alert-circle-outline", titulo, detalle);
        e.tono("error");
        if (reintentar != null) {
            e.accion("Reintentar", "mdi2r-refresh", reintentar);
        }
        return e;
    }

    /**
     * Carga en curso: renglones en gris con la forma de la tabla que viene y el nombre de lo que
     * se está cargando (ver {@link Esqueleto}).
     */
    public static VBox cargando(String mensaje) {
        return Esqueleto.renglones(mensaje);
    }
}
