package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.Group;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Una tabla en hojas tamaño carta, para imprimir o en PDF: títulos en cada hoja, renglones alternados y el texto largo en
 * dos o tres renglones en lugar de cortado.
 */
public final class ListaImpresa {

    private static final Font ENCABEZADO = Papel.negrita(9);
    private static final Font LETRA = Papel.normal(9);
    /** Lo que en la pantalla va en gris debajo del nombre. */
    private static final Font DETALLE = Papel.normal(7.5);
    private static final String JUNTO = " · ";
    /** Aire a cada lado de una celda. */
    private static final double AIRE = 5;
    private static final double AIRE_ALTO = 4.5;
    private static final double PIE = 24;
    private static final int RENGLONES_POR_CELDA = 3;
    /** Una nota larga no pide más ancho que esto: se parte. */
    private static final double ANCHO_LARGO = 190;

    private ListaImpresa() {
    }

    /** Una celda ya partida en renglones: el dato y, más chico y en gris, su detalle. */
    private record Celda(List<String> dato, List<String> detalle) {

        double alto(Font letra) {
            return dato.size() * Papel.alto(letra) + detalle.size() * Papel.alto(DETALLE);
        }
    }

    /**
     * Windows pregunta en cuál impresora.
     *
     * @param filas la primera son los encabezados
     * @return el problema, o null si se imprimió; vacío si la persona canceló
     */
    public static String imprimir(String titulo, String detalle, List<List<String>> filas, Window ventana) {
        return Papel.imprimir(acostada(conDatos(filas)), (ancho, alto) -> paginas(titulo, detalle, filas, ancho, alto), ventana);
    }

    public static void pdf(Path archivo, String titulo, String detalle, List<List<String>> filas) throws IOException {
        Papel.pdf(archivo, titulo, acostada(conDatos(filas)), (ancho, alto) -> paginas(titulo, detalle, filas, ancho, alto));
    }

    /** Parada si las columnas caben; acostada si son muchas. */
    static boolean acostada(List<List<String>> filas) {
        return Arrays.stream(anchos(filas)).sum() > 540;
    }

    /** Sin las columnas que vienen vacías en todos los renglones: en papel solo quitan lugar. */
    private static List<List<String>> conDatos(List<List<String>> filas) {
        List<Integer> sirven = java.util.stream.IntStream.range(0, filas.getFirst().size()).filter(c -> filas.size() == 1
                || filas.stream().skip(1).anyMatch(f -> !vacia(f.get(c)))).boxed().toList();
        return filas.stream().map(f -> sirven.stream().map(c -> f.get(c) == null ? "" : f.get(c)).toList()).toList();
    }

    private static boolean vacia(String v) {
        return v == null || v.isBlank() || v.equals("—");
    }

    private static double[] anchos(List<List<String>> filas) {
        double[] anchos = new double[filas.getFirst().size()];
        for (int f = 0; f < filas.size(); f++) {
            for (int i = 0; i < anchos.length; i++) {
                String v = filas.get(f).get(i);
                int corte = f == 0 ? -1 : v.indexOf(JUNTO);
                if (corte > 0) {
                    anchos[i] = Math.max(anchos[i], Math.min(ANCHO_LARGO, Papel.ancho(v.substring(corte + JUNTO.length()), DETALLE))
                            + 2 * AIRE + 1);
                    v = v.substring(0, corte);
                }
                // Medir es lento: solo lo que podría ser más largo que lo que ya hay.
                if (v.length() * 9 > anchos[i]) {
                    anchos[i] = Math.max(anchos[i], Math.min(ANCHO_LARGO, Papel.ancho(v, f == 0 ? ENCABEZADO : LETRA)) + 2 * AIRE + 1);
                }
            }
        }
        return anchos;
    }

    static List<Group> paginas(String titulo, String detalle, List<List<String>> todas, double ancho, double alto) {
        List<List<String>> filas = conDatos(todas);
        double[] anchos = repartir(anchos(filas), ancho);
        boolean[] numeros = numeros(filas, anchos.length);
        List<Group> hojas = new ArrayList<>();
        Group hoja = new Group();
        hojas.add(hoja);
        double y = Papel.encabezado(hoja, titulo, detalle, ancho);
        List<Celda> titulos = celdas(filas.getFirst(), ENCABEZADO, anchos);
        y = renglon(hoja, titulos, ENCABEZADO, Color.WHITE, Papel.MARCA, anchos, numeros, y, ancho);
        for (int f = 1; f < filas.size(); f++) {
            List<Celda> celdas = celdas(filas.get(f), LETRA, anchos);
            if (y + alto(celdas, LETRA) > alto - PIE) {
                hoja = new Group();
                hojas.add(hoja);
                y = Papel.encabezadoCorto(hoja, titulo, ancho);
                y = renglon(hoja, titulos, ENCABEZADO, Color.WHITE, Papel.MARCA, anchos, numeros, y, ancho);
            }
            y = renglon(hoja, celdas, LETRA, Papel.TINTA, f % 2 == 0 ? Papel.FONDO : null, anchos, numeros, y, ancho);
            hoja.getChildren().add(Papel.raya(0, y, ancho, 0.4, Papel.RAYA));
        }
        Papel.pies(hojas, titulo, ancho, alto);
        return hojas;
    }

    /** Si no caben, solo ceden las columnas largas (nombres, notas): los números no se pueden cortar. */
    private static double[] repartir(double[] anchos, double ancho) {
        double suma = Arrays.stream(anchos).sum();
        if (suma <= ancho) {
            for (int i = 0; i < anchos.length; i++) {
                anchos[i] += (ancho - suma) * anchos[i] / suma;
            }
            return anchos;
        }
        double tope = ancho;
        for (int vuelta = 0; vuelta < 30; vuelta++) {
            double t = tope;
            double cortas = Arrays.stream(anchos).filter(a -> a <= t).sum();
            long largas = Arrays.stream(anchos).filter(a -> a > t).count();
            tope = largas == 0 ? Arrays.stream(anchos).max().orElse(ancho) * 0.9 : Math.max(20, (ancho - cortas) / largas);
            double nuevo = tope;
            if (Arrays.stream(anchos).map(a -> Math.min(a, nuevo)).sum() <= ancho + 0.01) {
                return Arrays.stream(anchos).map(a -> Math.min(a, nuevo)).toArray();
            }
        }
        return Arrays.stream(anchos).map(a -> a * ancho / suma).toArray();
    }

    /** Las columnas de puros números van a la derecha: así se comparan de un vistazo. */
    private static boolean[] numeros(List<List<String>> filas, int columnas) {
        boolean[] numeros = new boolean[columnas];
        for (int i = 0; i < columnas; i++) {
            int c = i;
            List<String> llenas = filas.stream().skip(1).map(f -> f.get(c)).filter(v -> !vacia(v)).toList();
            // Alguna puede decir «Sin mínimo»: la columna sigue siendo de números.
            numeros[i] = !llenas.isEmpty() && llenas.stream()
                    .filter(v -> v.matches("[−+-]?\\$?[\\d,.]+( ?(%|kg|g|pzas?|días?|/ (kg|pza)|más|menos))?")).count() * 10 >= llenas.size() * 6L;
        }
        return numeros;
    }

    private static List<Celda> celdas(List<String> fila, Font letra, double[] anchos) {
        List<Celda> celdas = new ArrayList<>();
        for (int i = 0; i < anchos.length; i++) {
            String v = fila.get(i);
            int corte = letra == ENCABEZADO ? -1 : v.indexOf(JUNTO);
            double cabe = anchos[i] - 2 * AIRE;
            celdas.add(new Celda(Papel.partir(corte > 0 ? v.substring(0, corte) : v, letra, cabe, RENGLONES_POR_CELDA),
                    corte > 0 ? Papel.partir(v.substring(corte + JUNTO.length()), DETALLE, cabe, RENGLONES_POR_CELDA) : List.of()));
        }
        return celdas;
    }

    private static double alto(List<Celda> celdas, Font letra) {
        return celdas.stream().mapToDouble(c -> c.alto(letra)).max().orElse(Papel.alto(letra)) + 2 * AIRE_ALTO;
    }

    private static double renglon(Group hoja, List<Celda> celdas, Font letra, Color color, Color fondo, double[] anchos,
                                  boolean[] numeros, double y, double ancho) {
        double alto = alto(celdas, letra);
        if (fondo != null) {
            hoja.getChildren().add(Papel.bloque(0, y, ancho, alto, fondo));
        }
        double x = 0;
        for (int i = 0; i < anchos.length; i++) {
            double yCelda = y + (alto - celdas.get(i).alto(letra)) / 2;
            yCelda = escribir(hoja, celdas.get(i).dato(), letra, color, numeros[i], x, anchos[i], yCelda);
            escribir(hoja, celdas.get(i).detalle(), DETALLE, Papel.GRIS, numeros[i], x, anchos[i], yCelda);
            x += anchos[i];
        }
        return y + alto;
    }

    private static double escribir(Group hoja, List<String> renglones, Font letra, Color color, boolean numero, double x,
                                   double ancho, double y) {
        for (String r : renglones) {
            if (!r.isEmpty()) {
                hoja.getChildren().add(numero ? Papel.aLaDerecha(r, letra, color, x + ancho - AIRE, y)
                        : Papel.texto(r, letra, color, x + AIRE, y));
            }
            y += Papel.alto(letra);
        }
        return y;
    }
}
