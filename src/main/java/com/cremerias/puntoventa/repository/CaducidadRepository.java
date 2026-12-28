package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

/** Cuándo caduca cada entrada de mercancía. La fecha la sigue cuando se surte, regresa o se convierte. */
public class CaducidadRepository {

    /** Los productos que no entran sin fecha. */
    public java.util.Set<String> obligatorios(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM productos_con_caducidad WHERE pide_desde IS NOT NULL");
             ResultSet rs = ps.executeQuery()) {
            java.util.Set<String> ids = new java.util.HashSet<>();
            while (rs.next()) {
                ids.add(rs.getString(1));
            }
            return ids;
        }
    }

    /** No escribe nada si ya estaba así. */
    public void pedirSiempre(Connection c, String productoId, boolean pedir, String usuarioId) throws SQLException {
        if (obligatorios(c).contains(productoId) == pedir) {
            return;
        }
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO productos_con_caducidad (id, pide_desde, usuario_id, creado_en, actualizado_en)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET pide_desde = excluded.pide_desde, usuario_id = excluded.usuario_id,
                                               actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, productoId);
            ps.setString(2, pedir ? ahora : null);
            ps.setString(3, usuarioId);
            ps.setString(4, ahora);
            ps.setString(5, ahora);
            ps.executeUpdate();
        }
    }

    /** La mercancía de estos productos no entra sin su fecha. */
    public void exigirFecha(Connection c, String productoId, String nombre, LocalDate caduca) throws SQLException {
        if (caduca == null && obligatorios(c).contains(productoId)) {
            throw new IllegalArgumentException("Falta cuándo caduca " + nombre + ".");
        }
    }

    /** Lo que se hizo con otra mercancía toma su fecha: si aquella no la tenía, primero hay que anotarla. */
    public void exigirHeredada(Connection c, String loteId, String productoId, String nombre) throws SQLException {
        if (!obligatorios(c).contains(productoId)) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM caducidades_lote WHERE id = ? AND caduca_el IS NOT NULL")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException(nombre + " necesita fecha de caducidad y la mercancía de donde sale no "
                            + "la tiene. Anótala primero en «Caducidades».");
                }
            }
        }
    }

    /** @param caduca {@code null} para quitarle la fecha */
    public void poner(Connection c, String loteId, LocalDate caduca, String usuarioId) throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO caducidades_lote (id, caduca_el, usuario_id, creado_en, actualizado_en) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET caduca_el = excluded.caduca_el, usuario_id = excluded.usuario_id,
                                               actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, loteId);
            ps.setString(2, caduca == null ? null : caduca.toString());
            ps.setString(3, usuarioId);
            ps.setString(4, ahora);
            ps.setString(5, ahora);
            ps.executeUpdate();
        }
    }

    /**
     * Le pone a la entrada nueva la fecha más próxima de la mercancía de donde salió. Se llama después de anotar las
     * salidas de {@code referenciaId}.
     *
     * @param productoId lo que salió, o {@code null} si se armó con varios productos
     */
    public void heredar(Connection c, String loteNuevo, String referenciaId, String productoId, String usuarioId)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT MIN(k.caduca_el) FROM movimientos_inventario m JOIN caducidades_lote k ON k.id = m.lote_id
                WHERE m.referencia_id = ?1 AND m.cantidad < 0 AND (?2 IS NULL OR m.producto_id = ?2)""")) {
            ps.setString(1, referenciaId);
            ps.setString(2, productoId);
            ponerSiHay(c, ps, loteNuevo, usuarioId);
        }
    }

    /** Cuándo caduca esa entrada, o {@code null} si no se sabe. */
    private static LocalDate fecha(Connection c, String loteId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT caduca_el FROM caducidades_lote WHERE id = ?")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                String fecha = rs.next() ? rs.getString(1) : null;
                return fecha == null ? null : LocalDate.parse(fecha);
            }
        }
    }

    /**
     * Separa lo que sale por su fecha, de la que caduca antes a la que caduca después y al final lo que no la tiene. Cada
     * grupo llega como una entrada aparte: si se juntaran, todo quedaría con la fecha más próxima y se tiraría lo bueno.
     */
    public <T> java.util.List<Grupo<T>> porFecha(Connection c, java.util.List<T> salidas,
                                                 java.util.function.Function<T, String> lote) throws SQLException {
        java.util.TreeMap<LocalDate, java.util.List<T>> grupos = new java.util.TreeMap<>(
                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));
        for (T s : salidas) {
            grupos.computeIfAbsent(fecha(c, lote.apply(s)), k -> new java.util.ArrayList<>()).add(s);
        }
        java.util.List<Grupo<T>> lista = new java.util.ArrayList<>();
        grupos.forEach((fecha, suyas) -> lista.add(new Grupo<>(fecha, suyas)));
        return lista;
    }

    /** Lo que caduca el mismo día; {@code caduca} es nulo si no se sabe. */
    public record Grupo<T>(LocalDate caduca, java.util.List<T> salidas) {
    }

    /** La misma fecha que otra entrada (lo que regresa de un surtido). */
    public void copiar(Connection c, String loteNuevo, String loteOrigen, String usuarioId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT caduca_el FROM caducidades_lote WHERE id = ?")) {
            ps.setString(1, loteOrigen);
            ponerSiHay(c, ps, loteNuevo, usuarioId);
        }
    }

    private void ponerSiHay(Connection c, PreparedStatement ps, String loteId, String usuarioId) throws SQLException {
        String fecha;
        try (ResultSet rs = ps.executeQuery()) {
            fecha = rs.next() ? rs.getString(1) : null;
        }
        if (fecha != null) {
            poner(c, loteId, LocalDate.parse(fecha), usuarioId);
        }
    }
}
