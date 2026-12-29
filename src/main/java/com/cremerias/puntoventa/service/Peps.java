package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.util.Cantidades;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Salidas por lote, primero el más antiguo (PEPS), con su costo. Lo usan los documentos que sacan
 * mercancía de una ubicación (ajustes, transformaciones, devoluciones).
 */
public final class Peps {

    /** Parte de una salida tomada de un lote. */
    public record Salida(LoteRepository.Lote lote, BigDecimal cantidad, long costoCentavos) {
    }

    private static final LoteRepository LOTES = new LoteRepository();

    private Peps() {
    }

    /**
     * Toma la cantidad (unidad base) de los lotes más antiguos de la ubicación, o solo del lote
     * indicado. Falla si no alcanza.
     */
    public static List<Salida> salida(Connection c, String productoId, String nombre, Unidad unidad, String ubicacionId,
                                      BigDecimal cantidad, String loteId) throws SQLException {
        // Lo que viene en camino todavía no está ahí: no puede faltar, salir ni regresarse.
        return salida(LOTES.enPiso(c, productoId, ubicacionId), nombre, unidad, cantidad, loteId, BigDecimal.ZERO);
    }

    /** Lo mismo, sin tomar lo que ya caducó (lo que se va a vender o a mandar a una tienda). */
    public static List<Salida> salidaVigente(Connection c, String productoId, String nombre, Unidad unidad,
                                             String ubicacionId, BigDecimal cantidad) throws SQLException {
        List<LoteRepository.Lote> vigentes = LOTES.paraVender(c, productoId, ubicacionId);
        BigDecimal caducado = suma(LOTES.enPiso(c, productoId, ubicacionId)).subtract(suma(vigentes));
        return salida(vigentes, nombre, unidad, cantidad, null, caducado);
    }

    /** Lo mismo, empezando por lo que ya caducó (lo que se saca justo por eso). */
    public static List<Salida> salidaCaducadoPrimero(Connection c, String productoId, String nombre, Unidad unidad,
                                                     String ubicacionId, BigDecimal cantidad) throws SQLException {
        return salida(caducadoPrimero(c, LOTES.enPiso(c, productoId, ubicacionId)), nombre, unidad, cantidad, null,
                BigDecimal.ZERO);
    }

    /** Las mismas entradas en su orden, pero las que ya caducaron van antes. */
    public static List<LoteRepository.Lote> caducadoPrimero(Connection c, List<LoteRepository.Lote> lotes) throws SQLException {
        List<LoteRepository.Lote> primero = new ArrayList<>();
        List<LoteRepository.Lote> despues = new ArrayList<>();
        for (LoteRepository.Lote lote : lotes) {
            (caduco(c, lote.id()) ? primero : despues).add(lote);
        }
        primero.addAll(despues);
        return primero;
    }

    private static BigDecimal suma(List<LoteRepository.Lote> lotes) {
        return lotes.stream().map(l -> l.existencia().max(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** @param caducado lo que está ahí pero no se puede tomar: se dice, para que cuadre con el inventario */
    private static List<Salida> salida(List<LoteRepository.Lote> lotes, String nombre, Unidad unidad, BigDecimal cantidad,
                                       String loteId, BigDecimal caducado) {
        if (loteId != null) {
            lotes = lotes.stream().filter(l -> l.id().equals(loteId)).toList();
            if (lotes.isEmpty()) {
                throw new IllegalArgumentException("El lote elegido no es de " + nombre + " en esta ubicación.");
            }
        }
        List<Salida> salidas = new ArrayList<>();
        BigDecimal restante = cantidad;
        BigDecimal disponible = BigDecimal.ZERO;
        for (LoteRepository.Lote lote : lotes) {
            if (lote.existencia().signum() <= 0) {
                continue;
            }
            disponible = disponible.add(lote.existencia());
            if (restante.signum() <= 0) {
                continue;
            }
            BigDecimal toma = lote.existencia().min(restante);
            salidas.add(new Salida(lote, toma, lote.costoDe(toma)));
            restante = restante.subtract(toma);
        }
        if (restante.signum() > 0) {
            throw new IllegalStateException("No hay suficiente " + nombre + ": hay "
                    + Cantidades.formatear(unidad, disponible.setScale(3, RoundingMode.HALF_UP))
                    + (caducado.signum() > 0 ? ". Lo que ya caducó (" + Cantidades.formatear(unidad,
                    caducado.setScale(3, RoundingMode.HALF_UP)) + ") no cuenta" : "") + ".");
        }
        return salidas;
    }

    /**
     * Lote donde entra mercancía que aparece (sobrante, devolución vendible): el elegido, o el más
     * reciente de la ubicación que ya tenga precio (en sucursal un lote sin precio no se vendería); en el
     * almacén, el más reciente.
     */
    public static Optional<LoteRepository.Lote> loteDeEntrada(Connection c, String productoId, String ubicacionId,
                                                              String loteId, boolean conPrecio) throws SQLException {
        List<LoteRepository.Lote> lotes = LOTES.deProducto(c, productoId, ubicacionId);
        if (loteId != null) {
            return lotes.stream().filter(l -> l.id().equals(loteId)).findFirst();
        }
        // En uno que se pueda vender: ni en camino ni caducado. Si solo queda uno caducado, ahí.
        LoteRepository.Lote caducado = null;
        for (int i = lotes.size() - 1; i >= 0; i--) {
            LoteRepository.Lote lote = lotes.get(i);
            if (conPrecio && !tienePrecio(c, lote.id()) || hay(c, "SELECT 1 FROM lotes l WHERE l.id = ? AND "
                    + LoteRepository.EN_CAMINO, lote.id())) {
                continue;
            }
            if (!caduco(c, lote.id())) {
                return Optional.of(lote);
            }
            if (caducado == null) {
                caducado = lote;
            }
        }
        return Optional.ofNullable(caducado);
    }

    private static boolean caduco(Connection c, String loteId) throws SQLException {
        return hay(c, "SELECT 1 FROM caducidades_lote WHERE id = ? AND caduca_el < " + com.cremerias.puntoventa.util.FechaSql.hoy() + "", loteId);
    }

    private static boolean tienePrecio(Connection c, String loteId) throws SQLException {
        return hay(c, "SELECT 1 FROM lote_precios WHERE lote_id = ? LIMIT 1", loteId);
    }

    private static boolean hay(Connection c, String sql, String loteId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Si la ubicación es el almacén central. */
    public static boolean esAlmacen(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT es_almacen FROM sucursales WHERE id = ?")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        }
    }
}
