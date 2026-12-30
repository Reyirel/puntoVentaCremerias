package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.admin.ComisionService.Ganada;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Comisiones que son un porcentaje de lo ganado. */
class ComisionPorGananciaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private void regla(String nombre, String porcentaje, String categoriaId) {
        admin.comisiones().guardar(Regla.porGanancia(null, null, nombre, new BigDecimal(porcentaje), categoriaId, null,
                Periodo.DIARIO, null, null, null, null, true), administrador);
    }

    private List<Ganada> ganadas() {
        return admin.comisiones().calcular(LocalDate.now().minusDays(1), LocalDate.now().plusDays(1));
    }

    private void costo(String centavos) {
        db.con(c -> c.createStatement().execute("UPDATE lotes SET costo_unitario_centavos = " + centavos));
    }

    /** Lo cobrado menos lo que costaron 10 piezas. */
    private long gananciaDeDiez(long costo) {
        return numero("SELECT SUM(total_centavos) FROM ventas WHERE estado = 'COMPLETADA'") - 10 * costo;
    }

    @Test
    void pagaUnaParteDeLoGanado() {
        costo("1000");
        vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        regla("Todo", "12.5", null);
        Ganada g = ganadas().getFirst();
        assertEquals(Math.round(gananciaDeDiez(1000) * 0.125), g.comisionCentavos());
        assertEquals("12.5 % de lo que se gana en todo lo que venda", g.regla().descripcion());
    }

    @Test
    void soloCuentaSuCategoria() {
        costo("1000");
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        String otra = consultar("SELECT id FROM categorias WHERE id <> '" + leche.categoriaId() + "' LIMIT 1");
        vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        regla("Otra", "10", otra);
        assertTrue(ganadas().isEmpty());
        regla("La suya", "10", leche.categoriaId());
        assertEquals(Math.round(gananciaDeDiez(1000) * 0.10), ganadas().getFirst().comisionCentavos());
    }

    @Test
    void sinCostoOConPerdidaNoPaga() {
        Turno turno = caja.abrir(cajero, 0);
        vender(turno, articulo(LECHE), "10");
        regla("Todo", "10", null);
        costo("0");
        assertTrue(ganadas().isEmpty(), "sin costo parecería que todo fue ganancia");
        costo("900000");
        assertTrue(ganadas().isEmpty(), "se vendió con pérdida");
    }

    @Test
    void unaVentaCanceladaNoPaga() {
        costo("1000");
        vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        regla("Todo", "10", null);
        Candados.sin(db, c -> c.createStatement().execute("UPDATE ventas SET estado = 'CANCELADA'"));
        assertTrue(ganadas().isEmpty());
    }

    @Test
    void seEditaSeEliminaYSeRecupera() {
        regla("Todo", "10", null);
        Regla r = admin.comisiones().reglas().stream().filter(x -> x.nombre().equals("Todo")).findFirst().orElseThrow();
        admin.comisiones().guardar(Regla.porGanancia(r.id(), r.folio(), "Todo", new BigDecimal("7.25"), null, null,
                Periodo.MENSUAL, null, null, null, null, true), administrador);
        assertEquals(1, numero("SELECT COUNT(*) FROM comisiones_ganancia"));
        assertEquals("7.25", consultar("SELECT porcentaje FROM comisiones_ganancia"));
        admin.comisiones().eliminar(r, administrador);
        assertEquals(0, numero("SELECT COUNT(*) FROM comisiones_ganancia WHERE eliminado_en IS NULL"));
        admin.comisiones().restaurar(r, administrador);
        assertEquals(1, numero("SELECT COUNT(*) FROM comisiones_ganancia WHERE eliminado_en IS NULL"));
    }

    @Test
    void elPorcentajeTieneQueSerPosibleYSoloLoPoneElAdministrador() {
        assertThrows(IllegalArgumentException.class, () -> regla("X", "0", null));
        assertThrows(IllegalArgumentException.class, () -> regla("X", "101", null));
        assertThrows(IllegalStateException.class, () -> admin.comisiones().guardar(Regla.porGanancia(null, null, "X",
                BigDecimal.TEN, null, null, Periodo.DIARIO, null, null, null, null, true), supervisor));
    }
}
