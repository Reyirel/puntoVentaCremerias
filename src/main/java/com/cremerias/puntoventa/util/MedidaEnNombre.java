package com.cremerias.puntoventa.util;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lo que un nombre ya dice que trae: «Yogurt 900 g» pesa 900 g y «Caja 12 pzas» trae 12. Así no se captura
 * dos veces. Solo se toma cuando es claro: si hay dos medidas o varias piezas («Paquete 6 pzas de 80 g») o una
 * fracción («1/2 kg») no se adivina nada.
 */
public final class MedidaEnNombre {

    private static final int SIN_ACENTOS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern PESO = Pattern.compile(
            "(?<![\\p{L}\\d.,/])(\\d+(?:[.,]\\d{1,3})?)\\s*(kilogramos?|kilos?|kgs?|gramos?|grs?|g)(?![\\p{L}\\d])", SIN_ACENTOS);
    private static final Pattern PIEZAS = Pattern.compile(
            "(?<![\\p{L}\\d.,/])(\\d{1,5})\\s*(piezas?|pzas?|pzs?)(?![\\p{L}\\d])", SIN_ACENTOS);

    /** «6 x 125 g», «250 g x 2», «4 de 100 g»: el peso es de cada uno, no del paquete. */
    private static final Pattern VARIOS = Pattern.compile(
            "\\d\\s*[x×]\\s*\\d|(?<!\\p{L})[x×]\\s*\\d|(?<![\\d.,/])\\d+\\s+de\\s+\\d", SIN_ACENTOS);

    private MedidaEnNombre() {
    }

    /** El peso que dice el nombre, en gramos. */
    public static Optional<BigDecimal> gramos(String nombre) {
        if (nombre != null && (VARIOS.matcher(nombre).find() || PIEZAS.matcher(nombre).find())) {
            return Optional.empty();
        }
        return unica(PESO, nombre).map(m -> {
            boolean kilos = m.group(2).toLowerCase(java.util.Locale.ROOT).startsWith("k");
            String numero = m.group(1);
            // «1,000 g» son mil gramos; «1.250 kg», un kilo y cuarto.
            BigDecimal n = new BigDecimal(!kilos && numero.matches("\\d+[.,]\\d{3}") ? numero.replaceAll("[.,]", "")
                    : numero.replace(',', '.'));
            return kilos ? Masa.KG.aGramos(n) : n;
        }).filter(g -> g.signum() > 0).map(BigDecimal::stripTrailingZeros);
    }

    /** Las piezas que dice el nombre. */
    public static Optional<BigDecimal> piezas(String nombre) {
        return unica(PIEZAS, nombre).map(m -> new BigDecimal(m.group(1))).filter(n -> n.signum() > 0);
    }

    private static Optional<Matcher> unica(Pattern patron, String nombre) {
        if (nombre == null) {
            return Optional.empty();
        }
        Matcher m = patron.matcher(nombre);
        if (!m.find()) {
            return Optional.empty();
        }
        Matcher otra = patron.matcher(nombre);
        return otra.find(m.end()) ? Optional.empty() : Optional.of(m);
    }
}
