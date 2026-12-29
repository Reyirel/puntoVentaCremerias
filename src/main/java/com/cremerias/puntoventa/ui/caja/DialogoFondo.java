package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import java.util.function.LongConsumer;
import javafx.scene.control.Label;

/** Al empezar el turno: cuánto dinero hay en el cajón para dar cambio. Sale con lo de la última vez ya escrito. */
final class DialogoFondo {

    /** Más que esto casi seguro es un código escaneado o un cero de más. */
    private static final long FONDO_RARO = 2_000_000;

    private DialogoFondo() {
    }

    static void mostrar(Dialogos dialogos, long ultimo, LongConsumer alAnotar) {
        Dialogo d = new Dialogo("¿Con cuánto empiezas?", "El dinero que ya hay en el cajón para dar cambio.",
                "mdi2c-cash-multiple", Dialogo.Tono.ACENTO);
        CampoDinero monto = new CampoDinero();
        monto.setId("fondo-monto");
        monto.setPromptText("0.00");
        monto.setAccessibleText("Dinero para dar cambio");
        if (ultimo > 0) {
            monto.setCentavos(ultimo);
        }
        Label nota = new Label(ultimo > 0 ? "Es lo de la última vez. Cuéntalo y corrígelo si cambió."
                : "Cuéntalo antes de empezar: así tu corte sale bien.");
        nota.getStyleClass().add("texto-ayuda");
        nota.setWrapText(true);
        Label error = new Label();
        error.getStyleClass().add("texto-error");
        error.setWrapText(true);
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);
        monto.textProperty().addListener((o, a, b) -> error.setVisible(false));
        d.setContenido(monto, nota, error);
        Runnable aceptar = () -> {
            long valor = monto.centavosOCero();
            if (valor <= 0 || valor > FONDO_RARO) {
                error.setText(valor <= 0 ? "Escribe cuánto hay, o pulsa «Empiezo sin cambio»."
                        : "Es demasiado dinero para dar cambio: revisa lo que escribiste.");
                error.setVisible(true);
                monto.requestFocus();
                return;
            }
            d.cerrar();
            alAnotar.accept(valor);
        };
        d.agregarBoton("Empiezo sin cambio", null, d::cerrar, "flat");
        d.agregarBoton("Empezar", "mdi2c-check", aceptar, "accent");
        // Sin X: cerrarla era empezar en cero sin darse cuenta, y el corte salía mal.
        d.setAlConfirmar(aceptar);
        d.setFocoInicial(monto);
        dialogos.mostrar(d);
    }
}
