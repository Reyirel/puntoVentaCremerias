package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Escala;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.repository.IndicadoresRepository;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La merma que el chofer apuntó por error y los precios o productos que se quitaron sin querer se recuperan. */
class DeshacerMermaYPreciosTest extends EscenarioBase {

    private AjusteService ajustes;

    @org.junit.jupiter.api.BeforeEach
    void servicios() {
        ajustes = new AjusteService(db, "caja-prueba");
    }

    /** Como llega de la nube: la tienda es un camión y lo que no alcanzó en sus entradas viene sin entrada. */
    private String mermaDelChofer(ProductoCatalogo p, String fecha, String deLaEntrada, String sinEntrada) {
        String id = Ids.nuevo();
        db.con(c -> {
            var s = c.createStatement();
            s.executeUpdate("UPDATE sucursales SET tipo = 'RUTA' WHERE id = '" + matriz.id() + "'");
            BigDecimal todo = new BigDecimal(deLaEntrada).add(new BigDecimal(sinEntrada));
            s.executeUpdate("INSERT INTO mermas (id, folio, producto_id, sucursal_id, cantidad, costo_centavos, motivo, usuario_id, fecha)"
                    + " VALUES ('" + id + "', 'R-" + id + "', '" + p.id() + "', '" + matriz.id() + "', " + todo
                    + ", 5000, 'Se aplastó', '" + administrador.id() + "', '" + fecha + "')");
            String lote = "(SELECT id FROM lotes WHERE producto_id = '" + p.id() + "' AND sucursal_id = '" + matriz.id() + "' LIMIT 1)";
            for (String[] m : new String[][]{{lote, deLaEntrada}, {"NULL", sinEntrada}}) {
                if (new BigDecimal(m[1]).signum() > 0) {
                    s.executeUpdate("INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, lote_id, tipo, cantidad,"
                            + " referencia_id, fecha) VALUES ('" + Ids.nuevo() + "', '" + p.id() + "', '" + matriz.id() + "', " + m[0]
                            + ", 'MERMA', -" + m[1] + ", '" + id + "', '" + fecha + "')");
                }
            }
            return null;
        });
        return id;
    }

    @Test
    void laMermaQueElChoferApuntoPorErrorVuelveAlCamionYNoQuedaComoPerdida() {
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        Instant hoy = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant();
        var indicadores = new IndicadoresRepository();
        BigDecimal antes = existencia(queso.id(), matriz.id());
        String temprano = Tiempo.formatear(Instant.now().minusMillis(5000));
        String primera = mermaDelChofer(queso, temprano, "1.5", "0.5");
        String segunda = mermaDelChofer(queso, Tiempo.ahora(), "0.25", "0");
        assertEquals(10000L, (long) db.con(c -> indicadores.mermasCentavos(c, matriz.id(), hoy, hoy.plusSeconds(200_000))));

        assertThrows(IllegalStateException.class, () -> ajustes.deshacerMerma(segunda, supervisor));
        String folio = ajustes.deshacerMerma(segunda, administrador);
        assertEquals(folio, ajustes.deshacerMerma(segunda, administrador)); // dos veces seguidas es una
        assertEquals(Set.of(segunda), ajustes.mermasDeshechas(List.of(primera, segunda)));
        ajustes.deshacerMerma(primera, administrador); // haber deshecho otra no estorba

        assertEquals(0, antes.compareTo(existencia(queso.id(), matriz.id())));
        assertEquals(0L, (long) db.con(c -> indicadores.mermasCentavos(c, matriz.id(), hoy, hoy.plusSeconds(200_000))));
        assertEquals(0L, (long) db.con(c -> indicadores.gananciaAlmacen(c, matriz.id(), hoy, hoy.plusSeconds(200_000))));
        assertTrue(ajustes.listar(matriz.id(), LocalDate.now(), LocalDate.now(), administrador).isEmpty());
    }

    @Test
    void laMermaNoSeDeshaceSiYaSeContoElCamionNiSiEsDeUnaVenta() {
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        String id = mermaDelChofer(queso, Tiempo.formatear(Instant.now().minusMillis(5000)), "1", "0");
        admin.conteos().anotar(matriz, queso, existencia(queso.id(), matriz.id()), BigDecimal.ZERO, administrador);
        assertThrows(IllegalStateException.class, () -> ajustes.deshacerMerma(id, administrador));

        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        String deTienda = mermaDelChofer(leche, Tiempo.ahora(), "1", "0");
        db.con(c -> c.createStatement().executeUpdate("UPDATE sucursales SET tipo = 'TIENDA' WHERE id = '" + matriz.id() + "'"));
        assertThrows(IllegalStateException.class, () -> ajustes.deshacerMerma(deTienda, administrador));
    }

    @Test
    void laGananciaYElMayoreoQuitadosPorErrorVuelvenIguales() {
        ProductoCatalogo refresco = catalogoAdmin("Refresco de cola 600 ml");
        PreciosService precios = admin.precios();
        precios.guardarRegla(new PreciosService.DatosRegla(null, ReglaPrecio.Canal.PUBLICO, ReglaPrecio.Tipo.RECARGO_COSTO,
                new BigDecimal("50"), null, refresco.id(), null, null, LocalDate.now(), null, null), administrador);
        ReglaPrecio regla = precios.reglas().stream().filter(r -> refresco.id().equals(r.productoId())).findFirst().orElseThrow();
        precios.desactivarRegla(regla, administrador);
        assertTrue(precios.reglas().stream().noneMatch(r -> r.id().equals(regla.id()) && r.activo()));
        assertThrows(IllegalStateException.class, () -> precios.reactivarRegla(regla, supervisor));
        precios.reactivarRegla(regla, administrador);
        assertEquals(regla, precios.reglas().stream().filter(r -> r.id().equals(regla.id())).findFirst().orElseThrow());

        precios.guardarEscala(new PreciosService.DatosEscala(refresco.id(), null, null, Escala.Nivel.MAYOREO, new BigDecimal("12"),
                Escala.Tipo.DESCUENTO_PCT, new BigDecimal("15"), null, LocalDate.now().minusDays(1), null), administrador);
        Escala escala = precios.escalas().stream().filter(e -> refresco.id().equals(e.productoId())).findFirst().orElseThrow();
        precios.desactivarEscala(escala, administrador);
        assertTrue(precios.escalas().stream().noneMatch(e -> e.id().equals(escala.id()) && e.activo()));
        precios.reactivarEscala(escala, administrador);
        assertEquals(escala, precios.escalas().stream().filter(e -> e.id().equals(escala.id())).findFirst().orElseThrow());
        var turno = caja.abrir(cajero, 0);
        assertEquals(20400, vender(turno, articulo("Refresco de cola 600 ml"), "12").totalCentavos());
    }

    @Test
    void elProductoEliminadoPorErrorVuelveConSusCodigos() {
        var pieza = List.of(new com.cremerias.puntoventa.model.Presentacion(null, null, "Pieza", false, BigDecimal.ONE, "7501234567893",
                true, true));
        admin.productos().guardar(new com.cremerias.puntoventa.service.admin.ProductoAdminService.Datos(null, "Yogurt de prueba", "Lácteos",
                null, "YOG9", null, com.cremerias.puntoventa.model.Unidad.PZA, false, com.cremerias.puntoventa.model.Disponibilidad.REGULAR,
                null, pieza, List.of(), new BigDecimal("100"), null, null), administrador);
        ProductoCatalogo antes = catalogoAdmin("Yogurt de prueba");
        admin.productos().eliminar(antes, administrador);
        assertFalse(admin.productos().listar().stream().anyMatch(p -> p.id().equals(antes.id())));
        assertThrows(IllegalStateException.class, () -> admin.productos().restaurar(antes, supervisor));
        admin.productos().restaurar(antes, administrador);
        assertEquals(antes, catalogoAdmin("Yogurt de prueba"));
    }
}
