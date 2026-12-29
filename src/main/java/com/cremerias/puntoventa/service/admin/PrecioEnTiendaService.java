package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.SyncOutboxRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Cambia el precio de lo que ya está en la tienda, sin esperar al siguiente surtido. Se cambia en todo lo
 * que le queda y en lo último que le llegó, que es de donde sale el precio cuando ya no queda nada y el
 * que se propone al volver a surtir. Las ventas hechas conservan el suyo.
 */
public class PrecioEnTiendaService {

    private final Database database;
    private final String dispositivoId;
    private final LoteRepository lotes = new LoteRepository();
    private final SyncOutboxRepository outbox = new SyncOutboxRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public PrecioEnTiendaService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Lo más caro que costó lo que les queda a esas sucursales, por unidad base; 0 si no les queda nada. */
    public long costoMayor(String productoId, List<Sucursal> sucursales) {
        return database.con(c -> {
            long mayor = 0;
            for (Sucursal s : sucursales) {
                for (LoteRepository.Lote l : lotes.deProducto(c, productoId, s.id())) {
                    if (l.existencia().signum() > 0) {
                        mayor = Math.max(mayor, l.costoUnitarioCentavos());
                    }
                }
            }
            return mayor;
        });
    }

    /**
     * @param precios presentación → precio nuevo en centavos; solo las que cambian
     * @param motivo  por qué cambia; queda en la bitácora junto con quién lo hizo
     * @return las sucursales donde sí cambió algo (las que nunca lo han recibido no tienen precio que cambiar)
     */
    public List<Sucursal> cambiar(ProductoCatalogo producto, List<Sucursal> sucursales, Map<String, Long> precios,
                                  String motivo, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cambiar precios");
        exigirMotivo(motivo);
        if (precios.isEmpty() || sucursales.isEmpty()) {
            throw new IllegalArgumentException("Escribe el precio nuevo.");
        }
        if (precios.values().stream().anyMatch(p -> p == null || p <= 0)) {
            throw new IllegalArgumentException("El precio debe ser mayor a cero.");
        }
        return database.enTransaccionInmediata(c -> {
            Permisos.exigirVigente(c, quien);
            List<Sucursal> cambiadas = new ArrayList<>();
            for (Sucursal s : sucursales) {
                if (cambiar(c, producto, s, precios, motivo, quien)) {
                    cambiadas.add(s);
                }
            }
            return cambiadas;
        });
    }

    static void exigirMotivo(String motivo) {
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("Escribe por qué cambia el precio.");
        }
    }

    /** Igual, dentro de la transacción de quien llama. @return si había algo que cambiar */
    boolean cambiar(Connection c, ProductoCatalogo producto, Sucursal s, Map<String, Long> precios, String motivo,
                    Usuario quien)
            throws SQLException {
        List<String> hechos = new ArrayList<>();
        for (Presentacion p : producto.presentaciones()) {
            Long nuevo = precios.get(p.id());
            TreeSet<Long> antes = nuevo == null ? new TreeSet<>() : cambiar(c, producto.id(), s.id(), p.id(), nuevo);
            if (!antes.isEmpty()) {
                hechos.add(p.nombreClaro() + " de " + String.join(" y ", antes.stream().map(Dinero::formatear).toList())
                        + " a " + Dinero.formatear(nuevo));
            }
        }
        if (hechos.isEmpty()) {
            return false;
        }
        bitacora.registrar(c, AccionBitacora.PRECIO_EN_TIENDA, quien, dispositivoId, "productos",
                producto.id(), producto.nombre() + " en " + s.nombre() + ": " + String.join(", ", hechos) + ". Motivo: " + motivo.strip());
        return true;
    }

    /** @return los precios que tenía y dejaron de valer; vacío si no había nada que cambiar. */
    private TreeSet<Long> cambiar(Connection c, String productoId, String sucursalId, String presentacionId, long nuevo)
            throws SQLException {
        record Fila(String id, long precio, String cambiado, boolean queda) {
        }
        List<Fila> filas = new ArrayList<>();
        for (LoteRepository.Lote l : lotes.deProducto(c, productoId, sucursalId)) {
            try (PreparedStatement ps = c.prepareStatement("SELECT id, precio_centavos, cambiado_en FROM lote_precios "
                    + "WHERE lote_id = ? AND presentacion_id = ?")) {
                ps.setString(1, l.id());
                ps.setString(2, presentacionId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        filas.add(new Fila(rs.getString(1), rs.getLong(2), rs.getString(3), l.existencia().signum() > 0));
                    }
                }
            }
        }
        TreeSet<Long> antes = new TreeSet<>();
        for (int i = 0; i < filas.size(); i++) {
            Fila f = filas.get(i);
            if (f.precio() == nuevo || !f.queda() && i < filas.size() - 1) {
                continue;
            }
            // Siempre después del cambio anterior, aunque el reloj de esta computadora esté atrasado: en
            // la nube gana el más nuevo.
            Instant ahora = Tiempo.leer(Tiempo.ahora());
            Instant anterior = Tiempo.leer(f.cambiado());
            String cuando = Tiempo.formatear(anterior != null && !ahora.isAfter(anterior) ? anterior.plusMillis(1) : ahora);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE lote_precios SET precio_centavos = ?, cambiado_en = ? WHERE id = ?")) {
                ps.setLong(1, nuevo);
                ps.setString(2, cuando);
                ps.setString(3, f.id());
                ps.executeUpdate();
            }
            outbox.encolar(c, "lote_precios", f.id(), Tiempo.ahora());
            antes.add(f.precio());
        }
        return antes;
    }
}
