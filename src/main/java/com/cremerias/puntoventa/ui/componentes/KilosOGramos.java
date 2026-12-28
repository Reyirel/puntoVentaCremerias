package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.beans.property.StringProperty;
import javafx.scene.control.Button;
import javafx.scene.control.Label;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Se compra en kilos y lo demás se escribe en gramos: un «5» pensado en kilos se guardaba como 5 gramos. Antes de
 * guardar, lo muy chico se pregunta una sola vez, todo junto. Cada ventana usa la suya, que recuerda lo ya contestado.
 */
public final class KilosOGramos {

    private static final int QUE_SE_VEN = 6;

    /** @param nombre cómo se le dice en la pregunta («Queso Oaxaca», «Mínimo en Centro») */
    public record Escrito(String nombre, ProductoCatalogo producto, StringProperty texto) {
        private String clave() {
            return nombre + "|" + System.identityHashCode(texto) + "|" + texto.get();
        }
    }

    private final Dialogos dialogos;
    private final Set<String> sonGramos = new HashSet<>();

    public KilosOGramos(Dialogos dialogos) {
        this.dialogos = dialogos;
    }

    /** Lo mismo para un solo campo; sin producto elegido no hay nada que preguntar. */
    public boolean pregunta(ProductoCatalogo producto, StringProperty texto, Runnable seguir) {
        return producto != null && pregunta(List.of(new Escrito(producto.nombre(), producto, texto)), seguir);
    }

    /**
     * @param seguir lo que se iba a hacer; corre al contestar, ya con los kilos puestos si eran kilos
     * @return si preguntó: quien llama se detiene ahí
     */
    public boolean pregunta(List<Escrito> escritos, Runnable seguir) {
        List<Escrito> dudosos = escritos.stream().filter(e -> Cantidades.parecenKilos(e.producto().unidad(), e.texto().get())
                && !sonGramos.contains(e.clave())).toList();
        if (dudosos.isEmpty()) {
            return false;
        }
        Dialogo d = new Dialogo("¿Son kilos o gramos?", null, "mdi2s-scale-balance", Dialogo.Tono.ADVERTENCIA);
        StringBuilder m = new StringBuilder();
        dudosos.stream().limit(QUE_SE_VEN).forEach(e -> m.append(e.nombre()).append(": ").append(e.texto().get().strip()).append('\n'));
        if (dudosos.size() > QUE_SE_VEN) {
            m.append("y ").append(dudosos.size() - QUE_SE_VEN).append(" más\n");
        }
        Label texto = new Label(m + "\nEs muy poco si son gramos.");
        texto.setWrapText(true);
        texto.getStyleClass().add("dialogo-texto");
        d.setContenido(texto);
        Button regresar = d.agregarBoton("Regresar", null, d::cerrar, "flat");
        String uno = dudosos.size() == 1 ? dudosos.getFirst().texto().get().strip() : null;
        d.agregarBoton(uno == null ? "Son gramos" : "Son " + uno + " g", null, () -> {
            d.cerrar();
            dudosos.forEach(e -> sonGramos.add(e.clave()));
            seguir.run();
        });
        d.agregarBoton(uno == null ? "Son kilos" : "Son " + uno + " kg", null, () -> {
            d.cerrar();
            dudosos.forEach(e -> e.texto().set(e.texto().get().strip() + "000"));
            seguir.run();
        }, "accent");
        d.setAlCancelar(d::cerrar);
        // Ninguna de las dos se contesta con un Enter de más.
        d.setFocoInicial(regresar);
        dialogos.mostrar(d);
        return true;
    }
}
