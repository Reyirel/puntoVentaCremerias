package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.util.Tiempo;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Lo que les falta a los productos para que el día a día funcione, y cómo completarlo uno tras otro.
 *
 * <p>Un producto por pieza sin código de barras no se puede escanear en la caja ni en el surtido; uno sin
 * categoría no aparece en su botón; uno sin costo no dice cuánto se gana. Aquí se cuentan para «Por hacer»
 * y se completan en la lista misma (escribes, Enter y pasa al siguiente), sin abrir el producto completo.
 * Cada cambio toca solo ese dato y queda en el historial.
 */
public class CompletarDatosService {

    /** Un producto al que le falta algo; {@code presentacionId} es donde va el código de barras. */
    public record Pendiente(String productoId, String presentacionId, String nombre, String presentacion) {
    }

    private static final String ACTIVO = "p.activo = 1 AND p.eliminado_en IS NULL";

    private static final String SIN_CODIGO = """
            FROM productos p
            WHERE %s AND p.unidad = 'PZA'
              AND (p.codigo_barras IS NULL OR TRIM(p.codigo_barras) = '')
              AND NOT EXISTS (SELECT 1 FROM presentaciones x
                              WHERE x.producto_id = p.id AND x.eliminado_en IS NULL
                                AND x.codigo_barras IS NOT NULL AND TRIM(x.codigo_barras) <> '')
            """.formatted(ACTIVO);

    private static final String SIN_CATEGORIA = "FROM productos p WHERE " + ACTIVO + " AND p.categoria_id IS NULL";

    private static final String SIN_COSTO = """
            FROM productos p
            WHERE %s AND p.costo_centavos = 0
              AND NOT EXISTS (SELECT 1 FROM lotes l WHERE l.producto_id = p.id AND l.costo_unitario_centavos > 0)
            """.formatted(ACTIVO);

    private final Database database;
    private final String dispositivoId;
    private final ProductoRepository productos = new ProductoRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public CompletarDatosService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    public int contarSinCodigo() {
        return contar(SIN_CODIGO);
    }

    public int contarSinCategoria() {
        return contar(SIN_CATEGORIA);
    }

    /** Productos que nunca se han comprado con costo: no se sabe cuánto se gana con ellos. */
    public int contarSinCosto() {
        return contar(SIN_COSTO);
    }

    /** Por pieza y sin ningún código de barras, con la presentación donde conviene ponerlo (la principal). */
    public List<Pendiente> sinCodigo() {
        return listar("""
                SELECT p.id,
                       (SELECT x.id FROM presentaciones x
                        WHERE x.producto_id = p.id AND x.eliminado_en IS NULL AND x.activo = 1
                        ORDER BY x.es_principal DESC, x.factor ASC LIMIT 1),
                       p.nombre,
                       (SELECT x.nombre FROM presentaciones x
                        WHERE x.producto_id = p.id AND x.eliminado_en IS NULL AND x.activo = 1
                        ORDER BY x.es_principal DESC, x.factor ASC LIMIT 1)
                """ + SIN_CODIGO + " ORDER BY p.nombre COLLATE NOCASE");
    }

    public List<Pendiente> sinCategoria() {
        return listar("SELECT p.id, NULL, p.nombre, NULL " + SIN_CATEGORIA + " ORDER BY p.nombre COLLATE NOCASE");
    }

    /** Pone el código de barras escaneado. Si ya lo tiene otro producto, lo dice y no guarda. */
    public void ponerCodigo(Pendiente p, String codigo, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar productos");
        String limpio = codigo == null ? "" : codigo.strip();
        if (limpio.isEmpty()) {
            throw new IllegalArgumentException("Escanea el código o escríbelo.");
        }
        if (p.presentacionId() == null) {
            throw new IllegalArgumentException(p.nombre() + " no tiene presentaciones: ábrelo en Productos.");
        }
        database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            var usado = productos.usoDeCodigo(c, limpio, p.presentacionId());
            if (usado.isEmpty()) {
                usado = productos.usoDeNumero(c, limpio, p.productoId());
            }
            if (usado.isPresent()) {
                throw new IllegalArgumentException("Ese código ya lo tiene " + usado.get() + ".");
            }
            actualizar(c, "UPDATE presentaciones SET codigo_barras = ?, actualizado_en = ? WHERE id = ?",
                    limpio, p.presentacionId());
            tocarProducto(c, p.productoId());
            return bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos",
                    p.productoId(), p.nombre() + " · código de barras " + limpio
                            + (p.presentacion() == null ? "" : " (" + p.presentacion() + ")"));
        });
    }

    /** Pone la categoría (si no existe, se crea con ese nombre). */
    public void ponerCategoria(Pendiente p, String categoria, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar productos");
        if (categoria == null || categoria.isBlank()) {
            throw new IllegalArgumentException("Elige la categoría.");
        }
        database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            String id = productos.categoria(c, categoria);
            actualizar(c, "UPDATE productos SET categoria_id = ?, actualizado_en = ? WHERE id = ?", id, p.productoId());
            return bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos",
                    p.productoId(), p.nombre() + " · categoría " + categoria.strip());
        });
    }

    private static void actualizar(Connection c, String sql, String valor, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, valor);
            ps.setString(2, Tiempo.ahora());
            ps.setString(3, id);
            ps.executeUpdate();
        }
    }

    /** El producto también cambia (la caja relee su catálogo por la fecha del producto). */
    private static void tocarProducto(Connection c, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE productos SET actualizado_en = ? WHERE id = ?")) {
            ps.setString(1, Tiempo.ahora());
            ps.setString(2, productoId);
            ps.executeUpdate();
        }
    }

    private int contar(String desde) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) " + desde);
                 ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        });
    }

    private List<Pendiente> listar(String sql) {
        return database.con(c -> {
            List<Pendiente> lista = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(new Pendiente(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
                }
            }
            return lista;
        });
    }
}
