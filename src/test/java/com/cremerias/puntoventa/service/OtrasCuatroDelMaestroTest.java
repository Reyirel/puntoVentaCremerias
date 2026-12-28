package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Carrito;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.admin.ComisionService.Avance;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Tipo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Caja que se completa entre renglones y cuánto le falta a cada quien para su meta. */
class OtrasCuatroDelMaestroTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    /** Leche: pieza $28.00, paquete de 6 a $165.00 y caja de 12 a $320.00. */
    private void paqueteDeSeis() {
        String leche = catalogoAdmin(LECHE).id();
        db.con(c -> {
            c.createStatement().executeUpdate("INSERT INTO presentaciones (id, producto_id, nombre, tipo, factor, creado_en, "
                    + "actualizado_en) VALUES ('paq6', '" + leche + "', 'Paquete 6', 'UNIDAD', 6, '2026-01-01T00:00:00.000Z', "
                    + "'2026-01-01T00:00:00.000Z')");
            return c.createStatement().executeUpdate("INSERT INTO lote_precios (id, lote_id, presentacion_id, precio_centavos) "
                    + "SELECT 'x-' || id, id, 'paq6', 16500 FROM lotes WHERE producto_id = '" + leche + "'");
        });
    }

    @Test
    void seisSueltasYUnPaqueteDeSeisSeCobranComoCajaEnPantallaYAlGuardar() {
        paqueteDeSeis();
        Producto pieza = articulo(LECHE);
        Producto paquete = articulo(LECHE + " · Paquete 6");
        Carrito carrito = new Carrito();
        carrito.agregar(pieza, new BigDecimal("7"));
        carrito.agregar(paquete, BigDecimal.ONE);
        assertEquals(32000 + 2800, carrito.total());

        Turno turno = caja.abrir(cajero, 0);
        Ticket t = ventas.registrar(List.of(new VentaService.Renglon(pieza, new BigDecimal("7")),
                new VentaService.Renglon(paquete, BigDecimal.ONE)), List.of(new Pago(MetodoPago.EFECTIVO, 50000, null)), cajero, turno);
        assertEquals(carrito.total(), t.totalCentavos());
        assertEquals(carrito.lineas().getFirst().getImporte(), numero("SELECT importe_centavos FROM venta_detalle WHERE renglon = 1"));
        assertEquals(carrito.lineas().getLast().getImporte(), numero("SELECT importe_centavos FROM venta_detalle WHERE renglon = 2"));
        assertTrue(ventas.ticket(t.ventaId()).renglones().stream().allMatch(Ticket.Renglon::precioCaja));
        // Del inventario salen las mismas 13 piezas.
        assertEquals(-13, numero("SELECT SUM(cantidad) FROM movimientos_inventario WHERE tipo = 'VENTA'"));
    }

    private void meta(String nombre, Tipo tipo, long importe, String piezas, String usuario) {
        var leche = catalogoAdmin(LECHE);
        boolean porPiezas = tipo == Tipo.META_CANTIDAD;
        admin.comisiones().guardar(new Regla(null, null, nombre, tipo, Medida.UNIDADES, porPiezas ? leche.id() : null,
                porPiezas ? leche.nombre() : null, porPiezas ? leche.unidad() : null, new BigDecimal(piezas), importe, 5000,
                Periodo.MENSUAL, usuario, null, null, null, true), administrador);
    }

    private Avance avance(String nombre, String usuario) {
        return admin.comisiones().avances(administrador).stream()
                .filter(x -> x.regla().nombre().equals(nombre) && x.usuario().equals(usuario)).findFirst().orElseThrow();
    }

    @Test
    void diceCuantoLeFaltaACadaQuienTambienAlQueNoHaVendido() {
        db.con(c -> c.createStatement().executeUpdate("DELETE FROM reglas_comision"));
        meta("Veinte leches", Tipo.META_CANTIDAD, 0, "20", null);
        meta("Cien pesos", Tipo.META_TOTAL, 10000, "0", null);
        String yo = cajero.usuario().nombreCompleto();
        Turno turno = caja.abrir(cajero, 0);
        vender(turno, articulo(LECHE), "5"); // $140.00

        Avance piezas = avance("Veinte leches", yo);
        assertEquals("5 pzas", piezas.lleva());
        assertEquals("15 pzas", piezas.falta());
        assertEquals(0.25, piezas.parte(), 0.0001);
        Avance pesos = avance("Cien pesos", yo);
        assertTrue(pesos.cumplida());
        assertNull(pesos.falta());
        assertEquals(1, pesos.parte(), 0);

        Avance sinVender = avance("Cien pesos", supervisor.nombreCompleto());
        assertEquals("$0.00", sinVender.lleva());
        assertEquals("$100.00", sinVender.falta());

        // Lo cumplido en el avance es justo lo que sale como ganado.
        assertEquals(1, admin.comisiones().calcular(java.time.LocalDate.now(), java.time.LocalDate.now()).stream()
                .filter(g -> g.nombre().equals("Cien pesos")).count());
        assertTrue(admin.comisiones().avances(administrador).getLast().cumplida(), "lo cumplido va al final");
    }

    @Test
    void laMetaDeUnaSolaPersonaSoloSaleConEllaYSoloLaVeLaSede() {
        db.con(c -> c.createStatement().executeUpdate("DELETE FROM reglas_comision"));
        meta("Solo mía", Tipo.META_TOTAL, 10000, "0", cajero.usuario().id());
        List<Avance> todos = admin.comisiones().avances(administrador);
        assertEquals(1, todos.size());
        assertFalse(todos.getFirst().cumplida());
        assertThrows(RuntimeException.class, () -> admin.comisiones().avances(supervisor));
    }
}
