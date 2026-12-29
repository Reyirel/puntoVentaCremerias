package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.Tiempo;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Semanas de sueldo y bonos que ya se pagaron. */
public class PagoPersonalRepository {

    /** Un bono pagado, con lo que decía su regla ese día. */
    public record Bono(String id, String usuarioId, String usuario, String reglaId, String concepto, String condicion,
                       String periodo, LocalDate inicio, LocalDate fin, String logrado, long importe, String pagadoEn) {
    }

    public void pagarSueldo(Connection c, String sucursalId, String usuarioId, LocalDate lunes, String periodo,
                            long importe, String quien) throws SQLException {
        guardar(c, "SUELDO", usuarioId, sucursalId, null, "Sueldo y comida", null, periodo, lunes, lunes.plusDays(6),
                null, importe, quien);
    }

    public void pagarBono(Connection c, String usuarioId, String reglaId, String concepto, String condicion,
                          String periodo, LocalDate inicio, LocalDate fin, String logrado, long importe, String quien)
            throws SQLException {
        guardar(c, "BONO", usuarioId, null, reglaId, concepto, condicion, periodo, inicio, fin, logrado, importe, quien);
    }

    private static void guardar(Connection c, String tipo, String usuarioId, String sucursalId, String reglaId,
                                String concepto, String condicion, String periodo, LocalDate inicio, LocalDate fin,
                                String logrado, long importe, String quien) throws SQLException {
        String ahora = Tiempo.ahora();
        // El mismo pago tiene el mismo id en cualquier computadora.
        String id = UUID.nameUUIDFromBytes(String.join("|", tipo, usuarioId, String.valueOf(sucursalId),
                String.valueOf(reglaId), inicio.toString(), fin.toString()).getBytes(StandardCharsets.UTF_8)).toString();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO pagos_personal (id, tipo, usuario_id, sucursal_id, regla_id, concepto, condicion, periodo,
                                            periodo_inicio, periodo_fin, logrado, importe_centavos, pagado_en, pagado_por,
                                            creado_en, actualizado_en)
                VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?13, ?13)
                ON CONFLICT (id) DO UPDATE SET concepto = excluded.concepto, condicion = excluded.condicion,
                    periodo = excluded.periodo, logrado = excluded.logrado, importe_centavos = excluded.importe_centavos,
                    pagado_en = excluded.pagado_en, pagado_por = excluded.pagado_por, eliminado_en = NULL,
                    actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, id);
            ps.setString(2, tipo);
            ps.setString(3, usuarioId);
            ps.setString(4, sucursalId);
            ps.setString(5, reglaId);
            ps.setString(6, concepto);
            ps.setString(7, condicion);
            ps.setString(8, periodo);
            ps.setString(9, inicio.toString());
            ps.setString(10, fin.toString());
            ps.setString(11, logrado);
            ps.setLong(12, importe);
            ps.setString(13, ahora);
            ps.setString(14, quien);
            ps.executeUpdate();
        }
    }

    /** Deja de estar pagado. Devuelve si lo estaba. */
    public boolean quitarSueldo(Connection c, String sucursalId, String usuarioId, LocalDate lunes) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE pagos_personal SET eliminado_en = ?1, actualizado_en = ?1
                WHERE tipo = 'SUELDO' AND eliminado_en IS NULL AND sucursal_id = ?2 AND usuario_id = ?3
                  AND periodo_inicio = ?4""")) {
            ps.setString(1, Tiempo.ahora());
            ps.setString(2, sucursalId);
            ps.setString(3, usuarioId);
            ps.setString(4, lunes.toString());
            return ps.executeUpdate() > 0;
        }
    }

    public boolean quitarBono(Connection c, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE pagos_personal SET eliminado_en = ?1, actualizado_en = ?1
                WHERE id = ?2 AND tipo = 'BONO' AND eliminado_en IS NULL""")) {
            ps.setString(1, Tiempo.ahora());
            ps.setString(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean tieneBonos(Connection c, String reglaId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM pagos_personal WHERE tipo = 'BONO' AND eliminado_en IS NULL AND regla_id = ? LIMIT 1")) {
            ps.setString(1, reglaId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Las comisiones ya pagadas de los periodos que terminaron en esas fechas, como en «Comisiones ganadas». Cuentan en la
     * tienda de la comisión; si es de todas, en la que más vendió esa persona en el periodo, o en la suya.
     */
    public long comisionesPagadas(Connection c, String sucursalId, LocalDate desde, LocalDate hasta) throws SQLException {
        String zona = java.time.ZoneId.systemDefault().getId();
        long suma = 0;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT p.usuario_id, p.periodo_inicio, p.periodo_fin, p.importe_centavos,
                       COALESCE(r.sucursal_id, g.sucursal_id), u.sucursal_id
                FROM pagos_personal p JOIN usuarios u ON u.id = p.usuario_id
                LEFT JOIN reglas_comision r ON r.id = p.regla_id
                LEFT JOIN comisiones_ganancia g ON g.id = p.regla_id
                WHERE p.tipo = 'BONO' AND p.eliminado_en IS NULL AND p.periodo_fin >= ? AND p.periodo_fin <= ?""");
             PreparedStatement vendio = c.prepareStatement("""
                SELECT sucursal_id FROM ventas WHERE usuario_id = ? AND estado = 'COMPLETADA' AND fecha >= ? AND fecha < ?
                GROUP BY sucursal_id ORDER BY SUM(total_centavos) DESC, sucursal_id LIMIT 1""")) {
            ps.setString(1, desde.toString());
            ps.setString(2, hasta.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String tienda = rs.getString(5);
                    if (tienda == null) {
                        vendio.setString(1, rs.getString(1));
                        vendio.setString(2, medianoche(rs.getString(2), 0, zona));
                        vendio.setString(3, medianoche(rs.getString(3), 1, zona));
                        try (ResultSet v = vendio.executeQuery()) {
                            tienda = v.next() ? v.getString(1) : rs.getString(6);
                        }
                    }
                    if (sucursalId.equals(tienda)) {
                        suma += rs.getLong(4);
                    }
                }
            }
        }
        return suma;
    }

    private static String medianoche(String dia, int mas, String zona) {
        return Tiempo.formatear(LocalDate.parse(dia).plusDays(mas).atStartOfDay(java.time.ZoneId.of(zona)).toInstant());
    }

    /** Los bonos pagados cuyas fechas tocan ese rango. */
    public List<Bono> bonos(Connection c, LocalDate desde, LocalDate hasta) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT p.id, p.usuario_id, u.nombre_completo, p.regla_id, p.concepto, p.condicion, p.periodo,
                       p.periodo_inicio, p.periodo_fin, p.logrado, p.importe_centavos, p.pagado_en
                FROM pagos_personal p JOIN usuarios u ON u.id = p.usuario_id
                WHERE p.tipo = 'BONO' AND p.eliminado_en IS NULL AND p.periodo_fin >= ? AND p.periodo_inicio <= ?
                ORDER BY p.periodo_inicio, u.nombre_completo COLLATE NOCASE""")) {
            ps.setString(1, desde.toString());
            ps.setString(2, hasta.toString());
            try (ResultSet rs = ps.executeQuery()) {
                List<Bono> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(new Bono(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            rs.getString(6), rs.getString(7), LocalDate.parse(rs.getString(8)),
                            LocalDate.parse(rs.getString(9)), rs.getString(10), rs.getLong(11), rs.getString(12)));
                }
                return lista;
            }
        }
    }
}
