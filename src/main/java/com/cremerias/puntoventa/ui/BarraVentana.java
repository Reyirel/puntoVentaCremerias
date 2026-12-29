package com.cremerias.puntoventa.ui;

import com.sun.jna.Function;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * La barra de arriba de la ventana con los colores del sistema. Sigue siendo la de Windows (mover, acomodar a un lado,
 * maximizar), solo se le pide otro color. Windows 11 lo permite; en uno más viejo se queda como estaba.
 */
final class BarraVentana {

    private static final Logger log = LoggerFactory.getLogger(BarraVentana.class);

    // Atributos de DwmSetWindowAttribute.
    private static final int MODO_OSCURO = 20;
    private static final int COLOR_BORDE = 34;
    private static final int COLOR_BARRA = 35;
    private static final int COLOR_TEXTO = 36;

    private BarraVentana() {
    }

    /** Ícono de la ventana y la barra de tareas (en lugar del genérico de Java). */
    static void icono(Stage stage) {
        if (!stage.getIcons().isEmpty()) {
            return;
        }
        for (int tam : new int[] {16, 24, 32, 48, 64, 128, 256}) {
            var in = BarraVentana.class.getResourceAsStream("/com/cremerias/puntoventa/icons/icon-" + tam + ".png");
            if (in != null) {
                stage.getIcons().add(new Image(in));
            }
        }
    }

    /** Se puede llamar las veces que haga falta (al mostrarse la ventana, al cambiar de tema). */
    static void pintar(Stage stage, boolean oscuro) {
        if (!stage.isShowing() || !System.getProperty("os.name", "").startsWith("Windows")) {
            return;
        }
        try {
            Pointer ventana = ventana(stage.getTitle());
            if (ventana == null) {
                return;
            }
            poner(ventana, MODO_OSCURO, oscuro ? 1 : 0);
            poner(ventana, COLOR_BARRA, color(oscuro ? 0x1B1F25 : 0xB45309));
            poner(ventana, COLOR_TEXTO, color(oscuro ? 0xE5E8EC : 0xFFFFFF));
            poner(ventana, COLOR_BORDE, color(oscuro ? 0x7A4B22 : 0xB45309));
        } catch (Throwable e) {
            // Es solo un adorno: si la librería no carga, la caja funciona igual.
            log.debug("No se pudo pintar la barra de la ventana", e);
        }
    }

    /** Si en Windows se apagaron los «efectos de animación» (Accesibilidad), la caja también se queda quieta. */
    static boolean windowsSinAnimaciones() {
        if (!System.getProperty("os.name", "").startsWith("Windows")) {
            return false;
        }
        try {
            IntByReference encendidas = new IntByReference(1);
            int obtenerAnimaciones = 0x1042; // SPI_GETCLIENTAREAANIMATION
            int bien = Function.getFunction("user32", "SystemParametersInfoW")
                    .invokeInt(new Object[] {obtenerAnimaciones, 0, encendidas, 0});
            return bien != 0 && encendidas.getValue() == 0;
        } catch (Throwable e) {
            log.debug("No se pudo leer el ajuste de animaciones de Windows", e);
            return false;
        }
    }

    /** La ventana de este programa con ese título (otro programa podría tener uno igual). */
    private static Pointer ventana(String titulo) {
        Function buscar = Function.getFunction("user32", "FindWindowExW");
        Function dueno = Function.getFunction("user32", "GetWindowThreadProcessId");
        Pointer v = null;
        do {
            v = buscar.invokePointer(new Object[] {null, v, null, new WString(titulo)});
            if (v != null) {
                IntByReference proceso = new IntByReference();
                dueno.invokeInt(new Object[] {v, proceso});
                if (proceso.getValue() == ProcessHandle.current().pid()) {
                    return v;
                }
            }
        } while (v != null);
        return null;
    }

    private static void poner(Pointer ventana, int atributo, int valor) {
        Function.getFunction("dwmapi", "DwmSetWindowAttribute")
                .invokeInt(new Object[] {ventana, atributo, new IntByReference(valor), 4});
    }

    /** Windows guarda el color al revés: azul, verde, rojo. */
    static int color(int rgb) {
        return (rgb & 0xFF) << 16 | rgb & 0xFF00 | rgb >> 16 & 0xFF;
    }
}
