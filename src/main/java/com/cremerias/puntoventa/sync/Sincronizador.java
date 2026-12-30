package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.util.VersionApp;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.repository.SyncOutboxRepository;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalTime;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Mantiene la caja sincronizada con Supabase.
 *
 * <p>El sistema siempre escribe primero en la base local. Cada pocos segundos, si hay internet,
 * sube lo encolado en {@code sync_outbox} y baja lo que cambió en la nube (otras cajas, la web o
 * el móvil). Sin internet la caja sigue trabajando igual y se pone al día al volver la conexión.
 */
public class Sincronizador implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(Sincronizador.class);
    private static final int INTERVALO_SEGUNDOS = 10;
    private static final Duration INTERVALO_REPORTE = Duration.ofMinutes(1);
    private static final int TIMEOUT_MS = 2_500;
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Database database;
    /** Nulo si la caja no tiene conexión con la nube configurada. */
    private final ClienteSupabase nube;
    private final String dispositivoId;
    private final SyncOutboxRepository outbox = new SyncOutboxRepository();
    private final RegistroCaja registro;
    private final Subida subida;
    private final Bajada bajada;
    private final Repetidos repetidos;
    private volatile java.util.function.BooleanSupplier alguienTrabajando = () -> false;
    private final InetSocketAddress destino;

    private final ReadOnlyBooleanWrapper enLinea = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyIntegerWrapper pendientes = new ReadOnlyIntegerWrapper(0);
    private final ReadOnlyIntegerWrapper conProblema = new ReadOnlyIntegerWrapper(0);
    /** Cuánto va mal la hora de esta computadora (cero si va bien). */
    private final ReadOnlyObjectWrapper<Duration> desfaseReloj = new ReadOnlyObjectWrapper<>(Duration.ZERO);
    private final ReadOnlyObjectWrapper<EstadoNube> estado;
    private final ReadOnlyStringWrapper detalle = new ReadOnlyStringWrapper("");
    /** La nube rechazó la cuenta de esta caja: hay que volver a conectarla. */
    private volatile boolean cuentaRechazada;
    private final java.util.concurrent.CountDownLatch primeraRevision = new java.util.concurrent.CountDownLatch(1);
    /** Sube cada vez que llegan cambios de la nube: las pantallas lo escuchan para refrescarse al momento. */
    private final javafx.beans.property.ReadOnlyLongWrapper recibidos = new javafx.beans.property.ReadOnlyLongWrapper(0);
    private final ScheduledExecutorService ejecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread hilo = new Thread(r, "sincronizador");
        hilo.setDaemon(true);
        return hilo;
    });

    private String ultimoProblema;
    /** Cuándo avisó esta caja a la nube cómo está (se avisa cada minuto, no cada revisión). */
    private long ultimoReporteNanos;
    private boolean yaReporto;
    private long horaGuardadaNanos;
    private boolean yaGuardoHora;
    private boolean reporteFallido;

    /** @param porConectar sin nube todavía, pero se conecta sola al entrar un administrador */
    public Sincronizador(Database database, String dispositivoId, ClienteSupabase nube, boolean porConectar) {
        this.database = database;
        this.nube = nube;
        this.dispositivoId = dispositivoId;
        this.registro = new RegistroCaja(database, dispositivoId);
        this.subida = new Subida(database);
        this.bajada = new Bajada(database);
        this.repetidos = new Repetidos(database, bajada);
        this.estado = new ReadOnlyObjectWrapper<>(nube == null ? EstadoNube.SOLO_LOCAL : EstadoNube.SIN_CONEXION);
        // Se revisa que se alcance Supabase; sin nube configurada, solo si hay internet.
        this.destino = nube == null
                ? new InetSocketAddress("1.1.1.1", 443)
                : InetSocketAddress.createUnresolved(nube.config().url().getHost(), 443);
        if (nube == null) {
            detalle.set(porConectar
                    ? "Esta caja todavía no está conectada a la nube: se conecta sola cuando entra cualquier"
                            + " usuario de la nube, con internet. Sus datos se cambian por los de la nube."
                    : "Esta caja no tiene configurada la conexión con la nube: todo se guarda solo aquí.");
        }
    }

    /**
     * Lo repetido solo se une sin nadie dentro: cambia el identificador del usuario y de productos que una
     * pantalla abierta puede estar usando.
     */
    public void siAlguienTrabaja(java.util.function.BooleanSupplier alguien) {
        this.alguienTrabajando = alguien;
    }

    /**
     * Supabase ya no acepta la cuenta de esta caja (por ejemplo, se limpió la base de la nube): la
     * caja se vuelve a conectar al siguiente inicio de sesión.
     */
    public javafx.beans.property.ReadOnlyLongProperty recibidosProperty() {
        return recibidos.getReadOnlyProperty();
    }

    /** Una pantalla recibió el rechazo antes que la sincronización: ya se puede volver a conectar. */
    public void avisarCuentaRechazada() {
        cuentaRechazada = true;
    }

    /** Espera (fuera del hilo de la interfaz) a que termine la primera sincronización, bien o mal. */
    public void esperarPrimeraRevision(Duration maximo) {
        try {
            primeraRevision.await(maximo.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public boolean cuentaDeCajaRechazada() {
        return cuentaRechazada;
    }

    public boolean enLinea() {
        return enLinea.get();
    }

    /** Cambios que la nube rechazó varias veces seguidas: se muestran a la persona con qué hacer. */
    public ReadOnlyIntegerProperty conProblemaProperty() {
        return conProblema.getReadOnlyProperty();
    }

    public java.util.List<SyncOutboxRepository.ConProblema> cambiosConProblema() {
        return database.con(c -> outbox.conProblema(c, 200));
    }

    /** Vuelve a intentar desde cero lo que la nube rechazó y sincroniza en ese momento. */
    public void reintentarConProblema() {
        database.con(outbox::reintentarConProblema);
        revisarAhora();
    }

    /** Positivo si la hora de esta computadora va adelantada, negativo si va atrasada, cero si va bien. */
    public ReadOnlyObjectProperty<Duration> desfaseRelojProperty() {
        return desfaseReloj.getReadOnlyProperty();
    }

    public ReadOnlyIntegerProperty pendientesProperty() {
        return pendientes.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<EstadoNube> estadoProperty() {
        return estado.getReadOnlyProperty();
    }

    /** Explicación del estado (última sincronización o el error), para mostrar al pasar el mouse. */
    public ReadOnlyStringProperty detalleProperty() {
        return detalle.getReadOnlyProperty();
    }

    public void iniciar() {
        if (nube != null) {
            int interrumpidos = database.con(outbox::reiniciarEnvios);
            if (interrumpidos > 0) {
                log.info("{} cambios se estaban subiendo cuando se cerró la app: vuelven a la cola", interrumpidos);
            }
            database.con(outbox::quitarDobles);
            int rechazados = database.con(outbox::reintentarRechazados);
            if (rechazados > 0) {
                log.info("{} cambios que la nube había rechazado se vuelven a intentar", rechazados);
            }
        }
        ejecutor.scheduleWithFixedDelay(() -> {
            try {
                revisar();
            } finally {
                primeraRevision.countDown();
            }
        }, 0, INTERVALO_SEGUNDOS, TimeUnit.SECONDS);
        if (nube != null) {
            // Con la caja ya en marcha y de a pocos, para no detener a quien cobra.
            ejecutor.scheduleWithFixedDelay(this::olvidarLoSubido, 2, 24 * 60, TimeUnit.MINUTES);
        }
    }

    private void olvidarLoSubido() {
        try {
            String antesDe = com.cremerias.puntoventa.util.Tiempo.formatear(java.time.Instant.now().minus(Duration.ofDays(30)));
            int total = 0;
            int quitados;
            do {
                quitados = database.enTransaccion(c -> outbox.olvidarSubidos(c, antesDe, 5_000));
                total += quitados;
            } while (quitados > 0 && !ejecutor.isShutdown());
            if (total > 0) {
                log.info("Se olvidaron {} cambios que subieron hace más de 30 días", total);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo limpiar la lista de cambios ya subidos; se intenta mañana", e);
        }
    }

    /**
     * Aparta en la nube un documento que solo una computadora puede registrar (llamada directa, no
     * por la cola: hay que saberlo antes de guardar). No usar desde el hilo de la interfaz.
     */
    /**
     * Cómo están todas las cajas de la empresa (último aviso, pendientes, versión). Necesita
     * internet; solo responde a una caja del almacén central.
     */
    public java.util.List<EstadoCajas.Caja> estadoCajas() throws IOException, ErrorNube {
        if (nube == null) {
            throw new IllegalStateException("Esta computadora no está conectada a la nube.");
        }
        return EstadoCajas.consultar(nube);
    }

    /**
     * La conexión de esta caja con la nube, para consultar (rutas, jornadas, vehículos…). Lo que
     * cambia datos del panel lo hace {@link PanelNube} con la sesión del administrador.
     */
    public Nube nube() {
        Nube prueba = nubeDePrueba;
        if (prueba != null) {
            return prueba;
        }
        if (nube == null) {
            throw new IllegalStateException("Esta computadora no está conectada a la nube.");
        }
        return nube;
    }

    private volatile Nube nubeDePrueba;

    /** Solo pruebas: lo que regresa {@link #nube()} para las pantallas de rutas. */
    public void usarNubeDePrueba(Nube prueba) {
        this.nubeDePrueba = prueba;
    }

    public Apartados.Apartado apartar(String tipo, String clave) {
        return Apartados.apartar(nubeDePrueba != null ? nubeDePrueba : nube, dispositivoId, tipo, clave);
    }

    public Apartados.Apartado apartarTodos(java.util.Collection<String> claves) {
        return Apartados.apartarTodos(nubeDePrueba != null ? nubeDePrueba : nube, dispositivoId, claves);
    }

    /** Aparta lo poco que queda mientras se cobra. Sin internet contesta en ese momento, sin esperar a la red. */
    public MercanciaApartada.Resultado apartarMercancia(String sucursalId, String ventaId,
                                                        java.util.List<com.cremerias.puntoventa.service.UltimasPiezas.Escaso> escasos) {
        if (nubeDePrueba == null && nube != null && !enLinea()) {
            return MercanciaApartada.Resultado.de(MercanciaApartada.Estado.SIN_COMPROBAR);
        }
        return MercanciaApartada.apartar(nubeDePrueba != null ? nubeDePrueba : nube, dispositivoId, sucursalId, ventaId, escasos);
    }

    public void soltarMercancia(String ventaId) {
        MercanciaApartada.soltar(nubeDePrueba != null ? nubeDePrueba : nube, dispositivoId, ventaId);
    }

    /** Las fotos de un surtido que se recibió en otra computadora; vacío si esta caja no usa la nube. */
    public java.util.List<String> fotosSurtido(String surtidoId) throws java.io.IOException, ErrorNube {
        java.util.List<String> fotos = new java.util.ArrayList<>();
        if (nube != null) {
            var p = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("p_surtido", surtidoId);
            var r = nube.rpc("ver_fotos_surtido", p);
            if (r != null) {
                r.forEach(f -> fotos.add(f.asText()));
            }
        }
        return fotos;
    }

    /** Fuerza una revisión inmediata (ej. después de guardar algo). */
    public void revisarAhora() {
        ejecutor.execute(this::revisar);
    }

    private void revisar() {
        boolean conectado = hayConexion();
        int porSubir = contarPendientes();
        if (conectado != enLinea.get()) {
            log.info(conectado ? "Conexión a internet restablecida" : "Sin conexión a internet: modo local");
        }
        publicar(conectado, porSubir, null, null);
        if (nube == null) {
            return;
        }
        guardarHora();
        if (!conectado) {
            publicar(false, porSubir, EstadoNube.SIN_CONEXION,
                    "Sin internet: todo se guarda en la caja y se sube al volver la conexión.");
            return;
        }
        // Sin cuenta no se sube nada: el aviso de conectar se queda quieto en vez de parpadear cada 10 segundos.
        if (!cuentaRechazada && (porSubir > 0 || estado.get() != EstadoNube.AL_DIA)) {
            publicar(true, porSubir, EstadoNube.SINCRONIZANDO, "Subiendo y bajando cambios…");
        }
        try {
            registro.asegurar(nube, nube.config().correo());
            boolean libre = !alguienTrabajando.getAsBoolean();
            if (libre) {
                repetidos.unir(nube);
            }
            int subidos = 0;
            ErrorNube falla = null;
            try {
                subidos = subida.subir(nube);
            } catch (ErrorNube e) {
                if (e instanceof CuentaDeCajaInvalida || e.estado() == 401) {
                    throw e;
                }
                // Que algo no suba no debe dejar a la caja sin precios ni surtidos nuevos.
                falla = e;
            }
            // Al unir uno puede aparecer otro que dependía de él (la categoría y luego su producto).
            for (int i = 0; i < 3 && falla == null && libre && !alguienTrabajando.getAsBoolean() && repetidos.unir(nube) > 0; i++) {
                subidos += subida.subir(nube);
            }
            int bajados = bajada.bajar(nube);
            if (subidos > 0 || bajados > 0) {
                log.info("Sincronizado con la nube: {} cambios subidos, {} registros bajados", subidos, bajados);
            }
            if (bajados > 0) {
                Platform.runLater(() -> recibidos.set(recibidos.get() + 1));
            }
            if (falla != null) {
                throw falla;
            }
            int rechazados = database.con(outbox::contarRechazados);
            String hecho = "Última sincronización: " + LocalTime.now().format(HORA)
                    + (rechazados > 0 ? "\n" + rechazados + " cambios no se pudieron subir: tócalo para verlos" : "");
            ultimoProblema = null;
            cuentaRechazada = false;
            int quedan = contarPendientes();
            reportarEstado(quedan, rechazados);
            publicar(true, quedan, EstadoNube.AL_DIA, hecho);
        } catch (IOException e) {
            avisar("Se perdió la conexión con la nube: " + e.getMessage(), null);
            publicar(false, contarPendientes(), EstadoNube.SIN_CONEXION,
                    "Se perdió la conexión con la nube; se reintenta en unos segundos.");
        } catch (ErrorNube e) {
            cuentaRechazada = e instanceof CuentaDeCajaInvalida;
            avisar("No se pudo sincronizar con la nube: " + e.getMessage(), null);
            int quedan = contarPendientes();
            // Hay internet pero algo falla: que el administrador la vea en línea y con lo que se le junta.
            reportarEstado(quedan, contarRechazados());
            publicar(true, quedan, cuentaRechazada ? EstadoNube.POR_CONECTAR : EstadoNube.ERROR, cuentaRechazada
                    ? "Se conecta una sola vez, con un administrador que ya entre en otra caja o en la página web."
                    : e.getMessage());
        } catch (RuntimeException e) {
            avisar("Error al sincronizar con la nube", e);
            int quedan = contarPendientes();
            reportarEstado(quedan, contarRechazados());
            publicar(true, quedan, EstadoNube.ERROR, String.valueOf(e.getMessage()));
        }
    }

    /** Cada minuto, también sin internet: al volver a abrir se sabe si la computadora quedó con una hora ya pasada. */
    void guardarHora() {
        long ahora = System.nanoTime();
        if (yaGuardoHora && ahora - horaGuardadaNanos < INTERVALO_REPORTE.toNanos()) {
            return;
        }
        nube.hora().alMenos().ifPresent(hora -> {
            try {
                database.con(c -> {
                    new com.cremerias.puntoventa.repository.ConfigLocalRepository().guardar(c,
                            com.cremerias.puntoventa.repository.ConfigLocalRepository.HORA_BUENA,
                            com.cremerias.puntoventa.util.Tiempo.formatear(hora));
                    return null;
                });
                yaGuardoHora = true;
                horaGuardadaNanos = ahora;
            } catch (RuntimeException e) {
                log.warn("No se pudo guardar la última hora que dijo la nube", e);
            }
        });
    }

    /** Avisa a la nube que esta caja sigue viva, cada minuto. Si falla, no detiene la sincronización. */
    private void reportarEstado(int quedan, int rechazados) {
        // Reloj interno: si la hora de Windows se corrige hacia atrás, la caja no deja de avisar.
        long ahora = System.nanoTime();
        if (yaReporto && ahora - ultimoReporteNanos < INTERVALO_REPORTE.toNanos()) {
            return;
        }
        yaReporto = true;
        ultimoReporteNanos = ahora;
        try {
            EstadoCajas.reportar(nube, quedan, rechazados, VersionApp.actual());
            reporteFallido = false;
        } catch (IOException | ErrorNube | RuntimeException e) {
            if (!reporteFallido) {
                log.warn("No se pudo avisar a la nube el estado de esta caja: {}", e.getMessage());
            }
            reporteFallido = true;
        }
    }

    private int contarConProblema() {
        try {
            return database.con(outbox::contarConProblema);
        } catch (RuntimeException e) {
            return conProblema.get();
        }
    }

    private int contarRechazados() {
        try {
            return database.con(outbox::contarRechazados);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private int contarPendientes() {
        try {
            return database.con(outbox::contarPendientes);
        } catch (RuntimeException e) {
            log.warn("No se pudo leer la cola de sincronización", e);
            return pendientes.get();
        }
    }

    /** Escribe en el log solo cuando el problema cambia (no cada 10 segundos). */
    private void avisar(String problema, RuntimeException causa) {
        if (Objects.equals(problema, ultimoProblema)) {
            return;
        }
        ultimoProblema = problema;
        if (causa != null) {
            log.error(problema, causa);
        } else {
            log.warn(problema);
        }
    }

    private void publicar(boolean conectado, int porSubir, EstadoNube nuevoEstado, String nuevoDetalle) {
        int problemas = contarConProblema();
        Platform.runLater(() -> {
            conProblema.set(problemas);
            desfaseReloj.set(nube == null ? Duration.ZERO : nube.desfaseReloj());
            enLinea.set(conectado);
            pendientes.set(porSubir);
            if (nuevoEstado != null) {
                estado.set(nuevoEstado);
                detalle.set(nuevoDetalle);
            }
        });
    }

    private boolean hayConexion() {
        try (Socket socket = new Socket()) {
            InetSocketAddress direccion = destino.isUnresolved()
                    ? new InetSocketAddress(destino.getHostString(), destino.getPort())
                    : destino;
            socket.connect(direccion, TIMEOUT_MS);
            return true;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    /**
     * Detiene las revisiones y espera (poco) a que termine la que esté en curso, para que nada siga
     * usando la base después de cerrar la app.
     */
    public void close() {
        ejecutor.shutdownNow();
        try {
            if (!ejecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("La sincronización no terminó a tiempo al cerrar; lo pendiente se sube al volver a abrir");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
