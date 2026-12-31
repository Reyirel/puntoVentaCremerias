package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.PuestaEnMarchaService.Avance;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import javafx.scene.layout.VBox;

/** Qué le falta a una sucursal para empezar a vender: en una palabra (tabla) y con sus botones (detalle). */
enum MarchaSucursal {

    PERSONAL("Falta su personal", Etiqueta.Tono.AVISO),
    SURTIDO("Falta surtirle", Etiqueta.Tono.AVISO),
    RECIBIR("Falta que reciba", Etiqueta.Tono.AVISO),
    LISTA("Lista para vender", Etiqueta.Tono.EXITO),
    /** Una ruta (tiene sus propios pasos) o una sucursal deshabilitada. */
    NO_APLICA("—", Etiqueta.Tono.NEUTRO);

    final String texto;
    final Etiqueta.Tono tono;

    MarchaSucursal(String texto, Etiqueta.Tono tono) {
        this.texto = texto;
        this.tono = tono;
    }

    /** Lo primero que le falta, en el orden en que conviene hacerlo. */
    static MarchaSucursal de(Avance x) {
        // Lo que se le surte queda como lo que vende: asignarle productos antes no es requisito.
        return x == null ? NO_APLICA : x.empleados() == 0 ? PERSONAL : !x.surtida() ? SURTIDO : !x.recibida() ? RECIBIR : LISTA;
    }

    static VBox pasos(AdminContexto a, Avance x, Runnable alCambiar) {
        return new VBox(12,
                Pasos.paso(1, x.empleados() > 0, "Quién supervisa", "Recibe la mercancía, autoriza en la caja y también puede vender.",
                        Pasos.boton("Nuevo usuario", () -> a.irA().accept("usuarios#nuevo:" + x.sucursal().id()))),
                Pasos.paso(2, x.surtida(), "Su mercancía", x.surtida() && !x.recibida()
                                ? "Ya va en camino. Se puede vender cuando quien supervisa la reciba en «Recepción»." : "La caja vende lo que se le surte.",
                        Pasos.boton("Surtir", () -> DialogoSurtido.paraSucursal(a, x.sucursal(), alCambiar))),
                Pasos.paso(3, x.productos() > 0 && x.surtida(), "Si quieres: sus mínimos y máximos",
                        "Para que pida sola cuando se le acabe algo. Se puede hacer después.",
                        Pasos.boton("Mínimos y máximos", () -> DialogoAsignar.mostrar(a, x.sucursal(), alCambiar))));
    }
}
