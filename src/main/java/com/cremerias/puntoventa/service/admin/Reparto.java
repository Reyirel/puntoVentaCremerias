package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.model.Unidad;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Cuando el almacén no alcanza para todos: a cada quien según lo que pide, y lo que sobra a quien menos tiene. */
public final class Reparto {

    /** @param hay lo que le queda a quien pide */
    public record Pide(String id, BigDecimal cantidad, BigDecimal hay) {
    }

    private Reparto() {
    }

    /** Cuánto le toca a cada uno. Nadie recibe más de lo que pidió y la suma nunca pasa de {@code disponible}. */
    public static Map<String, BigDecimal> entre(Unidad unidad, BigDecimal disponible, List<Pide> piden) {
        BigDecimal hay = disponible.max(BigDecimal.ZERO);
        BigDecimal total = piden.stream().map(Pide::cantidad).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, BigDecimal> toca = new LinkedHashMap<>();
        if (total.compareTo(hay) <= 0) {
            piden.forEach(p -> toca.put(p.id(), p.cantidad()));
            return toca;
        }
        int decimales = unidad == Unidad.PZA ? 0 : 3;
        BigDecimal queda = hay.setScale(decimales, RoundingMode.DOWN);
        for (Pide p : piden) {
            BigDecimal parte = hay.multiply(p.cantidad()).divide(total, decimales, RoundingMode.DOWN);
            toca.put(p.id(), parte);
            queda = queda.subtract(parte);
        }
        BigDecimal paso = BigDecimal.ONE.movePointLeft(decimales);
        List<Pide> primero = new ArrayList<>(piden);
        primero.sort(Comparator.comparing(Pide::hay));
        while (queda.signum() > 0) {
            boolean dio = false;
            for (Pide p : primero) {
                if (queda.signum() > 0 && toca.get(p.id()).add(paso).compareTo(p.cantidad()) <= 0) {
                    toca.merge(p.id(), paso, BigDecimal::add);
                    queda = queda.subtract(paso);
                    dio = true;
                }
            }
            if (!dio) {
                break;
            }
        }
        return toca;
    }
}
