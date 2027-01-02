package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Nomina;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.NominaRepository;
import com.cremerias.puntoventa.repository.PagoPersonalRepository;
import com.cremerias.puntoventa.util.Cambios;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Salario y comida de cada empleado por semana (lunes de inicio). Una sola captura por
 * sucursal/empleado/semana: volver a capturarla corrige la anterior (no hay baja, igual que la
 * meta mensual). Una semana pagada ya no se cambia, salvo que primero se le quite lo pagado. Solo el administrador; se valida aquí, no solo en la UI.
 */
public class NominaService {

    /** Hasta dónde se busca su último sueldo completo. */
    public static final int SEMANAS_ATRAS = 8;

    /** Más que esto en una semana es un dedazo (un cero de más), no un sueldo. */
    static final long MAXIMO_SEMANAL = 100_000_00L;
    private static final long PRIMER_SUELDO_ALTO = 1_000_000;

    private final Database database;
    private final String dispositivoId;
    private final NominaRepository nomina = new NominaRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final PagoPersonalRepository pagos = new PagoPersonalRepository();

    public NominaService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Lunes de cada semana del mes (la primera semana puede empezar antes del día 1, no aquí). */
    public static List<LocalDate> semanasDelMes(YearMonth mes) {
        List<LocalDate> semanas = new ArrayList<>();
        LocalDate lunes = mes.atDay(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
        LocalDate ultimo = mes.atEndOfMonth();
        while (!lunes.isAfter(ultimo)) {
            semanas.add(lunes);
            lunes = lunes.plusWeeks(1);
        }
        return semanas;
    }

    /** @param sucursalId nulo para todas las sucursales */
    public List<Nomina> listar(Usuario quien, String sucursalId, YearMonth mes) {
        validarAdmin(quien);
        return database.con(c -> nomina.listar(c, sucursalId, mes.atDay(1), mes.atEndOfMonth()));
    }

    /** Suma de nómina del periodo (cualquier rango), para la utilidad neta de Indicadores. */
    public long totalPeriodo(Usuario quien, String sucursalId, LocalDate desde, LocalDate hasta) {
        validarAdmin(quien);
        return database.con(c -> nomina.sumar(c, sucursalId, desde, hasta));
    }

    /** Lo capturado para ese empleado y semana, para precargar el diálogo de edición. */
    public Optional<Nomina> capturada(Usuario quien, String sucursalId, String usuarioId, LocalDate semanaInicio) {
        validarAdmin(quien);
        return database.con(c -> nomina.buscar(c, sucursalId, usuarioId, semanaInicio));
    }

    public String guardar(Usuario quien, String sucursalId, String usuarioId, LocalDate semanaInicio,
                          long salarioCentavos, long comidaCentavos) {
        validarAdmin(quien);
        if (sucursalId == null || usuarioId == null) {
            throw new IllegalArgumentException("Elige la sucursal y el empleado.");
        }
        if (semanaInicio == null || semanaInicio.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("La semana debe empezar en lunes.");
        }
        if (salarioCentavos < 0 || comidaCentavos < 0) {
            throw new IllegalArgumentException("El salario y la comida no pueden ser negativos.");
        }
        if (Math.max(salarioCentavos, comidaCentavos) > MAXIMO_SEMANAL) {
            throw new IllegalArgumentException("Son más de " + Dinero.formatear(MAXIMO_SEMANAL)
                    + " en una semana: revisa que no sobre un cero.");
        }
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            Optional<Nomina> antes = nomina.buscar(c, sucursalId, usuarioId, semanaInicio);
            if (antes.isPresent() && antes.get().pagada()) {
                throw new IllegalStateException("La semana de " + antes.get().usuario()
                        + " ya está pagada. Para corregirla, primero quítale lo pagado.");
            }
            boolean existia = antes.isPresent();
            // Si cambió de tienda después de capturarla, se le pagaría dos veces la misma semana.
            if (salarioCentavos + comidaCentavos > 0) {
                Optional<String> otra = nomina.otraTienda(c, sucursalId, usuarioId, semanaInicio);
                if (otra.isPresent()) {
                    throw new IllegalStateException(nombre(c, usuarioId) + "esa semana ya está capturada en " + otra.get()
                            + ". Para pasarla aquí, primero ponla allá en cero.");
                }
            }
            nomina.guardar(c, sucursalId, usuarioId, semanaInicio, salarioCentavos, comidaCentavos);
            return bitacora.registrar(c, existia ? AccionBitacora.NOMINA_EDITADA : AccionBitacora.NOMINA_CAPTURADA,
                    quien, dispositivoId, "nomina_semanal", sucursalId, nombre(c, usuarioId) + "semana del " + EnPalabras.fecha(semanaInicio) + ": "
                            + Dinero.formatear(salarioCentavos + comidaCentavos)
                            + antes.map(n -> " (" + new Cambios()
                            .dato("sueldo", Dinero.formatear(n.salarioCentavos()), Dinero.formatear(salarioCentavos))
                            .dato("comida", Dinero.formatear(n.comidaCentavos()), Dinero.formatear(comidaCentavos))
                            .texto() + ")").orElse(""));
        });
    }

    /** Marca pagadas esas semanas: desde ahí su sueldo ya no cambia. Las que ya lo estaban se quedan como estaban. */
    public String pagar(Usuario quien, List<Nomina> semanas) {
        validarAdmin(quien);
        LocalDate hoy = LocalDate.now();
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            String folio = null;
            for (Nomina n : semanas) {
                Nomina actual = nomina.buscar(c, n.sucursalId(), n.usuarioId(), n.semanaInicio()).orElseThrow(() ->
                        new IllegalStateException("Ya no está capturada la semana de " + n.usuario() + "."));
                if (actual.pagada()) {
                    continue;
                }
                if (actual.total() != n.total()) {
                    throw new IllegalStateException("El sueldo de " + n.usuario()
                            + " cambió mientras lo veías. Revísalo y vuelve a marcarlo.");
                }
                if (actual.total() <= 0) {
                    throw new IllegalArgumentException("La semana de " + n.usuario() + " está en cero: no hay nada que pagar.");
                }
                if (n.semanaInicio().isAfter(hoy)) {
                    throw new IllegalArgumentException("Esa semana todavía no empieza.");
                }
                String semana = "Semana del " + EnPalabras.fecha(n.semanaInicio());
                pagos.pagarSueldo(c, n.sucursalId(), n.usuarioId(), n.semanaInicio(), semana, actual.total(), quien.id());
                folio = bitacora.registrar(c, AccionBitacora.PAGO_MARCADO, quien, dispositivoId, "pagos_personal",
                        n.sucursalId(), n.usuario() + ", sueldo, " + semana.toLowerCase(java.util.Locale.ROOT) + ": "
                                + Dinero.formatear(actual.total()));
            }
            return folio;
        });
    }

    /** Se marcó por error o hay que corregirla: vuelve a estar por pagar. Queda en el historial. */
    public String quitarPagado(Usuario quien, List<Nomina> semanas) {
        validarAdmin(quien);
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            String folio = null;
            for (Nomina n : semanas) {
                if (pagos.quitarSueldo(c, n.sucursalId(), n.usuarioId(), n.semanaInicio())) {
                    folio = bitacora.registrar(c, AccionBitacora.PAGO_QUITADO, quien, dispositivoId, "pagos_personal",
                            n.sucursalId(), n.usuario() + ", sueldo, semana del " + EnPalabras.fecha(n.semanaInicio()));
                }
            }
            return folio;
        });
    }

    private static String nombre(java.sql.Connection c, String usuarioId) throws java.sql.SQLException {
        try (var ps = c.prepareStatement("SELECT nombre_completo FROM usuarios WHERE id = ?")) {
            ps.setString(1, usuarioId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) + ", " : "";
            }
        }
    }

    /**
     * Con qué empezar a llenar la semana: lo último que se le pagó sin haberle descontado faltas. Si solo hay semanas
     * con faltas, la más reciente.
     *
     * @param conFaltas si en la semana que empieza ese lunes faltó
     */
    public Optional<Nomina> propuesta(Usuario quien, String sucursalId, String usuarioId, LocalDate semana,
                                      java.util.function.Predicate<LocalDate> conFaltas) {
        Optional<Nomina> ultima = Optional.empty();
        for (int i = 1; i <= SEMANAS_ATRAS; i++) {
            Optional<Nomina> n = capturada(quien, sucursalId, usuarioId, semana.minusWeeks(i));
            if (n.isPresent() && !conFaltas.test(semana.minusWeeks(i))) {
                return n;
            }
            ultima = ultima.isPresent() ? ultima : n;
        }
        return ultima;
    }

    /** Un sueldo que casi siempre es un cero de más: el triple del anterior, o muy alto si es el primero. Vacío si es normal. */
    public Optional<String> sueldoRaro(Usuario quien, String sucursalId, Usuario empleado, LocalDate semana, long salario) {
        long antes = propuesta(quien, sucursalId, empleado.id(), semana, lunes -> false).map(Nomina::salarioCentavos).orElse(0L);
        if (antes > 0 ? salario < antes * 3 : salario <= PRIMER_SUELDO_ALTO) {
            return Optional.empty();
        }
        return Optional.of("¿Está bien el sueldo de " + empleado.nombreCompleto() + "? Son " + Dinero.formatear(salario)
                + " en una semana" + (antes > 0 ? " y antes fue " + Dinero.formatear(antes) : "") + ".");
    }

    private static void validarAdmin(Usuario quien) {
        if (quien.rol() != Rol.ADMINISTRADOR) {
            throw new IllegalStateException("Solo el administrador puede capturar la nómina.");
        }
    }
}
