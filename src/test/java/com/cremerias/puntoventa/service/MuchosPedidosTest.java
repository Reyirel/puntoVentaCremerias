package com.cremerias.puntoventa.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Con muchas sucursales se juntan cientos de pedidos: no se puede perder ninguno, y menos el que más lleva esperando. */
class MuchosPedidosTest extends EscenarioBase {

    @Test
    void seVenTodosLosPedidosPendientesAunqueSeanMasDeQuinientos() {
        int antes = admin.ordenes().pendientes().size();
        String cuenta = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 620) ";
        db.con(c -> {
            c.createStatement().executeUpdate(cuenta + "INSERT INTO productos (id, clave, nombre, unidad, precio_centavos, "
                    + "creado_en, actualizado_en) SELECT 'mp' || i, 'MP' || i, 'Producto ' || i, 'PZA', 100, "
                    + "'2026-01-01T00:00:00.000Z', '2026-01-01T00:00:00.000Z' FROM n");
            return c.createStatement().executeUpdate(cuenta + "INSERT INTO ordenes_reabastecimiento (id, folio, sucursal_id, "
                    + "producto_id, existencia, minimo, maximo, cantidad_sugerida, creado_en) SELECT 'mo' || i, 'MO-' || i, '"
                    + matriz.id() + "', 'mp' || i, 0, 5, 10, 10, strftime('%Y-%m-%dT%H:%M:%fZ', '2026-01-01', '+' || i || ' minutes') "
                    + "FROM n");
        });

        var pendientes = admin.ordenes().pendientes();
        assertEquals(antes + 620, pendientes.size());
        assertEquals(admin.ordenes().contarPendientes(), pendientes.size());
        assertTrue(pendientes.stream().anyMatch(o -> o.id().equals("mo1")), "Falta el que más lleva esperando");
    }
}
