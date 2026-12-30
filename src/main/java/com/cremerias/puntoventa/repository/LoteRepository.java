package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lotes de inventario por ubicación (almacén o sucursal) y sus precios por presentación. */
public class LoteRepository {

    public record Lote(String id, String folio, String productoId, String sucursalId, String origen,
                       BigDecimal cantidadInicial, BigDecimal existencia, long costoUnitarioCentavos,
                       Instant fechaIngreso, BigDecimal costoExacto) {

        /** Lo que cuesta lo que queda, al centavo. */
        public long valor() {
            return valorDe(existencia);
        }

        /** Lo que cuesta sacar esa cantidad. Lo último que sale se lleva los centavos que faltaban: todo suma lo pagado. */
        public long costoDe(BigDecimal cantidad) {
            return costoDe(cantidad, BigDecimal.ZERO);
        }

        /** Lo mismo, cuando en este movimiento ya se había tomado una parte. */
        public long costoDe(BigDecimal cantidad, BigDecimal yaTomado) {
            BigDecimal habia = existencia.subtract(yaTomado);
            return valorDe(habia) - valorDe(habia.subtract(cantidad));
        }

        private long valorDe(BigDecimal cantidad) {
            return costoExacto.multiply(cantidad).setScale(0, RoundingMode.HALF_UP).longValueExact();
        }
    }

    /** Lo que queda de cada entrada. Se suma solo la que se pide: sumar todas en cada venta tardaba más con los meses. */
    private static final String QUEDA = "COALESCE((SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) / 1000.0 FROM movimientos_inventario m"
            + " WHERE m.lote_id = l.id), 0)";
    private static final String SELECT = """
            SELECT l.id, l.folio, l.producto_id, l.sucursal_id, l.origen, l.cantidad_inicial,
                   %s AS existencia, l.costo_unitario_centavos, l.fecha_ingreso, l.costo_exacto
            FROM v_lotes l
            """.formatted(QUEDA);
    /** Un surtido que la sucursal todavía no recibe: la mercancía va en camino. */
    public static final String EN_CAMINO = """
            EXISTS (SELECT 1 FROM surtidos t WHERE l.origen = 'SURTIDO' AND t.id = l.referencia_id
                      AND t.requiere_recepcion = 1
                      AND NOT EXISTS (SELECT 1 FROM recepciones_surtido r WHERE r.surtido_id = t.id)
                      AND NOT EXISTS (SELECT 1 FROM cancelaciones_surtido x WHERE x.surtido_id = t.id))""";
    private static final String EN_PISO = """
            SELECT l.id, l.folio, l.producto_id, l.sucursal_id, l.origen, l.cantidad_inicial,
                   CASE WHEN %s THEN 0 ELSE %s END AS existencia,
                   l.costo_unitario_centavos, l.fecha_ingreso, l.costo_exacto
            FROM v_lotes l
            """.formatted(EN_CAMINO, QUEDA);
    private static final String PARA_VENDER = """
            SELECT l.id, l.folio, l.producto_id, l.sucursal_id, l.origen, l.cantidad_inicial,
                   CASE WHEN EXISTS (SELECT 1 FROM caducidades_lote k WHERE k.id = l.id AND k.caduca_el < ?) THEN 0
                        WHEN %s THEN 0 ELSE %s END AS existencia,
                   l.costo_unitario_centavos, l.fecha_ingreso, l.costo_exacto
            FROM v_lotes l
            """.formatted(EN_CAMINO, QUEDA);
    /** Primero en entrar, primero en salir. */
    private static final String ORDEN_PEPS = " ORDER BY l.fecha_ingreso, l.creado_en, l.id";

    public List<Lote> deSucursal(Connection c, String sucursalId) throws SQLException {
        return consultar(c, SELECT + " WHERE l.sucursal_id = ?" + ORDEN_PEPS, sucursalId);
    }

    public List<Lote> deProducto(Connection c, String productoId, String sucursalId) throws SQLException {
        return consultar(c, SELECT + " WHERE l.producto_id = ? AND l.sucursal_id = ?" + ORDEN_PEPS,
                productoId, sucursalId);
    }

    /**
     * Los lotes de una sucursal como los ve la caja: lo que viene en camino (nadie lo ha recibido) y lo caducado
     * cuentan como cero. Siguen en la lista para que el producto conserve su precio y se diga por qué no se vende.
     */
    public List<Lote> paraVender(Connection c, String productoId, String sucursalId) throws SQLException {
        return consultar(c, PARA_VENDER + " WHERE l.producto_id = ? AND l.sucursal_id = ?" + ORDEN_PEPS,
                hoy(), productoId, sucursalId);
    }

    public List<Lote> paraVenderEnSucursal(Connection c, String sucursalId) throws SQLException {
        return consultar(c, PARA_VENDER + " WHERE l.sucursal_id = ?" + ORDEN_PEPS, hoy(), sucursalId);
    }

    /** Lo que de verdad está en la ubicación, aunque ya haya caducado: lo que viene en camino cuenta como cero. */
    public List<Lote> enPiso(Connection c, String productoId, String sucursalId) throws SQLException {
        return consultar(c, EN_PISO + " WHERE l.producto_id = ? AND l.sucursal_id = ?" + ORDEN_PEPS,
                productoId, sucursalId);
    }

    /** Lo que de verdad hay en la ubicación de cada producto, sin lo que viene en camino. */
    public Map<String, BigDecimal> existenciasEnPiso(Connection c, String sucursalId) throws SQLException {
        Map<String, BigDecimal> existencias = new HashMap<>();
        for (Lote l : consultar(c, EN_PISO + " WHERE l.sucursal_id = ?" + ORDEN_PEPS, sucursalId)) {
            existencias.merge(l.productoId(), l.existencia(), BigDecimal::add);
        }
        return existencias;
    }

    /** Lo que ya se le mandó a la ubicación y todavía nadie recibe, de cada producto. Solo salen los que traen algo. */
    public Map<String, BigDecimal> enCamino(Connection c, String sucursalId) throws SQLException {
        Map<String, BigDecimal> vienen = new HashMap<>();
        for (Lote l : consultar(c, SELECT + " WHERE l.sucursal_id = ? AND " + EN_CAMINO + ORDEN_PEPS, sucursalId)) {
            if (l.existencia().signum() > 0) {
                vienen.merge(l.productoId(), l.existencia(), BigDecimal::add);
            }
        }
        return vienen;
    }

    /** Lo que ya caducó en la ubicación, de cada producto: sigue ahí hasta que alguien lo saca, pero no se vende. */
    public Map<String, BigDecimal> caducado(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT producto_id, SUM(hay) / 1000.0 FROM (
                    SELECT l.producto_id, (SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) FROM movimientos_inventario m
                                           WHERE m.lote_id = l.id) AS hay
                    FROM lotes l JOIN caducidades_lote k ON k.id = l.id AND k.caduca_el < ?
                    WHERE l.sucursal_id = ?)
                WHERE hay IS NOT NULL GROUP BY producto_id""")) {
            ps.setString(1, hoy());
            ps.setString(2, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, BigDecimal> caducado = new HashMap<>();
                while (rs.next()) {
                    caducado.put(rs.getString(1), ProductoRepository.decimal(rs, 2));
                }
                return caducado;
            }
        }
    }

    /** Los lotes que ya están en la ubicación, sin los que vienen en camino. */
    public java.util.Set<String> idsEnPiso(Connection c, String sucursalId) throws SQLException {
        java.util.Set<String> ids = new java.util.HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT l.id FROM lotes l WHERE l.sucursal_id = ? AND NOT " + EN_CAMINO)) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            }
        }
        return ids;
    }

    public static BigDecimal sumar(List<Lote> lotes) {
        return lotes.stream().map(Lote::existencia).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String hoy() {
        return java.time.LocalDate.now().toString();
    }

    /** Precios por presentación de todos los lotes de una sucursal: lote → (presentación → precio). */
    public Map<String, Map<String, Long>> preciosDeSucursal(Connection c, String sucursalId) throws SQLException {
        Map<String, Map<String, Long>> precios = new HashMap<>();
        agregarPrecios(c, precios, "l.sucursal_id = ?", sucursalId);
        return precios;
    }

    /** Lo mismo, solo de esos productos: al cobrar no hace falta releer los de toda la tienda. */
    public Map<String, Map<String, Long>> preciosDeProductos(Connection c, String sucursalId,
                                                             java.util.Collection<String> productos) throws SQLException {
        Map<String, Map<String, Long>> precios = new HashMap<>();
        for (String producto : new java.util.HashSet<>(productos)) {
            agregarPrecios(c, precios, "l.sucursal_id = ? AND l.producto_id = ?", sucursalId, producto);
        }
        return precios;
    }

    private static void agregarPrecios(Connection c, Map<String, Map<String, Long>> precios, String cuales,
                                       String... parametros) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT lp.lote_id, lp.presentacion_id, lp.precio_centavos"
                + " FROM lotes l JOIN lote_precios lp ON lp.lote_id = l.id WHERE " + cuales)) {
            for (int i = 0; i < parametros.length; i++) {
                ps.setString(i + 1, parametros[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    precios.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getLong(3));
                }
            }
        }
    }

    public String insertar(Connection c, String folio, String productoId, String sucursalId, String origen,
                           String referenciaId, BigDecimal cantidad, long costoUnitario, String usuarioId)
            throws SQLException {
        return insertar(c, folio, productoId, sucursalId, origen, referenciaId, cantidad, costoUnitario, usuarioId,
                Tiempo.ahora());
    }

    /** @param ahora con qué fecha entra: dos entradas a la vez llevan distinta, para que siempre salga primero la misma */
    public String insertar(Connection c, String folio, String productoId, String sucursalId, String origen,
                           String referenciaId, BigDecimal cantidad, long costoUnitario, String usuarioId, String ahora)
            throws SQLException {
        String id = Ids.nuevo();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO lotes (id, folio, producto_id, sucursal_id, origen, referencia_id, cantidad_inicial,
                                   costo_unitario_centavos, fecha_ingreso, usuario_id, creado_en)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, id);
            ps.setString(2, folio);
            ps.setString(3, productoId);
            ps.setString(4, sucursalId);
            ps.setString(5, origen);
            ps.setString(6, referenciaId);
            ps.setBigDecimal(7, cantidad);
            ps.setLong(8, costoUnitario);
            ps.setString(9, ahora);
            ps.setString(10, usuarioId);
            ps.setString(11, ahora);
            ps.executeUpdate();
        }
        return id;
    }

    /** Lo que costó cada pieza o kilo de ese lote. */
    public long costoUnitario(Connection c, String loteId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT costo_unitario_centavos FROM lotes WHERE id = ?")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public void insertarPrecio(Connection c, String loteId, String presentacionId, long precio) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO lote_precios (id, lote_id, presentacion_id, precio_centavos) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, Ids.nuevo());
            ps.setString(2, loteId);
            ps.setString(3, presentacionId);
            ps.setLong(4, precio);
            ps.executeUpdate();
        }
    }

    /** Lo que hay y lo que viene en camino, sin lo que ya caducó: con eso se decide si hace falta pedir. */
    public BigDecimal existenciaVigente(Connection c, String productoId, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)), 0) / 1000.0 FROM movimientos_inventario m
                WHERE m.producto_id = ? AND m.sucursal_id = ?
                  AND NOT EXISTS (SELECT 1 FROM caducidades_lote k WHERE k.id = m.lote_id AND k.caduca_el < ?)""")) {
            ps.setString(1, productoId);
            ps.setString(2, sucursalId);
            ps.setString(3, hoy());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return ProductoRepository.decimal(rs, 1);
            }
        }
    }

    public BigDecimal existencia(Connection c, String productoId, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(SUM(CAST(ROUND(cantidad * 1000) AS INTEGER)), 0) / 1000.0 FROM movimientos_inventario WHERE producto_id = ? AND sucursal_id = ?")) {
            ps.setString(1, productoId);
            ps.setString(2, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return ProductoRepository.decimal(rs, 1);
            }
        }
    }

    /** De un producto que «no hay» en la caja: lo que sí está, pero no se puede vender todavía o ya no. */
    public record Detenido(boolean enCamino, boolean caducado) {
    }

    public Map<String, Detenido> detenidos(Connection c, String sucursalId) throws SQLException {
        return detenidos(c, sucursalId, null);
    }

    /** @param productoId solo ese producto, o nulo para todos */
    public Map<String, Detenido> detenidos(Connection c, String sucursalId, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT l.producto_id, MAX(%s), MAX(COALESCE(k.caduca_el < ?, 0))
                FROM lotes l
                LEFT JOIN caducidades_lote k ON k.id = l.id
                WHERE l.sucursal_id = ? %s AND %s > 0 GROUP BY l.producto_id""".formatted(EN_CAMINO,
                productoId == null ? "" : "AND l.producto_id = ?", QUEDA))) {
            ps.setString(1, hoy());
            ps.setString(2, sucursalId);
            if (productoId != null) {
                ps.setString(3, productoId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Detenido> detenidos = new HashMap<>();
                while (rs.next()) {
                    if (rs.getBoolean(2) || rs.getBoolean(3)) {
                        detenidos.put(rs.getString(1), new Detenido(rs.getBoolean(2), rs.getBoolean(3)));
                    }
                }
                return detenidos;
            }
        }
    }

    private List<Lote> consultar(Connection c, String sql, String... parametros) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < parametros.length; i++) {
                ps.setString(i + 1, parametros[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Lote> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(new Lote(rs.getString("id"), rs.getString("folio"), rs.getString("producto_id"),
                            rs.getString("sucursal_id"), rs.getString("origen"),
                            ProductoRepository.decimal(rs, "cantidad_inicial"),
                            ProductoRepository.decimal(rs, "existencia"), rs.getLong("costo_unitario_centavos"),
                            Tiempo.leer(rs.getString("fecha_ingreso")),
                            BigDecimal.valueOf(rs.getDouble("costo_exacto"))));
                }
                return lista;
            }
        }
    }
}
