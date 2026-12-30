package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.ComisionService.Extras;
import com.cremerias.puntoventa.service.admin.ComisionService.Ganada;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Reparto;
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
    private Sucursal norte;

    @BeforeEach
    void abrir() {
        turno = caja.abrir(cajero, 0);
        admin.sucursales().guardar(null, "NORTE", "Cremería Norte", null, null, administrador);
        norte = admin.sucursales().listar().stream().filter(s -> s.nombre().equals("Cremería Norte")).findFirst().orElseThrow();
    }

    private Ticket vende(String piezas, LocalDate dia) {
        Ticket t = vender(turno, articulo("Refresco de cola 600 ml"), piezas);
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET fecha = '" + dia + "T18:00:00.000Z' WHERE id = '"
                + t.ventaId() + "'"));
        return t;
    }

    private void regresarTodo(Ticket t) {
        DevolucionService devoluciones = new DevolucionService(db, dispositivo);
        devoluciones.registrar(com.cremerias.puntoventa.util.Ids.nuevo(), t.ventaId(), List.of(new DevolucionService.LineaDevolucion(
                        devoluciones.venta(t.ventaId()).renglones().getFirst().ventaDetalleId(), BigDecimal.ONE,
                        DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "No lo quiso", turno, cajero.usuario(), supervisor);
    }

    private void cancela(Ticket t) {
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET estado = 'CANCELADA' WHERE id = '" + t.ventaId() + "'"));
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
            borradaPorUnaVersionAnterior(semanal.id());
        }
    }

    private long porPagar(LocalDate dia) {
        return admin.comisiones().calcular(dia, dia).stream().filter(g -> !g.pagada()).mapToLong(Ganada::comisionCentavos).sum();
    }

    @Test
    void siUnaSeCambiaPorDosLoPagadoSeDescuentaUnaSolaVez() {
        LocalDate ayer = hoy.minusDays(1);
        vende("10", ayer); // $200
        Regla vieja = meta(null, "Vieja", 20000, 5000, Periodo.DIARIO, null, null, null);
        paga(ayer, ayer, "Vieja");
        borradaPorUnaVersionAnterior(vieja.id());
        meta(null, "De cien", 10000, 2000, Periodo.DIARIO, null, null, null);
        assertEquals(0, porPagar(ayer), "una sola la reemplaza: es como haberla editado");
        meta(null, "De doscientos", 20000, 6000, Periodo.DIARIO, null, null, null);
        assertEquals(3000, porPagar(ayer), "tocan $80 y ya se pagaron $50");
        paga(ayer, ayer, "De cien", "De doscientos");
        assertEquals(0, porPagar(ayer));
        assertEquals(0, diferencia(ayer));
    }

    @Test
    void laNuevaDeOtraTiendaNoReemplazaALaBorrada() {
        LocalDate ayer = hoy.minusDays(1);
        vende("10", ayer);
        Ticket enNorte = vende("10", ayer);
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET sucursal_id = '" + norte.id() + "' WHERE id = '"
                + enNorte.ventaId() + "'"));
        Regla deMatriz = enTienda("Matriz", matriz.id(), 1000);
        paga(ayer, ayer, "Matriz");
        borradaPorUnaVersionAnterior(deMatriz.id());
        enTienda("Norte", norte.id(), 3000);
        assertEquals(3000, porPagar(ayer), "son otras ventas");
        enTienda("Matriz otra vez", matriz.id(), 1000);
        assertEquals(3000, porPagar(ayer), "la de Matriz ya se había pagado");
    }

    private Regla enTienda(String nombre, String sucursalId, long premio) {
        admin.comisiones().guardar(new Regla(null, null, nombre, Tipo.META_TOTAL, Medida.UNIDADES, null, null, null, BigDecimal.ZERO,
                20000, premio, Periodo.DIARIO, null, null, sucursalId, null, true), administrador);
        return admin.comisiones().reglas().stream().filter(r -> r.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    @Test
    void borrarUnaDeLasQueNoSeJuntanNoInventaUnaDiferencia() {
        LocalDate ayer = hoy.minusDays(1);
        Ticket t = vende("10", ayer);
        meta(null, "A", 10000, 1000, Periodo.DIARIO, null, null, SOLA);
        paga(ayer, ayer, "A");
        Regla b = meta(null, "B", 20000, 2500, Periodo.DIARIO, null, null, SOLA);
        paga(ayer, ayer, "B"); // completa $15
        borradaPorUnaVersionAnterior(b.id());
        assertEquals(0, diferencia(ayer), "nadie devolvió nada");
        cancela(t);
        assertEquals(-1000, diferencia(ayer), "la de A sí se pagó de más");
    }

    @Test
    void enEquipoSoloCuentaDondeLeTocaParte() {
        LocalDate ayer = hoy.minusDays(1);
        Extras segunVendio = new Extras(null, null, Reparto.SEGUN_VENTA, 0, false);
        vende("5", ayer);
        Ticket regresado = vende("10", ayer);
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET usuario_id = '" + supervisor.id() + "' WHERE id = '"
                + regresado.ventaId() + "'"));
        // En Norte: el cajero solo un queso, y otra persona los refrescos que llegaron a la meta.
        Ticket queso = vender(turno, articulo("Queso Oaxaca"), "1");
        Ticket deOtro = vende("10", ayer);
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET sucursal_id = '" + norte.id() + "', fecha = '" + ayer
                + "T18:00:00.000Z', usuario_id = CASE id WHEN '" + queso.ventaId() + "' THEN usuario_id ELSE '"
                + supervisor.id() + "' END WHERE id IN ('" + queso.ventaId() + "', '" + deOtro.ventaId() + "')"));
        cancela(regresado);
        ProductoCatalogo refresco = catalogoAdmin("Refresco de cola 600 ml");
        admin.comisiones().guardar(new Regla(null, null, "Equipo", Tipo.POR_CANTIDAD, Medida.UNIDADES, refresco.id(), null, Unidad.PZA,
                BigDecimal.valueOf(5), 0, 1000, Periodo.DIARIO, null, null, null, null, true).con(segunVendio), administrador);
        Ganada suya = admin.comisiones().calcular(ayer, ayer).stream().filter(g -> g.usuarioId().equals(cajero.usuario().id()))
                .findFirst().orElseThrow();
        assertEquals(1, admin.comisiones().deDonde(suya, administrador).ventas().size(), "lo de Norte no le dejó nada");
    }

    @Test
    void enPartesIgualesNoLeTocaAQuienLeRegresaronTodo() {
        LocalDate ayer = hoy.minusDays(1);
        vende("10", ayer);
        Ticket suyo = vende("1", ayer);
        meta(null, "Equipo", 10000, 1000, Periodo.DIARIO, null, null, new Extras(null, null, Reparto.IGUAL, 0, false));
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET usuario_id = '" + supervisor.id() + "' WHERE id = '"
                + suyo.ventaId() + "'"));
        assertEquals(2, admin.comisiones().calcular(ayer, ayer).size());
        regresarTodo(suyo);
        List<Ganada> quedan = admin.comisiones().calcular(ayer, ayer);
        assertEquals(1, quedan.size());
        assertEquals(1000, quedan.getFirst().comisionCentavos());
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
