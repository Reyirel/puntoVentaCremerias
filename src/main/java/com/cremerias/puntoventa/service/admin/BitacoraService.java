package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.HistorialRepository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/** Consulta del historial de acciones con folio. */
public class BitacoraService {

    private final Database database;
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final HistorialRepository historial = new HistorialRepository();

    public BitacoraService(Database database) {
        this.database = database;
    }

    /** Todo lo que pasó, no solo lo que lleva folio. {@code grupo} y {@code sucursalId} nulos son «todo». */
    public List<HistorialRepository.Suceso> todo(LocalDate desde, LocalDate hasta, String texto,
                                                 HistorialRepository.Grupo grupo, String sucursalId, int limite) {
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> historial.buscar(c, desde.atStartOfDay(zona).toInstant(),
                hasta.plusDays(1).atStartOfDay(zona).toInstant(), texto, grupo, sucursalId, limite));
    }

    /**
     * Lo que se ve al abrir una acción.
     *
     * @param antes   cómo decía la vez anterior, solo en los cambios; nulo si no hay
     * @param despues lo demás que le pasó a lo mismo en el último año
     */
    public record Detalle(List<HistorialRepository.Llevaba> llevaba, String antes, List<BitacoraRepository.Registro> despues) {
    }

    public Detalle detalle(HistorialRepository.Suceso s) {
        boolean cambio = s.codigo().contains("EDITAD") || s.codigo().contains("ACTUALIZAD") || s.codigo().contains("GUARDADA");
        LocalDate hoy = LocalDate.now();
        return new Detalle(database.con(c -> historial.llevaba(c, s.entidad(), s.entidadId())),
                cambio && s.entidadId() != null && s.folio() != null ? database.con(c -> historial.comoEstaba(c, s.entidadId(),
                        s.folio().substring(0, s.folio().indexOf('-')), s.fecha())) : null,
                s.entidadId() == null ? List.of() : buscar(hoy.minusYears(1), hoy, s.entidadId(), null));
    }

    public List<BitacoraRepository.Registro> buscar(LocalDate desde, LocalDate hasta, String texto, String prefijo) {
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> bitacora.buscar(c, desde.atStartOfDay(zona).toInstant(),
                hasta.plusDays(1).atStartOfDay(zona).toInstant(), texto, prefijo, 2000));
    }
}
