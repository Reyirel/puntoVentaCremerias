package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.FechaSql;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Órdenes de reabastecimiento que las sucursales generan al llegar a su mínimo. */
public class OrdenRepository {

    public record Limite(BigDecimal minimo, BigDecimal maximo) {
    }

    public record Orden(String id, String folio, String sucursalId, String sucursal, String productoId,
                        String producto, String unidad, BigDecimal existencia, BigDecimal minimo, BigDecimal maximo,
                        BigDecimal cantidadSugerida, String estado, Instant creadoEn, String resueltoPor,
                        Instant resueltoEn, String motivoRechazo, String surtidoId) {
    }

    /**
     * Lo que la tienda tiene y necesita ahora: desde que se pidió pudo seguir vendiendo. Se calcula al verlo y no se
     * guarda: si la caja reescribiera su pedido sin internet, al subirlo reviviría uno que ya se atendió.
     * Es todo lo que hay menos lo caducado: revisar la fecha movimiento por movimiento tardaba segundos con los meses.
     */
    private static String tieneHoy() {
        return """
            ROUND(COALESCE((SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) / 1000.0 FROM movimientos_inventario m
                 WHERE m.producto_id = o.producto_id AND m.sucursal_id = o.sucursal_id), 0)
                 - COALESCE((SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) / 1000.0 FROM lotes x
                     JOIN caducidades_lote k ON k.id = x.id AND k.caduca_el < %s
                     JOIN movimientos_inventario m ON m.lote_id = x.id
                     WHERE x.producto_id = o.producto_id AND x.sucursal_id = o.sucursal_id), 0), 3)""".formatted(FechaSql.hoy());
    }

    private static String alDia() {
        return " " + tieneHoy() + """
             AS existencia_hoy,
                       (SELECT l.maximo FROM limites_sucursal l
                 WHERE l.producto_id = o.producto_id AND l.sucursal_id = o.sucursal_id) AS maximo_hoy,
            """;
    }

    /**
     * Un pedido que ya no hace falta se esconde: la tienda ya tiene su máximo, o volvió a pasar de su mínimo. No se cierra,
     * por lo mismo de arriba; si vuelve a bajar a su mínimo, sale otra vez. El que se hizo con la tienda arriba de su mínimo
     * es el resto de un surtido que se decidió dejar pedido: ese espera hasta que la tienda se llene. Si ya se llenó una vez,
     * se cumplió: por vender una pieza no vuelve a salir, hasta que baje a su mínimo.
     */
    private static String haceFalta() {
        return """
             NOT EXISTS (SELECT 1 FROM limites_sucursal l
                 WHERE l.producto_id = o.producto_id AND l.sucursal_id = o.sucursal_id
                   AND (l.maximo <= MAX(0, %1$s)
                        OR (l.minimo < %1$s AND (o.existencia <= o.minimo OR EXISTS (
                            SELECT 1 FROM (SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) OVER w / 1000.0 AS habia, LEAD(m.fecha) OVER w AS hasta
                                           FROM movimientos_inventario m
                                           WHERE m.producto_id = o.producto_id AND m.sucursal_id = o.sucursal_id
                                             AND NOT EXISTS (SELECT 1 FROM caducidades_lote k WHERE k.id = m.lote_id
                                                             AND k.caduca_el < %2$s)
                                           WINDOW w AS (ORDER BY m.fecha, m.rowid)) h
                            WHERE ROUND(h.habia, 3) >= l.maximo AND (h.hasta IS NULL OR h.hasta > o.creado_en))))))
            """.formatted(tieneHoy(), FechaSql.hoy());
    }

    public Optional<Limite> limite(Connection c, String sucursalId, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT minimo, maximo FROM limites_sucursal WHERE sucursal_id = ? AND producto_id = ?")) {
            ps.setString(1, sucursalId);
            ps.setString(2, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? Optional.of(new Limite(ProductoRepository.decimal(rs, "minimo"), ProductoRepository.decimal(rs, "maximo")))
                        : Optional.empty();
            }
        }
    }

    public boolean hayPendiente(Connection c, String sucursalId, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT 1 FROM ordenes_reabastecimiento
                WHERE sucursal_id = ? AND producto_id = ? AND estado = 'PENDIENTE'""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Lo último que pidió se rechazó y desde entonces ni ha salido nada, ni se cambió su mínimo, ni empezó otra temporada: no se vuelve a pedir. */
    public boolean sigueRechazado(Connection c, String sucursalId, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT o.estado = 'RECHAZADA'
                   AND NOT EXISTS (SELECT 1 FROM limites_sucursal l WHERE l.sucursal_id = o.sucursal_id
                                   AND l.producto_id = o.producto_id AND l.actualizado_en >= o.resuelto_en)
                   AND NOT EXISTS (SELECT 1 FROM movimientos_inventario m WHERE m.producto_id = o.producto_id
                                   AND m.sucursal_id = o.sucursal_id AND m.cantidad < 0 AND m.fecha >= o.resuelto_en)
                   AND NOT EXISTS (SELECT 1 FROM productos p WHERE p.id = o.producto_id AND p.disponibilidad = 'TEMPORADA'
                                   AND p.temporada_desde > %s)
                FROM ordenes_reabastecimiento o WHERE o.sucursal_id = ? AND o.producto_id = ?
                ORDER BY o.creado_en DESC, o.rowid DESC LIMIT 1""".formatted(FechaSql.dia("o.resuelto_en")))) {
            ps.setString(1, sucursalId);
            ps.setString(2, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    /** Lo que esa sucursal ya había pedido de estos productos. */
    public List<String> pendientesDe(Connection c, String sucursalId, java.util.Collection<String> productos)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id, producto_id FROM ordenes_reabastecimiento WHERE sucursal_id = ? AND estado = 'PENDIENTE'""")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> ids = new ArrayList<>();
                while (rs.next()) {
                    if (productos.contains(rs.getString(2))) {
                        ids.add(rs.getString(1));
                    }
                }
                return ids;
            }
        }
    }

    public String insertar(Connection c, String folio, String sucursalId, String productoId, BigDecimal existencia,
                           Limite limite, BigDecimal sugerida) throws SQLException {
        String id = Ids.nuevo();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO ordenes_reabastecimiento (id, folio, sucursal_id, producto_id, existencia, minimo, maximo,
                                                      cantidad_sugerida, creado_en)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, id);
            ps.setString(2, folio);
            ps.setString(3, sucursalId);
            ps.setString(4, productoId);
            ps.setBigDecimal(5, existencia);
            ps.setBigDecimal(6, limite.minimo());
            ps.setBigDecimal(7, limite.maximo());
            ps.setBigDecimal(8, sugerida);
            ps.setString(9, despuesDeLoAtendido(c, sucursalId, productoId));
            ps.executeUpdate();
        }
        return id;
    }

    /**
     * La hora del pedido nuevo, siempre después de lo último que se atendió de ese producto. La nube toma por repetido, y
     * cierra, el que no sea posterior: al mandar una parte, el pedido viejo se cierra y el del resto nace en el mismo instante.
     */
    private static String despuesDeLoAtendido(Connection c, String sucursalId, String productoId) throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT MAX(resuelto_en) FROM ordenes_reabastecimiento
                WHERE sucursal_id = ? AND producto_id = ? AND estado <> 'PENDIENTE'""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                String atendido = rs.next() ? rs.getString(1) : null;
                return atendido == null || atendido.compareTo(ahora) < 0 ? ahora
                        : Tiempo.formatear(Tiempo.leer(atendido).plusMillis(1));
            }
        }
    }

    public List<Orden> listar(Connection c, String estado, int limite) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT o.*, """ + alDia() + """
                       s.nombre AS sucursal, p.nombre AS producto, p.unidad, COALESCE(u.nombre_completo, '') AS resuelto_por_nombre
                FROM ordenes_reabastecimiento o
                JOIN sucursales s ON s.id = o.sucursal_id
                JOIN productos p ON p.id = o.producto_id
                LEFT JOIN usuarios u ON u.id = o.resuelto_por
                WHERE (? IS NULL AND o.estado <> 'PENDIENTE') OR (o.estado = ? AND (o.estado <> 'PENDIENTE'
                      OR (p.activo = 1 AND """ + haceFalta() + """
                )))
                ORDER BY o.creado_en DESC LIMIT ?""")) {
            ps.setString(1, estado);
            ps.setString(2, estado);
            ps.setInt(3, limite);
            try (ResultSet rs = ps.executeQuery()) {
                List<Orden> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(mapear(rs));
                }
                return lista;
            }
        }
    }

    public Optional<Orden> porId(Connection c, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT o.*, """ + alDia() + """
                       s.nombre AS sucursal, p.nombre AS producto, p.unidad, COALESCE(u.nombre_completo, '') AS resuelto_por_nombre
                FROM ordenes_reabastecimiento o
                JOIN sucursales s ON s.id = o.sucursal_id
                JOIN productos p ON p.id = o.producto_id
                LEFT JOIN usuarios u ON u.id = o.resuelto_por
                WHERE o.id = ?""")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapear(rs)) : Optional.empty();
            }
        }
    }

    public int contarPendientes(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                // Lo que terminó su temporada se esconde, no se rechaza: si vuelve, su pedido sigue ahí.
                "SELECT COUNT(*) FROM ordenes_reabastecimiento o JOIN productos p ON p.id = o.producto_id "
                        + "WHERE o.estado = 'PENDIENTE' AND p.activo = 1 AND " + haceFalta());
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    public void resolver(Connection c, String id, String estado, String usuarioId, String motivo, String surtidoId)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE ordenes_reabastecimiento
                SET estado = ?, resuelto_por = ?, resuelto_en = ?, motivo_rechazo = ?, surtido_id = ?
                WHERE id = ? AND estado = 'PENDIENTE'""")) {
            ps.setString(1, estado);
            ps.setString(2, usuarioId);
            ps.setString(3, Tiempo.ahora());
            ps.setString(4, motivo);
            ps.setString(5, surtidoId);
            ps.setString(6, id);
            if (ps.executeUpdate() != 1) {
                throw new IllegalStateException("La orden ya había sido atendida.");
            }
        }
    }

    /** Cierra lo que seguía pidiendo una sucursal o un producto que ya se eliminó: nadie lo va a surtir. */
    public void cerrarDeSucursal(Connection c, String sucursalId, String usuarioId) throws SQLException {
        cerrar(c, "sucursal_id", sucursalId, usuarioId, "La sucursal se eliminó");
    }

    public void cerrarDeProducto(Connection c, String productoId, String usuarioId) throws SQLException {
        cerrar(c, "producto_id", productoId, usuarioId, "El producto se eliminó");
    }

    /** Quita el pedido pendiente de un producto en una sucursal. */
    public void cerrarDe(Connection c, String sucursalId, String productoId, String usuarioId, String motivo)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE ordenes_reabastecimiento SET estado = 'RECHAZADA', "
                + "resuelto_por = ?, resuelto_en = ?, motivo_rechazo = ? WHERE estado = 'PENDIENTE' AND sucursal_id = ?"
                + " AND producto_id = ?")) {
            ps.setString(1, usuarioId);
            ps.setString(2, Tiempo.ahora());
            ps.setString(3, motivo);
            ps.setString(4, sucursalId);
            ps.setString(5, productoId);
            ps.executeUpdate();
        }
    }

    private static void cerrar(Connection c, String columna, String id, String usuarioId, String motivo)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE ordenes_reabastecimiento SET estado = 'RECHAZADA', "
                + "resuelto_por = ?, resuelto_en = ?, motivo_rechazo = ? WHERE estado = 'PENDIENTE' AND " + columna + " = ?")) {
            ps.setString(1, usuarioId);
            ps.setString(2, Tiempo.ahora());
            ps.setString(3, motivo);
            ps.setString(4, id);
            ps.executeUpdate();
        }
    }

    private static Orden mapear(ResultSet rs) throws SQLException {
        BigDecimal existencia = ProductoRepository.decimal(rs, "existencia");
        BigDecimal maximo = ProductoRepository.decimal(rs, "maximo");
        BigDecimal sugerida = ProductoRepository.decimal(rs, "cantidad_sugerida");
        if ("PENDIENTE".equals(rs.getString("estado")) && rs.getObject("maximo_hoy") != null) {
            BigDecimal hoy = ProductoRepository.decimal(rs, "existencia_hoy");
            BigDecimal tope = ProductoRepository.decimal(rs, "maximo_hoy");
            BigDecimal falta = tope.subtract(hoy.max(BigDecimal.ZERO));
            if (falta.signum() > 0) {
                existencia = hoy;
                maximo = tope;
                sugerida = falta;
            }
        }
        return new Orden(rs.getString("id"), rs.getString("folio"), rs.getString("sucursal_id"), rs.getString("sucursal"),
                rs.getString("producto_id"), rs.getString("producto"), rs.getString("unidad"),
                existencia, ProductoRepository.decimal(rs, "minimo"), maximo, sugerida,
                rs.getString("estado"), Tiempo.leer(rs.getString("creado_en")), rs.getString("resuelto_por_nombre"),
                Tiempo.leer(rs.getString("resuelto_en")), rs.getString("motivo_rechazo"), rs.getString("surtido_id"));
    }
}
