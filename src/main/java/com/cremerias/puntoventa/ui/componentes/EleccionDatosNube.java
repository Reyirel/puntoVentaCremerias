package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.sync.DatosPorDecidir;
import javafx.scene.control.Label;

import java.util.function.Consumer;

/** El administrador decide qué pasa con los datos viejos de una computadora que la nube ya no conoce. */
public final class EleccionDatosNube {

    private EleccionDatosNube() {
    }

    /** Conecta con lo que se eligió; {@code conservar} = juntar lo de aquí con lo de la nube. */
    @FunctionalInterface
    public interface Conectar<R> {
        R con(boolean conservar) throws Exception;
    }

    public static <R> void mostrar(Dialogos dialogos, DatosPorDecidir datos, Conectar<R> conectar, Consumer<R> listo,
                                   Runnable alCancelar) {
        Dialogo d = new Dialogo("Esta computadora tiene datos de antes", "La nube no los conoce. Tú decides qué hacer.",
                "mdi2d-database-alert-outline", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(580);
        d.setContenido(
                texto("Aquí hay " + datos.loQueHay() + ".", "texto-fuerte"),
                texto("Empezar con los de la nube: si lo de aquí eran pruebas. Esta computadora queda igual que las demás.", null),
                texto("Juntarlos: si aquí hay ventas o compras de verdad. Lo pendiente se sube a la nube y lo ven todos.", null),
                texto("En los dos casos se guarda antes una copia en la carpeta «reserva» de esta computadora.", "texto-secundario"));
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Juntarlos", "mdi2s-set-merge", () -> elegir(d, conectar, true, listo));
        d.agregarBoton("Empezar con los de la nube", "mdi2c-cloud-download-outline",
                () -> elegir(d, conectar, false, listo), "accent");
        d.setAlCancelar(() -> {
            d.cerrar();
            alCancelar.run();
        });
        dialogos.mostrar(d);
    }

    private static <R> void elegir(Dialogo d, Conectar<R> conectar, boolean conservar, Consumer<R> listo) {
        d.enviar(() -> conectar.con(conservar), r -> {
            d.cerrar();
            listo.accept(r);
        });
    }

    private static Label texto(String t, String clase) {
        Label l = new Label(t);
        l.setWrapText(true);
        if (clase != null) {
            l.getStyleClass().add(clase);
        }
        return l;
    }
}
