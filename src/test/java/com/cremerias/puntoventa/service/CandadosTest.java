package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.DatabaseException;
import com.cremerias.puntoventa.model.Ticket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo guardado no se cambia ni con una falla del programa: lo rechaza la base. */
class CandadosTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private int aMano(String sql) {
        return db.con(c -> c.createStatement().executeUpdate(sql));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE ventas SET total_centavos = total_centavos - 100", "UPDATE ventas SET fecha = '2020-01-01T00:00:00.000Z'",
            "DELETE FROM ventas", "UPDATE venta_detalle SET cantidad = 9", "UPDATE venta_detalle SET importe_centavos = 1",
            "DELETE FROM venta_detalle", "UPDATE venta_pagos SET metodo = 'TARJETA'", "DELETE FROM venta_pagos",
            "UPDATE movimientos_inventario SET cantidad = 0", "DELETE FROM movimientos_inventario",
            "UPDATE movimientos_caja SET monto_centavos = 1", "DELETE FROM movimientos_caja",
            "UPDATE turnos_caja SET diferencia_centavos = 0", "UPDATE turnos_caja SET estado = 'ABIERTO'",
            "UPDATE turnos_caja SET efectivo_contado_centavos = 5", "DELETE FROM turnos_caja",
            "UPDATE bitacora SET descripcion = 'nada'", "DELETE FROM bitacora"})
    void aManoNoSePuede(String sql) {
        var turno = caja.abrir(cajero, 0);
        vender(turno, articulo(LECHE), "2");
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.ENTRADA, 5000, "Cambio", cajero.usuario(), null);
        db.con(c -> c.createStatement().executeUpdate("UPDATE turnos_caja SET estado = 'CERRADO',"
                + " cerrado_en = '2026-01-01T00:00:00.000Z', efectivo_esperado_centavos = 100,"
                + " efectivo_contado_centavos = 90, diferencia_centavos = -10"));
        DatabaseException e = assertThrows(DatabaseException.class, () -> aMano(sql));
        String causa = e.getCause().getMessage();
        assertTrue(causa.contains("no se"), causa);
    }

    @Test
    void cancelarSiguePudiendoseYNoSeDeshace() {
        var turno = caja.abrir(cajero, 0);
        Ticket t = vender(turno, articulo(LECHE), "2");
        ventas.cancelar(t.ventaId(), turno, cajero.usuario(), supervisor, "Se equivocó");
        assertThrows(DatabaseException.class, () -> aMano("UPDATE ventas SET estado = 'COMPLETADA'"));
    }

    @Test
    void elCorteQueLlegaDeLaNubeSiEntra() {
        caja.abrir(cajero, 0);
        aMano("UPDATE turnos_caja SET estado = 'CERRADO', efectivo_contado_centavos = 90");
        aMano("UPDATE turnos_caja SET efectivo_contado_centavos = 95, sincronizado_en = '2026-12-29T00:00:00.000Z'");
    }

    @Test
    void milesDeVentasDeUnGramoCuadranExactas() {
        String producto = articulo(LECHE).productoId();
        String antes = existencia(producto, matriz.id()).toPlainString();
        Candados.sin(db, c -> c.createStatement().executeUpdate("""
                WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 30000)
                INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, tipo, cantidad, fecha)
                SELECT 'g' || i, '%s', '%s', CASE i %% 2 WHEN 0 THEN 'ENTRADA' ELSE 'VENTA' END,
                       CASE i %% 2 WHEN 0 THEN 0.001 ELSE -0.001 END * (1 + (i - 1) / 2 %% 7), '2026-12-29T00:00:00.000Z' FROM n"""
                .formatted(producto, matriz.id())));
        long enteros = db.con(c -> {
            var rs = c.createStatement().executeQuery("SELECT SUM(milesimas), typeof(SUM(milesimas)) FROM movimientos_inventario"
                    + " WHERE id LIKE 'g%'");
            rs.next();
            assertEquals("integer", rs.getString(2));
            return rs.getLong(1);
        });
        assertEquals(0, enteros);
        assertEquals(0, new BigDecimal(antes).compareTo(existencia(producto, matriz.id())));
    }
}
