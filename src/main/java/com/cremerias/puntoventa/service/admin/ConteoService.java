package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Tiempo;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Qué conviene contar hoy en cada lugar: unos cuantos productos al día en vez de cerrar para contar todo. Lo que más se
 * vende toca cada semana, lo que no cuadró se revisa pronto y lo demás una vez al mes.
 */
public class ConteoService {

    /** Cuántos por día en cada lugar: se cuentan en unos minutos. */
    public static final int POR_DIA = 10;
    private static final int DIAS_VENTA = 28;
    private static final int CADA_SI_NO_CUADRO = 3;
    private static final int CADA_SI_SE_VENDE_MUCHO = 7;
    private static final int CADA_NORMAL = 30;

    /** Un producto que toca contar y por qué. */
    public record PorContar(ProductoCatalogo producto, BigDecimal existencia, String razon) {
    }

    private record Candidato(ProductoCatalogo producto, BigDecimal existencia, long movido, String razon, double urgencia) {
    }

    private final Database database;
    private final Clock reloj;
    private final String dispositivoId;
    private final ProductoRepository productos = new ProductoRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public ConteoService(Database database, Clock reloj, String dispositivoId) {
        this.database = database;
        this.reloj = reloj;
        this.dispositivoId = dispositivoId;
    }

    static String entidad(String lugarId) {
        return "conteo:" + lugarId;
    }

    /** Lo que falta contar hoy en ese lugar; vacío si ya se contó lo del día o nada lo necesita. */
    public List<PorContar> deHoy(Sucursal lugar, Usuario quien) {
        Permisos.exigirAdministrador(quien, "contar el inventario");
        LocalDate hoy = LocalDate.now(reloj);
        ZoneId zona = reloj.getZone();
        return database.con(c -> {
            // Solo lo que ya está ahí: lo que viene en camino no se puede contar.
            Map<String, BigDecimal> existencias = new com.cremerias.puntoventa.repository.LoteRepository()
                    .existenciasEnPiso(c, lugar.id());
            Map<String, Long> movido = new HashMap<>();
            leer(c, """
                    SELECT m.producto_id, SUM(-m.cantidad * MAX(l.costo_unitario_centavos, 1))
                    FROM movimientos_inventario m JOIN lotes l ON l.id = m.lote_id
                    WHERE m.sucursal_id = ? AND m.tipo IN ('VENTA', 'SURTIDO_SALIDA') AND m.fecha >= ?
                    GROUP BY m.producto_id""", rs -> movido.put(rs.getString(1), Math.round(rs.getDouble(2))), lugar.id(),
                    Tiempo.formatear(hoy.minusDays(DIAS_VENTA).atStartOfDay(zona).toInstant()));
            Map<String, Instant> contado = new HashMap<>();
            leer(c, "SELECT entidad_id, MAX(fecha) FROM bitacora WHERE entidad = ? AND accion = 'CONTEO' GROUP BY entidad_id",
                    rs -> contado.put(rs.getString(1), Tiempo.leer(rs.getString(2))), entidad(lugar.id()));
            Set<String> noCuadro = new HashSet<>();
            leer(c, """
                    SELECT producto_id, MAX(fecha) FROM (
                        SELECT producto_id, fecha FROM ajustes_inventario
                        WHERE sucursal_id = ? AND motivo IN ('FALTANTE', 'SOBRANTE')
                        GROUP BY producto_id, fecha HAVING ABS(SUM(cantidad)) > 0.0005) -- lo que se deshizo queda en cero
                    GROUP BY producto_id""", rs -> {
                Instant fecha = Tiempo.leer(rs.getString(2));
                contado.merge(rs.getString(1), fecha, (a, b) -> a.isAfter(b) ? a : b);
                // Un conteo posterior que sí cuadró ya lo deja tranquilo.
                if (ChronoUnit.MINUTES.between(fecha, contado.get(rs.getString(1))) < 2) {
                    noCuadro.add(rs.getString(1));
                }
            }, lugar.id());

            long yaHoy = contado.values().stream().filter(f -> !f.atZone(zona).toLocalDate().isBefore(hoy)).count();
            List<Long> ventas = movido.values().stream().filter(v -> v > 0).sorted(Comparator.reverseOrder()).toList();
            long mucho = ventas.isEmpty() ? Long.MAX_VALUE : ventas.get((ventas.size() - 1) / 5);
            List<Candidato> candidatos = new ArrayList<>();
            for (ProductoCatalogo p : productos.listar(c)) {
                BigDecimal existencia = p.unidad().normalizar(existencias.getOrDefault(p.id(), BigDecimal.ZERO));
                long venta = movido.getOrDefault(p.id(), 0L);
                if (existencia.signum() == 0 && (!p.activo() || venta <= 0)) {
                    continue;
                }
                Instant ultimo = contado.get(p.id());
                long dias = ultimo == null ? -1 : ChronoUnit.DAYS.between(ultimo.atZone(zona).toLocalDate(), hoy);
                boolean fallo = noCuadro.contains(p.id());
                int cada = fallo ? CADA_SI_NO_CUADRO : venta >= mucho ? CADA_SI_SE_VENDE_MUCHO : CADA_NORMAL;
                if (ultimo != null && dias < cada) {
                    continue;
                }
                String razon = fallo ? "La última vez no cuadró" : venta >= mucho ? "De lo que más se vende"
                        : ultimo == null ? "Nunca se ha contado" : "No se cuenta desde hace " + dias + " días";
                // Primero lo que no cuadró, luego lo que más se vende; lo nunca contado equivale a dos vueltas de atraso.
                double urgencia = (fallo ? 100 : venta >= mucho ? 10 : 0) + (ultimo == null ? 2 : (double) dias / cada);
                candidatos.add(new Candidato(p, existencia, venta, razon, urgencia));
            }
            return candidatos.stream()
                    .sorted(Comparator.comparingDouble(Candidato::urgencia).reversed()
                            .thenComparing(Comparator.comparingLong(Candidato::movido).reversed())
                            .thenComparing(x -> x.producto().nombre()))
                    .limit(Math.max(0, POR_DIA - yaHoy))
                    .map(x -> new PorContar(x.producto(), x.existencia(), x.razon())).toList();
        });
    }

    /** El instante en que se contó algo y lo último que esta computadora sabía entonces. */
    public record Momento(Instant cuando, long ultimo) {
    }

    public Momento momento() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(rowid), 0) FROM movimientos_inventario");
                 ResultSet rs = ps.executeQuery()) {
                return new Momento(reloj.instant(), rs.next() ? rs.getLong(1) : 0);
            }
        });
    }

    /**
     * Lo que se había vendido antes de contar pero llegó después, de una caja que estaba sin internet (negativo si
     * salió). Quien contó ya no lo vio en el anaquel: sin esto, al llegar la venta se restaba dos veces.
     */
    public BigDecimal llegoTarde(String productoId, String lugarId, Momento m) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COALESCE(SUM(milesimas), 0) FROM movimientos_inventario
                    WHERE producto_id = ? AND sucursal_id = ? AND rowid > ? AND fecha <= ?
                      AND tipo IN ('VENTA', 'CANCELACION_VENTA', 'DEVOLUCION_CLIENTE')""")) {
                ps.setString(1, productoId);
                ps.setString(2, lugarId);
                ps.setLong(3, m.ultimo());
                ps.setString(4, Tiempo.formatear(m.cuando()));
                try (ResultSet rs = ps.executeQuery()) {
                    return BigDecimal.valueOf(rs.next() ? rs.getLong(1) : 0, 3);
                }
            }
        });
    }

    /** Anota que se contó un producto, cuadre o no: así no vuelve a tocar mañana. */
    public void anotar(Sucursal lugar, ProductoCatalogo producto, BigDecimal contado, BigDecimal diferencia, Usuario quien) {
        Permisos.exigirAdministrador(quien, "contar el inventario");
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            return bitacora.registrar(c, AccionBitacora.CONTEO, quien, dispositivoId, entidad(lugar.id()),
                    producto.id(), producto.nombre() + " en " + lugar.nombre() + ": se contaron "
                            + Cantidades.formatear(producto.unidad(), contado) + (diferencia.signum() == 0 ? ", cuadra"
                            : (diferencia.signum() > 0 ? ", sobran " : ", faltan ")
                            + Cantidades.formatear(producto.unidad(), diferencia.abs())));
        });
    }

    private interface Fila {
        void leer(ResultSet rs) throws SQLException;
    }

    private static void leer(Connection c, String sql, Fila fila, String... valores) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < valores.length; i++) {
                ps.setString(i + 1, valores[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    fila.leer(rs);
                }
            }
        }
    }
}
