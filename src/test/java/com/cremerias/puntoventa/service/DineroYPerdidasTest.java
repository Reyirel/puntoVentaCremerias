package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.PagoProveedor;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.util.Ids;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fondo del turno, ganancia por venta y por producto, y pagos a proveedores con dinero de la caja. */
class DineroYPerdidasTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private final LocalDate hoy = LocalDate.now();

    private VentaService.Registro registro(Ticket t, Usuario quien) {
        return ventas.listar(matriz.id(), hoy, hoy, quien).stream().filter(r -> r.id().equals(t.ventaId())).findFirst()
                .orElseThrow();
    }

    private long costo(Ticket t) {
        return numero("SELECT SUM(ROUND(-m.cantidad * l.costo_unitario_centavos)) FROM movimientos_inventario m "
                + "JOIN lotes l ON l.id = m.lote_id WHERE m.tipo = 'VENTA' AND m.referencia_id = '" + t.ventaId() + "'");
    }

    @Test
    void elFondoCuentaEnElCorteSubeALaNubeYSeProponeLaSiguienteVez() {
        assertEquals(0, caja.ultimoFondo());
        Turno turno = caja.abrir(cajero, 0);
        db.con(c -> c.createStatement().execute("UPDATE sync_outbox SET enviado_en = '2026-01-01T00:00:00.000Z'"));
        assertThrows(IllegalStateException.class, () -> caja.anotarFondo(turno, 50000, supervisor));
        assertThrows(IllegalArgumentException.class, () -> caja.anotarFondo(turno, 0, cajero.usuario()));

        Turno conFondo = caja.anotarFondo(turno, 50000, cajero.usuario());

        assertEquals(50000, conFondo.fondoInicialCentavos());
        assertEquals(1, numero("SELECT COUNT(*) FROM sync_outbox WHERE tabla = 'turnos_caja' AND enviado_en IS NULL"));
        long venta = vender(conFondo, articulo(LECHE), "1").totalCentavos();
        assertEquals(50000 + venta, caja.resumen(conFondo).efectivoEsperado());
        // No se puede volver a cambiar para tapar un faltante.
        assertThrows(IllegalStateException.class, () -> caja.anotarFondo(conFondo, 10000, cajero.usuario()));
        caja.cerrar(conFondo, 50000 + venta, null, cajero.usuario());
        assertEquals(0, numero("SELECT diferencia_centavos FROM turnos_caja"));
        assertEquals(50000, caja.ultimoFondo());
        assertThrows(IllegalStateException.class, () -> caja.anotarFondo(conFondo, 10000, cajero.usuario()));
    }

    @Test
    void laGananciaDelTicketDescuentaLoDevueltoYSoloLaVeLaSede() {
        Turno turno = caja.abrir(cajero, 0);
        Ticket t = vender(turno, articulo(LECHE), "4");
        long costo = costo(t);
        assertTrue(costo > 0);
        assertEquals(t.totalCentavos() - costo, registro(t, administrador).gananciaCentavos());
        assertNull(registro(t, supervisor).gananciaCentavos());

        DevolucionService devoluciones = new DevolucionService(db, dispositivo);
        String renglon = devoluciones.buscarVentas(t.folio(), matriz.id()).getFirst().renglones().getFirst().ventaDetalleId();
        // Una regresa en buen estado (deja de costar) y otra dañada (se devolvió el dinero y se perdió la pieza).
        for (var estado : List.of(DevolucionService.EstadoProducto.VENDIBLE, DevolucionService.EstadoProducto.DANADO)) {
            devoluciones.registrar(Ids.nuevo(), t.ventaId(), List.of(new DevolucionService.LineaDevolucion(renglon,
                            BigDecimal.ONE, estado)), DevolucionService.Tipo.DEVOLUCION, DevolucionService.Metodo.EFECTIVO,
                    "No la quiso", turno, cajero.usuario(), supervisor);
        }
        VentaService.Registro r = registro(t, administrador);
        long esperada = t.totalCentavos() / 2 - costo * 3 / 4;
        assertEquals(esperada, r.gananciaCentavos());

        // Por producto da lo mismo.
        var fila = new InventarioSucursalService(db).listarDetallado(administrador, matriz, hoy, hoy).stream()
                .filter(f -> f.fila().producto().nombre().equals(LECHE)).findFirst().orElseThrow();
        assertEquals(esperada, fila.gananciaCentavos());
    }

    @Test
    void avisaLasVentasConPerdidaYNoInventaGananciaSinCosto() {
        Turno turno = caja.abrir(cajero, 0);
        Ticket buena = vender(turno, articulo(LECHE), "1");
        assertFalse(registro(buena, administrador).conPerdida());

        db.con(c -> c.createStatement().execute("UPDATE lotes SET costo_unitario_centavos = 9900000"));
        assertTrue(registro(buena, administrador).conPerdida());
        db.con(c -> c.createStatement().execute("UPDATE lotes SET costo_unitario_centavos = 0"));
        assertNull(registro(buena, administrador).gananciaCentavos());
        assertFalse(registro(buena, administrador).conPerdida());
    }

    @Test
    void elConceptoDelPagoSeLeeComoSeEscribio() {
        assertEquals("Pago a proveedor: Lala · Nota A-12", PagoProveedor.de(" Lala ", "A-12").concepto());
        assertEquals(PagoProveedor.de("Lala", "A-12"), PagoProveedor.leer("Pago a proveedor: Lala · Nota A-12"));
        assertEquals(PagoProveedor.de("Lala", null), PagoProveedor.leer("Pago a proveedor: Lala"));
        assertEquals(PagoProveedor.de(null, null), PagoProveedor.leer("Pago a proveedor"));
        assertNull(PagoProveedor.leer("Gastos del local"));
    }

    private CompraService.EstadoPago pagar(Turno turno, long monto, String proveedor, String nota) {
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, monto,
                PagoProveedor.de(proveedor, nota).concepto(), cajero.usuario(), supervisor);
        return admin.compras().pagosEnCaja(hoy, hoy, administrador).stream()
                .filter(p -> p.montoCentavos() == monto).findFirst().orElseThrow().estado();
    }

    @Test
    void losPagosEnCajaSeComparanConLaCompraDeEsaNota() {
        Turno turno = caja.anotarFondo(caja.abrir(cajero, 0), 1_000_000, cajero.usuario());
        admin.compras().guardarProveedor(null, "Lácteos del Norte", null, null, null, null, administrador);
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().getFirst(), "F-1001", hoy,
                List.of(new CompraService.Linea(leche, null, BigDecimal.TEN, BigDecimal.ZERO, 2000)), null, administrador);

        assertEquals(CompraService.EstadoPago.SIN_NOTA, pagar(turno, 100, "Lácteos del Norte", null));
        assertEquals(CompraService.EstadoPago.SIN_COMPRA, pagar(turno, 200, "Lácteos del Norte", "F-9"));
        assertEquals(CompraService.EstadoPago.SIN_COMPRA, pagar(turno, 300, "Otro", "F-1001"));
        assertEquals(CompraService.EstadoPago.FALTA, pagar(turno, 15000, "LACTEOS DEL NORTE", "f 1001"));
        assertEquals(CompraService.EstadoPago.CUADRA, pagar(turno, 5000, "Lácteos del Norte", "F-1001"));
        assertEquals(CompraService.EstadoPago.DE_MAS, pagar(turno, 700, "Lácteos del Norte", "F-1001"));
        assertEquals(700, admin.compras().pagosEnCaja(hoy, hoy, administrador).getFirst().diferenciaCentavos());
        assertTrue(admin.compras().pagosEnCaja(hoy.minusDays(2), hoy.minusDays(1), administrador).isEmpty());
        assertThrows(IllegalStateException.class, () -> admin.compras().pagosEnCaja(hoy, hoy, supervisor));
    }
}
