package com.cremerias.puntoventa.service.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.DatosDemo;
import com.cremerias.puntoventa.service.DatosIniciales;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** La historia de un producto cuadra con su existencia y junta las ventas de un mismo día. */
class HistoriaProductoServiceTest {

    @TempDir
    Path carpeta;

    @Test
    void laHistoriaCuadraConLaExistenciaYCadaRenglonSigueAlAnterior() {
        Database db = new Database(carpeta.resolve("historia.db"));
        new Migraciones(db).aplicar();
        String matriz = new DatosIniciales(db, new PasswordHasher(4)).sembrarSiVacia();
        new DatosDemo(db).cargarSiVacio(matriz);
        String[] par = db.con(c -> {
            var rs = c.createStatement().executeQuery("""
                    SELECT producto_id, sucursal_id FROM movimientos_inventario
                    GROUP BY producto_id, sucursal_id ORDER BY COUNT(*) DESC LIMIT 1""");
            return rs.next() ? new String[] {rs.getString(1), rs.getString(2)} : null;
        });
        // Dos ventas el mismo día: deben salir en un solo renglón.
        db.con(c -> {
            for (int i = 0; i < 2; i++) {
                c.createStatement().executeUpdate("""
                        INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, tipo, cantidad, fecha)
                        VALUES ('prueba-venta-%d', '%s', '%s', 'VENTA', -1, '2030-01-01T18:00:0%dZ')"""
                        .formatted(i, par[0], par[1], i));
            }
            return null;
        });
        BigDecimal total = db.con(c -> {
            var rs = c.createStatement().executeQuery("SELECT SUM(cantidad) FROM movimientos_inventario"
                    + " WHERE producto_id = '" + par[0] + "' AND sucursal_id = '" + par[1] + "'");
            rs.next();
            return BigDecimal.valueOf(rs.getDouble(1));
        });

        List<HistoriaProductoService.Evento> h = new HistoriaProductoService(db).historia(par[0], par[1], 500);
        assertFalse(h.isEmpty());
        assertEquals(0, total.compareTo(h.get(0).despues()), "lo último que queda es la existencia");
        for (int i = 0; i + 1 < h.size(); i++) {
            assertEquals(0, h.get(i).antes().compareTo(h.get(i + 1).despues()));
        }
        assertEquals("VENTA", h.get(0).tipo());
        assertEquals(2, h.get(0).veces());
        assertEquals("Se vendió en 2 tickets", HistoriaProductoService.titulo(h.get(0)));
    }
}
