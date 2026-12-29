package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.CaducidadRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lo que un lugar ya tenía antes de usar el sistema: entra al inventario sin ser compra ni surtido, así que no se le debe
 * a nadie. Cada producto entra así una sola vez por lugar; después se corrige con un ajuste.
 */
public class InventarioInicialService {

    /**
     * @param costoCentavos lo que costó cada pieza o kilo
     * @param precios       precio de cada presentación, solo si es una tienda
     * @param caduca        opcional
     */
    public record Linea(ProductoCatalogo producto, BigDecimal cantidad, long costoCentavos, Map<String, Long> precios,
                        LocalDate caduca) {
    }

    /** Para no volver a escribir lo mismo en cada tienda: el último costo y los últimos precios de ese producto. */
    public record Sugerencia(boolean yaTiene, long costoCentavos, Map<String, Long> precios) {
    }

    /** Lo mismo capturado en dos computadoras con números distintos: aquí había uno y en la nube se quedó otro. */
    public record Distinto(String loteId, String aqui, String quedo) {
    }

    /** Un {@link Distinto} que todavía no se cuenta ni se ajusta. */
    public record PorRevisar(String sucursalId, String lugar, String producto, String detalle) {
    }

    private final Database database;
    private final String dispositivoId;
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final CaducidadRepository caducidades = new CaducidadRepository();
    private final com.cremerias.puntoventa.service.ReabastecimientoAutomatico reabastecimiento =
            new com.cremerias.puntoventa.service.ReabastecimientoAutomatico();

    public InventarioInicialService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    public Sugerencia sugerencia(Sucursal lugar, String productoId) {
        return database.con(c -> {
            long costo = 0;
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT costo_unitario_centavos FROM lotes WHERE producto_id = ? AND costo_unitario_centavos > 0
                    ORDER BY fecha_ingreso DESC LIMIT 1""")) {
                ps.setString(1, productoId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        costo = rs.getLong(1);
                    }
                }
            }
            Map<String, Long> precios = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT lp.presentacion_id, lp.precio_centavos FROM lote_precios lp JOIN lotes l ON l.id = lp.lote_id
                    WHERE l.producto_id = ? ORDER BY l.fecha_ingreso""")) {
                ps.setString(1, productoId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        precios.put(rs.getString(1), rs.getLong(2));
                    }
                }
            }
            return new Sugerencia(yaTiene(c, lugar.id(), productoId), costo, precios);
        });
    }

    /** Devuelve el folio con que quedó anotado. */
    public String registrar(Sucursal lugar, List<Linea> lineas, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cargar el inventario inicial");
        validar(lugar, lineas);
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            exigirQueNoSeaCamion(c, lugar);
            String folio = bitacora.siguienteFolio(c, AccionBitacora.AJUSTE_INVENTARIO.prefijo(), dispositivoId);
            for (Linea l : lineas) {
                if (yaTiene(c, lugar.id(), l.producto().id())) {
                    throw new IllegalStateException(l.producto().nombre() + " ya tiene entradas en " + lugar.nombre()
                            + ". Corrígelo en «Ajustes de inventario».");
                }
                cargar(c, folio, lugar, l, quien);
                if (!lugar.esAlmacen()) {
                    // Si empieza con menos de su mínimo, lo que falta se pide solo.
                    reabastecimiento.revisar(c, lugar.id(), l.producto().id(), quien, dispositivoId);
                }
            }
            Linea una = lineas.getFirst();
            return bitacora.registrar(c, AccionBitacora.AJUSTE_INVENTARIO, quien, dispositivoId, "lotes",
                    id("lote", lugar.id(), una.producto().id()), "Inventario inicial de " + lugar.nombre() + ": "
                            + (lineas.size() == 1 ? una.producto().nombre() + " "
                            + Cantidades.formatear(una.producto().unidad(), una.cantidad()) : lineas.size() + " productos")
                            + " (costo " + Dinero.formatear(lineas.stream().mapToLong(l -> Dinero.importe(l.costoCentavos(),
                            l.cantidad())).sum()) + ")", folio);
        });
    }

    /** Lo que se había capturado aquí, si no es lo que va a quedar; null si es igual o aquí no estaba. */
    public static Distinto distinto(Connection c, String loteId, BigDecimal cantidad, long costoCentavos) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT l.cantidad_inicial, l.costo_unitario_centavos, p.unidad FROM lotes l JOIN productos p ON p.id = l.producto_id
                WHERE l.id = ?""")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Unidad unidad = Unidad.valueOf(rs.getString(3));
                BigDecimal habia = unidad.normalizar(BigDecimal.valueOf(rs.getDouble(1)));
                BigDecimal queda = unidad.normalizar(cantidad);
                if (habia.compareTo(queda) == 0 && rs.getLong(2) == costoCentavos) {
                    return null;
                }
                return new Distinto(loteId, Cantidades.formatear(unidad, habia) + " a " + Dinero.formatear(rs.getLong(2)),
                        Cantidades.formatear(unidad, queda) + " a " + Dinero.formatear(costoCentavos));
            }
        }
    }

    /** Lo deja en el Historial de todas: quien lo capturó aquí cree que entró lo suyo. */
    public static void anotar(Connection c, Distinto d) throws SQLException {
        String dispositivo;
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM dispositivo ORDER BY rowid LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                return; // caja que apenas se está conectando: aquí nadie capturó nada
            }
            dispositivo = rs.getString(1);
        }
        String folio = new BitacoraRepository().siguienteFolio(c, AccionBitacora.INICIAL_DISTINTO.prefijo(), dispositivo);
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO bitacora (id, folio, fecha, usuario_id, sucursal_id, dispositivo_id, accion, entidad, entidad_id,
                                      descripcion)
                SELECT ?, ?, ?, l.usuario_id, l.sucursal_id, ?, ?, 'lotes', l.id,
                       p.nombre || ' en ' || s.nombre || ': quedó ' || ? || ' cada uno, capturado en otra computadora. Aquí se'
                       || ' había puesto ' || ? || '. Cuéntalo para saber cuál es'
                FROM lotes l JOIN productos p ON p.id = l.producto_id JOIN sucursales s ON s.id = l.sucursal_id
                WHERE l.id = ?""")) {
            ps.setString(1, com.cremerias.puntoventa.util.Ids.nuevo());
            ps.setString(2, folio);
            ps.setString(3, Tiempo.ahora());
            ps.setString(4, dispositivo);
            ps.setString(5, AccionBitacora.INICIAL_DISTINTO.name());
            ps.setString(6, d.quedo());
            ps.setString(7, d.aqui());
            ps.setString(8, d.loteId());
            ps.executeUpdate();
        }
    }

    /** Lo capturado distinto en dos computadoras, mientras nadie cuente ese lugar ni ajuste ese producto. */
    public List<PorRevisar> porRevisar() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT l.sucursal_id, s.nombre, p.nombre, b.descripcion FROM bitacora b
                    JOIN lotes l ON l.id = b.entidad_id
                    JOIN productos p ON p.id = l.producto_id JOIN sucursales s ON s.id = l.sucursal_id
                    WHERE b.accion = ? AND b.entidad = 'lotes'
                      AND NOT EXISTS (SELECT 1 FROM ajustes_inventario j WHERE j.producto_id = l.producto_id
                                      AND j.sucursal_id = l.sucursal_id AND j.fecha > b.fecha)
                      AND NOT EXISTS (SELECT 1 FROM bitacora n WHERE n.accion = 'CONTEO' AND n.entidad = ? || l.sucursal_id
                                      AND n.fecha > b.fecha)
                    GROUP BY l.id ORDER BY s.nombre, p.nombre""")) {
                ps.setString(1, AccionBitacora.INICIAL_DISTINTO.name());
                ps.setString(2, ConteoService.entidad(""));
                try (ResultSet rs = ps.executeQuery()) {
                    List<PorRevisar> lista = new java.util.ArrayList<>();
                    while (rs.next()) {
                        lista.add(new PorRevisar(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
                    }
                    return lista;
                }
            }
        });
    }

    private static void validar(Sucursal lugar, List<Linea> lineas) {
        if (lugar == null) {
            throw new IllegalArgumentException("Elige en qué lugar está la mercancía.");
        }
        if (lineas.isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un producto.");
        }
        Set<String> vistos = new HashSet<>();
        for (Linea l : lineas) {
            String nombre = l.producto().nombre();
            if (l.cantidad() == null || l.producto().unidad().normalizar(l.cantidad()).signum() <= 0) {
                throw new IllegalArgumentException("La cantidad de " + nombre + " debe ser mayor a cero.");
            }
            if (l.costoCentavos() <= 0) {
                throw new IllegalArgumentException("Escribe cuánto costó " + nombre + ".");
            }
            if (!vistos.add(l.producto().id())) {
                throw new IllegalArgumentException(nombre + " está dos veces: déjalo en un solo renglón.");
            }
            if (l.caduca() != null && l.caduca().isBefore(LocalDate.now())) {
                throw new IllegalArgumentException(nombre + ": esa fecha ya pasó. Revisa cuándo caduca.");
            }
            for (Presentacion p : l.producto().presentaciones()) {
                if (!lugar.esAlmacen() && p.activo() && l.precios().getOrDefault(p.id(), 0L) <= 0) {
                    throw new IllegalArgumentException("Falta el precio de " + nombre + " · " + p.nombre() + ".");
                }
            }
        }
    }

    /** Lo que trae un camión sale siempre de una carga: si no, su jornada no cuadraría. */
    private static void exigirQueNoSeaCamion(Connection c, Sucursal lugar) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM sucursales WHERE id = ? AND tipo = 'RUTA'")) {
            ps.setString(1, lugar.id());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    throw new IllegalArgumentException("A un camión se le carga desde «Rutas y camiones».");
                }
            }
        }
    }

    private static boolean yaTiene(Connection c, String lugarId, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT 1 FROM lotes WHERE producto_id = ?1 AND sucursal_id = ?2
                UNION ALL SELECT 1 FROM movimientos_inventario WHERE producto_id = ?1 AND sucursal_id = ?2 LIMIT 1""")) {
            ps.setString(1, productoId);
            ps.setString(2, lugarId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Los números salen del lugar y del producto: cargarlo en dos computadoras sin internet no lo duplica. */
    private static String id(String que, String... partes) {
        return UUID.nameUUIDFromBytes(("inicial:" + que + ":" + String.join(":", partes)).getBytes(StandardCharsets.UTF_8))
                .toString();
    }

    private void cargar(Connection c, String folio, Sucursal lugar, Linea l, Usuario quien) throws SQLException {
        String producto = l.producto().id();
        caducidades.exigirFecha(c, producto, l.producto().nombre(), l.caduca());
        String lote = id("lote", lugar.id(), producto);
        String ahora = Tiempo.ahora();
        BigDecimal cantidad = l.producto().unidad().normalizar(l.cantidad());
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO lotes (id, folio, producto_id, sucursal_id, origen, referencia_id, cantidad_inicial,
                                   costo_unitario_centavos, fecha_ingreso, usuario_id, creado_en)
                VALUES (?, ?, ?, ?, 'INICIAL', NULL, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, lote);
            ps.setString(2, folio);
            ps.setString(3, producto);
            ps.setString(4, lugar.id());
            ps.setBigDecimal(5, cantidad);
            ps.setLong(6, l.costoCentavos());
            ps.setString(7, ahora);
            ps.setString(8, quien.id());
            ps.setString(9, ahora);
            ps.executeUpdate();
        }
        if (!lugar.esAlmacen()) {
            for (Presentacion p : l.producto().presentaciones()) {
                Long precio = l.precios().get(p.id());
                if (precio == null || precio <= 0) {
                    continue;
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO lote_precios (id, lote_id, presentacion_id, precio_centavos) VALUES (?, ?, ?, ?)")) {
                    ps.setString(1, id("precio", lote, p.id()));
                    ps.setString(2, lote);
                    ps.setString(3, p.id());
                    ps.setLong(4, precio);
                    ps.executeUpdate();
                }
            }
        }
        if (l.caduca() != null) {
            caducidades.poner(c, lote, l.caduca(), quien.id());
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, lote_id, tipo, cantidad, referencia_id,
                                                    usuario_id, fecha, notas)
                VALUES (?, ?, ?, ?, 'ENTRADA', ?, ?, ?, ?, 'Inventario inicial')""")) {
            ps.setString(1, id("entrada", lugar.id(), producto));
            ps.setString(2, producto);
            ps.setString(3, lugar.id());
            ps.setString(4, lote);
            ps.setBigDecimal(5, cantidad);
            ps.setString(6, lote);
            ps.setString(7, quien.id());
            ps.setString(8, ahora);
            ps.executeUpdate();
        }
    }
}
