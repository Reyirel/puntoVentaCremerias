package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.CaducidadRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Qué mercancía está por caducar, en el almacén y en las tiendas. */
public class CaducidadService {

    /** Con cuántos días de anticipación avisa Inicio. */
    public static final int DIAS_DE_AVISO = 7;

    /** Mercancía que todavía hay de una entrada. {@code caduca} es nulo si no se anotó. */
    public record Entrada(String loteId, String folio, String productoId, String producto, Unidad unidad,
                          String lugarId, String lugar, BigDecimal cantidad, long costoCentavos, Instant ingreso,
                          LocalDate caduca) {

        /** Días que le quedan; negativo si ya caducó y nulo si no tiene fecha. */
        public Long dias(LocalDate hoy) {
            return caduca == null ? null : ChronoUnit.DAYS.between(hoy, caduca);
        }
    }

    private final Database database;
    private final CaducidadRepository caducidades = new CaducidadRepository();

    private final String dispositivoId;
    private final com.cremerias.puntoventa.repository.BitacoraRepository bitacora =
            new com.cremerias.puntoventa.repository.BitacoraRepository();

    CaducidadService(Database database, String dispositivoId) {
        this.dispositivoId = dispositivoId;
        this.database = database;
    }

    /** Todo lo que hay, primero lo que caduca antes y al final lo que no tiene fecha. */
    public List<Entrada> listar(Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver las caducidades");
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT l.id, l.folio, p.id, p.nombre, p.unidad, s.id, s.nombre, e.existencia,
                           ROUND(e.existencia * l.costo_exacto), l.fecha_ingreso, k.caduca_el
                    FROM v_lotes l
                    JOIN v_existencias_lote e ON e.lote_id = l.id
                    JOIN productos p ON p.id = l.producto_id
                    JOIN sucursales s ON s.id = l.sucursal_id
                    LEFT JOIN caducidades_lote k ON k.id = l.id
                    WHERE e.existencia > 0 AND p.eliminado_en IS NULL AND s.eliminado_en IS NULL
                    ORDER BY k.caduca_el IS NULL, k.caduca_el, p.nombre COLLATE NOCASE, l.fecha_ingreso""");
                 ResultSet rs = ps.executeQuery()) {
                List<Entrada> lista = new ArrayList<>();
                while (rs.next()) {
                    BigDecimal cantidad = BigDecimal.valueOf(rs.getDouble(8)).setScale(3, java.math.RoundingMode.HALF_UP);
                    String caduca = rs.getString(11);
                    lista.add(new Entrada(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            Unidad.valueOf(rs.getString(5)), rs.getString(6), rs.getString(7), cantidad,
                            rs.getLong(9), Tiempo.leer(rs.getString(10)),
                            caduca == null ? null : LocalDate.parse(caduca)));
                }
                return lista;
            }
        });
    }

    /** Cuántas entradas ya caducaron o caducan en los próximos {@code dias}. */
    public int porCaducar(Usuario quien, LocalDate hoy, int dias) {
        return (int) listar(quien).stream().filter(e -> e.caduca() != null && !e.caduca().isAfter(hoy.plusDays(dias))).count();
    }

    /** Los productos que no entran sin fecha de caducidad. */
    public java.util.Set<String> obligatorios() {
        return database.con(caducidades::obligatorios);
    }

    public void pedirSiempre(Usuario quien, String productoId, boolean pedir) {
        Permisos.exigirAdministrador(quien, "decidir qué lleva fecha de caducidad");
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            if (caducidades.obligatorios(c).contains(productoId) == pedir) {
                return null; // al guardar un producto siempre se pasa por aquí: sin cambio no se anota nada
            }
            caducidades.pedirSiempre(c, productoId, pedir, quien.id());
            bitacora.registrar(c, com.cremerias.puntoventa.model.AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos",
                    productoId, dato(c, "SELECT nombre FROM productos WHERE id = ?", productoId)
                            + (pedir ? ": ahora siempre pide fecha de caducidad" : ": ya no pide fecha de caducidad"));
            return null;
        });
    }

    /** @param caduca {@code null} para quitarle la fecha */
    public void poner(Usuario quien, String loteId, LocalDate caduca) {
        Permisos.exigirAdministrador(quien, "anotar cuándo caduca");
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            if (caduca == null) {
                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT p.id, p.nombre FROM lotes l JOIN productos p ON p.id = l.producto_id WHERE l.id = ?""")) {
                    ps.setString(1, loteId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && caducidades.obligatorios(c).contains(rs.getString(1))) {
                            throw new IllegalArgumentException(rs.getString(2) + " siempre lleva fecha: cámbiala, pero no se "
                                    + "puede quitar.");
                        }
                    }
                }
            }
            String antes = dato(c, "SELECT caduca_el FROM caducidades_lote WHERE id = ?", loteId);
            caducidades.poner(c, loteId, caduca, quien.id());
            if (!java.util.Objects.equals(antes, caduca == null ? null : caduca.toString())) {
                bitacora.registrar(c, com.cremerias.puntoventa.model.AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId,
                        "productos", dato(c, "SELECT producto_id FROM lotes WHERE id = ?", loteId),
                        dato(c, "SELECT p.nombre || ' en ' || s.nombre FROM lotes l JOIN productos p ON p.id = l.producto_id"
                                + " JOIN sucursales s ON s.id = l.sucursal_id WHERE l.id = ?", loteId)
                                + (caduca == null ? ": se le quitó la fecha de caducidad" : ": caduca el " + FECHA.format(caduca))
                                + (antes == null ? "" : " (antes " + FECHA.format(LocalDate.parse(antes)) + ")"));
            }
            return null;
        });
    }

    private static final java.time.format.DateTimeFormatter FECHA = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static String dato(java.sql.Connection c, String sql, String id) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }
}
