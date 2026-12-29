package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;

public class SesionRepository {

    public void abrir(Connection c, String id, String usuarioId, String dispositivoId, Instant inicio,
                      ModoConexion modo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO sesiones (id, usuario_id, dispositivo_id, inicio, modo)
                VALUES (?, ?, ?, ?, ?)""")) {
            ps.setString(1, id);
            ps.setString(2, usuarioId);
            ps.setString(3, dispositivoId);
            ps.setString(4, Tiempo.formatear(inicio));
            ps.setString(5, modo.name());
            ps.executeUpdate();
        }
    }

    /** Si la hora se corrigió con la sesión abierta, la entrada pudo quedar después de la salida: baja con ella. */
    public void cerrar(Connection c, String id, Instant fin, String motivo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE sesiones SET fin = ?1, inicio = MIN(inicio, ?1), motivo_cierre = ?2 WHERE id = ?3 AND fin IS NULL")) {
            ps.setString(1, Tiempo.formatear(fin));
            ps.setString(2, motivo);
            ps.setString(3, id);
            ps.executeUpdate();
        }
    }

    /** Cierra sesiones que quedaron abiertas (ej. la app se cerró por un apagón). */
    public int cerrarHuerfanas(Connection c, String dispositivoId, Instant fin) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE sesiones SET fin = ?1, inicio = MIN(inicio, ?1), motivo_cierre = 'CIERRE_INESPERADO'
                WHERE dispositivo_id = ?2 AND fin IS NULL""")) {
            ps.setString(1, Tiempo.formatear(fin));
            ps.setString(2, dispositivoId);
            return ps.executeUpdate();
        }
    }
}
