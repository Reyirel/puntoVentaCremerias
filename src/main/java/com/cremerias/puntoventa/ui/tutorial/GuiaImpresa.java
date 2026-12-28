package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.tutorial.GuiasTareas.Tarea;
import javafx.geometry.VPos;
import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.Paper;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

/** Las guías de un puesto en hojas, para tenerlas junto a la caja: pasos numerados, en qué fijarse y un ejemplo. */
final class GuiaImpresa {

    private static final Font TITULO = Font.font("Inter", FontWeight.BOLD, 17);
    private static final Font TEMA = Font.font("Inter", FontWeight.BOLD, 12);
    private static final Font FUERTE = Font.font("Inter", FontWeight.BOLD, 9.5);
    private static final Font LETRA = Font.font("Inter", FontWeight.NORMAL, 9.5);
    private static final double SANGRIA = 14;
    private static final double PIE = 20;

    private GuiaImpresa() {
    }

    /** @return el problema, o null si se imprimió; vacío si la persona canceló */
    static String imprimir(Rol rol, List<Tarea> tareas, Window ventana) {
        PrinterJob trabajo = PrinterJob.createPrinterJob();
        if (trabajo == null) {
            return "No hay ninguna impresora instalada en este equipo.";
        }
        if (!trabajo.showPrintDialog(ventana)) {
            trabajo.cancelJob();
            return "";
        }
        Printer impresora = trabajo.getPrinter();
        Paper papel = impresora.getPrinterAttributes().getSupportedPapers().contains(Paper.NA_LETTER) ? Paper.NA_LETTER
                : impresora.getDefaultPageLayout().getPaper();
        PageLayout hoja = impresora.createPageLayout(papel, PageOrientation.PORTRAIT, 45, 45, 45, 45);
        for (Node pagina : paginas(rol, tareas, hoja.getPrintableWidth(), hoja.getPrintableHeight())) {
            if (!trabajo.printPage(hoja, pagina)) {
                trabajo.cancelJob();
                return "La impresora no respondió.";
            }
        }
        trabajo.endJob();
        return null;
    }

    /** Un tema no se parte entre dos hojas, salvo que él solo no quepa en una. */
    static List<Node> paginas(Rol rol, List<Tarea> tareas, double ancho, double alto) {
        double caben = alto - PIE;
        List<Group> hojas = new ArrayList<>();
        Group hoja = new Group();
        hojas.add(hoja);
        double y = poner(hoja, List.of(texto("Guía rápida para " + rol.nombre().toLowerCase(java.util.Locale.ROOT), TITULO, 0, ancho, 4),
                texto("Los mismos pasos que en la caja, en «Guías» (abajo, junto a «Atajos»).", LETRA, 0, ancho, 16)), 0);
        for (Tarea t : tareas) {
            List<Text> tema = tema(t, ancho);
            double necesita = tema.stream().mapToDouble(GuiaImpresa::alto).sum();
            if (y > 0 && y + necesita > caben) {
                hoja = new Group();
                hojas.add(hoja);
                y = 0;
            }
            for (Text linea : tema) {
                if (y > 0 && y + linea.getLayoutBounds().getHeight() > caben) {
                    hoja = new Group();
                    hojas.add(hoja);
                    y = 0;
                }
                y = poner(hoja, List.of(linea), y);
            }
        }
        for (int i = 0; i < hojas.size(); i++) {
            Text pie = texto("Hoja " + (i + 1) + " de " + hojas.size(), LETRA, 0, ancho, 0);
            pie.setY(alto - 12);
            hojas.get(i).getChildren().add(pie);
        }
        return List.copyOf(hojas);
    }

    private static List<Text> tema(Tarea t, double ancho) {
        List<Text> r = new ArrayList<>();
        r.add(texto(t.titulo(), TEMA, 0, ancho, 2));
        r.add(texto(t.paraQue(), LETRA, 0, ancho, 5));
        int n = 1;
        for (GuiasTareas.Paso p : t.pasos()) {
            // Los que ya traen su número en el título («1. Tu tienda») no lo repiten.
            r.add(texto((p.titulo().matches("\\d+\\. .*") ? "" : n + ". ") + p.titulo(), FUERTE, SANGRIA, ancho, 1));
            r.add(texto(p.texto(), LETRA, SANGRIA, ancho, 4));
            n++;
        }
        r.add(texto("Ojo: " + t.ojo(), FUERTE, 0, ancho, 3));
        r.add(texto("Por ejemplo: " + t.ejemplo(), LETRA, 0, ancho, 18));
        return r;
    }

    private static double poner(Group hoja, List<Text> lineas, double y) {
        for (Text t : lineas) {
            t.setY(y);
            hoja.getChildren().add(t);
            y += alto(t);
        }
        return y;
    }

    /** Lo que ocupa, con el espacio que deja abajo. */
    private static double alto(Text t) {
        return t.getLayoutBounds().getHeight() + (double) t.getUserData();
    }

    private static Text texto(String valor, Font letra, double sangria, double ancho, double abajo) {
        Text t = new Text(valor);
        t.setFont(letra);
        t.setFill(Color.BLACK);
        t.setTextOrigin(VPos.TOP);
        t.setX(sangria);
        t.setWrappingWidth(ancho - sangria - 4);
        t.setUserData(abajo);
        return t;
    }
}
