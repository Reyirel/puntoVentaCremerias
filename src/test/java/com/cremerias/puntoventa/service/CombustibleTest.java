package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.service.admin.CombustibleService;
import com.cremerias.puntoventa.service.admin.CombustibleService.Carga;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombustibleTest extends EscenarioBase {

    private static final LocalDate HOY = LocalDate.now();

    private Carga carga(String id, String camion, LocalDate dia, int km, String litros) {
        return new Carga(id, null, dia, camion, "C-" + camion, km, new BigDecimal(litros), 100000, "Pedro", null);
    }

    @Test
    void elRendimientoSaleDeLaCargaAnteriorDelMismoCamion() {
        var s = admin.combustible();
        s.guardar(carga(null, "1", HOY.minusDays(3), 10000, "40"), administrador);
        s.guardar(carga(null, "2", HOY.minusDays(2), 500, "40"), administrador);
        s.guardar(carga(null, "1", HOY, 10380, "38"), administrador);
        List<Carga> lista = s.listar(administrador);
        assertEquals(new BigDecimal("10.0"), lista.getFirst().rendimiento());
        assertNull(lista.get(1).rendimiento());
        assertNull(lista.get(2).rendimiento());
        // Corregir no cambia el folio; eliminar la de en medio se puede deshacer.
        Carga ultima = lista.getFirst();
        s.guardar(new Carga(ultima.id(), ultima.folio(), HOY, "1", "C-1", 10190, new BigDecimal("38"), 90000, "Ana", null),
                administrador);
        assertEquals(new BigDecimal("5.0"), s.listar(administrador).getFirst().rendimiento());
        assertEquals(ultima.folio(), s.listar(administrador).getFirst().folio());
        s.eliminar(ultima, administrador);
        assertEquals(2, s.listar(administrador).size());
        s.restaurar(ultima, administrador);
        assertEquals(3, s.listar(administrador).size());
    }

    @Test
    void elKilometrajeNoPuedeBajarYSoloLoAnotaElAdministrador() {
        var s = admin.combustible();
        s.guardar(carga(null, "1", HOY.minusDays(3), 10000, "40"), administrador);
        assertThrows(IllegalArgumentException.class, () -> s.guardar(carga(null, "1", HOY, 1038, "38"), administrador));
        assertThrows(IllegalArgumentException.class,
                () -> s.guardar(carga(null, "1", HOY.minusDays(5), 10500, "38"), administrador));
        assertThrows(IllegalArgumentException.class, () -> s.guardar(carga(null, "1", HOY, 10380, "0"), administrador));
        assertThrows(RuntimeException.class, () -> s.guardar(carga(null, "1", HOY, 10380, "38"), cajero.usuario()));
    }

    private static Carga carga(int km, String litros, long importe) {
        return new Carga(null, null, LocalDate.now(), "v", "C-07", km,
                new BigDecimal(litros), importe, "Carlos", null);
    }

    @Test
    void preguntaSiLosLitrosElImporteOElKilometrajeTraenUnNumeroDeMas() {
        assertTrue(CombustibleService.raro(carga(85310, "40", 96000), 85000).isEmpty());
        assertTrue(CombustibleService.raro(carga(85310, "4", 96000), 85000).isPresent());
        assertTrue(CombustibleService.raro(carga(85310, "40", 9600), 85000).isPresent());
        assertTrue(CombustibleService.raro(carga(853100, "40", 96000), 85000).isPresent());
        assertTrue(CombustibleService.raro(carga(85310, "40", 96000), null).isEmpty());
    }
}
