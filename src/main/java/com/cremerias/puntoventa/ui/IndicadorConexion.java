package com.cremerias.puntoventa.ui;

import com.cremerias.puntoventa.sync.EstadoNube;
import com.cremerias.puntoventa.sync.Sincronizador;
import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;

/**
 * Cómo está la caja con la nube y cuántos cambios locales faltan por subir. El estado se dice con
 * texto; el punto de color solo lo refuerza. El detalle completo aparece al pasar el mouse.
 */
public class IndicadorConexion extends HBox {

    private static final PseudoClass EN_LINEA = PseudoClass.getPseudoClass("en-linea");
    private static final PseudoClass SINCRONIZANDO = PseudoClass.getPseudoClass("sincronizando");
    private static final PseudoClass SIN_CONEXION = PseudoClass.getPseudoClass("sin-conexion");
    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    private final HBox estado = new HBox();
    private final Label texto = new Label();
    private final Label pendientes = new Label();

    public IndicadorConexion(Sincronizador sincronizador) {
        this(sincronizador, null);
    }

    /**
     * Con {@code dialogos}, los cambios que la nube no aceptó se muestran como un aviso que se toca para ver
     * qué fue y volver a intentar.
     */
    public IndicadorConexion(Sincronizador sincronizador, com.cremerias.puntoventa.ui.componentes.Dialogos dialogos) {
        getStyleClass().add("indicador-conexion");
        setSpacing(8);
        setAlignment(Pos.CENTER_LEFT);

        Circle punto = new Circle(4);
        punto.getStyleClass().add("punto-estado");
        estado.getStyleClass().add("estado-conexion");
        estado.getChildren().addAll(punto, texto);
        // Primero qué significa el estado para quien atiende (¿puedo seguir vendiendo?); debajo, el detalle técnico.
        Tooltip ayudaEstado = new Tooltip();
        ayudaEstado.setWrapText(true);
        ayudaEstado.setMaxWidth(360);
        ayudaEstado.textProperty().bind(Bindings.createStringBinding(() -> {
            String d = sincronizador.detalleProperty().get();
            return d == null || d.isBlank() || d.equals(explicacion.get()) ? explicacion.get()
                    : explicacion.get() + "\n\n" + d;
        }, explicacion, sincronizador.detalleProperty()));
        Tooltip.install(estado, ayudaEstado);

        pendientes.setGraphic(new FontIcon("mdi2c-cloud-upload-outline"));
        pendientes.getStyleClass().add("pendientes-subir");
        pendientes.textProperty().bind(Bindings.createStringBinding(() -> {
            int n = sincronizador.pendientesProperty().get();
            return n == 1 ? "1 cambio por subir" : n + " cambios por subir";
        }, sincronizador.pendientesProperty()));
        // Una caja sin nube no sube nada: si se conecta, sus datos se cambian por los de la nube.
        pendientes.visibleProperty().bind(sincronizador.pendientesProperty().greaterThan(0)
                .and(sincronizador.estadoProperty().isNotEqualTo(EstadoNube.SOLO_LOCAL)));
        pendientes.managedProperty().bind(pendientes.visibleProperty());
        Tooltip.install(pendientes, new Tooltip(
                "Guardados de forma segura en este equipo.\nSe suben a la nube en cuanto hay conexión."));

        Button problemas = new Button();
        problemas.setGraphic(new FontIcon("mdi2c-cloud-alert"));
        problemas.getStyleClass().addAll("problemas-subir", "flat");
        problemas.textProperty().bind(Bindings.createStringBinding(() -> {
            int n = sincronizador.conProblemaProperty().get();
            return n == 1 ? "1 cambio no se pudo subir" : n + " cambios no se pudieron subir";
        }, sincronizador.conProblemaProperty()));
        problemas.visibleProperty().bind(sincronizador.conProblemaProperty().greaterThan(0)
                .and(sincronizador.estadoProperty().isNotEqualTo(EstadoNube.SOLO_LOCAL)));
        problemas.managedProperty().bind(problemas.visibleProperty());
        problemas.setTooltip(new Tooltip("Tócalo para ver qué fue y volver a intentar. No se pierde nada."));
        problemas.setFocusTraversable(dialogos != null);
        problemas.setOnAction(e -> {
            if (dialogos != null) {
                com.cremerias.puntoventa.ui.componentes.DialogoCambiosSinSubir.mostrar(dialogos, sincronizador);
            }
        });

        getChildren().addAll(estado, pendientes, problemas);

        sincronizador.estadoProperty().addListener((obs, antes, ahora) -> {
            actualizar(ahora);
            avisarSiVolvio(ahora);
        });
        actualizar(sincronizador.estadoProperty().get());
    }

    private final javafx.beans.property.StringProperty explicacion = new javafx.beans.property.SimpleStringProperty("");

    /** Un corte más corto que esto ni se nota: no se avisa que volvió. */
    private static final long CORTE_NS = java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
    private Long sinConexionDesde;

    /** Al volver la conexión se dice una vez, para que nadie se quede con la duda de si se subió lo suyo. */
    private void avisarSiVolvio(EstadoNube nube) {
        if (nube == EstadoNube.SIN_CONEXION) {
            if (sinConexionDesde == null) {
                sinConexionDesde = System.nanoTime();
            }
        } else if (nube == EstadoNube.AL_DIA && sinConexionDesde != null) {
            boolean seNoto = System.nanoTime() - sinConexionDesde > CORTE_NS;
            sinConexionDesde = null;
            if (seNoto) {
                com.cremerias.puntoventa.ui.componentes.Avisos.de(this).ifPresent(a ->
                        a.exito("Volvió la conexión. Lo que se guardó en esta caja ya se está compartiendo."));
            }
        }
    }

    private void actualizar(EstadoNube nube) {
        for (PseudoClass p : List.of(EN_LINEA, SINCRONIZANDO, SIN_CONEXION, ERROR)) {
            estado.pseudoClassStateChanged(p, false);
        }
        switch (nube) {
            case SOLO_LOCAL -> texto.setText("Sin nube · solo esta caja");
            case SIN_CONEXION -> {
                texto.setText("Sin conexión · trabajo local");
                estado.pseudoClassStateChanged(SIN_CONEXION, true);
            }
            case SINCRONIZANDO -> {
                texto.setText("Subiendo cambios…");
                estado.pseudoClassStateChanged(SINCRONIZANDO, true);
            }
            case AL_DIA -> {
                texto.setText("En línea");
                estado.pseudoClassStateChanged(EN_LINEA, true);
            }
            case ERROR -> {
                texto.setText("Hay cambios sin subir");
                estado.pseudoClassStateChanged(ERROR, true);
            }
        }
        String explicacion = switch (nube) {
            case SOLO_LOCAL -> "Esta caja trabaja sin nube: todo se guarda solo en este equipo.";
            case SIN_CONEXION -> "No hay internet, pero puedes seguir vendiendo con normalidad.\n"
                    + "Todo se guarda en este equipo y se sube solo cuando vuelva la conexión.";
            case SINCRONIZANDO -> "Subiendo y bajando cambios de la nube. Puedes seguir trabajando.";
            case AL_DIA -> "Conectado a la nube: los cambios se comparten con las demás sucursales.";
            case ERROR -> "La nube no aceptó algunos cambios. Se reintentan solos; toca el aviso naranja para ver cuáles.\n"
                    + "Puedes seguir vendiendo: nada se pierde.";
        };
        this.explicacion.set(explicacion);
        estado.setAccessibleText("Conexión: " + texto.getText() + ". " + explicacion);
    }
}
