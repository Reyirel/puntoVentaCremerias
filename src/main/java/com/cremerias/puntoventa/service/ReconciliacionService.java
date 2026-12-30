package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Ids;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reconciliación de existencias entre cajas. Sin conexión cada caja impide vender más de lo que ella
 * ve, pero dos cajas pueden vender las mismas últimas piezas; al sincronizar se suman los dos
 * movimientos y la existencia puede quedar negativa. No se corrige sola (no se sabe cuál venta "sobra"):
 * se avisa al administrador para que cuente y ajuste.
 *
 * <p>Si el total del producto alcanza pero un lote quedó negativo (dos cajas tomaron el mismo lote), se
 * <b>reacomoda solo</b>: el faltante del lote pasa al lote más antiguo que sí tiene, sin cambiar la
 * existencia total del producto. Lo que viene en camino no cuenta: nadie pudo venderlo. Y si solo alcanza con
 * mercancía caducada, tampoco se acomoda solo: hay que contar.
 */
public class ReconciliacionService {

    public record Negativo(String sucursalId, String sucursal, String productoId, String producto, Unidad unidad,
                           BigDecimal existencia, int lotesNegativos) {

        /** El producto alcanza en total; solo hay lotes en negativo. */
        public boolean soloLotes() {
            return existencia.signum() >= 0;
        }
    }

    private final Database database;
    private final String dispositivoId;
    private final LoteRepository lotes = new LoteRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public ReconciliacionService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /**
     * Lo que de verdad hay que contar. Antes acomoda lo que se puede acomodar solo, para no pedirle a nadie un
     * paso que el sistema ya sabe hacer.
     */
    public List<Negativo> porContar(Usuario quien) {
        List<Negativo> todos = negativos(quien);
        boolean cambio = false;
        for (Negativo n : todos) {
            cambio |= n.soloLotes() && reacomodar(n.sucursalId(), n.productoId(), quien, false) != null;
        }
        return cambio ? negativos(quien) : todos;
    }

    /** Productos con existencia negativa o con algún lote negativo, por ubicación. No cuenta lo que viene en camino. */
    public List<Negativo> negativos(Usuario quien) {
        Permisos.exigirAdministrador(quien, "revisar existencias negativas");
        return database.con(c -> {
            // Si a un producto le falta, alguna de sus entradas está en negativo: solo se revisan esos. Juntar todas las
            // entradas de todas las tiendas tardaba segundos cada vez que se abría Inicio.
            try (PreparedStatement ps = c.prepareStatement("""
                    WITH q AS MATERIALIZED (
                        SELECT DISTINCT x.sucursal_id, x.producto_id
                        FROM v_existencias_lote e JOIN lotes x ON x.id = e.lote_id WHERE e.existencia < 0)
                    SELECT l.sucursal_id, s.nombre, l.producto_id, p.nombre, p.unidad,
                           ROUND(SUM(l.hay), 3) AS existencia,
                           SUM(CASE WHEN l.hay < 0 THEN 1 ELSE 0 END) AS negativos
                    FROM (SELECT x.*, COALESCE((SELECT SUM(CAST(ROUND(m.cantidad * 1000) AS INTEGER)) / 1000.0
                                                FROM movimientos_inventario m WHERE m.lote_id = x.id), 0) AS hay
                          FROM q CROSS JOIN lotes x ON x.producto_id = q.producto_id AND x.sucursal_id = q.sucursal_id) l
                    JOIN sucursales s ON s.id = l.sucursal_id
                    JOIN productos p ON p.id = l.producto_id
                    WHERE NOT %s
                    GROUP BY l.sucursal_id, l.producto_id
                    HAVING existencia < 0 OR negativos > 0
                    ORDER BY s.nombre, p.nombre""".formatted(LoteRepository.EN_CAMINO));
                 ResultSet rs = ps.executeQuery()) {
                List<Negativo> lista = new ArrayList<>();
                while (rs.next()) {
                    Unidad unidad = Unidad.valueOf(rs.getString(5));
                    lista.add(new Negativo(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), unidad,
                            BigDecimal.valueOf(rs.getDouble(6)).setScale(3, RoundingMode.HALF_UP), rs.getInt(7)));
                }
                return lista;
            }
        });
    }

    /**
     * Pasa el faltante de los lotes negativos a los lotes más antiguos con existencia (movimientos de
     * ajuste que suman cero). Devuelve el folio, o {@code null} si no había nada que reacomodar.
     */
    public String reacomodarLotes(String sucursalId, String productoId, Usuario quien) {
        return reacomodar(sucursalId, productoId, quien, true);
    }

    /** @param conCaducado si no alcanza con lo vigente, también toma de lo caducado (ya se contó); si no, no hace nada. */
    private String reacomodar(String sucursalId, String productoId, Usuario quien, boolean conCaducado) {
        Permisos.exigirAdministrador(quien, "reacomodar lotes");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            List<LoteRepository.Lote> suyos = lotes.enPiso(c, productoId, sucursalId);
            BigDecimal faltante = suyos.stream().map(LoteRepository.Lote::existencia).filter(e -> e.signum() < 0)
                    .reduce(BigDecimal.ZERO, BigDecimal::add).negate();
            if (faltante.signum() <= 0) {
                return null;
            }
            // Primero lo vigente: lo caducado no se vende en la caja.
            List<LoteRepository.Lote> dan = new ArrayList<>(lotes.paraVender(c, productoId, sucursalId).stream()
                    .filter(l -> l.existencia().signum() > 0).toList());
            if (LoteRepository.sumar(dan).compareTo(faltante) < 0 && !conCaducado) {
                return null;
            }
            java.util.Set<String> vigentes = dan.stream().map(LoteRepository.Lote::id)
                    .collect(java.util.stream.Collectors.toSet());
            suyos.stream().filter(l -> l.existencia().signum() > 0 && !vigentes.contains(l.id())).forEach(dan::add);
            if (LoteRepository.sumar(dan).compareTo(faltante) < 0) {
                throw new IllegalStateException("Se vendió más de lo que había. Cuenta el producto y registra el ajuste.");
            }
            String referencia = Ids.nuevo();
            for (LoteRepository.Lote lote : suyos) {
                if (lote.existencia().signum() < 0) {
                    inventario.registrar(c, productoId, sucursalId, lote.id(), "AJUSTE", lote.existencia().negate(),
                            referencia, quien.id(), "Reacomodo de lotes (ventas sin conexión)");
                }
            }
            BigDecimal restante = faltante;
            for (LoteRepository.Lote lote : dan) {
                if (restante.signum() <= 0) {
                    break;
                }
                BigDecimal toma = lote.existencia().min(restante);
                inventario.registrar(c, productoId, sucursalId, lote.id(), "AJUSTE", toma.negate(), referencia, quien.id(),
                        "Reacomodo de lotes (ventas sin conexión)");
                restante = restante.subtract(toma);
            }
            String nombre = nombre(c, productoId);
            Unidad unidad = unidad(c, productoId);
            return bitacora.registrar(c, AccionBitacora.AJUSTE_INVENTARIO, quien, dispositivoId, "lotes", referencia,
                    nombre + ": se acomodaron " + Cantidades.formatear(unidad, faltante)
                            + " que se habían vendido de una entrada ya vacía. Lo que hay no cambia.");
        });
    }

    private static String nombre(Connection c, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT nombre FROM productos WHERE id = ?")) {
            ps.setString(1, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : productoId;
            }
        }
    }

    private static Unidad unidad(Connection c, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT unidad FROM productos WHERE id = ?")) {
            ps.setString(1, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Unidad.valueOf(rs.getString(1)) : Unidad.PZA;
            }
        }
    }
}
