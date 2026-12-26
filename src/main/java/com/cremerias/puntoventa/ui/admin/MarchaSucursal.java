package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.PuestaEnMarchaService.Avance;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import javafx.scene.layout.VBox;

/** Qué le falta a una sucursal para empezar a vender: en una palabra (tabla) y con sus botones (detalle). */
enum MarchaSucursal {

    PERSONAL("Falta su personal", Etiqueta.Tono.AVISO),
    PRODUCTOS("Falta asignarle productos", Etiqueta.Tono.AVISO),
    SURTIDO("Falta surtirle", Etiqueta.Tono.AVISO),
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
        return x == null ? NO_APLICA : x.empleados() == 0 ? PERSONAL : x.productos() == 0 ? PRODUCTOS
                : !x.surtida() ? SURTIDO : LISTA;
    }

    static VBox pasos(AdminContexto a, Avance x, Runnable alCambiar) {
        return new VBox(12,
                Pasos.paso(1, x.empleados() > 0, "Su personal", "Quién cobra y quién supervisa.",
                        Pasos.boton("Nuevo usuario", () -> a.irA().accept("usuarios#nuevo:" + x.sucursal().id()))),
                Pasos.paso(2, x.productos() > 0, "Qué productos vende", "Con su mínimo y su máximo.",
                        Pasos.boton("Asignar", () -> DialogoAsignar.mostrar(a, x.sucursal(), alCambiar))),
                Pasos.paso(3, x.surtida(), "Su mercancía", "La caja vende lo que se le surte.",
                        Pasos.boton("Surtir", () -> DialogoSurtido.paraSucursal(a, x.sucursal(), alCambiar))));
    }
}
