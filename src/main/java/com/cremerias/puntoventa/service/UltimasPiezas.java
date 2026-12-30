package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * De qué productos queda tan poco que otra caja de la misma tienda pudo vender lo mismo: esos se revisan con la nube
 * antes de cobrar (ver {@link com.cremerias.puntoventa.sync.MercanciaApartada}). Una tienda con una sola caja nunca
 * tiene que revisar nada.
 */
public class UltimasPiezas {

    /** Si después de vender queda menos que esto, se revisa. */
    private static final BigDecimal POCAS_PIEZAS = new BigDecimal("5");
    private static final BigDecimal POCOS_KILOS = new BigDecimal("2");
    /** Una caja que no se abre en estos días ya no se usa. */
    private static final Duration EN_USO = Duration.ofDays(7);

    /**
     * @param pide     cuánto lleva la venta, con su merma, en unidad base
     * @param hay      lo que esta caja ve
     * @param porSubir lo que esta caja movió y la nube todavía no sabe (negativo si salió)
     */
    public record Escaso(String productoId, String nombre, Unidad unidadBase, BigDecimal pide, BigDecimal hay,
                         BigDecimal porSubir) {
    }

    private final Database database;
    private final String dispositivoId;
    private final LoteRepository lotes = new LoteRepository();

    public UltimasPiezas(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Vacío si no hay nada que revisar. */
    public List<Escaso> revisar(List<VentaService.Renglon> renglones, String sucursalId) {
        return database.con(c -> {
            int otras = otrasCajas(c, sucursalId);
            if (otras == 0) {
                return List.of();
            }
            Map<String, BigDecimal> pedido = new LinkedHashMap<>();
            Map<String, Producto> productos = new LinkedHashMap<>();
            for (VentaService.Renglon r : renglones) {
                Producto p = r.producto();
                pedido.merge(p.productoId(), p.base(r.cantidad()).add(p.mermaBase(r.cantidad())), BigDecimal::add);
                productos.putIfAbsent(p.productoId(), p);
            }
            List<Escaso> escasos = new ArrayList<>();
            for (Map.Entry<String, BigDecimal> e : pedido.entrySet()) {
                Producto p = productos.get(e.getKey());
                BigDecimal hay = lotes.paraVender(c, e.getKey(), sucursalId).stream()
                        .map(LoteRepository.Lote::existencia).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal porSubir = porSubir(c, e.getKey(), sucursalId);
                BigDecimal poco = p.unidadBase() == Unidad.KG ? POCOS_KILOS : POCAS_PIEZAS;
                // Sin internet, cada caja puede vender su parte de lo que había sin preguntar: así entre todas no
                // pasan de lo que hay aunque ninguna sepa de las otras.
                BigDecimal vendidoSinAvisar = porSubir.negate().max(BigDecimal.ZERO);
                boolean pasaDeSuParte = vendidoSinAvisar.add(e.getValue()).multiply(BigDecimal.valueOf(otras + 1L))
                        .compareTo(hay.add(vendidoSinAvisar)) > 0;
                if (pasaDeSuParte || hay.subtract(e.getValue()).compareTo(poco) < 0) {
                    escasos.add(new Escaso(e.getKey(), p.nombre(), p.unidadBase(), e.getValue(), hay, porSubir));
                }
            }
            return escasos;
        });
    }

    private int otrasCajas(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COUNT(DISTINCT t.dispositivo_id) FROM turnos_caja t
                WHERE t.sucursal_id = ? AND t.dispositivo_id <> ? AND (t.estado = 'ABIERTO' OR t.abierto_en >= ?)""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, dispositivoId);
            ps.setString(3, Tiempo.formatear(Instant.now().minus(EN_USO)));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static BigDecimal porSubir(Connection c, String productoId, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(SUM(m.milesimas), 0) FROM sync_outbox o
                JOIN movimientos_inventario m ON m.id = o.registro_id
                WHERE o.tabla = 'movimientos_inventario' AND (o.enviado_en IS NULL OR o.enviado_en = ?)
                  AND m.producto_id = ? AND m.sucursal_id = ?""")) {
            ps.setString(1, com.cremerias.puntoventa.repository.SyncOutboxRepository.ENVIANDO);
            ps.setString(2, productoId);
            ps.setString(3, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return BigDecimal.valueOf(rs.getLong(1), 3);
            }
        }
    }
}
