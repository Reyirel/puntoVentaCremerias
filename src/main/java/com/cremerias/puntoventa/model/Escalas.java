package com.cremerias.puntoventa.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Precio por volumen: decide el nivel (menudeo, mayoreo, súper mayoreo) de un renglón y su importe.
 * Lo usan igual el carrito de la caja y el registro de la venta, para que el total mostrado y el
 * guardado coincidan.
 *
 * <p>El nivel se decide con la cantidad total del producto en la venta, en unidades base: una caja
 * de 12 y 3 piezas suman 15 piezas. Si hay escalas de distinta especificidad para un artículo, se
 * usan solo las del grupo más específico (presentación + sucursal &gt; presentación &gt; sucursal &gt;
 * todo el producto).
 *
 * <p>El mayoreo también puede empezar al comprar cierto dinero del producto, contado a precio normal. Si se llega por
 * cantidad y por importe, se cobra el que salga más barato, nunca los dos.
 */
public final class Escalas {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    /** Nivel aplicado a un renglón; {@code escala} es nula en menudeo. */
    public record Aplicacion(Escala.Nivel nivel, Escala escala, long importeLista, long importe) {
    }

    /**
     * Un renglón ya con su precio, listo para ver si junto con otros del mismo producto completa una caja.
     *
     * @param junta   nulo si no puede juntarse (a granel o con merma)
     * @param detalle cómo se aplicó el precio de caja, o nulo
     */
    public record Cobro(String productoId, PrecioCaja.Renglon junta, Aplicacion aplicacion, String detalle) {
    }

    private Escalas() {
    }

    /** Los mismos renglones, con precio de caja en los que juntos completan una y así salen más baratos. */
    public static List<Cobro> juntando(List<Cobro> cobros) {
        List<Cobro> lista = new java.util.ArrayList<>(cobros);
        java.util.Map<String, List<Integer>> porProducto = new java.util.LinkedHashMap<>();
        for (int i = 0; i < cobros.size(); i++) {
            if (cobros.get(i).junta() != null) {
                porProducto.computeIfAbsent(cobros.get(i).productoId(), k -> new java.util.ArrayList<>()).add(i);
            }
        }
        for (List<Integer> suyos : porProducto.values()) {
            PrecioCaja.Junto junto = PrecioCaja.juntar(suyos.stream().map(i -> cobros.get(i).junta()).toList());
            for (int k = 0; junto != null && k < suyos.size(); k++) {
                Long importe = junto.importes().get(k);
                if (importe != null) {
                    Cobro c = cobros.get(suyos.get(k));
                    lista.set(suyos.get(k), new Cobro(c.productoId(), c.junta(), new Aplicacion(Escala.Nivel.MENUDEO, null,
                            c.aplicacion().importeLista(), importe), junto.detalle()));
                }
            }
        }
        return lista;
    }

    /** Escalas del producto que cubren esta presentación y sucursal. */
    public static List<Escala> deArticulo(List<Escala> delProducto, String presentacionId, String sucursalId) {
        return delProducto.stream().filter(e -> e.cubre(presentacionId, sucursalId)).toList();
    }

    /** Los mayoreos que alcanza lo que lleva el cliente del producto: por cantidad y por importe (a precio normal). */
    public static List<Escala> alcanzadas(List<Escala> delArticulo, LocalDate dia, BigDecimal totalBase, long totalLista) {
        List<Escala> porImporte = delArticulo.stream().filter(e -> !e.esPromocion() && e.porImporte() && e.vigenteEn(dia)).toList();
        int masEspecifica = porImporte.stream().mapToInt(Escala::especificidad).max().orElse(0);
        return java.util.stream.Stream.of(java.util.Optional.ofNullable(aplicable(delArticulo, dia, totalBase)),
                        porImporte.stream().filter(e -> e.especificidad() == masEspecifica)
                                .filter(e -> totalLista >= e.importeMinimoCentavos())
                                .max(Comparator.comparing(Escala::cantidadMinima)))
                .flatMap(java.util.Optional::stream).toList();
    }

    /** Escala que corresponde a la cantidad base total del producto, o {@code null} (menudeo). */
    public static Escala aplicable(List<Escala> delArticulo, LocalDate dia, BigDecimal totalBase) {
        List<Escala> vigentes = delArticulo.stream().filter(e -> !e.esPromocion() && !e.porImporte()
                && e.vigenteEn(dia)).toList();
        if (vigentes.isEmpty() || totalBase == null) {
            return null;
        }
        int masEspecifica = vigentes.stream().mapToInt(Escala::especificidad).max().orElse(0);
        return vigentes.stream()
                .filter(e -> e.especificidad() == masEspecifica)
                .filter(e -> totalBase.compareTo(e.cantidadMinima()) >= 0)
                .max(Comparator.comparing(Escala::cantidadMinima))
                .orElse(null);
    }

    /** Promoción de hoy para el artículo, o {@code null}: la más específica y, si empatan, la más reciente. */
    public static Escala promocion(List<Escala> delArticulo, LocalDate dia) {
        return delArticulo.stream().filter(e -> e.esPromocion() && e.vigenteEn(dia))
                .max(Comparator.comparingInt(Escala::especificidad).thenComparing(Escala::vigenteDesde)
                        .thenComparing(Escala::folio))
                .orElse(null);
    }

    /** Como {@link #conCajas(long, PrecioCaja.Resultado, BigDecimal, Escala)}, contando la promoción: gana lo más barato. */
    public static Aplicacion conCajas(long importeLista, PrecioCaja.Resultado caja, BigDecimal cantidad,
                                      List<Escala> alcanzadas, Escala promocion) {
        Aplicacion normal = conCajas(importeLista, caja, cantidad, (Escala) null);
        for (Escala e : alcanzadas) {
            Aplicacion otra = conCajas(importeLista, caja, cantidad, e);
            // Si empatan, se queda el mayoreo que ya estaba (primero el de cantidad) y no el precio de caja.
            if (otra.importe() < normal.importe() || otra.importe() == normal.importe() && normal.escala() == null) {
                normal = otra;
            }
        }
        Aplicacion enPromocion = aplicar(importeLista, cantidad, promocion);
        return enPromocion.escala() != null && enPromocion.importe() <= normal.importe() ? enPromocion : normal;
    }

    /**
     * Lo más barato entre el precio de caja automático y la escala de mayoreo (sin juntarlos). El
     * importe de lista que se guarda sigue siendo el de pieza, para ver cuánto se ahorró.
     */
    public static Aplicacion conCajas(long importeLista, PrecioCaja.Resultado caja, BigDecimal cantidad, Escala escala) {
        // Los descuentos no se juntan: se cobra lo más barato entre el mayoreo (sobre el precio de
        // lista) y el precio de caja, nunca el mayoreo encima del precio de caja.
        Aplicacion mayoreo = aplicar(importeLista, cantidad, escala);
        if (caja.aplico() && caja.importe() < mayoreo.importe()) {
            return new Aplicacion(Escala.Nivel.MENUDEO, null, importeLista, caja.importe());
        }
        return mayoreo;
    }

    /**
     * Importe del renglón con su nivel. Una escala que no baja el precio de lista (p. ej. un precio
     * fijo más alto que el lote actual) no se aplica: comprar más nunca cuesta más.
     *
     * @param cantidad cantidad en unidades de la presentación (kilos si es a granel)
     */
    public static Aplicacion aplicar(long importeLista, BigDecimal cantidad, Escala escala) {
        if (escala == null) {
            return new Aplicacion(Escala.Nivel.MENUDEO, null, importeLista, importeLista);
        }
        long conEscala = switch (escala.tipo()) {
            case DESCUENTO_PCT -> BigDecimal.valueOf(importeLista).multiply(CIEN.subtract(escala.descuentoPct()))
                    .divide(CIEN, 0, RoundingMode.HALF_UP).longValueExact();
            case PRECIO_FIJO -> cantidad.multiply(BigDecimal.valueOf(escala.precioCentavos()))
                    .setScale(0, RoundingMode.HALF_UP).longValueExact();
        };
        if (conEscala >= importeLista) {
            return new Aplicacion(Escala.Nivel.MENUDEO, null, importeLista, importeLista);
        }
        return new Aplicacion(escala.nivel(), escala, importeLista, conEscala);
    }
}
