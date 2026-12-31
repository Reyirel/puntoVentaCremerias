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
            // De todos a la vez: sin internet lo pendiente crece, y leerlo por cada producto hacía esperar al cobrar.
            Map<String, BigDecimal> sinSubir = porSubir(c, pedido.keySet(), sucursalId);
            List<Escaso> escasos = new ArrayList<>();
            for (Map.Entry<String, BigDecimal> e : pedido.entrySet()) {
                Producto p = productos.get(e.getKey());
                BigDecimal hay = lotes.paraVender(c, e.getKey(), sucursalId).stream()
                        .map(LoteRepository.Lote::existencia).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal porSubir = sinSubir.getOrDefault(e.getKey(), BigDecimal.ZERO.setScale(3));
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

    /** La tienda usa más de una caja: lo que se hace aquí también se podría estar haciendo en la otra. */
    public boolean hayOtrasCajas(String sucursalId) {
        return database.con(c -> otrasCajas(c, sucursalId)) > 0;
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

    private static Map<String, BigDecimal> porSubir(Connection c, java.util.Set<String> productoIds, String sucursalId)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT m.producto_id, SUM(m.milesimas) FROM sync_outbox o
                JOIN movimientos_inventario m ON m.id = o.registro_id
                WHERE o.tabla = 'movimientos_inventario' AND (o.enviado_en IS NULL OR o.enviado_en = ?)
                  AND m.sucursal_id = ? AND m.producto_id IN (""" + String.join(",",
                java.util.Collections.nCopies(productoIds.size(), "?")) + ") GROUP BY m.producto_id")) {
            ps.setString(1, com.cremerias.puntoventa.repository.SyncOutboxRepository.ENVIANDO);
            ps.setString(2, sucursalId);
            int n = 3;
            for (String id : productoIds) {
                ps.setString(n++, id);
            }
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, BigDecimal> suma = new java.util.HashMap<>();
                while (rs.next()) {
                    suma.put(rs.getString(1), BigDecimal.valueOf(rs.getLong(2), 3));
                }
                return suma;
            }
        }
    }
}
