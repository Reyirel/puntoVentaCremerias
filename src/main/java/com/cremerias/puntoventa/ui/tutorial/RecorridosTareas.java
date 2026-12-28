package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.tutorial.GuiasTareas.Tarea;
import com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.Modo;
import com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.Paso;
import javafx.scene.Node;
import javafx.scene.Parent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Convierte una guía por tarea en un recorrido: cada paso va a su pantalla y señala su botón. */
final class RecorridosTareas {

    /** El dibujo con que empieza; las demás usan las etapas de la pantalla donde empiezan. */
    private static final Map<String, Supplier<Ilustraciones.Escena>> ESCENAS = Map.ofEntries(
            Map.entry("cobrar", Ilustraciones::cobro),
            Map.entry("cancelar", () -> Ilustraciones.autorizacion("¿Puedo cancelar esta venta?")),
            Map.entry("efectivo", () -> Ilustraciones.autorizacion("¿Puedo hacer un retiro?")),
            Map.entry("corte", Ilustraciones::corte),
            Map.entry("cortes", Ilustraciones::corte),
            Map.entry("recibir", Ilustraciones::recepcionEscaner),
            Map.entry("compra", Ilustraciones::peps),
            Map.entry("surtir", Ilustraciones::surtido),
            Map.entry("piden", Ilustraciones::verificarCarga),
            Map.entry("minimos", Ilustraciones::asignar),
            Map.entry("ganancia", Ilustraciones::indicadores),
            Map.entry("camion", Ilustraciones::ruta),
            Map.entry("version", Ilustraciones::estadoCajas),
            Map.entry("sin-internet", Ilustraciones::sinInternet));

    private RecorridosTareas() {
    }

    /** @param ir lleva a una pantalla; null si el puesto solo tiene una (la caja) */
    static List<Paso> de(Tarea t, Rol rol, Consumer<String> ir) {
        // Al ir y venir entre pasos de la misma pantalla no se vuelve a cargar.
        String[] donde = new String[1];
        List<Paso> pasos = new ArrayList<>();
        pasos.add(new Paso(null, t.icono(), t.titulo(), t.paraQue() + " Te llevo a cada lugar y te señalo qué tocar.",
                Modo.VER, escena(t, rol)));
        String ruta = null;
        for (GuiasTareas.Paso p : t.pasos()) {
            ruta = p.ruta() == null ? ruta : p.ruta();
            String destino = ruta;
            pasos.add(new Paso(objetivo(p.senal()), null, p.titulo(), p.texto(), Modo.VER, null).alEntrar(() -> {
                if (ir != null && destino != null && !destino.equals(donde[0])) {
                    donde[0] = destino;
                    ir.accept(destino);
                }
            }));
        }
        pasos.add(new Paso(null, "mdi2a-alert-outline", "Fíjate en esto",
                t.ojo() + "\n\nPor ejemplo: " + t.ejemplo(), Modo.VER, null));
        return pasos;
    }

    /** La pantalla donde empieza, para probarlo al terminar; null si no hay una. */
    static String inicio(Tarea t) {
        return t.pasos().getFirst().ruta();
    }

    private static Supplier<Ilustraciones.Escena> escena(Tarea t, Rol rol) {
        Supplier<Ilustraciones.Escena> propia = ESCENAS.get(t.id());
        if (propia != null || inicio(t) == null) {
            return propia;
        }
        GuiasPantallas.Guia guia = GuiasPantallas.de((rol == Rol.SUPERVISOR ? "sup." : "") + inicio(t).replaceAll("#.*", ""));
        return guia == null ? null : () -> Ilustraciones.etapas(guia.flujo());
    }

    private static Function<Parent, Node> objetivo(String senal) {
        if (senal == null) {
            return null;
        }
        int otra = senal.indexOf('|');
        if (otra > 0) {
            // «Dar de baja|@tabla»: si no hay ningún renglón con ese botón, se señala la lista.
            return RecorridoGuiado.primero(objetivo(senal.substring(0, otra)), objetivo(senal.substring(otra + 1)));
        }
        return switch (senal.charAt(0)) {
            case '#' -> RecorridoGuiado.id(senal.substring(1));
            case '.' -> RecorridoGuiado.fija(senal.substring(1));
            case '@' -> RecorridoGuiado.tabla();
            default -> RecorridoGuiado.primero(RecorridoGuiado.boton(senal), RecorridoGuiado.texto(senal));
        };
    }
}
