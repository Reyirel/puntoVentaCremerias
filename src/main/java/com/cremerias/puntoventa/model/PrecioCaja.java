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
 * cobra. Con varios tamaños de caja se prueban las combinaciones y queda la más barata (20 piezas pueden
 * ser dos cajas de 10 y no una de 12 con 8 sueltas). Lo usan igual el carrito de la caja y el registro de la venta, para que coincidan.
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

    /** Tope para que un catálogo raro (muchos tamaños que no se acomodan entre sí) no haga lenta la caja. */
    private static final int MAXIMO_MANERAS = 2000;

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
        return aplicar(pieza.factor(), precios(pieza), pieza.cajas(), partes, importe);
    }

    private static Map<String, Long> precios(Producto p) {
        Map<String, Long> precios = new java.util.HashMap<>();
        p.tramos().forEach(t -> precios.put(t.loteId(), t.precioCentavos()));
        if (p.tramoExtra() != null) {
            precios.putIfAbsent(p.tramoExtra().loteId(), p.tramoExtra().precioCentavos());
        }
        return precios;
    }

    /** El renglón listo para {@link #juntar}, o nulo si a granel, con merma o sin una caja más grande. */
    static Renglon paraJuntar(Producto p, List<Tarifa.Parte> partes, long importe) {
        return p.unidad().esGranel() || p.mermaPct().signum() > 0 || p.cajas().isEmpty() ? null
                : new Renglon(p.factor(), precios(p), p.cajas(), partes, importe);
    }

    /**
     * Cuántas cajas de cada tamaño probar (de la más grande a la más chica); cada número es un tope. La primera manera
     * es llenar siempre la más grande. En las demás una caja se lleva todo lo que se pueda y de las otras basta probar
     * pocas: tantas como para que sus piezas ya se acomoden completas en aquella.
     */
    private static List<long[]> maneras(List<Caja> cajas, BigDecimal total) {
        List<long[]> maneras = new ArrayList<>();
        long[] todas = new long[cajas.size()];
        java.util.Arrays.fill(todas, Long.MAX_VALUE);
        maneras.add(todas);
        for (int mejor = 0; mejor < cajas.size() && cajas.size() > 1; mejor++) {
            maneras(cajas, mejor, 0, total, new long[cajas.size()], maneras);
        }
        return maneras;
    }

    private static void maneras(List<Caja> cajas, int mejor, int i, BigDecimal queda, long[] van, List<long[]> maneras) {
        if (maneras.size() >= MAXIMO_MANERAS) {
            return;
        }
        if (i == cajas.size()) {
            long[] manera = van.clone();
            manera[mejor] = queda.divide(cajas.get(mejor).factor(), 0, RoundingMode.DOWN).longValueExact();
            maneras.add(manera);
            return;
        }
        if (i == mejor) {
            maneras(cajas, mejor, i + 1, queda, van, maneras);
            return;
        }
        BigDecimal factor = cajas.get(i).factor();
        BigDecimal sobra = queda;
        BigDecimal piezas = BigDecimal.ZERO;
        for (long n = 0; sobra.signum() >= 0; n++) {
            if (n > 0 && piezas.remainder(cajas.get(mejor).factor()).signum() == 0) {
                break; // esas piezas ya caben exactas en la otra caja
            }
            van[i] = n;
            maneras(cajas, mejor, i + 1, sobra, van, maneras);
            sobra = sobra.subtract(factor);
            piezas = piezas.add(factor);
        }
        van[i] = 0;
    }

    /** Cálculo puro: cobra las cajas completas y lo que sobra, con la combinación de cajas que salga más barata. */
    public static Resultado aplicar(BigDecimal factorPieza, Map<String, Long> precioPieza, List<Caja> cajas,
                             List<Tarifa.Parte> partes, long importe) {
        BigDecimal totalBase = partes.stream().map(Tarifa.Parte::cantidadBase).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Caja> candidatas = cajas.stream()
                .filter(c -> c.factor().compareTo(factorPieza) > 0
                        && c.factor().remainder(factorPieza).signum() == 0)
                .sorted(Comparator.comparing(Caja::factor).reversed())
                .toList();
        Resultado mejor = new Resultado(importe, null);
        for (long[] manera : maneras(candidatas, totalBase)) {
            Resultado r = aplicar(factorPieza, precioPieza, candidatas, manera, totalBase, partes, importe);
            if (r.importe() < mejor.importe()) {
                mejor = r;
            }
        }
        return mejor;
    }

    private static Resultado aplicar(BigDecimal factorPieza, Map<String, Long> precioPieza, List<Caja> candidatas,
                                     long[] manera, BigDecimal totalBase, List<Tarifa.Parte> partes, long importe) {
        // Cuántas unidades base se cobran con cada caja.
        List<Caja> cajaDe = new ArrayList<>();
        List<BigDecimal> baseDe = new ArrayList<>();
        BigDecimal restante = totalBase;
        StringBuilder detalle = new StringBuilder();
        for (int k = 0; k < candidatas.size(); k++) {
            Caja c = candidatas.get(k);
            BigDecimal cuantas = restante.divide(c.factor(), 0, RoundingMode.DOWN).min(BigDecimal.valueOf(manera[k]));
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
            detalle.append(Cantidades.piezas(base, factorPieza)).append(" pzas a precio de ").append(c.nombre());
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

    /**
     * Un renglón por pieza de un producto, para juntarlo con los demás de la misma venta.
     *
     * @param factor        unidades base de su presentación (pieza = 1, paquete de 5 = 5)
     * @param precioPorLote precio de su presentación en cada lote
     * @param cajas         presentaciones mayores que la suya
     * @param importe       lo que se cobraría sin juntarlo (con su mayoreo, promoción o caja propia)
     */
    public record Renglon(BigDecimal factor, Map<String, Long> precioPorLote, List<Caja> cajas,
                          List<Tarifa.Parte> partes, long importe) {

        private BigDecimal base() {
            return partes.stream().map(Tarifa.Parte::cantidadBase).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    /** Lo que se cobra en cada renglón (nulo en el que no puso nada para la caja) y cómo se juntó. */
    public record Junto(List<Long> importes, String detalle) {
    }

    /** Lo que un renglón pone para una caja. */
    private record Aporte(Caja caja, BigDecimal base) {
    }

    /**
     * Cinco sueltas y un paquete de 5 también hacen una caja de 10. Solo aplica si todo junto sale más barato que
     * cobrar cada renglón por su lado; el descuento se reparte entre ellos, así que ninguno sube.
     *
     * @return nulo si no conviene o no se junta ninguna caja
     */
    public static Junto juntar(List<Renglon> renglones) {
        if (renglones.size() < 2) {
            return null;
        }
        // Dos maneras de llenar la caja: primero con los paquetes o primero con las sueltas. Se cobra la más barata.
        // Y con varios tamaños de caja, la combinación que salga más barata.
        Map<String, Caja> porId = new java.util.HashMap<>();
        renglones.forEach(r -> r.cajas().forEach(c -> porId.putIfAbsent(c.presentacionId(), c)));
        List<Caja> cajas = porId.values().stream()
                .sorted(Comparator.comparing(Caja::factor).reversed().thenComparing(Caja::presentacionId)).toList();
        BigDecimal base = renglones.stream().map(Renglon::base).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Comparator<Integer>> ordenes = List.of(Comparator.comparing(i -> renglones.get(i).factor().negate()),
                Comparator.comparing(i -> renglones.get(i).factor()));
        Junto mejor = null;
        for (long[] manera : maneras(cajas, base)) {
            for (Comparator<Integer> orden : ordenes) {
                Junto junto = juntar(renglones, cajas, manera, orden);
                if (junto != null && (mejor == null || total(junto, renglones) < total(mejor, renglones))) {
                    mejor = junto;
                }
            }
        }
        return mejor;
    }

    private static long total(Junto junto, List<Renglon> renglones) {
        long suma = 0;
        for (int i = 0; i < renglones.size(); i++) {
            Long importe = junto.importes().get(i);
            suma += importe == null ? renglones.get(i).importe() : importe;
        }
        return suma;
    }

    private static Junto juntar(List<Renglon> renglones, List<Caja> cajas, long[] manera, Comparator<Integer> orden) {
        BigDecimal[] queda = renglones.stream().map(Renglon::base).toArray(BigDecimal[]::new);
        List<List<Aporte>> aportes = new ArrayList<>();
        renglones.forEach(r -> aportes.add(new ArrayList<>()));
        BigDecimal menor = renglones.stream().map(Renglon::factor).min(Comparator.naturalOrder()).orElseThrow();
        StringBuilder detalle = new StringBuilder();
        for (int k = 0; k < cajas.size(); k++) {
            Caja caja = cajas.get(k);
            List<Integer> menores = java.util.stream.IntStream.range(0, renglones.size()).boxed()
                    .filter(i -> renglones.get(i).factor().compareTo(caja.factor()) < 0).sorted(orden).toList();
            BigDecimal[] pone = new BigDecimal[renglones.size()];
            java.util.Arrays.fill(pone, BigDecimal.ZERO);
            BigDecimal deEsta = BigDecimal.ZERO;
            for (long n = 0; n < manera[k] && llenar(caja, menores, renglones, queda, pone); n++) {
                deEsta = deEsta.add(caja.factor());
            }
            if (deEsta.signum() > 0) {
                menores.stream().filter(i -> pone[i].signum() > 0).forEach(i -> aportes.get(i).add(new Aporte(caja, pone[i])));
                detalle.append(detalle.isEmpty() ? "" : " + ").append(Cantidades.piezas(deEsta, menor)).append(" pzas a precio de ")
                        .append(caja.nombre());
            }
        }
        long antes = 0;
        int juntos = 0;
        BigDecimal exacto = BigDecimal.ZERO;
        for (int i = 0; i < renglones.size(); i++) {
            if (aportes.get(i).isEmpty()) {
                continue;
            }
            BigDecimal suyo = cobrar(renglones.get(i), aportes.get(i));
            if (suyo == null) {
                return null; // falta un precio en ese lote
            }
            juntos++;
            antes += renglones.get(i).importe();
            exacto = exacto.add(suyo);
        }
        long total = exacto.setScale(0, RoundingMode.HALF_UP).longValueExact();
        if (juntos < 2 || total >= antes) {
            return null;
        }
        // Se reparte según lo que costaba cada renglón; los centavos se redondean sobre lo acumulado para que cuadre.
        List<Long> importes = new ArrayList<>();
        long acumulado = 0;
        long cobrado = 0;
        for (int i = 0; i < renglones.size(); i++) {
            if (aportes.get(i).isEmpty()) {
                importes.add(null);
                continue;
            }
            acumulado += renglones.get(i).importe();
            long hasta = BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(acumulado))
                    .divide(BigDecimal.valueOf(antes), 0, RoundingMode.HALF_UP).longValueExact();
            importes.add(hasta - cobrado);
            cobrado = hasta;
        }
        return new Junto(java.util.Collections.unmodifiableList(importes), "Juntando los renglones: " + detalle);
    }

    /** Llena una caja más con unidades completas de cada renglón; si no se completa exacta, no toma nada. */
    private static boolean llenar(Caja caja, List<Integer> menores, List<Renglon> renglones, BigDecimal[] queda,
                                  BigDecimal[] pone) {
        BigDecimal falta = caja.factor();
        BigDecimal[] toma = new BigDecimal[queda.length];
        for (int i : menores) {
            BigDecimal factor = renglones.get(i).factor();
            toma[i] = falta.min(queda[i]).divide(factor, 0, RoundingMode.DOWN).multiply(factor);
            falta = falta.subtract(toma[i]);
        }
        if (falta.signum() != 0) {
            return false;
        }
        for (int i : menores) {
            queda[i] = queda[i].subtract(toma[i]);
            pone[i] = pone[i].add(toma[i]);
        }
        return true;
    }

    /** Lo que cuesta un renglón sin redondear: lo que puso a precio de caja y el resto a su precio, lote por lote. */
    private static BigDecimal cobrar(Renglon r, List<Aporte> aportes) {
        BigDecimal suma = BigDecimal.ZERO;
        int i = 0;
        BigDecimal pendiente = aportes.getFirst().base();
        for (Tarifa.Parte parte : r.partes()) {
            BigDecimal porCobrar = parte.cantidadBase();
            while (porCobrar.signum() > 0) {
                Caja caja = i < aportes.size() ? aportes.get(i).caja() : null;
                Long precio = (caja == null ? r.precioPorLote() : caja.precioPorLote()).get(parte.loteId());
                if (precio == null) {
                    return null;
                }
                BigDecimal toma = caja == null ? porCobrar : porCobrar.min(pendiente);
                suma = suma.add(toma.multiply(BigDecimal.valueOf(precio))
                        .divide(caja == null ? r.factor() : caja.factor(), 10, RoundingMode.HALF_UP));
                porCobrar = porCobrar.subtract(toma);
                if (caja != null) {
                    pendiente = pendiente.subtract(toma);
                    if (pendiente.signum() <= 0 && ++i < aportes.size()) {
                        pendiente = aportes.get(i).base();
                    }
                }
            }
        }
        return suma;
    }

    private static final class Cantidades {
        /** Cuántas piezas son. En lo que se lleva por kilos (barras de 0.400 kg), la cantidad base son kilos. */
        static String piezas(BigDecimal base, BigDecimal pieza) {
            BigDecimal b = pieza.stripTrailingZeros().scale() > 0 ? base.divide(pieza, 0, RoundingMode.HALF_UP) : base;
            return b.stripTrailingZeros().toPlainString();
        }
    }
}
