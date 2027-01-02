package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Combustible de cada camión. El rendimiento de una carga son los kilómetros desde la carga anterior de ese camión
 * entre los litros que se le pusieron.
 */
public class CombustibleService {

    /** Fuera de esto no hay gasolina ni diésel: es un error al escribir. */
    private static final long LITRO_BARATO = 1_200;
    private static final long LITRO_CARO = 4_500;
    private static final int SALTO_KM = 5_000;

    /**
     * @param id         nulo al registrarla
     * @param recorridos kilómetros desde la carga anterior del camión; nulo en la primera
     */
    public record Carga(String id, String folio, LocalDate fecha, String vehiculoId, String vehiculo, int kilometraje,
                        BigDecimal litros, long importeCentavos, String responsable, Integer recorridos) {

        /** Kilómetros por litro, o nulo si es la primera carga. */
        public BigDecimal rendimiento() {
            return recorridos == null || recorridos <= 0 ? null
                    : BigDecimal.valueOf(recorridos).divide(litros, 1, RoundingMode.HALF_UP);
        }
    }

    private final Database database;
    private final String dispositivoId;
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public CombustibleService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Todas las cargas, la más reciente primero. */
    public List<Carga> listar(Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver el combustible");
        return database.con(c -> {
            List<Carga> lista = new ArrayList<>();
            Map<String, Integer> anterior = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT id, folio, fecha, vehiculo_id, vehiculo, kilometraje, litros, importe_centavos, responsable
                    FROM cargas_combustible WHERE eliminado_en IS NULL ORDER BY fecha, kilometraje, creado_en""");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int km = rs.getInt(6);
                    Integer antes = anterior.put(rs.getString(4), km);
                    lista.add(new Carga(rs.getString(1), rs.getString(2), LocalDate.parse(rs.getString(3)),
                            rs.getString(4), rs.getString(5), km,
                            BigDecimal.valueOf(rs.getDouble(7)).stripTrailingZeros(), rs.getLong(8), rs.getString(9),
                            antes == null ? null : km - antes));
                }
            }
            Collections.reverse(lista);
            return lista;
        });
    }

    /** Registra o corrige una carga. Devuelve su folio. */
    public String guardar(Carga g, Usuario quien) {
        Permisos.exigirAdministrador(quien, "anotar combustible");
        validar(g, listar(quien));
        boolean nueva = g.id() == null;
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String folio = bitacora.siguienteFolio(c, AccionBitacora.COMBUSTIBLE.prefijo(), dispositivoId);
            String id = nueva ? Ids.nuevo() : g.id();
            String ahora = Tiempo.ahora();
            try (PreparedStatement ps = c.prepareStatement(nueva ? """
                    INSERT INTO cargas_combustible (fecha, vehiculo_id, vehiculo, kilometraje, litros, importe_centavos,
                                                    responsable, actualizado_en, id, folio, usuario_id, creado_en)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""" : """
                    UPDATE cargas_combustible SET fecha = ?, vehiculo_id = ?, vehiculo = ?, kilometraje = ?, litros = ?,
                           importe_centavos = ?, responsable = ?, actualizado_en = ? WHERE id = ?""")) {
                ps.setString(1, g.fecha().toString());
                ps.setString(2, g.vehiculoId());
                ps.setString(3, g.vehiculo());
                ps.setInt(4, g.kilometraje());
                ps.setBigDecimal(5, g.litros());
                ps.setLong(6, g.importeCentavos());
                ps.setString(7, g.responsable().strip());
                ps.setString(8, ahora);
                ps.setString(9, id);
                if (nueva) {
                    ps.setString(10, folio);
                    ps.setString(11, quien.id());
                    ps.setString(12, ahora);
                }
                ps.executeUpdate();
            }
            bitacora.registrar(c, AccionBitacora.COMBUSTIBLE, quien, dispositivoId, "cargas_combustible", id,
                    (nueva ? "" : "Corregida: ") + descripcion(g), folio);
            return nueva ? folio : g.folio();
        });
    }

    public String eliminar(Carga g, Usuario quien) {
        return marcar(g, quien, true);
    }

    /** «Deshacer» justo después de eliminar. */
    public String restaurar(Carga g, Usuario quien) {
        return marcar(g, quien, false);
    }

    private String marcar(Carga g, Usuario quien, boolean eliminada) {
        Permisos.exigirAdministrador(quien, "anotar combustible");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE cargas_combustible SET eliminado_en = ?, actualizado_en = ? WHERE id = ?")) {
                String ahora = Tiempo.ahora();
                ps.setString(1, eliminada ? ahora : null);
                ps.setString(2, ahora);
                ps.setString(3, g.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.COMBUSTIBLE, quien, dispositivoId, "cargas_combustible", g.id(),
                    (eliminada ? "Eliminada: " : "Se deshizo la eliminación: ") + descripcion(g));
        });
    }

    private static String descripcion(Carga g) {
        return g.vehiculo() + ", " + g.litros().stripTrailingZeros().toPlainString() + " L por "
                + Dinero.formatear(g.importeCentavos()) + " a los " + g.kilometraje() + " km";
    }

    private static void validar(Carga g, List<Carga> todas) {
        if (g.vehiculoId() == null || g.vehiculo() == null || g.vehiculo().isBlank()) {
            throw new IllegalArgumentException("Elige el camión.");
        }
        if (g.fecha() == null || g.fecha().isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La fecha debe ser hoy o antes.");
        }
        if (g.kilometraje() <= 0) {
            throw new IllegalArgumentException("Escribe el kilometraje.");
        }
        if (g.litros() == null || g.litros().signum() <= 0 || g.litros().compareTo(BigDecimal.valueOf(1000)) > 0) {
            throw new IllegalArgumentException("Revisa los litros: deben ser más de 0 y no pasar de 1,000.");
        }
        if (g.importeCentavos() <= 0) {
            throw new IllegalArgumentException("Escribe cuánto se pagó.");
        }
        if (g.responsable() == null || g.responsable().isBlank()) {
            throw new IllegalArgumentException("Escribe quién cargó.");
        }
        // El kilometraje solo sube: uno que no cuadra con las otras cargas del camión es un error de dedo.
        for (Carga otra : todas) {
            if (!otra.vehiculoId().equals(g.vehiculoId()) || otra.id().equals(g.id())) {
                continue;
            }
            if (otra.fecha().isBefore(g.fecha()) && otra.kilometraje() > g.kilometraje()
                    || otra.fecha().isAfter(g.fecha()) && otra.kilometraje() < g.kilometraje()) {
                throw new IllegalArgumentException("Revisa el kilometraje: el " + EnPalabras.fecha(otra.fecha())
                        + " ese camión tenía " + String.format(java.util.Locale.US, "%,d", otra.kilometraje()) + " km.");
            }
        }
    }

    /**
     * Lo que casi siempre es un número de más o de menos: litros e importe que no cuadran, o un kilometraje que brinca.
     *
     * @param ultimoKm lo último que se supo del camión, o null
     */
    public static Optional<String> raro(Carga g, Integer ultimoKm) {
        long porLitro = BigDecimal.valueOf(g.importeCentavos()).divide(g.litros(), 0, java.math.RoundingMode.HALF_UP).longValue();
        if (porLitro < LITRO_BARATO || porLitro > LITRO_CARO) {
            return Optional.of("Con esos litros y ese importe, el litro sale en " + Dinero.formatear(porLitro)
                    + ". Revisa que no falte ni sobre un número.");
        }
        if (ultimoKm != null && ultimoKm > 0 && g.kilometraje() - ultimoKm > SALTO_KM) {
            return Optional.of("Son " + String.format("%,d", g.kilometraje() - ultimoKm) + " km más que la última vez ("
                    + String.format("%,d", ultimoKm) + "). Revísalo en el tablero.");
        }
        return Optional.empty();
    }
}
