package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.service.admin.ComisionService.Ganada;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Tipo;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Comisiones que valen solo en unas fechas, y cobrarle otro precio a la tienda en un solo surtido. */
class FechasYPrecioEspecialTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private final LocalDate hoy = LocalDate.now();
    private final LocalDate lunes = hoy.minusWeeks(2).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

    // ------------------------------------------------------------------ comisiones con fechas

    /** Vende 10 el lunes, el miércoles y el viernes de una semana ya terminada. */
    private long venderTresDias() {
        var turno = caja.abrir(cajero, 0);
        for (int dia : new int[]{0, 2, 4}) {
            String id = vender(turno, articulo(LECHE), "10").ventaId();
            Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET fecha = '" + lunes.plusDays(dia)
                    + "T18:00:00.000Z' WHERE id = '" + id + "'"));
        }
        return numero("SELECT SUM(total_centavos) FROM ventas") / 3;
    }

    private Regla meta(String id, long importe, LocalDate desde, LocalDate hasta) {
        admin.comisiones().guardar(new Regla(id, null, "Meta", Tipo.META_TOTAL, Medida.UNIDADES, null, null, null, BigDecimal.ZERO,
                importe, 15000, Periodo.SEMANAL, null, null, null, null, true).conFechas(desde, hasta), administrador);
        return laMeta();
    }

    private Regla laMeta() {
        return admin.comisiones().reglas().stream().filter(r -> r.nombre().equals("Meta")).findFirst().orElseThrow();
    }

    private List<Ganada> semana() {
        return admin.comisiones().calcular(lunes, lunes.plusDays(6)).stream().filter(g -> g.nombre().equals("Meta")).toList();
    }

    @Test
    void soloCuentanLasVentasDeSusFechasConLosDosDiasIncluidos() {
        long porDia = venderTresDias();
        Regla r = meta(null, 2 * porDia, lunes.plusDays(2), lunes.plusDays(4));
        assertEquals(1, semana().size());
        assertEquals(2, admin.comisiones().deDonde(semana().getFirst(), administrador).ventas().size());
        assertTrue(semana().getFirst().condicion().contains("Vale del"));
        meta(r.id(), 2 * porDia, lunes.plusDays(3), null);
        assertTrue(semana().isEmpty(), "con un solo día no llega");
        meta(r.id(), 2 * porDia, null, lunes.plusDays(1));
        assertTrue(semana().isEmpty());
        meta(r.id(), 3 * porDia, null, null);
        assertEquals(1, semana().size(), "sin fechas vuelve a valer siempre");
        assertEquals("", laMeta().fechas());
    }

    @Test
    void ponerleFechaFinalNoQuitaLoGanadoNiMueveLoPagado() {
        long porDia = venderTresDias();
        Regla r = meta(null, 3 * porDia, null, null);
        meta(r.id(), 3 * porDia, null, hoy.minusDays(1));
        assertEquals(15000, semana().getFirst().comisionCentavos());
        admin.comisiones().pagar(semana(), administrador);
        meta(r.id(), 3 * porDia, null, lunes.plusDays(1));
        assertEquals(15000, semana().getFirst().comisionCentavos());
        assertEquals(0, semana().getFirst().diferencia(), "cambiar las fechas no es que devuelva dinero");
        // Con las fechas largas otra vez, lo que se cancele sí se avisa.
        meta(r.id(), 3 * porDia, null, hoy);
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET estado = 'CANCELADA'"));
        assertEquals(-15000, semana().getFirst().diferencia());
    }

    @Test
    void elAvanceSoloEnsenaLasQueValenHoy() {
        Regla r = meta(null, 100000, hoy, hoy);
        assertTrue(admin.comisiones().avances(administrador).stream().anyMatch(x -> x.regla().nombre().equals("Meta")));
        meta(r.id(), 100000, hoy.plusDays(1), null);
        assertTrue(admin.comisiones().avances(administrador).stream().noneMatch(x -> x.regla().nombre().equals("Meta")));
        meta(r.id(), 100000, null, hoy.minusDays(1));
        assertTrue(admin.comisiones().avances(administrador).stream().noneMatch(x -> x.regla().nombre().equals("Meta")));
    }

    @Test
    void dosIgualesSeAceptanSoloSiNoSeEnciman() {
        meta(null, 100000, null, hoy);
        assertThrows(IllegalArgumentException.class, () -> meta(null, 100000, hoy, null));
        meta(null, 100000, hoy.plusDays(1), null);
        assertThrows(IllegalArgumentException.class, () -> meta(null, 555, hoy, hoy.minusDays(1)), "termina antes de empezar");
    }

    @Test
    void lasDeGananciaTambienLlevanFechas() {
        db.con(c -> c.createStatement().execute("UPDATE lotes SET costo_unitario_centavos = 1000"));
        vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        Regla nueva = Regla.porGanancia(null, null, "Diciembre", BigDecimal.TEN, null, null, Periodo.DIARIO, null, null, null, null, true);
        admin.comisiones().guardar(nueva.conFechas(hoy.plusDays(1), null), administrador);
        Regla r = admin.comisiones().reglas().stream().filter(x -> x.nombre().equals("Diciembre")).findFirst().orElseThrow();
        assertEquals(hoy.plusDays(1), r.desde());
        assertTrue(admin.comisiones().calcular(hoy, hoy).stream().noneMatch(g -> g.nombre().equals("Diciembre")));
        admin.comisiones().guardar(r.conFechas(hoy, null), administrador);
        assertTrue(admin.comisiones().calcular(hoy, hoy).stream().anyMatch(g -> g.nombre().equals("Diciembre")));
    }

    // ------------------------------------------------------------------ otro precio a la tienda

    private SurtidoService.Detalle surtir(ProductoCatalogo p, String cantidad, Long cobro) {
        Map<String, Long> precios = new HashMap<>();
        p.presentaciones().forEach(x -> precios.put(x.id(), 99900L));
        return admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(p, new BigDecimal(cantidad), precios, cobro, cobro == null ? null : "Para ayudarle")), null, administrador, null);
    }

    private void recibir(String surtidoId, String cantidad) {
        var linea = admin.recepciones().porRecibir(surtidoId).lineas().getFirst();
        admin.recepciones().recibir(Ids.nuevo(), surtidoId,
                List.of(new RecepcionSurtidoService.LineaRecibida(linea.surtidoDetalleId(), new BigDecimal(cantidad))), null, supervisor);
    }

    @Test
    void elPrecioEspecialSeCobraSoloEnEseSurtido() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        db.con(c -> c.createStatement().execute("UPDATE lotes SET costo_unitario_centavos = 1000"));
        admin.precios().guardarRegla(new PreciosService.DatosRegla(null, ReglaPrecio.Canal.BODEGA_SUCURSAL,
                ReglaPrecio.Tipo.RECARGO_COSTO, BigDecimal.TEN, null, null, null, null, hoy.minusDays(1), null, null), administrador);
        long antes = admin.credito().saldo(matriz.id());

        SurtidoService.Detalle especial = surtir(leche, "4", 1050L);
        assertEquals(4200, especial.resumen().internoCentavos());
        assertEquals(4000, especial.resumen().costoCentavos(), "lo que costó no cambia");
        assertTrue(numero("SELECT COUNT(*) FROM bitacora WHERE descripcion LIKE '%Precio especial a la tienda: " + LECHE
                + " a $10.50 por pieza (lo normal eran $44.00 y se cobran $42.00)%'") == 1);
        recibir(especial.resumen().id(), "3");
        assertEquals(antes + 3150, admin.credito().saldo(matriz.id()), "solo lo que llegó, a su precio especial");

        assertEquals(4400, surtir(leche, "4", null).resumen().internoCentavos(), "el siguiente, lo de siempre");
    }

    @Test
    void elPrecioEspecialNoPuedeSerCero() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        assertThrows(IllegalArgumentException.class, () -> surtir(leche, "4", 0L));
        assertThrows(IllegalArgumentException.class, () -> surtir(leche, "4", -5L));
    }
}
