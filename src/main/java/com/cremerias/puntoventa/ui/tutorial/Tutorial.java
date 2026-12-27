package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.Dialogos;

import java.util.List;

/**
 * Bienvenida al sistema según el puesto: sale la primera vez que alguien entra y se repite desde «Ver
 * tutorial». Es el mismo recorrido que «¿Cómo se usa?»: el dibujo animado explica y, a la vez, se señala
 * en la pantalla de verdad la opción del menú o el botón del que se habla.
 */
public final class Tutorial {

    private Tutorial() {
    }

    /** Muestra la bienvenida del puesto; {@code alTerminar} corre al terminarla o saltarla (una sola vez). */
    public static void mostrar(Dialogos dialogos, Rol rol, Runnable alTerminar) {
        dialogos.cuandoNoHayaAbiertos(() -> RecorridoGuiado.iniciar(dialogos.raiz(), pasos(rol),
                "Saltar tutorial", "Empezar a trabajar", alTerminar));
    }

    static List<RecorridoGuiado.Paso> pasos(Rol rol) {
        return PasosTutorial.para(rol).stream()
                .map(p -> new RecorridoGuiado.Paso(p.objetivo(), null, p.titulo(), p.texto(),
                        RecorridoGuiado.Modo.VER, p.ilustracion()))
                .toList();
    }
}
