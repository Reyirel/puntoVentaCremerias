package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.InventarioRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Regresa un paquete armado o un producto convertido a como estaba: lo nuevo sale y lo que se usó vuelve a su misma
 * entrada, con su costo y su caducidad. Solo si de lo nuevo no se ha movido nada.
 */
public final class DeshacerConversion {

    /** Para las consultas: esa entrada nueva ya se deshizo. Va con el número de la entrada en {@code %s}. */
    public static final String DESHECHA = "EXISTS (SELECT 1 FROM movimientos_inventario q WHERE q.lote_id = %s"
            + " AND q.tipo = 'TRANSFORMACION_ENTRADA' AND q.cantidad < 0)";

    private DeshacerConversion() {
    }

    /**
     * @param id        el paquete armado o la conversión
     * @param loteNuevo la entrada que creó
     * @param nombre    lo que se obtuvo, para decir qué ya se movió
     */
    public static void aplicar(Connection c, InventarioRepository inventario, String id, String loteNuevo, String nombre,
                               String notas, Usuario quien) throws SQLException {
        record Movimiento(String producto, String sucursal, String lote, String tipo, BigDecimal cantidad, String nombre,
                          String fecha) {
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT " + DESHECHA.formatted("?1")
                + ", (SELECT COUNT(*) FROM movimientos_inventario WHERE lote_id = ?1)")) {
            ps.setString(1, loteNuevo);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                if (rs.getInt(1) == 1) {
                    throw new IllegalStateException("Eso ya se había deshecho.");
                }
                if (rs.getInt(2) != 1) {
                    throw new IllegalStateException("De «" + nombre + "» ya se vendió, se mandó o se ajustó algo, así que ya no se "
                            + "puede deshacer. Si sobra o falta, corrígelo en «Ajustes de inventario».");
                }
            }
        }
        List<Movimiento> movimientos = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT m.producto_id, m.sucursal_id, m.lote_id, m.tipo, m.cantidad, p.nombre, m.fecha
                FROM movimientos_inventario m JOIN productos p ON p.id = m.producto_id
                WHERE m.referencia_id = ? AND m.tipo IN ('TRANSFORMACION_SALIDA', 'TRANSFORMACION_ENTRADA')
                ORDER BY m.rowid DESC""")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    movimientos.add(new Movimiento(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            BigDecimal.valueOf(rs.getDouble(5)).setScale(3, RoundingMode.HALF_UP), rs.getString(6), rs.getString(7)));
                }
            }
        }
        for (Movimiento m : movimientos) {
            AjusteService.exigirSinRevisar(c, m.producto(), m.nombre(), m.sucursal(), m.fecha());
        }
        // Con otra referencia: lo que se gana de cada conversión se calcula con los movimientos de la suya.
        String referencia = UUID.nameUUIDFromBytes(("deshacer:" + id).getBytes(StandardCharsets.UTF_8)).toString();
        for (Movimiento m : movimientos) {
            inventario.registrar(c, m.producto(), m.sucursal(), m.lote(), m.tipo(), m.cantidad().negate(), referencia, quien.id(),
                    notas);
        }
    }
}
