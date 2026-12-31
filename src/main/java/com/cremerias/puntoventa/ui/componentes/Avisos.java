package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Notificaciones del resultado de una acción (esquina inferior derecha). Desaparecen solas; las que
 * traen una acción duran más. Pasar el mouse encima las detiene mientras se leen.
 */
public class Avisos {

    private static final Duration DURACION = Duration.seconds(6);
    /** Uno largo dura más: unas 12 letras por segundo, para quien lee despacio. */
    private static final double LETRAS_POR_SEGUNDO = 12;
    private static final Duration DURACION_CON_ACCION = Duration.seconds(12);
    private static final Duration DURACION_ERROR = Duration.seconds(12);
    private static final int MAXIMO = 4;

    private final VBox contenedor = new VBox(10);
    private double margenInferior = 24;
    private boolean sobreDialogo;
    private boolean unoALaVez;

    public Avisos() {
        contenedor.getStyleClass().add("avisos");
        contenedor.setAlignment(Pos.BOTTOM_RIGHT);
        contenedor.setPickOnBounds(false);
        contenedor.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        contenedor.setViewOrder(-100);
        StackPane.setAlignment(contenedor, Pos.BOTTOM_RIGHT);
        setMargenInferior(24);
        contenedor.getProperties().put(Avisos.class, this);
        contenedor.getChildren().addListener((javafx.beans.Observable o) -> mostrarLosQueTocan());
    }

    /** Los avisos de la ventana donde está {@code nodo} (para componentes que no los reciben). */
    public static java.util.Optional<Avisos> de(javafx.scene.Node nodo) {
        if (nodo == null || nodo.getScene() == null) {
            return java.util.Optional.empty();
        }
        javafx.scene.Node c = nodo.getScene().getRoot().lookup(".avisos");
        return c == null ? java.util.Optional.empty()
                : java.util.Optional.ofNullable((Avisos) c.getProperties().get(Avisos.class));
    }

    public VBox contenedor() {
        return contenedor;
    }

    /** En la caja los avisos suben por encima del botón «Cobrar». */
    public void setMargenInferior(double margen) {
        margenInferior = margen;
        colocar();
    }

    /** En la caja el aviso nuevo quita al anterior, para no tapar «Cobrar»; los de error se quedan hasta su hora. */
    public void setUnoALaVez(boolean unoALaVez) {
        this.unoALaVez = unoALaVez;
    }

    /**
     * Con un diálogo abierto los avisos pasan a la izquierda, por encima del pie: a la derecha taparían sus botones («Surtir»,
     * «Cobrar»…), hasta abajo «Cancelar», y arriba la X y los totales.
     */
    public void setSobreDialogo(boolean sobreDialogo) {
        if (this.sobreDialogo != sobreDialogo) {
            this.sobreDialogo = sobreDialogo;
            // Lo que solo informaba de antes espera a que se cierre la ventana: abajo tapaba sus botones.
            contenedor.getChildren().stream().filter(n -> n.getStyleClass().contains("info"))
                    .forEach(n -> n.getProperties().put(ESPERA, sobreDialogo));
            mostrarLosQueTocan();
            colocar();
        }
    }

    /** Con una ventana abierta se ve solo el último: dos encimados tapaban los botones de las ventanas chicas. */
    private void mostrarLosQueTocan() {
        boolean yaHayUno = false;
        for (int i = contenedor.getChildren().size() - 1; i >= 0; i--) {
            javafx.scene.Node n = contenedor.getChildren().get(i);
            boolean seVe = !sobreDialogo || !yaHayUno && !Boolean.TRUE.equals(n.getProperties().get(ESPERA));
            yaHayUno |= seVe;
            n.setVisible(seVe);
            n.setManaged(seVe);
        }
    }

    private void colocar() {
        Pos pos = sobreDialogo ? Pos.BOTTOM_LEFT : Pos.BOTTOM_RIGHT;
        contenedor.setAlignment(pos);
        StackPane.setAlignment(contenedor, pos);
        StackPane.setMargin(contenedor, sobreDialogo ? new Insets(0, 0, 96, 24) : new Insets(0, 24, margenInferior, 0));
    }

    public void exito(String mensaje) {
        mostrar(mensaje, "mdi2c-check-circle-outline", "exito", null, null, DURACION);
    }

    public void info(String mensaje) {
        mostrar(mensaje, "mdi2i-information-outline", "info", null, null, DURACION);
    }

    /** Aviso que reemplaza al anterior con la misma clave (p. ej. al cambiar varias veces el tamaño). */
    public void infoUnico(String clave, String mensaje) {
        quitar(clave);
        mostrar(mensaje, "mdi2i-information-outline", "info", null, null, DURACION);
        contenedor.getChildren().getLast().getProperties().put(CLAVE, clave);
    }

    public void advertencia(String mensaje) {
        mostrar(mensaje, "mdi2a-alert-outline", "advertencia", null, null, DURACION_CON_ACCION);
    }

    /** Advertencia que se quita con {@link #quitar} cuando aquello de lo que habla ya no está en pantalla. */
    public void advertenciaDe(String clave, String mensaje) {
        quitar(clave);
        advertencia(mensaje);
        contenedor.getChildren().getLast().getProperties().put(CLAVE, clave);
    }

    public void quitar(String clave) {
        contenedor.getChildren().removeIf(n -> clave.equals(n.getProperties().get(CLAVE)));
    }

    public void error(String mensaje) {
        mostrar(mensaje, "mdi2a-alert-circle-outline", "error", null, null, DURACION_ERROR);
    }

    /** Aviso con un botón (ej. "Ver", "Deshacer"). */
    public void conAccion(String mensaje, String textoAccion, Runnable accion) {
        mostrar(mensaje, "mdi2i-information-outline", "info", textoAccion, accion, DURACION_CON_ACCION);
    }

    public void errorConAccion(String mensaje, String textoAccion, Runnable accion) {
        mostrar(mensaje, "mdi2a-alert-circle-outline", "error", textoAccion, accion, DURACION_ERROR);
    }

    /** Los de error ya se leyeron: al empezar otra cosa solo tapan. */
    public void quitarErrores() {
        contenedor.getChildren().removeIf(n -> n.getStyleClass().contains("error"));
    }

    private static final String CLAVE = "aviso.clave";
    private static final String ESPERA = "aviso.espera";
    private static final String DESHACER = "Deshacer";

    /** Ctrl+Z: lo mismo que «Deshacer» en el aviso más reciente que lo ofrece. Falso si no hay ninguno. */
    public boolean deshacer() {
        for (int i = contenedor.getChildren().size() - 1; i >= 0; i--) {
            if (contenedor.getChildren().get(i).getProperties().get(DESHACER) instanceof Button boton) {
                boton.fire();
                return true;
            }
        }
        return false;
    }

    private void mostrar(String mensaje, String icono, String tono, String textoAccion, Runnable accion,
                         Duration duracion) {
        Label texto = new Label(mensaje);
        texto.getStyleClass().add("notificacion-texto");
        texto.setWrapText(true);
        texto.setMinWidth(0);
        VBox cuerpo = new VBox(8, texto);
        cuerpo.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(cuerpo, Priority.ALWAYS);

        HBox aviso = new HBox(10);
        aviso.getStyleClass().addAll("notificacion", tono);
        aviso.setAccessibleRole(AccessibleRole.TEXT);
        aviso.setAccessibleText(mensaje);
        Runnable quitar = () -> contenedor.getChildren().remove(aviso);

        if (textoAccion != null) {
            aviso.getStyleClass().add("con-accion");
            Button boton = new Button(textoAccion);
            boton.getStyleClass().addAll("small", "flat", "accent");
            boton.setOnAction(e -> {
                quitar.run();
                accion.run();
            });
            if (DESHACER.equals(textoAccion)) {
                aviso.getProperties().put(DESHACER, boton);
                boton.setTooltip(new Tooltip("También con Ctrl + Z"));
            }
            HBox acciones = new HBox(boton);
            acciones.setTranslateX(-10);
            cuerpo.getChildren().add(acciones);
        }
        Button cerrar = new Button(null, new FontIcon("mdi2c-close"));
        cerrar.getStyleClass().addAll("flat", "boton-icono");
        cerrar.setAccessibleText("Cerrar aviso");
        cerrar.setTooltip(new Tooltip("Cerrar"));
        cerrar.setOnAction(e -> quitar.run());
        cerrar.setFocusTraversable(false);
        aviso.getChildren().addAll(tono.equals("exito") ? new Palomita(20) : new FontIcon(icono), cuerpo, cerrar);

        if (unoALaVez) {
            contenedor.getChildren().removeIf(n -> !n.getStyleClass().contains("error")
                    && !n.getStyleClass().contains("advertencia") || tono.equals("error") || tono.equals("advertencia"));
        }
        contenedor.getChildren().add(aviso);
        if (contenedor.getChildren().size() > MAXIMO) {
            contenedor.getChildren().removeFirst();
        }
        Diseno.entrarDesdeAbajo(aviso);

        PauseTransition espera = new PauseTransition(Duration.seconds(Math.max(duracion.toSeconds(),
                mensaje.length() / LETRAS_POR_SEGUNDO)));
        espera.setOnFinished(e -> {
            if (Diseno.movimientoReducido()) {
                quitar.run();
                return;
            }
            FadeTransition salida = new FadeTransition(Diseno.MOVIMIENTO, aviso);
            salida.setToValue(0);
            salida.setOnFinished(f -> quitar.run());
            salida.play();
        });
        aviso.setOnMouseEntered(e -> espera.pause());
        aviso.setOnMouseExited(e -> espera.play());
        espera.play();
    }
}
