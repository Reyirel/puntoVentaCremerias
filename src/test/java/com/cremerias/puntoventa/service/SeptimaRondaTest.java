package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.PagoAlmacen;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.ComisionService;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** El dinero que llega incompleto, dos metas por lo mismo y el ejemplo de los 5,000 gramos del maestro (P26). */
class SeptimaRondaTest extends EscenarioBase {

    private static final LocalDate HOY = LocalDate.now();

    private ProductoCatalogo surtido(String nombre, Unidad unidad, String cuanto) {
        boolean kilo = unidad == Unidad.KG;
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Prueba", null, null, null, unidad, false,
                Disponibilidad.REGULAR, null, List.of(new Presentacion(null, null, kilo ? "Kilo" : "Pieza", kilo, BigDecimal.ONE,
                null, true, true, BigDecimal.ZERO)), List.of(), new BigDecimal("1000"), null, null), administrador);
        ProductoCatalogo p = catalogoAdmin(nombre);
        admin.compras().guardarProveedor(null, "Proveedor de " + nombre, null, null, null, null, administrador);
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().stream()
                .filter(x -> x.nombre().equals("Proveedor de " + nombre)).findFirst().orElseThrow(), null, HOY,
                List.of(new CompraService.Linea(p, null, new BigDecimal(cuanto), BigDecimal.ZERO, 10000)), null, administrador);
        String id = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cuanto), Map.of(p.principal().id(), 13000L))), null, administrador, null).resumen().id();
        var l = admin.recepciones().porRecibir(id).lineas().getFirst();
        admin.recepciones().recibir(Ids.nuevo(), id, List.of(new RecepcionSurtidoService.LineaRecibida(
                l.surtidoDetalleId(), new BigDecimal(cuanto), null, BigDecimal.ZERO)), null, supervisor);
        catalogo.recargar();
        return p;
    }

    @Test
    void siElSobreLlegaIncompletoSoloBajaLoQueLlegoYQuedaDichoQuePaso() {
        surtido("Pieza del sobre", Unidad.PZA, "100");
        long debia = admin.credito().saldo(matriz.id());
        Turno t = caja.abrir(cajero, 700000);
        caja.registrarMovimiento(t, CajaService.TipoMovimiento.RETIRO, 600000, PagoAlmacen.CONCEPTO, cajero.usuario(), supervisor);
        var pago = admin.credito().porConfirmar(List.of(matriz), administrador).getFirst();

        assertThrows(IllegalArgumentException.class, () -> admin.credito().confirmar(pago, false, 590000, " ", administrador));
        assertThrows(IllegalArgumentException.class, () -> admin.credito().confirmar(pago, false, 600001, "De más", administrador));
        assertThrows(IllegalArgumentException.class, () -> admin.credito().confirmar(pago, false, 0, "Nada", administrador));
        assertEquals(debia, admin.credito().saldo(matriz.id()));

        admin.credito().confirmar(pago, false, 590000, "Contaron mal", administrador);
        assertEquals(debia - 590000, admin.credito().saldo(matriz.id()));
        assertEquals(List.of(), admin.credito().porConfirmar(List.of(matriz), administrador));
        String historial = consultar("SELECT descripcion FROM bitacora WHERE entidad = 'movimientos_credito' ORDER BY rowid DESC LIMIT 1");
        assertTrue(historial.contains("salieron $6,000.00 y llegaron $5,900.00: Contaron mal"), historial);
        assertThrows(IllegalStateException.class, () -> admin.credito().confirmar(pago, false, 590000, "Otra vez", administrador));
    }

    private ComisionService.Regla meta(String nombre, String gramos, long bono, String usuarioId) {
        return new ComisionService.Regla(null, null, nombre, ComisionService.Tipo.META_CANTIDAD, ComisionService.Medida.GRAMOS,
                null, null, null, new BigDecimal(gramos), 0, bono, ComisionService.Periodo.DIARIO, usuarioId, null, null, null, true);
    }

    private long ganado() {
        return admin.comisiones().calcular(HOY.minusDays(1), HOY.plusDays(1)).stream()
                .mapToLong(ComisionService.Ganada::comisionCentavos).sum();
    }

    @Test
    void cincoMilGramosExactosGananElBonoYAlDevolverUnPaqueteSePierde() {
        surtido("Queso de la meta", Unidad.KG, "20");
        admin.comisiones().guardar(meta("Meta general", "5000", 15000, null), administrador);
        Producto queso = articulo("Queso de la meta");
        Turno t = caja.abrir(cajero, 0);
        vender(t, queso, "4.750");
        assertEquals(0, ganado());
        Ticket ultimo = vender(t, queso, "0.250");
        assertEquals(15000, ganado());
        var dev = new DevolucionService(db, dispositivo);
        dev.registrar(Ids.nuevo(), ultimo.ventaId(), List.of(new DevolucionService.LineaDevolucion(
                        dev.venta(ultimo.ventaId()).renglones().getFirst().ventaDetalleId(), new BigDecimal("0.250"),
                        DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "Prueba", t, cajero.usuario(), supervisor);
        assertEquals(0, ganado());
    }

    @Test
    void dosMetasPorLoMismoSePreguntanYPuedenPagarSoloLaMejor() {
        surtido("Queso de dos metas", Unidad.KG, "20");
        var comisiones = admin.comisiones();
        comisiones.guardar(meta("Meta general", "5000", 15000, null), administrador);
        ComisionService.Regla personal = meta("Meta de la persona", "5000", 10000, cajero.usuario().id());

        var otras = comisiones.tambienPagan(null, personal);
        assertEquals(List.of("Meta general"), otras.stream().map(ComisionService.Regla::nombre).toList());
        assertEquals(List.of(), comisiones.tambienPagan(null, new ComisionService.Regla(null, null, "Mensual",
                personal.tipo(), personal.medida(), null, null, null, personal.cantidadMeta(), 0, 10000,
                ComisionService.Periodo.MENSUAL, personal.usuarioId(), null, null, null, true)), "otro periodo no es lo mismo");

        comisiones.guardar(personal, otras, administrador);
        vender(caja.abrir(cajero, 0), articulo("Queso de dos metas"), "5.000");
        assertEquals(15000, ganado());
        // Cambiarle el nombre no vuelve a preguntar: eso ya se decidió.
        var guardada = comisiones.reglas().stream().filter(r -> r.nombre().equals("Meta de la persona")).findFirst().orElseThrow();
        assertEquals(List.of(), comisiones.tambienPagan(guardada, guardada));
    }

    @Test
    void laPromocionSabeACuantoSeVendeHoy() {
        ProductoCatalogo p = surtido("Pieza en promo", Unidad.PZA, "10");
        assertEquals(13000, admin.precios().precioHoy(p.id(), null, null).orElseThrow()[0]);
        assertEquals(13000, admin.precios().precioHoy(p.id(), p.principal().id(), matriz.id()).orElseThrow()[1]);
        assertTrue(admin.precios().precioHoy("no-existe", null, null).isEmpty());
    }

    @Test
    void laGananciaDaIgualEnVentasYEnIndicadoresAunqueHayaDevoluciones() {
        surtido("Queso de centavos", Unidad.KG, "20");
        Turno t = caja.abrir(cajero, 0);
        Ticket ultimo = null;
        for (String gramos : List.of("0.333", "0.127", "0.451", "0.089")) {
            ultimo = vender(t, articulo("Queso de centavos"), gramos);
        }
        var dev = new DevolucionService(db, dispositivo);
        dev.registrar(Ids.nuevo(), ultimo.ventaId(), List.of(new DevolucionService.LineaDevolucion(
                        dev.venta(ultimo.ventaId()).renglones().getFirst().ventaDetalleId(), new BigDecimal("0.037"),
                        DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "Prueba", t, cajero.usuario(), supervisor);
        var zona = java.time.ZoneId.systemDefault();
        long costo = db.con(c -> new com.cremerias.puntoventa.repository.IndicadoresRepository().costoVenta(c, matriz.id(),
                HOY.atStartOfDay(zona).toInstant(), HOY.plusDays(1).atStartOfDay(zona).toInstant()));
        assertEquals(new java.math.BigDecimal("0.963").multiply(new BigDecimal("10000")).longValue(), costo);
    }
}
