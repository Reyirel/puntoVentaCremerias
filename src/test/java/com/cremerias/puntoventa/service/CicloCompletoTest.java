package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.ResumenTurno;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.ComisionService;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.ReportesService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Un día completo del negocio con cuentas hechas a mano: dar de alta, comprar, surtir, recibir con faltante, vender, cancelar,
 * devolver, retirar, cortar y mandar a otra tienda. Al final, la mercancía, el dinero y todos los reportes deben coincidir.
 */
class CicloCompletoTest extends EscenarioBase {

    private ProductoCatalogo alta(String nombre, Unidad unidad, List<Presentacion> presentaciones, String gramos) {
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Prueba", null, null, null, unidad, false,
                Disponibilidad.REGULAR, null, presentaciones, List.of(), new BigDecimal(gramos), null, null), administrador);
        return catalogoAdmin(nombre);
    }

    private SurtidoService.Linea linea(ProductoCatalogo p, String cantidad, Map<String, Long> porNombre) {
        return new SurtidoService.Linea(p, new BigDecimal(cantidad),
                p.presentaciones().stream().collect(Collectors.toMap(Presentacion::id, x -> porNombre.get(x.nombre()))));
    }

    @Test
    void delAltaAlCorteTodoCoincide() {
        LocalDate hoy = LocalDate.now();
        admin.sucursales().guardar(null, "SUR", "Cremería Sur", null, null, administrador);
        Sucursal sur = admin.sucursales().listar().stream().filter(s -> "SUR".equals(s.codigo())).findFirst().orElseThrow();
        ProductoCatalogo queso = alta("Queso de prueba", Unidad.KG,
                List.of(new Presentacion(null, null, "Kilo", true, BigDecimal.ONE, null, true, true)), "1000");
        ProductoCatalogo crema = alta("Crema de prueba", Unidad.PZA,
                List.of(new Presentacion(null, null, "Pieza", false, BigDecimal.ONE, null, true, true),
                        new Presentacion(null, null, "Caja 12", false, new BigDecimal("12"), null, false, true)), "450");

        // Compra: 20 kg a $100 y 48 piezas a $20.
        admin.compras().guardarProveedor(null, "Proveedor", null, null, null, null, administrador);
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().getFirst(), "F-1", hoy, List.of(
                new CompraService.Linea(queso, null, new BigDecimal("20"), BigDecimal.ZERO, 100_00),
                new CompraService.Linea(crema, null, new BigDecimal("48"), BigDecimal.ZERO, 20_00)), null, administrador);

        // Surtido a crédito: 10 kg y 24 piezas. Llegan 9.5 kg; el medio kilo regresa al almacén y se le perdona.
        String surtido = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(
                linea(queso, "10", Map.of("Kilo", 150_00L)),
                linea(crema, "24", Map.of("Pieza", 30_00L, "Caja 12", 330_00L))), null, administrador, null).resumen().id();
        assertEquals(1480_00, admin.credito().saldos(List.of(matriz)).getFirst().enCamino());
        assertEquals(0, admin.credito().saldo(matriz.id()));
        admin.recepciones().recibir(Ids.nuevo(), surtido, admin.recepciones().porRecibir(surtido).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(),
                        l.productoId().equals(queso.id()) ? new BigDecimal("9.5") : l.enviada())).toList(), null, supervisor);
        admin.recepciones().aclarar(Ids.nuevo(), admin.recepciones().diferencias(true, administrador).getFirst(),
                RecepcionSurtidoService.Decision.REINGRESO_ALMACEN, true, null, administrador);
        assertEquals(1430_00, admin.credito().saldo(matriz.id()));

        // Caja: $500 de cambio. Se vende $630, $90 y $150; esta última se cancela.
        Turno turno = caja.abrir(cajero, 500_00);
        Ticket uno = vender(turno, List.of(new VentaService.Renglon(articulo("Queso de prueba"), new BigDecimal("2")),
                new VentaService.Renglon(articulo("Crema de prueba · Caja 12"), BigDecimal.ONE)));
        assertEquals(630_00, uno.totalCentavos());
        Ticket dos = vender(turno, articulo("Crema de prueba"), "3");
        assertEquals(90_00, dos.totalCentavos());
        Ticket tres = vender(turno, articulo("Queso de prueba"), "1");
        ventas.cancelar(tres.ventaId(), turno, cajero.usuario(), supervisor, "El cliente no se lo llevó");
        DevolucionService devoluciones = new DevolucionService(db, dispositivo);
        devoluciones.registrar(Ids.nuevo(), dos.ventaId(), List.of(new DevolucionService.LineaDevolucion(
                        devoluciones.venta(dos.ventaId()).renglones().getFirst().ventaDetalleId(), BigDecimal.ONE,
                        DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "No lo quiso", turno, cajero.usuario(), supervisor);
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, 100_00, "Retiro", cajero.usuario(), supervisor);

        // 500 + 630 + 90 − 30 − 100
        assertEquals(1090_00, caja.resumen(turno).efectivoEsperado());
        ResumenTurno corte = caja.cerrar(turno, 1090_00, null, cajero.usuario());
        assertEquals(690_00, corte.ventaNeta());

        // A la otra tienda: 4 piezas con su deuda.
        admin.traslados().enviar(Ids.nuevo(), matriz, sur, List.of(new TrasladoService.Linea(crema, new BigDecimal("4"))), true,
                administrador);
        String enviado = admin.recepciones().pendientes(sur.id(), administrador).getFirst().surtidoId();
        admin.recepciones().recibir(Ids.nuevo(), enviado, admin.recepciones().porRecibir(enviado).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
        assertEquals(1350_00, admin.credito().saldo(matriz.id()));
        assertEquals(80_00, admin.credito().saldo(sur.id()));

        // Mercancía: 20 kg = 10.5 + 7.5 + 2 vendidos; 48 piezas = 24 + 6 + 4 + 14 vendidas.
        mismo("10.5", existencia(queso.id(), almacen.id()));
        mismo("7.5", existencia(queso.id(), matriz.id()));
        mismo("24", existencia(crema.id(), almacen.id()));
        mismo("6", existencia(crema.id(), matriz.id()));
        mismo("4", existencia(crema.id(), sur.id()));

        // Dinero: vendió $690, costó $480 (2 kg y 14 piezas) y quedaron $210. Igual en cada pantalla.
        var tickets = ventas.listar(matriz.id(), hoy, hoy, administrador);
        assertEquals(690_00, tickets.stream().filter(v -> !v.cancelada()).mapToLong(VentaService.Registro::netoCentavos).sum());
        assertEquals(210_00, tickets.stream().filter(v -> !v.cancelada()).mapToLong(VentaService.Registro::gananciaCentavos).sum());
        IndicadoresService indicadores = new IndicadoresService(db, dispositivo, admin.gastos(), admin.nomina(), admin.credito());
        var resumen = indicadores.calcular(administrador, matriz.id(), hoy, hoy);
        assertEquals(690_00, resumen.ventaNeta());
        assertEquals(480_00, resumen.costoVenta());
        assertEquals(210_00, resumen.utilidadBruta());
        assertEquals(690_00, indicadores.ventaPorDia(administrador, matriz.id(), hoy, hoy).stream()
                .mapToLong(IndicadoresService.VentaDia::totalCentavos).sum());
        assertEquals(690_00, indicadores.calcularConsolidado(administrador, List.of(matriz), hoy, hoy).getFirst().ventaNeta());
        var cierre = admin.reportes().cierreDelMes(administrador, hoy).stream()
                .filter(c -> c.sucursal().id().equals(matriz.id())).findFirst().orElseThrow();
        assertEquals(690_00, cierre.vendido());
        assertEquals(690_00, admin.reportes().comparar(administrador, YearMonth.now(), ReportesService.Contra.ANIO_PASADO,
                        LocalDateTime.now()).stream().filter(c -> c.sucursal().id().equals(matriz.id())).findFirst().orElseThrow().ahora());
        admin.comisiones().guardar(ComisionService.Regla.porGanancia(null, null, "Diez", BigDecimal.TEN, null, null,
                ComisionService.Periodo.DIARIO, null, null, null, null, true), administrador);
        var pago = admin.comisiones().compararPagos(YearMonth.now(), administrador).getFirst();
        assertEquals(690_00, pago.vendio());
        assertEquals(210_00, pago.ganancia());
        assertEquals(21_00, pago.comision());
    }

    @Test
    void loDeshabilitadoConMercanciaNoSePierdeDeVista() {
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        admin.productos().cambiarActivo(leche, false, administrador);
        ProductoCatalogo apagada = catalogoAdmin("Leche entera 1 L");
        BigDecimal habia = existencia(leche.id(), matriz.id());
        assertEquals(1, habia.signum());
        assertEquals(1, new InventarioSucursalService(db).listar(matriz.id()).stream()
                .filter(f -> f.producto().id().equals(leche.id()) && !f.porReabastecer()).count());
        assertEquals(1, admin.productos().conMercanciaOActivos().stream().filter(p -> p.id().equals(leche.id())).count());
        admin.devolucionesSucursal().registrar(Ids.nuevo(), matriz, List.of(new DevolucionSucursalService.Linea(apagada, habia,
                DevolucionService.EstadoProducto.VENDIBLE)), "Ya no se vende", true, administrador);
        mismo("0", existencia(leche.id(), matriz.id()));
        assertEquals(0, new InventarioSucursalService(db).listar(matriz.id()).stream()
                .filter(f -> f.producto().id().equals(leche.id())).count());
    }

    @Test
    void unCeroDeMasNoSeGuarda() {
        LocalDate lunes = hoyLunes();
        assertThrows(IllegalArgumentException.class, () -> admin.nomina().guardar(administrador, matriz.id(),
                cajero.usuario().id(), lunes, 999_999_999_00L, 0));
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 2_000_00, 300_00);
        assertThrows(IllegalArgumentException.class, () -> alta("Pesadísimo", Unidad.PZA,
                List.of(new Presentacion(null, null, "Pieza", false, BigDecimal.ONE, null, true, true)), "999999999"));
    }

    private static LocalDate hoyLunes() {
        return LocalDate.now().with(java.time.DayOfWeek.MONDAY);
    }
}
