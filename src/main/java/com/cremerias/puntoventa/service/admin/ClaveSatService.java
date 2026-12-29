package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/** Clave de producto del SAT, que hará falta para facturar. Llega sola al leer la factura del proveedor. */
public class ClaveSatService {

    private final Database database;

    private final String dispositivoId;

    ClaveSatService(Database database, String dispositivoId) {
        this.dispositivoId = dispositivoId;
        this.database = database;
    }

    public Optional<String> de(String productoId) {
        return database.con(c -> buscar(c, productoId));
    }

    /** La clave limpia, o nulo si se dejó vacía. */
    public static String validar(String escrita) {
        if (escrita == null || escrita.isBlank()) {
            return null;
        }
        String clave = escrita.strip();
        if (!clave.matches("[0-9]{8}")) {
            throw new IllegalArgumentException("La clave del SAT son 8 números. Viene en la factura de tu proveedor.");
        }
        return clave;
    }

    public void guardar(Usuario quien, String productoId, String escrita) {
        Permisos.exigirAdministrador(quien, "cambiar la clave del SAT");
        String clave = validar(escrita);
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String antes = buscar(c, productoId).orElse(null);
            if (!java.util.Objects.equals(clave, antes)) {
                poner(c, productoId, clave, quien.id());
                String nombre;
                try (PreparedStatement ps = c.prepareStatement("SELECT nombre FROM productos WHERE id = ?")) {
                    ps.setString(1, productoId);
                    try (ResultSet rs = ps.executeQuery()) {
                        nombre = rs.next() ? rs.getString(1) : "Producto";
                    }
                }
                new com.cremerias.puntoventa.repository.BitacoraRepository().registrar(c,
                        com.cremerias.puntoventa.model.AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", productoId,
                        nombre + (clave == null ? ": se le quitó la clave del SAT" : ": clave del SAT " + clave)
                                + (antes == null ? "" : " (antes " + antes + ")"));
            }
            return null;
        });
    }

    /** La que dice la factura, solo si el producto no tiene: la que puso una persona se respeta. */
    static void deFactura(Connection c, String productoId, String clave, String usuarioId) throws SQLException {
        // 01010101 es «no existe en el catálogo»: no sirve de nada guardarla.
        if (clave != null && clave.matches("[0-9]{8}") && !clave.equals("01010101") && buscar(c, productoId).isEmpty()) {
            poner(c, productoId, clave, usuarioId);
        }
    }

    private static Optional<String> buscar(Connection c, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT clave FROM claves_sat WHERE id = ?")) {
            ps.setString(1, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getString(1)) : Optional.empty();
            }
        }
    }

    private static void poner(Connection c, String productoId, String clave, String usuarioId) throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO claves_sat (id, clave, usuario_id, creado_en, actualizado_en) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET clave = excluded.clave, usuario_id = excluded.usuario_id,
                                               actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, productoId);
            ps.setString(2, clave);
            ps.setString(3, usuarioId);
            ps.setString(4, ahora);
            ps.setString(5, ahora);
            ps.executeUpdate();
        }
    }
}
