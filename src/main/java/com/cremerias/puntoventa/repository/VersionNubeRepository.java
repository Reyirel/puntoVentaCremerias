package com.cremerias.puntoventa.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Set;

/** De cada registro compartido, la fecha de la versión que esta caja le conoce a la nube. */
public class VersionNubeRepository {

    /** Lo que se puede dar de baja y comparten varias cajas. */
    public static final Set<String> TABLAS = Set.of("sucursales", "usuarios", "categorias", "productos", "presentaciones",
            "proveedores", "reglas_precio", "escalas_precio", "reglas_comision", "comisiones_ganancia");

    /** Nulo si no se sabe. */
    public String conocida(Connection c, String tabla, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT actualizado_en FROM version_en_nube WHERE tabla = ? AND registro_id = ?")) {
            ps.setString(1, tabla);
            ps.setString(2, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public void anotar(Connection c, String tabla, String id, String actualizadoEn) throws SQLException {
        if (!TABLAS.contains(tabla) || actualizadoEn == null || actualizadoEn.isBlank()) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO version_en_nube (tabla, registro_id, actualizado_en) VALUES (?, ?, ?)
                ON CONFLICT (tabla, registro_id) DO UPDATE SET actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, tabla);
            ps.setString(2, id);
            ps.setString(3, actualizadoEn);
            ps.executeUpdate();
        }
    }
}
