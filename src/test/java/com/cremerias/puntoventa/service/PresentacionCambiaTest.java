package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Maestro 4.2: si una presentación cambia su contenido, es otra presentación. */
class PresentacionCambiaTest extends EscenarioBase {

    private static final String GALLETA = "Galleta de prueba";

    private static Presentacion pieza(String id) {
        return new Presentacion(id, null, "Pieza", false, BigDecimal.ONE, null, true, true);
    }

    private static Presentacion caja(String id, String nombre, String trae, String codigo, boolean activa) {
        return new Presentacion(id, null, nombre, false, new BigDecimal(trae), codigo, false, activa);
    }

    private void guardar(String id, Presentacion... presentaciones) {
        ProductoAdminService.Datos d = new ProductoAdminService.Datos(id, GALLETA, null, null, null, null, Unidad.PZA, false,
                Disponibilidad.REGULAR, null, List.of(presentaciones), List.of(), new BigDecimal("50"), null, null);
        admin.productos().guardar(d, id == null ? Ids.nuevo() : id, administrador);
    }

    private Presentacion una(String nombre) {
        return catalogoAdmin(GALLETA).presentaciones().stream().filter(p -> p.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    private void surtir(String cantidad, long pieza, long caja) {
        ProductoCatalogo p = catalogoAdmin(GALLETA);
        admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cantidad), p.presentaciones().stream().filter(Presentacion::activo)
                .collect(Collectors.toMap(Presentacion::id, x -> x.principal() ? pieza : caja)))), null, administrador, null);
    }

    @Test
    void antesDeTenerPrecioSePuedeCorregirCuantoTrae() {
        guardar(null, pieza(null), caja(null, "Caja", "10", "111", true));
        String id = catalogoAdmin(GALLETA).id();
        guardar(id, pieza(una("Pieza").id()), caja(una("Caja").id(), "Caja", "20", "111", true));
        mismo("20", una("Caja").factor());
    }

    @Test
    void conPrecioEnUnaTiendaSeAgregaOtraYLaDeAntesSeApaga() {
        guardar(null, pieza(null), caja(null, "Caja", "10", "111", true));
        ProductoCatalogo p = catalogoAdmin(GALLETA);
        admin.compras().guardarProveedor(null, "Galletas del Valle", null, null, null, null, administrador);
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().getFirst(), null, LocalDate.now(), List.of(
                new CompraService.Linea(p, null, new BigDecimal("100"), BigDecimal.ZERO, 800, null, null)), null, administrador);
        surtir("40", 1200, 10000);
        String pz = una("Pieza").id();
        String cj = una("Caja").id();

        var error = assertThrows(IllegalArgumentException.class, () -> guardar(p.id(), pieza(pz), caja(cj, "Caja", "20", "111", true)));
        assertTrue(error.getMessage().contains("10 pzas"), error.getMessage());
        mismo("10", una("Caja").factor());

        // Lo demás sí se cambia.
        guardar(p.id(), pieza(pz), caja(cj, "Caja chica", "10", "222", true));
        assertEquals("222", una("Caja chica").codigoBarras());

        // La nueva toma el código de la anterior, que se apaga, y no hereda su precio.
        guardar(p.id(), pieza(pz), caja(cj, "Caja chica", "10", null, false), caja(null, "Caja 20", "20", "222", true));
        assertEquals("222", una("Caja 20").codigoBarras());
        catalogo.recargar();
        var piezas = catalogo.buscar(GALLETA, 20);
        assertEquals(1, piezas.size(), "la nueva no se vende hasta tener precio");
        surtir("20", 1200, 21000);
        catalogo.recargar();
        assertTrue(catalogo.buscar(GALLETA, 20).stream().anyMatch(x -> x.nombre().endsWith("Caja 20")));
    }
}
