package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.repository.SuspensionRepository;
import com.cremerias.puntoventa.service.ReabastecimientoAutomatico;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Qué productos vende cada sucursal y con qué mínimo y máximo (lo define el administrador).
 *
 * <p>Un producto es de una sucursal cuando ya se le surtió ahí (tiene lote) o cuando se le asignó
 * (tiene su renglón de mínimo y máximo, aunque los dos estén en 0). No todas venden lo mismo.
 */
public class LimitesService {

    public record Fila(ProductoCatalogo producto, BigDecimal existencia, BigDecimal minimo, BigDecimal maximo) {
        public boolean enMinimo() {
            return maximo.signum() > 0 && existencia.compareTo(minimo) <= 0;
        }
    }

    public record Cambio(ProductoCatalogo producto, BigDecimal minimo, BigDecimal maximo) {
    }

    /** Resultado de guardar: folio y cuántas órdenes se generaron de inmediato. */
    public record Guardado(String folio, int ordenesGeneradas) {
    }

    /** Producto del catálogo que la sucursal todavía no tiene, con lo que hay de él en el almacén. */
    public record PorAsignar(ProductoCatalogo producto, BigDecimal enAlmacen) {
    }

    /** Un producto visto desde cada sucursal: si ya es suyo, cuánto tiene y con qué mínimo y máximo. */
    public record EnSucursal(Sucursal sucursal, boolean asignado, BigDecimal existencia, BigDecimal minimo,
                             BigDecimal maximo, boolean suspendido) {

        /** Es suyo y no lo ha dejado de vender. */
        public boolean loVende() {
            return asignado && !suspendido;
        }
    }

    /** Mínimo y máximo de un producto en una de sus sucursales. */
    public record CambioSucursal(Sucursal sucursal, BigDecimal minimo, BigDecimal maximo) {
    }

    private final Database database;
    private final String dispositivoId;
    private final ProductoRepository productos = new ProductoRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final SuspensionRepository suspensiones = new SuspensionRepository();
    private final ReabastecimientoAutomatico reabastecimiento = new ReabastecimientoAutomatico();

    public LimitesService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    public List<Fila> listar(String sucursalId) {
        return database.con(c -> {
            Set<String> asignados = asignados(c, sucursalId);
            asignados.removeAll(suspensiones.deSucursal(c, sucursalId));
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
            Map<String, BigDecimal> existencias = existencias(c, sucursalId);
            List<Fila> filas = new ArrayList<>();
            for (ProductoCatalogo p : productos.listar(c)) {
                if (!p.activo() || !asignados.contains(p.id())) {
                    continue;
                }
                BigDecimal[] l = limites.getOrDefault(p.id(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                filas.add(new Fila(p, existencias.getOrDefault(p.id(), BigDecimal.ZERO), l[0], l[1]));
            }
            return filas;
        });
    }

    /** Productos activos que la sucursal no vende (nunca los tuvo o los dejó de vender), para elegir cuáles va a vender. */
    public List<PorAsignar> porAsignar(String sucursalId) {
        return database.con(c -> {
            Set<String> asignados = asignados(c, sucursalId);
            asignados.removeAll(suspensiones.deSucursal(c, sucursalId));
            Map<String, BigDecimal> enAlmacen = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT e.producto_id, e.existencia FROM v_existencias e
                    JOIN sucursales s ON s.id = e.sucursal_id WHERE s.es_almacen = 1""");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    enAlmacen.merge(rs.getString(1), decimal(rs.getDouble(2)), BigDecimal::add);
                }
            }
            List<PorAsignar> lista = new ArrayList<>();
            for (ProductoCatalogo p : productos.listar(c)) {
                if (p.activo() && !asignados.contains(p.id())) {
                    lista.add(new PorAsignar(p, enAlmacen.getOrDefault(p.id(), BigDecimal.ZERO)));
                }
            }
            return lista;
        });
    }

    /** El mismo producto en cada sucursal activa: las que ya lo venden y las que todavía no. */
    public List<EnSucursal> enSucursales(String productoId) {
        return database.con(c -> {
            Set<String> suspendidas = suspensiones.deProducto(c, productoId);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT s.id, s.codigo, s.nombre, s.direccion, s.telefono, s.activo, s.es_almacen,
                           l.id IS NOT NULL OR EXISTS (SELECT 1 FROM lotes x
                                                       WHERE x.sucursal_id = s.id AND x.producto_id = ?) AS asignado,
                           COALESCE((SELECT SUM(e.existencia) FROM v_existencias e
                                     WHERE e.sucursal_id = s.id AND e.producto_id = ?), 0) AS existencia,
                           COALESCE(l.minimo, 0) AS minimo, COALESCE(l.maximo, 0) AS maximo
                    FROM sucursales s
                    LEFT JOIN limites_sucursal l ON l.sucursal_id = s.id AND l.producto_id = ?
                    WHERE s.eliminado_en IS NULL AND s.es_almacen = 0 AND s.activo = 1
                    ORDER BY s.nombre COLLATE NOCASE""")) {
                ps.setString(1, productoId);
                ps.setString(2, productoId);
                ps.setString(3, productoId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<EnSucursal> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new EnSucursal(new Sucursal(rs.getString(1), rs.getString(2), rs.getString(3),
                                rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getBoolean(7)),
                                rs.getBoolean(8), decimal(rs.getDouble(9)), decimal(rs.getDouble(10)),
                                decimal(rs.getDouble(11)), suspendidas.contains(rs.getString(1))));
                    }
                    return lista;
                }
            }
        });
    }

    /** Productos activos que no vende ninguna sucursal: falta decir dónde. Vacío si aún no hay sucursales. */
    public Set<String> sinSucursal() {
        return database.con(c -> {
            Set<String> ids = new HashSet<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    WITH abiertas AS (SELECT id FROM sucursales
                                      WHERE es_almacen = 0 AND activo = 1 AND eliminado_en IS NULL)
                    SELECT p.id FROM productos p
                    WHERE p.activo = 1 AND p.eliminado_en IS NULL AND EXISTS (SELECT 1 FROM abiertas)
                      AND NOT EXISTS (SELECT 1 FROM limites_sucursal x
                                      WHERE x.producto_id = p.id AND x.sucursal_id IN (SELECT id FROM abiertas))
                      AND NOT EXISTS (SELECT 1 FROM lotes l
                                      WHERE l.producto_id = p.id AND l.sucursal_id IN (SELECT id FROM abiertas))""");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            }
            return ids;
        });
    }

    public Guardado guardar(Sucursal sucursal, List<Cambio> cambios, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cambiar mínimos y máximos");
        if (cambios.isEmpty()) {
            throw new IllegalArgumentException("No hay cambios que guardar.");
        }
        cambios.forEach(c -> validar(c.producto().nombre(), c.minimo(), c.maximo()));
        return database.enTransaccion(c -> {
            for (Cambio cambio : cambios) {
                escribir(c, sucursal.id(), cambio.producto().id(), cambio.minimo(), cambio.maximo());
                dejarDePedir(c, sucursal.id(), cambio.producto().id(), cambio.maximo(), quien);
            }
            String folio = bitacora.registrar(c, AccionBitacora.LIMITES_ACTUALIZADOS, quien, dispositivoId,
                    "limites_sucursal", sucursal.id(), sucursal.nombre() + ": "
                            + (cambios.size() == 1 ? "se cambió 1 producto" : "se cambiaron " + cambios.size() + " productos"));
            int ordenes = reabastecimiento.revisarSucursal(c, sucursal.id(), quien, dispositivoId);
            return new Guardado(folio, ordenes);
        });
    }

    /**
     * Asigna productos a la sucursal con su mínimo y máximo (los dos en 0 = sin control: se vende, pero
     * no se pide solo). Los que ya eran suyos conservan lo que tenían: asignar nunca pisa un ajuste.
     */
    public Guardado asignar(Sucursal sucursal, List<Cambio> nuevos, Usuario quien) {
        Permisos.exigirAdministrador(quien, "asignar productos a una sucursal");
        if (nuevos.isEmpty()) {
            throw new IllegalArgumentException("Marca al menos un producto.");
        }
        if (sucursal.esAlmacen()) {
            throw new IllegalArgumentException("Los productos se asignan a las sucursales, no al almacén.");
        }
        nuevos.forEach(c -> validar(c.producto().nombre(), c.minimo(), c.maximo()));
        return database.enTransaccion(c -> {
            Set<String> yaEran = asignados(c, sucursal.id());
            Set<String> suspendidos = suspensiones.deSucursal(c, sucursal.id());
            int asignados = 0;
            for (Cambio nuevo : nuevos) {
                boolean vuelve = suspendidos.remove(nuevo.producto().id());
                if (vuelve) {
                    suspensiones.reanudar(c, sucursal.id(), nuevo.producto().id(), quien.id());
                }
                if (yaEran.add(nuevo.producto().id()) || vuelve) {
                    escribir(c, sucursal.id(), nuevo.producto().id(), nuevo.minimo(), nuevo.maximo());
                    asignados++;
                }
            }
            if (asignados == 0) {
                throw new IllegalArgumentException("Esos productos ya estaban asignados a " + sucursal.nombre() + ".");
            }
            String folio = bitacora.registrar(c, AccionBitacora.LIMITES_ACTUALIZADOS, quien, dispositivoId,
                    "limites_sucursal", sucursal.id(), sucursal.nombre() + ": "
                            + (asignados == 1 ? "se asignó 1 producto" : "se asignaron " + asignados + " productos"));
            return new Guardado(folio, reabastecimiento.revisarSucursal(c, sucursal.id(), quien, dispositivoId));
        });
    }

    /** Dónde se vende un producto: lo asigna (o cambia su mínimo y máximo) en varias sucursales a la vez. */
    public Guardado guardarEnSucursales(ProductoCatalogo producto, List<CambioSucursal> cambios, Usuario quien) {
        return guardarEnSucursales(producto, cambios, List.of(), quien);
    }

    /**
     * @param dejan tiendas que ya no lo van a vender. Lo que les queda sigue en su inventario y conservan su mínimo y su
     *              máximo, por si después lo vuelven a vender
     */
    public Guardado guardarEnSucursales(ProductoCatalogo producto, List<CambioSucursal> cambios, List<Sucursal> dejan,
                                        Usuario quien) {
        Permisos.exigirAdministrador(quien, "asignar productos a una sucursal");
        if (cambios.isEmpty() && dejan.isEmpty()) {
            throw new IllegalArgumentException("Marca al menos una sucursal.");
        }
        for (CambioSucursal cambio : cambios) {
            if (cambio.sucursal().esAlmacen()) {
                throw new IllegalArgumentException("Los productos se asignan a las sucursales, no al almacén.");
            }
            validar(cambio.sucursal().nombre(), cambio.minimo(), cambio.maximo());
        }
        return database.enTransaccion(c -> {
            int ordenes = 0;
            List<String> nombres = new ArrayList<>();
            for (CambioSucursal cambio : cambios) {
                suspensiones.reanudar(c, cambio.sucursal().id(), producto.id(), quien.id());
                escribir(c, cambio.sucursal().id(), producto.id(), cambio.minimo(), cambio.maximo());
                dejarDePedir(c, cambio.sucursal().id(), producto.id(), cambio.maximo(), quien);
                nombres.add(cambio.sucursal().nombre());
                if (reabastecimiento.revisar(c, cambio.sucursal().id(), producto.id(), quien, dispositivoId) != null) {
                    ordenes++;
                }
            }
            for (Sucursal s : dejan) {
                suspensiones.suspender(c, s.id(), producto.id(), quien.id());
                new com.cremerias.puntoventa.repository.OrdenRepository().cerrarDe(c, s.id(), producto.id(), quien.id(),
                        "La tienda dejó de venderlo");
            }
            String cambiados = nombres.isEmpty() ? "" : " en " + String.join(", ", nombres);
            String dejados = dejan.isEmpty() ? "" : (nombres.isEmpty() ? "" : " ·") + " ya no se vende en "
                    + String.join(", ", dejan.stream().map(Sucursal::nombre).toList());
            String folio = bitacora.registrar(c, AccionBitacora.LIMITES_ACTUALIZADOS, quien, dispositivoId,
                    "limites_sucursal", producto.id(), producto.nombre() + cambiados + dejados);
            return new Guardado(folio, ordenes);
        });
    }

    /** Sin máximo ya no se pide solo: el pedido que estaba esperando también se quita. */
    private static void dejarDePedir(Connection c, String sucursalId, String productoId, BigDecimal maximo, Usuario quien)
            throws SQLException {
        if (maximo.signum() == 0) {
            new com.cremerias.puntoventa.repository.OrdenRepository().cerrarDe(c, sucursalId, productoId, quien.id(),
                    "Se le quitó el mínimo y el máximo");
        }
    }

    private static void validar(String nombre, BigDecimal minimo, BigDecimal maximo) {
        if (minimo.signum() < 0 || maximo.signum() < 0) {
            throw new IllegalArgumentException(nombre + ": no se permiten valores negativos.");
        }
        if (maximo.compareTo(minimo) < 0) {
            throw new IllegalArgumentException(nombre + ": el máximo debe ser mayor o igual al mínimo.");
        }
    }

    private static void escribir(Connection c, String sucursalId, String productoId, BigDecimal minimo,
                                 BigDecimal maximo) throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO limites_sucursal (id, sucursal_id, producto_id, minimo, maximo, creado_en, actualizado_en)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (sucursal_id, producto_id) DO UPDATE SET
                    minimo = excluded.minimo, maximo = excluded.maximo, actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, Ids.nuevo());
            ps.setString(2, sucursalId);
            ps.setString(3, productoId);
            ps.setBigDecimal(4, minimo);
            ps.setBigDecimal(5, maximo);
            ps.setString(6, ahora);
            ps.setString(7, ahora);
            ps.executeUpdate();
        }
    }

    /** Productos de la sucursal: los que ya se le surtieron o se le asignaron. */
    private static Set<String> asignados(Connection c, String sucursalId) throws SQLException {
        Set<String> asignados = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT producto_id FROM lotes WHERE sucursal_id = ?
                UNION
                SELECT producto_id FROM limites_sucursal WHERE sucursal_id = ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    asignados.add(rs.getString(1));
                }
            }
        }
        return asignados;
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
