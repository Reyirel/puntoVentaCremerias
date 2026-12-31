package com.cremerias.puntoventa.ui.componentes;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Franja de métricas en un solo panel: la principal más grande, las demás compactas y separadas
 * por líneas finas. Las métricas se crean una vez y solo cambian sus valores al recargar.
 */
public class ResumenMetricas extends HBox {

    /**
     * Quien quiere la pantalla limpia oculta los números de arriba en todas las listas a la vez; se
     * recuerda entre sesiones.
     */
    private static final javafx.beans.property.BooleanProperty OCULTO = new javafx.beans.property.SimpleBooleanProperty(false);
    private static java.util.function.Consumer<Boolean> alGuardar = x -> {
    };

    public static void configurar(boolean oculto, java.util.function.Consumer<Boolean> guardar) {
        OCULTO.set(oculto);
        alGuardar = guardar == null ? x -> {
        } : guardar;
    }

    private static final String SIEMPRE_OCULTA = "resumen.siempreOculta";

    /** Una métrica que esta pantalla no usa: queda fuera aunque se muestre el resumen. */
    public static void quitar(javafx.scene.Node metrica) {
        metrica.getProperties().put(SIEMPRE_OCULTA, Boolean.TRUE);
        metrica.setVisible(false);
        metrica.setManaged(false);
    }

    private final javafx.scene.control.Button alternar = new javafx.scene.control.Button();
    private final javafx.beans.value.ChangeListener<Boolean> alCambiar = (o, x, y) -> aplicar();

    public ResumenMetricas() {
        getStyleClass().add("resumen-metricas");
        setMinHeight(Region.USE_PREF_SIZE);
        setAlignment(Pos.CENTER_LEFT);
        setFillHeight(true);
        alternar.getStyleClass().addAll("flat", "boton-resumen");
        alternar.setMinWidth(Region.USE_PREF_SIZE);
        alternar.setOnAction(e -> {
            OCULTO.set(!OCULTO.get());
            alGuardar.accept(OCULTO.get());
        });
        getChildren().add(alternar);
        OCULTO.addListener(new javafx.beans.value.WeakChangeListener<>(alCambiar));
        aplicar();
    }

    private void aplicar() {
        boolean oculto = OCULTO.get();
        for (javafx.scene.Node n : getChildren()) {
            if (n instanceof Metrica) { // las rayas siguen a su métrica
                boolean ver = !oculto && !Boolean.TRUE.equals(n.getProperties().get(SIEMPRE_OCULTA));
                n.setVisible(ver);
                n.setManaged(ver);
            }
        }
        alternar.setText(oculto ? "Ver resumen" : null);
        alternar.setGraphic(new org.kordamp.ikonli.javafx.FontIcon(oculto ? "mdi2c-chevron-down" : "mdi2e-eye-off-outline"));
        alternar.setTooltip(new javafx.scene.control.Tooltip(oculto ? "Mostrar los números de arriba" : "Ocultar resumen"));
        alternar.setAccessibleText(oculto ? "Ver resumen" : "Ocultar resumen");
        pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("oculto"), oculto);
    }

    /** Quita los números para volver a ponerlos; el botón de ocultar se queda (sin él, agregar fallaba). */
    public void limpiar() {
        getChildren().retainAll(java.util.List.of(alternar));
    }

    public Metrica agregar(String etiqueta) {
        int i = getChildren().indexOf(alternar);
        Metrica m = new Metrica(etiqueta);
        if (i > 0) {
            Region separador = new Region();
            separador.getStyleClass().add("metrica-separador");
            getChildren().add(i++, separador);
            // La métrica que no se usa se va con su raya: antes quedaba la raya suelta.
            m.visibleProperty().addListener((o, x, ver) -> {
                separador.setVisible(ver);
                separador.setManaged(ver);
            });
        }
        getChildren().add(i, m);
        aplicar();
        return m;
    }

    /** Una métrica: etiqueta, valor y una línea opcional de contexto. */
    public static final class Metrica extends VBox {

        private static final String[] TONOS = {"tono-peligro", "tono-aviso", "tono-exito"};

        private final Label valor = new Label("—");
        private final Label contexto = new Label();
        private final FontIcon icono = new FontIcon();
        private final Label etiqueta;

        private Metrica(String texto) {
            getStyleClass().add("metrica");
            etiqueta = new Label(texto);
            etiqueta.getStyleClass().add("metrica-etiqueta");
            valor.getStyleClass().add("metrica-valor");
            valor.setMinWidth(Region.USE_PREF_SIZE);
            contexto.getStyleClass().add("metrica-contexto");
            contexto.managedProperty().bind(contexto.visibleProperty());
            contexto.setVisible(false);
            icono.managedProperty().bind(icono.visibleProperty());
            icono.setVisible(false);
            // Lo que importa es la lista de abajo: si la explicación no cabe usa dos renglones, no más, y
            // nunca se acorta el número.
            contexto.setMinWidth(0);
            contexto.setWrapText(true);
            contexto.setMaxHeight(36);
            etiqueta.setMinWidth(0);
            HBox fila = new HBox(7, valor, icono, contexto);
            fila.setAlignment(Pos.BASELINE_LEFT);
            setMaxWidth(Double.MAX_VALUE);
            getChildren().addAll(etiqueta, fila);
        }

        /**
         * La tarjeta responde al clic (o Enter/espacio con el teclado): por ejemplo, filtra la tabla
         * para ver solo lo que cuenta. {@code ayuda} dice qué hace, para el cursor y el lector de pantalla.
         */
        public Metrica alPulsar(String ayuda, Runnable accion) {
            getStyleClass().add("metrica-accion");
            setFocusTraversable(true);
            setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
            setAccessibleText(etiqueta.getText() + ": " + ayuda);
            javafx.scene.control.Tooltip.install(this, new javafx.scene.control.Tooltip(ayuda));
            setOnMouseClicked(e -> accion.run());
            setOnKeyPressed(e -> {
                if (e.getCode() == javafx.scene.input.KeyCode.ENTER || e.getCode() == javafx.scene.input.KeyCode.SPACE) {
                    e.consume();
                    accion.run();
                }
            });
            return this;
        }

        public Metrica principal() {
            getStyleClass().add("principal");
            return this;
        }

        public Metrica setValor(String texto) {
            Cifras.poner(valor, texto);
            return this;
        }

        /** Un conteo, con separador de miles. */
        public Metrica setValor(long cuantos) {
            return setValor(Texto.numero(cuantos));
        }

        public Metrica setContexto(String texto) {
            contexto.setText(texto == null ? "" : texto);
            // Angosto baja de renglón entre palabras, nunca a media palabra («Gen eral»).
            contexto.setMinWidth(texto == null ? 0 : java.util.Arrays.stream(texto.split(" "))
                    .mapToInt(String::length).max().orElse(0) * 7.5);
            contexto.setVisible(texto != null && !texto.isBlank());
            return this;
        }

        /** Tono de alerta con un ícono que lo acompaña (no solo color). {@code null} = normal. */
        public Metrica setTono(Etiqueta.Tono tono) {
            getStyleClass().removeAll(TONOS);
            if (tono == null || tono == Etiqueta.Tono.NEUTRO) {
                icono.setVisible(false);
                return this;
            }
            switch (tono) {
                case PELIGRO -> {
                    getStyleClass().add("tono-peligro");
                    icono.setIconLiteral("mdi2a-alert-circle-outline");
                }
                case AVISO -> {
                    getStyleClass().add("tono-aviso");
                    icono.setIconLiteral("mdi2a-alert-outline");
                }
                default -> {
                    getStyleClass().add("tono-exito");
                    icono.setIconLiteral("mdi2c-check-circle-outline");
                }
            }
            icono.setVisible(true);
            return this;
        }
    }
}
