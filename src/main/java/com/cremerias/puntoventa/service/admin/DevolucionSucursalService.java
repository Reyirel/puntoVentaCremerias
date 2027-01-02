package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.service.ReabastecimientoAutomatico;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.CaducidadRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.service.Peps;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Devolución de mercancía de una sucursal a la bodega. Sale de los lotes más antiguos de la sucursal;
 * lo vendible entra al almacén en un lote nuevo con el costo de origen y lo dañado o caducado queda
 * fuera del inventario vendible, valuado al costo. Opcionalmente se acredita a la sucursal el precio
 * interno de lo devuelto (lo que se le había cobrado por esa mercancía).
 */
public class DevolucionSucursalService {

    /** Cuánto regresa de un producto (unidad base) y en qué estado. */
    public record Linea(ProductoCatalogo producto, BigDecimal cantidad, EstadoProducto estado) {
    }

    public record Resumen(String id, String folio, Instant fecha, String sucursalId, String sucursal, String motivo,
                          long costoCentavos, long notaCreditoCentavos, int productos, String usuario, boolean sePuedeDeshacer) {
    }

    private final Database database;
    private final String dispositivoId;
    private final String almacenId;
    private final LoteRepository lotes = new LoteRepository();
    private final CaducidadRepository caducidades = new CaducidadRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    /** Si lo que salió deja al producto en su mínimo, se pide solo al almacén. */
    private final ReabastecimientoAutomatico reabastecimiento = new ReabastecimientoAutomatico();

    public DevolucionSucursalService(Database database, String dispositivoId, String almacenId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
        this.almacenId = almacenId;
    }

    /** Registra la devolución (idempotente por {@code id}). Devuelve el folio. */
    public String registrar(String id, Sucursal sucursal, List<Linea> lineas, String motivo, boolean acreditar,
                            Usuario quien) {
        Permisos.exigirAdministrador(quien, "recibir devoluciones de sucursales");
        String motivoLimpio = Permisos.exigirTexto(motivo, "Escribe el motivo de la devolución.");
        if (sucursal == null || sucursal.esAlmacen()) {
            throw new IllegalArgumentException("Elige la sucursal que devuelve.");
        }
        if (lineas == null || lineas.isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un producto.");
        }
        for (Linea l : lineas) {
            if (l.cantidad() == null || l.cantidad().signum() <= 0 || l.estado() == null) {
                throw new IllegalArgumentException("Indica cuánto regresa de " + l.producto().nombre() + " y en qué estado.");
            }
            Cantidades.exigirCompletas(l.producto().nombre(), l.producto().unidad(), l.cantidad());
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            return registrar(c, id, sucursal, lineas, motivoLimpio, acreditar, quien);
        });
    }

    /** Lo mismo dentro de una transacción ya abierta (el envío de una tienda a otra). */
    String registrar(Connection c, String id, Sucursal sucursal, List<Linea> lineas, String motivoLimpio, boolean acreditar,
                     Usuario quien) throws SQLException {
        return registrar(c, id, sucursal, lineas, motivoLimpio, acreditar, quien, new java.util.HashMap<>());
    }

    /** @param importes recibe lo que se le había cobrado a la tienda por cada producto que regresa */
    String registrar(Connection c, String id, Sucursal sucursal, List<Linea> lineas, String motivoLimpio, boolean acreditar,
                     Usuario quien, java.util.Map<String, Long> importes) throws SQLException {
        Optional<String> ya = CompraService.folioDe(c, "devoluciones_sucursal", id);
        if (ya.isPresent()) {
            return ya.get();
        }
        String folio = bitacora.siguienteFolio(c, AccionBitacora.DEVOLUCION_SUCURSAL.prefijo(), dispositivoId);
        long costoTotal = 0;
        long internoTotal = 0;
        List<Object[]> detalle = new ArrayList<>(); // {linea, cantidad, costo, loteDestino}
        List<String> textos = new ArrayList<>();
        for (Linea l : lineas) {
            BigDecimal cantidad = l.producto().unidad().normalizar(l.cantidad());
            List<Peps.Salida> salidas = salidas(c, sucursal, l, cantidad);
            long costo = 0;
            for (Peps.Salida s : salidas) {
                // Antes de registrar la salida: cuenta lo que quedaba sin cobrar hasta aquí.
                long cobrado = interno(c, s);
                inventario.registrar(c, l.producto().id(), sucursal.id(), s.lote().id(), "DEVOLUCION_SUCURSAL_SALIDA",
                        s.cantidad().negate(), id, quien.id(), motivoLimpio);
                costo += SurtidoService.costoSinEnvio(c, s.lote(), s.cantidad());
                internoTotal += cobrado;
                importes.merge(l.producto().id(), cobrado, Long::sum);
            }
            reabastecimiento.revisar(c, sucursal.id(), l.producto().id(), quien, dispositivoId);
            if (l.estado() == EstadoProducto.VENDIBLE) {
                // Una entrada por cada fecha de caducidad: juntas, todo quedaría con la más próxima.
                java.time.Instant entra = Tiempo.leer(Tiempo.ahora());
                for (var g : caducidades.porFecha(c, salidas, s -> s.lote().id())) {
                    BigDecimal suya = g.salidas().stream().map(Peps.Salida::cantidad).reduce(BigDecimal.ZERO, BigDecimal::add);
                    long suCosto = 0;
                    for (Peps.Salida s : g.salidas()) {
                        suCosto += SurtidoService.costoSinEnvio(c, s.lote(), s.cantidad());
                    }
                    long costoUnitario = BigDecimal.valueOf(suCosto).divide(suya, 0, RoundingMode.HALF_UP).longValueExact();
                    String loteDestino = lotes.insertar(c, folio, l.producto().id(), almacenId, "ENTRADA", id, suya,
                            costoUnitario, quien.id(), Tiempo.formatear(entra));
                    entra = entra.plusMillis(1);
                    if (g.caduca() != null) {
                        caducidades.poner(c, loteDestino, g.caduca(), quien.id());
                    }
                    inventario.registrar(c, l.producto().id(), almacenId, loteDestino, "DEVOLUCION_SUCURSAL_ENTRADA",
                            suya, id, quien.id(), "Devolución de " + sucursal.nombre());
                    detalle.add(new Object[]{l, suya, suCosto, loteDestino});
                }
            } else {
                detalle.add(new Object[]{l, cantidad, costo, null});
            }
            costoTotal += costo;
            textos.add(l.producto().nombre() + " " + Cantidades.formatear(l.producto().unidad(), cantidad)
                    + (l.estado() == EstadoProducto.VENDIBLE ? "" : " (" + l.estado().name().toLowerCase() + ")"));
        }
        long acreditado = 0;
        if (acreditar && internoTotal > 0) {
            acreditado = CreditoService.notaDeCredito(c, bitacora, dispositivoId, sucursal.id(), sucursal.nombre(),
                    CreditoService.Concepto.DEVOLUCION, internoTotal, null, id, "Devolución " + folio, quien);
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO devoluciones_sucursal (id, folio, sucursal_id, almacen_id, motivo, total_costo_centavos,
                                                   nota_credito_centavos, usuario_id, fecha)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, id);
            ps.setString(2, folio);
            ps.setString(3, sucursal.id());
            ps.setString(4, almacenId);
            ps.setString(5, motivoLimpio);
            ps.setLong(6, costoTotal);
            ps.setLong(7, acreditado);
            ps.setString(8, quien.id());
            ps.setString(9, Tiempo.ahora());
            ps.executeUpdate();
        }
        int renglon = 1;
        for (Object[] x : detalle) {
            Linea l = (Linea) x[0];
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO devolucion_sucursal_detalle (id, devolucion_id, renglon, producto_id, cantidad,
                                                             estado_producto, costo_centavos, lote_destino_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, Ids.nuevo());
                ps.setString(2, id);
                ps.setInt(3, renglon++);
                ps.setString(4, l.producto().id());
                ps.setBigDecimal(5, (BigDecimal) x[1]);
                ps.setString(6, l.estado().name());
                ps.setLong(7, (long) x[2]);
                ps.setString(8, (String) x[3]);
                ps.executeUpdate();
            }
        }
        return bitacora.registrar(c, AccionBitacora.DEVOLUCION_SUCURSAL, quien, dispositivoId, "devoluciones_sucursal",
                id, sucursal.nombre() + " devolvió " + String.join(", ", textos) + " (costo "
                        + Dinero.formatear(costoTotal) + (acreditado > 0 ? ", se acreditaron "
                        + Dinero.formatear(acreditado) : "") + ") · " + motivoLimpio, folio);
    }

    /** Lo que regresa en buen estado sale de lo que no ha caducado; lo caducado, de lo que ya caducó. */
    private static List<Peps.Salida> salidas(Connection c, Sucursal sucursal, Linea l, BigDecimal cantidad)
            throws SQLException {
        ProductoCatalogo p = l.producto();
        return switch (l.estado()) {
            case VENDIBLE -> {
                BigDecimal vigente = LoteRepository.sumar(new LoteRepository().paraVender(c, p.id(), sucursal.id()));
                BigDecimal caducado = LoteRepository.sumar(new LoteRepository().enPiso(c, p.id(), sucursal.id()))
                        .subtract(vigente);
                if (vigente.compareTo(cantidad) < 0 && caducado.signum() > 0) {
                    throw new IllegalStateException("No alcanza " + p.nombre() + " en buen estado: hay "
                            + Cantidades.formatear(p.unidad(), vigente.setScale(3, RoundingMode.HALF_UP)) + " y otros "
                            + Cantidades.formatear(p.unidad(), caducado.setScale(3, RoundingMode.HALF_UP))
                            + " ya caducaron.");
                }
                yield Peps.salidaVigente(c, p.id(), p.nombre(), p.unidad(), sucursal.id(), cantidad);
            }
            case CADUCADO -> Peps.salidaCaducadoPrimero(c, p.id(), p.nombre(), p.unidad(), sucursal.id(), cantidad);
            case DANADO -> Peps.salida(c, p.id(), p.nombre(), p.unidad(), sucursal.id(), cantidad, null);
        };
    }

    /**
     * Precio interno de lo que sale de un lote de la sucursal: la parte proporcional de lo que se le
     * cobró en el surtido que creó ese lote; si la tienda lo preparó con otro producto, la parte de lo que se le cobró
     * por aquel; si no vino de un surtido, su costo. Lo que otra tienda le mandó
     * sin pasarle la deuda, lo que ya tenía al empezar y lo que apareció de más en un conteo nunca se le cobró: no hay
     * nada que descontarle.
     */
    private static long interno(Connection c, Peps.Salida s) throws SQLException {
        return interno(c, s.lote().id(), s.lote().origen(), s.cantidad(), s.costoCentavos(), null);
    }

    /** @param conversionId si se usó para preparar otro producto, en cuál; nulo si sale ahora */
    private static long interno(Connection c, String loteId, String origen, BigDecimal toda, long costo,
                                String conversionId) throws SQLException {
        BigDecimal cantidad = toda.subtract(sinCobrar(c, loteId, toda, conversionId));
        if ("INICIAL".equals(origen) || cantidad.signum() <= 0) {
            return 0;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM movimientos_credito m
                                         WHERE m.surtido_id = d.surtido_id AND m.tipo = 'CARGO')
                            THEN COALESCE(d.importe_interno_centavos, d.costo_total_centavos) ELSE 0 END, d.cantidad
                FROM surtido_detalle d WHERE d.lote_destino_id = ?""")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return RecepcionSurtidoService.proporcion(rs.getLong(1), cantidad,
                            BigDecimal.valueOf(rs.getDouble(2)));
                }
            }
        }
        Optional<Long> convertido = convertido(c, loteId, cantidad);
        return convertido.isPresent() ? convertido.get() : RecepcionSurtidoService.proporcion(costo, cantidad, toda);
    }

    /**
     * Cuánto de lo que sale de una entrada nunca se le cobró a la tienda, porque apareció de más en un conteo. Lo que
     * apareció es lo primero que regresa: así, con lo que ya vendió, la tienda termina pagando justo lo que se le cobró.
     * Un sobrante que solo compensa un faltante anterior sí se había cobrado, aunque haya quedado en otra entrada: el
     * faltante sale de la más vieja y el sobrante entra a la más nueva. Las entradas que nunca se cobraron no cuentan.
     *
     * @param conversionId la conversión en que se usó, o nulo si sale ahora
     */
    private static BigDecimal sinCobrar(Connection c, String loteId, BigDecimal cantidad, String conversionId)
            throws SQLException {
        BigDecimal libre = BigDecimal.ZERO;
        record Salio(String loteId, BigDecimal cantidad, BigDecimal sinCobrar) {
        }
        List<Salio> salidas = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT m.tipo, m.cantidad, m.referencia_id, m.lote_id FROM movimientos_inventario m
                JOIN lotes l ON l.id = m.lote_id
                JOIN lotes este ON este.id = ? AND l.producto_id = este.producto_id AND l.sucursal_id = este.sucursal_id
                WHERE m.tipo IN ('AJUSTE', 'DEVOLUCION_SUCURSAL_SALIDA', 'TRANSFORMACION_SALIDA', 'CANCELACION_SURTIDO')
                  AND (l.id = este.id OR l.origen <> 'INICIAL' AND NOT EXISTS (
                          SELECT 1 FROM surtido_detalle d WHERE d.lote_destino_id = l.id AND NOT EXISTS (
                              SELECT 1 FROM movimientos_credito k WHERE k.surtido_id = d.surtido_id AND k.tipo = 'CARGO')))
                ORDER BY m.fecha, m.rowid""")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String suLote = rs.getString(4);
                    BigDecimal movio = BigDecimal.valueOf(rs.getDouble(2)).setScale(3, RoundingMode.HALF_UP);
                    if ("AJUSTE".equals(rs.getString(1))) {
                        libre = libre.add(movio);
                    } else if ("CANCELACION_SURTIDO".equals(rs.getString(1)) || movio.signum() > 0) {
                        // No llegó a la otra tienda, o se deshizo la conversión, y volvió aquí: queda como antes de salir.
                        for (int i = salidas.size() - 1; i >= 0; i--) {
                            if (salidas.get(i).loteId().equals(suLote) && salidas.get(i).cantidad().compareTo(movio) == 0) {
                                libre = libre.add(salidas.remove(i).sinCobrar());
                                break;
                            }
                        }
                    } else {
                        BigDecimal suya = libre.max(BigDecimal.ZERO).min(movio.negate());
                        if (conversionId != null && conversionId.equals(rs.getString(3)) && suLote.equals(loteId)) {
                            return suya;
                        }
                        libre = libre.subtract(suya);
                        salidas.add(new Salio(suLote, movio.negate(), suya));
                    }
                }
            }
        }
        return libre.max(BigDecimal.ZERO).min(cantidad);
    }

    /** Lo que se le había cobrado por lo que usó para preparar este lote; vacío si no salió de una conversión. */
    private static Optional<Long> convertido(Connection c, String loteId, BigDecimal cantidad) throws SQLException {
        record Usado(String loteId, String origen, BigDecimal cantidad, long costo, String conversionId) {
        }
        List<Usado> usados = new ArrayList<>();
        BigDecimal producido = BigDecimal.ZERO;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT l.id, l.origen, -m.cantidad, l.costo_unitario_centavos, t.cantidad_destino, t.id
                FROM transformaciones t
                JOIN movimientos_inventario m ON m.referencia_id = t.id AND m.tipo = 'TRANSFORMACION_SALIDA'
                JOIN lotes l ON l.id = m.lote_id
                WHERE t.lote_destino_id = ?""")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal usado = BigDecimal.valueOf(rs.getDouble(3));
                    usados.add(new Usado(rs.getString(1), rs.getString(2), usado, BigDecimal.valueOf(rs.getLong(4))
                            .multiply(usado).setScale(0, RoundingMode.HALF_UP).longValueExact(), rs.getString(6)));
                    producido = BigDecimal.valueOf(rs.getDouble(5));
                }
            }
        }
        if (usados.isEmpty()) {
            return Optional.empty();
        }
        long total = 0;
        for (Usado u : usados) {
            total += interno(c, u.loteId(), u.origen(), u.cantidad(), u.costo(), u.conversionId());
        }
        return Optional.of(RecepcionSurtidoService.proporcion(total, cantidad, producido));
    }

    /**
     * Una devolución anotada por error: la mercancía vuelve a la tienda y lo que se le descontó lo vuelve a deber. Solo lo que
     * regresó en buen estado y sigue completo en el almacén. Devuelve el folio.
     */
    public String deshacer(String id, Usuario quien) {
        Permisos.exigirAdministrador(quien, "deshacer la devolución de una sucursal");
        record Movio(String productoId, String producto, String lugarId, String loteId, String tipo, BigDecimal cantidad,
                     int vecesDelLote) {
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String folio;
            String fecha;
            String tiendaId;
            String tienda;
            long descontado;
            try (PreparedStatement ps = c.prepareStatement("SELECT d.folio, d.fecha, d.sucursal_id, s.nombre, d.nota_credito_centavos,"
                    + SE_PUEDE_DESHACER + "," + NO_DESHECHA
                    + " FROM devoluciones_sucursal d JOIN sucursales s ON s.id = d.sucursal_id WHERE d.id = ?")) {
                ps.setString(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalStateException("Esa devolución ya no existe.");
                    }
                    if (!rs.getBoolean(7)) {
                        throw new IllegalStateException("Esa devolución ya se había deshecho.");
                    }
                    if (!rs.getBoolean(6)) {
                        throw new IllegalStateException("Solo se deshace lo que regresó en buen estado al almacén.");
                    }
                    folio = rs.getString(1);
                    fecha = rs.getString(2);
                    tiendaId = rs.getString(3);
                    tienda = rs.getString(4);
                    descontado = rs.getLong(5);
                }
            }
            List<Movio> movio = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT m.producto_id, p.nombre, m.sucursal_id, m.lote_id, m.tipo, m.cantidad,
                           (SELECT COUNT(*) FROM movimientos_inventario q WHERE q.lote_id = m.lote_id)
                    FROM movimientos_inventario m JOIN productos p ON p.id = m.producto_id
                    WHERE m.referencia_id = ? AND m.tipo IN ('DEVOLUCION_SUCURSAL_SALIDA', 'DEVOLUCION_SUCURSAL_ENTRADA')
                    ORDER BY m.rowid DESC""")) {
                ps.setString(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        movio.add(new Movio(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                                BigDecimal.valueOf(rs.getDouble(6)).setScale(3, RoundingMode.HALF_UP), rs.getInt(7)));
                    }
                }
            }
            for (Movio m : movio) {
                if (m.cantidad().signum() > 0 && m.vecesDelLote() != 1) {
                    throw new IllegalStateException("De «" + m.producto() + "» que regresó ya se mandó, se usó o se ajustó algo, así "
                            + "que ya no se puede deshacer. Si la tienda lo necesita, mándaselo con un surtido.");
                }
                com.cremerias.puntoventa.service.AjusteService.exigirSinRevisar(c, m.productoId(), m.producto(), m.lugarId(), fecha);
            }
            for (Movio m : movio) {
                inventario.registrar(c, m.productoId(), m.lugarId(), m.loteId(), m.tipo(), m.cantidad().negate(), id, quien.id(),
                        "Se deshizo la devolución " + folio);
            }
            String nuevo = bitacora.siguienteFolio(c, AccionBitacora.DEVOLUCION_SUCURSAL.prefijo(), dispositivoId);
            if (descontado > 0) {
                CreditoService.insertarMovimiento(c, java.util.UUID.nameUUIDFromBytes(("deshacer:" + id)
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(), nuevo, tiendaId, "CARGO",
                        CreditoService.Concepto.DEVOLUCION.name(), descontado, null, id, "Se deshizo la devolución " + folio,
                        quien.id());
            }
            return bitacora.registrar(c, AccionBitacora.DEVOLUCION_SUCURSAL, quien, dispositivoId, "devoluciones_sucursal", id,
                    "Se deshizo la devolución " + folio + " de " + tienda + ": la mercancía volvió a la tienda"
                            + (descontado > 0 ? " y vuelve a deber " + Dinero.formatear(descontado) : ""), nuevo);
        });
    }

    /** Lo dañado o caducado ya se contó como pérdida, y lo que se mandó a otra tienda se arregla cancelando ese envío. */
    private static final String SE_PUEDE_DESHACER = " (d.motivo NOT LIKE '" + TrasladoService.SE_MANDO + "%' AND NOT EXISTS ("
            + "SELECT 1 FROM devolucion_sucursal_detalle y WHERE y.devolucion_id = d.id AND y.estado_producto <> 'VENDIBLE')) ";
    private static final String NO_DESHECHA = " NOT EXISTS (SELECT 1 FROM movimientos_inventario q WHERE q.referencia_id = d.id"
            + " AND q.tipo = 'DEVOLUCION_SUCURSAL_SALIDA' AND q.cantidad > 0) ";

    public List<Resumen> listar(LocalDate desde, LocalDate hasta, String sucursalId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver las devoluciones de sucursales");
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.id, d.folio, d.fecha, d.sucursal_id, s.nombre, d.motivo, d.total_costo_centavos,
                           d.nota_credito_centavos,
                           (SELECT COUNT(*) FROM devolucion_sucursal_detalle x WHERE x.devolucion_id = d.id),
                           u.nombre_completo, """ + SE_PUEDE_DESHACER + """
                    FROM devoluciones_sucursal d
                    JOIN sucursales s ON s.id = d.sucursal_id
                    JOIN usuarios u ON u.id = d.usuario_id
                    WHERE d.fecha >= ? AND d.fecha < ? AND (? IS NULL OR d.sucursal_id = ?) AND""" + NO_DESHECHA
                    + "ORDER BY d.fecha DESC")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, sucursalId);
                ps.setString(4, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Resumen> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new Resumen(rs.getString(1), rs.getString(2), Tiempo.leer(rs.getString(3)),
                                rs.getString(4), rs.getString(5), rs.getString(6), rs.getLong(7), rs.getLong(8),
                                rs.getInt(9), rs.getString(10), rs.getBoolean(11)));
                    }
                    return lista;
                }
            }
        });
    }
}
