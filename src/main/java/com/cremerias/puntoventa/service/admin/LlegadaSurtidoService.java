package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lo que rodea a la llegada de un surtido: quién lo preparó y quién lo llevó, lo que llegó de más o no venía, y las
 * fotos. Lo de más no entra a la existencia de la sucursal hasta que la sede decide si se queda o regresa.
 */
public class LlegadaSurtidoService {

    public static final int MAX_FOTOS = 3;

    public enum Decision {
        SE_QUEDA("Se queda en la tienda"), REGRESA("Regresa al almacén");

        private final String nombre;

        Decision(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    /** Lo que la sucursal anota al recibir: llegó más de lo enviado o algo que no venía. */
    public record DeMas(String productoId, BigDecimal cantidad) {
    }

    public record Encargados(String preparo, String llevo) {
        public Encargados {
            preparo = limpio(preparo);
            llevo = limpio(llevo);
        }

        public boolean vacio() {
            return preparo == null && llevo == null;
        }
    }

    public record Sobrante(String id, String surtidoId, String surtidoFolio, String sucursalId, String sucursal,
                           String productoId, String producto, Unidad unidad, BigDecimal cantidad, boolean noVenia,
                           boolean credito, Instant fecha, Decision decision) {
        public boolean aclarado() {
            return decision != null;
        }
    }

    private final Database database;
    private final String dispositivoId;
    private final SurtidoService surtidos;
    private final RecepcionSurtidoService recepciones;
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public LlegadaSurtidoService(Database database, String dispositivoId, SurtidoService surtidos,
                                 RecepcionSurtidoService recepciones) {
        this.database = database;
        this.dispositivoId = dispositivoId;
        this.surtidos = surtidos;
        this.recepciones = recepciones;
    }

    // ================================================================== quién preparó y quién llevó

    public Encargados encargados(String surtidoId) {
        return database.con(c -> encargados(c, surtidoId));
    }

    static Encargados encargados(Connection c, String surtidoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT preparo, llevo FROM surtido_encargados WHERE id = ?")) {
            ps.setString(1, surtidoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Encargados(rs.getString(1), rs.getString(2)) : new Encargados(null, null);
            }
        }
    }

    public void guardarEncargados(String surtidoId, Encargados encargados, Usuario quien) {
        Permisos.exigirAdministrador(quien, "anotar quién preparó y quién llevó un surtido");
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            guardarEncargados(c, surtidoId, encargados, quien);
            return null;
        });
    }

    static void guardarEncargados(Connection c, String surtidoId, Encargados e, Usuario quien) throws SQLException {
        if (e == null || e.equals(encargados(c, surtidoId))) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO surtido_encargados (id, preparo, llevo, usuario_id, creado_en, actualizado_en)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET preparo = excluded.preparo, llevo = excluded.llevo,
                    usuario_id = excluded.usuario_id, actualizado_en = excluded.actualizado_en""")) {
            String ahora = Tiempo.ahora();
            ps.setString(1, surtidoId);
            ps.setString(2, e.preparo());
            ps.setString(3, e.llevo());
            ps.setString(4, quien.id());
            ps.setString(5, ahora);
            ps.setString(6, ahora);
            ps.executeUpdate();
        }
    }

    /** Nombres para elegir sin volver a escribirlos: los ya usados y el personal activo. */
    public List<String> nombres() {
        return database.con(c -> {
            List<String> nombres = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT nombre FROM (
                        SELECT preparo AS nombre FROM surtido_encargados
                        UNION SELECT llevo FROM surtido_encargados
                        UNION SELECT nombre_completo FROM usuarios WHERE activo = 1 AND eliminado_en IS NULL)
                    WHERE nombre IS NOT NULL ORDER BY nombre COLLATE NOCASE""");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    nombres.add(rs.getString(1));
                }
            }
            return nombres;
        });
    }

    // ================================================================== al recibir

    /** Guarda lo que llegó de más y las fotos, junto con la recepción. Devuelve cómo contarlo en el Historial. */
    static List<String> guardar(Connection c, String recepcionId, RecepcionSurtidoService.PorRecibir surtido,
                                List<DeMas> deMas, List<String> fotos, Usuario quien) throws SQLException {
        if (fotos.size() > MAX_FOTOS) {
            throw new IllegalArgumentException("Puedes agregar hasta " + MAX_FOTOS + " fotos.");
        }
        String ahora = Tiempo.ahora();
        List<String> textos = new ArrayList<>();
        Map<String, BigDecimal> juntos = new java.util.LinkedHashMap<>();
        deMas.forEach(x -> juntos.merge(x.productoId(), x.cantidad(), BigDecimal::add));
        for (Map.Entry<String, BigDecimal> x : juntos.entrySet()) {
            String producto;
            Unidad unidad;
            try (PreparedStatement ps = c.prepareStatement("SELECT nombre, unidad FROM productos WHERE id = ?")) {
                ps.setString(1, x.getKey());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("Ese producto ya no existe.");
                    }
                    producto = rs.getString(1);
                    unidad = Unidad.valueOf(rs.getString(2));
                }
            }
            BigDecimal cantidad = unidad.normalizar(x.getValue());
            if (cantidad.signum() <= 0) {
                throw new IllegalArgumentException("Escribe cuánto llegó de más de " + producto + ".");
            }
            boolean noVenia = surtido.lineas().stream().noneMatch(l -> l.productoId().equals(x.getKey()));
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO sobrantes_surtido (id, surtido_id, recepcion_id, producto_id, cantidad, no_venia,
                                                   usuario_id, fecha, actualizado_en)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, Ids.nuevo());
                ps.setString(2, surtido.surtidoId());
                ps.setString(3, recepcionId);
                ps.setString(4, x.getKey());
                ps.setBigDecimal(5, cantidad);
                ps.setInt(6, noVenia ? 1 : 0);
                ps.setString(7, quien.id());
                ps.setString(8, ahora);
                ps.setString(9, ahora);
                ps.executeUpdate();
            }
            textos.add(producto + (noVenia ? " no venía y llegaron " : " llegaron de más ") + Cantidades.formatear(unidad, cantidad));
        }
        for (String foto : fotos) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO fotos_surtido (id, surtido_id, imagen, usuario_id, fecha) VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, Ids.nuevo());
                ps.setString(2, surtido.surtidoId());
                ps.setString(3, foto);
                ps.setString(4, quien.id());
                ps.setString(5, ahora);
                ps.executeUpdate();
            }
        }
        return textos;
    }

    /** Las fotos guardadas en esta computadora (JPEG en base64). Las de otras se piden a la nube. */
    public List<String> fotos(String surtidoId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver las fotos de un surtido");
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT imagen FROM fotos_surtido WHERE surtido_id = ? ORDER BY fecha, id")) {
                ps.setString(1, surtidoId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<String> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(rs.getString(1));
                    }
                    return lista;
                }
            }
        });
    }

    // ================================================================== lo que decide la sede

    /** Todo lo que no llegó bien y falta decidir: de menos, dañado o de más. */
    public int porAclarar(Usuario quien) {
        return recepciones.diferencias(true, quien).size() + sobrantes(true, quien).size();
    }

    public List<Sobrante> sobrantes(boolean soloPendientes, Usuario quien) {
        Permisos.exigirAdministrador(quien, "aclarar diferencias de surtidos");
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT x.id, t.id, t.folio, t.sucursal_id, s.nombre, p.id, p.nombre, p.unidad, x.cantidad, x.no_venia,
                           COALESCE(t.total_interno_centavos, 0) > 0,
                           x.fecha, x.decision
                    FROM sobrantes_surtido x
                    JOIN surtidos t ON t.id = x.surtido_id
                    JOIN sucursales s ON s.id = t.sucursal_id
                    JOIN productos p ON p.id = x.producto_id
                    WHERE ? = 0 OR x.decision IS NULL
                    ORDER BY (x.decision IS NOT NULL), x.fecha""")) {
                ps.setInt(1, soloPendientes ? 1 : 0);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Sobrante> lista = new ArrayList<>();
                    while (rs.next()) {
                        Unidad unidad = Unidad.valueOf(rs.getString(8));
                        lista.add(new Sobrante(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                                rs.getString(5), rs.getString(6), rs.getString(7), unidad,
                                unidad.normalizar(BigDecimal.valueOf(rs.getDouble(9))), rs.getInt(10) == 1,
                                rs.getBoolean(11), Tiempo.leer(rs.getString(12)),
                                rs.getString(13) == null ? null : Decision.valueOf(rs.getString(13))));
                    }
                    return lista;
                }
            }
        });
    }

    /**
     * Si se queda, sale del almacén y entra a la sucursal como un surtido ya recibido (con su precio y, si el
     * original fue a crédito, con su cargo). Si regresa, no se mueve nada: nunca salió de la existencia del almacén.
     */
    public void aclarar(Sobrante x, Sucursal sucursal, ProductoCatalogo producto, Decision decision, String nota, Usuario quien) {
        Permisos.exigirAdministrador(quien, "aclarar diferencias de surtidos");
        if (decision == null) {
            throw new IllegalArgumentException("Elige qué se hace con lo que llegó de más.");
        }
        List<SurtidoService.Linea> lineas = decision == Decision.SE_QUEDA
                ? List.of(new SurtidoService.Linea(producto, x.cantidad(), precios(x, producto))) : List.of();
        if (decision == Decision.SE_QUEDA) {
            SurtidoService.validar(sucursal, lineas);
        }
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM sobrantes_surtido WHERE id = ? AND decision IS NULL")) {
                ps.setString(1, x.id());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalStateException("Eso ya se aclaró.");
                    }
                }
            }
            String nuevo = null;
            if (decision == Decision.SE_QUEDA) {
                nuevo = Ids.nuevo();
                surtidos.registrar(c, nuevo, sucursal, x.credito() ? SurtidoService.FormaPago.CREDITO
                                : SurtidoService.FormaPago.EFECTIVO, lineas, "Llegó de más en el surtido " + x.surtidoFolio(),
                        quien, List.of(), Map.of(), Map.of(), x.credito());
                List<RecepcionSurtidoService.LineaRecibida> todo = recepciones.porRecibir(c, nuevo).lineas().stream()
                        .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList();
                recepciones.recibir(c, Ids.nuevo(), nuevo, todo, null, List.of(), List.of(), quien);
            }
            String ahora = Tiempo.ahora();
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE sobrantes_surtido SET decision = ?, surtido_nuevo_id = ?, nota = ?, resuelto_por = ?,
                                                 resuelto_en = ?, actualizado_en = ? WHERE id = ?""")) {
                ps.setString(1, decision.name());
                ps.setString(2, nuevo);
                ps.setString(3, limpio(nota));
                ps.setString(4, quien.id());
                ps.setString(5, ahora);
                ps.setString(6, ahora);
                ps.setString(7, x.id());
                ps.executeUpdate();
            }
            bitacora.registrar(c, AccionBitacora.ACLARACION_SURTIDO, quien, dispositivoId, "sobrantes_surtido", x.id(),
                    "Surtido " + x.surtidoFolio() + " · de más " + x.producto() + " " + Cantidades.formatear(x.unidad(), x.cantidad())
                            + ": " + decision.nombre().toLowerCase(),
                    bitacora.siguienteFolio(c, AccionBitacora.ACLARACION_SURTIDO.prefijo(), dispositivoId));
            return null;
        });
    }

    /** El precio que ya tiene en esa tienda; si nunca se ha vendido ahí, el que da su ganancia. */
    private Map<String, Long> precios(Sobrante x, ProductoCatalogo producto) {
        SurtidoService.Costeo costeo = surtidos.costear(producto, x.cantidad());
        if (!costeo.suficiente()) {
            throw new IllegalStateException("En el almacén el sistema solo tiene "
                    + Cantidades.formatear(x.unidad(), costeo.disponible()) + " de " + producto.nombre()
                    + ". Cuéntalo en «Ajustes de inventario» y vuelve a intentarlo.");
        }
        Map<String, Long> precios = new HashMap<>(surtidos.preciosConMargen(x.sucursalId(), producto, costeo));
        precios.putAll(surtidos.preciosSugeridos(x.sucursalId(), producto.id()));
        for (Presentacion p : producto.presentaciones()) {
            if (p.activo() && precios.getOrDefault(p.id(), 0L) <= 0) {
                throw new IllegalStateException(producto.nombre() + " todavía no tiene precio en " + x.sucursal()
                        + ". Ponle su ganancia en «Ganancias y promociones» y vuelve a intentarlo.");
            }
        }
        return precios;
    }

    private static String limpio(String texto) {
        return Optional.ofNullable(texto).map(String::strip).filter(t -> !t.isEmpty()).orElse(null);
    }
}
