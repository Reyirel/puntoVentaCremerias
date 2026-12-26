package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.CategoriaGasto;
import com.cremerias.puntoventa.model.Gasto;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.TipoGasto;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.admin.NominaService;
import com.cremerias.puntoventa.service.admin.ReportesService.Cierre;
import com.cremerias.puntoventa.service.admin.ReportesService.Comparacion;
import com.cremerias.puntoventa.service.admin.ReportesService.Contra;
import com.cremerias.puntoventa.util.Tiempo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Comparar con el año pasado, mayoreo, cómo cerrará el mes y pagos fijos. */
class ReportesTest extends EscenarioBase {

    private static final String REFRESCO = "Refresco de cola 600 ml";
    private Turno turno;

    @BeforeEach
    void sinVentasDeEjemplo() {
        db.enTransaccion(c -> c.createStatement().executeUpdate(
                "UPDATE ventas SET fecha = '2001-01-01T00:00:00.000Z'"));
        turno = caja.abrir(cajero, 0);
    }

    /** Vende y mueve la venta a la fecha pedida. */
    private Ticket venderEl(LocalDateTime cuando, String cantidad) {
        Ticket t = vender(turno, articulo(REFRESCO), cantidad);
        mover(t, cuando);
        return t;
    }

    private void mover(Ticket t, LocalDateTime cuando) {
        String fecha = Tiempo.formatear(cuando.atZone(ZoneId.systemDefault()).toInstant());
        db.enTransaccion(c -> c.createStatement().executeUpdate(
                "UPDATE ventas SET fecha = '" + fecha + "' WHERE id = '" + t.ventaId() + "'"));
    }

    private Comparacion deMatriz(YearMonth mes, Contra contra, LocalDateTime hoy) {
        return admin.reportes().comparar(administrador, mes, contra, hoy).stream()
                .filter(c -> c.sucursal().id().equals(matriz.id())).findFirst().orElseThrow();
    }

    @Test
    void elMesQueVaCorriendoSeComparaHastaElMismoDiaYHora() {
        venderEl(LocalDateTime.of(2026, 3, 5, 12, 0), "5");   // $100
        venderEl(LocalDateTime.of(2025, 3, 5, 12, 0), "4");   // $80
        venderEl(LocalDateTime.of(2025, 3, 10, 18, 0), "2");  // el mismo día, pero más tarde
        venderEl(LocalDateTime.of(2025, 3, 25, 12, 0), "4");
        venderEl(LocalDateTime.of(2026, 2, 5, 12, 0), "1");

        LocalDateTime hoy = LocalDateTime.of(2026, 3, 10, 15, 0);
        Comparacion c = deMatriz(YearMonth.of(2026, 3), Contra.ANIO_PASADO, hoy);
        assertEquals(10000, c.ahora());
        assertEquals(8000, c.antes());
        assertEquals(20000, c.antesCompleto());
        assertEquals(25.0, c.cambioPct(), 0.001);
        assertEquals(25000, c.metaCrecimiento());

        assertEquals(2000, deMatriz(YearMonth.of(2026, 3), Contra.MES_PASADO, hoy).antes());
        // Un mes terminado se compara completo.
        assertEquals(20000, deMatriz(YearMonth.of(2026, 3), Contra.ANIO_PASADO, hoy.plusMonths(2)).antes());
        // Sin ventas de entonces no se inventa un porcentaje.
        assertNull(deMatriz(YearMonth.of(2025, 3), Contra.ANIO_PASADO, hoy).cambioPct());
    }

    @Test
    void elMayoreoDiceCuantoSeVendioCuantoSeDescontoYCuantoDejo() {
        var refresco = catalogoAdmin(REFRESCO);
        db.enTransaccion(c -> c.createStatement().executeUpdate(
                "UPDATE lotes SET costo_unitario_centavos = 1200 WHERE producto_id = '" + refresco.id() + "'"));
        var escala = new com.cremerias.puntoventa.service.admin.PreciosService.DatosEscala(refresco.id(), null, null,
                com.cremerias.puntoventa.model.Escala.Nivel.MAYOREO, new java.math.BigDecimal("6"),
                com.cremerias.puntoventa.model.Escala.Tipo.DESCUENTO_PCT, new java.math.BigDecimal("10"), null,
                LocalDate.now(), null);
        admin.precios().guardarEscala(escala, administrador);
        venderEl(LocalDateTime.of(2026, 3, 5, 12, 0), "10"); // $200 normal, $180 a mayoreo
        venderEl(LocalDateTime.of(2026, 3, 6, 12, 0), "1");  // $20 a menudeo: no cuenta

        var r = admin.reportes().mayoreo(administrador, null, YearMonth.of(2026, 3));
        assertEquals(1, r.productos().size());
        var m = r.productos().getFirst();
        assertEquals(1, m.tickets());
        mismo("10", m.cantidad());
        assertEquals(18000, m.importe());
        assertEquals(2000, m.descuento());
        assertEquals(18000 - 12000, m.ganancia());
        assertEquals(20000, r.ventaTotal());

        // De otra venta igual regresan 5 piezas: solo cuentan las 5 que se quedó el cliente.
        Ticket otra = vender(turno, articulo(REFRESCO), "10");
        String detalle = consultar("SELECT id FROM venta_detalle WHERE venta_id = '" + otra.ventaId() + "'");
        new DevolucionService(db, dispositivo).registrar(com.cremerias.puntoventa.util.Ids.nuevo(), otra.ventaId(),
                List.of(new DevolucionService.LineaDevolucion(detalle, new java.math.BigDecimal("5"),
                        DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "No lo quiso", turno, cajero.usuario(), supervisor);
        mover(otra, LocalDateTime.of(2026, 3, 7, 12, 0));
        r = admin.reportes().mayoreo(administrador, matriz.id(), YearMonth.of(2026, 3));
        m = r.productos().getFirst();
        mismo("15", m.cantidad());
        assertEquals(27000, m.importe());
        assertEquals(3000, m.descuento());
        assertEquals(27000 - 18000, m.ganancia());
        assertEquals(29000, r.ventaTotal());
        assertTrue(admin.reportes().mayoreo(administrador, almacen.id(), YearMonth.of(2026, 3)).productos().isEmpty());

        db.enTransaccion(c -> c.createStatement().executeUpdate(
                "UPDATE lotes SET costo_unitario_centavos = 0 WHERE producto_id = '" + refresco.id() + "'"));
        assertNull(admin.reportes().mayoreo(administrador, null, YearMonth.of(2026, 3)).productos().getFirst().ganancia());
    }

    @Test
    void elCierreSigueElRitmoYRestaLoQueFaltaPagar() {
        db.enTransaccion(c -> c.createStatement().executeUpdate("UPDATE lotes SET costo_unitario_centavos = 1000"));
        LocalDate hoy = LocalDate.of(2026, 3, 11);
        for (int dia = 1; dia <= 10; dia++) {
            venderEl(hoy.withDayOfMonth(dia).atTime(12, 0), "1"); // $20 al día, la mitad es ganancia
        }
        admin.gastos().guardar(new Gasto(null, null, matriz.id(), instante(LocalDate.of(2026, 2, 3)), CategoriaGasto.RENTA,
                TipoGasto.FIJO, "Renta de febrero", 50000, null, null, null), administrador);
        List<LocalDate> semanas = NominaService.semanasDelMes(YearMonth.of(2026, 3));
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), semanas.getFirst(), 10000, 0);

        Cierre c = cierre(hoy);
        assertEquals(10, c.dias());
        assertEquals(20000, c.vendido());
        assertEquals(31 * 2000, c.venta());
        assertEquals(31 * 1000, c.ganancia());
        assertEquals(0, c.gastos());
        assertEquals(50000, c.gastosPorPagar());
        assertEquals(10000, c.nomina());
        assertEquals(10000L * (semanas.size() - 1), c.nominaPorPagar());
        long queda = 31000 - 50000 - 10000L * semanas.size();
        assertEquals(queda, c.queda());
        assertEquals(21, c.diasRestantes());
        assertEquals((long) Math.ceil(-queda / 0.5 / 21), c.ventaExtraPorDia());

        // Al registrar la renta deja de faltar, pero se sigue restando.
        var falta = admin.reportes().pagosPendientes(administrador, hoy);
        assertEquals(1, falta.size());
        assertTrue(admin.reportes().pagosPendientes(administrador, hoy.withDayOfMonth(2)).isEmpty());
        admin.gastos().repetirFijos(administrador, falta.stream().map(p -> p.gasto()).toList(), YearMonth.of(2026, 3));
        assertTrue(admin.reportes().pagosPendientes(administrador, hoy).isEmpty());
        assertEquals(queda, cierre(hoy).queda());
        assertEquals(0, cierre(hoy).gastosPorPagar());
    }

    @Test
    void sinVentasElCierreNoInventaNada() {
        Cierre c = cierre(LocalDate.of(2026, 3, 11));
        assertEquals(0, c.venta());
        assertTrue(c.pocosDias());
    }

    @Test
    void soloLaSedePrincipalVeLosReportes() {
        var r = admin.reportes();
        LocalDate hoy = LocalDate.of(2026, 3, 11);
        assertThrows(RuntimeException.class, () -> r.comparar(supervisor, YearMonth.from(hoy), Contra.MES_PASADO, hoy.atStartOfDay()));
        assertThrows(RuntimeException.class, () -> r.mayoreo(supervisor, matriz.id(), YearMonth.from(hoy)));
        assertThrows(RuntimeException.class, () -> r.cierreDelMes(supervisor, hoy));
        assertThrows(RuntimeException.class, () -> r.pagosPendientes(supervisor, hoy));
    }

    private Cierre cierre(LocalDate hoy) {
        return admin.reportes().cierreDelMes(administrador, hoy).stream()
                .filter(c -> c.sucursal().id().equals(matriz.id())).findFirst().orElseThrow();
    }

    private static java.time.Instant instante(LocalDate dia) {
        return dia.atStartOfDay(ZoneId.systemDefault()).toInstant();
    }
}
