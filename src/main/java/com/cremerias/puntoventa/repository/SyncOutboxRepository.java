package com.cremerias.puntoventa.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Cola de cambios locales por subir a la nube.
 *
 * <p>Mientras se suben, las filas quedan con {@code enviado_en = 'ENVIANDO'}: si el registro vuelve a
 * cambiar en ese momento, los triggers encolan una fila nueva (solo evitan duplicar las que siguen
 * en {@code NULL}) y el cambio no se pierde.
 */
public class SyncOutboxRepository {

    public static final String ENVIANDO = "ENVIANDO";
    /** Después de tantos intentos fallidos el cambio ya no va en cada vuelta: solo se intenta de vez en cuando. */
    public static final int MAX_INTENTOS = 20;

    public record Pendiente(long id, String tabla, String registroId) {
    }

    /** Registros que faltan de subir, contando los que van en camino: así el número no brinca a media subida. */
    public int contarPendientes(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM (SELECT DISTINCT tabla, registro_id"
                + " FROM sync_outbox WHERE enviado_en IS NULL OR enviado_en = '" + ENVIANDO + "')");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /** Cambios que la nube rechazó tantas veces que solo se reintentan de vez en cuando. */
    public int contarRechazados(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL AND intentos >= ?")) {
            ps.setInt(1, MAX_INTENTOS);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Un cambio que la nube no ha aceptado: qué es, cuántas veces se intentó y qué respondió. */
    public record ConProblema(long id, String tabla, String registroId, int intentos, String error, String creadoEn) {
    }

    /** A partir de cuántos intentos fallidos un cambio se muestra como problema (no por un tropiezo pasajero). */
    public static final int INTENTOS_PARA_AVISAR = 3;

    public int contarConProblema(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COUNT(*) FROM (SELECT DISTINCT tabla, registro_id FROM sync_outbox
                WHERE enviado_en IS NULL AND ultimo_error IS NOT NULL AND intentos >= ?)""")) {
            ps.setInt(1, INTENTOS_PARA_AVISAR);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public List<ConProblema> conProblema(Connection c, int limite) throws SQLException {
        List<ConProblema> lista = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id, tabla, registro_id, intentos, ultimo_error, creado_en FROM sync_outbox
                WHERE enviado_en IS NULL AND ultimo_error IS NOT NULL AND intentos >= ?
                ORDER BY id LIMIT ?""")) {
            ps.setInt(1, INTENTOS_PARA_AVISAR);
            ps.setInt(2, limite);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(new ConProblema(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                            rs.getString(5), rs.getString(6)));
                }
            }
        }
        return lista;
    }

    /** «Volver a intentar»: los cambios con problema se reintentan desde cero en la siguiente vuelta. */
    public int reintentarConProblema(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE sync_outbox SET intentos = 0 WHERE enviado_en IS NULL AND ultimo_error IS NOT NULL")) {
            return ps.executeUpdate();
        }
    }

    /** Toma hasta {@code limite} cambios pendientes posteriores a {@code despuesDe} y los marca como enviándose. */
    public List<Pendiente> reclamar(Connection c, long despuesDe, int limite) throws SQLException {
        return reclamar(c, despuesDe, limite, false);
    }

    /** @param insistir también los que ya se rechazaron muchas veces: la causa pudo corregirse */
    public List<Pendiente> reclamar(Connection c, long despuesDe, int limite, boolean insistir) throws SQLException {
        List<Pendiente> pendientes = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id, tabla, registro_id FROM sync_outbox
                WHERE enviado_en IS NULL AND intentos < ? AND id > ?
                ORDER BY id LIMIT ?""")) {
            ps.setInt(1, insistir ? Integer.MAX_VALUE : MAX_INTENTOS);
            ps.setLong(2, despuesDe);
            ps.setInt(3, limite);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    pendientes.add(new Pendiente(rs.getLong(1), rs.getString(2), rs.getString(3)));
                }
            }
        }
        cambiarEnvio(c, pendientes.stream().map(Pendiente::id).toList(), ENVIANDO, null);
        return pendientes;
    }

    public void marcarEnviados(Connection c, List<Long> ids, String cuando) throws SQLException {
        cambiarEnvio(c, ids, cuando, null);
    }

    /** Regresa a la cola los que se estaban enviando (no hubo conexión): no cuenta como intento. */
    public void devolver(Connection c, List<Long> ids) throws SQLException {
        cambiarEnvio(c, ids, null, ENVIANDO);
    }

    /** La nube rechazó el cambio: vuelve a la cola con el error y un intento más. */
    public void marcarError(Connection c, long id, String error) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE sync_outbox SET enviado_en = NULL, intentos = intentos + 1, ultimo_error = ?
                WHERE id = ?""")) {
            ps.setString(1, error);
            ps.setLong(2, id);
            ps.executeUpdate();
        }
    }

    /**
     * Encola el registro del que depende uno rechazado. Si ya va en este mismo envío no se repite: antes se
     * agregaba otra vez en cada vuelta y la cola crecía sola.
     */
    public void encolarPadre(Connection c, String tabla, String registroId, String cuando) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM sync_outbox WHERE tabla = ? AND registro_id = ? AND enviado_en = ?")) {
            ps.setString(1, tabla);
            ps.setString(2, registroId);
            ps.setString(3, ENVIANDO);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return;
                }
            }
        }
        encolar(c, tabla, registroId, cuando);
    }

    /** El de la nube no cupo porque aquí hay otro igual: queda anotado como repetido, para unirlos. */
    public void encolarRepetido(Connection c, String tabla, String registroId, String cuando) throws SQLException {
        encolar(c, tabla, registroId, cuando);
        try (PreparedStatement ps = c.prepareStatement("UPDATE sync_outbox SET ultimo_error = 'duplicate key'"
                + " WHERE tabla = ? AND registro_id = ? AND enviado_en IS NULL AND ultimo_error IS NULL")) {
            ps.setString(1, tabla);
            ps.setString(2, registroId);
            ps.executeUpdate();
        }
    }

    /** Al arrancar: deja una sola vez cada registro que espera (se sube como esté en ese momento). */
    public int quitarDobles(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                DELETE FROM sync_outbox WHERE enviado_en IS NULL AND id NOT IN
                (SELECT MIN(id) FROM sync_outbox WHERE enviado_en IS NULL GROUP BY tabla, registro_id)""")) {
            return ps.executeUpdate();
        }
    }

    /** Encola un registro para subirlo (como lo hacen los triggers: sin duplicar uno que ya espera). */
    public void encolar(Connection c, String tabla, String registroId, String cuando) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
                SELECT ?, ?, 'UPSERT', ?
                WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                                  WHERE tabla = ? AND registro_id = ? AND enviado_en IS NULL)""")) {
            ps.setString(1, tabla);
            ps.setString(2, registroId);
            ps.setString(3, cuando);
            ps.setString(4, tabla);
            ps.setString(5, registroId);
            ps.executeUpdate();
        }
    }

    /**
     * Al arrancar: los cambios que la nube rechazó tantas veces que ya no se reintentaban vuelven a
     * intentarse (la causa pudo corregirse en la nube o en una versión nueva de la app).
     */
    public int reintentarRechazados(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE sync_outbox SET intentos = 0 WHERE enviado_en IS NULL AND intentos >= ?")) {
            ps.setInt(1, MAX_INTENTOS);
            return ps.executeUpdate();
        }
    }

    /** Al arrancar: lo que se quedó "enviándose" (la app se cerró a medio envío) vuelve a la cola. */
    public int reiniciarEnvios(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE sync_outbox SET enviado_en = NULL WHERE enviado_en = ?")) {
            ps.setString(1, ENVIANDO);
            return ps.executeUpdate();
        }
    }

    /**
     * Olvida un tanto de lo que ya subió antes de esa fecha: nadie lo vuelve a consultar y en un año eran más de medio
     * millón de renglones, copiados en cada respaldo. Lo que espera o se está enviando nunca se toca.
     */
    public int olvidarSubidos(Connection c, String antesDe, int limite) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                DELETE FROM sync_outbox WHERE id IN (SELECT id FROM sync_outbox
                    WHERE enviado_en IS NOT NULL AND enviado_en <> ? AND enviado_en < ? LIMIT ?)""")) {
            ps.setString(1, ENVIANDO);
            ps.setString(2, antesDe);
            ps.setInt(3, limite);
            return ps.executeUpdate();
        }
    }

    /** Registros de una tabla con cambios locales que aún no llegan a la nube. */
    public Set<String> registrosSinSubir(Connection c, String tabla) throws SQLException {
        Set<String> ids = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT registro_id FROM sync_outbox
                WHERE tabla = ? AND (enviado_en IS NULL OR enviado_en = ?)""")) {
            ps.setString(1, tabla);
            ps.setString(2, ENVIANDO);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            }
        }
        return ids;
    }

    public long ultimoId(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(id), 0) FROM sync_outbox");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    /** Quita lo que encolaron los triggers después de {@code id} (cambios que vinieron de la nube). */
    public void borrarPosteriores(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM sync_outbox WHERE id > ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    private void cambiarEnvio(Connection c, List<Long> ids, String enviadoEn, String soloSiEstaEn) throws SQLException {
        String sql = "UPDATE sync_outbox SET enviado_en = ?, ultimo_error = NULL WHERE id = ?"
                + (soloSiEstaEn == null ? "" : " AND enviado_en = ?");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (long id : ids) {
                ps.setString(1, enviadoEn);
                ps.setLong(2, id);
                if (soloSiEstaEn != null) {
                    ps.setString(3, soloSiEstaEn);
                }
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }
}
