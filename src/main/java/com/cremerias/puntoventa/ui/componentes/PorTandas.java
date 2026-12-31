package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.AnimationTimer;

import java.util.List;
import java.util.function.Consumer;

/**
 * Dibuja una lista larga sin trabar la pantalla: los primeros renglones salen de inmediato y los demás, unos cuantos
 * en cada cuadro. Con cientos de productos la ventana abre igual de rápido que con diez.
 */
public final class PorTandas {

    private static final int PRIMEROS = 40;
    private static final int POR_CUADRO = 12;

    private AnimationTimer reloj;
    private Runnable siguiente;
    private int van;
    private int total;

    /** Empieza de nuevo; lo que faltara de la lista anterior ya no se dibuja. */
    public <T> void dibujar(List<T> renglones, Consumer<T> uno) {
        cancelar();
        List<T> lista = List.copyOf(renglones);
        van = 0;
        total = lista.size();
        siguiente = () -> uno.accept(lista.get(van++));
        avanzar(PRIMEROS);
        if (van < total) {
            reloj = new AnimationTimer() {
                @Override
                public void handle(long ahora) {
                    avanzar(POR_CUADRO);
                }
            };
            reloj.start();
        }
    }

    /** Lo que falte, de una vez: antes de quitar o agregar un renglón la lista tiene que estar completa. */
    public void terminar() {
        avanzar(Integer.MAX_VALUE);
    }

    public void cancelar() {
        if (reloj != null) {
            reloj.stop();
            reloj = null;
        }
        van = total;
    }

    private void avanzar(int cuantos) {
        for (int i = 0; i < cuantos && van < total; i++) {
            siguiente.run();
        }
        if (van >= total) {
            cancelar();
        }
    }
}
