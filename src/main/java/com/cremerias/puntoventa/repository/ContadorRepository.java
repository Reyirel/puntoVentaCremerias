package com.cremerias.puntoventa.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Consecutivos locales (folios). Debe usarse dentro de una transacción. */
public class ContadorRepository {

    /**
     * Desde dónde empieza un contador que todavía no existe. Se sube al poner un respaldo: si ese tipo de folio se
     * estrenó después del respaldo, la caja ya no se acuerda de él, pero sus folios ya se usaron.
     */
    public static final String BASE = "folio:base";

    public long siguiente(Connection c, String clave) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO contadores (clave, valor) VALUES (?, 1 + COALESCE((SELECT valor FROM contadores WHERE clave = ?), 0))
                ON CONFLICT (clave) DO UPDATE SET valor = valor + 1""")) {
            ps.setString(1, clave);
            ps.setString(2, BASE);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT valor FROM contadores WHERE clave = ?")) {
            ps.setString(1, clave);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }
}
