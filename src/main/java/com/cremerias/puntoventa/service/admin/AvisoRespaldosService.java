package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Avisa al administrador cuando una computadora lleva días sin poder hacer su respaldo. Cada caja lo anota en el
 * Historial, que ya viaja por la nube: así se ve desde la sede aunque la caja esté en otra tienda.
 */
public class AvisoRespaldosService {

    /** Una noche que falle no es noticia; tres días ya es un problema. */
    public static final int DIAS = 3;

    private static final Logger log = LoggerFactory.getLogger(AvisoRespaldosService.class);
    private static final String ENTIDAD = "respaldos";
    /** Mientras siga fallando se anota una vez al día. */
    private static final Duration REPETIR = Duration.ofHours(24);
    /** Una caja que ya no se usa deja de anotar: su aviso no se queda para siempre. */
    private static final Duration VIGENCIA = Duration.ofDays(7);

    /** Una computadora sin respaldos: de qué tienda es y qué hacer. */
    public record SinRespaldo(String caja, String sucursal, String detalle, Instant desde) {
    }

    private record Ultima(String accion, Instant fecha) {
    }

    private final Database database;
    private final Clock reloj;
    private final String dispositivoId;
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public AvisoRespaldosService(Database database, Clock reloj, String dispositivoId) {
        this.database = database;
        this.reloj = reloj;
        this.dispositivoId = dispositivoId;
    }

    /**
     * Esta computadora revisa sus respaldos: si ya son muchos días sin uno, lo anota; si volvió a respaldar, también.
     *
     * @param ultimo cuándo se hizo el último, o vacío si nunca se ha podido
     * @param causa  por qué falla y qué hacer
     */
    public void revisar(Optional<Instant> ultimo, String causa) {
        try {
            Instant ahora = reloj.instant();
            database.enTransaccion(c -> {
                Instant desde = ultimo.isPresent() ? ultimo.get() : instalada(c);
                long dias = desde == null ? 0 : Duration.between(desde, ahora).toDays();
                Ultima u = ultima(c);
                boolean fallaba = u != null && AccionBitacora.RESPALDO_FALLIDO.name().equals(u.accion());
                if (dias >= DIAS) {
                    if (!fallaba || Duration.between(u.fecha(), ahora).compareTo(REPETIR) >= 0) {
                        anotar(c, AccionBitacora.RESPALDO_FALLIDO, "Lleva " + dias + " días sin respaldo. " + causa, ahora);
                    }
                } else if (fallaba) {
                    anotar(c, AccionBitacora.RESPALDO_HECHO, "Ya volvió a hacer su respaldo", ahora);
                }
                return null;
            });
        } catch (RuntimeException e) {
            // Avisar no debe estorbar a la caja.
            log.warn("No se pudo revisar si los respaldos van al día", e);
        }
    }

    /** Las computadoras cuyo último aviso es que no pueden respaldar. */
    public List<SinRespaldo> pendientes() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT b.dispositivo_id, s.nombre, b.descripcion, b.fecha FROM bitacora b
                    LEFT JOIN sucursales s ON s.id = b.sucursal_id
                    WHERE b.entidad = ? AND b.accion = ? AND b.fecha >= ?
                      AND NOT EXISTS (SELECT 1 FROM bitacora n WHERE n.entidad = b.entidad AND n.entidad_id = b.entidad_id
                                      AND n.fecha > b.fecha)
                    ORDER BY s.nombre, b.dispositivo_id""")) {
                ps.setString(1, ENTIDAD);
                ps.setString(2, AccionBitacora.RESPALDO_FALLIDO.name());
                ps.setString(3, Tiempo.formatear(reloj.instant().minus(VIGENCIA)));
                try (ResultSet rs = ps.executeQuery()) {
                    List<SinRespaldo> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new SinRespaldo(DispositivoRepository.nombreCaja(rs.getString(1)), rs.getString(2),
                                rs.getString(3), Tiempo.leer(rs.getString(4))));
                    }
                    return lista;
                }
            }
        });
    }

    private void anotar(Connection c, AccionBitacora accion, String que, Instant ahora) throws SQLException {
        String folio = bitacora.siguienteFolio(c, accion.prefijo(), dispositivoId);
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO bitacora (id, folio, fecha, usuario_id, sucursal_id, dispositivo_id, accion, entidad,
                                      entidad_id, descripcion)
                VALUES (?, ?, ?, NULL, COALESCE(
                            (SELECT sucursal_id FROM turnos_caja WHERE dispositivo_id = ? ORDER BY abierto_en DESC LIMIT 1),
                            (SELECT sucursal_id FROM dispositivo WHERE id = ?)), ?, ?, ?, ?, ?)""")) {
            ps.setString(1, Ids.nuevo());
            ps.setString(2, folio);
            ps.setString(3, Tiempo.formatear(ahora));
            ps.setString(4, dispositivoId);
            ps.setString(5, dispositivoId);
            ps.setString(6, dispositivoId);
            ps.setString(7, accion.name());
            ps.setString(8, ENTIDAD);
            ps.setString(9, dispositivoId);
            ps.setString(10, que);
            ps.executeUpdate();
        }
    }

    private Ultima ultima(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT accion, fecha FROM bitacora WHERE entidad = ? AND entidad_id = ? ORDER BY fecha DESC LIMIT 1")) {
            ps.setString(1, ENTIDAD);
            ps.setString(2, dispositivoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Ultima(rs.getString(1), Tiempo.leer(rs.getString(2))) : null;
            }
        }
    }

    private Instant instalada(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT creado_en FROM dispositivo WHERE id = ?")) {
            ps.setString(1, dispositivoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Tiempo.leer(rs.getString(1)) : null;
            }
        }
    }
}
