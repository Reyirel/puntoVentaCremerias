package com.cremerias.puntoventa.util;

import com.cremerias.puntoventa.model.Unidad;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Optional;

/**
 * Cantidades en unidad base. Los productos por kilo se capturan y muestran en gramos
 * (en la base de datos se guardan en kilos: 0.250 = 250 g).
 */
public final class Cantidades {

    private static final DecimalFormatSymbols SIMBOLOS = DecimalFormatSymbols.getInstance(Locale.US);

    /** Desde aquí un mínimo o un máximo de tienda se mira dos veces. */
    public static final BigDecimal MUCHOS_KILOS = new BigDecimal("100");

    private Cantidades() {
    }

    /** "250 g", "1.25 kg" o "12 pzas": desde un kilo se muestra en kilos, que es como se piensa en mostrador. */
    public static String formatear(Unidad unidadBase, BigDecimal cantidadBase) {
        if (unidadBase == Unidad.KG) {
            if (cantidadBase.abs().compareTo(BigDecimal.ONE) >= 0) {
                return new DecimalFormat("#,##0.###", SIMBOLOS).format(cantidadBase) + " kg";
            }
            return new DecimalFormat("#,##0", SIMBOLOS).format(cantidadBase.movePointRight(3)) + " g";
        }
        String n = new DecimalFormat("#,##0.###", SIMBOLOS).format(cantidadBase);
        return n + (cantidadBase.compareTo(BigDecimal.ONE) == 0 ? " pza" : " pzas");
    }

    /** Lo que se cuenta por piezas no se parte: media pieza se redondearía sin avisar. */
    public static void exigirCompletas(String nombre, Unidad unidadBase, BigDecimal cantidad) {
        if (unidadBase == Unidad.PZA && cantidad.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException(nombre + " va por piezas completas.");
        }
    }

    /** Número a capturar en pantalla: gramos para kilos, piezas para piezas. */
    public static String aCaptura(Unidad unidadBase, BigDecimal cantidadBase) {
        BigDecimal valor = unidadBase == Unidad.KG ? cantidadBase.movePointRight(3) : cantidadBase;
        return valor.setScale(0, RoundingMode.HALF_UP).toPlainString();
    }

    /** Convierte lo capturado (gramos o piezas) a unidad base. Con punto son kilos: «1.5» es kilo y medio. */
    public static Optional<BigDecimal> desdeCaptura(Unidad unidadBase, String texto) {
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        try {
            BigDecimal valor = new BigDecimal(texto.replace(",", "").strip());
            if (valor.signum() < 0) {
                return Optional.empty();
            }
            return Optional.of(unidadBase == Unidad.KG
                    ? (enKilos(texto) ? valor : valor.movePointLeft(3)).setScale(3, RoundingMode.HALF_UP)
                    : valor.setScale(0, RoundingMode.HALF_UP));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** Nadie escribe fracciones de gramo: lo que lleva punto se pensó en kilos. */
    private static boolean enKilos(String texto) {
        return texto.indexOf('.') >= 0;
    }

    /** De 1 a 100 y sin punto en algo que va por kilo: casi siempre son kilos, no gramos. */
    public static boolean parecenKilos(Unidad unidadBase, String texto) {
        return unidadBase == Unidad.KG && texto != null && !enKilos(texto)
                && desdeCaptura(unidadBase, texto).filter(c -> c.signum() > 0 && c.compareTo(new BigDecimal("0.1")) <= 0).isPresent();
    }

    /** Mínimos y máximos se piensan en kilos y así se escriben: 13 kilos es «13» y cuarto de kilo «0.25». */
    public static String aCapturaKilos(Unidad unidadBase, BigDecimal cantidadBase) {
        if (unidadBase != Unidad.KG) {
            return aCaptura(unidadBase, cantidadBase);
        }
        BigDecimal kilos = cantidadBase.setScale(3, RoundingMode.HALF_UP);
        return kilos.signum() == 0 ? "0" : kilos.stripTrailingZeros().toPlainString();
    }

    /** Lo contrario de {@link #aCapturaKilos}: lo que va por kilo viene en kilos, con punto o sin él. */
    public static Optional<BigDecimal> desdeCapturaKilos(Unidad unidadBase, String texto) {
        return unidadBase != Unidad.KG || texto == null || enKilos(texto) ? desdeCaptura(unidadBase, texto)
                : desdeCaptura(unidadBase, texto).map(c -> c.movePointRight(3).setScale(3, RoundingMode.HALF_UP));
    }

    /** De 100 en adelante y sin punto donde se escriben kilos: puede ser quien está acostumbrado a los gramos. */
    public static boolean parecenGramos(Unidad unidadBase, String texto) {
        return unidadBase == Unidad.KG && texto != null && !enKilos(texto)
                && desdeCapturaKilos(unidadBase, texto).filter(c -> c.compareTo(MUCHOS_KILOS) >= 0).isPresent();
    }

    /** Etiqueta de la unidad de captura: "g" o "pzas". */
    public static String unidadCaptura(Unidad unidadBase) {
        return unidadBase == Unidad.KG ? "g" : "pzas";
    }

    /** La unidad y, desde un kilo, cuánto es lo que se va escribiendo: "g", "g = 5 kg", "kg" (con punto) o "pzas". */
    public static String unidadCaptura(Unidad unidadBase, String capturado) {
        if (unidadBase == Unidad.KG && capturado != null && enKilos(capturado)) {
            return desdeCaptura(unidadBase, capturado).filter(kilos -> kilos.signum() > 0 && kilos.compareTo(BigDecimal.ONE) < 0)
                    .map(kilos -> "kg = " + formatear(unidadBase, kilos)).orElse("kg");
        }
        String unidad = unidadCaptura(unidadBase);
        return unidadBase != Unidad.KG ? unidad : desdeCaptura(unidadBase, capturado)
                .filter(kilos -> kilos.compareTo(BigDecimal.ONE) >= 0)
                .map(kilos -> unidad + " = " + formatear(unidadBase, kilos)).orElse(unidad);
    }
}
