package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Todo lo que pasó, junto: la bitácora de acciones con folio y también lo que se guarda en su propia tabla (ventas,
 * ventas de ruta, cajas abiertas, entradas al sistema e intentos fallidos). Solo lee: no se anota nada dos veces.
 */
public class HistorialRepository {

    /** De qué trata lo que pasó, con las mismas palabras que la app del teléfono. */
    public enum Grupo {
        VENTAS("Ventas y caja", "mdi2c-cash-register", "CRT", "CAN", "DEV", "MOV"),
        MERCANCIA("Mercancía", "mdi2p-package-variant-closed", "ENT", "CMP", "DVP", "AJU", "CON", "TRA", "MER", "SUR", "REC",
                "ACL", "CSU", "DVS", "ORD"),
        PRODUCTOS("Productos y precios", "mdi2t-tag-outline", "PRD", "PRE", "ESC", "PRT", "LIM", "PRV"),
        PERSONAS("Usuarios y entradas", "mdi2a-account-outline", "USR", "HOR", "ACC"),
        PAGOS("Gastos y pagos", "mdi2c-cash-minus", "GAS", "GSL", "ABN", "NCR", "NOM", "PGO", "COM"),
        CONFIGURACION("Configuración", "mdi2c-cog-outline", "SUC", "CFG", "MET", "RSP");

        private final String nombre;
        private final String icono;
        private final List<String> prefijos;

        Grupo(String nombre, String icono, String... prefijos) {
            this.nombre = nombre;
            this.icono = icono;
            this.prefijos = List.of(prefijos);
        }

        public String nombre() {
            return nombre;
        }

        public String icono() {
            return icono;
        }

        /** El grupo de un folio; lo que esta versión todavía no conoce va en «Configuración»: se ve, no se esconde. */
        public static Grupo de(String prefijo) {
            for (Grupo g : values()) {
                if (g.prefijos.contains(prefijo)) {
                    return g;
                }
            }
            return CONFIGURACION;
        }

        public static boolean conocido(String prefijo) {
            return java.util.Arrays.stream(values()).anyMatch(g -> g.prefijos.contains(prefijo));
        }
    }

    /**
     * Algo que pasó.
     *
     * @param codigo la acción de la bitácora, o el nombre de lo que viene de otra tabla
     * @param malo   se canceló, se quitó o no dejó entrar: conviene verlo
     */
    public record Suceso(String id, String folio, Instant fecha, String usuario, String lugar, String caja, Grupo grupo,
                         String codigo, String titulo, String detalle, boolean malo, String entidad, String entidadId) {
    }

    /** Un producto de una venta, un surtido, una compra… {@code importe} es nulo si no se cobró. */
    public record Llevaba(String producto, com.cremerias.puntoventa.model.Unidad unidad, BigDecimal cantidad, Long importe) {
    }

    public List<Suceso> buscar(Connection c, Instant desde, Instant hasta, String texto, Grupo grupo, String sucursalId,
                               int limite) throws SQLException {
        String d = Tiempo.formatear(desde);
        String h = Tiempo.formatear(hasta);
        List<Suceso> lista = new ArrayList<>(bitacora(c, d, h, texto, grupo, sucursalId, limite));
        if (grupo == null || grupo == Grupo.VENTAS) {
            lista.addAll(ventas(c, d, h, texto, sucursalId, limite));
            lista.addAll(ventasDeRuta(c, d, h, texto, sucursalId, limite));
            lista.addAll(cajasAbiertas(c, d, h, texto, sucursalId, limite));
        }
        if (grupo == null || grupo == Grupo.PERSONAS) {
            lista.addAll(entradas(c, d, h, texto, sucursalId, limite));
            lista.addAll(salidas(c, d, h, texto, sucursalId, limite));
            lista.addAll(noEntraron(c, d, h, texto, sucursalId, limite));
        }
        lista.sort(Comparator.comparing(Suceso::fecha).reversed());
        return lista.size() > limite ? List.copyOf(lista.subList(0, limite)) : lista;
    }

    // ------------------------------------------------------------------ de dónde sale cada cosa

    private List<Suceso> bitacora(Connection c, String d, String h, String texto, Grupo grupo, String sucursalId, int limite)
            throws SQLException {
        String filtro = "";
        if (grupo != null) {
            List<String> otros = java.util.Arrays.stream(Grupo.values()).filter(g -> g != Grupo.CONFIGURACION)
                    .flatMap(g -> g.prefijos.stream()).toList();
            filtro = grupo == Grupo.CONFIGURACION
                    ? " AND substr(b.folio, 1, instr(b.folio, '-') - 1) NOT IN ('" + String.join("','", otros) + "')"
                    : " AND substr(b.folio, 1, instr(b.folio, '-') - 1) IN ('" + String.join("','", grupo.prefijos) + "')";
        }
        return consultar(c, """
                SELECT b.id, b.folio, b.fecha, COALESCE(u.nombre_completo, 'Sistema') AS usuario, s.nombre AS lugar,
                       q.nombre AS caja, b.accion, b.entidad, b.entidad_id, b.descripcion
                FROM bitacora b
                LEFT JOIN usuarios u ON u.id = b.usuario_id
                LEFT JOIN sucursales s ON s.id = b.sucursal_id
                LEFT JOIN dispositivo q ON q.id = b.dispositivo_id
                WHERE b.fecha >= ? AND b.fecha < ?""" + filtro, "b.sucursal_id", sucursalId, d, h, texto,
                "b.folio || ' ' || b.descripcion || ' ' || COALESCE(b.entidad_id, '') || ' ' || COALESCE(u.nombre_completo, 'Sistema')"
                        + " || ' ' || COALESCE(s.nombre, '')", "b.fecha", limite, rs -> {
                    String accion = rs.getString("accion");
                    String folio = rs.getString("folio");
                    return suceso(rs, folio, Grupo.de(folio.contains("-") ? folio.substring(0, folio.indexOf('-')) : ""),
                            accion, nombre(accion), rs.getString("descripcion"), malo(accion), rs.getString("entidad"),
                            rs.getString("entidad_id"));
                });
    }

    private List<Suceso> ventas(Connection c, String d, String h, String texto, String sucursalId, int limite)
            throws SQLException {
        return consultar(c, """
                SELECT v.id, v.folio, v.fecha, u.nombre_completo AS usuario, s.nombre AS lugar, q.nombre AS caja,
                       v.total_centavos, v.estado,
                       (SELECT COUNT(DISTINCT d.producto_id) FROM venta_detalle d WHERE d.venta_id = v.id) AS productos,
                       (SELECT GROUP_CONCAT(DISTINCT p.metodo) FROM venta_pagos p WHERE p.venta_id = v.id) AS pago
                FROM ventas v
                LEFT JOIN usuarios u ON u.id = v.usuario_id
                LEFT JOIN sucursales s ON s.id = v.sucursal_id
                LEFT JOIN dispositivo q ON q.id = v.dispositivo_id
                WHERE v.fecha >= ? AND v.fecha < ?""", "v.sucursal_id", sucursalId, d, h, texto,
                "v.folio || ' Venta ' || COALESCE(u.nombre_completo, '') || ' ' || COALESCE(s.nombre, '') || ' ' || COALESCE("
                        + "(SELECT GROUP_CONCAT(d.descripcion, ' ') FROM venta_detalle d WHERE d.venta_id = v.id), '')", "v.fecha", limite,
                rs -> {
                    int productos = rs.getInt("productos");
                    String pago = rs.getString("pago");
                    return suceso(rs, rs.getString("folio"), Grupo.VENTAS, "VENTA", "Venta",
                            Dinero.formatear(rs.getLong("total_centavos")) + " · " + productos
                                    + (productos == 1 ? " producto" : " productos")
                                    + (pago == null ? "" : " · " + pago.toLowerCase().replace(",", " y "))
                                    + ("CANCELADA".equals(rs.getString("estado")) ? " · después se canceló" : ""),
                            false, "ventas", rs.getString("id"));
                });
    }

    private List<Suceso> ventasDeRuta(Connection c, String d, String h, String texto, String sucursalId, int limite)
            throws SQLException {
        return consultar(c, """
                SELECT v.id, v.folio, v.fecha, NULL AS usuario, s.nombre AS lugar, NULL AS caja, v.total_centavos, v.estado
                FROM ruta_ventas v LEFT JOIN sucursales s ON s.id = v.sucursal_id
                WHERE v.fecha >= ? AND v.fecha < ?""", "v.sucursal_id", sucursalId, d, h, texto,
                "v.folio || ' Venta de ruta ' || COALESCE(s.nombre, '')", "v.fecha", limite,
                rs -> suceso(rs, rs.getString("folio"), Grupo.VENTAS, "VENTA_RUTA", "Venta de ruta",
                        Dinero.formatear(rs.getLong("total_centavos"))
                                + ("CANCELADA".equals(rs.getString("estado")) ? " · después se canceló" : ""),
                        false, "ruta_ventas", rs.getString("id")));
    }

    private List<Suceso> cajasAbiertas(Connection c, String d, String h, String texto, String sucursalId, int limite)
            throws SQLException {
        return consultar(c, """
                SELECT t.id, t.abierto_en AS fecha, u.nombre_completo AS usuario, s.nombre AS lugar, q.nombre AS caja,
                       t.fondo_inicial_centavos
                FROM turnos_caja t
                LEFT JOIN usuarios u ON u.id = t.usuario_id
                LEFT JOIN sucursales s ON s.id = t.sucursal_id
                LEFT JOIN dispositivo q ON q.id = t.dispositivo_id
                WHERE t.abierto_en >= ? AND t.abierto_en < ?""", "t.sucursal_id", sucursalId, d, h, texto,
                "'Caja abierta ' || COALESCE(u.nombre_completo, '') || ' ' || COALESCE(s.nombre, '')", "t.abierto_en", limite,
                rs -> suceso(rs, null, Grupo.VENTAS, "CAJA_ABIERTA", "Caja abierta",
                        "Empezó con " + Dinero.formatear(rs.getLong("fondo_inicial_centavos")) + " en efectivo",
                        false, "turnos_caja", rs.getString("id")));
    }

    private static final String DE_SESION = """
             AS fecha, u.nombre_completo AS usuario, s.nombre AS lugar, q.nombre AS caja, x.motivo_cierre, x.modo
                FROM sesiones x
                LEFT JOIN usuarios u ON u.id = x.usuario_id
                LEFT JOIN dispositivo q ON q.id = x.dispositivo_id
                LEFT JOIN sucursales s ON s.id = COALESCE(q.sucursal_id, u.sucursal_id)
            """;
    private static final String LUGAR_SESION = "COALESCE(q.sucursal_id, u.sucursal_id)";

    private List<Suceso> entradas(Connection c, String d, String h, String texto, String sucursalId, int limite)
            throws SQLException {
        return consultar(c, "SELECT x.id, x.inicio" + DE_SESION + " WHERE x.inicio >= ? AND x.inicio < ?", LUGAR_SESION,
                sucursalId, d, h, texto, "'Entró al sistema ' || COALESCE(u.nombre_completo, '') || ' ' || COALESCE(s.nombre, '')",
                "x.inicio", limite, rs -> suceso(rs, null, Grupo.PERSONAS, "ENTRO", "Entró al sistema",
                        "OFFLINE".equals(rs.getString("modo")) ? "Sin internet" : "", false, "sesiones", rs.getString("id")));
    }

    private List<Suceso> salidas(Connection c, String d, String h, String texto, String sucursalId, int limite)
            throws SQLException {
        return consultar(c, "SELECT x.id, x.fin" + DE_SESION + " WHERE x.fin >= ? AND x.fin < ?", LUGAR_SESION, sucursalId, d,
                h, texto, "'Salió del sistema ' || COALESCE(u.nombre_completo, '') || ' ' || COALESCE(s.nombre, '')", "x.fin",
                limite, rs -> suceso(rs, null, Grupo.PERSONAS, "SALIO", "Salió del sistema",
                        switch (String.valueOf(rs.getString("motivo_cierre"))) {
                            case "CIERRE_APLICACION" -> "Cerró el programa";
                            case "CIERRE_INESPERADO" -> "El programa se cerró de golpe (se anotó al volver a abrir)";
                            default -> "";
                        }, false, "sesiones", rs.getString("id")));
    }

    /** «Fuera de horario» no se repite: ya está en la bitácora como acceso bloqueado, con su folio. */
    private List<Suceso> noEntraron(Connection c, String d, String h, String texto, String sucursalId, int limite)
            throws SQLException {
        return consultar(c, """
                SELECT x.id, x.fecha, COALESCE(u.nombre_completo, 'Alguien') AS usuario, s.nombre AS lugar, q.nombre AS caja,
                       x.motivo
                FROM bitacora_accesos x
                LEFT JOIN usuarios u ON u.id = x.usuario_id
                LEFT JOIN dispositivo q ON q.id = x.dispositivo_id
                LEFT JOIN sucursales s ON s.id = COALESCE(q.sucursal_id, u.sucursal_id)
                WHERE x.exitoso = 0 AND COALESCE(x.motivo, '') <> 'FUERA_DE_HORARIO' AND x.fecha >= ? AND x.fecha < ?""",
                LUGAR_SESION, sucursalId, d, h, texto,
                "'No pudo entrar ' || COALESCE(u.nombre_completo, 'Alguien') || ' ' || COALESCE(s.nombre, '')", "x.fecha", limite,
                rs -> suceso(rs, null, Grupo.PERSONAS, "NO_ENTRO", "No pudo entrar",
                        switch (String.valueOf(rs.getString("motivo"))) {
                            case "PASSWORD_INCORRECTO" -> "Contraseña equivocada";
                            case "USUARIO_NO_EXISTE" -> "Escribió un usuario que no existe";
                            case "BLOQUEADO" -> "Seguía bloqueado por varios intentos fallidos";
                            default -> "Su usuario no puede entrar";
                        }, true, "bitacora_accesos", rs.getString("id")));
    }

    // ------------------------------------------------------------------ detalle

    /** Los productos de una venta o de un movimiento de mercancía; vacío si no llevaba. */
    public List<Llevaba> llevaba(Connection c, String entidad, String entidadId) throws SQLException {
        if (entidadId == null) {
            return List.of();
        }
        if ("ventas".equals(entidad)) {
            return renglones(c, """
                    SELECT d.descripcion, p.unidad, d.cantidad_base, d.importe_centavos
                    FROM venta_detalle d JOIN productos p ON p.id = d.producto_id
                    WHERE d.venta_id = ? ORDER BY d.renglon""", entidadId);
        }
        if ("ruta_ventas".equals(entidad)) {
            return renglones(c, """
                    SELECT p.nombre, p.unidad, d.cantidad_base, d.importe_centavos
                    FROM ruta_venta_detalle d JOIN productos p ON p.id = d.producto_id
                    WHERE d.venta_id = ? ORDER BY p.nombre""", entidadId);
        }
        List<Llevaba> suyos = movidos(c, entidadId);
        if (!suyos.isEmpty()) {
            return suyos;
        }
        // Recibir o cancelar un surtido se anota aparte: la mercancía es la del surtido.
        String tabla = "recepciones_surtido".equals(entidad) || "cancelaciones_surtido".equals(entidad) ? entidad : null;
        if (tabla == null) {
            return List.of();
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT surtido_id FROM " + tabla + " WHERE id = ?")) {
            ps.setString(1, entidadId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? movidos(c, rs.getString(1)) : List.of();
            }
        }
    }

    /** Lo que sale de un lugar y entra en otro suma cero: se enseña cuánto se movió. Si solo sale, va con su signo. */
    private static List<Llevaba> movidos(Connection c, String referencia) throws SQLException {
        return renglones(c, """
                SELECT nombre, unidad, CASE WHEN entra > 0 THEN entra ELSE sale END, NULL
                FROM (SELECT p.nombre, p.unidad, ROUND(SUM(CASE WHEN m.cantidad > 0 THEN m.cantidad ELSE 0 END), 3) AS entra,
                             ROUND(SUM(CASE WHEN m.cantidad < 0 THEN m.cantidad ELSE 0 END), 3) AS sale
                      FROM movimientos_inventario m JOIN productos p ON p.id = m.producto_id
                      WHERE m.referencia_id = ? GROUP BY p.id)
                ORDER BY nombre""", referencia);
    }

    private static List<Llevaba> renglones(Connection c, String sql, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                List<Llevaba> lista = new ArrayList<>();
                while (rs.next()) {
                    long importe = rs.getLong(4);
                    boolean sinImporte = rs.wasNull();
                    lista.add(new Llevaba(rs.getString(1), com.cremerias.puntoventa.model.Unidad.valueOf(rs.getString(2)),
                            BigDecimal.valueOf(rs.getDouble(3)), sinImporte ? null : importe));
                }
                return lista;
            }
        }
    }

    /** Lo que decía la misma cosa la vez anterior que se anotó, o nulo si es la primera. */
    public String comoEstaba(Connection c, String entidadId, String prefijo, Instant antesDe) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT descripcion FROM bitacora
                WHERE entidad_id = ? AND folio LIKE ? AND fecha < ? ORDER BY fecha DESC LIMIT 1""")) {
            ps.setString(1, entidadId);
            ps.setString(2, prefijo + "-%");
            ps.setString(3, Tiempo.formatear(antesDe));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    // ------------------------------------------------------------------ comunes

    @FunctionalInterface
    private interface Lector {
        Suceso leer(ResultSet rs) throws SQLException;
    }

    private static List<Suceso> consultar(Connection c, String sql, String columnaLugar, String sucursalId, String desde,
                                          String hasta, String texto, String dondeBuscar, String columnaFecha, int limite,
                                          Lector lector) throws SQLException {
        StringBuilder todo = new StringBuilder(sql);
        List<String> parametros = new ArrayList<>(List.of(desde, hasta));
        if (sucursalId != null) {
            todo.append(" AND ").append(columnaLugar).append(" = ?");
            parametros.add(sucursalId);
        }
        for (String palabra : texto == null || texto.isBlank() ? new String[0] : texto.strip().split("\\s+")) {
            todo.append(" AND (").append(dondeBuscar).append(") LIKE ?");
            parametros.add(BitacoraRepository.patron(palabra));
        }
        todo.append(" ORDER BY ").append(columnaFecha).append(" DESC LIMIT ").append(limite);
        try (PreparedStatement ps = c.prepareStatement(todo.toString())) {
            for (int i = 0; i < parametros.size(); i++) {
                ps.setString(i + 1, parametros.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Suceso> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(lector.leer(rs));
                }
                return lista;
            }
        }
    }

    private static Suceso suceso(ResultSet rs, String folio, Grupo grupo, String codigo, String titulo, String detalle,
                                 boolean malo, String entidad, String entidadId) throws SQLException {
        String usuario = rs.getString("usuario");
        String lugar = rs.getString("lugar");
        return new Suceso(codigo + ":" + rs.getString("id"), folio, Tiempo.leer(rs.getString("fecha")),
                usuario == null ? "" : usuario, lugar == null ? "" : lugar, rs.getString("caja"), grupo, codigo, titulo,
                detalle, malo, entidad, entidadId);
    }

    /** Lo que anotó una caja más nueva también se ve, con el nombre que traiga: «PRECIO_CAMBIO» → «Precio cambio». */
    static String nombre(String accion) {
        try {
            return AccionBitacora.valueOf(accion).descripcion();
        } catch (IllegalArgumentException e) {
            String t = accion.replace('_', ' ').toLowerCase().strip();
            return t.isEmpty() ? "Otra acción" : Character.toUpperCase(t.charAt(0)) + t.substring(1);
        }
    }

    private static boolean malo(String accion) {
        return accion.contains("ELIMINAD") || accion.contains("CANCELAD") || accion.contains("CANCELACION")
                || accion.contains("BLOQUEADO") || accion.contains("RECHAZAD") || accion.equals("RESPALDO_FALLIDO");
    }
}
