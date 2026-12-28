package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Desde y hasta cuándo vale cada comisión. La que no está aquí vale siempre. */
public class VigenciaComisionRepository {

    private static final Fechas SIEMPRE = new Fechas(null, null);

    /** Nulos: sin límite de ese lado. */
    public record Fechas(LocalDate desde, LocalDate hasta) {
    }

    public Map<String, Fechas> todas(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id, desde, hasta FROM vigencias_comision");
             ResultSet rs = ps.executeQuery()) {
            Map<String, Fechas> mapa = new HashMap<>();
            while (rs.next()) {
                mapa.put(rs.getString(1), new Fechas(fecha(rs.getString(2)), fecha(rs.getString(3))));
            }
            return mapa;
        }
    }

    /** Si ya tenía esas fechas no escribe nada. */
    public void poner(Connection c, String reglaId, LocalDate desde, LocalDate hasta, String usuarioId) throws SQLException {
        if (todas(c).getOrDefault(reglaId, SIEMPRE).equals(new Fechas(desde, hasta))) {
            return;
        }
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO vigencias_comision (id, desde, hasta, usuario_id, creado_en, actualizado_en)
                VALUES (?1, ?2, ?3, ?4, ?5, ?5)
                ON CONFLICT (id) DO UPDATE SET desde = excluded.desde, hasta = excluded.hasta,
                    usuario_id = excluded.usuario_id, actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, reglaId);
            ps.setString(2, desde == null ? null : desde.toString());
            ps.setString(3, hasta == null ? null : hasta.toString());
            ps.setString(4, usuarioId);
            ps.setString(5, ahora);
            ps.executeUpdate();
        }
    }

    private static LocalDate fecha(String t) {
        return t == null ? null : LocalDate.parse(t);
    }
}
