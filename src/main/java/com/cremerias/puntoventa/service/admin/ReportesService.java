package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Gasto;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.IndicadoresRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Reportes de la sede principal: comparar con el año o el mes pasado, lo que se vende a mayoreo y cómo cerrará
 * el mes. Solo son de las tiendas: lo que venden los camiones no está en esta base.
 */
public class ReportesService {

    /** Lo que el negocio quiere crecer cada año. */
    public static final int CRECIMIENTO_ANUAL = 25;
    /** Cuatro semanas completas: cada día de la semana pesa lo mismo. */
    static final int DIAS_DE_MUESTRA = 28;
    /** Con menos días de venta el cálculo del cierre es muy aproximado. */
    static final int DIAS_CONFIABLES = 7;

    /** Contra qué se compara el mes. */
    public enum Contra {
        ANIO_PASADO, MES_PASADO
    }

    /**
     * Un mes de una sucursal contra otro. {@code antes} llega al mismo día y hora que {@code ahora};
     * {@code antesCompleto} es todo aquel mes.
     */
    public record Comparacion(Sucursal sucursal, long ahora, long antes, long antesCompleto, BigDecimal gramosAhora,
                              BigDecimal gramosAntes) {

        /** Cuánto cambió la venta en porcentaje; {@code null} si antes no hubo ventas. */
        public Double cambioPct() {
            return antes <= 0 ? null : (ahora - antes) * 100.0 / antes;
        }

        public Double cambioKilosPct() {
            return gramosAntes.signum() <= 0 ? null
                    : (gramosAhora.doubleValue() - gramosAntes.doubleValue()) * 100.0 / gramosAntes.doubleValue();
        }

        /** Lo que habría que vender en todo el mes para crecer {@link #CRECIMIENTO_ANUAL} %. */
        public long metaCrecimiento() {
            return Math.round(antesCompleto * (100 + CRECIMIENTO_ANUAL) / 100.0);
        }
    }

    /**
     * Un producto vendido a precio de mayoreo, ya sin lo que regresó el cliente.
     *
     * @param ganancia  {@code null} si parte de la mercancía entró sin costo
     * @param descuento lo que se dejó de cobrar por no venderlo a precio normal
     */
    public record Mayoreo(String productoId, String producto, Unidad unidad, int tickets, BigDecimal cantidad,
                          long importe, long descuento, Long ganancia) {
    }

    /** @param ventaTotal lo que se vendió en total (mayoreo y menudeo), para saber qué parte es mayoreo */
    public record ReporteMayoreo(List<Mayoreo> productos, long ventaTotal) {
        public long importe() {
            return productos.stream().mapToLong(Mayoreo::importe).sum();
        }
    }

    /**
     * Cómo terminará el mes si se sigue vendiendo igual.
     *
     * @param dias           días de venta en que se basa el cálculo (hasta 28)
     * @param gastosPorPagar gastos fijos del mes pasado que todavía no se registran en este
     * @param nominaPorPagar lo que falta capturar de las semanas del mes, a lo último que cobró cada quien
     * @param margen         parte de cada peso vendido que es ganancia (0.25 = 25 %)
     */
    public record Cierre(Sucursal sucursal, int dias, long vendido, long venta, long ganancia, long gastos,
                         long gastosPorPagar, long nomina, long nominaPorPagar, long mermas, double margen,
                         int diasRestantes) {

        /** Lo que quedará al terminar el mes; negativo si no alcanza. */
        public long queda() {
            return ganancia - gastos - gastosPorPagar - nomina - nominaPorPagar - mermas;
        }

        /** Una tienda sin nómina capturada: el resultado se ve mejor de lo que es. */
        public boolean sinSueldos() {
            return !sucursal.esAlmacen() && nomina + nominaPorPagar == 0;
        }

        public boolean pocosDias() {
            return !sucursal.esAlmacen() && dias < DIAS_CONFIABLES;
        }

        /** Cuánto más hay que vender cada día que falta para no perder; {@code null} si no hace falta o no se sabe. */
        public Long ventaExtraPorDia() {
            return queda() >= 0 || margen <= 0 || diasRestantes <= 0 ? null
                    : (long) Math.ceil(-queda() / margen / diasRestantes);
        }
    }

    /**
     * Cómo se reparte la ganancia de una tienda, antes de gastos y sueldos.
     *
     * @param ganancia lo vendido menos lo que costó y lo que se perdió
     * @param almacen  la parte del almacén (ver {@link IndicadoresRepository#gananciaAlmacen})
     * @param recibido lo que el almacén ganó en todo lo que la tienda recibió, vendido o no
     */
    public record Reparto(Sucursal sucursal, long venta, long ganancia, long almacen, long recibido) {
        /** Lo demás es de la tienda: así las dos partes siempre suman la ganancia. */
        public long tienda() {
            return ganancia - almacen;
        }
    }

    private final Database database;
    private final SucursalService sucursales;
    private final GastoService gastos;
    private final NominaService nomina;
    private final IndicadoresRepository indicadores = new IndicadoresRepository();

    ReportesService(Database database, SucursalService sucursales, GastoService gastos, NominaService nomina) {
        this.database = database;
        this.sucursales = sucursales;
        this.gastos = gastos;
        this.nomina = nomina;
    }

    /** Cuánto de la ganancia del mes es del almacén y cuánto de cada tienda. */
    public List<Reparto> quienGana(Usuario quien, YearMonth mes) {
        Permisos.exigirAdministrador(quien, "ver los reportes");
        Instant desde = instante(mes.atDay(1).atStartOfDay());
        Instant hasta = instante(mes.plusMonths(1).atDay(1).atStartOfDay());
        List<Sucursal> tiendas = sucursales.queVenden(false);
        return database.con(c -> {
            List<Reparto> lista = new ArrayList<>();
            for (Sucursal s : tiendas) {
                long venta = indicadores.ventaNeta(c, s.id(), desde, hasta);
                long ganancia = venta - indicadores.costoVenta(c, s.id(), desde, hasta)
                        - indicadores.mermasCentavos(c, s.id(), desde, hasta);
                Reparto r = new Reparto(s, venta, ganancia, indicadores.gananciaAlmacen(c, s.id(), desde, hasta),
                        indicadores.gananciaEnLoRecibido(c, s.id(), desde, hasta));
                if (s.activo() || venta != 0 || ganancia != 0) {
                    lista.add(r);
                }
            }
            return lista;
        });
    }

    /** El mes elegido contra el mismo mes del año pasado, o contra el mes anterior. */
    public List<Comparacion> comparar(Usuario quien, YearMonth mes, Contra contra, LocalDateTime hoy) {
        Permisos.exigirAdministrador(quien, "ver los reportes");
        YearMonth otro = contra == Contra.ANIO_PASADO ? mes.minusYears(1) : mes.minusMonths(1);
        LocalDateTime inicio = mes.atDay(1).atStartOfDay();
        LocalDateTime inicioOtro = otro.atDay(1).atStartOfDay();
        boolean vaCorriendo = YearMonth.from(hoy).equals(mes);
        LocalDateTime fin = vaCorriendo ? hoy : mes.plusMonths(1).atDay(1).atStartOfDay();
        LocalDateTime finOtro = otro.plusMonths(1).atDay(1).atStartOfDay();
        LocalDateTime corte = !vaCorriendo ? finOtro
                : hoy.getDayOfMonth() > otro.lengthOfMonth() ? finOtro // aquel mes ya había terminado
                : contra == Contra.ANIO_PASADO ? hoy.minusYears(1) : hoy.minusMonths(1);
        List<Sucursal> tiendas = sucursales.queVenden(false);
        return database.con(c -> {
            List<Comparacion> lista = new ArrayList<>();
            for (Sucursal s : tiendas) {
                if (!s.activo() && venta(c, s, inicio, fin) == 0 && venta(c, s, inicioOtro, finOtro) == 0) {
                    continue;
                }
                lista.add(new Comparacion(s, venta(c, s, inicio, fin), venta(c, s, inicioOtro, corte),
                        venta(c, s, inicioOtro, finOtro),
                        indicadores.kilosVendidosGramos(c, s.id(), instante(inicio), instante(fin)),
                        indicadores.kilosVendidosGramos(c, s.id(), instante(inicioOtro), instante(corte))));
            }
            return lista;
        });
    }

    private long venta(Connection c, Sucursal s, LocalDateTime desde, LocalDateTime hasta) throws SQLException {
        return indicadores.ventaNeta(c, s.id(), instante(desde), instante(hasta));
    }

    /** @param sucursalId {@code null} para todas las tiendas */
    public ReporteMayoreo mayoreo(Usuario quien, String sucursalId, YearMonth mes) {
        Permisos.exigirAdministrador(quien, "ver los reportes");
        String desde = Tiempo.formatear(instante(mes.atDay(1).atStartOfDay()));
        String hasta = Tiempo.formatear(instante(mes.plusMonths(1).atDay(1).atStartOfDay()));
        return database.con(c -> {
            List<Mayoreo> lista = new ArrayList<>();
            long total;
            // El costo se guarda por producto en cada venta: a cada renglón le toca según su cantidad.
            try (PreparedStatement ps = c.prepareStatement("""
                    WITH lineas AS (
                        SELECT d.venta_id, d.producto_id,
                               COALESCE(d.cantidad_base, d.cantidad) AS base,
                               COALESCE(d.cantidad_base, d.cantidad) - COALESCE((SELECT SUM(y.cantidad_base)
                                   FROM devolucion_venta_detalle y WHERE y.venta_detalle_id = d.id), 0) AS queda,
                               -- Lo dañado no volvió al inventario: su costo se perdió.
                               COALESCE(d.cantidad_base, d.cantidad) - COALESCE((SELECT SUM(y.cantidad_base)
                                   FROM devolucion_venta_detalle y WHERE y.venta_detalle_id = d.id
                                     AND y.estado_producto = 'VENDIBLE'), 0) AS salio,
                               d.importe_centavos AS cobrado,
                               d.importe_centavos - COALESCE((SELECT SUM(CASE (SELECT q.metodo_reembolso FROM devoluciones_venta q WHERE q.id = y.devolucion_id)
                                              WHEN 'SIN_REEMBOLSO' THEN 0 ELSE y.importe_centavos END)
                                   FROM devolucion_venta_detalle y WHERE y.venta_detalle_id = d.id), 0) AS importe,
                               COALESCE(d.precio_lista_centavos, d.precio_unitario_centavos) * d.cantidad AS normal
                        FROM ventas v JOIN venta_detalle d ON d.venta_id = v.id
                        WHERE v.estado = 'COMPLETADA' AND v.fecha >= ?1 AND v.fecha < ?2
                          AND (?3 IS NULL OR v.sucursal_id = ?3)
                          AND d.nivel_precio IN ('MAYOREO', 'SUPER_MAYOREO')
                          -- Las promociones no son mayoreo aunque se guarden igual.
                          AND NOT EXISTS (SELECT 1 FROM escalas_precio e WHERE e.id = d.escala_id
                                          AND e.cantidad_minima <= 0.001)
                    ), costos AS (
                        SELECT m.referencia_id AS venta_id, m.producto_id,
                               SUM(-m.cantidad * COALESCE(l.costo_exacto, 0)) / SUM(-m.cantidad) AS costo,
                               MIN(COALESCE(l.costo_unitario_centavos, 0) > 0) AS completo
                        -- Solo de lo que fue mayoreo: el costo de todas las ventas del mes tardaba segundos.
                        FROM (SELECT DISTINCT venta_id, producto_id FROM lineas) x
                        CROSS JOIN movimientos_inventario m
                            ON m.referencia_id = x.venta_id AND m.producto_id = x.producto_id
                        LEFT JOIN v_lotes l ON l.id = m.lote_id
                        WHERE m.tipo = 'VENTA'
                        GROUP BY m.referencia_id, m.producto_id
                    )
                    SELECT p.id, p.nombre, p.unidad, COUNT(DISTINCT x.venta_id), SUM(x.queda), SUM(x.importe),
                           SUM(MAX(0, x.normal - x.cobrado) * x.queda / x.base), SUM(x.importe - x.salio * k.costo),
                           MIN(COALESCE(k.completo, 0))
                    FROM lineas x JOIN productos p ON p.id = x.producto_id
                    LEFT JOIN costos k ON k.venta_id = x.venta_id AND k.producto_id = x.producto_id
                    WHERE x.queda > 0
                    GROUP BY p.id ORDER BY SUM(x.importe) DESC""")) {
                ps.setString(1, desde);
                ps.setString(2, hasta);
                ps.setString(3, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        lista.add(new Mayoreo(rs.getString(1), rs.getString(2), Unidad.valueOf(rs.getString(3)),
                                rs.getInt(4), rs.getBigDecimal(5), rs.getLong(6), Math.round(rs.getDouble(7)),
                                rs.getInt(9) == 1 ? Math.round(rs.getDouble(8)) : null));
                    }
                }
            }
            // Igual que el mayoreo: lo devuelto se resta de su propia venta.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COALESCE(SUM(v.total_centavos - COALESCE((SELECT SUM(d.reembolso_centavos)
                           FROM devoluciones_venta d WHERE d.venta_id = v.id), 0)), 0)
                    FROM ventas v WHERE v.estado = 'COMPLETADA' AND v.fecha >= ?1 AND v.fecha < ?2
                      AND (?3 IS NULL OR v.sucursal_id = ?3)""")) {
                ps.setString(1, desde);
                ps.setString(2, hasta);
                ps.setString(3, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    total = rs.getLong(1);
                }
            }
            return new ReporteMayoreo(lista, total);
        });
    }

    /** Cómo cerrará este mes cada tienda, y el almacén si tiene gastos o sueldos. */
    public List<Cierre> cierreDelMes(Usuario quien, LocalDate hoy) {
        Permisos.exigirAdministrador(quien, "ver los reportes");
        YearMonth mes = YearMonth.from(hoy);
        List<Sucursal> lugares = new ArrayList<>(sucursales.queVenden(false));
        sucursales.almacen().ifPresent(lugares::add);
        List<Cierre> lista = new ArrayList<>();
        for (Sucursal s : lugares) {
            Cierre x = cierre(quien, s, mes, hoy);
            if (s.activo() && !s.esAlmacen() || x.queda() != 0) {
                lista.add(x);
            }
        }
        return lista;
    }

    private record Ritmo(int dias, long vendido, long deHoy, double porDia, double margen, long ganadoHastaAyer,
                         long mermas) {
    }

    private Cierre cierre(Usuario quien, Sucursal s, YearMonth mes, LocalDate hoy) {
        LocalDateTime inicioMes = mes.atDay(1).atStartOfDay();
        LocalDateTime inicioHoy = hoy.atStartOfDay();
        LocalDateTime manana = hoy.plusDays(1).atStartOfDay();
        Ritmo r = database.con(c -> {
            LocalDate primera = primeraVenta(c, s.id(), hoy.minusDays(DIAS_DE_MUESTRA), hoy);
            int dias = primera == null ? 0 : (int) ChronoUnit.DAYS.between(primera, hoy);
            long muestra = 0;
            double margen = 0;
            if (dias > 0) {
                Instant desde = instante(primera.atStartOfDay());
                muestra = indicadores.ventaNeta(c, s.id(), desde, instante(inicioHoy));
                long costo = indicadores.costoVenta(c, s.id(), desde, instante(inicioHoy));
                margen = muestra <= 0 ? 0 : (muestra - costo) / (double) muestra;
            }
            long hastaAyer = venta(c, s, inicioMes, inicioHoy);
            long deHoy = venta(c, s, inicioHoy, manana);
            long ganado = hastaAyer - indicadores.costoVenta(c, s.id(), instante(inicioMes), instante(inicioHoy));
            if (dias == 0 && deHoy > 0) {
                margen = (deHoy - indicadores.costoVenta(c, s.id(), instante(inicioHoy), instante(manana)))
                        / (double) deHoy;
            }
            return new Ritmo(dias, hastaAyer + deHoy, deHoy, dias == 0 ? 0 : Math.max(0, muestra) / (double) dias,
                    margen, ganado, indicadores.mermasCentavos(c, s.id(), instante(inicioMes), instante(manana)));
        });
        int siguientes = mes.lengthOfMonth() - hoy.getDayOfMonth();
        // Hoy todavía no termina: cuenta como un día normal, o lo que lleva si ya vendió más.
        long porVender = Math.round(Math.max(r.deHoy(), r.porDia()) + r.porDia() * siguientes);
        long venta = r.vendido() - r.deHoy() + porVender;
        long ganancia = r.ganadoHastaAyer() + Math.round(porVender * r.margen());

        long registrados = gastos.totalPeriodo(quien, s.id(), mes.atDay(1), mes.atEndOfMonth());
        long porPagar = gastos.fijosPorRepetir(quien, s.id(), mes).stream().mapToLong(Gasto::montoCentavos).sum();
        long[] sueldos = sueldos(quien, s.id(), mes);
        return new Cierre(s, r.dias(), r.vendido(), venta, ganancia, registrados, porPagar, sueldos[0],
                sueldos[1], r.mermas(), r.margen(), siguientes + 1);
    }

    /**
     * Lo ya capturado de nómina en el mes y lo que falta, persona por persona: capturar a uno solo no quiere decir que a
     * los demás no se les va a pagar esa semana.
     */
    private long[] sueldos(Usuario quien, String sucursalId, YearMonth mes) {
        // Semana → persona → lo que se le pagó, con dos meses atrás para saber cuánto gana cada quien.
        java.util.TreeMap<LocalDate, java.util.Map<String, Long>> semanas = new java.util.TreeMap<>();
        for (int i = 2; i >= 0; i--) {
            for (var n : nomina.listar(quien, sucursalId, mes.minusMonths(i))) {
                if (n.salarioCentavos() + n.comidaCentavos() > 0) {
                    semanas.computeIfAbsent(n.semanaInicio(), x -> new java.util.HashMap<>())
                            .put(n.usuarioId(), n.salarioCentavos() + n.comidaCentavos());
                }
            }
        }
        // Quiénes cobran ahora: los de las últimas tres semanas capturadas, sin los que ya no trabajan aquí.
        java.util.Set<String> activos = activos();
        java.util.Map<String, Long> cobran = new java.util.HashMap<>();
        semanas.descendingMap().values().stream().limit(3).forEach(x -> x.forEach((id, monto) -> {
            if (activos.contains(id)) {
                cobran.putIfAbsent(id, monto);
            }
        }));
        LocalDate ultima = semanas.isEmpty() ? null : semanas.lastKey();
        long pagado = 0;
        long falta = 0;
        for (LocalDate semana : NominaService.semanasDelMes(mes)) {
            java.util.Map<String, Long> deEsta = semanas.getOrDefault(semana, java.util.Map.of());
            pagado += deEsta.values().stream().mapToLong(Long::longValue).sum();
            // En una semana ya pasada, quien no está es que no trabajó; en la última todavía se puede estar capturando.
            if (deEsta.isEmpty() || !semana.isBefore(ultima)) {
                falta += cobran.entrySet().stream().filter(e -> !deEsta.containsKey(e.getKey()))
                        .mapToLong(java.util.Map.Entry::getValue).sum();
            }
        }
        return new long[]{pagado, falta};
    }

    private java.util.Set<String> activos() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id FROM usuarios WHERE activo = 1 AND eliminado_en IS NULL");
                 ResultSet rs = ps.executeQuery()) {
                java.util.Set<String> ids = new java.util.HashSet<>();
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
                return ids;
            }
        });
    }

    private static LocalDate primeraVenta(Connection c, String sucursalId, LocalDate desde, LocalDate antesDe)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT MIN(fecha) FROM v_ventas
                WHERE sucursal_id = ? AND estado = 'COMPLETADA' AND fecha >= ? AND fecha < ?""")) {
            ps.setString(1, sucursalId);
            ps.setString(2, Tiempo.formatear(instante(desde.atStartOfDay())));
            ps.setString(3, Tiempo.formatear(instante(antesDe.atStartOfDay())));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                String fecha = rs.getString(1);
                return fecha == null ? null : Tiempo.leer(fecha).atZone(ZoneId.systemDefault()).toLocalDate();
            }
        }
    }

    /** Un gasto fijo del mes pasado que ya tocaba y no se ha registrado, con el nombre de su sucursal. */
    public record PagoPendiente(Gasto gasto, String sucursal) {
    }

    /** Los gastos fijos cuyo día del mes ya llegó y siguen sin registrarse. */
    public List<PagoPendiente> pagosPendientes(Usuario quien, LocalDate hoy) {
        Permisos.exigirAdministrador(quien, "ver los gastos");
        List<PagoPendiente> lista = new ArrayList<>();
        YearMonth mes = YearMonth.from(hoy);
        List<Sucursal> lugares = new ArrayList<>(sucursales.listar());
        sucursales.almacen().filter(x -> lugares.stream().noneMatch(y -> y.id().equals(x.id()))).ifPresent(lugares::add);
        for (Sucursal s : lugares) {
            for (Gasto g : gastos.fijosPorRepetir(quien, s.id(), mes)) {
                int dia = g.fecha() == null ? 1 : g.fecha().atZone(ZoneId.systemDefault()).getDayOfMonth();
                if (s.activo() && Math.min(dia, mes.lengthOfMonth()) <= hoy.getDayOfMonth()) {
                    lista.add(new PagoPendiente(g, s.nombre()));
                }
            }
        }
        return lista;
    }

    private static Instant instante(LocalDateTime momento) {
        return momento.atZone(ZoneId.systemDefault()).toInstant();
    }
}
