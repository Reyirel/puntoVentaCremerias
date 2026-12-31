package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Cómo le fue al negocio en un día y a cada cajero en el mes, con los números que de verdad se preguntan. */
public class ResumenDiaService {

    private static final Locale MX = Locale.forLanguageTag("es-MX");
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", MX);
    private static final DateTimeFormatter NOMBRE_DIA = DateTimeFormatter.ofPattern("EEEE", MX);

    /** Una sucursal en un día; {@code ventas} ya sin lo que se devolvió. {@code antes}: lo que vendió el mismo día de la semana pasada. */
    public record Tienda(String nombre, long ventas, int tickets, int canceladas, int cortes, long diferencia,
                         int abiertas, long antes) {
    }

    /** Un cajero en un periodo. {@code faltantes} y {@code sobrantes} son la suma de sus cortes. */
    public record Persona(long ventas, int tickets, int canceladas, int cortes, int descuadres, long faltantes,
                          long sobrantes) {
    }

    /** Lo que vendieron los choferes con su teléfono: va aparte, no es de ninguna caja. */
    public record Camiones(long ventas, int tickets) {
    }

    private final Database database;

    public ResumenDiaService(Database database) {
        this.database = database;
    }

    public List<Tienda> tiendas(LocalDate dia) {
        String desde = inicio(dia);
        String hasta = inicio(dia.plusDays(1));
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT s.nombre,
                      (SELECT COALESCE(SUM(total_centavos), 0) FROM ventas v WHERE v.sucursal_id = s.id
                         AND v.estado = 'COMPLETADA' AND v.fecha >= ?1 AND v.fecha < ?2)
                      - (SELECT COALESCE(SUM(reembolso_centavos), 0) FROM devoluciones_venta d WHERE d.sucursal_id = s.id
                         AND d.fecha >= ?1 AND d.fecha < ?2),
                      (SELECT COUNT(*) FROM ventas v WHERE v.sucursal_id = s.id
                         AND v.estado = 'COMPLETADA' AND v.fecha >= ?1 AND v.fecha < ?2),
                      (SELECT COUNT(*) FROM ventas v WHERE v.sucursal_id = s.id
                         AND v.estado = 'CANCELADA' AND v.fecha >= ?1 AND v.fecha < ?2),
                      (SELECT COUNT(*) FROM turnos_caja t WHERE t.sucursal_id = s.id
                         AND t.estado = 'CERRADO' AND t.cerrado_en >= ?1 AND t.cerrado_en < ?2),
                      (SELECT COALESCE(SUM(t.diferencia_centavos), 0) FROM turnos_caja t WHERE t.sucursal_id = s.id
                         AND t.estado = 'CERRADO' AND t.cerrado_en >= ?1 AND t.cerrado_en < ?2),
                      (SELECT COUNT(*) FROM turnos_caja t WHERE t.sucursal_id = s.id
                         AND t.abierto_en < ?2 AND (t.estado = 'ABIERTO' OR t.cerrado_en >= ?2)),
                      (SELECT COALESCE(SUM(total_centavos), 0) FROM ventas v WHERE v.sucursal_id = s.id
                         AND v.estado = 'COMPLETADA' AND v.fecha >= ?3 AND v.fecha < ?4)
                      - (SELECT COALESCE(SUM(reembolso_centavos), 0) FROM devoluciones_venta d WHERE d.sucursal_id = s.id
                         AND d.fecha >= ?3 AND d.fecha < ?4)
                    FROM sucursales s
                    WHERE s.es_almacen = 0 AND s.activo = 1 AND s.eliminado_en IS NULL AND s.tipo <> 'RUTA'
                    ORDER BY s.nombre COLLATE NOCASE""")) {
                ps.setString(1, desde);
                ps.setString(2, hasta);
                ps.setString(3, inicio(dia.minusDays(7)));
                ps.setString(4, inicio(dia.minusDays(6)));
                try (ResultSet rs = ps.executeQuery()) {
                    List<Tienda> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new Tienda(rs.getString(1), rs.getLong(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                                rs.getLong(6), rs.getInt(7), rs.getLong(8)));
                    }
                    lista.sort(java.util.Comparator.comparing(Tienda::nombre, com.cremerias.puntoventa.util.Orden.NOMBRES));
                    return lista;
                }
            }
        });
    }

    public Camiones camiones(LocalDate desde, LocalDate hasta) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(SUM(total_centavos), 0), COUNT(*)"
                    + " FROM ruta_ventas WHERE estado = 'COMPLETADA' AND fecha >= ? AND fecha < ?")) {
                ps.setString(1, inicio(desde));
                ps.setString(2, inicio(hasta.plusDays(1)));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return new Camiones(rs.getLong(1), rs.getInt(2));
                }
            }
        });
    }

    public Persona persona(String usuarioId, LocalDate desde, LocalDate hasta) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT v.total - r.devuelto, v.tickets, v.canceladas, t.cortes, t.descuadres, t.faltantes, t.sobrantes FROM
                      (SELECT COALESCE(SUM(CASE WHEN estado = 'COMPLETADA' THEN total_centavos END), 0) AS total,
                              COALESCE(SUM(estado = 'COMPLETADA'), 0) AS tickets,
                              COALESCE(SUM(estado = 'CANCELADA'), 0) AS canceladas
                       FROM ventas WHERE usuario_id = ?1 AND fecha >= ?2 AND fecha < ?3) v,
                      (SELECT COUNT(*) AS cortes, COALESCE(SUM(diferencia_centavos <> 0), 0) AS descuadres,
                              COALESCE(-SUM(MIN(diferencia_centavos, 0)), 0) AS faltantes,
                              COALESCE(SUM(MAX(diferencia_centavos, 0)), 0) AS sobrantes
                       FROM turnos_caja WHERE usuario_id = ?1 AND estado = 'CERRADO'
                         AND cerrado_en >= ?2 AND cerrado_en < ?3) t,
                      (SELECT COALESCE(SUM(d.reembolso_centavos), 0) AS devuelto
                       FROM devoluciones_venta d JOIN ventas x ON x.id = d.venta_id
                       WHERE x.usuario_id = ?1 AND d.fecha >= ?2 AND d.fecha < ?3) r""")) {
                ps.setString(1, usuarioId);
                ps.setString(2, inicio(desde));
                ps.setString(3, inicio(hasta.plusDays(1)));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return new Persona(rs.getLong(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                            rs.getLong(6), rs.getLong(7));
                }
            }
        });
    }

    private static String inicio(LocalDate dia) {
        return Tiempo.formatear(dia.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    /** Lo mismo, y al final lo de los camiones si vendieron algo. */
    public static String texto(LocalDate dia, List<Tienda> tiendas, boolean terminado, Camiones camiones) {
        return texto(dia, tiendas, terminado) + (camiones.tickets() == 0 ? "" : "\n\n*Camiones* (aparte del total): "
                + Dinero.formatear(camiones.ventas()) + " en " + EnPalabras.plural(camiones.tickets(), "venta", "ventas"));
    }

    private static boolean sinMovimiento(Tienda t) {
        return t.tickets() == 0 && t.canceladas() == 0 && t.cortes() == 0 && t.abiertas() == 0;
    }

    /** El resumen como se manda por mensaje. {@code terminado}: si el día todavía corre no se compara. */
    public static String texto(LocalDate dia, List<Tienda> tiendas, boolean terminado) {
        long total = tiendas.stream().mapToLong(Tienda::ventas).sum();
        long antes = tiendas.stream().mapToLong(Tienda::antes).sum();
        StringBuilder s = new StringBuilder("*").append(terminado ? "Ventas del " : "Ventas de hoy, ").append(DIA.format(dia))
                .append("*\n").append("Total: *").append(Dinero.formatear(total)).append("*");
        if (terminado && antes > 0) {
            long cambio = Math.round((total - antes) * 100.0 / antes);
            s.append(cambio == 0 ? " (igual que el " : " (" + Math.abs(cambio) + " % " + (cambio > 0 ? "más" : "menos") + " que el ")
                    .append(NOMBRE_DIA.format(dia)).append(" pasado)");
        }
        // Con decenas de tiendas, un renglón por cada una que no vendió hacía el mensaje larguísimo: van juntas y arriba.
        List<String> sinVentas = tiendas.stream().filter(ResumenDiaService::sinMovimiento).map(Tienda::nombre).toList();
        if (!sinVentas.isEmpty()) {
            s.append("\n\nSin ventas").append(sinVentas.size() > 3 ? " (" + sinVentas.size() + " tiendas)" : "").append(": ")
                    .append(String.join(", ", sinVentas));
        }
        for (Tienda t : tiendas) {
            if (sinMovimiento(t)) {
                continue;
            }
            s.append("\n\n*").append(t.nombre()).append("*: ").append(Dinero.formatear(t.ventas())).append(" en ")
                    .append(EnPalabras.plural(t.tickets(), "venta", "ventas"));
            if (t.cortes() > 0) {
                s.append(t.diferencia() == 0 ? "\n✓ La caja cuadró"
                        : t.diferencia() < 0 ? "\n⚠ Faltaron " + Dinero.formatear(-t.diferencia()) + " en caja"
                        : "\n⚠ Sobraron " + Dinero.formatear(t.diferencia()) + " en caja");
            }
            if (t.abiertas() > 0) {
                s.append("\n").append(t.abiertas() == 1 ? "Falta 1 corte de caja" : "Faltan " + t.abiertas() + " cortes de caja");
            }
            if (t.canceladas() > 0) {
                s.append("\n").append(EnPalabras.plural(t.canceladas(), "venta cancelada", "ventas canceladas"));
            }
        }
        return s.toString();
    }
}
