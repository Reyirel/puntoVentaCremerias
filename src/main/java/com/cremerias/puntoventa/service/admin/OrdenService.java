package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.OrdenRepository;

import java.util.List;

/**
 * Órdenes de reabastecimiento que generan las sucursales al llegar a su mínimo.
 * Se aprueban surtiéndolas ({@link SurtidoService#registrar}) o se rechazan.
 */
public class OrdenService {

    private final Database database;
    private final String dispositivoId;
    private final OrdenRepository ordenes = new OrdenRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public OrdenService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    public List<OrdenRepository.Orden> pendientes() {
        // Todos: con un tope se perdían los más viejos, que son los que más llevan esperando.
        return database.con(c -> ordenes.listar(c, "PENDIENTE", -1));
    }

    public List<OrdenRepository.Orden> atendidas() {
        return database.con(c -> ordenes.listar(c, null, 2000));
    }

    public int contarPendientes() {
        return database.con(ordenes::contarPendientes);
    }

    /** Los pedidos que un surtido de esos productos a esa tienda va a atender. */
    public List<String> pendientesDe(String sucursalId, java.util.Collection<String> productos) {
        return database.con(c -> ordenes.pendientesDe(c, sucursalId, productos));
    }

    /** Todos nacieron en esta computadora y no han subido: nadie más los pudo atender. */
    public boolean sinSubir(List<String> ids) {
        return database.con(c -> {
            for (String id : ids) {
                try (var ps = c.prepareStatement("""
                        SELECT 1 FROM ordenes_reabastecimiento o JOIN sync_outbox b
                          ON b.tabla = 'ordenes_reabastecimiento' AND b.registro_id = o.id AND b.enviado_en IS NULL
                        WHERE o.id = ? AND o.sincronizado_en IS NULL""")) {
                    ps.setString(1, id);
                    try (var rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            return false;
                        }
                    }
                }
            }
            return true;
        });
    }

    public String rechazar(OrdenRepository.Orden orden, String motivo, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cerrar pedidos");
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("Escribe el motivo del rechazo.");
        }
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            ordenes.resolver(c, orden.id(), "RECHAZADA", quien.id(), motivo.strip(), null);
            return bitacora.registrar(c, AccionBitacora.ORDEN_RECHAZADA, quien, dispositivoId,
                    "ordenes_reabastecimiento", orden.id(), "Orden " + orden.folio() + " de " + orden.sucursal()
                            + " (" + orden.producto() + "): " + motivo.strip());
        });
    }
}
