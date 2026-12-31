package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Productos de una sucursal con su existencia, precios y mínimo/máximo, solo para consulta
 * (supervisor). No modifica nada: la existencia baja con las ventas registradas en caja.
 */
public class InventarioSucursalService {

    /** Precio actual de una presentación en la sucursal (lote más antiguo con existencia). */
    public record Precio(Presentacion presentacion, long precioCentavos) {
    }

    /**
     * @param existencia lo que de verdad está en la tienda
     * @param enCamino   lo que ya se le mandó y todavía no recibe: no se vende, pero cuenta para no pedirlo otra vez
     * @param caducado de lo que tiene o le viene, lo que ya caducó: no cuenta para pedir, porque no se puede vender
     * @param surtido si ya le llegó alguna vez; un producto recién asignado no está agotado: está por surtirse
     * @param suspendido la tienda lo dejó de vender: se ve mientras le quede mercancía, y ya no se pide
     */
    public record Fila(ProductoCatalogo producto, BigDecimal existencia, BigDecimal minimo, BigDecimal maximo,
                       List<Precio> precios, boolean surtido, boolean suspendido, BigDecimal enCamino,
                       BigDecimal caducado) {

        /** Con cuánto cuenta la tienda para vender: con esto se decide si hace falta pedir. */
        public BigDecimal conLoQueViene() {
            return existencia.add(enCamino).subtract(caducado);
        }

        public boolean agotado() {
            return surtido && !suspendido && existencia.signum() <= 0 && enCamino.signum() <= 0;
        }

        /** Ya no le queda nada, pero su mercancía viene en camino. */
        public boolean esperaLlegada() {
            return surtido && !suspendido && existencia.signum() <= 0 && enCamino.signum() > 0;
        }

        public boolean enMinimo() {
            return producto.activo() && !suspendido && surtido && !agotado() && maximo.signum() > 0 && conLoQueViene().compareTo(minimo) <= 0;
        }

        /** Con mínimo y máximo, ya llegó a su mínimo o se agotó. */
        public boolean porReabastecer() {
            return producto.activo() && !suspendido && maximo.signum() > 0 && conLoQueViene().compareTo(minimo) <= 0;
        }
    }

    /**
     * Producto que llegó a su mínimo (o se agotó) en la sucursal.
     *
     * @param ordenPendiente folio de la orden de reabastecimiento que espera al administrador, o {@code null}
     */
    public record Bajo(String productoId, String nombre, Unidad unidad, BigDecimal existencia, BigDecimal minimo,
                       String ordenPendiente) {

        public boolean agotado() {
            return existencia.signum() <= 0;
        }
    }

    private final Database database;
    private final ProductoRepository productos = new ProductoRepository();
    private final LoteRepository lotes = new LoteRepository();

    public InventarioSucursalService(Database database) {
        this.database = database;
    }

    /**
     * Productos de la sucursal (activos, o deshabilitados con mercancía): los que ya se le surtieron (tienen lote) o se le asignaron
     * con su mínimo y máximo, igual que en «Mínimos y máximos» del administrador.
     */
    public List<Fila> listar(String sucursalId) {
        return database.con(c -> listar(c, sucursalId, lotes.deSucursal(c, sucursalId)));
    }

    private List<Fila> listar(Connection c, String sucursalId, List<LoteRepository.Lote> deLaSucursal)
            throws SQLException {
        Map<String, List<LoteRepository.Lote>> lotesPorProducto = new HashMap<>();
        for (LoteRepository.Lote lote : deLaSucursal) {
            lotesPorProducto.computeIfAbsent(lote.productoId(), k -> new ArrayList<>()).add(lote);
        }
        Map<String, Map<String, Long>> precios = lotes.preciosDeSucursal(c, sucursalId);
        Map<String, BigDecimal[]> limites = limites(c, sucursalId);
        Map<String, BigDecimal> existencias = existencias(c, sucursalId);
        Map<String, BigDecimal> vienen = lotes.enCamino(c, sucursalId);
        Map<String, BigDecimal> caducado = lotes.caducado(c, sucursalId);

        java.util.Set<String> suspendidos = new com.cremerias.puntoventa.repository.SuspensionRepository()
                .deSucursal(c, sucursalId);
        List<Fila> filas = new ArrayList<>();
        for (ProductoCatalogo p : productos.listar(c)) {
            List<LoteRepository.Lote> suyos = lotesPorProducto.get(p.id());
            // Uno deshabilitado, o que la tienda dejó de vender, se sigue viendo mientras le quede mercancía: si no, se perdería de vista.
            boolean suspendido = suspendidos.contains(p.id());
            if (p.activo() && !suspendido ? suyos == null && !limites.containsKey(p.id())
                    : existencias.getOrDefault(p.id(), BigDecimal.ZERO).signum() <= 0) {
                continue;
            }
            List<Precio> preciosProducto = new ArrayList<>();
            for (Presentacion pr : p.presentaciones()) {
                PreciosLote.Tramos tramos = pr.activo() && suyos != null
                        ? PreciosLote.de(suyos, precios, pr.id()) : null;
                if (tramos != null) {
                    preciosProducto.add(new Precio(pr, tramos.precioActual()));
                }
            }
            BigDecimal[] l = limites.getOrDefault(p.id(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            BigDecimal viene = vienen.getOrDefault(p.id(), BigDecimal.ZERO.setScale(3));
            filas.add(new Fila(p, existencias.getOrDefault(p.id(), BigDecimal.ZERO.setScale(3)).subtract(viene), l[0], l[1],
                    List.copyOf(preciosProducto), suyos != null, suspendido, viene,
                    caducado.getOrDefault(p.id(), BigDecimal.ZERO)));
        }
        return filas;
    }

    /**
     * Productos con mínimo y máximo que ya llegaron a su mínimo, los agotados primero. Lo que queda
     * se sigue vendiendo; es el aviso para que el supervisor vea el reabastecimiento. Los que apenas se
     * le asignaron y nunca le han llegado no cuentan: no bajaron, están por surtirse.
     */
    public List<Bajo> enMinimo(String sucursalId) {
        return database.con(c -> {
            // Es todo lo que hay menos lo caducado, y solo de esta tienda: se revisa al cambiar de pantalla, y ver la
            // fecha movimiento por movimiento de todas las tiendas tardaba un segundo cada vez.
            try (PreparedStatement ps = c.prepareStatement("""
                    WITH e AS MATERIALIZED (
                        SELECT q.producto_id, (COALESCE((SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) FROM movimientos_inventario m
                                    WHERE m.sucursal_id = q.sucursal_id AND m.producto_id = q.producto_id), 0)
                                - COALESCE((SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) FROM lotes x
                                    JOIN caducidades_lote k ON k.id = x.id AND k.caduca_el < """ + com.cremerias.puntoventa.util.FechaSql.hoy() + """

                                    JOIN movimientos_inventario m ON m.lote_id = x.id
                                    WHERE x.producto_id = q.producto_id AND x.sucursal_id = q.sucursal_id), 0))
                               / 1000.0 AS existencia
                        FROM limites_sucursal q WHERE q.sucursal_id = ?1 AND q.maximo > 0)
                    SELECT p.id, p.nombre, p.unidad, e.existencia, l.minimo,
                           (SELECT o.folio FROM ordenes_reabastecimiento o
                            WHERE o.sucursal_id = l.sucursal_id AND o.producto_id = l.producto_id
                              AND o.estado = 'PENDIENTE'
                            ORDER BY o.creado_en DESC LIMIT 1) AS orden
                    FROM limites_sucursal l
                    JOIN productos p ON p.id = l.producto_id AND p.eliminado_en IS NULL AND p.activo = 1
                    JOIN e ON e.producto_id = l.producto_id
                    WHERE l.sucursal_id = ?1 AND l.maximo > 0 AND e.existencia <= l.minimo
                      AND EXISTS (SELECT 1 FROM lotes x
                                  WHERE x.sucursal_id = l.sucursal_id AND x.producto_id = l.producto_id)
                      AND NOT """ + " " + com.cremerias.puntoventa.repository.SuspensionRepository.SUSPENDIDO + """

                    ORDER BY e.existencia > 0, p.nombre""")) {
                ps.setString(1, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Bajo> bajos = new ArrayList<>();
                    while (rs.next()) {
                        bajos.add(new Bajo(rs.getString(1), rs.getString(2), Unidad.valueOf(rs.getString(3)),
                                decimal(rs.getDouble(4)), decimal(rs.getDouble(5)), rs.getString(6)));
                    }
                    return bajos;
                }
            }
        });
    }

    /** Estado de reabasto de un producto en la sucursal, para el panel de solo lectura del administrador. */
    public enum EstadoInventario { SIN_SURTIR, EN_CAMINO, AGOTADO, EN_MINIMO, POR_REABASTECER, OK }

    /** Cuánto se vendió de un producto en el periodo filtrado (cantidad e importe). */
    private record VentaProducto(BigDecimal cantidad, long importeCentavos) {
    }

    /**
     * Fila de {@link #listar} con lo que además necesita el administrador: costo promedio y valor
     * del inventario al costo, lo vendido en el periodo, y última venta/días sin venta. La ganancia es nula si no
     * se vendió o si algo de lo vendido entró sin costo.
     */
    public record FilaDetallada(Sucursal sucursal, Fila fila, EstadoInventario estado, long costoPromedioCentavos,
                                long valorInventarioCentavos, BigDecimal cantidadVendida, long importeVendidoCentavos,
                                Instant ultimaVenta, Long diasSinVenta, Long gananciaCentavos) {
    }

    /** Un movimiento de inventario de un producto en una sucursal, para el detalle del administrador. */
    public record Movimiento(String tipo, BigDecimal cantidad, Instant fecha, String notas) {
    }

    /**
     * Como {@link #listar}, pero con costo/valor de inventario, lo vendido en el periodo y la
     * última venta de cada producto. Solo para el administrador, igual que Gastos y Nómina.
     */
    public List<FilaDetallada> listarDetallado(Usuario quien, Sucursal sucursal, LocalDate desde, LocalDate hasta) {
        validarAdmin(quien);
        ZoneId zona = ZoneId.systemDefault();
        Instant inicio = desde.atStartOfDay(zona).toInstant();
        Instant fin = hasta.plusDays(1).atStartOfDay(zona).toInstant();
        Instant ahora = Instant.now();
        return database.con(c -> {
            List<LoteRepository.Lote> deLaSucursal = lotes.deSucursal(c, sucursal.id());
            List<Fila> base = listar(c, sucursal.id(), deLaSucursal);
            Map<String, Long> valorPorProducto = new HashMap<>();
            Map<String, Long> valorEnCamino = new HashMap<>();
            java.util.Set<String> enPiso = lotes.idsEnPiso(c, sucursal.id());
            for (LoteRepository.Lote l : deLaSucursal) {
                (enPiso.contains(l.id()) ? valorPorProducto : valorEnCamino).merge(l.productoId(), l.valor(), Long::sum);
            }
            Map<String, VentaProducto> vendido = vendidoPorProducto(c, sucursal.id(), inicio, fin);
            Map<String, Long> costoVendido = costoVendidoPorProducto(c, sucursal.id(), inicio, fin);
            Map<String, Instant> ultimaVenta = ultimaVentaPorProducto(c, sucursal.id());
            Set<String> conOrdenPendiente = conOrdenPendiente(c, sucursal.id());

            List<FilaDetallada> filas = new ArrayList<>();
            for (Fila f : base) {
                String id = f.producto().id();
                long valorInventario = valorPorProducto.getOrDefault(id, 0L);
                // Si no le queda nada pero ya viene, el costo es el de lo que viene.
                long costoPromedio = f.existencia().signum() != 0
                        ? Math.round(valorInventario / f.existencia().doubleValue()) : f.enCamino().signum() == 0 ? 0
                        : Math.round(valorEnCamino.getOrDefault(id, 0L) / f.enCamino().doubleValue());
                VentaProducto v = vendido.getOrDefault(id, new VentaProducto(BigDecimal.ZERO, 0));
                Instant ultima = ultimaVenta.get(id);
                Long dias = ultima == null ? null : ChronoUnit.DAYS.between(ultima, ahora);
                EstadoInventario estado = !f.surtido() ? EstadoInventario.SIN_SURTIR
                        : f.esperaLlegada() ? EstadoInventario.EN_CAMINO
                        : f.agotado() ? EstadoInventario.AGOTADO
                        : f.porReabastecer() ? (conOrdenPendiente.contains(id) ? EstadoInventario.POR_REABASTECER
                                : EstadoInventario.EN_MINIMO)
                        : EstadoInventario.OK;
                filas.add(new FilaDetallada(sucursal, f, estado, costoPromedio, valorInventario, v.cantidad(),
                        v.importeCentavos(), ultima, dias,
                        costoVendido.containsKey(id) ? v.importeCentavos() - costoVendido.get(id) : null));
            }
            return filas;
        });
    }

    /** Lotes de un producto en una sucursal (más antiguo primero), para el detalle del administrador. */
    public List<LoteRepository.Lote> lotesDe(Usuario quien, String productoId, String sucursalId) {
        validarAdmin(quien);
        return database.con(c -> lotes.deProducto(c, productoId, sucursalId));
    }

    /** Últimos movimientos de inventario de un producto en una sucursal, para el detalle del administrador. */
    public List<Movimiento> movimientos(Usuario quien, String productoId, String sucursalId, int limite) {
        validarAdmin(quien);
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT tipo, cantidad, fecha, notas FROM movimientos_inventario
                    WHERE producto_id = ? AND sucursal_id = ?
                    ORDER BY fecha DESC LIMIT ?""")) {
                ps.setString(1, productoId);
                ps.setString(2, sucursalId);
                ps.setInt(3, limite);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Movimiento> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new Movimiento(rs.getString(1), decimal(rs.getDouble(2)),
                                Tiempo.leer(rs.getString(3)), rs.getString(4)));
                    }
                    return lista;
                }
            }
        });
    }

    private static Map<String, VentaProducto> vendidoPorProducto(Connection c, String sucursalId, Instant desde,
                                                                  Instant hastaExclusivo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT d.producto_id,
                       SUM(COALESCE(d.cantidad_base, d.cantidad)
                           - COALESCE((SELECT SUM(y.cantidad_base) FROM devolucion_venta_detalle y
                                       WHERE y.venta_detalle_id = d.id), 0)),
                       SUM(d.importe_centavos
                           - COALESCE((SELECT SUM(CASE (SELECT q.metodo_reembolso FROM devoluciones_venta q WHERE q.id = y.devolucion_id)
                                              WHEN 'SIN_REEMBOLSO' THEN 0 ELSE y.importe_centavos END)
                                       FROM devolucion_venta_detalle y
                                       WHERE y.venta_detalle_id = d.id), 0))
                FROM venta_detalle d JOIN ventas v ON v.id = d.venta_id
                WHERE v.sucursal_id = ? AND v.estado = 'COMPLETADA' AND v.fecha >= ? AND v.fecha < ?
                GROUP BY d.producto_id""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, VentaProducto> mapa = new HashMap<>();
                while (rs.next()) {
                    mapa.put(rs.getString(1), new VentaProducto(decimal(rs.getDouble(2)), rs.getLong(3)));
                }
                return mapa;
            }
        }
    }

    /** Lo que costó lo vendido de cada producto, ya sin lo que regresó en buen estado. */
    private static Map<String, Long> costoVendidoPorProducto(Connection c, String sucursalId, Instant desde,
                                                             Instant hastaExclusivo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT x.producto_id, ROUND(SUM(x.costo)), MIN(x.con_costo) FROM (
                    SELECT s.producto_id, s.vendido * l.costo_exacto AS costo,
                           l.costo_unitario_centavos > 0 AS con_costo
                    FROM (SELECT m.producto_id, m.lote_id, -SUM(m.cantidad) AS vendido
                          FROM ventas v
                          JOIN movimientos_inventario m ON m.referencia_id = v.id AND m.tipo = 'VENTA'
                          WHERE v.sucursal_id = ?1 AND v.estado = 'COMPLETADA' AND v.fecha >= ?2 AND v.fecha < ?3
                          GROUP BY m.producto_id, m.lote_id) s
                    JOIN v_lotes l ON l.id = s.lote_id
                    UNION ALL
                    SELECT m.producto_id, -m.cantidad * l.costo_exacto, 1
                    FROM ventas v
                    JOIN devoluciones_venta d ON d.venta_id = v.id
                    JOIN movimientos_inventario m ON m.referencia_id = d.id AND m.tipo = 'DEVOLUCION_CLIENTE'
                    JOIN v_lotes l ON l.id = m.lote_id
                    WHERE v.sucursal_id = ?1 AND v.estado = 'COMPLETADA' AND v.fecha >= ?2 AND v.fecha < ?3
                ) x GROUP BY x.producto_id""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Long> mapa = new HashMap<>();
                while (rs.next()) {
                    if (rs.getInt(3) == 1) {
                        mapa.put(rs.getString(1), rs.getLong(2));
                    }
                }
                return mapa;
            }
        }
    }

    /** Casi todo se vendió hace poco: solo si algo no, se repasa toda la historia de la tienda, que crece cada día. */
    private static final int DIAS_RECIENTES = 60;

    private static Map<String, Instant> ultimaVentaPorProducto(Connection c, String sucursalId) throws SQLException {
        String reciente = Tiempo.formatear(Instant.now().minus(DIAS_RECIENTES, ChronoUnit.DAYS));
        Map<String, Instant> mapa = ultimaVenta(c, sucursalId, ">= ?", reciente);
        Set<String> vendidos = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT p.id FROM productos p WHERE EXISTS (SELECT 1 FROM movimientos_inventario m
                    WHERE m.sucursal_id = ? AND m.producto_id = p.id AND m.cantidad < 0 AND m.tipo = 'VENTA')""")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    vendidos.add(rs.getString(1));
                }
            }
        }
        if (!mapa.keySet().containsAll(vendidos)) {
            ultimaVenta(c, sucursalId, "< ?", reciente).forEach(mapa::putIfAbsent);
        }
        return mapa;
    }

    private static Map<String, Instant> ultimaVenta(Connection c, String sucursalId, String cuando, String fecha)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT d.producto_id, MAX(v.fecha) FROM ventas v CROSS JOIN venta_detalle d ON d.venta_id = v.id
                WHERE v.sucursal_id = ? AND v.estado = 'COMPLETADA' AND v.fecha %s
                GROUP BY d.producto_id""".formatted(cuando))) {
            ps.setString(1, sucursalId);
            ps.setString(2, fecha);
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Instant> mapa = new HashMap<>();
                while (rs.next()) {
                    mapa.put(rs.getString(1), Tiempo.leer(rs.getString(2)));
                }
                return mapa;
            }
        }
    }

    private static Set<String> conOrdenPendiente(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT DISTINCT producto_id FROM ordenes_reabastecimiento
                WHERE sucursal_id = ? AND estado = 'PENDIENTE'""")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                Set<String> set = new HashSet<>();
                while (rs.next()) {
                    set.add(rs.getString(1));
                }
                return set;
            }
        }
    }

    private static void validarAdmin(Usuario quien) {
        if (quien.rol() != Rol.ADMINISTRADOR) {
            throw new IllegalStateException("Solo el administrador puede ver el detalle de productos por sucursal.");
        }
    }

    private static Map<String, BigDecimal[]> limites(Connection c, String sucursalId) throws SQLException {
        Map<String, BigDecimal[]> limites = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT producto_id, minimo, maximo FROM limites_sucursal WHERE sucursal_id = ?")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    limites.put(rs.getString(1), new BigDecimal[]{decimal(rs.getDouble(2)), decimal(rs.getDouble(3))});
                }
            }
        }
        return limites;
    }

    private static Map<String, BigDecimal> existencias(Connection c, String sucursalId) throws SQLException {
        Map<String, BigDecimal> existencias = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT producto_id, existencia FROM v_existencias WHERE sucursal_id = ?")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    existencias.put(rs.getString(1), decimal(rs.getDouble(2)));
                }
            }
        }
        return existencias;
    }

    private static BigDecimal decimal(double valor) {
        return BigDecimal.valueOf(valor).setScale(3, RoundingMode.HALF_UP);
    }
}
