package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.Tiempo;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Productos que una tienda dejó de vender, aunque las demás lo sigan vendiendo. Lo que le queda sigue en su inventario:
 * se puede regresar o mandar a otra, pero no se vende, no se pide solo y no se le surte.
 */
public class SuspensionRepository {

    /** Para consultas con un renglón {@code l} que tenga sucursal_id y producto_id. */
    public static final String SUSPENDIDO = """
            EXISTS (SELECT 1 FROM suspensiones_sucursal z WHERE z.sucursal_id = l.sucursal_id
                    AND z.producto_id = l.producto_id AND z.suspendido_en IS NOT NULL)""";

    public Set<String> deSucursal(Connection c, String sucursalId) throws SQLException {
        return ids(c, "SELECT producto_id FROM suspensiones_sucursal WHERE sucursal_id = ? AND suspendido_en IS NOT NULL",
                sucursalId);
    }

    /** Las tiendas que dejaron de vender ese producto. */
    public Set<String> deProducto(Connection c, String productoId) throws SQLException {
        return ids(c, "SELECT sucursal_id FROM suspensiones_sucursal WHERE producto_id = ? AND suspendido_en IS NOT NULL",
                productoId);
    }

    public boolean suspendido(Connection c, String sucursalId, String productoId) throws SQLException {
        return deSucursal(c, sucursalId).contains(productoId);
    }

    public void suspender(Connection c, String sucursalId, String productoId, String usuarioId) throws SQLException {
        poner(c, sucursalId, productoId, Tiempo.ahora(), usuarioId);
    }

    /** Vuelve a venderse. Si no estaba suspendido no escribe nada. */
    public void reanudar(Connection c, String sucursalId, String productoId, String usuarioId) throws SQLException {
        if (suspendido(c, sucursalId, productoId)) {
            poner(c, sucursalId, productoId, null, usuarioId);
        }
    }

    private static void poner(Connection c, String sucursalId, String productoId, String desde, String usuarioId)
            throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO suspensiones_sucursal (id, sucursal_id, producto_id, suspendido_en, usuario_id, creado_en,
                                                   actualizado_en) VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET suspendido_en = excluded.suspendido_en, usuario_id = excluded.usuario_id,
                                               actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, UUID.nameUUIDFromBytes(("suspension|" + sucursalId + "|" + productoId)
                    .getBytes(StandardCharsets.UTF_8)).toString());
            ps.setString(2, sucursalId);
            ps.setString(3, productoId);
            ps.setString(4, desde);
            ps.setString(5, usuarioId);
            ps.setString(6, ahora);
            ps.setString(7, ahora);
            ps.executeUpdate();
        }
    }

    private static Set<String> ids(Connection c, String sql, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                Set<String> ids = new HashSet<>();
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
                return ids;
            }
        }
    }
}
