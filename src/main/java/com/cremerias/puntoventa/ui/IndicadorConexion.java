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
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;

/**
 * Cómo está la caja con la nube y cuántos cambios locales faltan por subir. Cada estado tiene su propio
 * ícono (no solo otro color); cuando algo no va bien, además se dice con palabras. El detalle completo
 * aparece al pasar el mouse.
 */
public class IndicadorConexion extends HBox {

    private static final PseudoClass EN_LINEA = PseudoClass.getPseudoClass("en-linea");
    private static final PseudoClass SINCRONIZANDO = PseudoClass.getPseudoClass("sincronizando");
    private static final PseudoClass SIN_CONEXION = PseudoClass.getPseudoClass("sin-conexion");
    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    private final HBox estado = new HBox();
    private final FontIcon icono = new FontIcon("mdi2c-cloud-outline");
    private final Label texto = new Label();
    private final Label pendientes = new Label();

    public IndicadorConexion(Sincronizador sincronizador) {
        this(sincronizador, null, null);
    }

    /**
     * Con {@code dialogos}, los cambios que la nube no aceptó se muestran como un aviso que se toca para ver
     * qué fue y volver a intentar. Con {@code conectar}, si la nube ya no reconoce esta caja sale el botón para
     * conectarla ahí mismo; sin él, solo se dice qué pasa.
     */
    public IndicadorConexion(Sincronizador sincronizador, com.cremerias.puntoventa.ui.componentes.Dialogos dialogos,
                             Runnable conectar) {
        getStyleClass().add("indicador-conexion");
        setSpacing(8);
        setAlignment(Pos.CENTER_LEFT);

        icono.getStyleClass().add("icono-conexion");
        // Si todo va bien basta el ícono; las palabras salen solo cuando algo necesita atención.
        texto.managedProperty().bind(texto.visibleProperty());
        estado.getStyleClass().add("estado-conexion");
        estado.getChildren().addAll(icono, texto);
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
            int n = porSubir(sincronizador);
            return String.valueOf(n);
        }, sincronizador.pendientesProperty(), sincronizador.conProblemaProperty()));
        // Una caja sin nube no sube nada: si se conecta, sus datos se cambian por los de la nube.
        pendientes.visibleProperty().bind(Bindings.createBooleanBinding(() -> porSubir(sincronizador) > 0,
                        sincronizador.pendientesProperty(), sincronizador.conProblemaProperty())
                .and(sincronizador.estadoProperty().isNotEqualTo(EstadoNube.SOLO_LOCAL)));
        pendientes.managedProperty().bind(pendientes.visibleProperty());
        Tooltip.install(pendientes, new Tooltip(
                "Cambios por subir. Están guardados de forma segura en este equipo\ny se suben a la nube en cuanto hay conexión."));
        pendientes.accessibleTextProperty().bind(pendientes.textProperty().concat(" cambios por subir"));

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

        Button porConectar = new Button("Conectar", new FontIcon("mdi2c-cloud-sync-outline"));
        porConectar.getStyleClass().addAll("problemas-subir", "flat");
        porConectar.visibleProperty().bind(sincronizador.estadoProperty().isEqualTo(EstadoNube.POR_CONECTAR)
                .and(new javafx.beans.property.SimpleBooleanProperty(conectar != null)));
        porConectar.managedProperty().bind(porConectar.visibleProperty());
        porConectar.setTooltip(new Tooltip("Conecta esta computadora con la nube. No se pierde nada."));
        porConectar.setAccessibleText("Conectar esta computadora con la nube");
        porConectar.setOnAction(e -> conectar.run());

        Button reloj = new Button(null, new FontIcon("mdi2c-clock-alert-outline"));
        reloj.getStyleClass().addAll("problemas-subir", "flat");
        reloj.textProperty().bind(Bindings.createStringBinding(
                () -> "Corrige la hora: " + desfase(sincronizador.desfaseRelojProperty().get()),
                sincronizador.desfaseRelojProperty()));
        reloj.visibleProperty().bind(Bindings.createBooleanBinding(
                () -> !sincronizador.desfaseRelojProperty().get().isZero(), sincronizador.desfaseRelojProperty()));
        reloj.managedProperty().bind(reloj.visibleProperty());
        reloj.setFocusTraversable(false);
        Tooltip porQue = new Tooltip("La fecha u hora de esta computadora está mal: las ventas quedan en otra hora o en otro día.\n"
                + "Da clic derecho en el reloj de Windows, elige «Ajustar fecha y hora» y pon la hora automática\n"
                + "(revisa también la zona horaria). El aviso se quita solo.");
        reloj.setTooltip(porQue);
        // Tocarlo muestra lo mismo que dejar el mouse encima: en pantalla táctil no hay otra forma de leerlo.
        reloj.setOnAction(e -> {
            var lugar = reloj.localToScreen(0, reloj.getHeight() + 4);
            porQue.setAutoHide(true);
            porQue.show(reloj, lugar.getX(), lugar.getY());
        });

        getChildren().addAll(estado, porConectar, reloj, pendientes, problemas);

        sincronizador.estadoProperty().addListener(new javafx.beans.value.WeakChangeListener<>(alCambiarEstado));
        actualizar(sincronizador.estadoProperty().get());
    }

    /**
     * El sincronizador vive mientras la app esté abierta y este indicador se crea en cada pantalla: escuchado
     * así, cada sesión anterior se puede soltar de la memoria.
     */
    private final javafx.beans.value.ChangeListener<EstadoNube> alCambiarEstado = (obs, antes, ahora) -> {
        actualizar(ahora);
        avisarSiVolvio(ahora);
    };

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

    static String desfase(java.time.Duration d) {
        long minutos = d.abs().toMinutes();
        String cuanto = minutos < 60 ? minutos + " min" : minutos < 48 * 60 ? minutos / 60 + " h" : minutos / (24 * 60) + " días";
        return "va " + cuanto + (d.isNegative() ? " atrasada" : " adelantada");
    }

    /** Los que solo esperan su turno; los que la nube no aceptó se cuentan aparte, no dos veces. */
    private static int porSubir(Sincronizador s) {
        return Math.max(0, s.pendientesProperty().get() - s.conProblemaProperty().get());
    }

    private void actualizar(EstadoNube nube) {
        for (PseudoClass p : List.of(EN_LINEA, SINCRONIZANDO, SIN_CONEXION, ERROR)) {
            estado.pseudoClassStateChanged(p, false);
        }
        switch (nube) {
            case SOLO_LOCAL -> texto.setText("Solo esta caja");
            case SIN_CONEXION -> {
                texto.setText("Sin internet");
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
            case POR_CONECTAR -> {
                texto.setText("Sin conectar a la nube");
                estado.pseudoClassStateChanged(ERROR, true);
            }
            case ERROR -> {
                texto.setText("La nube no responde bien");
                estado.pseudoClassStateChanged(ERROR, true);
            }
        }
        icono.setIconLiteral(switch (nube) {
            case SOLO_LOCAL -> "mdi2l-laptop";
            case SIN_CONEXION -> "mdi2w-wifi-off";
            case SINCRONIZANDO -> "mdi2c-cloud-sync-outline";
            case AL_DIA -> "mdi2c-cloud-check-outline";
            case POR_CONECTAR -> "mdi2c-cloud-off-outline";
            case ERROR -> "mdi2c-cloud-alert";
        });
        texto.setVisible(nube != EstadoNube.AL_DIA && nube != EstadoNube.SINCRONIZANDO);
        String explicacion = switch (nube) {
            case SOLO_LOCAL -> "Esta caja trabaja sin nube: todo se guarda solo en este equipo.";
            case SIN_CONEXION -> "No hay internet, pero puedes seguir vendiendo con normalidad.\n"
                    + "Todo se guarda en este equipo y se sube solo cuando vuelva la conexión.";
            case SINCRONIZANDO -> "Subiendo y bajando cambios de la nube. Puedes seguir trabajando.";
            case AL_DIA -> "Conectado a la nube: los cambios se comparten con las demás sucursales.";
            case POR_CONECTAR -> "Hay internet, pero la nube ya no reconoce esta computadora: no sube ni baja nada.\n"
                    + "Puedes seguir vendiendo; todo se guarda aquí y se sube al conectarla de nuevo.";
            case ERROR -> "La nube contestó con un error. Se vuelve a intentar solo cada pocos segundos.\n"
                    + "Puedes seguir vendiendo: nada se pierde.";
        };
        this.explicacion.set(explicacion);
        estado.setAccessibleText("Conexión: " + texto.getText() + ". " + explicacion);
    }
}
