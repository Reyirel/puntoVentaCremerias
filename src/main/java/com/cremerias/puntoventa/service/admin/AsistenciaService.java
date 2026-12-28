package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.model.DiaEspecial;
import com.cremerias.puntoventa.repository.CalendarioRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Tiempo;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A qué hora llegó y se fue cada quien, con lo que la caja ya guarda al iniciar y cerrar sesión. Se compara con el
 * horario que la persona tiene hoy: de los horarios anteriores no queda registro.
 */
public class AsistenciaService {

    public enum Estado {
        A_TIEMPO("A tiempo"), TARDE("Llegó tarde"), FALTO("Faltó"), NO_ENTRO("Llegó tarde y no entró"),
        DIA_EXTRA("Vino en su descanso"), SIN_HORARIO("Vino"), AUN_NO_LLEGA("Aún no llega"),
        LIBRE("No le tocaba"),
        // Día festivo, tienda cerrada o caja que no ha mandado sus datos: no se le cuenta como falta a nadie.
        NADIE("Nadie entró ese día");

        private final String nombre;

        Estado(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        public boolean vino() {
            return this == A_TIEMPO || this == TARDE || this == DIA_EXTRA || this == SIN_HORARIO;
        }

        public boolean falta() {
            return this == FALTO || this == NO_ENTRO;
        }
    }

    /**
     * @param salida       null si sigue dentro o si no se sabe (se apagó la caja)
     * @param minutosTarde cuánto después de su entrada llegó; 0 si fue dentro de su tolerancia
     * @param minutosAntes cuánto antes de su salida se fue
     * @param nota         por qué fue un día especial («Vacaciones»); null si fue un día normal
     */
    public record Dia(LocalDate fecha, Estado estado, LocalTime llegada, LocalTime salida, boolean sigueDentro,
                      long minutosTarde, long minutosAntes, List<Rato> fuera, String nota) {
    }

    /** Un rato fuera en medio del día (salió a comer): cerró su sesión y volvió a entrar. */
    public record Rato(LocalTime de, LocalTime a) {
        public long minutos() {
            return ChronoUnit.MINUTES.between(de, a);
        }
    }

    /** @param diasDeTrabajo los que le tocaban en el periodo, según su horario (0 si no tiene) */
    public record Persona(String usuarioId, String nombre, String sucursalId, String sucursal, boolean conHorario,
                          int diasDeTrabajo, List<Dia> dias) {

        public int vino() {
            return (int) dias.stream().filter(d -> d.estado().vino()).count();
        }

        public int faltas() {
            return (int) dias.stream().filter(d -> d.estado().falta()).count();
        }

        public int retardos() {
            return (int) dias.stream().filter(d -> d.minutosTarde() > 0).count();
        }

        public long minutosTarde() {
            return dias.stream().mapToLong(Dia::minutosTarde).sum();
        }

        public int salidasAntes() {
            return (int) dias.stream().filter(d -> d.minutosAntes() > 0).count();
        }
    }

    private record Empleado(String id, String nombre, String sucursalId, String sucursal, LocalDate alta) {
    }

    private record Sesion(Instant inicio, Instant fin, String cierre) {
    }

    private record Turno(LocalTime entrada, LocalTime salida) {
    }

    private final Database database;
    private final Clock reloj;
    private final CalendarioRepository calendario = new CalendarioRepository();

    public AsistenciaService(Database database, Clock reloj) {
        this.database = database;
        this.reloj = reloj;
    }

    /** Lo que se paga si de los días que le tocaban faltó a algunos. */
    public static long sinFaltas(long sueldoCentavos, int diasDeTrabajo, int faltas) {
        if (diasDeTrabajo <= 0 || faltas <= 0) {
            return sueldoCentavos;
        }
        return Math.round(sueldoCentavos * (double) Math.max(0, diasDeTrabajo - faltas) / diasDeTrabajo);
    }

    /** @param sucursalId null para todas */
    public List<Persona> personas(Usuario quien, String sucursalId, LocalDate desde, LocalDate hasta) {
        Permisos.exigirAdministrador(quien, "ver las entradas del personal");
        return database.con(c -> personas(c, sucursalId, desde, hasta));
    }

    private List<Persona> personas(Connection c, String sucursalId, LocalDate desde, LocalDate hasta)
            throws SQLException {
        ZoneId zona = ZoneId.systemDefault();
        LocalDate hoy = LocalDate.ofInstant(reloj.instant(), zona);
        LocalTime ahora = LocalTime.ofInstant(reloj.instant(), zona);
        List<Empleado> empleados = empleados(c, zona);
        Map<String, Map<Integer, Turno>> horarios = horarios(c);
        Map<String, Map<LocalDate, List<Sesion>>> sesiones = sesiones(c, desde, hasta, zona);
        Map<String, Map<LocalDate, LocalTime>> intentos = llegadasBloqueadas(c, desde, hasta, zona);

        Map<String, Integer> tolerancias = calendario.tolerancias(c);
        Map<String, Map<LocalDate, DiaEspecial>> especiales = calendario.dias(c, desde, hasta);

        // Qué días hubo alguien en cada sucursal.
        Map<String, Set<LocalDate>> abierta = new HashMap<>();
        for (Empleado e : empleados) {
            Set<LocalDate> dias = abierta.computeIfAbsent(String.valueOf(e.sucursalId()), k -> new HashSet<>());
            dias.addAll(sesiones.getOrDefault(e.id(), Map.of()).keySet());
            dias.addAll(intentos.getOrDefault(e.id(), Map.of()).keySet());
        }

        List<Persona> lista = new ArrayList<>();
        for (Empleado e : empleados) {
            if (sucursalId != null && !sucursalId.equals(e.sucursalId())) {
                continue;
            }
            Map<Integer, Turno> horario = horarios.getOrDefault(e.id(), Map.of());
            int tocaban = 0;
            List<Dia> dias = new ArrayList<>();
            for (LocalDate dia = desde; !dia.isAfter(hasta); dia = dia.plusDays(1)) {
                // Sin horario de la semana los días especiales no aplican: puede entrar cuando sea.
                DiaEspecial especial = horario.isEmpty() ? null : especiales.getOrDefault(e.id(), Map.of()).get(dia);
                Turno turno = especial == null ? horario.get(dia.getDayOfWeek().getValue())
                        : especial.horario().labora() ? new Turno(especial.horario().entrada(), especial.horario().salida()) : null;
                String nota = especial == null ? null : especial.motivo();
                if (turno != null) {
                    tocaban++;
                }
                if (dia.isAfter(hoy)) {
                    continue;
                }
                List<Sesion> delDia = sesiones.getOrDefault(e.id(), Map.of()).getOrDefault(dia, List.of());
                LocalTime intento = intentos.getOrDefault(e.id(), Map.of()).get(dia);
                if (!delDia.isEmpty()) {
                    dias.add(vino(dia, delDia, intento, turno, !horario.isEmpty(), dia.equals(hoy), zona,
                            tolerancias.getOrDefault(e.id(), 0), nota));
                } else if (turno != null && !dia.isBefore(e.alta())) {
                    Estado estado = dia.equals(hoy) ? Estado.AUN_NO_LLEGA
                            : intento != null ? Estado.NO_ENTRO
                            : abierta.get(String.valueOf(e.sucursalId())).contains(dia) ? Estado.FALTO : Estado.NADIE;
                    if (estado != Estado.AUN_NO_LLEGA || ahora.isAfter(turno.entrada())) {
                        dias.add(new Dia(dia, estado, intento, null, false, 0, 0, List.of(), nota));
                    }
                } else if (nota != null) {
                    dias.add(new Dia(dia, Estado.LIBRE, null, null, false, 0, 0, List.of(), nota));
                }
            }
            lista.add(new Persona(e.id(), e.nombre(), e.sucursalId(), e.sucursal(), !horario.isEmpty(), tocaban,
                    List.copyOf(dias)));
        }
        return lista;
    }

    private static Dia vino(LocalDate dia, List<Sesion> sesiones, LocalTime intento, Turno turno, boolean conHorario,
                            boolean esHoy, ZoneId zona, int tolerancia, String nota) {
        LocalTime llegada = hora(sesiones.getFirst().inicio(), zona);
        // Quien llega tarde espera a que lo autoricen: llegó cuando lo intentó, no cuando por fin entró.
        if (intento != null && intento.isBefore(llegada)) {
            llegada = intento;
        }
        Sesion ultima = sesiones.getLast();
        boolean dentro = ultima.fin() == null && esHoy;
        boolean seSabe = ultima.fin() != null && ("CIERRE_USUARIO".equals(ultima.cierre())
                || "CIERRE_APLICACION".equals(ultima.cierre()))
                && LocalDate.ofInstant(ultima.fin(), zona).equals(dia);
        LocalTime salida = seSabe ? hora(ultima.fin(), zona) : null;
        List<Rato> fuera = fuera(sesiones, zona);
        if (turno == null) {
            return new Dia(dia, conHorario ? Estado.DIA_EXTRA : Estado.SIN_HORARIO, llegada, salida, dentro, 0, 0, fuera,
                    nota);
        }
        long tarde = Math.max(0, ChronoUnit.MINUTES.between(turno.entrada(), llegada));
        if (tarde <= tolerancia) {
            tarde = 0;
        }
        // Hoy todavía puede regresar (salió a comer).
        long antes = salida == null || esHoy ? 0 : Math.max(0, ChronoUnit.MINUTES.between(salida, turno.salida()));
        return new Dia(dia, tarde > 0 ? Estado.TARDE : Estado.A_TIEMPO, llegada, salida, dentro, tarde, antes, fuera,
                nota);
    }

    /** Los ratos de 10 minutos o más entre que salió y volvió a entrar. Menos que eso es cambiar de usuario en la caja. */
    private static List<Rato> fuera(List<Sesion> sesiones, ZoneId zona) {
        List<Rato> ratos = new ArrayList<>();
        Instant dentroHasta = null;
        for (Sesion s : sesiones) {
            if (dentroHasta != null && ChronoUnit.MINUTES.between(dentroHasta, s.inicio()) >= 10) {
                ratos.add(new Rato(hora(dentroHasta, zona), hora(s.inicio(), zona)));
            }
            // Si la caja se apagó sola no se sabe a qué hora salió: ese hueco no se cuenta.
            boolean salio = s.fin() != null && ("CIERRE_USUARIO".equals(s.cierre()) || "CIERRE_APLICACION".equals(s.cierre()));
            if (!salio) {
                dentroHasta = null;
            } else if (dentroHasta == null || s.fin().isAfter(dentroHasta)) {
                dentroHasta = s.fin();
            }
        }
        return List.copyOf(ratos);
    }

    private static LocalTime hora(Instant instante, ZoneId zona) {
        return LocalTime.ofInstant(instante, zona).truncatedTo(ChronoUnit.MINUTES);
    }

    private static List<Empleado> empleados(Connection c, ZoneId zona) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT u.id, u.nombre_completo, u.sucursal_id, COALESCE(s.nombre, ''), u.creado_en
                FROM usuarios u LEFT JOIN sucursales s ON s.id = u.sucursal_id
                WHERE u.rol <> 'ADMINISTRADOR' AND u.activo = 1 AND u.eliminado_en IS NULL
                ORDER BY s.nombre COLLATE NOCASE, u.nombre_completo COLLATE NOCASE""");
             ResultSet rs = ps.executeQuery()) {
            List<Empleado> lista = new ArrayList<>();
            while (rs.next()) {
                lista.add(new Empleado(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        LocalDate.ofInstant(Tiempo.leer(rs.getString(5)), zona)));
            }
            return lista;
        }
    }

    private static Map<String, Map<Integer, Turno>> horarios(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT usuario_id, dia_semana, entrada, salida FROM horarios
                WHERE labora = 1 AND entrada IS NOT NULL AND salida IS NOT NULL""");
             ResultSet rs = ps.executeQuery()) {
            Map<String, Map<Integer, Turno>> mapa = new HashMap<>();
            while (rs.next()) {
                mapa.computeIfAbsent(rs.getString(1), k -> new HashMap<>())
                        .put(rs.getInt(2), new Turno(LocalTime.parse(rs.getString(3)), LocalTime.parse(rs.getString(4))));
            }
            return mapa;
        }
    }

    private static Map<String, Map<LocalDate, List<Sesion>>> sesiones(Connection c, LocalDate desde, LocalDate hasta,
                                                                      ZoneId zona) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT usuario_id, inicio, fin, motivo_cierre FROM sesiones
                WHERE inicio >= ? AND inicio < ? ORDER BY inicio""")) {
            periodo(ps, desde, hasta, zona);
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Map<LocalDate, List<Sesion>>> mapa = new HashMap<>();
                while (rs.next()) {
                    Instant inicio = Tiempo.leer(rs.getString(2));
                    String fin = rs.getString(3);
                    mapa.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>())
                            .computeIfAbsent(LocalDate.ofInstant(inicio, zona), k -> new ArrayList<>())
                            .add(new Sesion(inicio, fin == null ? null : Tiempo.leer(fin), rs.getString(4)));
                }
                return mapa;
            }
        }
    }

    private static Map<String, Map<LocalDate, LocalTime>> llegadasBloqueadas(Connection c, LocalDate desde,
                                                                             LocalDate hasta, ZoneId zona)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT usuario_id, fecha FROM bloqueos_acceso
                WHERE fecha >= ? AND fecha < ? AND motivo = 'LLEGADA_TARDE' ORDER BY fecha""")) {
            periodo(ps, desde, hasta, zona);
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Map<LocalDate, LocalTime>> mapa = new HashMap<>();
                while (rs.next()) {
                    Instant fecha = Tiempo.leer(rs.getString(2));
                    mapa.computeIfAbsent(rs.getString(1), k -> new HashMap<>())
                            .putIfAbsent(LocalDate.ofInstant(fecha, zona), hora(fecha, zona));
                }
                return mapa;
            }
        }
    }

    private static void periodo(PreparedStatement ps, LocalDate desde, LocalDate hasta, ZoneId zona)
            throws SQLException {
        ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
        ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
    }
}
