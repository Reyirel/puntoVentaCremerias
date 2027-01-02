package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Las fallas medianas que encontró la prueba completa del sistema: cada una se repite aquí para que no regrese. */
class ArreglosMedianosTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private final LocalDate hoy = LocalDate.now();

    private void ejecutar(String sql) {
        Candados.sin(db, c -> c.createStatement().executeUpdate(sql));
    }

    private Sucursal norte() {
        admin.sucursales().guardar(null, "NTE", "Cremería Norte", null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> "NTE".equals(s.codigo())).findFirst().orElseThrow();
    }

    private CompraService.Proveedor lala() {
        if (admin.compras().proveedores().isEmpty()) {
            admin.compras().guardarProveedor(null, "Lala", null, null, null, null, administrador);
        }
        return admin.compras().proveedores().getFirst();
    }

    private CompraService.Detalle comprar(String documento, CompraService.Linea linea) {
        return admin.compras().registrar(Ids.nuevo(), lala(), documento, hoy, List.of(linea), null, administrador);
    }

    private static CompraService.Linea linea(ProductoCatalogo p, String pagada, String regalada, long costo) {
        return new CompraService.Linea(p, null, new BigDecimal(pagada), new BigDecimal(regalada), costo);
    }

    /** Deja a la tienda solo con dos entradas: una caducada y otra que caduca después. Devuelve cuántas quedaron de cada una. */
    private void dejarCaducadoYBueno(ProductoCatalogo p, Sucursal s, String caducado, String bueno, LocalDate vence) {
        ejecutar("DELETE FROM movimientos_inventario WHERE sucursal_id = '" + s.id() + "' AND producto_id = '" + p.id() + "'");
        String a = lote(p, s, caducado);
        String b = lote(p, s, bueno);
        admin.caducidades().poner(administrador, a, hoy.minusDays(2));
        admin.caducidades().poner(administrador, b, vence);
    }

    private String lote(ProductoCatalogo p, Sucursal s, String cantidad) {
        return db.enTransaccion(c -> {
            var lotes = new com.cremerias.puntoventa.repository.LoteRepository();
            String id = lotes.insertar(c, "L", p.id(), s.id(), "ENTRADA", null, new BigDecimal(cantidad), 1000,
                    administrador.id());
            new com.cremerias.puntoventa.repository.InventarioRepository().registrar(c, p.id(), s.id(), id, "ENTRADA",
                    new BigDecimal(cantidad), null, administrador.id(), null);
            return id;
        });
    }

    private void devolver(Sucursal de, ProductoCatalogo p, String cantidad, EstadoProducto estado) {
        admin.devolucionesSucursal().registrar(Ids.nuevo(), de, List.of(new DevolucionSucursalService.Linea(p,
                new BigDecimal(cantidad), estado)), "Prueba", true, administrador);
    }

    // ---------------------------------------------------------------- caducados

    @Test
    void loBuenoQueRegresaNoSaleDeLoCaducadoNiHeredaSuFecha() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        dejarCaducadoYBueno(leche, matriz, "5", "8", hoy.plusDays(20));
        assertThrows(IllegalStateException.class, () -> devolver(matriz, leche, "9", EstadoProducto.VENDIBLE));
        devolver(matriz, leche, "3", EstadoProducto.VENDIBLE);
        assertEquals(hoy.plusDays(20).toString(), consultar("""
                SELECT k.caduca_el FROM devolucion_sucursal_detalle d JOIN caducidades_lote k ON k.id = d.lote_destino_id"""));
        mismo("5", admin.almacen().paraMandar(leche.id(), matriz.id()));
        devolver(matriz, leche, "5", EstadoProducto.CADUCADO);
        mismo("5", admin.almacen().paraMandar(leche.id(), matriz.id()));
        mismo("5", existencia(leche.id(), matriz.id()));
    }

    @Test
    void deUnaTiendaAOtraNoSeMandaLoCaducado() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        dejarCaducadoYBueno(leche, matriz, "5", "8", hoy.plusDays(20));
        String envio = Ids.nuevo();
        admin.traslados().enviar(envio, matriz, norte, List.of(new TrasladoService.Linea(leche, new BigDecimal("8"))), false,
                administrador);
        mismo("5", existencia(leche.id(), matriz.id()));
        assertThrows(IllegalStateException.class, () -> admin.traslados().enviar(Ids.nuevo(), matriz, norte,
                List.of(new TrasladoService.Linea(leche, BigDecimal.ONE)), false, administrador));
    }

    @Test
    void loCaducadoNoCuentaComoQueQueda() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        dejarCaducadoYBueno(leche, matriz, "50", "2", hoy.plusDays(20));
        mismo("2", db.con(c -> new com.cremerias.puntoventa.repository.LoteRepository()
                .existenciaVigente(c, leche.id(), matriz.id())));
        ejecutar("DELETE FROM limites_sucursal WHERE producto_id = '" + leche.id() + "'");
        ejecutar("INSERT INTO limites_sucursal (id, sucursal_id, producto_id, minimo, maximo, creado_en, actualizado_en) VALUES ('"
                + Ids.nuevo() + "', '" + matriz.id() + "', '" + leche.id() + "', 10, 30, '2026-01-01', '2026-01-01')");
        var bajo = new InventarioSucursalService(db).enMinimo(matriz.id()).stream()
                .filter(b -> b.productoId().equals(leche.id())).findFirst().orElseThrow();
        mismo("2", bajo.existencia());
    }

    // ---------------------------------------------------------------- cancelar un envío entre tiendas

    @Test
    void alCancelarUnEnvioEntreTiendasLaMercanciaYLaDeudaRegresanAQuienMandaba() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        SurtidoService.Detalle s = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(leche, new BigDecimal("10"),
                        leche.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 5000L)))), null, administrador, null);
        admin.recepciones().recibir(Ids.nuevo(), s.resumen().id(), admin.recepciones().porRecibir(s.resumen().id()).lineas()
                .stream().map(l -> new com.cremerias.puntoventa.service.admin.RecepcionSurtidoService.LineaRecibida(
                        l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
        BigDecimal enMatriz = existencia(leche.id(), matriz.id());
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        long debia = admin.credito().saldo(matriz.id());
        String envio = Ids.nuevo();
        admin.traslados().enviar(envio, matriz, norte, List.of(new TrasladoService.Linea(leche, enMatriz)), true, administrador);
        assertTrue(admin.credito().saldo(matriz.id()) < debia);
        admin.recepciones().cancelar(Ids.nuevo(), envio, "Me equivoqué", administrador);
        mismo(enMatriz.toPlainString(), existencia(leche.id(), matriz.id()));
        mismo(enAlmacen.toPlainString(), existencia(leche.id(), almacen.id()));
        mismo("0", existencia(leche.id(), norte.id()));
        assertEquals(debia, admin.credito().saldo(matriz.id()));
        assertEquals(0, admin.credito().saldo(norte.id()));
        assertEquals(1, numero("SELECT COUNT(*) FROM bitacora WHERE descripcion LIKE '%regresó a " + matriz.nombre() + "%'"));
    }

    @Test
    void cancelarUnSurtidoDelAlmacenRegresaAlAlmacenAunqueSalgaDeUnaDevolucion() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        devolver(matriz, leche, "3", EstadoProducto.VENDIBLE);
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        BigDecimal enMatriz = existencia(leche.id(), matriz.id());
        SurtidoService.Detalle s = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(leche, enAlmacen,
                        leche.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 5000L)))), null, administrador, null);
        admin.recepciones().cancelar(Ids.nuevo(), s.resumen().id(), "Me equivoqué", administrador);
        mismo(enAlmacen.toPlainString(), existencia(leche.id(), almacen.id()));
        mismo(enMatriz.toPlainString(), existencia(leche.id(), matriz.id()));
    }

    // ---------------------------------------------------------------- compras

    @Test
    void laMismaFacturaSeReconoceAunqueSeEscribaDeOtroModo() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        comprar("Factura A-1234", linea(leche, "2", "0", 1000));
        for (String igual : List.of("A-1234", "a 1234", "FACTURA A1234", "Nota: A-1234", "Folio A-1234")) {
            assertTrue(admin.compras().conDocumento(lala().id(), igual).isPresent(), igual);
        }
        assertTrue(admin.compras().conDocumento(lala().id(), "A-1235").isEmpty());
        assertTrue(admin.compras().conDocumento(lala().id(), " ").isEmpty());
    }

    @Test
    void elTotalDeLaCompraEsElDeLaFactura() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        var p = new CompraService.Linea(leche, null, new BigDecimal("1000"), BigDecimal.ZERO, 123, null, null, 123450L);
        assertEquals(123450, comprar("B-1", p).resumen().totalCentavos());
        // No sirve para meter otro precio.
        var otro = new CompraService.Linea(leche, null, new BigDecimal("10"), BigDecimal.ZERO, 100, null, null, 9900L);
        assertEquals(1000, comprar("B-2", otro).resumen().totalCentavos());
    }

    @Test
    void unaCompraDePuroRegaloNoCambiaElUltimoCosto() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        comprar("C-1", linea(leche, "10", "0", 1500));
        comprar("C-2", linea(leche, "0", "5", 0));
        assertEquals(1500, admin.compras().ultimoCosto(leche.id(), null).orElseThrow());
    }

    @Test
    void unCodigoDeBarrasEscritoComoCantidadNoEsUnaCompra() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        assertThrows(IllegalArgumentException.class, () -> comprar("D-1", linea(leche, "7501055300", "0", 1500)));
        assertThrows(IllegalArgumentException.class, () -> comprar("D-2", linea(leche, "0", "999999999", 0)));
    }

    // ---------------------------------------------------------------- dinero

    private void devolverDeVenta(com.cremerias.puntoventa.model.Ticket t, String cantidad, DevolucionService.Metodo metodo,
                                 com.cremerias.puntoventa.model.Turno turno) {
        new DevolucionService(db, dispositivo).registrar(Ids.nuevo(), t.ventaId(), List.of(
                new DevolucionService.LineaDevolucion(consultar("SELECT id FROM venta_detalle WHERE venta_id = '" + t.ventaId()
                        + "'"), new BigDecimal(cantidad), EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION, metodo,
                "No lo quiso", turno, cajero.usuario(), supervisor);
    }

    @Test
    void sinReembolsoElDineroSeQuedaTambienParaLaComision() {
        ejecutar("UPDATE lotes SET costo_unitario_centavos = 1000");
        var turno = caja.abrir(cajero, 50000);
        var t = vender(turno, articulo("Refresco de cola 600 ml"), "10");
        long vendido = t.totalCentavos();
        devolverDeVenta(t, "4", DevolucionService.Metodo.SIN_REEMBOLSO, turno);
        long ganado = vendido - 6000;
        assertEquals(ganado, ventas.listar(matriz.id(), hoy, hoy, administrador).getFirst().gananciaCentavos());
        assertEquals(ganado, ventas.gananciaEn(matriz.id(), hoy, hoy, administrador));
        admin.comisiones().guardar(com.cremerias.puntoventa.service.admin.ComisionService.Regla.porGanancia(null, null, "Todo",
                BigDecimal.TEN, null, null, com.cremerias.puntoventa.service.admin.ComisionService.Periodo.DIARIO,
                null, null, null, null, true), administrador);
        assertEquals(ganado / 10, admin.comisiones().calcular(hoy.minusDays(1), hoy.plusDays(1)).stream()
                .mapToLong(com.cremerias.puntoventa.service.admin.ComisionService.Ganada::comisionCentavos).sum());
    }

    @Test
    void elCorteDiceLoVendidoYaSinLoDevuelto() {
        var turno = caja.abrir(cajero, 50000);
        var t = vender(turno, articulo("Refresco de cola 600 ml"), "10");
        devolverDeVenta(t, "4", DevolucionService.Metodo.EFECTIVO, turno);
        caja.cerrar(turno, 50000, null, administrador);
        assertEquals(t.totalCentavos() * 6 / 10, caja.cortesDelDia(matriz.id(), hoy).getFirst().totalVendido());
    }

    @Test
    void laGananciaDeTodasEsLaSumaDeCadaTiendaHastaElCentavo() {
        ejecutar("UPDATE lotes SET costo_unitario_centavos = 1333");
        var turno = caja.abrir(cajero, 50000);
        vender(turno, articulo("Queso Oaxaca"), "0.101");
        var otra = vender(turno, articulo("Queso Oaxaca"), "0.101");
        Sucursal norte = norte();
        ejecutar("UPDATE ventas SET sucursal_id = '" + norte.id() + "' WHERE id = '" + otra.ventaId() + "'");
        long suma = ventas.gananciaEn(matriz.id(), hoy, hoy, administrador) + ventas.gananciaEn(norte.id(), hoy, hoy, administrador);
        assertEquals(suma, ventas.gananciaEn(null, hoy, hoy, administrador));
    }

    @Test
    void laDevolucionBajaLaGananciaDelDiaEnQueSeHizo() {
        ejecutar("UPDATE lotes SET costo_unitario_centavos = 1000");
        var turno = caja.abrir(cajero, 50000);
        var t = vender(turno, articulo("Refresco de cola 600 ml"), "10");
        ejecutar("UPDATE ventas SET fecha = strftime('%Y-%m-%dT%H:%M:%fZ', fecha, '-1 day') WHERE id = '" + t.ventaId() + "'");
        devolverDeVenta(t, "4", DevolucionService.Metodo.EFECTIVO, turno);
        assertEquals(t.totalCentavos() - 10000, ventas.gananciaEn(matriz.id(), hoy.minusDays(1), hoy.minusDays(1), administrador));
        assertEquals(-(t.totalCentavos() * 4 / 10 - 4000), ventas.gananciaEn(null, hoy, hoy, administrador));
        assertThrows(RuntimeException.class, () -> ventas.gananciaEn(matriz.id(), hoy, hoy, supervisor));
    }

    @Test
    void dosRentasConElMismoNombreSonDosPagos() {
        var octubre = java.time.YearMonth.of(2026, 10);
        renta(octubre, 800000);
        renta(octubre, 500000);
        var faltan = admin.gastos().fijosPorRepetir(administrador, matriz.id(), octubre.plusMonths(1));
        assertEquals(1300000, faltan.stream().mapToLong(com.cremerias.puntoventa.model.Gasto::montoCentavos).sum());
        renta(octubre.plusMonths(1), 500000);
        assertEquals(List.of(800000L), admin.gastos().fijosPorRepetir(administrador, matriz.id(), octubre.plusMonths(1)).stream()
                .map(com.cremerias.puntoventa.model.Gasto::montoCentavos).toList());
        renta(octubre.plusMonths(1), 850000); // subió: es la misma
        assertTrue(admin.gastos().fijosPorRepetir(administrador, matriz.id(), octubre.plusMonths(1)).isEmpty());
    }

    private void renta(java.time.YearMonth mes, long monto) {
        admin.gastos().guardar(new com.cremerias.puntoventa.model.Gasto(null, null, matriz.id(), mes.atDay(5)
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant(), com.cremerias.puntoventa.model.CategoriaGasto.RENTA,
                com.cremerias.puntoventa.model.TipoGasto.FIJO, "Renta", monto, null, null, null), administrador);
    }

    @Test
    void capturarElSueldoDeUnoNoDaPorPagadosALosDemas() {
        var hoy = LocalDate.of(2026, 11, 20);
        for (int dia : new int[]{2, 9}) {
            admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), LocalDate.of(2026, 11, dia), 200000, 0);
            admin.nomina().guardar(administrador, matriz.id(), supervisor.id(), LocalDate.of(2026, 11, dia), 200000, 0);
        }
        assertEquals(1200000, nominaPorPagar(hoy));
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), LocalDate.of(2026, 11, 16), 200000, 0);
        assertEquals(1000000, nominaPorPagar(hoy));
        ejecutar("UPDATE usuarios SET activo = 0 WHERE usuario = 'supervisor'");
        assertEquals(400000, nominaPorPagar(hoy));
    }

    private long nominaPorPagar(LocalDate hoy) {
        return admin.reportes().cierreDelMes(administrador, hoy).stream().filter(c -> c.sucursal().id().equals(matriz.id()))
                .findFirst().orElseThrow().nominaPorPagar();
    }

    // ---------------------------------------------------------------- documento maestro

    @Test
    void loQueAlguienDeshabilitoEnPlenaTemporadaNoSeHabilitaSolo() {
        ProductoCatalogo p = catalogoAdmin(LECHE);
        ejecutar("UPDATE productos SET disponibilidad = 'TEMPORADA', temporada_desde = '" + hoy.minusDays(5)
                + "', temporada_fin = '" + hoy.plusDays(5) + "' WHERE id = '" + p.id() + "'");
        admin.productos().cambiarActivo(catalogoAdmin(LECHE), false, administrador);
        assertEquals(0, admin.productos().revisarTemporadas());
        assertTrue(!catalogoAdmin(LECHE).activo());
        // Si lo habilita y lo vuelve a apagar el fin de temporada, la siguiente sí empieza sola.
        admin.productos().cambiarActivo(catalogoAdmin(LECHE), true, administrador);
        assertTrue(catalogoAdmin(LECHE).activo());
        ejecutar("UPDATE productos SET activo = 0 WHERE id = '" + p.id() + "'");
        assertEquals(1, admin.productos().revisarTemporadas());
        // Lo apagado a mano en una temporada anterior no detiene la de ahora.
        admin.productos().cambiarActivo(catalogoAdmin(LECHE), false, administrador);
        ejecutar("UPDATE bitacora SET fecha = '2020-01-01T00:00:00.000Z' WHERE entidad_id = '" + p.id() + "'");
        assertEquals(1, admin.productos().revisarTemporadas());
    }

    @Test
    void confirmarElMismoPagoEnDosComputadorasDejaUnSoloAbono() {
        admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(
                catalogoAdmin(LECHE), BigDecimal.TEN, precios(catalogoAdmin(LECHE)))), null, administrador, null);
        var turno = caja.abrir(cajero, 50000);
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, 1000,
                com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO, administrador, null);
        var pago = admin.credito().porConfirmar(List.of(matriz), administrador).getFirst();
        admin.credito().confirmar(pago, administrador);
        String aqui = consultar("SELECT id FROM movimientos_credito WHERE referencia_id = '" + pago.movimientoId() + "'");
        // La otra computadora todavía no sabe que ya se confirmó.
        ejecutar("DELETE FROM movimientos_credito WHERE referencia_id = '" + pago.movimientoId() + "'");
        admin.credito().confirmar(pago, administrador);
        assertEquals(aqui, consultar("SELECT id FROM movimientos_credito WHERE referencia_id = '" + pago.movimientoId() + "'"));
    }

    private com.cremerias.puntoventa.service.admin.CreditoService.PagoPorConfirmar pagoDeCaja(
            com.cremerias.puntoventa.model.Turno turno, long monto, String concepto) {
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, monto, concepto, administrador, null);
        return admin.credito().porConfirmar(List.of(matriz), administrador).getLast();
    }

    private void debe(Sucursal s, long monto) {
        db.enTransaccion(c -> {
            String id = java.util.UUID.randomUUID().toString();
            c.createStatement().executeUpdate("INSERT INTO movimientos_credito (id, folio, sucursal_id, tipo, monto_centavos, "
                    + "usuario_id, fecha, concepto) VALUES ('" + id + "', 'SUR-" + id + "', '" + s.id() + "', 'CARGO', " + monto
                    + ", '" + administrador.id() + "', '" + java.time.Instant.now().minus(40, java.time.temporal.ChronoUnit.DAYS)
                    + "', 'SURTIDO')");
            return null;
        });
    }

    @Test
    void unAbonoMalAnotadoSeQuitaSinBorrarse() {
        Sucursal norte = norte();
        debe(norte, 100000);
        admin.credito().abonar(norte, 50000, "Transferencia", administrador);
        var abono = admin.credito().movimientos(norte.id()).getFirst();
        assertEquals(abono.id(), admin.credito().abonoIgual(norte.id(), 50000, hoy).orElseThrow().id());
        assertTrue(admin.credito().abonoIgual(norte.id(), 50001, hoy).isEmpty());
        assertTrue(admin.credito().abonoIgual(norte.id(), 50000, hoy.minusDays(1)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> admin.credito().quitarAbono(abono.id(), " ", administrador));
        assertThrows(RuntimeException.class, () -> admin.credito().quitarAbono(abono.id(), "x", cajero.usuario()));
        admin.credito().quitarAbono(abono.id(), "Era de Sur", administrador);
        assertTrue(admin.credito().abonoIgual(norte.id(), 50000, hoy).isEmpty(), "ya se quitó");
        assertEquals(100000, admin.credito().saldo(norte.id()));
        var movimientos = admin.credito().movimientos(norte.id());
        assertEquals(3, movimientos.size());
        assertEquals(abono.id(), movimientos.getFirst().referenciaId());
        assertThrows(IllegalStateException.class, () -> admin.credito().quitarAbono(abono.id(), "Otra vez", administrador));
        assertThrows(IllegalArgumentException.class,
                () -> admin.credito().quitarAbono(movimientos.getFirst().id(), "Un cargo no", administrador));
        // Se debe la nota de antes, con sus días; no una nueva de hoy.
        var notas = admin.credito().notasPendientes(norte.id(), hoy);
        assertEquals(1, notas.size());
        assertEquals(100000, notas.getFirst().pendienteCentavos());
        assertEquals(100000, admin.credito().antiguedad(norte.id(), hoy).de31a60());
    }

    @Test
    void alQuitarElAbonoDeUnPagoDeCajaVuelveAQuedarPorConfirmar() {
        debe(matriz, 100000);
        var turno = caja.abrir(cajero, 200000);
        var pago = pagoDeCaja(turno, 30000, com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO);
        long enCaja = caja.resumen(turno).efectivoEsperado();
        for (int vez = 0; vez < 2; vez++) {
            assertEquals(70000, admin.credito().confirmar(pago, administrador).saldoNuevo());
            assertEquals(0, admin.credito().porConfirmar(List.of(matriz), administrador).size());
            assertThrows(IllegalStateException.class, () -> admin.credito().confirmar(pago, administrador));
            String abono = consultar("SELECT id FROM movimientos_credito k WHERE referencia_id = '" + pago.movimientoId()
                    + "' AND NOT EXISTS (SELECT 1 FROM movimientos_credito q WHERE q.referencia_id = k.id)");
            admin.credito().quitarAbono(abono, "Todavía no llega", administrador);
            assertEquals(100000, admin.credito().saldo(matriz.id()));
            assertEquals(1, admin.credito().porConfirmar(List.of(matriz), administrador).size());
            assertEquals(30000, admin.credito().cuenta(matriz.id(), administrador).sinConfirmar());
        }
        assertEquals(enCaja, caja.resumen(turno).efectivoEsperado()); // la caja no se mueve
        admin.credito().descartar(pago, administrador);
        assertEquals(0, admin.credito().porConfirmar(List.of(matriz), administrador).size());
    }

    @Test
    void siSeQuitaElAbonoAManoElPagoQueSeDescartoVuelveASalir() {
        debe(matriz, 200000);
        var turno = caja.abrir(cajero, 200000);
        var tiendas = List.of(matriz);
        admin.credito().abonar(matriz, 40000, "uno", administrador);
        admin.credito().abonar(matriz, 40000, "dos", administrador);
        var uno = pagoDeCaja(turno, 40000, com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO);
        admin.credito().descartar(uno, administrador);
        var dos = pagoDeCaja(turno, 40000, com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO);
        admin.credito().descartar(dos, administrador);
        assertTrue(admin.credito().porConfirmar(tiendas, administrador).isEmpty());

        admin.credito().quitarAbono(consultar("SELECT id FROM movimientos_credito WHERE nota = 'uno'"), "Error", administrador);
        var otraVez = admin.credito().porConfirmar(tiendas, administrador);
        assertEquals(1, otraVez.size(), "solo el del abono que se quitó");
        assertEquals(160000, admin.credito().saldo(matriz.id()));
        admin.credito().confirmar(otraVez.getFirst(), administrador);
        assertEquals(120000, admin.credito().saldo(matriz.id()));
        assertTrue(admin.credito().porConfirmar(tiendas, administrador).isEmpty());
    }

    @Test
    void elPagoAlAlmacenSeReconoceComoLoEscriban() {
        debe(matriz, 100000);
        var turno = caja.abrir(cajero, 200000);
        pagoDeCaja(turno, 1000, " pago al almacen ");
        pagoDeCaja(turno, 1000, "PAGO AL ALMACÉN");
        pagoDeCaja(turno, 1000, "Pago  al  Almacen");
        assertEquals(3, admin.credito().porConfirmar(List.of(matriz), administrador).size());
        assertEquals("3", consultar("SELECT COUNT(*) FROM movimientos_caja WHERE concepto = 'Pago al almacén'"));
        // Y los que ya se habían guardado así antes.
        ejecutar("UPDATE movimientos_caja SET concepto = CASE rowid % 2 WHEN 0 THEN 'PAGO AL ALMACÉN' ELSE 'pago al almacen' END "
                + "WHERE tipo = 'RETIRO'");
        assertEquals(3, admin.credito().porConfirmar(List.of(matriz), administrador).size());
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, 1000, "Pago al almacén de junto", administrador, null);
        assertEquals(3, admin.credito().porConfirmar(List.of(matriz), administrador).size());
        assertEquals(100000, admin.credito().saldo(matriz.id())); // ninguno baja la deuda solo
    }

    @Test
    void otroPagoDeVerdadLeQuedaAFavorALaTienda() {
        debe(matriz, 50000);
        var turno = caja.abrir(cajero, 200000);
        String concepto = com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO;
        var uno = pagoDeCaja(turno, 50000, concepto);
        assertEquals(0, admin.credito().confirmar(uno, administrador).saldoNuevo());
        var dos = pagoDeCaja(turno, 50000, concepto);
        assertThrows(com.cremerias.puntoventa.service.admin.CreditoService.YaNoDebe.class,
                () -> admin.credito().confirmar(dos, administrador));
        assertEquals(0, admin.credito().saldo(matriz.id()));
        assertEquals(-50000, admin.credito().confirmar(dos, true, administrador).saldoNuevo());
        assertThrows(IllegalStateException.class, () -> admin.credito().confirmar(dos, true, administrador));
    }

    private static java.util.Map<String, Long> precios(ProductoCatalogo p) {
        return p.presentaciones().stream().collect(Collectors.toMap(com.cremerias.puntoventa.model.Presentacion::id, x -> 90000L));
    }

    @Test
    void dosBonosIgualesNoSePuedenGuardar() {
        bono(null, "Meta", "5000", true);
        assertThrows(IllegalArgumentException.class, () -> bono(null, "Otra igual", "5000.0", true));
        bono(null, "Más alta", "8000", true); // otra meta sí: se gana al llegar más lejos
        bono(null, "Guardada para después", "5000", false);
        String id = consultar("SELECT id FROM reglas_comision WHERE nombre = 'Meta'");
        bono(id, "Meta de peso", "5000", true); // cambiar la misma no es repetirla
        String apagada = consultar("SELECT id FROM reglas_comision WHERE nombre = 'Guardada para después'");
        assertThrows(IllegalArgumentException.class, () -> bono(apagada, "Guardada para después", "5000", true));
    }

    private void bono(String id, String nombre, String gramos, boolean activo) {
        ProductoCatalogo p = catalogoAdmin(LECHE);
        admin.comisiones().guardar(new com.cremerias.puntoventa.service.admin.ComisionService.Regla(id, null, nombre,
                com.cremerias.puntoventa.service.admin.ComisionService.Tipo.META_CANTIDAD,
                com.cremerias.puntoventa.service.admin.ComisionService.Medida.GRAMOS, p.id(), p.nombre(),
                com.cremerias.puntoventa.model.Unidad.PZA, new BigDecimal(gramos), 0, 15000,
                com.cremerias.puntoventa.service.admin.ComisionService.Periodo.SEMANAL, null, null, null, null, activo),
                administrador);
    }

    private void limites(Sucursal s, ProductoCatalogo p, int minimo, int maximo) {
        admin.limites().guardar(s, List.of(new com.cremerias.puntoventa.service.admin.LimitesService.Cambio(p,
                BigDecimal.valueOf(minimo), BigDecimal.valueOf(maximo))), administrador);
    }

    private List<com.cremerias.puntoventa.repository.OrdenRepository.Orden> pedidos(Sucursal s, ProductoCatalogo p) {
        return admin.ordenes().pendientes().stream()
                .filter(o -> o.sucursalId().equals(s.id()) && o.productoId().equals(p.id())).toList();
    }

    @Test
    void unPedidoRechazadoNoVuelveSinQueSeVendaNada() throws Exception {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        ProductoCatalogo refresco = catalogoAdmin("Refresco de cola 600 ml");
        limites(norte, leche, 5, 20);
        admin.ordenes().rechazar(pedidos(norte, leche).getFirst(), "No hay", administrador);
        Thread.sleep(5);
        limites(norte, refresco, 5, 20);
        assertEquals(0, pedidos(norte, leche).size());
        assertEquals(1, pedidos(norte, refresco).size());
        // Cambiarle el mínimo a ese producto sí es volver a pedirlo.
        limites(norte, leche, 6, 24);
        assertEquals(1, pedidos(norte, leche).size());
        // Y también vuelve cuando sale mercancía después del rechazo.
        admin.ordenes().rechazar(pedidos(norte, leche).getFirst(), "No hay", administrador);
        Thread.sleep(5);
        lote(leche, norte, "4");
        db.enTransaccion(c -> {
            new com.cremerias.puntoventa.repository.InventarioRepository().registrar(c, leche.id(), norte.id(), null, "MERMA",
                    BigDecimal.ONE.negate(), null, administrador.id(), null);
            return null;
        });
        limites(norte, refresco, 4, 20);
        assertEquals(1, pedidos(norte, leche).size());
    }

    @Test
    void siSeMandaMenosSeDecideSiElRestoSeQuedaPedido() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        limites(norte, leche, 5, 30);
        surtirDe(norte, leche, "20", List.of(leche.id()));
        var resto = pedidos(norte, leche);
        assertEquals(1, resto.size());
        assertEquals(0, BigDecimal.TEN.compareTo(resto.getFirst().cantidadSugerida()));
        surtirDe(norte, leche, "4", List.of()); // ya no hace falta lo demás
        assertEquals(0, pedidos(norte, leche).size());
    }

    @Test
    void loQueYaNoSeMandaNoSeVuelveAPedirHastaQueSeVenda() throws Exception {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        limites(norte, leche, 25, 30);
        var ids = pedidos(norte, leche).stream().map(com.cremerias.puntoventa.repository.OrdenRepository.Orden::id).toList();
        var lineas = List.of(new SurtidoService.Linea(leche, new BigDecimal("20"), precios(leche)));
        assertThrows(IllegalArgumentException.class, () -> admin.surtidos().registrarConOrdenes(norte,
                SurtidoService.FormaPago.CREDITO, lineas, null, null, administrador, ids, 0, List.of(), List.of(leche.id()), " "));
        admin.surtidos().registrarConOrdenes(norte, SurtidoService.FormaPago.CREDITO, lineas, null, null, administrador, ids,
                0, List.of(), List.of(leche.id()), "Con eso le alcanza");
        // Quedó en 20, abajo de su mínimo de 25, y aun así no se pide otra vez.
        assertEquals(0, pedidos(norte, leche).size());
        assertEquals("Con eso le alcanza", consultar("SELECT motivo_rechazo FROM ordenes_reabastecimiento WHERE sucursal_id = '"
                + norte.id() + "' AND estado = 'RECHAZADA'"));
        limites(norte, catalogoAdmin("Refresco de cola 600 ml"), 5, 20);
        assertEquals(0, pedidos(norte, leche).size());
        Thread.sleep(5);
        limites(norte, leche, 26, 31);
        assertEquals(1, pedidos(norte, leche).size());
    }

    private void pide(Sucursal s, ProductoCatalogo p, String cuanto) {
        var suyos = pedidos(s, p);
        assertEquals(cuanto == null ? 0 : 1, suyos.size());
        assertEquals(suyos.size(), admin.ordenes().contarPendientes()); // el número del menú dice lo mismo que la lista
        if (cuanto != null) {
            assertEquals(0, new BigDecimal(cuanto).compareTo(suyos.getFirst().cantidadSugerida()));
        }
    }

    private void sale(ProductoCatalogo p, Sucursal s, String cantidad) {
        db.enTransaccion(c -> {
            new com.cremerias.puntoventa.repository.InventarioRepository().registrar(c, p.id(), s.id(), null, "MERMA",
                    new BigDecimal(cantidad).negate(), null, administrador.id(), null);
            return null;
        });
    }

    @Test
    void elPedidoSeEscondeCuandoLaTiendaYaTieneYVuelveSiBajaASuMinimo() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        lote(leche, norte, "5");
        limites(norte, leche, 10, 30);
        pide(norte, leche, "25");
        lote(leche, norte, "30"); // apareció mercancía: ya tiene 35
        pide(norte, leche, null);
        sale(leche, norte, "10"); // 25: ni llena ni en su mínimo
        pide(norte, leche, null);
        sale(leche, norte, "15"); // 10: justo su mínimo
        pide(norte, leche, "20");
        limites(norte, leche, 2, 10); // con el máximo en 10 ya está llena
        pide(norte, leche, null);
    }

    @Test
    void loCaducadoNoCuentaEnElPedidoNiEnLoQueLeFalta() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.caducidades().poner(administrador, lote(leche, norte, "20"), hoy.minusDays(1));
        limites(norte, leche, 10, 30);
        pide(norte, leche, "30");
        var fila = admin.limites().listar(norte.id()).stream().filter(f -> f.producto().id().equals(leche.id()))
                .findFirst().orElseThrow();
        assertTrue(fila.enMinimo());
        assertEquals(0, fila.conLoQueViene().signum());
        assertEquals(0, new BigDecimal("20").compareTo(fila.existencia())); // pero sigue ahí hasta que lo saquen
    }

    @Test
    void loQueYaVaEnCaminoSeDescuentaDeLoQueLeFalta() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        lote(leche, norte, "2");
        limites(norte, leche, 10, 30);
        surtirDe(norte, leche, "6", List.of());
        pide(norte, leche, "22");
        var fila = admin.limites().listar(norte.id()).stream().filter(f -> f.producto().id().equals(leche.id()))
                .findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("8").compareTo(fila.conLoQueViene()));
    }

    @Test
    void unPedidoQueNoHaSubidoNoLoPudoAtenderOtraComputadora() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        limites(norte, leche, 5, 30);
        var ids = pedidos(norte, leche).stream().map(com.cremerias.puntoventa.repository.OrdenRepository.Orden::id).toList();
        assertEquals(ids, admin.ordenes().pendientesDe(norte.id(), List.of(leche.id())));
        assertTrue(admin.ordenes().sinSubir(ids));
        ejecutar("UPDATE sync_outbox SET enviado_en = '2026-01-01' WHERE tabla = 'ordenes_reabastecimiento'");
        assertTrue(!admin.ordenes().sinSubir(ids));
    }

    @Test
    void elRestoQueSeDejoPedidoSigueAunqueLaTiendaPaseDeSuMinimo() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        limites(norte, leche, 5, 30);
        surtirDe(norte, leche, "20", List.of(leche.id()));
        pide(norte, leche, "10");
        sale(leche, norte, "3");
        pide(norte, leche, "13");
        lote(leche, norte, "13");
        pide(norte, leche, null);
    }

    @Test
    void elRestoPedidoSiempreEsPosteriorALoAtendido() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        // Todo en el mismo milisegundo: la nube tomaría por repetido un pedido que no sea posterior.
        com.cremerias.puntoventa.util.Tiempo.usarReloj(java.time.Clock.fixed(java.time.Instant.parse("2026-12-28T18:00:00Z"),
                java.time.ZoneOffset.UTC));
        try {
            limites(norte, leche, 5, 30);
            surtirDe(norte, leche, "10", List.of(leche.id()));
            surtirDe(norte, leche, "5", List.of(leche.id()));
        } finally {
            com.cremerias.puntoventa.util.Tiempo.usarReloj(null);
        }
        pide(norte, leche, "15");
        // Lo atendió otra computadora con la hora adelantada.
        ejecutar("UPDATE ordenes_reabastecimiento SET resuelto_en = '2099-01-01T00:00:00.000Z' WHERE estado <> 'PENDIENTE'");
        surtirDe(norte, leche, "5", List.of(leche.id()));
        assertEquals(1, numero("SELECT COUNT(*) FROM ordenes_reabastecimiento WHERE estado = 'PENDIENTE' AND producto_id = '"
                + leche.id() + "' AND sucursal_id = '" + norte.id() + "' AND creado_en > (SELECT MAX(resuelto_en) "
                + "FROM ordenes_reabastecimiento WHERE producto_id = '" + leche.id() + "' AND sucursal_id = '" + norte.id() + "')"));
    }

    private void surtirDe(Sucursal s, ProductoCatalogo p, String cantidad, List<String> dejarPedidos) {
        admin.surtidos().registrarConOrdenes(s, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cantidad), precios(p))), null, null, administrador, pedidos(s, p).stream()
                .map(com.cremerias.puntoventa.repository.OrdenRepository.Orden::id).toList(), 0, dejarPedidos);
    }

    @Test
    void siSaleDeDosEntradasSeDicenLosDosPrecios() {
        String nombre = "Refresco de cola 600 ml";
        ProductoCatalogo p = catalogoAdmin(nombre);
        ejecutar("DELETE FROM movimientos_inventario WHERE producto_id = '" + p.id() + "'");
        String presentacion = articulo(nombre).id();
        for (long precio : new long[]{10000, 11000}) {
            String lote = lote(p, matriz, "1");
            db.enTransaccion(c -> {
                new com.cremerias.puntoventa.repository.LoteRepository().insertarPrecio(c, lote, presentacion, precio);
                return null;
            });
        }
        var carrito = new com.cremerias.puntoventa.model.Carrito();
        var linea = carrito.agregar(articulo(nombre), BigDecimal.ONE);
        assertEquals(null, linea.getVariosPrecios());
        carrito.agregar(articulo(nombre), BigDecimal.ONE);
        assertEquals("1 pza a $100.00 y 1 pza a $110.00", linea.getVariosPrecios());
        assertEquals(21000, carrito.total());
    }
}
