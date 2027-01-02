package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Nomina;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que ya se pagó no cambia: ni la semana de sueldo ni el bono. */
class PagosAlPersonalTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private final LocalDate lunes = LocalDate.now().minusWeeks(2).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    private final LocalDate domingo = lunes.plusDays(6);
    private long vendido;

    @BeforeEach
    void venderHaceDosSemanas() {
        vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET fecha = '" + lunes.plusDays(2) + "T18:00:00.000Z'"));
        vendido = numero("SELECT SUM(total_centavos) FROM ventas");
    }

    private void regla(String id, long meta, long premio, Periodo periodo) {
        admin.comisiones().guardar(new Regla(id, null, "Meta", Tipo.META_TOTAL, Medida.UNIDADES, null, null, null,
                BigDecimal.ZERO, meta, premio, periodo, null, null, null, null, true), administrador);
    }

    private Regla laRegla() {
        return admin.comisiones().reglas().stream().filter(r -> r.nombre().equals("Meta")).findFirst().orElseThrow();
    }

    private List<Ganada> semana() {
        return admin.comisiones().calcular(lunes, domingo).stream().filter(g -> g.nombre().equals("Meta")).toList();
    }

    @Test
    void elBonoPagadoNoCambiaAunqueCambieOSeBorreLaRegla() {
        regla(null, 1000, 15000, Periodo.SEMANAL);
        Ganada antes = semana().getFirst();
        assertFalse(antes.pagada());
        assertNotNull(admin.comisiones().pagar(List.of(antes), administrador));

        Ganada pagada = semana().getFirst();
        assertTrue(pagada.pagada());
        assertEquals(15000, pagada.comisionCentavos());
        assertEquals(0, pagada.diferencia());
        assertThrows(IllegalStateException.class, () -> admin.comisiones().pagar(List.of(antes), administrador), "dos veces");

        Regla r = laRegla();
        regla(r.id(), 1000, 99900, Periodo.SEMANAL);
        assertEquals(15000, semana().getFirst().comisionCentavos());
        assertEquals(0, semana().getFirst().diferencia(), "cambiar la regla no es deberle más");
        borradaPorUnaVersionAnterior(laRegla().id());
        assertEquals(1, semana().size());
        assertEquals(15000, semana().getFirst().comisionCentavos());
        assertEquals("$150.00 al vender $10.00", semana().getFirst().condicion());
    }

    @Test
    void unaComisionYaPagadaNoSeBorraYUnaSinPagosSi() {
        regla(null, vendido, 15000, Periodo.SEMANAL);
        admin.comisiones().pagar(semana(), administrador);
        var error = assertThrows(IllegalStateException.class, () -> admin.comisiones().eliminar(laRegla(), administrador));
        assertTrue(error.getMessage().contains("«Hasta»"), error.getMessage());
        assertEquals(1, admin.comisiones().reglas().size(), "sigue en la lista");
        admin.comisiones().quitarPagado(semana(), administrador);
        admin.comisiones().eliminar(laRegla(), administrador);
        assertEquals(0, admin.comisiones().reglas().size());
    }

    @Test
    void siRegresaronAlgoDespuesSeAvisaSinTocarLoPagado() {
        regla(null, vendido, 15000, Periodo.SEMANAL);
        admin.comisiones().pagar(semana(), administrador);
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET estado = 'CANCELADA'"));
        assertEquals(15000, semana().getFirst().comisionCentavos());
        assertEquals(-15000, semana().getFirst().diferencia());
    }

    @Test
    void siSeQuitaLoPagadoSeVuelveACalcularYSePuedePagarOtraVez() {
        regla(null, 1000, 15000, Periodo.SEMANAL);
        admin.comisiones().pagar(semana(), administrador);
        regla(laRegla().id(), 1000, 20000, Periodo.SEMANAL);
        admin.comisiones().quitarPagado(semana(), administrador);
        assertFalse(semana().getFirst().pagada());
        assertEquals(20000, semana().getFirst().comisionCentavos());
        admin.comisiones().pagar(semana(), administrador);
        assertEquals(20000, semana().getFirst().comisionCentavos());
        assertEquals(1, numero("SELECT COUNT(*) FROM pagos_personal"), "es el mismo pago, no otro");
        assertEquals(3, numero("SELECT COUNT(*) FROM bitacora WHERE accion IN ('PAGO_MARCADO', 'PAGO_QUITADO')"));
    }

    @Test
    void deSemanalAMensualNoPagaDosVecesLoMismo() {
        regla(null, 1000, 15000, Periodo.SEMANAL);
        admin.comisiones().pagar(semana(), administrador);
        String id = laRegla().id();
        assertThrows(IllegalStateException.class, () -> regla(id, 1000, 40000, Periodo.MENSUAL), "ya tiene pagos");
        // Las que se cambiaron antes de que esto se cuidara siguen sin pagar dos veces.
        db.con(c -> c.createStatement().executeUpdate("UPDATE reglas_comision SET periodo = 'MENSUAL', comision_centavos = 40000"));
        YearMonth mes = YearMonth.from(lunes.plusDays(2));
        long total = admin.comisiones().calcular(mes.atDay(1).minusDays(7), mes.atEndOfMonth().plusDays(7)).stream()
                .filter(g -> g.nombre().equals("Meta")).mapToLong(Ganada::comisionCentavos).sum();
        assertEquals(40000, total);
    }

    private long queda(String sucursalId, LocalDate desde, LocalDate hasta) {
        return new IndicadoresService(db, dispositivo, admin.gastos(), admin.nomina(), admin.credito())
                .calcularUtilidad(administrador, sucursalId, desde, hasta).utilidadNeta();
    }

    @Test
    void loPagadoDeComisionesSeRestaDeLoQueQueda() {
        long antes = queda(matriz.id(), lunes, domingo);
        long enOtra = queda(almacen.id(), lunes, domingo);
        regla(null, 1000, 50000, Periodo.SEMANAL);
        assertEquals(antes, queda(matriz.id(), lunes, domingo), "todavía no se paga");
        // Aunque después la cambien de tienda, cuenta donde vendió.
        db.con(c -> c.createStatement().executeUpdate("UPDATE usuarios SET sucursal_id = '" + almacen.id() + "' WHERE id = '"
                + cajero.usuario().id() + "'"));
        admin.comisiones().pagar(semana(), administrador);
        assertEquals(antes - 50000, queda(matriz.id(), lunes, domingo));
        assertEquals(enOtra, queda(almacen.id(), lunes, domingo));
        assertEquals(0, queda(matriz.id(), domingo.plusDays(1), domingo.plusDays(7)), "se cuenta en la semana que se ganó");
        borradaPorUnaVersionAnterior(laRegla().id());
        assertEquals(antes - 50000, queda(matriz.id(), lunes, domingo), "aunque borren la comisión");
        admin.comisiones().quitarPagado(semana(), administrador);
        assertEquals(antes, queda(matriz.id(), lunes, domingo));
    }

    @Test
    void loQueVaCorriendoNoSePagaYSoloElAdministradorPaga() {
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET fecha = '"
                + com.cremerias.puntoventa.util.Tiempo.ahora() + "'"));
        regla(null, 1000, 15000, Periodo.MENSUAL);
        List<Ganada> corriendo = admin.comisiones().calcular(LocalDate.now(), LocalDate.now());
        assertFalse(corriendo.isEmpty());
        assertFalse(corriendo.getFirst().porPagar(LocalDate.now()));
        assertThrows(IllegalStateException.class, () -> admin.comisiones().pagar(corriendo, administrador));
        assertThrows(IllegalStateException.class, () -> admin.comisiones().pagar(corriendo, supervisor));
        assertThrows(IllegalStateException.class, () -> admin.comisiones().quitarPagado(corriendo, supervisor));
    }

    @Test
    void siCambioMientrasSeVeiaNoSePagaLoViejo() {
        regla(null, 1000, 15000, Periodo.SEMANAL);
        List<Ganada> vieja = semana();
        regla(laRegla().id(), 1000, 5000, Periodo.SEMANAL);
        assertThrows(IllegalStateException.class, () -> admin.comisiones().pagar(vieja, administrador));
        assertEquals(0, numero("SELECT COUNT(*) FROM pagos_personal"));
    }

    @Test
    void preguntaSiAlSueldoLeSobraUnCero() {
        var quien = cajero.usuario();
        assertTrue(admin.nomina().sueldoRaro(administrador, matriz.id(), quien, lunes, 250000).isEmpty());
        assertTrue(admin.nomina().sueldoRaro(administrador, matriz.id(), quien, lunes, 2500000).isPresent());
        admin.nomina().guardar(administrador, matriz.id(), quien.id(), lunes.minusWeeks(1), 250000, 0);
        assertTrue(admin.nomina().sueldoRaro(administrador, matriz.id(), quien, lunes, 300000).isEmpty());
        assertTrue(admin.nomina().sueldoRaro(administrador, matriz.id(), quien, lunes, 2500000).orElseThrow()
                .contains("$2,500.00"));
    }

    @Test
    void laSemanaPagadaNoSeCambiaHastaQuitarleLoPagado() {
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 200000, 30000);
        Nomina n = admin.nomina().capturada(administrador, matriz.id(), cajero.usuario().id(), lunes).orElseThrow();
        assertFalse(n.pagada());
        assertThrows(IllegalStateException.class, () -> admin.nomina().pagar(supervisor, List.of(n)));
        admin.nomina().pagar(administrador, List.of(n));
        admin.nomina().pagar(administrador, List.of(n)); // tocar dos veces no hace nada
        assertEquals(1, numero("SELECT COUNT(*) FROM bitacora WHERE accion = 'PAGO_MARCADO'"));

        assertThrows(IllegalStateException.class, () ->
                admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 150000, 0));
        Nomina pagada = admin.nomina().listar(administrador, matriz.id(), YearMonth.from(lunes)).getFirst();
        assertEquals(230000L, pagada.pagado());
        assertEquals(230000, pagada.total());

        assertThrows(IllegalStateException.class, () -> admin.nomina().quitarPagado(cajero.usuario(), List.of(pagada)));
        admin.nomina().quitarPagado(administrador, List.of(pagada));
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 150000, 0);
        assertEquals(150000, admin.nomina().totalPeriodo(administrador, matriz.id(), lunes, domingo));
    }

    @Test
    void noSePagaEnCeroNiUnaSemanaQueNoEmpiezaNiUnSueldoQueYaCambio() {
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 0, 0);
        Nomina cero = admin.nomina().capturada(administrador, matriz.id(), cajero.usuario().id(), lunes).orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> admin.nomina().pagar(administrador, List.of(cero)));
        LocalDate otra = lunes.plusWeeks(4);
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), otra, 100, 0);
        Nomina futura = admin.nomina().capturada(administrador, matriz.id(), cajero.usuario().id(), otra).orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> admin.nomina().pagar(administrador, List.of(futura)));
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 500, 0);
        assertThrows(IllegalStateException.class, () -> admin.nomina().pagar(administrador, List.of(cero)));
        assertEquals(0, numero("SELECT COUNT(*) FROM pagos_personal"));
    }
}
