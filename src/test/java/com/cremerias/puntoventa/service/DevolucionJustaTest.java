package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Escala;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static com.cremerias.puntoventa.service.DevolucionService.EstadoProducto.DANADO;
import static com.cremerias.puntoventa.service.DevolucionService.EstadoProducto.VENDIBLE;
import static com.cremerias.puntoventa.service.DevolucionService.Metodo.EFECTIVO;
import static com.cremerias.puntoventa.service.DevolucionService.Metodo.TARJETA;
import static org.junit.jupiter.api.Assertions.*;

/** Maestro: no se devuelve más importe que el efectivamente pagado, y se reembolsa por el medio correcto. */
class DevolucionJustaTest extends EscenarioBase {

    private DevolucionService devoluciones;
    private Turno turno;

    @BeforeEach
    void caja() {
        devoluciones = new DevolucionService(db, dispositivo);
        turno = caja.abrir(cajero, 0);
    }

    private DevolucionService.LineaDevolucion linea(Ticket t, String cantidad, DevolucionService.EstadoProducto estado) {
        return new DevolucionService.LineaDevolucion(devoluciones.venta(t.ventaId()).renglones().getFirst().ventaDetalleId(),
                new BigDecimal(cantidad), estado);
    }

    private long devolver(Ticket t, DevolucionService.Metodo metodo, DevolucionService.LineaDevolucion... lineas) {
        return devoluciones.registrar(Ids.nuevo(), t.ventaId(), List.of(lineas), DevolucionService.Tipo.DEVOLUCION, metodo,
                "Prueba", turno, cajero.usuario(), supervisor).reembolsoCentavos();
    }

    @Test
    void deGramoEnGramoSumaExactamenteLoPagadoYDejaDevolverElUltimo() {
        // A $165.30 el kilo cada gramo son 16.53 centavos: redondeados uno por uno suman de más.
        admin.precios().guardarEscala(new PreciosService.DatosEscala(catalogoAdmin("Queso Oaxaca").id(), null, null,
                Escala.Nivel.MAYOREO, new BigDecimal("0.010"), Escala.Tipo.DESCUENTO_PCT, new BigDecimal("13"), null,
                LocalDate.now().minusDays(1), null), administrador);
        Ticket t = vender(turno, articulo("Queso Oaxaca"), "0.045");
        assertEquals(744, t.totalCentavos());
        long suma = 0;
        for (int i = 0; i < 45; i++) {
            suma += devolver(t, EFECTIVO, linea(t, "0.001", VENDIBLE));
            assertTrue(suma <= t.totalCentavos());
        }
        assertEquals(t.totalCentavos(), suma);
        assertEquals(0, caja.resumen(turno).efectivoEsperado());
    }

    @Test
    void loQueRegresaSeReconoceAlEscanearlo() {
        Producto refresco = articulo("Refresco de cola 600 ml");
        var leido = devoluciones.leer(refresco.codigoBarras()).orElseThrow();
        assertEquals(refresco.productoId(), leido.productoId());
        assertEquals(0, refresco.factor().compareTo(leido.factor()));
        assertNull(leido.kilos());

        Producto queso = articulo("Queso Oaxaca");
        var pesado = devoluciones.leer(com.cremerias.puntoventa.util.CodigoBarras.completarEan13(
                "20" + "0".repeat(5 - queso.clave().length()) + queso.clave() + "00350")).orElseThrow();
        assertEquals(queso.productoId(), pesado.productoId());
        assertEquals(0, new BigDecimal("0.350").compareTo(pesado.kilos()));
        assertTrue(devoluciones.leer("9999999999999").isEmpty());
    }

    @Test
    void sinTicketSeBuscaPorLoQueRegresa() {
        Producto refresco = articulo("Refresco de cola 600 ml");
        String tienda = devoluciones.venta(vender(turno, articulo("Queso Oaxaca"), "0.200").ventaId()).sucursalId();
        Ticket primero = vender(turno, refresco, "2");
        Ticket segundo = vender(turno, refresco, "1");
        assertEquals(java.util.Set.of(primero.ventaId(), segundo.ventaId()), devoluciones.conProducto(refresco.productoId(), tienda)
                .stream().map(DevolucionService.VentaDevolvible::ventaId).collect(Collectors.toSet()));

        devolver(segundo, EFECTIVO, linea(segundo, "1", VENDIBLE));
        devolver(primero, EFECTIVO, linea(primero, "1", VENDIBLE));
        assertEquals(List.of(primero.ventaId()), devoluciones.conProducto(refresco.productoId(), tienda)
                .stream().map(DevolucionService.VentaDevolvible::ventaId).toList(), "el que ya se devolvió completo no sale");
        assertTrue(devoluciones.conProducto(refresco.productoId(), "otra").isEmpty());
    }

    @Test
    void elMismoRenglonEnDosLineasCuentaJunto() {
        Ticket t = vender(turno, articulo("Refresco de cola 600 ml"), "2");
        assertThrows(IllegalArgumentException.class,
                () -> devolver(t, EFECTIVO, linea(t, "2", VENDIBLE), linea(t, "2", VENDIBLE)));
        assertEquals(t.totalCentavos(), devolver(t, EFECTIVO, linea(t, "1", VENDIBLE), linea(t, "1", DANADO)),
                "una buena y otra dañada sí");
    }

    @Test
    void conElTurnoCerradoNoSeDevuelveNiATarjeta() {
        Ticket t = conTarjeta(articulo("Queso Oaxaca"), 0);
        caja.cerrar(turno, 0, null, administrador);
        assertTrue(assertThrows(IllegalStateException.class, () -> devolver(t, TARJETA, linea(t, "1", VENDIBLE)))
                .getMessage().contains("ya se cerró"));
    }

    @Test
    void aLaTarjetaSoloRegresaLoQueSePagoConElla() {
        Ticket t = conTarjeta(articulo("Queso Oaxaca"), 9500); // $190: mitad en efectivo y mitad con tarjeta
        assertTrue(assertThrows(IllegalStateException.class, () -> devolver(t, TARJETA, linea(t, "1", VENDIBLE)))
                .getMessage().contains("solo se pueden regresar $95.00 a la tarjeta"));
        assertThrows(IllegalStateException.class,
                () -> devolver(t, DevolucionService.Metodo.TRANSFERENCIA, linea(t, "0.1", VENDIBLE)));
        assertEquals(9500, devolver(t, TARJETA, linea(t, "0.5", VENDIBLE)));
        assertThrows(IllegalStateException.class, () -> devolver(t, TARJETA, linea(t, "0.1", VENDIBLE)));
        assertEquals(9500, devolver(t, EFECTIVO, linea(t, "0.5", VENDIBLE)));
        assertEquals(0, caja.resumen(turno).efectivoEsperado());
    }

    @Test
    void loDanadoEnDosDevolucionesCuestaLoMismoQueJunto() {
        Producto refresco = articulo("Refresco de cola 600 ml");
        vender(turno, refresco, existencia(refresco.productoId(), matriz.id()).subtract(BigDecimal.ONE).toPlainString());
        ProductoCatalogo p = catalogoAdmin("Refresco de cola 600 ml");
        admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(p,
                BigDecimal.ONE, p.presentaciones().stream().filter(Presentacion::activo)
                .collect(Collectors.toMap(Presentacion::id, x -> 2000L)))), null, administrador, null);
        for (var envio : admin.recepciones().pendientes(matriz.id(), administrador)) {
            admin.recepciones().recibir(Ids.nuevo(), envio.surtidoId(), envio.lineas().stream()
                    .map(l -> new com.cremerias.puntoventa.service.admin.RecepcionSurtidoService.LineaRecibida(
                            l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
        }
        Ticket t = vender(turno, articulo("Refresco de cola 600 ml"), "2");
        db.enTransaccion(c -> {
            String deLaVenta = " WHERE id = (SELECT lote_id FROM movimientos_inventario WHERE tipo = 'VENTA' AND referencia_id = '"
                    + t.ventaId() + "' ORDER BY rowid ";
            c.createStatement().executeUpdate("UPDATE lotes SET costo_unitario_centavos = 1000" + deLaVenta + "LIMIT 1)");
            return c.createStatement().executeUpdate("UPDATE lotes SET costo_unitario_centavos = 5000" + deLaVenta + "DESC LIMIT 1)");
        });
        devolver(t, EFECTIVO, linea(t, "1", DANADO));
        devolver(t, EFECTIVO, linea(t, "1", DANADO));
        assertEquals(6000, numero("SELECT SUM(costo_centavos) FROM devolucion_venta_detalle"));
    }

    private Ticket conTarjeta(Producto queso, long efectivo) {
        Pago tarjeta = new Pago(MetodoPago.TARJETA, 19000 - efectivo, "1234");
        return ventas.registrar(List.of(new VentaService.Renglon(queso, BigDecimal.ONE)), efectivo == 0 ? List.of(tarjeta)
                : List.of(new Pago(MetodoPago.EFECTIVO, efectivo, null), tarjeta), cajero, turno);
    }
}
