package com.cremerias.puntoventa.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Precio de caja automático: si en una venta se juntan piezas sueltas suficientes para una caja
 * (12 leches sueltas = 1 caja de 12), cada caja completa se cobra a precio de caja y lo que sobra a
 * precio de pieza. Solo aplica si sale más barato: comprar más nunca cuesta más.
 *
 * <p>No cambia el inventario: salen las mismas piezas de los mismos lotes; solo cambia lo que se
 * cobra. Lo usan igual el carrito de la caja y el registro de la venta, para que coincidan.
 */
public final class PrecioCaja {

    /**
     * Presentación mayor del mismo producto (caja, paquete) con su precio en cada lote.
     *
     * @param factor        unidades base que trae (una caja de 12 = 12)
     * @param precioPorLote precio de la caja en cada lote de la sucursal
     */
    public record Caja(String presentacionId, String nombre, BigDecimal factor, Map<String, Long> precioPorLote) {
        public Caja {
            precioPorLote = Map.copyOf(precioPorLote);
        }
    }

    /**
     * @param importe importe del renglón (con precio de caja si conviene)
     * @param detalle cómo se cobró, p. ej. «12 pzas a precio de Caja 12», o {@code null} si no aplicó
     */
    public record Resultado(long importe, String detalle) {
        public boolean aplico() {
            return detalle != null;
        }
    }

    private PrecioCaja() {
    }

    /**
     * @param pieza    artículo del renglón (con sus precios por lote y sus cajas)
     * @param partes   lotes de los que sale el renglón (de {@link Tarifa#cotizar}), en orden
     * @param importe  importe del renglón a precio de pieza
     */
    public static Resultado aplicar(Producto pieza, List<Tarifa.Parte> partes, long importe) {
        if (pieza.unidad().esGranel() || pieza.mermaPct().signum() > 0 || pieza.cajas().isEmpty() || partes.isEmpty()) {
            return new Resultado(importe, null);
        }
        Map<String, Long> precioPieza = new java.util.HashMap<>();
        pieza.tramos().forEach(t -> precioPieza.put(t.loteId(), t.precioCentavos()));
        if (pieza.tramoExtra() != null) {
            precioPieza.putIfAbsent(pieza.tramoExtra().loteId(), pieza.tramoExtra().precioCentavos());
        }
        return aplicar(pieza.factor(), precioPieza, pieza.cajas(), partes, importe);
    }

    /** Cálculo puro: separa las cajas completas (de la más grande a la más chica) y cobra cada parte. */
    public static Resultado aplicar(BigDecimal factorPieza, Map<String, Long> precioPieza, List<Caja> cajas,
                             List<Tarifa.Parte> partes, long importe) {
        BigDecimal totalBase = partes.stream().map(Tarifa.Parte::cantidadBase).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Caja> candidatas = cajas.stream()
                .filter(c -> c.factor().compareTo(factorPieza) > 0
                        && c.factor().remainder(factorPieza).signum() == 0)
                .sorted(Comparator.comparing(Caja::factor).reversed())
                .toList();
        // Cuántas unidades base se cobran con cada caja.
        List<Caja> cajaDe = new ArrayList<>();
        List<BigDecimal> baseDe = new ArrayList<>();
        BigDecimal restante = totalBase;
        StringBuilder detalle = new StringBuilder();
        for (Caja c : candidatas) {
            BigDecimal cuantas = restante.divide(c.factor(), 0, RoundingMode.DOWN);
            if (cuantas.signum() <= 0) {
                continue;
            }
            BigDecimal base = cuantas.multiply(c.factor());
            cajaDe.add(c);
            baseDe.add(base);
            restante = restante.subtract(base);
            if (!detalle.isEmpty()) {
                detalle.append(" + ");
            }
            detalle.append(Cantidades.entero(base)).append(" pzas a precio de ").append(c.nombre());
        }
        if (cajaDe.isEmpty()) {
            return new Resultado(importe, null);
        }
        // Se recorren los lotes en orden: lo primero se cobra a precio de caja y lo que sobra a precio de pieza.
        long conCajas = 0;
        int i = 0;
        BigDecimal pendienteCaja = baseDe.getFirst();
        for (Tarifa.Parte parte : partes) {
            BigDecimal porCobrar = parte.cantidadBase();
            while (porCobrar.signum() > 0) {
                if (i < cajaDe.size()) {
                    Long precio = cajaDe.get(i).precioPorLote().get(parte.loteId());
                    if (precio == null) {
                        return new Resultado(importe, null); // La caja no tiene precio en ese lote.
                    }
                    BigDecimal toma = porCobrar.min(pendienteCaja);
                    conCajas += cobrar(toma, cajaDe.get(i).factor(), precio);
                    porCobrar = porCobrar.subtract(toma);
                    pendienteCaja = pendienteCaja.subtract(toma);
                    if (pendienteCaja.signum() <= 0) {
                        i++;
                        pendienteCaja = i < baseDe.size() ? baseDe.get(i) : BigDecimal.ZERO;
                    }
                } else {
                    Long precio = precioPieza.get(parte.loteId());
                    if (precio == null) {
                        return new Resultado(importe, null);
                    }
                    conCajas += cobrar(porCobrar, factorPieza, precio);
                    porCobrar = BigDecimal.ZERO;
                }
            }
        }
        return conCajas < importe ? new Resultado(conCajas, detalle.toString()) : new Resultado(importe, null);
    }

    private static long cobrar(BigDecimal base, BigDecimal factor, long precio) {
        return base.divide(factor, 10, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(precio))
                .setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    /** Formato corto de una cantidad entera de piezas. */
    private static final class Cantidades {
        static String entero(BigDecimal b) {
            return b.stripTrailingZeros().toPlainString();
        }
    }
}
