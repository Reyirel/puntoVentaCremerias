package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.sync.Apartados;
import com.cremerias.puntoventa.sync.Sincronizador;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Antes de guardar algo que mueve mercancía o dinero, lo aparta en la nube: si otra computadora ya lo está haciendo, se
 * dice en vez de hacerlo dos veces. Sin internet no se puede saber y se pregunta; sin nube no hay con quién chocar.
 */
public final class UnaSolaComputadora {

    private UnaSolaComputadora() {
    }

    /**
     * @param d       el diálogo donde se está guardando; {@code null} si no hay ninguno abierto
     * @param claves  lo que se va a guardar; vacío si no hay nada que otra computadora pudiera estar haciendo
     * @param soloAqui nadie más lo conoce todavía (nació aquí y no ha subido): sin internet no hace falta preguntar
     * @param accion  cómo se llama lo que se hace, para el botón: «Surtir»
     * @param doble   qué pasa si se hace dos veces: «la mercancía sale dos veces del almacén»
     */
    public static void revisar(Sincronizador nube, Dialogos dialogos, Dialogo d, List<String> claves, BooleanSupplier soloAqui, String accion,
                        String doble, Runnable seguir) {
        if (claves.isEmpty()) {
            seguir.run();
            return;
        }
        Callable<Apartados.Apartado> apartar = () -> {
            Apartados.Apartado r = nube.apartarTodos(claves);
            return r.estado() == Apartados.Apartado.Estado.SIN_COMPROBAR && soloAqui.getAsBoolean()
                    ? new Apartados.Apartado(Apartados.Apartado.Estado.SIN_NUBE, null) : r;
        };
        Consumer<Apartados.Apartado> decidir = r -> {
            switch (r.estado()) {
                case DE_OTRA_CAJA -> {
                    nube.revisarAhora();
                    DialogoConfirmacion.mostrar(dialogos, "Ya lo están haciendo en otra computadora",
                            r.otraCaja() + " empezó primero. Regresa y espera unos segundos: cuando termine, la lista se "
                                    + "actualiza sola.\n\nSi lo haces también aquí, " + doble + ". Hazlo solo si allá no se "
                                    + "guardó y ya no lo van a hacer.", accion + " de todos modos", true, seguir);
                }
                case SIN_COMPROBAR -> DialogoConfirmacion.mostrar(dialogos, "No hay internet",
                        "No se puede ver si otra computadora ya lo hizo. Si se hace en dos, " + doble
                                + ".\n\nSigue solo si nadie más lo está haciendo.", accion + " aquí", true, seguir);
                default -> seguir.run();
            }
        };
        if (d != null) {
            d.enviar(apartar, decidir);
        } else {
            Cargador.ejecutar(apartar, decidir, e -> decidir.accept(
                    new Apartados.Apartado(Apartados.Apartado.Estado.SIN_COMPROBAR, null)));
        }
    }
}
