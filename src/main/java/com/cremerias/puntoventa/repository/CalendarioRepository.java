package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.model.DiaEspecial;
import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.util.Tiempo;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Lo que cambia el horario de siempre de una persona: sus minutos de tolerancia y sus días especiales. */
public class CalendarioRepository {

    public int tolerancia(Connection c, String empleadoId) throws SQLException {
        return tolerancias(c).getOrDefault(empleadoId, 0);
    }

    public Map<String, Integer> tolerancias(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id, minutos FROM tolerancias_horario");
             ResultSet rs = ps.executeQuery()) {
            Map<String, Integer> mapa = new HashMap<>();
            while (rs.next()) {
                mapa.put(rs.getString(1), rs.getInt(2));
            }
            return mapa;
        }
    }

    /** Si ya tenía esos minutos no escribe nada. */
    public void ponerTolerancia(Connection c, String empleadoId, int minutos, String usuarioId) throws SQLException {
        if (tolerancia(c, empleadoId) == minutos) {
            return;
        }
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO tolerancias_horario (id, minutos, usuario_id, creado_en, actualizado_en) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET minutos = excluded.minutos, usuario_id = excluded.usuario_id,
                                               actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, empleadoId);
            ps.setInt(2, minutos);
            ps.setString(3, usuarioId);
            ps.setString(4, ahora);
            ps.setString(5, ahora);
            ps.executeUpdate();
        }
    }

    /** Los días especiales en esas fechas, por empleado y fecha. */
    public Map<String, Map<LocalDate, DiaEspecial>> dias(Connection c, LocalDate desde, LocalDate hasta) throws SQLException {
        Map<String, Map<LocalDate, DiaEspecial>> mapa = new HashMap<>();
        for (DiaEspecial d : consultar(c, "fecha >= ? AND fecha <= ?", desde.toString(), hasta.toString())) {
            mapa.computeIfAbsent(d.empleadoId(), k -> new HashMap<>()).put(d.fecha(), d);
        }
        return mapa;
    }

    /** @return el de ese día, o null si trabaja con su horario de siempre */
    public DiaEspecial dia(Connection c, String empleadoId, LocalDate fecha) throws SQLException {
        return consultar(c, "empleado_id = ? AND fecha = ?", empleadoId, fecha.toString()).stream().findFirst().orElse(null);
    }

    public List<DiaEspecial> desde(Connection c, String empleadoId, LocalDate desde) throws SQLException {
        return consultar(c, "empleado_id = ? AND fecha >= ?", empleadoId, desde.toString());
    }

    public void poner(Connection c, String empleadoId, LocalDate fecha, HorarioDia h, String motivo, String usuarioId)
            throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO dias_especiales (id, empleado_id, fecha, labora, entrada, salida, descanso_inicio, descanso_fin,
                                             motivo, quitado_en, usuario_id, creado_en, actualizado_en)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET labora = excluded.labora, entrada = excluded.entrada, salida = excluded.salida,
                    descanso_inicio = excluded.descanso_inicio, descanso_fin = excluded.descanso_fin, motivo = excluded.motivo,
                    quitado_en = NULL, usuario_id = excluded.usuario_id, actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, UUID.nameUUIDFromBytes(("dia|" + empleadoId + "|" + fecha).getBytes(StandardCharsets.UTF_8)).toString());
            ps.setString(2, empleadoId);
            ps.setString(3, fecha.toString());
            ps.setBoolean(4, h.labora());
            ps.setString(5, texto(h.labora() ? h.entrada() : null));
            ps.setString(6, texto(h.labora() ? h.salida() : null));
            ps.setString(7, texto(h.tieneDescanso() ? h.descansoInicio() : null));
            ps.setString(8, texto(h.tieneDescanso() ? h.descansoFin() : null));
            ps.setString(9, motivo);
            ps.setString(10, usuarioId);
            ps.setString(11, ahora);
            ps.setString(12, ahora);
            ps.executeUpdate();
        }
    }

    public void quitar(Connection c, String id, String usuarioId) throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE dias_especiales SET quitado_en = ?, usuario_id = ?, actualizado_en = ? WHERE id = ? AND quitado_en IS NULL")) {
            ps.setString(1, ahora);
            ps.setString(2, usuarioId);
            ps.setString(3, ahora);
            ps.setString(4, id);
            ps.executeUpdate();
        }
    }

    private static List<DiaEspecial> consultar(Connection c, String filtro, String uno, String dos) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id, empleado_id, fecha, labora, entrada, salida, descanso_inicio, descanso_fin, motivo
                FROM dias_especiales WHERE quitado_en IS NULL AND\s""" + filtro + " ORDER BY fecha")) {
            ps.setString(1, uno);
            ps.setString(2, dos);
            try (ResultSet rs = ps.executeQuery()) {
                List<DiaEspecial> lista = new ArrayList<>();
                while (rs.next()) {
                    LocalDate fecha = LocalDate.parse(rs.getString(3));
                    lista.add(new DiaEspecial(rs.getString(1), rs.getString(2), fecha,
                            new HorarioDia(fecha.getDayOfWeek(), rs.getBoolean(4), hora(rs.getString(5)), hora(rs.getString(6)),
                                    hora(rs.getString(7)), hora(rs.getString(8))), rs.getString(9)));
                }
                return lista;
            }
        }
    }

    private static LocalTime hora(String t) {
        return t == null ? null : LocalTime.parse(t);
    }

    private static String texto(LocalTime t) {
        return t == null ? null : t.toString();
    }
}
