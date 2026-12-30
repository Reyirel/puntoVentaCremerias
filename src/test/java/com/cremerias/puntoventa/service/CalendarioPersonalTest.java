package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.AsistenciaService;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Dia;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Estado;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Persona;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Minutos de tolerancia, días especiales y decir que no a quien quiere entrar fuera de su hora. */
class CalendarioPersonalTest extends EscenarioBase {

    private static final ZoneId ZONA = ZoneId.systemDefault();
    /** Lunes de una semana ya terminada. */
    private static final LocalDate LUNES = LocalDate.of(2026, 3, 2);

    private Usuario empleado;

    @BeforeEach
    void ponerHorario() {
        empleado = cajero.usuario();
        sql("DELETE FROM sesiones");
        sql("UPDATE usuarios SET creado_en = '2026-01-01T00:00:00.000Z'");
        horario(0);
    }

    private void horario(int tolerancia) {
        List<HorarioDia> semana = Arrays.stream(DayOfWeek.values()).map(d -> d == DayOfWeek.SUNDAY ? HorarioDia.descanso(d)
                : new HorarioDia(d, true, LocalTime.of(9, 0), LocalTime.of(17, 0), LocalTime.of(13, 0), LocalTime.of(14, 0))).toList();
        el(LUNES, "08:00").guardarHorario(List.of(empleado), semana, tolerancia, administrador);
    }

    private static Clock reloj(LocalDate dia, String hora) {
        return Clock.fixed(dia.atTime(LocalTime.parse(hora)).atZone(ZONA).toInstant(), ZONA);
    }

    private AccesoService el(LocalDate dia, String hora) {
        String caja = db.con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT id FROM dispositivo LIMIT 1")) {
                rs.next();
                return rs.getString(1);
            }
        });
        return new AccesoService(db, reloj(dia, hora), caja);
    }

    private Optional<AccesoService.Bloqueo> entra(LocalDate dia, String hora) {
        AccesoService s = el(dia, hora);
        return db.enTransaccion(c -> s.verificarEntrada(c, empleado));
    }

    private void sql(String s) {
        Candados.sin(db, c -> c.createStatement().execute(s));
    }

    private void sesion(LocalDate dia, String inicio, String fin) {
        sql("INSERT INTO sesiones (id, usuario_id, dispositivo_id, inicio, fin, motivo_cierre, modo) SELECT '" + Ids.nuevo()
                + "', '" + empleado.id() + "', id, '" + Tiempo.formatear(reloj(dia, inicio).instant()) + "', '"
                + Tiempo.formatear(reloj(dia, fin).instant()) + "', 'CIERRE_USUARIO', 'OFFLINE' FROM dispositivo LIMIT 1");
    }

    private Persona semana() {
        return new AsistenciaService(db, reloj(LUNES.plusDays(9), "12:00"))
                .personas(administrador, matriz.id(), LUNES, LUNES.plusDays(6)).stream()
                .filter(p -> p.usuarioId().equals(empleado.id())).findFirst().orElseThrow();
    }

    private Dia dia(LocalDate fecha) {
        return semana().dias().stream().filter(d -> d.fecha().equals(fecha)).findFirst().orElseThrow();
    }

    @Test
    void sinToleranciaSeBloqueaDesdeElPrimerMinuto() {
        assertEquals(ReglasHorario.Motivo.LLEGADA_TARDE, entra(LUNES, "09:01").orElseThrow().motivo());
    }

    /** Son las 9:40; con la hora de Windows en 8:55 antes entraba como si hubiera llegado a tiempo. */
    @Test
    void atrasarLaHoraDeLaComputadoraNoQuitaElRetardo() {
        var hora = new com.cremerias.puntoventa.util.HoraConfiable();
        hora.recordar(reloj(LUNES, "09:40").instant());
        AuthService auth = new AuthService(db, new com.cremerias.puntoventa.security.PasswordHasher(4),
                hora.corregido(reloj(LUNES, "08:55")), cajero.dispositivoId());
        var bloqueo = db.enTransaccion(c -> auth.accesos().verificarEntrada(c, empleado)).orElseThrow();
        assertEquals(ReglasHorario.Motivo.LLEGADA_TARDE, bloqueo.motivo());
        assertTrue(bloqueo.detalle().contains("09:40"), bloqueo.detalle());
    }

    @Test
    void laToleranciaValeHastaSuUltimoMinuto() {
        horario(10);
        assertEquals(10, el(LUNES, "09:00").tolerancia(empleado.id()));
        assertTrue(entra(LUNES, "09:10").isEmpty());
        assertEquals(ReglasHorario.Motivo.LLEGADA_TARDE, entra(LUNES, "09:11").orElseThrow().motivo());
    }

    @Test
    void laToleranciaTambienValeAlVolverDeComerPeroNoAlSalir() {
        HorarioDia h = new HorarioDia(DayOfWeek.MONDAY, true, LocalTime.of(9, 0), LocalTime.of(17, 0),
                LocalTime.of(13, 0), LocalTime.of(14, 0));
        assertTrue(ReglasHorario.alEntrar(h, LocalTime.of(14, 5), true, LocalTime.of(13, 2), 5).isEmpty());
        assertTrue(ReglasHorario.alEntrar(h, LocalTime.of(14, 6), true, LocalTime.of(13, 2), 5).isPresent());
        assertTrue(ReglasHorario.alEntrar(h, LocalTime.of(17, 1), true, null, 5).isPresent());
        assertTrue(ReglasHorario.alSalir(h, LocalTime.of(16, 58)).isPresent());
        // Una entrada casi a la medianoche no le da la vuelta al reloj.
        HorarioDia noche = new HorarioDia(DayOfWeek.MONDAY, true, LocalTime.of(23, 50), LocalTime.of(23, 59), null, null);
        assertTrue(ReglasHorario.alEntrar(noche, LocalTime.of(23, 55), false, null, 30).isEmpty());
    }

    @Test
    void enEntradasLaToleranciaNoCuentaComoTardeYPasadaCuentaCompleta() {
        horario(10);
        sesion(LUNES, "09:08", "17:00");
        sesion(LUNES.plusDays(1), "09:15", "17:00");
        assertEquals(Estado.A_TIEMPO, dia(LUNES).estado());
        assertEquals(LocalTime.of(9, 8), dia(LUNES).llegada());
        assertEquals(15, dia(LUNES.plusDays(1)).minutosTarde());
        assertEquals(1, semana().retardos());
    }

    @Test
    void laToleranciaTieneLimiteYSoloLaPoneElAdministrador() {
        assertThrows(IllegalArgumentException.class, () -> horario(61));
        assertThrows(IllegalArgumentException.class, () -> horario(-1));
        List<HorarioDia> semana = Arrays.stream(DayOfWeek.values()).map(HorarioDia::descanso).toList();
        assertThrows(IllegalStateException.class,
                () -> el(LUNES, "08:00").guardarHorario(List.of(empleado), semana, 10, supervisor));
    }

    @Test
    void enSuDiaLibreNoEntraNiLeCuentaComoFalta() {
        sql("INSERT INTO sesiones (id, usuario_id, dispositivo_id, inicio, modo) SELECT '" + Ids.nuevo() + "', '"
                + supervisor.id() + "', id, '" + Tiempo.formatear(reloj(LUNES, "09:00").instant()) + "', 'OFFLINE' FROM dispositivo LIMIT 1");
        assertEquals(1, semana().faltas());
        int tocaban = semana().diasDeTrabajo();

        // Se marca después: la falta deja de contar.
        el(LUNES.plusDays(3), "10:00").guardarDiasEspeciales(List.of(empleado), LUNES, LUNES, null, " Permiso ", administrador);

        assertEquals(0, semana().faltas());
        assertEquals(tocaban - 1, semana().diasDeTrabajo());
        assertEquals(Estado.LIBRE, dia(LUNES).estado());
        assertEquals("Permiso", dia(LUNES).nota());
        assertEquals(ReglasHorario.Motivo.DIA_SIN_HORARIO, entra(LUNES, "09:00").orElseThrow().motivo());
        assertTrue(entra(LUNES.plusDays(1), "09:00").isEmpty());
    }

    @Test
    void unDomingoEspecialEntraASuHoraYEseDiaSeLeCuenta() {
        LocalDate domingo = LUNES.plusDays(6);
        el(LUNES, "10:00").guardarDiasEspeciales(List.of(empleado), domingo, domingo,
                new HorarioDia(DayOfWeek.MONDAY, true, LocalTime.of(10, 0), LocalTime.of(14, 0), null, null), "Inventario", administrador);
        assertTrue(entra(domingo, "09:55").isEmpty());
        assertEquals(LocalTime.of(14, 0), el(domingo, "12:00").saleAntesDe(empleado).orElseThrow());
        assertEquals(7, semana().diasDeTrabajo());
        assertEquals(ReglasHorario.Motivo.DIA_SIN_HORARIO, entra(domingo.plusDays(7), "10:00").orElseThrow().motivo());
    }

    @Test
    void quitarUnDiaEspecialRegresaSuHorarioYSePuedeVolverAPoner() {
        AccesoService s = el(LUNES, "08:00");
        s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES.plusDays(2), null, "Vacaciones", administrador);
        assertEquals(3, s.diasEspeciales(empleado.id(), administrador).size());
        s.quitarDiasEspeciales(s.diasEspeciales(empleado.id(), administrador), empleado, administrador);
        assertTrue(s.diasEspeciales(empleado.id(), administrador).isEmpty());
        assertTrue(entra(LUNES, "09:00").isEmpty());
        s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES, null, "Otra vez", administrador);
        assertEquals("Otra vez", s.diasEspeciales(empleado.id(), administrador).getFirst().motivo());
    }

    @Test
    void losDiasEspecialesPidenMotivoFechasBuenasHorarioYAdministrador() {
        AccesoService s = el(LUNES, "08:00");
        assertThrows(IllegalArgumentException.class,
                () -> s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES, null, " ", administrador));
        assertThrows(IllegalArgumentException.class,
                () -> s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES.minusDays(1), null, "x", administrador));
        assertThrows(IllegalArgumentException.class,
                () -> s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES.plusDays(62), null, "x", administrador));
        assertThrows(IllegalArgumentException.class, () -> s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES,
                new HorarioDia(DayOfWeek.MONDAY, true, LocalTime.of(14, 0), LocalTime.of(10, 0), null, null), "x", administrador));
        assertThrows(IllegalStateException.class,
                () -> s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES, null, "x", supervisor));
        sql("DELETE FROM horarios");
        assertThrows(IllegalArgumentException.class,
                () -> s.guardarDiasEspeciales(List.of(empleado), LUNES, LUNES, null, "x", administrador));
    }

    @Test
    void siLeDicenQueNoEseDiaNoEntraYAlSiguienteEntraASuHora() {
        AccesoService.Bloqueo b = entra(LUNES, "09:30").orElseThrow();
        AccesoService.Bloqueo visto = el(LUNES, "09:31").pendientes().getFirst();
        assertTrue(visto.caja().startsWith("Caja"), visto.caja());
        assertNull(visto.rechazo());

        el(LUNES, "09:32").rechazar(b.id(), " Ya hay quien cubra ", administrador);

        assertTrue(el(LUNES, "09:33").pendientes().isEmpty());
        assertEquals(1, el(LUNES, "09:33").rechazadosHoy().size());
        assertEquals("Ya hay quien cubra", entra(LUNES, "09:40").orElseThrow().rechazo());
        assertTrue(entra(LUNES.plusDays(1), "09:00").isEmpty());
        assertTrue(el(LUNES.plusDays(1), "09:00").rechazadosHoy().isEmpty());
    }

    @Test
    void alDiaSiguienteDeUnNoLlegarTardeSeVuelveARevisar() {
        el(LUNES, "09:32").rechazar(entra(LUNES, "09:30").orElseThrow().id(), null, administrador);
        AccesoService.Bloqueo nuevo = entra(LUNES.plusDays(1), "09:30").orElseThrow();
        assertNull(nuevo.rechazo());
        assertEquals(1, el(LUNES.plusDays(1), "09:31").pendientes().size());
    }

    @Test
    void sePuedeCambiarDeIdeaYDarleAcceso() {
        AccesoService.Bloqueo b = entra(LUNES, "09:30").orElseThrow();
        el(LUNES, "09:32").rechazar(b.id(), "", administrador);
        el(LUNES, "09:35").autorizar(b.id(), administrador);
        assertTrue(el(LUNES, "09:36").rechazadosHoy().isEmpty());
        assertTrue(entra(LUNES, "09:36").isEmpty());
        // Ya resuelto: no se le puede decir que no.
        assertThrows(IllegalStateException.class, () -> el(LUNES, "09:37").rechazar(b.id(), "", administrador));
    }

    @Test
    void soloElAdministradorDiceQueNo() {
        AccesoService.Bloqueo b = entra(LUNES, "09:30").orElseThrow();
        assertThrows(IllegalStateException.class, () -> el(LUNES, "09:32").rechazar(b.id(), "", supervisor));
        assertEquals(1, el(LUNES, "09:33").pendientes().size());
    }
}
