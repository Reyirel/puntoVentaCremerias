package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

/** En equipo, por presentación, con tope o que no se junta. La comisión que no está aquí no tiene nada de eso. */
public class CondicionComisionRepository {

    /** @param reparto IGUAL o SEGUN_VENTA; nulo si cada quien gana lo suyo */
    public record Fila(String presentacionId, String presentacion, String reparto, long topeCentavos, boolean soloLaMejor) {
    }

    public Map<String, Fila> todas(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT k.id, k.presentacion_id, p.nombre, k.reparto, k.tope_centavos, k.solo_la_mejor
                FROM condiciones_comision k LEFT JOIN presentaciones p ON p.id = k.presentacion_id""");
             ResultSet rs = ps.executeQuery()) {
            Map<String, Fila> mapa = new HashMap<>();
            while (rs.next()) {
                mapa.put(rs.getString(1), new Fila(rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getBoolean(6)));
            }
            return mapa;
        }
    }

    /** Si ya estaba igual no escribe nada. */
    public void poner(Connection c, String reglaId, Fila f, String usuarioId) throws SQLException {
        Fila antes = todas(c).getOrDefault(reglaId, new Fila(null, null, null, 0, false));
        if (java.util.Objects.equals(antes.presentacionId(), f.presentacionId()) && java.util.Objects.equals(antes.reparto(), f.reparto())
                && antes.topeCentavos() == f.topeCentavos() && antes.soloLaMejor() == f.soloLaMejor()) {
            return;
        }
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO condiciones_comision (id, presentacion_id, reparto, tope_centavos, solo_la_mejor, usuario_id,
                                                  creado_en, actualizado_en)
                VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7)
                ON CONFLICT (id) DO UPDATE SET presentacion_id = excluded.presentacion_id, reparto = excluded.reparto,
                    tope_centavos = excluded.tope_centavos, solo_la_mejor = excluded.solo_la_mejor,
                    usuario_id = excluded.usuario_id, actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, reglaId);
            ps.setString(2, f.presentacionId());
            ps.setString(3, f.reparto());
            if (f.topeCentavos() > 0) {
                ps.setLong(4, f.topeCentavos());
            } else {
                ps.setNull(4, java.sql.Types.INTEGER);
            }
            ps.setInt(5, f.soloLaMejor() ? 1 : 0);
            ps.setString(6, usuarioId);
            ps.setString(7, ahora);
            ps.executeUpdate();
        }
    }
}
