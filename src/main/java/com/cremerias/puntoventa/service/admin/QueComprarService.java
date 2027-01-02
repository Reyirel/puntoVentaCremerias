package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Qué se va a acabar y cuánto pedir. Compara lo que se vende al día (en las últimas cuatro semanas, en todas
 * las sucursales) con lo que queda en el almacén y en las tiendas, y lo reparte por el proveedor al que se le
 * compró la última vez.
 */
public class QueComprarService {

    private static final int DIAS_DE_VENTAS = 28;
    /** Con menos días de ventas, un buen sábado haría pedir de más. */
    private static final int DIAS_MINIMOS = 7;

    /**
     * Un producto por pedir.
     *
     * @param proveedorId  al que se le compró la última vez, o null si nunca se ha comprado
     * @param presentacion en la que vino la última vez, o null si fue por pieza o por kilo
     * @param queda        lo que hay entre el almacén y las tiendas (nunca menos de cero)
     * @param dias         para cuántos días alcanza lo que queda
     * @param pedir        cuánto pedir, en {@code presentacion}: siempre cajas completas o kilos enteros
     */
    public record Sugerencia(ProductoCatalogo producto, String proveedorId, String proveedor, Presentacion presentacion,
                             BigDecimal queda, int dias, BigDecimal pedir) {
    }

    private record Origen(String proveedorId, String proveedor, String presentacionId) {
    }

    private final Database database;
    private final ProductoRepository productos = new ProductoRepository();

    public QueComprarService(Database database) {
        this.database = database;
    }

    /** Lo que no alcanza para {@code paraDias} días, primero lo que se acaba antes. */
    public List<Sugerencia> sugerencias(int paraDias) {
        return database.con(c -> {
            Instant ahora = Tiempo.leer(Tiempo.ahora());
            Instant desde = ahora.minus(Duration.ofDays(DIAS_DE_VENTAS));
            BigDecimal dias = BigDecimal.valueOf(diasConVentas(c, desde, ahora));
            Map<String, BigDecimal> vendido = sumas(c, """
                    SELECT d.producto_id, SUM(COALESCE(d.cantidad_base, d.cantidad)
                       - COALESCE((SELECT SUM(y.cantidad_base) FROM devolucion_venta_detalle y
                                   WHERE y.venta_detalle_id = d.id), 0))
                    FROM v_venta_detalle d
                    WHERE d.estado = 'COMPLETADA' AND d.fecha >= ? GROUP BY d.producto_id""", Tiempo.formatear(desde));
            // Lo caducado sigue ahí, pero ya no se vende: no cuenta como que queda. Se suma por lote, que es lo que el
            // índice resuelve solo; por movimiento tardaba un segundo en una tienda con años de ventas.
            Map<String, BigDecimal> existencias = sumas(c, """
                    SELECT producto_id, SUM(hay) / 1000.0 FROM (
                        SELECT l.producto_id, q.hay
                        FROM (SELECT lote_id, SUM(CAST(ROUND(cantidad * 1000) AS INTEGER)) AS hay FROM movimientos_inventario
                              WHERE lote_id IS NOT NULL GROUP BY lote_id) q
                        JOIN lotes l ON l.id = q.lote_id
                        WHERE q.hay <> 0 AND NOT EXISTS (SELECT 1 FROM caducidades_lote k
                            WHERE k.id = l.id AND k.caduca_el < """ + com.cremerias.puntoventa.util.FechaSql.hoy() + """
                                                     )
                        UNION ALL
                        SELECT producto_id, CAST(ROUND(cantidad * 1000) AS INTEGER) FROM movimientos_inventario
                        WHERE lote_id IS NULL AND sucursal_id IS NOT NULL)
                    GROUP BY producto_id""", null);
            Map<String, Origen> origenes = origenes(c);
            List<Sugerencia> lista = new ArrayList<>();
            for (ProductoCatalogo p : productos.listar(c)) {
                BigDecimal total = vendido.get(p.id());
                if (!p.activo() || total == null || total.signum() <= 0) {
                    continue; // lo que no se vende no se vuelve a pedir
                }
                BigDecimal queda = existencias.getOrDefault(p.id(), BigDecimal.ZERO).max(BigDecimal.ZERO);
                BigDecimal necesario = total.multiply(BigDecimal.valueOf(diasDeVenta(p, paraDias))).divide(dias, 3, RoundingMode.HALF_UP);
                if (queda.compareTo(necesario) >= 0) {
                    continue;
                }
                Origen o = origenes.get(p.id());
                Presentacion pr = o == null ? null : p.presentaciones().stream()
                        .filter(x -> x.activo() && x.id().equals(o.presentacionId())).findFirst().orElse(null);
                BigDecimal factor = pr == null ? BigDecimal.ONE : pr.factor();
                lista.add(new Sugerencia(p, o == null ? null : o.proveedorId(), o == null ? null : o.proveedor(), pr, queda,
                        queda.multiply(dias).divide(total, 0, RoundingMode.DOWN).intValue(),
                        necesario.subtract(queda).divide(factor, 0, RoundingMode.CEILING)));
            }
            lista.sort(Comparator.comparingInt(Sugerencia::dias).thenComparing(s -> s.producto().nombre()));
            return lista;
        });
    }

    /** Lo de temporada no se pide para después de que termine. */
    private static long diasDeVenta(ProductoCatalogo p, int paraDias) {
        if (p.disponibilidad() != com.cremerias.puntoventa.model.Disponibilidad.TEMPORADA || p.temporada() == null) {
            return paraDias;
        }
        long quedan = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), p.temporada().fin()) + 1;
        return Math.clamp(quedan, 0, paraDias);
    }

    /** «10 cajas», «12 kg», «6 piezas»: como se le dice al proveedor. */
    public static String cantidad(Sugerencia s, BigDecimal cuanto) {
        String n = cuanto.stripTrailingZeros().toPlainString();
        if (s.producto().unidad() == Unidad.KG && (s.presentacion() == null || s.presentacion().granel())) {
            return n + " kg";
        }
        if (s.presentacion() == null || s.presentacion().factor().compareTo(BigDecimal.ONE) == 0) {
            return n + (n.equals("1") ? " pieza" : " piezas");
        }
        return n + " × " + s.presentacion().nombre();
    }

    /** El pedido como se le manda al proveedor. */
    public static String mensaje(Map<Sugerencia, BigDecimal> pedido) {
        StringBuilder m = new StringBuilder("Hola, este es nuestro pedido:");
        pedido.forEach((s, cuanto) -> m.append("\n• ").append(cantidad(s, cuanto)).append(" de ").append(s.producto().nombre()));
        return m.append("\n¿Cuándo nos llega? Gracias.").toString();
    }

    /** Desde la primera venta, si el negocio lleva menos de cuatro semanas usando el sistema. */
    private static long diasConVentas(Connection c, Instant desde, Instant ahora) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT MIN(fecha) FROM v_ventas WHERE fecha >= ?")) {
            ps.setString(1, Tiempo.formatear(desde));
            try (ResultSet rs = ps.executeQuery()) {
                String primera = rs.next() ? rs.getString(1) : null;
                long dias = primera == null ? DIAS_DE_VENTAS : Duration.between(Tiempo.leer(primera), ahora).toDays() + 1;
                return Math.max(DIAS_MINIMOS, Math.min(DIAS_DE_VENTAS, dias));
            }
        }
    }

    private static Map<String, BigDecimal> sumas(Connection c, String sql, String desde) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (desde != null) {
                ps.setString(1, desde);
            }
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, BigDecimal> mapa = new HashMap<>();
                while (rs.next()) {
                    mapa.put(rs.getString(1), BigDecimal.valueOf(rs.getDouble(2)).setScale(3, RoundingMode.HALF_UP));
                }
                return mapa;
            }
        }
    }

    /** De quién y en qué presentación vino cada producto en su compra más reciente. */
    private static Map<String, Origen> origenes(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT d.producto_id, d.presentacion_id, v.id, v.nombre
                FROM compra_detalle d
                JOIN compras k ON k.id = d.compra_id
                JOIN proveedores v ON v.id = k.proveedor_id AND v.activo = 1 AND v.eliminado_en IS NULL
                WHERE""" + CompraService.VALE + "ORDER BY k.fecha, k.rowid");
             ResultSet rs = ps.executeQuery()) {
            Map<String, Origen> mapa = new HashMap<>();
            while (rs.next()) {
                mapa.put(rs.getString(1), new Origen(rs.getString(3), rs.getString(4), rs.getString(2)));
            }
            return mapa;
        }
    }
}
