package com.cremerias.puntoventa.util;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * Cuánto va mal la hora de esta computadora. La nube dice su hora en cada respuesta; desde ahí se cuenta con el reloj
 * interno (no cambia si alguien mueve la hora de Windows). Lo último que se supo se guarda: aunque no haya internet, una
 * hora anterior a esa seguro está atrasada. Que vaya adelantada solo se sabe cuando lo dice la nube.
 */
public final class HoraConfiable {

    /** Una hora más mal puesta que esto ya mueve ventas de lugar y hace que la nube crea viejos los cambios. */
    public static final Duration TOLERANCIA = Duration.ofMinutes(5);

    /** @param adelanto cuánto iba adelantada cuando contestó la nube (cero si iba bien o no se sabe) */
    private record Punto(Instant hora, long nanos, Duration adelanto) {
    }

    private final LongSupplier nanos;
    private volatile Punto punto;

    public HoraConfiable() {
        this(System::nanoTime);
    }

    HoraConfiable(LongSupplier nanos) {
        this.nanos = nanos;
    }

    /** Al abrir el programa: la última hora que se supo la vez anterior. */
    public void recordar(Instant guardada) {
        if (guardada != null && punto == null) {
            punto = new Punto(guardada, nanos.getAsLong(), Duration.ZERO);
        }
    }

    /** La nube acaba de contestar que son las {@code nube}, y esta computadora marca {@code aqui}. */
    public void confirmar(Instant nube, Instant aqui) {
        Duration adelanto = Duration.between(nube, aqui);
        punto = new Punto(nube, nanos.getAsLong(), adelanto.isNegative() ? Duration.ZERO : adelanto);
    }

    /** A estas alturas ya son por lo menos… (vacío si nunca ha contestado la nube). */
    public Optional<Instant> alMenos() {
        Punto p = punto;
        return p == null ? Optional.empty() : Optional.of(p.hora().plusNanos(nanos.getAsLong() - p.nanos()));
    }

    /** Cuánto va adelantada (o atrasada, si es negativo) una computadora que marca {@code aqui}; cero si va bien. */
    public Duration desfase(Instant aqui) {
        Punto p = punto;
        if (p == null) {
            return Duration.ZERO;
        }
        Duration d = Duration.between(p.hora().plusNanos(nanos.getAsLong() - p.nanos()), aqui);
        if (d.compareTo(TOLERANCIA.negated()) < 0) {
            return d;
        }
        // Al despertar la computadora el reloj interno puede quedarse corto: nunca más adelantada de lo que dijo la nube.
        return d.compareTo(TOLERANCIA) > 0 && p.adelanto().compareTo(TOLERANCIA) > 0
                ? d.compareTo(p.adelanto()) < 0 ? d : p.adelanto() : Duration.ZERO;
    }

    /** El mismo reloj, ya corregido con lo que se sabe. */
    public Clock corregido(Clock base) {
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return base.getZone();
            }

            @Override
            public Clock withZone(ZoneId zona) {
                return corregido(base.withZone(zona));
            }

            @Override
            public Instant instant() {
                Instant aqui = base.instant();
                return aqui.minus(desfase(aqui));
            }
        };
    }
}
