package com.cremerias.puntoventa.repository;

import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Consultas de ventas/costo/kilos/meta para el módulo Indicadores. */
public class IndicadoresRepository {

    /** Fecha y total de una venta completada; de aquí salen tickets, horas y clientes por día. */
    public record VentaFila(Instant fecha, long totalCentavos) {
    }

    /** Meta capturada de una sucursal/año/mes. Los campos de KPI son nulos si no se han capturado. */
    public record MetaFila(long ventaCentavos, BigDecimal kilosGramos, BigDecimal articulosTicket, Double utilidadPct) {
    }

    /** Ponderación de cada KPI del tablero (venta/kilos/artículos por ticket/utilidad), de configuracion_general. */
    public record Ponderaciones(int venta, int kilos, int articulosTicket, int utilidad) {
    }

    /** Kilos vendidos (gramaje neto) de una marca en el periodo. */
    public record MarcaKilos(String marca, BigDecimal gramos) {
    }

    /**
     * Ventas completadas (no canceladas) del periodo menos lo reembolsado a clientes por devoluciones
     * en el periodo (la devolución cuenta el día en que se hace, como en el corte de caja).
     */
    public long ventaNeta(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE((SELECT SUM(total_centavos) FROM v_ventas
                                 WHERE sucursal_id = ? AND estado = 'COMPLETADA' AND fecha >= ? AND fecha < ?), 0)
                     - COALESCE((SELECT SUM(reembolso_centavos) FROM devoluciones_venta
                                 WHERE sucursal_id = ? AND fecha >= ? AND fecha < ?), 0)""")) {
            for (int i = 0; i < 2; i++) {
                ps.setString(1 + i * 3, sucursalId);
                ps.setString(2 + i * 3, Tiempo.formatear(desde));
                ps.setString(3 + i * 3, Tiempo.formatear(hastaExclusivo));
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /** Fecha y monto de cada reembolso a clientes del periodo (para restarlo por día). */
    public List<VentaFila> reembolsosDelPeriodo(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT fecha, reembolso_centavos FROM devoluciones_venta
                WHERE sucursal_id = ? AND fecha >= ? AND fecha < ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                List<VentaFila> filas = new ArrayList<>();
                while (rs.next()) {
                    filas.add(new VentaFila(Tiempo.leer(rs.getString(1)), rs.getLong(2)));
                }
                return filas;
            }
        }
    }

    /** Devoluciones, ajustes y diferencias de caja del periodo (todo al costo, salvo lo reembolsado). */
    public record Operacion(int devoluciones, long reembolsadoCentavos, long costoNoVendibleCentavos,
                            long ajustesPerdidaCentavos, long ajustesSobranteCentavos, long faltantesCajaCentavos,
                            long sobrantesCajaCentavos) {
    }

    public Operacion operacion(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo) throws SQLException {
        String d = Tiempo.formatear(desde);
        String h = Tiempo.formatear(hastaExclusivo);
        int devoluciones;
        long reembolsado;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COUNT(*), COALESCE(SUM(reembolso_centavos), 0) FROM devoluciones_venta
                WHERE sucursal_id = ? AND fecha >= ? AND fecha < ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, d);
            ps.setString(3, h);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                devoluciones = rs.getInt(1);
                reembolsado = rs.getLong(2);
            }
        }
        long noVendible = suma(c, """
                SELECT COALESCE(SUM(x.costo_centavos), 0) FROM devolucion_venta_detalle x
                JOIN devoluciones_venta v ON v.id = x.devolucion_id
                WHERE v.sucursal_id = ? AND v.fecha >= ? AND v.fecha < ? AND x.estado_producto <> 'VENDIBLE'""",
                sucursalId, d, h);
        long perdida = -suma(c, """
                SELECT COALESCE(SUM(costo_centavos), 0) FROM ajustes_inventario
                WHERE sucursal_id = ? AND fecha >= ? AND fecha < ? AND cantidad < 0""", sucursalId, d, h);
        long sobrante = suma(c, """
                SELECT COALESCE(SUM(costo_centavos), 0) FROM ajustes_inventario
                WHERE sucursal_id = ? AND fecha >= ? AND fecha < ? AND cantidad > 0""", sucursalId, d, h);
        long faltantesCaja = -suma(c, """
                SELECT COALESCE(SUM(diferencia_centavos), 0) FROM turnos_caja
                WHERE sucursal_id = ? AND cerrado_en >= ? AND cerrado_en < ? AND diferencia_centavos < 0""",
                sucursalId, d, h);
        long sobrantesCaja = suma(c, """
                SELECT COALESCE(SUM(diferencia_centavos), 0) FROM turnos_caja
                WHERE sucursal_id = ? AND cerrado_en >= ? AND cerrado_en < ? AND diferencia_centavos > 0""",
                sucursalId, d, h);
        return new Operacion(devoluciones, reembolsado, noVendible, perdida, sobrante, faltantesCaja, sobrantesCaja);
    }

    private static long suma(Connection c, String sql, String... parametros) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < parametros.length; i++) {
                ps.setString(i + 1, parametros[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /**
     * Costo real de la mercancía vendida: el costo por unidad de cada lote realmente surtido
     * (PEPS), no el costo/precio actual del producto. Las ventas canceladas no cuentan porque se
     * filtra por el estado de la venta, aunque el movimiento VENTA original siga en la tabla. Un chofer sin internet
     * puede vender más de lo que decía su carga: eso no tiene lote y cuenta al último costo.
     */
    public long costoVenta(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(ROUND(SUM(-s.cantidad * COALESCE(
                           (SELECT l.costo_exacto FROM v_lotes l WHERE l.id = s.lote_id),
                           (SELECT x.costo_unitario_centavos FROM lotes x WHERE x.producto_id = s.producto_id
                            AND x.sucursal_id = s.sucursal_id ORDER BY x.fecha_ingreso DESC LIMIT 1), 0))), 0)
                FROM (SELECT mi.lote_id, mi.producto_id, mi.sucursal_id, SUM(mi.cantidad) AS cantidad
                      FROM v_ventas v CROSS JOIN movimientos_inventario mi ON mi.referencia_id = v.id
                      WHERE mi.tipo = 'VENTA' AND v.sucursal_id = ? AND v.estado = 'COMPLETADA'
                        AND v.fecha >= ? AND v.fecha < ?
                      GROUP BY mi.lote_id, mi.producto_id, mi.sucursal_id) s""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                // Lo que un cliente devolvió en buen estado regresó al inventario: ya no es costo de lo vendido.
                return rs.getLong(1) - suma(c, """
                        SELECT COALESCE(ROUND(SUM(mi.cantidad * l.costo_exacto)), 0)
                        FROM devoluciones_venta dv CROSS JOIN movimientos_inventario mi ON mi.referencia_id = dv.id
                        JOIN v_lotes l ON l.id = mi.lote_id
                        WHERE mi.tipo = 'DEVOLUCION_CLIENTE' AND dv.sucursal_id = ? AND mi.sucursal_id = dv.sucursal_id
                          AND mi.fecha >= ? AND mi.fecha < ?""",
                        sucursalId, Tiempo.formatear(desde), Tiempo.formatear(hastaExclusivo));
            }
        }
    }

    /**
     * Todo lo que se perdió en el periodo, al costo y una sola vez, para la utilidad neta: mermas, ajustes por
     * caducidad o daño, faltantes al contar (menos lo que del mismo producto apareció después), lo que se perdió en el
     * traslado y lo que la tienda regresó dañado o caducado. Los ajustes de salida guardan su costo en negativo.
     */
    public long mermasCentavos(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo) throws SQLException {
        String d = Tiempo.formatear(desde);
        String h = Tiempo.formatear(hastaExclusivo);
        return suma(c, """
                SELECT COALESCE(SUM(costo_centavos), 0) FROM mermas
                WHERE sucursal_id = ? AND fecha >= ? AND fecha < ?""", sucursalId, d, h)
                - suma(c, """
                SELECT COALESCE(SUM(costo_centavos), 0) FROM ajustes_inventario
                WHERE sucursal_id = ? AND fecha >= ? AND fecha < ? AND motivo IN ('CADUCIDAD', 'DANO')""",
                sucursalId, d, h)
                + suma(c, """
                SELECT COALESCE(SUM(MAX(0, falta)), 0) FROM (
                    SELECT -SUM(costo_centavos) AS falta FROM ajustes_inventario
                    WHERE sucursal_id = ? AND fecha >= ? AND fecha < ? AND motivo IN ('FALTANTE', 'SOBRANTE')
                    GROUP BY producto_id)""", sucursalId, d, h)
                + suma(c, """
                SELECT COALESCE(ROUND(SUM(a.cantidad * l.costo_exacto)), 0)
                FROM aclaraciones_surtido a
                JOIN recepcion_surtido_detalle x ON x.id = a.recepcion_detalle_id
                JOIN recepciones_surtido r ON r.id = x.recepcion_id
                JOIN v_lotes l ON l.id = x.lote_id
                WHERE r.sucursal_id = ? AND a.fecha >= ? AND a.fecha < ? AND a.decision = 'PERDIDA'""", sucursalId, d, h)
                + suma(c, """
                SELECT COALESCE(SUM(x.costo_centavos), 0)
                FROM devolucion_sucursal_detalle x JOIN devoluciones_sucursal v ON v.id = x.devolucion_id
                WHERE v.sucursal_id = ? AND v.fecha >= ? AND v.fecha < ? AND x.estado_producto <> 'VENDIBLE'""",
                sucursalId, d, h);
    }

    /**
     * De cada entrada de una tienda, lo que el almacén le gana por pieza o kilo: el precio al que se la dio menos lo que
     * le costó. Lo que no llegó por un surtido (inventario inicial) no le deja nada al almacén. Lo que la tienda convirtió
     * (un queso entero en paquetes) lleva la ganancia de la mercancía de donde salió.
     */
    private static final String MARGEN = """
            JOIN (WITH RECURSIVE surtido(lote, margen) AS (
                      SELECT lote_destino_id,
                             SUM(COALESCE(importe_interno_centavos, costo_total_centavos) - costo_total_centavos) * 1.0
                                 / SUM(cantidad)
                      FROM surtido_detalle GROUP BY lote_destino_id),
                  partes(lote, origen, parte) AS (
                      SELECT t.lote_destino_id, m.lote_id, -m.cantidad * 1.0 / t.cantidad_destino
                      FROM transformaciones t CROSS JOIN movimientos_inventario m ON m.referencia_id = t.id
                      WHERE m.tipo = 'TRANSFORMACION_SALIDA'
                      UNION ALL
                      SELECT p.lote, m.lote_id, p.parte * -m.cantidad / t.cantidad_destino
                      FROM partes p JOIN transformaciones t ON t.lote_destino_id = p.origen
                      CROSS JOIN movimientos_inventario m ON m.referencia_id = t.id
                      WHERE m.tipo = 'TRANSFORMACION_SALIDA')
                  SELECT lote, margen FROM surtido
                  UNION ALL
                  SELECT p.lote, SUM(p.parte * s.margen) FROM partes p JOIN surtido s ON s.lote = p.origen
                  GROUP BY p.lote) g ON g.lote = """;

    /**
     * La parte de la ganancia que es del almacén: lo que ganó en lo que la tienda ya vendió o perdió por su cuenta, menos
     * lo que perdió él (lo del camino que no pagó la tienda y lo dañado que le aceptó de regreso). El resto es de la tienda.
     */
    public long gananciaAlmacen(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo) throws SQLException {
        String d = Tiempo.formatear(desde);
        String h = Tiempo.formatear(hastaExclusivo);
        long vendido = suma(c, "SELECT CAST(ROUND(COALESCE(SUM(-mi.cantidad * g.margen), 0)) AS INTEGER)"
                + " FROM movimientos_inventario mi JOIN v_ventas v ON v.id = mi.referencia_id " + MARGEN + """
                 mi.lote_id
                WHERE mi.tipo = 'VENTA' AND v.sucursal_id = ? AND v.estado = 'COMPLETADA' AND v.fecha >= ? AND v.fecha < ?""",
                sucursalId, d, h);
        long devuelto = suma(c, "SELECT CAST(ROUND(COALESCE(SUM(mi.cantidad * g.margen), 0)) AS INTEGER)"
                + " FROM devoluciones_venta dv CROSS JOIN movimientos_inventario mi ON mi.referencia_id = dv.id "
                + MARGEN + """
                 mi.lote_id
                WHERE mi.tipo = 'DEVOLUCION_CLIENTE' AND dv.sucursal_id = ? AND mi.sucursal_id = dv.sucursal_id
                  AND mi.fecha >= ? AND mi.fecha < ?""",
                sucursalId, d, h);
        long merma = suma(c, "SELECT CAST(ROUND(COALESCE(SUM(-mi.cantidad * g.margen), 0)) AS INTEGER)"
                + " FROM movimientos_inventario mi JOIN mermas m ON m.id = mi.referencia_id " + MARGEN + """
                 mi.lote_id
                WHERE mi.tipo = 'MERMA' AND m.sucursal_id = ? AND m.fecha >= ? AND m.fecha < ?""", sucursalId, d, h);
        long ajustes = suma(c, "SELECT CAST(ROUND(COALESCE(SUM(-mi.cantidad * g.margen), 0)) AS INTEGER)"
                + " FROM movimientos_inventario mi JOIN ajustes_inventario a ON a.id = mi.referencia_id " + MARGEN + """
                 mi.lote_id
                WHERE mi.tipo = 'AJUSTE' AND a.sucursal_id = ? AND a.fecha >= ? AND a.fecha < ?
                  AND a.motivo IN ('CADUCIDAD', 'DANO')""", sucursalId, d, h);
        long faltante = suma(c, "SELECT CAST(ROUND(COALESCE(SUM(MAX(0, falta)), 0)) AS INTEGER) FROM ("
                + "SELECT SUM(-mi.cantidad * g.margen) AS falta"
                + " FROM movimientos_inventario mi JOIN ajustes_inventario a ON a.id = mi.referencia_id " + MARGEN + """
                 mi.lote_id
                WHERE mi.tipo = 'AJUSTE' AND a.sucursal_id = ? AND a.fecha >= ? AND a.fecha < ?
                  AND a.motivo IN ('FALTANTE', 'SOBRANTE') GROUP BY a.producto_id)""", sucursalId, d, h);
        // Lo que se perdió en el camino: si la tienda lo pagó, el almacén ganó igual; si no, el almacén pierde lo que costó.
        long camino = suma(c, "SELECT CAST(ROUND(COALESCE(SUM(CASE WHEN EXISTS (SELECT 1 FROM movimientos_credito k"
                + " WHERE k.referencia_id = a.id AND k.tipo = 'CARGO') OR (a.nota_credito_centavos = 0 AND EXISTS ("
                + "SELECT 1 FROM movimientos_credito k WHERE k.surtido_id = r.surtido_id AND k.tipo = 'CARGO'"
                + " AND k.referencia_id = r.surtido_id)) THEN a.cantidad * g.margen"
                + " ELSE -a.cantidad * l.costo_exacto END), 0)) AS INTEGER)"
                + " FROM aclaraciones_surtido a JOIN recepcion_surtido_detalle x ON x.id = a.recepcion_detalle_id"
                + " JOIN recepciones_surtido r ON r.id = x.recepcion_id JOIN v_lotes l ON l.id = x.lote_id " + MARGEN + """
                 l.id
                WHERE a.decision = 'PERDIDA' AND r.sucursal_id = ? AND a.fecha >= ? AND a.fecha < ?""", sucursalId, d, h);
        long aceptado = suma(c, """
                SELECT COALESCE(SUM(x.costo_centavos), 0)
                FROM devolucion_sucursal_detalle x JOIN devoluciones_sucursal v ON v.id = x.devolucion_id
                WHERE v.sucursal_id = ? AND v.fecha >= ? AND v.fecha < ? AND x.estado_producto <> 'VENDIBLE'
                  AND v.nota_credito_centavos > 0""", sucursalId, d, h);
        long noAceptado = suma(c, "SELECT CAST(ROUND(COALESCE(SUM(-mi.cantidad * g.margen * x.malas / x.todas), 0)) AS INTEGER)"
                + " FROM movimientos_inventario mi JOIN devoluciones_sucursal v ON v.id = mi.referencia_id"
                + " JOIN (SELECT devolucion_id, producto_id, SUM(cantidad) AS todas,"
                + " SUM(CASE WHEN estado_producto <> 'VENDIBLE' THEN cantidad ELSE 0 END) AS malas"
                + " FROM devolucion_sucursal_detalle GROUP BY devolucion_id, producto_id) x"
                + " ON x.devolucion_id = v.id AND x.producto_id = mi.producto_id " + MARGEN + """
                 mi.lote_id
                WHERE mi.tipo = 'DEVOLUCION_SUCURSAL_SALIDA' AND v.nota_credito_centavos = 0
                  AND v.sucursal_id = ? AND v.fecha >= ? AND v.fecha < ?""", sucursalId, d, h);
        return vendido - devuelto + merma + ajustes + faltante + camino - aceptado + noAceptado;
    }

    /** Lo que el almacén ganó en la mercancía que la tienda recibió en el periodo, aunque todavía no la venda. */
    public long gananciaEnLoRecibido(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo)
            throws SQLException {
        return suma(c, "SELECT CAST(ROUND(COALESCE(SUM(x.cantidad_recibida * g.margen), 0)) AS INTEGER)"
                + " FROM recepcion_surtido_detalle x JOIN recepciones_surtido r ON r.id = x.recepcion_id " + MARGEN + """
                 x.lote_id
                WHERE r.sucursal_id = ? AND r.fecha >= ? AND r.fecha < ?""", sucursalId, Tiempo.formatear(desde),
                Tiempo.formatear(hastaExclusivo));
    }

    public record ValorInventario(long inicial, long fin) {
    }

    /**
     * Valor del inventario de la sucursal al costo, justo antes de empezar el periodo y al terminarlo: la existencia de
     * cada lote (entradas − salidas registradas en movimientos_inventario) valuada a su propio
     * costo unitario (PEPS), sumada en todos sus lotes. Los dos salen de una sola pasada por los movimientos.
     */
    public ValorInventario valorInventario(Connection c, String sucursalId, Instant inicio, Instant fin) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(ROUND(SUM(s.habia * l.costo_exacto)), 0), COALESCE(ROUND(SUM(s.queda * l.costo_exacto)), 0)
                FROM (SELECT lote_id, SUM(CASE WHEN fecha < ?1 THEN cantidad ELSE 0 END) AS habia,
                             SUM(cantidad) AS queda
                      FROM movimientos_inventario WHERE sucursal_id = ?3 AND fecha < ?2 GROUP BY lote_id) s
                JOIN v_lotes l ON l.id = s.lote_id""")) {
            ps.setString(1, Tiempo.formatear(inicio));
            ps.setString(2, Tiempo.formatear(fin));
            ps.setString(3, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ValorInventario(rs.getLong(1), rs.getLong(2));
            }
        }
    }

    /** Fecha y total de cada venta completada del periodo: tickets, horas de venta y clientes por día salen de aquí. */
    public List<VentaFila> ventasDelPeriodo(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT fecha, total_centavos FROM v_ventas
                WHERE sucursal_id = ? AND estado = 'COMPLETADA' AND fecha >= ? AND fecha < ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                List<VentaFila> filas = new ArrayList<>();
                while (rs.next()) {
                    filas.add(new VentaFila(Tiempo.leer(rs.getString(1)), rs.getLong(2)));
                }
                return filas;
            }
        }
    }

    /** Líneas de venta_detalle del periodo (artículos por ticket y valor promedio del artículo). */
    public int lineasVendidas(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COUNT(*) FROM v_venta_detalle d
                WHERE d.sucursal_id = ? AND d.estado = 'COMPLETADA' AND d.fecha >= ? AND d.fecha < ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /** Empleados activos asignados a la sucursal, para clientes por empleado diario. */
    public int empleadosActivos(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM usuarios WHERE sucursal_id = ? AND activo = 1 AND eliminado_en IS NULL")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /**
     * Kilos vendidos del periodo, en gramos: unidades base vendidas × gramaje completo,
     * igual que {@code ComisionService} para las comisiones por gramaje. Lo que el cliente devolvió no cuenta.
     */
    public BigDecimal kilosVendidosGramos(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(SUM((COALESCE(d.cantidad_base, d.cantidad)
                                 - COALESCE((SELECT SUM(y.cantidad_base) FROM devolucion_venta_detalle y
                                             WHERE y.venta_detalle_id = d.id), 0))
                                 * """ + VentaRepository.GRAMOS_VENDIDOS + """
                                 ), 0)
                FROM v_venta_detalle d
                JOIN productos p ON p.id = d.producto_id
                WHERE d.sucursal_id = ? AND d.estado = 'COMPLETADA' AND d.fecha >= ? AND d.fecha < ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return BigDecimal.valueOf(rs.getDouble(1));
            }
        }
    }

    /** Kilos vendidos del periodo (gramaje neto), agrupados por marca ("Sin marca" si el producto no tiene). */
    public List<MarcaKilos> kilosPorMarca(Connection c, String sucursalId, Instant desde, Instant hastaExclusivo)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(p.marca, 'Sin marca') AS marca,
                       SUM((COALESCE(d.cantidad_base, d.cantidad)
                                 - COALESCE((SELECT SUM(y.cantidad_base) FROM devolucion_venta_detalle y
                                             WHERE y.venta_detalle_id = d.id), 0)) * """ + VentaRepository.GRAMOS_VENDIDOS + """
                           )
                           AS gramos
                FROM v_venta_detalle d
                JOIN productos p ON p.id = d.producto_id
                WHERE d.sucursal_id = ? AND d.estado = 'COMPLETADA' AND d.fecha >= ? AND d.fecha < ?
                GROUP BY COALESCE(p.marca, 'Sin marca')
                ORDER BY gramos DESC""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(desde));
            ps.setString(3, Tiempo.formatear(hastaExclusivo));
            try (ResultSet rs = ps.executeQuery()) {
                List<MarcaKilos> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(new MarcaKilos(rs.getString(1), BigDecimal.valueOf(rs.getDouble(2))));
                }
                return lista;
            }
        }
    }

    public Optional<MetaFila> meta(Connection c, String sucursalId, int anio, int mes) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT meta_centavos, meta_kilos, meta_articulos_ticket, meta_utilidad_pct
                FROM metas_sucursal WHERE sucursal_id = ? AND anio = ? AND mes = ?""")) {
            ps.setString(1, sucursalId);
            ps.setInt(2, anio);
            ps.setInt(3, mes);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                long venta = rs.getLong(1);
                BigDecimal kilos = decimalONulo(rs, 2);
                BigDecimal articulos = decimalONulo(rs, 3);
                double utilidadValor = rs.getDouble(4);
                Double utilidad = rs.wasNull() ? null : utilidadValor;
                return Optional.of(new MetaFila(venta, kilos, articulos, utilidad));
            }
        }
    }

    public void guardarMeta(Connection c, String sucursalId, int anio, int mes, long metaCentavos,
                             BigDecimal kilosGramos, BigDecimal articulosTicket, Double utilidadPct) throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO metas_sucursal (id, sucursal_id, anio, mes, meta_centavos, meta_kilos,
                                            meta_articulos_ticket, meta_utilidad_pct, creado_en, actualizado_en)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (sucursal_id, anio, mes) DO UPDATE SET
                    meta_centavos = excluded.meta_centavos, meta_kilos = excluded.meta_kilos,
                    meta_articulos_ticket = excluded.meta_articulos_ticket,
                    meta_utilidad_pct = excluded.meta_utilidad_pct, actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, Ids.nuevo());
            ps.setString(2, sucursalId);
            ps.setInt(3, anio);
            ps.setInt(4, mes);
            ps.setLong(5, metaCentavos);
            if (kilosGramos == null) {
                ps.setNull(6, Types.REAL);
            } else {
                ps.setBigDecimal(6, kilosGramos);
            }
            if (articulosTicket == null) {
                ps.setNull(7, Types.REAL);
            } else {
                ps.setBigDecimal(7, articulosTicket);
            }
            if (utilidadPct == null) {
                ps.setNull(8, Types.REAL);
            } else {
                ps.setDouble(8, utilidadPct);
            }
            ps.setString(9, ahora);
            ps.setString(10, ahora);
            ps.executeUpdate();
        }
    }

    /** Ponderación de cada KPI del tablero, con los valores por defecto cargados en V12. */
    public Ponderaciones ponderaciones(Connection c) throws SQLException {
        return new Ponderaciones(
                ponderacion(c, "kpi.ponderacion.venta", 30),
                ponderacion(c, "kpi.ponderacion.kilos", 34),
                ponderacion(c, "kpi.ponderacion.articulos_ticket", 20),
                ponderacion(c, "kpi.ponderacion.utilidad", 16));
    }

    private static int ponderacion(Connection c, String clave, int defecto) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT valor FROM configuracion_general WHERE clave = ?")) {
            ps.setString(1, clave);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Integer.parseInt(rs.getString(1)) : defecto;
            }
        }
    }

    /** Número con hasta 3 decimales; nulo si la columna no se capturó. */
    private static BigDecimal decimalONulo(ResultSet rs, int columna) throws SQLException {
        double valor = rs.getDouble(columna);
        return rs.wasNull() ? null : BigDecimal.valueOf(valor);
    }
}
