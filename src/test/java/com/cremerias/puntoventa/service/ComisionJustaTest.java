package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.service.admin.ComisionService.Extras;
import com.cremerias.puntoventa.service.admin.ComisionService.Ganada;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Tipo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Maestro 10: el premio no se paga dos veces, no se pierde lo ganado y lo pagado de más se avisa. */
class ComisionJustaTest extends EscenarioBase {

    private static final Extras SOLA = new Extras(null, null, null, 0, true);
    private final LocalDate hoy = LocalDate.now();
    private com.cremerias.puntoventa.model.Turno turno;

    @BeforeEach
    void abrir() {
        turno = caja.abrir(cajero, 0);
    }

    private Ticket vende(String piezas, LocalDate dia) {
        Ticket t = vender(turno, articulo("Refresco de cola 600 ml"), piezas);
        db.con(c -> c.createStatement().executeUpdate("UPDATE ventas SET fecha = '" + dia + "T18:00:00.000Z' WHERE id = '"
                + t.ventaId() + "'"));
        return t;
    }

    private void cancela(Ticket t) {
        db.con(c -> c.createStatement().executeUpdate("UPDATE ventas SET estado = 'CANCELADA' WHERE id = '" + t.ventaId() + "'"));
    }

    private Regla meta(String id, String nombre, long meta, long premio, Periodo periodo, LocalDate desde, LocalDate hasta, Extras extras) {
        admin.comisiones().guardar(new Regla(id, null, nombre, Tipo.META_TOTAL, Medida.UNIDADES, null, null, null, BigDecimal.ZERO,
                meta, premio, periodo, null, null, null, null, true).conFechas(desde, hasta).con(extras), administrador);
        return admin.comisiones().reglas().stream().filter(r -> r.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    private void paga(LocalDate desde, LocalDate hasta, String... nombres) {
        admin.comisiones().pagar(admin.comisiones().calcular(desde, hasta).stream()
                .filter(g -> !g.pagada() && List.of(nombres).contains(g.nombre())).toList(), administrador);
    }

    private long diferencia(LocalDate dia) {
        return admin.comisiones().calcular(dia, dia).stream().mapToLong(Ganada::diferencia).sum();
    }

    @Test
    void siDevuelvenYLaMejorYaEsOtraSeAvisaLoPagadoDeMas() {
        LocalDate ayer = hoy.minusDays(1);
        Ticket grande = vende("8", ayer); // $160
        vende("2", ayer); // $40
        meta(null, "De cien", 15000, 10000, Periodo.DIARIO, null, null, SOLA);
        meta(null, "De veinte", 3000, 2000, Periodo.DIARIO, null, null, SOLA);
        paga(ayer, ayer, "De cien");
        assertEquals(0, diferencia(ayer));
        cancela(grande);
        assertEquals(-8000, diferencia(ayer), "se pagaron $100 y hoy serían $20");
    }

    @Test
    void siSePagaronDosQueSeCompletabanSeAvisaTodoLoQueSobra() {
        LocalDate ayer = hoy.minusDays(1);
        Ticket grande = vende("8", ayer);
        vende("2", ayer);
        meta(null, "De diez", 3000, 1000, Periodo.DIARIO, null, null, SOLA);
        paga(ayer, ayer, "De diez");
        meta(null, "De veinticinco", 15000, 2500, Periodo.DIARIO, null, null, SOLA);
        paga(ayer, ayer, "De veinticinco"); // completa $15
        assertEquals(0, diferencia(ayer));
        cancela(grande);
        assertEquals(-1500, diferencia(ayer), "se pagaron $25 y hoy serían $10");
        assertTrue(admin.comisiones().calcular(ayer, ayer).stream().allMatch(g -> -g.diferencia() <= g.comisionCentavos()));
    }

    @Test
    void conPagosNoSeCambiaElPeriodoYLaNuevaEmpiezaLimpia() {
        LocalDate lunes = hoy.minusWeeks(3).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate domingo = lunes.plusDays(6);
        vende("5", lunes);
        Regla semanal = meta(null, "Semanal", 5000, 5000, Periodo.SEMANAL, null, null, null);
        assertFalse(admin.comisiones().tienePagos(semanal));
        semanal = meta(semanal.id(), "Semanal", 5000, 5000, Periodo.DIARIO, null, null, null); // sin pagos sí se puede
        semanal = meta(semanal.id(), "Semanal", 5000, 5000, Periodo.SEMANAL, null, null, null);
        paga(lunes, domingo, "Semanal");
        assertTrue(admin.comisiones().tienePagos(semanal));
        String id = semanal.id();
        assertThrows(IllegalStateException.class, () -> meta(id, "Semanal", 5000, 5000, Periodo.MENSUAL, null, null, null));

        // Lo que dice el aviso: a esta, «Hasta»; y otra desde el día siguiente. Aunque borren la vieja, no se le resta nada.
        meta(id, "Semanal", 5000, 5000, Periodo.SEMANAL, null, domingo, null);
        vende("5", domingo.plusDays(1));
        meta(null, "Mensual", 5000, 5000, Periodo.MENSUAL, domingo.plusDays(1), null, null);
        YearMonth mes = YearMonth.from(domingo.plusDays(1));
        for (int i = 0; i < 2; i++) {
            assertEquals(5000, admin.comisiones().calcular(mes.atDay(1), mes.atEndOfMonth().isAfter(hoy) ? hoy : mes.atEndOfMonth()).stream()
                    .filter(g -> g.nombre().equals("Mensual")).mapToLong(Ganada::comisionCentavos).sum());
            admin.comisiones().eliminar(semanal, administrador);
        }
    }

    @Test
    void alBorrarlaSeSabeCuantoQuedabaPorPagar() {
        LocalDate ayer = hoy.minusDays(1);
        vende("8", ayer);
        vende("8", hoy); // todavía no se puede pagar, pero ya la ganaron
        Regla sola = meta(null, "Diaria", 5000, 5000, Periodo.DIARIO, null, null, null);
        assertEquals(10000, admin.comisiones().sePerderia(sola));
        Regla cien = meta(null, "De cien", 15000, 10000, Periodo.DIARIO, null, null, SOLA);
        meta(null, "De veinte", 3000, 2000, Periodo.DIARIO, null, null, SOLA);
        assertEquals(16000, admin.comisiones().sePerderia(cien), "la de $20 toma su lugar");
        paga(ayer, ayer, "Diaria");
        assertEquals(5000, admin.comisiones().sePerderia(sola), "queda lo de hoy");
    }
}
