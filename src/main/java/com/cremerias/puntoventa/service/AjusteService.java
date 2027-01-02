package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Ajustes de inventario: correcciones de la existencia de un producto en el almacén o en una
 * sucursal, con su motivo, documento de referencia y valor al costo.
 *
 * <ul>
 *   <li>Lo negativo sale de los lotes más antiguos (o del lote elegido); lo positivo entra al lote
 *       elegido o al más reciente (en sucursal, uno que ya tenga precio).</li>
 *   <li>El administrador ajusta cualquier ubicación; el supervisor, solo su sucursal; el cajero no ajusta.</li>
 *   <li>Un ajuste no sustituye a una compra, un surtido o una devolución: si el documento de referencia
 *       ya es uno de esos folios, se rechaza. Tampoco se ajusta dos veces el mismo documento.</li>
 * </ul>
 */
public class AjusteService {

    /** Motivo del ajuste y su signo permitido. */
    public enum Motivo {
        SOBRANTE("Sobrante físico", 1), FALTANTE("Faltante físico", -1), CADUCIDAD("Caducidad", -1),
        DANO("Producto dañado", -1), CORRECCION("Corrección de captura", 0), CORTESIA("Cortesía", 0),
        DEVOLUCION("Devolución", 0), OTRO("Otro motivo", 0);

        private final String nombre;
        /** 1 = solo entrada, −1 = solo salida, 0 = cualquiera. */
        private final int signo;

        Motivo(String nombre, int signo) {
            this.nombre = nombre;
            this.signo = signo;
        }

        public String nombre() {
            return nombre;
        }

        public int signo() {
            return signo;
        }

        /** Requiere documento de referencia (devolución y cortesía siempre vienen de un papel). */
        public boolean pideDocumento() {
            return this == DEVOLUCION || this == CORTESIA;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    public record Ajuste(String id, String folio, Instant fecha, String sucursalId, String sucursal, String productoId,
                         String producto, Unidad unidad, Motivo motivo, BigDecimal cantidad, long costoCentavos,
                         String documento, String nota, String usuario) {
    }

    /** Nota del movimiento contrario y de sus entradas: el ajuste se había hecho por error. */
    public static final String DESHECHO = "Se deshizo un ajuste";
    /** Nota del movimiento contrario a una merma que el chofer apuntó por error. */
    public static final String MERMA_DESHECHA = "Se deshizo una merma del camión";
    /** Nota de lo que se ajusta al contar: ese ajuste trae detrás su propio conteo en la bitácora. */
    public static final String CONTEO = "Conteo físico";

    private final Database database;
    private final String dispositivoId;
    private final InventarioRepository inventario = new InventarioRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    /** Si lo que salió deja al producto en su mínimo, se pide solo al almacén. */
    private final ReabastecimientoAutomatico reabastecimiento = new ReabastecimientoAutomatico();

    public AjusteService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /**
     * Registra el ajuste. {@code cantidad} en unidad base con signo (positiva entra, negativa sale).
     * Idempotente por {@code ajusteId}. Devuelve el folio.
     */
    public String registrar(String ajusteId, Sucursal ubicacion, ProductoCatalogo producto, Motivo motivo,
                            BigDecimal cantidad, String loteId, String documento, String nota, Usuario quien) {
        if (ubicacion == null || producto == null || motivo == null) {
            throw new IllegalArgumentException("Elige la ubicación, el producto y el motivo.");
        }
        // La sucursal no mueve existencias a mano: si pudiera, un faltante se taparía ahí mismo.
        Permisos.exigirAdministrador(quien, "ajustar el inventario");
        if (cantidad == null || cantidad.signum() == 0) {
            throw new IllegalArgumentException("La cantidad del ajuste no puede ser cero.");
        }
        BigDecimal normal = producto.unidad().normalizar(cantidad);
        if (normal.compareTo(cantidad.stripTrailingZeros()) != 0 && producto.unidad() == Unidad.PZA) {
            throw new IllegalArgumentException(producto.nombre() + " se cuenta por piezas: ajusta piezas enteras.");
        }
        if (motivo.signo() != 0 && normal.signum() != motivo.signo()) {
            throw new IllegalArgumentException(motivo.nombre() + (motivo.signo() > 0
                    ? " suma existencia: la cantidad debe ser positiva." : " resta existencia: la cantidad debe ser negativa."));
        }
        String doc = documento == null || documento.isBlank() ? null : documento.strip();
        if (motivo.pideDocumento() && doc == null) {
            throw new IllegalArgumentException("Escribe el documento de referencia de la " + motivo.nombre().toLowerCase() + ".");
        }
        String motivoTexto = nota == null || nota.isBlank() ? null : nota.strip();
        if ((motivo == Motivo.CORRECCION || motivo == Motivo.OTRO) && motivoTexto == null) {
            throw new IllegalArgumentException("Explica el ajuste en la nota.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = folio(c, ajusteId);
            if (ya.isPresent()) {
                return ya.get();
            }
            if (doc != null) {
                validarDocumento(c, doc, ubicacion.id(), producto.id(), motivo);
            }
            String folio = bitacora.siguienteFolio(c, AccionBitacora.AJUSTE_INVENTARIO.prefijo(), dispositivoId);
            long costo;
            if (normal.signum() < 0) {
                costo = 0;
                // Si se saca por caducado y no se eligió lote, sale primero lo que de verdad caducó.
                List<Peps.Salida> salidas = motivo == Motivo.CADUCIDAD && loteId == null
                        ? Peps.salidaCaducadoPrimero(c, producto.id(), producto.nombre(), producto.unidad(), ubicacion.id(),
                                normal.negate())
                        : Peps.salida(c, producto.id(), producto.nombre(), producto.unidad(), ubicacion.id(),
                                normal.negate(), loteId);
                for (Peps.Salida s : salidas) {
                    inventario.registrar(c, producto.id(), ubicacion.id(), s.lote().id(), "AJUSTE", s.cantidad().negate(),
                            ajusteId, quien.id(), motivo.nombre());
                    costo -= s.costoCentavos();
                }
                if (!ubicacion.esAlmacen()) {
                    reabastecimiento.revisar(c, ubicacion.id(), producto.id(), quien, dispositivoId);
                }
            } else {
                LoteRepository.Lote lote = Peps.loteDeEntrada(c, producto.id(), ubicacion.id(), loteId, !ubicacion.esAlmacen())
                        .orElseThrow(() -> new IllegalStateException("No hay " + producto.nombre() + " en "
                                + ubicacion.nombre() + (ubicacion.esAlmacen() ? ": registra una entrada o compra."
                                : ": primero hay que surtirle el producto.")));
                inventario.registrar(c, producto.id(), ubicacion.id(), lote.id(), "AJUSTE", normal, ajusteId, quien.id(),
                        motivo.nombre());
                costo = -lote.costoDe(normal.negate());
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO ajustes_inventario (id, folio, sucursal_id, producto_id, motivo, cantidad, costo_centavos,
                                                    documento, nota, usuario_id, fecha)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, ajusteId);
                ps.setString(2, folio);
                ps.setString(3, ubicacion.id());
                ps.setString(4, producto.id());
                ps.setString(5, motivo.name());
                ps.setBigDecimal(6, normal);
                ps.setLong(7, costo);
                ps.setString(8, doc);
                ps.setString(9, motivoTexto);
                ps.setString(10, quien.id());
                ps.setString(11, Tiempo.ahora());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.AJUSTE_INVENTARIO, quien, dispositivoId, "ajustes_inventario",
                    ajusteId, producto.nombre() + " en " + ubicacion.nombre() + ": " + (normal.signum() > 0 ? "+" : "−")
                            + Cantidades.formatear(producto.unidad(), normal.abs()) + " · " + motivo.nombre()
                            + " (costo " + Dinero.formatear(Math.abs(costo)) + ")"
                            + (doc == null ? "" : " · doc. " + doc) + (motivoTexto == null ? "" : " · " + motivoTexto),
                    folio);
        });
    }

    /**
     * Deshace un ajuste hecho por error: la mercancía vuelve a las mismas entradas de donde salió (o sale de la que entró).
     * Queda otro ajuste igual pero al revés, con el motivo y la fecha del primero, para que la pérdida desaparezca del
     * periodo en que se contó. No se puede si después se volvió a contar o a ajustar: lo de ahora ya es lo correcto.
     */
    public String deshacer(String ajusteId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "deshacer un ajuste");
        record Hecho(String folio, String lugarId, String lugar, String productoId, String producto, Unidad unidad, String motivo,
                     BigDecimal cantidad, long costo, String nota, String fecha, boolean almacen) {
        }
        record Parte(String loteId, BigDecimal cantidad, BigDecimal queda) {
        }
        String contrario = contrario(ajusteId);
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = folio(c, contrario);
            if (ya.isPresent()) {
                return ya.get();
            }
            Hecho h;
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT a.folio, a.sucursal_id, s.nombre, a.producto_id, p.nombre, p.unidad, a.motivo, a.cantidad,
                           a.costo_centavos, a.nota, a.fecha, s.es_almacen
                    FROM ajustes_inventario a JOIN sucursales s ON s.id = a.sucursal_id JOIN productos p ON p.id = a.producto_id
                    WHERE a.id = ?""")) {
                ps.setString(1, ajusteId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalStateException("Ese ajuste ya no existe.");
                    }
                    Unidad unidad = Unidad.valueOf(rs.getString(6));
                    h = new Hecho(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), unidad,
                            rs.getString(7), unidad.normalizar(BigDecimal.valueOf(rs.getDouble(8))), rs.getLong(9),
                            rs.getString(10), rs.getString(11), rs.getBoolean(12));
                }
            }
            if (seRevisoDespues(c, ajusteId, h.productoId(), h.lugarId(), h.fecha(), CONTEO.equals(h.nota()))) {
                throw yaSeReviso(h.producto());
            }
            List<Parte> partes = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT m.lote_id, m.cantidad, (SELECT SUM(q.cantidad) FROM movimientos_inventario q WHERE q.lote_id = m.lote_id)
                    FROM movimientos_inventario m WHERE m.referencia_id = ? AND m.tipo = 'AJUSTE'""")) {
                ps.setString(1, ajusteId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        partes.add(new Parte(rs.getString(1), gramos(rs.getDouble(2)), gramos(rs.getDouble(3))));
                    }
                }
            }
            BigDecimal suma = partes.stream().map(Parte::cantidad).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (suma.compareTo(h.cantidad()) != 0) {
                throw new IllegalStateException("Ese ajuste todavía no llega completo a esta computadora. Espera a que se ponga "
                        + "al día y vuelve a intentarlo.");
            }
            for (Parte p : partes) {
                if (p.cantidad().signum() > 0 && p.queda().compareTo(p.cantidad()) < 0) {
                    throw new IllegalStateException("De lo que entró con ese ajuste ya se vendió o se mandó una parte, así que ya no "
                            + "se puede deshacer. Cuenta «" + h.producto() + "» y haz un ajuste nuevo.");
                }
            }
            for (Parte p : partes) {
                inventario.registrar(c, h.productoId(), h.lugarId(), p.loteId(), "AJUSTE", p.cantidad().negate(), contrario,
                        quien.id(), DESHECHO);
            }
            if (h.cantidad().signum() > 0 && !h.almacen()) {
                reabastecimiento.revisar(c, h.lugarId(), h.productoId(), quien, dispositivoId);
            }
            String folio = guardarContrario(c, contrario, h.lugarId(), h.productoId(), h.motivo(), h.cantidad().negate(),
                    -h.costo(), DESHECHO, h.fecha(), quien);
            return bitacora.registrar(c, AccionBitacora.AJUSTE_INVENTARIO, quien, dispositivoId, "ajustes_inventario", contrario,
                    "Se deshizo el ajuste " + h.folio() + ": " + h.producto() + " en " + h.lugar() + " "
                            + (h.cantidad().signum() > 0 ? "−" : "+") + Cantidades.formatear(h.unidad(), h.cantidad().abs())
                            + " · " + Motivo.valueOf(h.motivo()).nombre(), folio);
        });
    }

    private String guardarContrario(Connection c, String id, String lugarId, String productoId, String motivo,
                                    BigDecimal cantidad, long costo, String nota, String fecha, Usuario quien)
            throws SQLException {
        String folio = bitacora.siguienteFolio(c, AccionBitacora.AJUSTE_INVENTARIO.prefijo(), dispositivoId);
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO ajustes_inventario (id, folio, sucursal_id, producto_id, motivo, cantidad, costo_centavos,
                                                documento, nota, usuario_id, fecha)
                VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?)""")) {
            ps.setString(1, id);
            ps.setString(2, folio);
            ps.setString(3, lugarId);
            ps.setString(4, productoId);
            ps.setString(5, motivo);
            ps.setBigDecimal(6, cantidad);
            ps.setLong(7, costo);
            ps.setString(8, nota);
            ps.setString(9, quien.id());
            ps.setString(10, fecha);
            ps.executeUpdate();
        }
        return folio;
    }

    /**
     * Deshace una merma que el chofer apuntó por error: la mercancía vuelve al camión, a las mismas entradas de donde salió.
     * La merma no se borra: queda un ajuste de «dañado» al revés y con su misma fecha, y la pérdida de ese día queda en cero.
     */
    public String deshacerMerma(String mermaId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "deshacer una merma");
        record Hecha(String folio, String lugarId, String lugar, String productoId, String producto, Unidad unidad,
                     BigDecimal cantidad, long costo, String fecha) {
        }
        record Parte(String loteId, BigDecimal cantidad) {
        }
        String contrario = contrario(mermaId);
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = folio(c, contrario);
            if (ya.isPresent()) {
                return ya.get();
            }
            Hecha h;
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT m.folio, m.sucursal_id, s.nombre, m.producto_id, p.nombre, p.unidad, m.cantidad, m.costo_centavos, m.fecha
                    FROM mermas m JOIN sucursales s ON s.id = m.sucursal_id JOIN productos p ON p.id = m.producto_id
                    WHERE m.id = ? AND s.tipo = 'RUTA'""")) {
                ps.setString(1, mermaId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw mermaSinLlegar();
                    }
                    h = new Hecha(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            Unidad.valueOf(rs.getString(6)), gramos(rs.getDouble(7)), rs.getLong(8), rs.getString(9));
                }
            }
            exigirSinRevisar(c, h.productoId(), h.producto(), h.lugarId(), h.fecha());
            List<Parte> partes = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT lote_id, cantidad FROM movimientos_inventario WHERE referencia_id = ? AND tipo = 'MERMA'""")) {
                ps.setString(1, mermaId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        partes.add(new Parte(rs.getString(1), gramos(rs.getDouble(2)).negate()));
                    }
                }
            }
            if (partes.stream().map(Parte::cantidad).reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(h.cantidad()) != 0) {
                throw mermaSinLlegar();
            }
            for (Parte p : partes) {
                inventario.registrar(c, h.productoId(), h.lugarId(), p.loteId(), "AJUSTE", p.cantidad(), contrario, quien.id(),
                        MERMA_DESHECHA);
            }
            String folio = guardarContrario(c, contrario, h.lugarId(), h.productoId(), Motivo.DANO.name(), h.cantidad(),
                    h.costo(), MERMA_DESHECHA, h.fecha(), quien);
            return bitacora.registrar(c, AccionBitacora.AJUSTE_INVENTARIO, quien, dispositivoId, "ajustes_inventario", contrario,
                    "Se deshizo la merma " + h.folio() + ": " + h.producto() + " en " + h.lugar() + " +"
                            + Cantidades.formatear(h.unidad(), h.cantidad()), folio);
        });
    }

    private static IllegalStateException mermaSinLlegar() {
        return new IllegalStateException("Esa merma todavía no llega completa a esta computadora. Espera a que se ponga al día "
                + "y vuelve a intentarlo.");
    }

    /** De estas mermas del camión, las que ya se deshicieron. */
    public Set<String> mermasDeshechas(Collection<String> mermaIds) {
        return database.con(c -> {
            Set<String> hechas = new HashSet<>();
            for (String id : mermaIds) {
                if (folio(c, contrario(id)).isPresent()) {
                    hechas.add(id);
                }
            }
            return hechas;
        });
    }

    private static IllegalStateException yaSeReviso(String producto) {
        return new IllegalStateException("Después se volvió a contar o a ajustar «" + producto + "», así que ya no se puede "
                + "deshacer. Si sobra o falta, corrígelo en «Ajustes de inventario».");
    }

    /**
     * Para deshacer un movimiento: si ese producto se contó o se ajustó ahí después, lo que hay ahora ya es lo correcto y
     * regresar algo lo descuadraría.
     */
    public static void exigirSinRevisar(Connection c, String productoId, String producto, String lugarId, String fecha)
            throws SQLException {
        if (seRevisoDespues(c, null, productoId, lugarId, fecha, false)) {
            throw yaSeReviso(producto);
        }
    }

    /** El número del ajuste que deshace a otro: sale del suyo, así se sabe cuál es sin guardar nada más. */
    private static String contrario(String ajusteId) {
        return UUID.nameUUIDFromBytes(("deshacer:" + ajusteId).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static BigDecimal gramos(double cantidad) {
        return BigDecimal.valueOf(cantidad).setScale(3, RoundingMode.HALF_UP);
    }

    /** Si ese producto se contó o se ajustó ahí después; lo que también se deshizo no cuenta. */
    public static boolean seRevisoDespues(Connection c, String ajusteId, String productoId, String lugarId, String fecha,
                                          boolean alContar) throws SQLException {
        Set<String> despues = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id FROM ajustes_inventario WHERE producto_id = ? AND sucursal_id = ? AND fecha >= ? AND id IS NOT ?
                  AND nota IS NOT 'Se deshizo una merma del camión'""")) {
            ps.setString(1, productoId);
            ps.setString(2, lugarId);
            ps.setString(3, fecha);
            ps.setString(4, ajusteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    despues.add(rs.getString(1));
                }
            }
        }
        Set<String> contrarios = despues.stream().map(AjusteService::contrario).collect(Collectors.toSet());
        if (despues.stream().anyMatch(id -> !contrarios.contains(id) && !despues.contains(contrario(id)))) {
            return true;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COUNT(*) FROM bitacora WHERE accion = 'CONTEO' AND entidad = ? AND entidad_id = ? AND fecha >= ?""")) {
            ps.setString(1, "conteo:" + lugarId);
            ps.setString(2, productoId);
            ps.setString(3, fecha);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1) > (alContar ? 1 : 0);
            }
        }
    }

    /** No se ajusta a mano lo que ya es una compra, surtido o devolución, ni dos veces el mismo documento. */
    private static void validarDocumento(Connection c, String documento, String ubicacionId, String productoId,
                                         Motivo motivo) throws SQLException {
        for (String[] t : new String[][]{{"compras", "una compra"}, {"surtidos", "un surtido"},
                {"devoluciones_venta", "una devolución de cliente"}, {"devoluciones_sucursal", "una devolución de sucursal"},
                {"devoluciones_proveedor", "una devolución a proveedor"}, {"transformaciones", "una transformación"}}) {
            // t[0] es fijo en el código, no viene de datos.
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + t[0] + " WHERE folio = ? COLLATE NOCASE")) {
                ps.setString(1, documento);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        throw new IllegalArgumentException("El documento " + documento + " ya está registrado como " + t[1]
                                + ": su efecto en el inventario ya se aplicó. No se ajusta a mano.");
                    }
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT folio, id FROM ajustes_inventario
                WHERE documento = ? COLLATE NOCASE AND sucursal_id = ? AND producto_id = ? AND motivo = ?""")) {
            ps.setString(1, documento);
            ps.setString(2, ubicacionId);
            ps.setString(3, productoId);
            ps.setString(4, motivo.name());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (folio(c, contrario(rs.getString(2))).isEmpty()) { // si se deshizo, se puede volver a hacer
                        throw new IllegalArgumentException("El documento " + documento + " ya se ajustó para este producto (folio "
                                + rs.getString(1) + ").");
                    }
                }
            }
        }
    }

    /** Ajustes del periodo en una ubicación (o en todas si es nula), sin los que se deshicieron. */
    public List<Ajuste> listar(String sucursalId, LocalDate desde, LocalDate hasta, Usuario quien) {
        if (sucursalId != null) {
            Permisos.exigirAlcance(quien, sucursalId, "ver los ajustes");
        } else {
            Permisos.exigirAdministrador(quien, "ver los ajustes de todas las ubicaciones");
        }
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT a.id, a.folio, a.fecha, a.sucursal_id, s.nombre, a.producto_id, p.nombre, p.unidad, a.motivo,
                           a.cantidad, a.costo_centavos, a.documento, a.nota, u.nombre_completo
                    FROM ajustes_inventario a
                    JOIN sucursales s ON s.id = a.sucursal_id
                    JOIN productos p ON p.id = a.producto_id
                    JOIN usuarios u ON u.id = a.usuario_id
                    WHERE a.fecha >= ? AND a.fecha < ? AND (? IS NULL OR a.sucursal_id = ?)
                      AND a.nota IS NOT 'Se deshizo una merma del camión'
                    ORDER BY a.fecha DESC""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, sucursalId);
                ps.setString(4, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Ajuste> lista = new ArrayList<>();
                    while (rs.next()) {
                        Unidad unidad = Unidad.valueOf(rs.getString(8));
                        lista.add(new Ajuste(rs.getString(1), rs.getString(2), Tiempo.leer(rs.getString(3)),
                                rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), unidad,
                                Motivo.valueOf(rs.getString(9)), unidad.normalizar(BigDecimal.valueOf(rs.getDouble(10))),
                                rs.getLong(11), rs.getString(12), rs.getString(13), rs.getString(14)));
                    }
                    // El que se deshizo y su contrario llevan la misma fecha: siempre vienen juntos.
                    Set<String> todos = lista.stream().map(Ajuste::id).collect(Collectors.toSet());
                    Set<String> contrarios = todos.stream().map(AjusteService::contrario).collect(Collectors.toSet());
                    lista.removeIf(a -> contrarios.contains(a.id()) || todos.contains(contrario(a.id())));
                    return lista;
                }
            }
        });
    }

    private static Optional<String> folio(Connection c, String id) throws SQLException {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Algo falló al guardar. Cierra esta ventana y vuelve a intentarlo.");
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT folio FROM ajustes_inventario WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }
}
