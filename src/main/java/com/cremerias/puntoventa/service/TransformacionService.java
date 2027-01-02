package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.CaducidadRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Transformación de un producto en otro con existencia propia (p. ej. 5 kg de queso entero en 10
 * paquetes de 500 g). El origen sale de sus lotes más antiguos; el destino entra en un lote nuevo con
 * todo el costo del origen consumido (la merma del proceso queda dentro del costo del destino) y la
 * merma real queda registrada. Los movimientos de salida y de entrada apuntan a la transformación,
 * así se sabe de qué lotes salió cada lote nuevo. No se crea existencia sin su consumo.
 */
public class TransformacionService {

    /**
     * @param equivalencia unidades base del origen que lleva cada unidad base del destino
     *                     (un paquete de 500 g de un queso por kilo = 0.5)
     * @param merma        origen consumido que no quedó en el destino
     */
    public record Transformacion(String id, String folio, Instant fecha, String sucursalId, String sucursal,
                                 String origen, Unidad unidadOrigen, BigDecimal cantidadOrigen, String destino,
                                 Unidad unidadDestino, BigDecimal cantidadDestino, BigDecimal equivalencia,
                                 BigDecimal merma, long costoCentavos, long costoUnitarioDestino, String loteDestinoId,
                                 String nota, String usuario) {
    }

    private final Database database;
    private final String dispositivoId;
    private final LoteRepository lotes = new LoteRepository();
    private final CaducidadRepository caducidades = new CaducidadRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    /** Si lo que salió deja al producto en su mínimo, se pide solo al almacén. */
    private final ReabastecimientoAutomatico reabastecimiento = new ReabastecimientoAutomatico();

    public TransformacionService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Merma que resulta: lo consumido menos lo que lleva el producido. Negativa = se produjo más de lo posible. */
    public static BigDecimal merma(BigDecimal cantidadOrigen, BigDecimal cantidadDestino, BigDecimal equivalencia) {
        return cantidadOrigen.subtract(cantidadDestino.multiply(equivalencia)).setScale(3, RoundingMode.HALF_UP);
    }

    /**
     * Registra la transformación (idempotente por {@code id}). En una sucursal, el lote nuevo necesita
     * precio para cada presentación activa del destino ({@code preciosDestino}); en el almacén los
     * precios se fijan al surtir. Si sale de mercancía con distinta caducidad, se registra una por fecha: junta, todo lo
     * nuevo caducaría con la más próxima. Devuelve el (primer) folio.
     */
    public String registrar(String id, Sucursal ubicacion, ProductoCatalogo origen, BigDecimal cantidadOrigen,
                            ProductoCatalogo destino, BigDecimal cantidadDestino, BigDecimal equivalencia,
                            Map<String, Long> preciosDestino, String nota, Usuario quien) {
        if (ubicacion == null || origen == null || destino == null) {
            throw new IllegalArgumentException("Elige la ubicación, el producto de origen y el de destino.");
        }
        Permisos.exigirAdministrador(quien, "convertir un producto en otro"); // le pone precio a lo nuevo
        if (origen.id().equals(destino.id())) {
            throw new IllegalArgumentException("El origen y el destino deben ser productos distintos.");
        }
        if (cantidadOrigen == null || cantidadOrigen.signum() <= 0 || cantidadDestino == null
                || cantidadDestino.signum() <= 0) {
            throw new IllegalArgumentException("Las cantidades deben ser mayores a cero.");
        }
        if (equivalencia == null || equivalencia.signum() <= 0) {
            throw new IllegalArgumentException("Escribe cuánto lleva cada paquete.");
        }
        BigDecimal consumido = origen.unidad().normalizar(cantidadOrigen);
        BigDecimal producido = destino.unidad().normalizar(cantidadDestino);
        if (producido.compareTo(cantidadDestino.stripTrailingZeros()) != 0 && destino.unidad() == Unidad.PZA) {
            throw new IllegalArgumentException(destino.nombre() + " se cuenta por piezas: produce piezas enteras.");
        }
        BigDecimal merma = merma(consumido, producido, equivalencia);
        if (merma.signum() < 0) {
            throw new IllegalArgumentException("Con " + Cantidades.formatear(origen.unidad(), consumido) + " no alcanza para "
                    + Cantidades.formatear(destino.unidad(), producido) + " (se necesitan "
                    + Cantidades.formatear(origen.unidad(), producido.multiply(equivalencia)) + ").");
        }
        if (!ubicacion.esAlmacen()) {
            for (Presentacion p : destino.presentaciones()) {
                if (p.activo() && (preciosDestino == null || preciosDestino.get(p.id()) == null
                        || preciosDestino.get(p.id()) <= 0)) {
                    throw new IllegalArgumentException("Falta el precio de " + destino.nombre() + " · " + p.nombre() + ".");
                }
            }
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = folio(c, id);
            if (ya.isPresent()) {
                return ya.get();
            }
            // Sin lo caducado: si no, lo nuevo nacería caducado y no se podría vender.
            List<Peps.Salida> salidas = Peps.salidaVigente(c, origen.id(), origen.nombre(), origen.unidad(), ubicacion.id(),
                    consumido);
            String folio = null;
            Instant ahora = Instant.now();
            List<Parte> partes = porFecha(c, salidas, origen, consumido, destino, producido, merma);
            for (int i = 0; i < partes.size(); i++) {
                String suyo = anotar(c, i == 0 ? id : UUID.nameUUIDFromBytes((id + "|" + i).getBytes(StandardCharsets.UTF_8))
                        .toString(), ubicacion, origen, destino, equivalencia, partes.get(i), preciosDestino, nota, quien,
                        Tiempo.formatear(ahora.plusMillis(i)));
                folio = folio == null ? suyo : folio;
            }
            if (!ubicacion.esAlmacen()) {
                reabastecimiento.revisar(c, ubicacion.id(), origen.id(), quien, dispositivoId);
            }
            return folio;
        });
    }

    /** Lo que se convierte de una misma fecha de caducidad. */
    private record Parte(List<Peps.Salida> salidas, BigDecimal consumido, BigDecimal producido, BigDecimal merma) {
    }

    /**
     * Reparte lo producido entre las fechas de lo que salió, de la más próxima a la más lejana. La pieza que lleva de dos se
     * queda con la próxima. Lo que no alcanza ni para una pieza se junta con lo anterior.
     */
    private List<Parte> porFecha(Connection c, List<Peps.Salida> salidas, ProductoCatalogo origen, BigDecimal consumido,
                                 ProductoCatalogo destino, BigDecimal producido, BigDecimal merma) throws SQLException {
        var grupos = caducidades.porFecha(c, salidas, s -> s.lote().id());
        List<Parte> partes = new ArrayList<>();
        java.util.Deque<Peps.Salida> quedan = new java.util.ArrayDeque<>();
        grupos.forEach(g -> quedan.addAll(g.salidas()));
        BigDecimal saco = BigDecimal.ZERO;
        BigDecimal sacoHasta = BigDecimal.ZERO;
        BigDecimal hizo = BigDecimal.ZERO;
        BigDecimal perdio = BigDecimal.ZERO;
        for (int i = 0; i < grupos.size(); i++) {
            boolean ultimo = i == grupos.size() - 1;
            saco = grupos.get(i).salidas().stream().map(Peps.Salida::cantidad).reduce(saco, BigDecimal::add);
            BigDecimal lleva = ultimo ? producido : saco.multiply(producido).divide(consumido,
                    destino.unidad() == Unidad.PZA ? 0 : 3, RoundingMode.CEILING).min(producido);
            BigDecimal uso = ultimo ? consumido : lleva.multiply(consumido).divide(producido,
                    origen.unidad() == Unidad.PZA ? 0 : 3, RoundingMode.HALF_UP).min(consumido);
            boolean terminaTodo = lleva.compareTo(producido) == 0 || uso.compareTo(consumido) == 0;
            if (terminaTodo) {
                lleva = producido;
                uso = consumido;
            } else if (lleva.compareTo(hizo) <= 0 || uso.compareTo(sacoHasta) <= 0) {
                continue; // no alcanza para una más: va con la que sigue
            }
            BigDecimal mermaHasta = terminaTodo ? merma : merma.multiply(lleva).divide(producido, 3, RoundingMode.HALF_UP);
            partes.add(new Parte(tomar(quedan, uso.subtract(sacoHasta)), uso.subtract(sacoHasta), lleva.subtract(hizo),
                    mermaHasta.subtract(perdio)));
            sacoHasta = uso;
            hizo = lleva;
            perdio = mermaHasta;
            if (terminaTodo) {
                break;
            }
        }
        return partes;
    }

    /** Toma esa cantidad de lo que va saliendo; la entrada que se parte reparte también su costo, al centavo. */
    private static List<Peps.Salida> tomar(java.util.Deque<Peps.Salida> quedan, BigDecimal cantidad) {
        List<Peps.Salida> suyas = new ArrayList<>();
        BigDecimal falta = cantidad;
        while (falta.signum() > 0 && !quedan.isEmpty()) {
            Peps.Salida s = quedan.removeFirst();
            if (s.cantidad().compareTo(falta) <= 0) {
                suyas.add(s);
                falta = falta.subtract(s.cantidad());
                continue;
            }
            long costo = BigDecimal.valueOf(s.costoCentavos()).multiply(falta).divide(s.cantidad(), 0, RoundingMode.HALF_UP)
                    .longValueExact();
            suyas.add(new Peps.Salida(s.lote(), falta, costo));
            quedan.addFirst(new Peps.Salida(s.lote(), s.cantidad().subtract(falta), s.costoCentavos() - costo));
            falta = BigDecimal.ZERO;
        }
        return suyas;
    }

    private String anotar(Connection c, String id, Sucursal ubicacion, ProductoCatalogo origen, ProductoCatalogo destino,
                          BigDecimal equivalencia, Parte parte, Map<String, Long> preciosDestino, String nota, Usuario quien,
                          String ahora) throws SQLException {
        BigDecimal consumido = parte.consumido();
        BigDecimal producido = parte.producido();
        BigDecimal merma = parte.merma();
        String folio = bitacora.siguienteFolio(c, AccionBitacora.TRANSFORMACION.prefijo(), dispositivoId);
        long costo = 0;
        for (Peps.Salida s : parte.salidas()) {
            inventario.registrar(c, origen.id(), ubicacion.id(), s.lote().id(), "TRANSFORMACION_SALIDA",
                    s.cantidad().negate(), id, quien.id(), "Transformación " + folio);
            costo += s.costoCentavos();
        }
        long costoUnitario = BigDecimal.valueOf(costo).divide(producido, 0, RoundingMode.HALF_UP).longValueExact();
        String lote = lotes.insertar(c, folio, destino.id(), ubicacion.id(), "ENTRADA", id, producido, costoUnitario,
                quien.id(), ahora);
        if (!ubicacion.esAlmacen()) {
            for (Presentacion p : destino.presentaciones()) {
                if (p.activo()) {
                    lotes.insertarPrecio(c, lote, p.id(), preciosDestino.get(p.id()));
                }
            }
        }
        caducidades.heredar(c, lote, id, origen.id(), quien.id());
        caducidades.exigirHeredada(c, lote, destino.id(), destino.nombre());
        inventario.registrar(c, destino.id(), ubicacion.id(), lote, "TRANSFORMACION_ENTRADA", producido, id, quien.id(),
                "Transformación " + folio);
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO transformaciones (id, folio, sucursal_id, producto_origen_id, cantidad_origen,
                                              producto_destino_id, cantidad_destino, equivalencia, merma_origen,
                                              costo_origen_centavos, costo_unitario_destino_centavos,
                                              lote_destino_id, nota, usuario_id, fecha)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, id);
            ps.setString(2, folio);
            ps.setString(3, ubicacion.id());
            ps.setString(4, origen.id());
            ps.setBigDecimal(5, consumido);
            ps.setString(6, destino.id());
            ps.setBigDecimal(7, producido);
            ps.setBigDecimal(8, equivalencia);
            ps.setBigDecimal(9, merma);
            ps.setLong(10, costo);
            ps.setLong(11, costoUnitario);
            ps.setString(12, lote);
            ps.setString(13, nota == null || nota.isBlank() ? null : nota.strip());
            ps.setString(14, quien.id());
            ps.setString(15, Tiempo.ahora());
            ps.executeUpdate();
        }
        return bitacora.registrar(c, AccionBitacora.TRANSFORMACION, quien, dispositivoId, "transformaciones", id,
                "En " + ubicacion.nombre() + ": " + Cantidades.formatear(origen.unidad(), consumido) + " de "
                        + origen.nombre() + " → " + Cantidades.formatear(destino.unidad(), producido) + " de "
                        + destino.nombre() + " (costo " + Dinero.formatear(costo) + ", "
                        + Dinero.formatear(costoUnitario) + " c/u" + (merma.signum() > 0 ? ", merma "
                        + Cantidades.formatear(origen.unidad(), merma) : "") + ")", folio);
    }

    /** Regresa una conversión mal capturada a como estaba. Solo si lo nuevo sigue completo. Devuelve el folio. */
    public String deshacer(Transformacion t, Usuario quien) {
        Permisos.exigirAdministrador(quien, "deshacer una conversión");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            DeshacerConversion.aplicar(c, inventario, t.id(), t.loteDestinoId(), t.destino(), "Se deshizo " + t.folio(), quien);
            return bitacora.registrar(c, AccionBitacora.TRANSFORMACION, quien, dispositivoId, "transformaciones", t.id(),
                    "Se deshizo " + t.folio() + " en " + t.sucursal() + ": " + Cantidades.formatear(t.unidadDestino(),
                            t.cantidadDestino()) + " de " + t.destino() + " volvieron a ser " + Cantidades.formatear(
                            t.unidadOrigen(), t.cantidadOrigen()) + " de " + t.origen());
        });
    }

    public List<Transformacion> listar(String sucursalId, LocalDate desde, LocalDate hasta, Usuario quien) {
        if (sucursalId != null) {
            Permisos.exigirAlcance(quien, sucursalId, "ver las transformaciones");
        } else {
            Permisos.exigirAdministrador(quien, "ver las transformaciones de todas las ubicaciones");
        }
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT t.id, t.folio, t.fecha, t.sucursal_id, s.nombre, o.nombre, o.unidad, t.cantidad_origen,
                           d.nombre, d.unidad, t.cantidad_destino, t.equivalencia, t.merma_origen, t.costo_origen_centavos,
                           t.costo_unitario_destino_centavos, t.lote_destino_id, t.nota, u.nombre_completo
                    FROM transformaciones t
                    JOIN sucursales s ON s.id = t.sucursal_id
                    JOIN productos o ON o.id = t.producto_origen_id
                    JOIN productos d ON d.id = t.producto_destino_id
                    JOIN usuarios u ON u.id = t.usuario_id
                    WHERE t.fecha >= ? AND t.fecha < ? AND (? IS NULL OR t.sucursal_id = ?) AND NOT\s
                    """ + DeshacerConversion.DESHECHA.formatted("t.lote_destino_id") + " ORDER BY t.fecha DESC")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, sucursalId);
                ps.setString(4, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Transformacion> lista = new ArrayList<>();
                    while (rs.next()) {
                        Unidad uo = Unidad.valueOf(rs.getString(7));
                        Unidad ud = Unidad.valueOf(rs.getString(10));
                        lista.add(new Transformacion(rs.getString(1), rs.getString(2), Tiempo.leer(rs.getString(3)),
                                rs.getString(4), rs.getString(5), rs.getString(6), uo,
                                uo.normalizar(BigDecimal.valueOf(rs.getDouble(8))), rs.getString(9), ud,
                                ud.normalizar(BigDecimal.valueOf(rs.getDouble(11))),
                                BigDecimal.valueOf(rs.getDouble(12)).stripTrailingZeros(),
                                BigDecimal.valueOf(rs.getDouble(13)).setScale(3, RoundingMode.HALF_UP), rs.getLong(14),
                                rs.getLong(15), rs.getString(16), rs.getString(17), rs.getString(18)));
                    }
                    return lista;
                }
            }
        });
    }

    /** Lotes de origen de una transformación (de dónde salió el lote nuevo). */
    public List<String> lotesDeOrigen(String transformacionId) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT lote_id FROM movimientos_inventario
                    WHERE referencia_id = ? AND tipo = 'TRANSFORMACION_SALIDA' ORDER BY rowid""")) {
                ps.setString(1, transformacionId);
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

    private static Optional<String> folio(Connection c, String id) throws SQLException {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Algo falló al guardar. Cierra esta ventana y vuelve a intentarlo.");
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT folio FROM transformaciones WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }
}
