package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.PagoAlmacen;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.CreditoService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.InventarioInicialService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.ReportesService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Deuda que ve la tienda, ganancia separada, cancelar lo que ya no se vende e inventario inicial. */
class CuatroCosasDelMaestroTest extends EscenarioBase {

    private ProductoCatalogo pieza;
    private ReportesService.Reparto antes;

    @BeforeEach
    void preparar() {
        pieza = alta("Pieza del ejemplo");
        antes = reparto();
    }

    private ProductoCatalogo alta(String nombre) {
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Prueba", null, null, null, Unidad.PZA, false,
                Disponibilidad.REGULAR, null, List.of(new Presentacion(null, null, "Pieza", false, BigDecimal.ONE, null, true,
                true, BigDecimal.ZERO)), List.of(), new BigDecimal("1000"), null, null), administrador);
        return catalogoAdmin(nombre);
    }

    private static InventarioInicialService.Linea linea(ProductoCatalogo p, String cantidad, long costo, long precio) {
        return new InventarioInicialService.Linea(p, new BigDecimal(cantidad), costo,
                precio == 0 ? Map.of() : Map.of(p.principal().id(), precio), null);
    }

    /** Costó $100, el almacén se la da a la tienda en $110 y ella la vende en $140. */
    private String surtir(String cantidad) {
        if (existencia(pieza.id(), almacen.id()).signum() == 0) {
            admin.inventarioInicial().registrar(almacen, List.of(linea(pieza, "100", 10000, 0)), administrador);
        }
        String surtido = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(
                pieza, new BigDecimal(cantidad), Map.of(pieza.principal().id(), 14000L))), null, administrador, null).resumen().id();
        long interno = new BigDecimal(cantidad).longValueExact() * 11000;
        db.con(c -> c.createStatement().executeUpdate("UPDATE surtido_detalle SET importe_interno_centavos = " + interno
                + " WHERE surtido_id = '" + surtido + "'"));
        db.con(c -> c.createStatement().executeUpdate("UPDATE surtidos SET total_interno_centavos = " + interno
                + " WHERE id = '" + surtido + "'"));
        return surtido;
    }

    private void recibir(String surtido, String bien) {
        String linea = admin.recepciones().porRecibir(surtido).lineas().getFirst().surtidoDetalleId();
        admin.recepciones().recibir(Ids.nuevo(), surtido, List.of(new RecepcionSurtidoService.LineaRecibida(linea,
                new BigDecimal(bien), null, BigDecimal.ZERO)), null, supervisor);
    }

    private ReportesService.Reparto reparto() {
        return admin.reportes().quienGana(administrador, YearMonth.now()).stream()
                .filter(r -> r.sucursal().id().equals(matriz.id())).findFirst().orElseThrow();
    }

    private void gano(long tienda, long almacen) {
        ReportesService.Reparto r = reparto();
        assertEquals(almacen, r.almacen() - antes.almacen(), "almacén");
        assertEquals(tienda, r.tienda() - antes.tienda(), "tienda");
        assertEquals(tienda + almacen, r.ganancia() - antes.ganancia(), "juntos");
    }

    private Producto enCaja() {
        return articulo(pieza.nombre());
    }

    // ------------------------------------------------------------------ ganancia

    @Test
    void elAlmacenGanaDiezYLaTiendaTreinta() {
        recibir(surtir("10"), "10");
        gano(0, 0); // recibir no es vender
        assertEquals(10000, reparto().recibido() - antes.recibido());
        Turno turno = caja.abrir(cajero, 0);
        vender(turno, enCaja(), "1");
        gano(3000, 1000);
        vender(turno, enCaja(), "3");
        gano(12000, 4000);
        assertEquals(60000, numero("SELECT CAST(SUM(m.cantidad * l.costo_unitario_centavos) AS INTEGER) FROM movimientos_inventario m"
                + " JOIN lotes l ON l.id = m.lote_id WHERE m.producto_id = '" + pieza.id() + "' AND m.sucursal_id = '"
                + matriz.id() + "'"));
    }

    @Test
    void laVentaCanceladaNoLeDejaNadaANadie() {
        recibir(surtir("10"), "10");
        Turno turno = caja.abrir(cajero, 0);
        Ticket t = vender(turno, enCaja(), "2");
        ventas.cancelar(t.ventaId(), turno, cajero.usuario(), supervisor, "Prueba");
        gano(0, 0);
    }

    @Test
    void loQueSePierdeEnLaTiendaLoPagaLaTienda() {
        recibir(surtir("10"), "10");
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), matriz, pieza, AjusteService.Motivo.CADUCIDAD, new BigDecimal("-2"), null, null,
                "Prueba", administrador);
        gano(-22000, 2000);
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), matriz, pieza, AjusteService.Motivo.FALTANTE, new BigDecimal("-3"), null, null,
                "Prueba", administrador);
        gano(-55000, 5000);
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), matriz, pieza, AjusteService.Motivo.SOBRANTE, new BigDecimal("3"), null, null,
                "Aparecieron", administrador);
        gano(-22000, 2000);
    }

    @Test
    void loDelCaminoEsDeQuienLoPago() {
        recibir(surtir("10"), "8");
        gano(0, 0);
        var falta = admin.recepciones().diferencias(true, administrador).getFirst();
        admin.recepciones().aclarar(Ids.nuevo(), falta, RecepcionSurtidoService.Decision.PERDIDA, true, null, administrador);
        gano(0, -20000);
        recibir(surtir("10"), "9");
        falta = admin.recepciones().diferencias(true, administrador).getFirst();
        admin.recepciones().aclarar(Ids.nuevo(), falta, RecepcionSurtidoService.Decision.PERDIDA, false, null, administrador);
        gano(-11000, -19000);
    }

    @Test
    void loDanadoQueRegresaEsDeQuienLoAbsorbe() {
        recibir(surtir("10"), "10");
        admin.devolucionesSucursal().registrar(Ids.nuevo(), matriz, List.of(new DevolucionSucursalService.Linea(pieza,
                new BigDecimal("2"), DevolucionService.EstadoProducto.DANADO)), "Prueba", true, administrador);
        gano(0, -20000);
        admin.devolucionesSucursal().registrar(Ids.nuevo(), matriz, List.of(new DevolucionSucursalService.Linea(pieza,
                BigDecimal.ONE, DevolucionService.EstadoProducto.DANADO), new DevolucionSucursalService.Linea(pieza,
                BigDecimal.ONE, DevolucionService.EstadoProducto.VENDIBLE)), "Prueba", false, administrador);
        gano(-11000, -19000);
    }

    @Test
    void laGananciaSeparadaSoloLaVeElAdministrador() {
        assertThrows(IllegalStateException.class, () -> admin.reportes().quienGana(supervisor, YearMonth.now()));
    }

    // ------------------------------------------------------------------ cancelar

    @Test
    void loQueYaNoSeVendeQuedaComoMermaYLoDemasRegresa() {
        ProductoCatalogo otra = alta("Otra pieza");
        admin.inventarioInicial().registrar(matriz, List.of(linea(pieza, "10", 10000, 14000), linea(otra, "10", 5000, 8000)),
                administrador);
        Turno turno = caja.abrir(cajero, 0);
        Ticket t = vender(turno, List.of(new VentaService.Renglon(enCaja(), new BigDecimal("2")),
                new VentaService.Renglon(articulo("Otra pieza"), new BigDecimal("3"))));
        assertEquals(Set.of("Pieza del ejemplo", "Otra pieza"), Set.copyOf(ventas.productosDeVenta(t.ventaId()).stream()
                .map(x -> x.nombre()).toList()));
        ventas.cancelar(t.ventaId(), turno, cajero.usuario(), supervisor, "Llegó roto", Set.of(pieza.id()));
        assertTrue(consultar("SELECT descripcion FROM bitacora WHERE accion = 'VENTA_CANCELADA'").contains("no regresó: Pieza del ejemplo"));
        mismo("8", existencia(pieza.id(), matriz.id()));
        mismo("10", existencia(otra.id(), matriz.id()));
        assertEquals(20000, numero("SELECT SUM(costo_centavos) FROM mermas WHERE producto_id = '" + pieza.id() + "'"));
        assertEquals(1, numero("SELECT COUNT(*) FROM mermas WHERE producto_id = '" + pieza.id() + "'"));
        assertEquals(-20000, reparto().ganancia() - antes.ganancia());
        assertEquals(0, caja.resumen(turno).efectivoEsperado());
        assertThrows(IllegalStateException.class, () -> ventas.cancelar(t.ventaId(), turno, cajero.usuario(), supervisor,
                "Otra vez", Set.of(pieza.id())));
    }

    @Test
    void siElProductoNoEsDeLaVentaNoSeCancelaNada() {
        admin.inventarioInicial().registrar(matriz, List.of(linea(pieza, "10", 10000, 14000)), administrador);
        Turno turno = caja.abrir(cajero, 0);
        Ticket t = vender(turno, enCaja(), "2");
        assertThrows(IllegalArgumentException.class, () -> ventas.cancelar(t.ventaId(), turno, cajero.usuario(), supervisor,
                "Prueba", Set.of("otro")));
        mismo("8", existencia(pieza.id(), matriz.id()));
        assertEquals("COMPLETADA", consultar("SELECT estado FROM ventas WHERE id = '" + t.ventaId() + "'"));
    }

    // ------------------------------------------------------------------ deuda

    @Test
    void laTiendaVeLoQueDebeYLoQueYaMando() {
        recibir(surtir("10"), "10");
        surtir("2");
        Turno turno = caja.abrir(cajero, 100000);
        long debia = admin.credito().saldo(matriz.id());
        String folio = caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, 50000, PagoAlmacen.CONCEPTO,
                cajero.usuario(), supervisor);
        assertNotNull(folio);
        assertEquals(folio, consultar("SELECT folio FROM bitacora WHERE accion = 'MOVIMIENTO_CAJA' ORDER BY rowid DESC LIMIT 1"));
        assertEquals(new CreditoService.Cuenta(debia, 22000, 50000), admin.credito().cuenta(matriz.id(), supervisor));
        admin.credito().confirmar(admin.credito().porConfirmar(List.of(matriz), administrador).getFirst(), administrador);
        assertEquals(new CreditoService.Cuenta(debia - 50000, 22000, 0), admin.credito().cuenta(matriz.id(), supervisor));
    }

    @Test
    void elCajeroYLosDeOtraTiendaNoVenLaDeuda() {
        assertThrows(IllegalStateException.class, () -> admin.credito().cuenta(matriz.id(), cajero.usuario()));
        assertThrows(IllegalStateException.class, () -> admin.credito().cuenta(almacen.id(), supervisor));
    }

    // ------------------------------------------------------------------ inventario inicial

    @Test
    void loQueYaTeniaEntraSinCompraNiDeudaYSeVende() {
        long debia = admin.credito().saldo(matriz.id());
        long compras = numero("SELECT COUNT(*) FROM compras");
        String folio = admin.inventarioInicial().registrar(matriz, List.of(new InventarioInicialService.Linea(pieza,
                new BigDecimal("5"), 10000, Map.of(pieza.principal().id(), 14000L), LocalDate.now().plusDays(20))), administrador);
        assertNotNull(folio);
        mismo("5", existencia(pieza.id(), matriz.id()));
        assertEquals(debia, admin.credito().saldo(matriz.id()));
        assertEquals(compras, numero("SELECT COUNT(*) FROM compras"));
        assertEquals("INICIAL", consultar("SELECT origen FROM lotes WHERE producto_id = '" + pieza.id() + "'"));
        assertEquals(LocalDate.now().plusDays(20).toString(), consultar("SELECT caduca_el FROM caducidades_lote WHERE id ="
                + " (SELECT id FROM lotes WHERE producto_id = '" + pieza.id() + "')"));
        assertEquals(14000, vender(caja.abrir(cajero, 0), enCaja(), "1").totalCentavos());
        gano(4000, 0); // no se la dio el almacén: todo es de la tienda
    }

    @Test
    void siEmpiezaConMenosDeSuMinimoSePideSolo() {
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO limites_sucursal (id, sucursal_id, producto_id, minimo, maximo, creado_en,"
                + " actualizado_en) VALUES ('lim', '" + matriz.id() + "', '" + pieza.id() + "', 5, 20, '2026-01-01T00:00:00.000Z', '2026-01-01T00:00:00.000Z')"));
        cargar(matriz, linea(pieza, "3", 10000, 14000));
        assertEquals(17, numero("SELECT CAST(cantidad_sugerida AS INTEGER) FROM ordenes_reabastecimiento WHERE producto_id = '"
                + pieza.id() + "' AND estado = 'PENDIENTE'"));
    }

    @Test
    void aUnCamionNoSeLeCargaInventarioInicial() {
        db.con(c -> c.createStatement().executeUpdate("UPDATE sucursales SET tipo = 'RUTA' WHERE id = '" + matriz.id() + "'"));
        assertThrows(IllegalArgumentException.class, () -> cargar(matriz, linea(pieza, "3", 10000, 14000)));
    }

    @Test
    void cadaProductoEntraUnaSolaVezPorLugar() {
        admin.inventarioInicial().registrar(almacen, List.of(linea(pieza, "5", 10000, 0)), administrador);
        assertTrue(admin.inventarioInicial().sugerencia(almacen, pieza.id()).yaTiene());
        var enTienda = admin.inventarioInicial().sugerencia(matriz, pieza.id());
        assertEquals(10000, enTienda.costoCentavos());
        assertThrows(IllegalStateException.class, () -> admin.inventarioInicial().registrar(almacen,
                List.of(linea(pieza, "5", 10000, 0)), administrador));
        mismo("5", existencia(pieza.id(), almacen.id()));
        admin.inventarioInicial().registrar(matriz, List.of(linea(pieza, "2", 10000, 14000)), administrador);
        mismo("2", existencia(pieza.id(), matriz.id()));
    }

    @Test
    void siUnRenglonEstaMalNoEntraNinguno() {
        ProductoCatalogo otra = alta("Otra pieza");
        admin.inventarioInicial().registrar(almacen, List.of(linea(otra, "1", 100, 0)), administrador);
        assertThrows(IllegalStateException.class, () -> admin.inventarioInicial().registrar(almacen,
                List.of(linea(pieza, "5", 10000, 0), linea(otra, "5", 100, 0)), administrador));
        mismo("0", existencia(pieza.id(), almacen.id()));
        for (Runnable mal : List.<Runnable>of(() -> cargar(matriz, linea(pieza, "5", 10000, 0)),
                () -> cargar(almacen, linea(pieza, "0", 10000, 0)), () -> cargar(almacen, linea(pieza, "5", 0, 0)),
                () -> cargar(null, linea(pieza, "5", 10000, 0)))) {
            assertThrows(IllegalArgumentException.class, mal::run);
        }
        assertThrows(IllegalStateException.class, () -> admin.inventarioInicial().registrar(matriz,
                List.of(linea(pieza, "5", 10000, 14000)), supervisor));
    }

    private void cargar(Sucursal lugar, InventarioInicialService.Linea linea) {
        admin.inventarioInicial().registrar(lugar, List.of(linea), administrador);
    }
}
