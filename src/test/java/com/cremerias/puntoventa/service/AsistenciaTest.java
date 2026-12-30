package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.service.admin.AsistenciaService;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Dia;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Estado;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Persona;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Entradas, retardos, faltas y el sueldo por días trabajados. */
class AsistenciaTest extends EscenarioBase {

    private static final ZoneId ZONA = ZoneId.systemDefault();
    /** Lunes de una semana ya terminada. */
    private static final LocalDate LUNES = LocalDate.of(2026, 3, 2);

    private AsistenciaService asistencia;

    @BeforeEach
    void prepararSemana() {
        asistencia = a(LUNES.plusDays(9), "12:00");
        sql("DELETE FROM sesiones");
        sql("DELETE FROM horarios");
        sql("UPDATE usuarios SET creado_en = '2026-01-01T00:00:00.000Z'");
        for (int dia = 1; dia <= 6; dia++) {
            sql("INSERT INTO horarios (id, usuario_id, dia_semana, labora, entrada, salida, creado_en, actualizado_en) VALUES ('"
                    + Ids.nuevo() + "', '" + cajero.usuario().id() + "', " + dia + ", 1, '08:00', '16:00', 'x', 'x')");
        }
    }

    private AsistenciaService a(LocalDate dia, String hora) {
        return new AsistenciaService(db, Clock.fixed(dia.atTime(LocalTime.parse(hora)).atZone(ZONA).toInstant(), ZONA));
    }

    private void sql(String s) {
        Candados.sin(db, c -> c.createStatement().execute(s));
    }

    private static String en(LocalDate dia, String hora) {
        return Tiempo.formatear(dia.atTime(LocalTime.parse(hora)).atZone(ZONA).toInstant());
    }

    private void sesion(String usuarioId, LocalDate dia, String inicio, String fin, String cierre) {
        sql("INSERT INTO sesiones (id, usuario_id, dispositivo_id, inicio, fin, motivo_cierre, modo) SELECT '" + Ids.nuevo()
                + "', '" + usuarioId + "', id, '" + en(dia, inicio) + "', " + (fin == null ? "NULL" : "'" + en(dia, fin) + "'")
                + ", " + (cierre == null ? "NULL" : "'" + cierre + "'") + ", 'OFFLINE' FROM dispositivo LIMIT 1");
    }

    private void cajero(int dia, String inicio, String fin) {
        sesion(cajero.usuario().id(), LUNES.plusDays(dia), inicio, fin, "CIERRE_USUARIO");
    }

    private void companero(int dia) {
        sesion(supervisor.id(), LUNES.plusDays(dia), "08:00", "16:00", "CIERRE_USUARIO");
    }

    private Persona semana() {
        return persona(asistencia, LUNES, LUNES.plusDays(6));
    }

    private Persona persona(AsistenciaService s, LocalDate desde, LocalDate hasta) {
        return s.personas(administrador, matriz.id(), desde, hasta).stream()
                .filter(p -> p.usuarioId().equals(cajero.usuario().id())).findFirst().orElseThrow();
    }

    @Test
    void cuentaRetardosFaltasYSalidasAntes() {
        cajero(0, "07:55", "16:00");
        cajero(1, "08:20", "16:05");
        cajero(2, "08:00", "12:00");
        cajero(2, "13:00", "15:30");
        companero(3);
        // Viernes y sábado no entró nadie: no es falta.
        Persona p = semana();
        assertEquals(6, p.diasDeTrabajo());
        assertEquals(3, p.vino());
        assertEquals(1, p.faltas());
        assertEquals(1, p.retardos());
        assertEquals(20, p.minutosTarde());
        assertEquals(1, p.salidasAntes(), "salir a comer y regresar no es irse antes");
        assertEquals(30, p.dias().get(2).minutosAntes());
        assertEquals(60, p.dias().get(2).fuera().getFirst().minutos());
        assertTrue(p.dias().get(0).fuera().isEmpty());
        assertEquals(Estado.FALTO, p.dias().get(3).estado());
        assertEquals(Estado.NADIE, p.dias().get(4).estado());
    }

    @Test
    void quienLlegaTardeLlegoCuandoLoIntentoNoCuandoLoAutorizaron() {
        sql("INSERT INTO bloqueos_acceso (id, folio, usuario_id, motivo, fecha) VALUES ('" + Ids.nuevo() + "', 'B1', '"
                + cajero.usuario().id() + "', 'LLEGADA_TARDE', '" + en(LUNES, "08:10") + "')");
        assertEquals(Estado.NO_ENTRO, semana().dias().getFirst().estado());
        cajero(0, "09:00", "16:00");
        Dia dia = semana().dias().getFirst();
        assertEquals(LocalTime.of(8, 10), dia.llegada());
        assertEquals(10, dia.minutosTarde());
    }

    @Test
    void siSeApagoLaCajaNoSeInventaLaHoraDeSalida() {
        sesion(cajero.usuario().id(), LUNES, "08:00", "09:00", "CIERRE_INESPERADO");
        Dia dia = semana().dias().getFirst();
        assertNull(dia.salida());
        assertEquals(0, dia.minutosAntes());
        assertFalse(dia.sigueDentro());
    }

    @Test
    void hoyNoEsFaltaMientrasNoTermine() {
        companero(0);
        assertTrue(persona(a(LUNES, "07:30"), LUNES, LUNES.plusDays(6)).dias().isEmpty(), "todavía no es su hora");
        Persona p = persona(a(LUNES, "09:00"), LUNES, LUNES.plusDays(6));
        assertEquals(Estado.AUN_NO_LLEGA, p.dias().getFirst().estado());
        assertEquals(0, p.faltas());
        assertEquals(1, persona(a(LUNES.plusDays(1), "07:00"), LUNES, LUNES.plusDays(6)).faltas());
    }

    @Test
    void sinHorarioSoloSeSabeQueVino() {
        sql("DELETE FROM horarios");
        cajero(0, "11:00", "12:00");
        companero(1);
        Persona p = semana();
        assertFalse(p.conHorario());
        assertEquals(1, p.vino());
        assertEquals(0, p.faltas() + p.retardos() + p.salidasAntes());
    }

    @Test
    void lasFaltasSeDescuentanDeLosDiasQueLeTocaban() {
        assertEquals(150_000, AsistenciaService.sinFaltas(180_000, 6, 1));
        assertEquals(180_000, AsistenciaService.sinFaltas(180_000, 6, 0));
        assertEquals(180_000, AsistenciaService.sinFaltas(180_000, 0, 2));
        assertEquals(0, AsistenciaService.sinFaltas(180_000, 2, 3));
    }

    @Test
    void elSueldoPropuestoSeSaltaLasSemanasConFaltas() {
        String id = cajero.usuario().id();
        admin.nomina().guardar(administrador, matriz.id(), id, LUNES.minusWeeks(2), 180_000, 0);
        admin.nomina().guardar(administrador, matriz.id(), id, LUNES.minusWeeks(1), 150_000, 0);
        assertEquals(180_000, admin.nomina().propuesta(administrador, matriz.id(), id, LUNES,
                LUNES.minusWeeks(1)::equals).orElseThrow().salarioCentavos());
        assertEquals(150_000, admin.nomina().propuesta(administrador, matriz.id(), id, LUNES, s -> true)
                .orElseThrow().salarioCentavos(), "si todas tuvieron faltas, la más reciente");
    }

    @Test
    void soloElAdministradorLoVe() {
        assertThrows(IllegalStateException.class, () -> asistencia.personas(supervisor, matriz.id(), LUNES, LUNES));
    }
}
