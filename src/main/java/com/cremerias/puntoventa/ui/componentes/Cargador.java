package com.cremerias.puntoventa.ui.componentes;

import javafx.concurrent.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Ejecuta consultas y guardados fuera del hilo de la interfaz y entrega el resultado en él.
 *
 * <p>Cada pantalla usa su propio {@code Cargador}: si se pide una carga nueva antes de que
 * termine la anterior (por ejemplo, al cambiar un filtro), el resultado viejo se descarta y nunca
 * pisa al nuevo. Cada consulta abre su propia conexión a SQLite (modo WAL), así que no estorba a la
 * caja ni a la sincronización.
 */
public final class Cargador {

    private static final Logger log = LoggerFactory.getLogger(Cargador.class);
    /**
     * Sin tope: eran 2 y, con internet lento, dos consultas a la nube (hasta un minuto cada una) dejaban a «Ventas»
     * formada detrás, cargando sin fin, aunque solo leyera de esta computadora.
     */
    private static final ExecutorService HILOS = Executors.newCachedThreadPool(r -> {
        Thread hilo = new Thread(r, "carga-ui");
        hilo.setDaemon(true);
        return hilo;
    });

    /** Para repartir una carga grande sin ocupar toda la computadora: la caja puede estar cobrando. */
    private static final ExecutorService VARIOS = Executors.newFixedThreadPool(
            Math.clamp(Runtime.getRuntime().availableProcessors() - 1, 1, 3), r -> {
                Thread hilo = new Thread(r, "carga-varios");
                hilo.setDaemon(true);
                return hilo;
            });

    private static final java.util.concurrent.atomic.AtomicInteger PENDIENTES = new java.util.concurrent.atomic.AtomicInteger();

    private int generacion;

    /** Si hay algo leyéndose que todavía no se pone en la pantalla. */
    public static boolean trabajando() {
        return PENDIENTES.get() > 0;
    }

    /** Carga en segundo plano; solo entrega el resultado de la petición más reciente. */
    public <T> void cargar(Callable<T> trabajo, Consumer<T> alTerminar, Consumer<Throwable> alFallar) {
        int esta = ++generacion;
        ejecutar(trabajo, r -> {
            if (esta == generacion) {
                try {
                    alTerminar.accept(r);
                } catch (RuntimeException | LinkageError error) {
                    // Si algo falla al pintar, se dice y se puede reintentar: antes se quedaba «Cargando…» para siempre.
                    log.error("No se pudo mostrar lo que se cargó", error);
                    if (esta == generacion) {
                        alFallar.accept(error);
                    }
                }
            }
        }, e -> {
            if (esta == generacion) {
                alFallar.accept(e);
            }
        });
    }

    /**
     * Lo mismo para cada cosa (p. ej. cada sucursal), varias a la vez y en el mismo orden. Se llama desde el trabajo de
     * una carga, nunca desde el hilo de la interfaz, y lo que se pide no puede volver a llamar aquí.
     */
    public static <A, B> java.util.List<B> cadaUno(java.util.List<A> cosas, java.util.function.Function<A, B> trabajo) {
        if (cosas.size() < 2) {
            return cosas.stream().map(trabajo).toList();
        }
        var pedidos = cosas.stream().map(x -> VARIOS.submit(() -> trabajo.apply(x))).toList();
        java.util.List<B> hechos = new java.util.ArrayList<>();
        try {
            for (var p : pedidos) {
                hechos.add(p.get());
            }
            return hechos;
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Se interrumpió la carga.", e);
        } finally {
            pedidos.forEach(p -> p.cancel(false));
        }
    }

    /**
     * Empieza algo tardado mientras la carga sigue con lo demás; {@code get()} espera su resultado. Con las mismas
     * reglas que {@link #cadaUno}.
     */
    public static <T> java.util.function.Supplier<T> aparte(java.util.function.Supplier<T> trabajo) {
        var pedido = VARIOS.submit(trabajo::get);
        return () -> {
            try {
                return pedido.get();
            } catch (java.util.concurrent.ExecutionException e) {
                throw e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Se interrumpió la carga.", e);
            }
        };
    }

    /** Olvida las cargas en curso (la pantalla se cerró o cambió de contexto). */
    public void cancelar() {
        generacion++;
    }

    /** Trabajo suelto en segundo plano (guardados): siempre entrega su resultado. */
    public static <T> void ejecutar(Callable<T> trabajo, Consumer<T> alTerminar, Consumer<Throwable> alFallar) {
        Task<T> tarea = new Task<>() {
            @Override
            protected T call() throws Exception {
                return trabajo.call();
            }
        };
        tarea.setOnSucceeded(e -> {
            PENDIENTES.decrementAndGet();
            alTerminar.accept(tarea.getValue());
        });
        tarea.setOnFailed(e -> {
            PENDIENTES.decrementAndGet();
            Throwable error = tarea.getException();
            if (!(error instanceof IllegalArgumentException || error instanceof IllegalStateException)) {
                log.warn("Falló una operación en segundo plano", error);
            }
            alFallar.accept(error);
        });
        PENDIENTES.incrementAndGet();
        HILOS.submit(tarea);
    }
}
