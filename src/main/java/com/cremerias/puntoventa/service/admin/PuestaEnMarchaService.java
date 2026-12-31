package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.repository.LoteRepository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Qué falta para empezar a vender, en el orden en que conviene hacerlo: sucursales, personal,
 * productos, qué vende cada sucursal, compra, precios y primer surtido. Solo consulta; las pantallas
 * lo usan para decir qué sigue.
 *
 * <p>Las rutas no cuentan aquí: venden con la app del teléfono y tienen sus propios primeros pasos.
 */
public class PuestaEnMarchaService {

    /**
     * Lo que ya tiene una sucursal.
     *
     * @param empleados cuántos supervisores activos tiene: sin uno nadie recibe la mercancía ni autoriza en la caja
     * @param productos productos que se le asignaron o se le han surtido
     * @param surtida   ya se le mandó mercancía alguna vez
     * @param recibida  ya tiene en la tienda algo de lo que se le mandó: antes de recibirlo no puede vender
     */
    public record Avance(Sucursal sucursal, int empleados, int productos, boolean surtida, boolean recibida) {

        /** Ya tiene con quién vender y qué vender. */
        public boolean lista() {
            return empleados > 0 && productos > 0 && surtida && recibida;
        }
    }

    /**
     * @param productos hay productos en el catálogo
     * @param compra    ya entró mercancía al almacén
     * @param precios   ya se sabe a cómo vender: hay margen al público o ya se han puesto precios al surtir
     */
    public record Estado(List<Avance> sucursales, boolean productos, boolean compra, boolean precios) {

        public List<Sucursal> sinPersonal() {
            return donde(x -> x.empleados() == 0);
        }

        public List<Sucursal> sinProductos() {
            return donde(x -> x.productos() == 0);
        }

        public List<Sucursal> sinSurtir() {
            return donde(x -> !x.surtida());
        }

        /** Ya se les mandó, pero nadie lo ha recibido en la tienda. */
        public List<Sucursal> sinRecibir() {
            return donde(x -> x.surtida() && !x.recibida());
        }

        public boolean completo() {
            return !sucursales.isEmpty() && productos && compra && precios
                    && sucursales.stream().allMatch(Avance::lista);
        }

        private List<Sucursal> donde(Predicate<Avance> condicion) {
            return sucursales.stream().filter(condicion).map(Avance::sucursal).toList();
        }
    }

    private final Database database;

    public PuestaEnMarchaService(Database database) {
        this.database = database;
    }

    public Estado revisar() {
        return database.con(c -> new Estado(avances(c),
                existe(c, "SELECT 1 FROM productos WHERE eliminado_en IS NULL AND activo = 1"),
                existe(c, "SELECT 1 FROM compras") || existe(c, "SELECT 1 FROM lotes"),
                existe(c, """
                        SELECT 1 FROM reglas_precio
                        WHERE canal = 'PUBLICO' AND activo = 1 AND eliminado_en IS NULL""")
                        || existe(c, """
                        SELECT 1 FROM lote_precios p JOIN lotes l ON l.id = p.lote_id
                        JOIN sucursales s ON s.id = l.sucursal_id WHERE s.es_almacen = 0""")));
    }

    private static List<Avance> avances(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT s.id, s.codigo, s.nombre, s.direccion, s.telefono, s.activo, s.es_almacen,
                       (SELECT COUNT(*) FROM usuarios u
                        WHERE u.sucursal_id = s.id AND u.activo = 1 AND u.eliminado_en IS NULL
                          AND u.rol = 'SUPERVISOR') AS empleados,
                       (SELECT COUNT(*) FROM productos p
                        WHERE p.activo = 1 AND p.eliminado_en IS NULL
                          AND (EXISTS (SELECT 1 FROM limites_sucursal x
                                       WHERE x.sucursal_id = s.id AND x.producto_id = p.id)
                               OR EXISTS (SELECT 1 FROM lotes l
                                          WHERE l.sucursal_id = s.id AND l.producto_id = p.id))) AS productos,
                       EXISTS (SELECT 1 FROM lotes l WHERE l.sucursal_id = s.id) AS surtida,
                       EXISTS (SELECT 1 FROM lotes l WHERE l.sucursal_id = s.id AND NOT (%s)) AS recibida
                FROM sucursales s
                WHERE s.activo = 1 AND s.es_almacen = 0 AND s.eliminado_en IS NULL AND s.tipo <> 'RUTA'
                ORDER BY s.nombre COLLATE NOCASE""".formatted(LoteRepository.EN_CAMINO));
             ResultSet rs = ps.executeQuery()) {
            List<Avance> lista = new ArrayList<>();
            while (rs.next()) {
                lista.add(new Avance(new Sucursal(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getBoolean(6), rs.getBoolean(7)),
                        rs.getInt(8), rs.getInt(9), rs.getBoolean(10), rs.getBoolean(11)));
            }
            return lista;
        }
    }

    private static boolean existe(Connection c, String consulta) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(consulta + " LIMIT 1"); ResultSet rs = ps.executeQuery()) {
            return rs.next();
        }
    }
}
