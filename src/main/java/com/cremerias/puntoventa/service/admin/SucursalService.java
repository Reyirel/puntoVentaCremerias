package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cambios;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Alta, edición, habilitación y borrado (lógico) de sucursales. */
public class SucursalService {

    private final Database database;
    private final String dispositivoId;
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public SucursalService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Sucursales (sin el almacén), incluidas las deshabilitadas. */
    public List<Sucursal> listar() {
        return database.con(c -> consultar(c, "WHERE eliminado_en IS NULL AND es_almacen = 0"));
    }

    /** Todos los códigos ocupados, también los de sucursales eliminadas: sus folios siguen en el historial. */
    public List<String> codigosUsados() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT upper(codigo) FROM sucursales");
                 ResultSet rs = ps.executeQuery()) {
                List<String> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(rs.getString(1));
                }
                return lista;
            }
        });
    }

    public List<Sucursal> activas() {
        return database.con(c -> consultar(c, "WHERE eliminado_en IS NULL AND es_almacen = 0 AND activo = 1"));
    }

    public Optional<Sucursal> almacen() {
        return database.con(c -> consultar(c, "WHERE es_almacen = 1")).stream().findFirst();
    }

    /**
     * Sucursales activas que son tiendas (con caja): sin las rutas, que venden con la app del
     * teléfono y cuyas ventas no están en esta base. Para indicadores y avisos de venta.
     */
    public List<Sucursal> tiendas() {
        return database.con(c -> consultar(c, "WHERE activo = 1 AND es_almacen = 0 AND eliminado_en IS NULL AND tipo <> 'RUTA'"));
    }

    /** Las tiendas de ahora y las que ya se deshabilitaron: lo que vendieron sigue siendo parte del negocio. */
    public List<Sucursal> tiendasDeSiempre() {
        return database.con(c -> consultar(c, "WHERE es_almacen = 0 AND eliminado_en IS NULL AND tipo <> 'RUTA'"));
    }

    /** Las tiendas y, después, las rutas que ya vendieron algo: de todas sale ganancia. */
    public List<Sucursal> queVenden(boolean soloActivas) {
        List<Sucursal> lista = new ArrayList<>(soloActivas ? tiendas() : tiendasDeSiempre());
        lista.addAll(database.con(c -> consultar(c, "WHERE tipo = 'RUTA' AND eliminado_en IS NULL"
                + " AND EXISTS (SELECT 1 FROM ruta_ventas r WHERE r.sucursal_id = sucursales.id)")));
        return lista;
    }

    /** Rutas activas (camiones que venden con la app del teléfono). */
    public List<Sucursal> rutas() {
        return database.con(c -> consultar(c, "WHERE activo = 1 AND eliminado_en IS NULL AND tipo = 'RUTA'"));
    }

    /** Todos los camiones, también los deshabilitados: para separarlos de las tiendas en las listas. */
    public java.util.Set<String> idsRutas() {
        return database.con(c -> consultar(c, "WHERE eliminado_en IS NULL AND tipo = 'RUTA'")).stream().map(Sucursal::id)
                .collect(java.util.stream.Collectors.toSet());
    }

    /** ¿La sucursal es una ruta (camión que vende con la app del teléfono)? */
    public boolean esRuta(String sucursalId) {
        return database.con(c -> {
            try (var ps = c.prepareStatement("SELECT 1 FROM sucursales WHERE id = ? AND tipo = 'RUTA'")) {
                ps.setString(1, sucursalId);
                try (var rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    /** Todas las ubicaciones con inventario: almacén primero y luego sucursales activas. */
    public List<Sucursal> ubicaciones() {
        List<Sucursal> lista = new ArrayList<>();
        almacen().ifPresent(lista::add);
        lista.addAll(activas());
        return lista;
    }

    /** Las tiendas primero y los camiones después: revueltos por nombre, quince camiones tapaban las tiendas. */
    private static List<Sucursal> consultar(Connection c, String filtro) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id, codigo, nombre, direccion, telefono, activo, es_almacen, tipo = 'RUTA' FROM sucursales
                """ + filtro);
             ResultSet rs = ps.executeQuery()) {
            List<Sucursal> lista = new ArrayList<>();
            List<Sucursal> camiones = new ArrayList<>();
            while (rs.next()) {
                (rs.getBoolean(8) ? camiones : lista).add(new Sucursal(rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getBoolean(7)));
            }
            var porNombre = java.util.Comparator.comparing(Sucursal::nombre, com.cremerias.puntoventa.util.Orden.NOMBRES);
            lista.sort(porNombre);
            camiones.sort(porNombre);
            lista.addAll(camiones);
            return lista;
        }
    }

    /** Lista de precios con la que se le surte (cremerías o ruta de la Sierra). */
    public ReglaPrecio.Canal canal(String sucursalId) {
        return database.con(c -> SurtidoService.canal(c, sucursalId));
    }

    /**
     * Cambia la lista de precios con la que se surte a la sucursal: cremería (bodega a cremerías) o
     * ruta de la Sierra. Solo cambia los surtidos siguientes; los anteriores conservan su precio.
     */
    public String cambiarCanal(Sucursal sucursal, ReglaPrecio.Canal canal, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cambiar la lista de precios de una sucursal");
        if (canal == ReglaPrecio.Canal.PUBLICO) {
            throw new IllegalArgumentException("Una sucursal se surte con la lista de cremerías o de la ruta.");
        }
        if (sucursal.esAlmacen()) {
            throw new IllegalArgumentException("El almacén no se surte a sí mismo.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE sucursales SET canal_precio = ?, actualizado_en = ? WHERE id = ?")) {
                ps.setString(1, canal.name());
                ps.setString(2, Tiempo.ahora());
                ps.setString(3, sucursal.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.SUCURSAL_EDITADA, quien, dispositivoId, "sucursales",
                    sucursal.id(), sucursal.nombre() + ": se surte con la lista «" + canal.nombre() + "»");
        });
    }

    /** Crea (id nulo) o edita una sucursal. Devuelve el folio. */
    public String guardar(String id, String codigo, String nombre, String direccion, String telefono, Usuario quien) {
        Permisos.exigirAdministrador(quien, "guardar sucursales");
        String cod = codigo == null ? "" : codigo.strip().toUpperCase();
        String nom = nombre == null ? "" : nombre.strip();
        if (cod.isEmpty() || nom.isEmpty()) {
            throw new IllegalArgumentException("El código y el nombre son obligatorios.");
        }
        if (!cod.matches("[A-Z0-9]{2,12}")) {
            throw new IllegalArgumentException("El código debe tener de 2 a 12 letras o números, sin espacios.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT nombre, eliminado_en FROM sucursales WHERE codigo = ? COLLATE NOCASE AND id <> ?")) {
                ps.setString(1, cod);
                ps.setString(2, id == null ? "" : id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        throw new IllegalArgumentException("El código " + cod + " ya lo usa " + rs.getString(1)
                                + (rs.getString(2) == null ? "." : ", que se eliminó. Escribe otro."));
                    }
                }
            }
            String ahora = Tiempo.ahora();
            if (id == null) {
                String nuevo = Ids.nuevo();
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO sucursales (id, codigo, nombre, direccion, telefono, creado_en, actualizado_en)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""")) {
                    ps.setString(1, nuevo);
                    ps.setString(2, cod);
                    ps.setString(3, nom);
                    ps.setString(4, vacio(direccion));
                    ps.setString(5, vacio(telefono));
                    ps.setString(6, ahora);
                    ps.setString(7, ahora);
                    ps.executeUpdate();
                }
                return bitacora.registrar(c, AccionBitacora.SUCURSAL_CREADA, quien, dispositivoId, "sucursales", nuevo,
                        "Sucursal " + nom + " (" + cod + ")");
            }
            String[] antes = comoEstaba(c, "SELECT codigo, nombre, direccion, telefono FROM sucursales WHERE id = ?", id, 4);
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE sucursales SET codigo = ?, nombre = ?, direccion = ?, telefono = ?, actualizado_en = ?
                    WHERE id = ? AND es_almacen = 0""")) {
                ps.setString(1, cod);
                ps.setString(2, nom);
                ps.setString(3, vacio(direccion));
                ps.setString(4, vacio(telefono));
                ps.setString(5, ahora);
                ps.setString(6, id);
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.SUCURSAL_EDITADA, quien, dispositivoId, "sucursales", id,
                    nom + ": " + new Cambios().dato("código", antes[0], cod).dato("nombre", antes[1], nom)
                            .dato("dirección", antes[2], direccion).dato("teléfono", antes[3], telefono).texto());
        });
    }

    /** Los datos de ese registro, en el orden pedido; vacíos si no está. */
    private static String[] comoEstaba(Connection c, String consulta, String id, int cuantos) throws SQLException {
        String[] datos = new String[cuantos];
        try (PreparedStatement ps = c.prepareStatement(consulta)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    for (int i = 0; i < cuantos; i++) {
                        datos[i] = rs.getString(i + 1);
                    }
                }
            }
        }
        return datos;
    }

    public String cambiarActivo(Sucursal sucursal, boolean activo, Usuario quien) {
        Permisos.exigirAdministrador(quien, "activar o desactivar sucursales");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            if (!activo) {
                validarSinCajasAbiertas(c, sucursal);
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE sucursales SET activo = ?, actualizado_en = ? WHERE id = ?")) {
                ps.setBoolean(1, activo);
                ps.setString(2, Tiempo.ahora());
                ps.setString(3, sucursal.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, activo ? AccionBitacora.SUCURSAL_HABILITADA : AccionBitacora.SUCURSAL_DESHABILITADA,
                    quien, dispositivoId, "sucursales", sucursal.id(), "Sucursal " + sucursal.nombre());
        });
    }

    /** Borrado lógico: deja de aparecer, pero sus ventas y movimientos se conservan. */
    public String eliminar(Sucursal sucursal, Usuario quien) {
        Permisos.exigirAdministrador(quien, "eliminar sucursales");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            validarSinCajasAbiertas(c, sucursal);
            // Lo que tenga o deba se perdería de vista: primero se regresa y se liquida.
            if (CreditoService.saldo(c, sucursal.id()) > 0) {
                throw new IllegalStateException("La sucursal todavía le debe al almacén. Registra su abono o deshabilítala.");
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT 1 FROM movimientos_inventario WHERE sucursal_id = ?
                    GROUP BY producto_id HAVING SUM(CAST(ROUND(cantidad * 1000) AS INTEGER)) > 0 LIMIT 1""")) {
                ps.setString(1, sucursal.id());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        throw new IllegalStateException("La sucursal todavía tiene mercancía. Mándala a otra tienda o "
                                + "regrésala al almacén, o deshabilita la sucursal.");
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM usuarios WHERE sucursal_id = ? AND eliminado_en IS NULL")) {
                ps.setString(1, sucursal.id());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    if (rs.getInt(1) > 0) {
                        throw new IllegalStateException(rs.getInt(1) == 1
                                ? "La sucursal tiene 1 usuario. Muévelo a otra sucursal o elimínalo primero."
                                : "La sucursal tiene " + rs.getInt(1)
                                + " usuarios. Muévelos a otra sucursal o elimínalos primero.");
                    }
                }
            }
            String ahora = Tiempo.ahora();
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE sucursales SET eliminado_en = ?, activo = 0, actualizado_en = ? WHERE id = ? AND es_almacen = 0")) {
                ps.setString(1, ahora);
                ps.setString(2, ahora);
                ps.setString(3, sucursal.id());
                ps.executeUpdate();
            }
            new com.cremerias.puntoventa.repository.OrdenRepository().cerrarDeSucursal(c, sucursal.id(), quien.id());
            return bitacora.registrar(c, AccionBitacora.SUCURSAL_ELIMINADA, quien, dispositivoId, "sucursales",
                    sucursal.id(), "Sucursal " + sucursal.nombre() + " (" + sucursal.codigo() + ")");
        });
    }

    private static void validarSinCajasAbiertas(Connection c, Sucursal sucursal) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM turnos_caja WHERE sucursal_id = ? AND estado = 'ABIERTO'")) {
            ps.setString(1, sucursal.id());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                if (rs.getInt(1) > 0) {
                    throw new IllegalStateException("La sucursal tiene cajas abiertas. Haz su corte primero.");
                }
            }
        }
    }

    private static String vacio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}
