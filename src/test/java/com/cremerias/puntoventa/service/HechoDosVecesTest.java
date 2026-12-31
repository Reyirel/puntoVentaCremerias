package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.CorteRealizado;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que dos cajas sin internet hicieron sin saber una de la otra: la sede se entera y las cuentas no se contradicen. */
class HechoDosVecesTest extends EscenarioBase {

    private DevolucionService devoluciones;
    private Turno turno;

    @BeforeEach
    void abrir() {
        devoluciones = new DevolucionService(db, dispositivo);
        turno = caja.abrir(cajero, 50_000);
    }

    private void devolverTodo(Ticket t) {
        var linea = devoluciones.buscarVentas(t.folio(), matriz.id()).getFirst().renglones().getFirst();
        devoluciones.registrar(Ids.nuevo(), t.ventaId(), List.of(new DevolucionService.LineaDevolucion(linea.ventaDetalleId(),
                new BigDecimal("1"), DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "No lo quiso", turno, cajero.usuario(), supervisor);
    }

    private void sql(String... cambios) {
        db.enTransaccion(c -> {
            for (String s : cambios) {
                c.createStatement().executeUpdate(s);
            }
            return null;
        });
    }

    @Test
    void laMismaVentaDevueltaEnDosCajasSeAvisaConLoQueSeEntregoDeMas() {
        Ticket t = vender(turno, articulo("Leche entera 1 L"), "1");
        assertEquals(0, devoluciones.cuantas(t.ventaId()));
        devolverTodo(t);
        assertEquals(1, devoluciones.cuantas(t.ventaId()));
        assertTrue(devoluciones.regresadasDosVeces().isEmpty(), "una sola vez no se avisa");

        // Baja la que hizo la otra caja.
        sql("INSERT INTO devoluciones_venta (id, folio, venta_id, sucursal_id, turno_id, tipo, metodo_reembolso, reembolso_centavos,"
                        + " motivo, usuario_id, fecha) SELECT 'otra', 'OTRA-1', venta_id, sucursal_id, turno_id, tipo, metodo_reembolso,"
                        + " reembolso_centavos, motivo, usuario_id, fecha FROM devoluciones_venta",
                "INSERT INTO devolucion_venta_detalle (id, devolucion_id, venta_detalle_id, producto_id, cantidad, cantidad_base,"
                        + " importe_centavos, estado_producto, costo_centavos) SELECT 'otra', 'otra', venta_detalle_id, producto_id,"
                        + " cantidad, cantidad_base, importe_centavos, estado_producto, costo_centavos FROM devolucion_venta_detalle");
        List<String> avisos = devoluciones.regresadasDosVeces();
        assertEquals(1, avisos.size());
        assertTrue(avisos.getFirst().contains(t.folio()) && avisos.getFirst().contains(
                com.cremerias.puntoventa.util.Dinero.formatear(t.totalCentavos())), avisos.getFirst());
    }

    @Test
    void siUnaCajaLaCanceloYOtraLaDevolvioTambienSeAvisa() {
        Ticket t = vender(turno, articulo("Leche entera 1 L"), "1");
        devolverTodo(t);
        sql("UPDATE ventas SET estado = 'CANCELADA' WHERE id = '" + t.ventaId() + "'");
        assertEquals(1, devoluciones.regresadasDosVeces().size());
    }

    @Test
    void elCorteYSuTicketDicenLaMismaDiferenciaAunqueLleguenVentasDespues() {
        Ticket t = vender(turno, articulo("Leche entera 1 L"), "1");
        long esperado = caja.resumen(turno).efectivoEsperado();
        // Quien cortó en otra computadora todavía no conocía esa venta: esperaba menos.
        sql("UPDATE turnos_caja SET estado = 'CERRADO', cerrado_en = '" + Tiempo.ahora() + "', cerrado_por = '" + supervisor.id()
                + "', efectivo_esperado_centavos = " + (esperado - t.totalCentavos()) + ", efectivo_contado_centavos = " + esperado
                + ", diferencia_centavos = " + t.totalCentavos() + " WHERE id = '" + turno.id() + "'");
        CorteRealizado corte = caja.cortesDelDia(null, LocalDate.now()).getFirst();
        assertEquals(t.totalCentavos(), corte.llegoDespues());
        String ticket = TicketTexto.lineasCorte(corte, caja.resumen(turno), "Matriz", false).stream()
                .map(TicketTexto.Linea::texto).collect(Collectors.joining("\n"));
        assertTrue(ticket.contains("SOBRANTE"), ticket);
        assertTrue(ticket.contains("Llegó después del corte"), ticket);
        assertFalse(TicketTexto.lineasCorte(corte, caja.resumen(turno), "Matriz", true).stream()
                .anyMatch(l -> l.texto().contains("después")), "la tienda no ve cuánto se esperaba");

        Turno otro = caja.abrir(cajero, 0);
        vender(otro, articulo("Leche entera 1 L"), "1");
        caja.cerrar(otro, 0, null, cajero.usuario());
        assertEquals(0, caja.cortesDelDia(null, LocalDate.now()).stream().filter(c -> c.turno().id().equals(otro.id()))
                .findFirst().orElseThrow().llegoDespues(), "un corte normal no dice nada");
    }

    @Test
    void unSurtidoRecibidoEnDosComputadorasSeAvisa() {
        assertTrue(admin.recepciones().recibidosDosVeces().isEmpty());
        sql("INSERT INTO surtidos (id, folio, sucursal_id, forma_pago, total_costo_centavos, total_venta_centavos, usuario_id, fecha)"
                        + " VALUES ('s', 'SUR-9', '" + matriz.id() + "', 'CREDITO', 0, 0, '" + supervisor.id() + "', '" + Tiempo.ahora() + "')",
                "INSERT INTO recepciones_surtido (id, folio, surtido_id, sucursal_id, con_diferencia, usuario_id, fecha) VALUES ('r1', 'REC-9', 's', '"
                        + matriz.id() + "', 0, '" + supervisor.id() + "', '" + Tiempo.ahora() + "')",
                "INSERT INTO bajada_en_espera VALUES ('recepciones_surtido', 'r2', '{\"id\":\"r2\",\"surtido_id\":\"s\"}', 'UNIQUE', '"
                        + Tiempo.ahora() + "')");
        List<String> avisos = admin.recepciones().recibidosDosVeces();
        assertEquals(1, avisos.size());
        assertTrue(avisos.getFirst().contains("SUR-9"), avisos.getFirst());
    }

    @Test
    void loQueLlevaMasDeUnDiaSinPoderEntrarSeAvisaUnaSolaVez() {
        unSurtidoRecibidoEnDosComputadorasSeAvisa();
        String hace2 = Tiempo.formatear(java.time.Instant.now().minus(java.time.Duration.ofDays(2)));
        sql("UPDATE bajada_en_espera SET desde = '" + hace2 + "'",
                "INSERT INTO bajada_en_espera VALUES ('recepcion_surtido_detalle', 'x', '{\"recepcion_id\":\"r2\"}', 'FK', '" + hace2 + "')",
                "INSERT INTO bajada_en_espera VALUES ('ventas', 'v1', '{}', 'FK', '" + hace2 + "')",
                "INSERT INTO bajada_en_espera VALUES ('ventas', 'v2', '{}', 'FK', '" + hace2 + "')",
                "INSERT INTO bajada_en_espera VALUES ('gastos', 'g1', '{}', 'FK', '" + Tiempo.ahora() + "')");
        var atorados = com.cremerias.puntoventa.sync.PorEntrar.deMasDeUnDia(db, java.time.Instant.now());
        assertEquals(1, atorados.size(), "lo de hoy es normal y el surtido doble ya tiene su aviso: " + atorados);
        assertEquals("ventas", atorados.getFirst().tabla());
        assertEquals(2, atorados.getFirst().cuantos());
    }
}
