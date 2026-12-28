package com.cremerias.puntoventa.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Nivel de precio por volumen (mayoreo o súper mayoreo) de un producto. Menudeo es el precio del
 * lote y no lleva escala.
 *
 * @param presentacionId   presentación a la que aplica; {@code null} = todas las del producto
 * @param sucursalId       sucursal; {@code null} = todas
 * @param cantidadMinima   en unidades base del producto (una caja de 12 cuenta 12 piezas), o un importe de compra
 *                         (ver {@link #desdeImporte})
 * @param descuentoPct     para {@link Tipo#DESCUENTO_PCT}: porcentaje sobre el precio del lote
 * @param precioCentavos   para {@link Tipo#PRECIO_FIJO}: precio por unidad de la presentación (o por kg a granel)
 */
public record Escala(String id, String folio, String productoId, String presentacionId, String sucursalId,
                     Nivel nivel, BigDecimal cantidadMinima, Tipo tipo, BigDecimal descuentoPct, Long precioCentavos,
                     LocalDate vigenteDesde, LocalDate vigenteHasta, boolean activo) {

    /**
     * Una promoción se guarda como un mayoreo que aplica desde esta cantidad (un gramo): así las tablas de la nube y
     * las cajas sin actualizar la aceptan y la cobran sin cambiar nada.
     */
    public static final BigDecimal DESDE_LA_PRIMERA = new BigDecimal("0.001");

    /**
     * Desde aquí la cantidad mínima es dinero: mil millones más los pesos de la compra. Se guarda así para no cambiar las
     * tablas de la nube; una caja sin actualizar lo lee como una cantidad que nadie alcanza y cobra el precio normal.
     */
    private static final BigDecimal ES_IMPORTE = new BigDecimal("1000000000");
    /** Diez millones de pesos: más que eso en un solo producto es un error de captura. */
    public static final long IMPORTE_MAXIMO = 1_000_000_000L;

    /** Lo que se guarda en {@link #cantidadMinima} cuando el mayoreo empieza al comprar cierto dinero del producto. */
    public static BigDecimal desdeImporte(long centavos) {
        return ES_IMPORTE.add(BigDecimal.valueOf(centavos, 2));
    }

    /** Cuánto dinero del producto hay que comprar, a precio normal; {@code null} si es por cantidad. */
    public Long importeMinimoCentavos() {
        return importeMinimo(cantidadMinima);
    }

    public static Long importeMinimo(BigDecimal cantidadMinima) {
        return cantidadMinima == null || cantidadMinima.compareTo(ES_IMPORTE) <= 0 ? null
                : cantidadMinima.subtract(ES_IMPORTE).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    public boolean porImporte() {
        return importeMinimoCentavos() != null;
    }

    public enum Nivel {
        MENUDEO("Menudeo"), MAYOREO("Mayoreo"), SUPER_MAYOREO("Súper mayoreo"),
        /** Precio especial por unos días, desde la primera pieza. */
        PROMOCION("Promoción");

        private final String nombre;

        Nivel(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    public enum Tipo {
        DESCUENTO_PCT("Descuento sobre el precio"), PRECIO_FIJO("Precio fijo");

        private final String nombre;

        Tipo(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    public boolean esPromocion() {
        return nivel == Nivel.PROMOCION;
    }

    public boolean vigenteEn(LocalDate dia) {
        return activo && !dia.isBefore(vigenteDesde) && (vigenteHasta == null || !dia.isAfter(vigenteHasta));
    }

    /** Si la escala cubre esta presentación y sucursal. */
    public boolean cubre(String presentacion, String sucursal) {
        return (presentacionId == null || presentacionId.equals(presentacion))
                && (sucursalId == null || sucursalId.equals(sucursal));
    }

    /** Presentación + sucursal (3) &gt; presentación (2) &gt; sucursal (1) &gt; todo el producto (0). */
    public int especificidad() {
        return (presentacionId != null ? 2 : 0) + (sucursalId != null ? 1 : 0);
    }
}
