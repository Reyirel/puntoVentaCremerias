package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.Papel;
import com.cremerias.puntoventa.ui.tutorial.GuiasTareas.Tarea;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Las guías de un puesto en hojas, para tenerlas junto a la caja: pasos numerados, en qué fijarse y un ejemplo. */
final class GuiaImpresa {

    private static final Font TEMA = Papel.negrita(13);
    private static final Font FUERTE = Papel.negrita(10);
    private static final Font LETRA = Papel.normal(10);
    private static final double SANGRIA = 24;
    private static final double PIE = 24;

    private GuiaImpresa() {
    }

    /** @return el problema, o null si se imprimió; vacío si la persona canceló */
    static String imprimir(Rol rol, List<Tarea> tareas, Window ventana) {
        return Papel.imprimir(false, (ancho, alto) -> paginas(rol, tareas, ancho, alto), ventana);
    }

    static void pdf(Path archivo, Rol rol, List<Tarea> tareas) throws IOException {
        Papel.pdf(archivo, titulo(rol), false, (ancho, alto) -> paginas(rol, tareas, ancho, alto));
    }

    static String titulo(Rol rol) {
        return "Guía rápida para " + rol.nombre().toLowerCase(Locale.ROOT);
    }

    /** Un pedazo que no se parte entre dos hojas: lo que dibuja (con su borde de arriba en 0) y lo que ocupa. */
    private record Pieza(List<Node> nodos, double alto) {
    }

    /** Un tema no se parte entre dos hojas, salvo que él solo no quepa en una. */
    static List<Group> paginas(Rol rol, List<Tarea> tareas, double ancho, double alto) {
        double caben = alto - PIE;
        List<Group> hojas = new ArrayList<>();
        Group hoja = new Group();
        hojas.add(hoja);
        double y = Papel.encabezado(hoja, titulo(rol),
                "Los mismos pasos que en la caja, en «Guías» (abajo, junto a «Atajos»).", ancho) + 4;
        for (Tarea t : tareas) {
            List<Pieza> tema = tema(t, ancho);
            boolean cabe = y + tema.stream().mapToDouble(Pieza::alto).sum() <= caben;
            for (Pieza p : tema) {
                if (!cabe && p == tema.getFirst() || y + p.alto() > caben) {
                    hoja = new Group();
                    hojas.add(hoja);
                    y = Papel.encabezadoCorto(hoja, titulo(rol), ancho);
                }
                double arriba = y;
                p.nodos().forEach(n -> bajar(n, arriba));
                hoja.getChildren().addAll(p.nodos());
                y += p.alto();
            }
        }
        Papel.pies(hojas, titulo(rol), ancho, alto);
        return hojas;
    }

    private static List<Pieza> tema(Tarea t, double ancho) {
        List<Pieza> r = new ArrayList<>();
        List<Node> cabeza = new ArrayList<>();
        cabeza.add(Papel.bloque(0, 0, ancho, 22, Papel.FONDO));
        cabeza.add(Papel.bloque(0, 0, 4, 22, Papel.MARCA));
        cabeza.add(Papel.texto(t.titulo(), TEMA, Papel.TINTA, 12, 3.5));
        double y = parrafo(cabeza, t.paraQue(), LETRA, Papel.GRIS, 12, 26, ancho);
        r.add(new Pieza(cabeza, y + 5));
        int n = 1;
        for (GuiasTareas.Paso p : t.pasos()) {
            List<Node> nodos = new ArrayList<>();
            // Los que ya traen su número en el título («1. Tu tienda») no lo repiten.
            nodos.add(Papel.texto(n + ".", FUERTE, Papel.MARCA, 10, 0));
            y = parrafo(nodos, p.titulo().replaceFirst("^\\d+\\. ", ""), FUERTE, Papel.TINTA, SANGRIA, 0, ancho);
            y = parrafo(nodos, p.texto(), LETRA, Papel.TINTA, SANGRIA, y + 1, ancho);
            r.add(new Pieza(nodos, y + 5));
            n++;
        }
        r.add(nota("Ojo", t.ojo(), ancho, 4));
        r.add(nota("Por ejemplo", t.ejemplo(), ancho, 20));
        return r;
    }

    private static Pieza nota(String que, String texto, double ancho, double abajo) {
        List<Node> nodos = new ArrayList<>();
        nodos.add(Papel.texto(que, FUERTE, Papel.MARCA, SANGRIA, 0));
        double y = parrafo(nodos, texto, LETRA, Papel.TINTA, SANGRIA + 66, 0, ancho);
        return new Pieza(nodos, y + abajo);
    }

    /** @return dónde termina */
    private static double parrafo(List<Node> nodos, String texto, Font letra, Color color, double x, double y, double ancho) {
        for (String renglon : Papel.partir(texto, letra, ancho - x, 40)) {
            nodos.add(Papel.texto(renglon, letra, color, x, y));
            y += Papel.alto(letra);
        }
        return y;
    }

    private static void bajar(Node n, double cuanto) {
        switch (n) {
            case javafx.scene.text.Text t -> t.setY(t.getY() + cuanto);
            case javafx.scene.shape.Rectangle r -> r.setY(r.getY() + cuanto);
            default -> throw new IllegalStateException("Pieza desconocida: " + n);
        }
    }
}
