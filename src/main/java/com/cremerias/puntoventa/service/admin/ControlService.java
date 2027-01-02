package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lo que la sede revisa para no perder dinero: entregas que no cuadran, mercancía de sobra y proveedores más caros. */
public class ControlService {

    /** Qué pasó con lo que no cuadró al recibir. */
    public enum Que {
        FALTO("Faltó"), DANADO("Llegó dañado"), DE_MAS("Llegó de más"), NO_VENIA("No venía");

        private final String nombre;

        Que(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        public boolean falto() {
            return this == FALTO || this == DANADO;
        }
    }

    /**
     * @param costoCentavos lo que costó lo que faltó; 0 en lo que llegó de más
     * @param decision      lo que se decidió, o {@code null} si falta decidir
     */
    public record NoCuadro(String id, Instant fecha, String sucursal, String surtidoFolio, String producto, Unidad unidad,
                           BigDecimal cantidad, Que que, long costoCentavos, String preparo, String llevo, String recibio,
                           String decision) {
    }

    /** Producto arriba del máximo de una tienda y, si hay, a cuál le hace falta. */
    public record DeSobra(String sucursalId, String sucursal, String productoId, String producto, Unidad unidad,
                          BigDecimal hay, BigDecimal maximo, long costoCentavos, String destinoId, String destino,
                          BigDecimal mandar) {

        public BigDecimal sobra() {
            return hay.subtract(maximo);
        }
    }

    /** Lo último que cobró un proveedor, por pieza o por kilo, ya con lo que regaló. */
    public record Oferta(String proveedor, long costoCentavos, Instant fecha) {
    }

    /** @param ofertas de la más barata a la más cara; siempre dos o más */
    public record Comparado(String productoId, String producto, Unidad unidad, List<Oferta> ofertas) {
        public Oferta mejor() {
            return ofertas.getFirst();
        }

        public Oferta ultima() {
            return ofertas.stream().max(Comparator.comparing(Oferta::fecha)).orElseThrow();
        }

        /** Lo que se paga de más por unidad si se sigue comprando donde fue la última vez. */
        public long deMas() {
            return ultima().costoCentavos() - mejor().costoCentavos();
        }
    }

    /** Un costo de hace más tiempo ya no dice quién vende más barato. */
    static final int DIAS_DE_COSTOS = 180;

    private final Database database;
    private final OrdenRepository ordenes = new OrdenRepository();

    ControlService(Database database) {
        this.database = database;
    }

    public List<NoCuadro> noCuadro(Usuario quien, LocalDate desde, LocalDate hasta) {
        Permisos.exigirAdministrador(quien, "ver lo que no cuadró");
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.id, r.fecha, s.nombre, t.folio, p.nombre, p.unidad, d.diferencia,
                           CASE WHEN d.motivo = 'DANADO' THEN 'DANADO' ELSE 'FALTO' END, ROUND(d.diferencia * l.costo_exacto),
                           e.preparo, e.llevo, u.nombre_completo,
                           """ + RecepcionSurtidoService.DECISION + """
                    FROM recepcion_surtido_detalle d
                    JOIN recepciones_surtido r ON r.id = d.recepcion_id
                    JOIN surtidos t ON t.id = r.surtido_id
                    JOIN sucursales s ON s.id = t.sucursal_id
                    JOIN productos p ON p.id = d.producto_id
                    JOIN v_lotes l ON l.id = d.lote_id
                    JOIN usuarios u ON u.id = r.usuario_id
                    LEFT JOIN surtido_encargados e ON e.id = t.id
                    LEFT JOIN aclaraciones_surtido a ON a.recepcion_detalle_id = d.id
                    WHERE d.diferencia > 0 AND r.fecha >= ?1 AND r.fecha < ?2
                    UNION ALL
                    SELECT x.id, x.fecha, s.nombre, t.folio, p.nombre, p.unidad, x.cantidad,
                           CASE WHEN x.no_venia = 1 THEN 'NO_VENIA' ELSE 'DE_MAS' END, 0,
                           e.preparo, e.llevo, u.nombre_completo, x.decision
                    FROM sobrantes_surtido x
                    JOIN surtidos t ON t.id = x.surtido_id
                    JOIN sucursales s ON s.id = t.sucursal_id
                    JOIN productos p ON p.id = x.producto_id
                    JOIN usuarios u ON u.id = x.usuario_id
                    LEFT JOIN surtido_encargados e ON e.id = t.id
                    WHERE x.fecha >= ?1 AND x.fecha < ?2
                    ORDER BY 2 DESC""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                try (ResultSet rs = ps.executeQuery()) {
                    List<NoCuadro> lista = new ArrayList<>();
                    while (rs.next()) {
                        BigDecimal cantidad = cantidad(rs, 7);
                        lista.add(new NoCuadro(rs.getString(1), Tiempo.leer(rs.getString(2)), rs.getString(3), rs.getString(4),
                                rs.getString(5), Unidad.valueOf(rs.getString(6)), cantidad, Que.valueOf(rs.getString(8)),
                                rs.getLong(9), rs.getString(10), rs.getString(11), rs.getString(12),
                                decision(rs.getString(13))));
                    }
                    return lista;
                }
            }
        });
    }

    private static String decision(String valor) {
        if (valor == null) {
            return null;
        }
        for (LlegadaSurtidoService.Decision d : LlegadaSurtidoService.Decision.values()) {
            if (d.name().equals(valor)) {
                return d.nombre();
            }
        }
        return RecepcionSurtidoService.Decision.valueOf(valor).nombre();
    }

    private record Nivel(String sucursalId, String sucursal, String productoId, String producto, Unidad unidad,
                         BigDecimal hay, BigDecimal minimo, BigDecimal maximo, long costo) {
    }

    /** Lo que está arriba de su máximo, de lo que más dinero tiene parado a lo que menos. */
    public List<DeSobra> deSobra(Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver lo que sobra en las tiendas");
        // Lo que viene en camino todavía no se puede mandar a otra: solo ocupa lugar en la tienda que lo espera.
        Map<String, BigDecimal> viene = new HashMap<>();
        List<Nivel> niveles = database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT s.id, s.nombre, p.id, p.nombre, p.unidad, COALESCE(e.existencia, 0), l.minimo, l.maximo,
                           COALESCE((SELECT x.costo_unitario_centavos FROM lotes x
                                     WHERE x.producto_id = p.id AND x.sucursal_id = s.id
                                     ORDER BY x.fecha_ingreso DESC LIMIT 1), 0)
                    FROM limites_sucursal l
                    JOIN sucursales s ON s.id = l.sucursal_id
                    JOIN productos p ON p.id = l.producto_id
                    LEFT JOIN v_existencias e ON e.producto_id = p.id AND e.sucursal_id = s.id
                    WHERE l.maximo > 0 AND s.activo = 1 AND s.eliminado_en IS NULL AND s.es_almacen = 0
                      AND s.tipo <> 'RUTA' AND p.activo = 1 AND p.eliminado_en IS NULL""");
                 ResultSet rs = ps.executeQuery()) {
                List<Nivel> lista = new ArrayList<>();
                Map<String, Map<String, BigDecimal>> porTienda = new HashMap<>();
                Map<String, Map<String, BigDecimal>> yaCaduco = new HashMap<>(); // no se puede mandar a otra: no sobra
                while (rs.next()) {
                    Map<String, BigDecimal> suyo = porTienda.get(rs.getString(1));
                    if (suyo == null) {
                        suyo = new com.cremerias.puntoventa.repository.LoteRepository().enCamino(c, rs.getString(1));
                        porTienda.put(rs.getString(1), suyo);
                        yaCaduco.put(rs.getString(1),
                                new com.cremerias.puntoventa.repository.LoteRepository().caducado(c, rs.getString(1)));
                    }
                    viene.put(rs.getString(1) + rs.getString(3), suyo.getOrDefault(rs.getString(3), BigDecimal.ZERO));
                    lista.add(new Nivel(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            Unidad.valueOf(rs.getString(5)), cantidad(rs, 6).subtract(yaCaduco.get(rs.getString(1))
                                    .getOrDefault(rs.getString(3), BigDecimal.ZERO)), cantidad(rs, 7), cantidad(rs, 8), rs.getLong(9)));
                }
                return lista;
            }
        });
        // Lo que todavía le cabe a cada tienda: dos que sobran no se mandan completas al mismo lugar.
        Map<String, BigDecimal> cabe = new HashMap<>();
        niveles.forEach(n -> cabe.put(n.sucursalId() + n.productoId(), n.maximo().subtract(n.hay().max(BigDecimal.ZERO))));
        return niveles.stream().map(n -> new Nivel(n.sucursalId(), n.sucursal(), n.productoId(), n.producto(), n.unidad(),
                        n.hay().subtract(viene.get(n.sucursalId() + n.productoId())), n.minimo(), n.maximo(), n.costo()))
                .filter(n -> n.hay().compareTo(n.maximo()) > 0)
                .sorted(Comparator.comparingLong((Nivel n) -> -Dinero.importe(n.costo(), n.hay().subtract(n.maximo())))
                        .thenComparing(Nivel::producto))
                .map(n -> {
                    BigDecimal sobra = n.hay().subtract(n.maximo());
                    // Primero a quien ya llegó a su mínimo; después, a donde más cabe.
                    Nivel destino = niveles.stream().filter(x -> x.productoId().equals(n.productoId())
                                    && cabe.get(x.sucursalId() + x.productoId()).signum() > 0)
                            .min(Comparator.comparing((Nivel x) -> x.hay().compareTo(x.minimo()) > 0)
                                    .thenComparing(x -> cabe.get(x.sucursalId() + x.productoId()).negate())).orElse(null);
                    BigDecimal mandar = null;
                    if (destino != null) {
                        String clave = destino.sucursalId() + destino.productoId();
                        mandar = sobra.min(cabe.get(clave));
                        cabe.put(clave, cabe.get(clave).subtract(mandar));
                    }
                    return new DeSobra(n.sucursalId(), n.sucursal(), n.productoId(), n.producto(), n.unidad(), n.hay(),
                            n.maximo(), Dinero.importe(n.costo(), sobra), destino == null ? null : destino.sucursalId(),
                            destino == null ? null : destino.sucursal(), mandar);
                }).toList();
    }

    /** Orden de sucursal → cuánto le toca de lo que hay en el almacén, repartido entre todas las que piden lo mismo. */
    public Map<String, BigDecimal> reparto(Map<String, BigDecimal> enAlmacen) {
        Map<String, List<OrdenRepository.Orden>> porProducto = new LinkedHashMap<>();
        // Lo que pidió una tienda deshabilitada no aparta mercancía: no se le puede surtir.
        database.con(c -> {
            java.util.Set<String> activas = new java.util.HashSet<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT id FROM sucursales WHERE activo = 1 AND eliminado_en IS NULL");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    activas.add(rs.getString(1));
                }
            }
            return ordenes.listar(c, "PENDIENTE", 500).stream().filter(o -> activas.contains(o.sucursalId())).toList();
        }).forEach(o -> porProducto.computeIfAbsent(o.productoId(), k -> new ArrayList<>()).add(o));
        Map<String, BigDecimal> toca = new HashMap<>();
        porProducto.forEach((producto, suyas) -> toca.putAll(Reparto.entre(Unidad.valueOf(suyas.getFirst().unidad()),
                enAlmacen.getOrDefault(producto, BigDecimal.ZERO), suyas.stream()
                        .map(o -> new Reparto.Pide(o.id(), o.cantidadSugerida(), o.existencia())).toList())));
        return toca;
    }

    /** Productos que se han comprado a dos o más proveedores en los últimos seis meses. */
    public List<Comparado> proveedores(Usuario quien) {
        Permisos.exigirAdministrador(quien, "comparar proveedores");
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT p.id, p.nombre, p.unidad, v.id, v.nombre, d.importe_centavos, d.cantidad_recibida_base, k.fecha
                    FROM compra_detalle d
                    JOIN compras k ON k.id = d.compra_id
                    JOIN proveedores v ON v.id = k.proveedor_id
                    JOIN productos p ON p.id = d.producto_id
                    WHERE k.fecha >= ? AND d.importe_centavos > 0 AND v.activo = 1 AND p.eliminado_en IS NULL AND""" + CompraService.VALE + """
                    ORDER BY p.nombre COLLATE NOCASE, k.fecha DESC, k.rowid DESC""")) {
                ps.setString(1, Tiempo.formatear(LocalDate.now().minusDays(DIAS_DE_COSTOS)
                        .atStartOfDay(ZoneId.systemDefault()).toInstant()));
                Map<String, Map<String, Oferta>> ofertas = new LinkedHashMap<>();
                Map<String, String[]> productos = new HashMap<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        productos.put(rs.getString(1), new String[] {rs.getString(2), rs.getString(3)});
                        long costo = BigDecimal.valueOf(rs.getLong(6))
                                .divide(BigDecimal.valueOf(rs.getDouble(7)), 0, RoundingMode.HALF_UP).longValue();
                        ofertas.computeIfAbsent(rs.getString(1), x -> new LinkedHashMap<>())
                                .putIfAbsent(rs.getString(4), new Oferta(rs.getString(5), costo, Tiempo.leer(rs.getString(8))));
                    }
                }
                List<Comparado> lista = new ArrayList<>();
                ofertas.forEach((id, suyas) -> {
                    if (suyas.size() > 1) {
                        lista.add(new Comparado(id, productos.get(id)[0], Unidad.valueOf(productos.get(id)[1]),
                                suyas.values().stream().sorted(Comparator.comparingLong(Oferta::costoCentavos)
                                        .thenComparing(Oferta::fecha, Comparator.reverseOrder())).toList()));
                    }
                });
                lista.sort(Comparator.comparingLong(Comparado::deMas).reversed());
                return lista;
            }
        });
    }

    private static BigDecimal cantidad(ResultSet rs, int columna) throws SQLException {
        return BigDecimal.valueOf(rs.getDouble(columna)).setScale(3, RoundingMode.HALF_UP);
    }
}
