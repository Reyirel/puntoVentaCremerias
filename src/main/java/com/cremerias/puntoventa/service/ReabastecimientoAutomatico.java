package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.util.Cantidades;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Cuando la existencia de un producto en una sucursal llega a su mínimo se genera una orden
 * de reabastecimiento por (máximo − existencia), que le llega al administrador.
 */
public class ReabastecimientoAutomatico {

    private static final Logger log = LoggerFactory.getLogger(ReabastecimientoAutomatico.class);

    private final OrdenRepository ordenes = new OrdenRepository();
    private final LoteRepository lotes = new LoteRepository();
    private final com.cremerias.puntoventa.repository.SuspensionRepository suspensiones =
            new com.cremerias.puntoventa.repository.SuspensionRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    /** @return el folio de la orden generada, o {@code null} si no hizo falta. */
    public String revisar(Connection c, String sucursalId, String productoId, Usuario usuario, String dispositivoId)
            throws SQLException {
        return revisar(c, sucursalId, productoId, usuario, dispositivoId, false);
    }

    /** Se le mandó menos de lo que pidió y el resto se le queda pedido, aunque ya haya pasado de su mínimo. */
    public String dejarPedido(Connection c, String sucursalId, String productoId, Usuario usuario, String dispositivoId)
            throws SQLException {
        return revisar(c, sucursalId, productoId, usuario, dispositivoId, true);
    }

    /**
     * Se le mandó menos de lo que pidió y el resto ya no se le va a mandar. Queda anotado como un pedido rechazado, con su
     * motivo: así no se vuelve a pedir solo hasta que salga mercancía de la tienda o se cambie su mínimo.
     */
    public void descartar(Connection c, String sucursalId, String productoId, String motivo, Usuario usuario,
                          String dispositivoId) throws SQLException {
        dejarPedido(c, sucursalId, productoId, usuario, dispositivoId);
        for (String id : ordenes.pendientesDe(c, sucursalId, java.util.List.of(productoId))) {
            ordenes.resolver(c, id, "RECHAZADA", usuario.id(), motivo, null);
            String[] datos = nombreYUnidad(c, productoId, sucursalId);
            bitacora.registrar(c, AccionBitacora.ORDEN_RECHAZADA, usuario, dispositivoId, "ordenes_reabastecimiento", id,
                    "Se mandó menos " + datos[0] + " a " + datos[2] + " y lo demás ya no se manda: " + motivo);
        }
    }

    private String revisar(Connection c, String sucursalId, String productoId, Usuario usuario, String dispositivoId,
                           boolean aunqueTenga) throws SQLException {
        var limite = ordenes.limite(c, sucursalId, productoId);
        if (limite.isEmpty() || limite.get().maximo().signum() <= 0) {
            return null;
        }
        if (!seVendeHoy(c, productoId) || suspensiones.suspendido(c, sucursalId, productoId)) {
            return null;
        }
        BigDecimal existencia = lotes.existenciaVigente(c, productoId, sucursalId);
        if (ordenes.hayPendiente(c, sucursalId, productoId)) {
            return null;
        }
        if (!aunqueTenga && (existencia.compareTo(limite.get().minimo()) > 0
                || ordenes.sigueRechazado(c, sucursalId, productoId))) {
            return null;
        }
        BigDecimal sugerida = limite.get().maximo().subtract(existencia.max(BigDecimal.ZERO));
        if (sugerida.signum() <= 0) {
            return null;
        }
        String folio = bitacora.siguienteFolio(c, AccionBitacora.ORDEN_GENERADA.prefijo(), dispositivoId);
        String id = ordenes.insertar(c, folio, sucursalId, productoId, existencia, limite.get(), sugerida);
        String[] datos = nombreYUnidad(c, productoId, sucursalId);
        Unidad unidad = Unidad.valueOf(datos[1]);
        bitacora.registrar(c, AccionBitacora.ORDEN_GENERADA, usuario, dispositivoId, "ordenes_reabastecimiento", id,
                datos[0] + " en " + datos[2] + ": quedan " + Cantidades.formatear(unidad, existencia)
                        + " (mínimo " + Cantidades.formatear(unidad, limite.get().minimo()) + "). "
                        + (aunqueTenga ? "Se le mandó una parte; quedan pedidos " : "Se piden ")
                        + Cantidades.formatear(unidad, sugerida) + ".", folio);
        log.info("Orden de reabastecimiento {} generada", folio);
        return folio;
    }

    /** Lo deshabilitado o fuera de su temporada no se pide: llegaría cuando ya nadie lo compra. */
    private static boolean seVendeHoy(Connection c, String productoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT 1 FROM productos WHERE id = ?1 AND activo = 1 AND eliminado_en IS NULL
                  AND (disponibilidad <> 'TEMPORADA' OR temporada_desde IS NULL OR temporada_fin IS NULL
                       OR ?2 BETWEEN temporada_desde AND temporada_fin)""")) {
            ps.setString(1, productoId);
            ps.setString(2, java.time.LocalDate.now().toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Revisa todos los productos con límites de una sucursal (ej. al guardar mínimos y máximos). */
    public int revisarSucursal(Connection c, String sucursalId, Usuario usuario, String dispositivoId)
            throws SQLException {
        int generadas = 0;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT producto_id FROM limites_sucursal WHERE sucursal_id = ?")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                java.util.List<String> productos = new java.util.ArrayList<>();
                while (rs.next()) {
                    productos.add(rs.getString(1));
                }
                for (String productoId : productos) {
                    if (revisar(c, sucursalId, productoId, usuario, dispositivoId) != null) {
                        generadas++;
                    }
                }
            }
        }
        return generadas;
    }

    private static String[] nombreYUnidad(Connection c, String productoId, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT p.nombre, p.unidad, (SELECT nombre FROM sucursales WHERE id = ?)
                FROM productos p WHERE p.id = ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, productoId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new String[]{rs.getString(1), rs.getString(2), rs.getString(3)};
            }
        }
    }
}
