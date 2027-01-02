package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.CaducidadRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Surtido del almacén a una sucursal. La mercancía sale de los lotes más antiguos del almacén
 * (su costo es lo que se envía) y entra a la sucursal como un lote nuevo con el precio de venta
 * de cada presentación. Puede ser en efectivo o a crédito.
 *
 * <p>Tres importes distintos por surtido:
 * <ul>
 *   <li><b>Costo</b>: lo que le costó a la empresa (lotes PEPS del almacén). Es el costo del lote
 *       en la sucursal, para que la utilidad consolidada no cuente dos veces el margen de bodega.</li>
 *   <li><b>Precio interno</b>: lo que la sucursal le debe a la bodega = costo con la regla del canal
 *       de la sucursal ({@code BODEGA_SUCURSAL} o {@code RUTA_SIERRA}). Sin regla es igual al costo.
 *       Es lo que se carga al crédito.</li>
 *   <li><b>Valor de venta</b>: lo que vale a los precios al público que se fijan en la sucursal.</li>
 * </ul>
 */
public class SurtidoService {

    public enum FormaPago {
        EFECTIVO("De contado"), CREDITO("Crédito");

        private final String nombre;

        FormaPago(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    /**
     * Renglón a surtir: cantidad en unidad base y precio de venta por presentación (id → centavos).
     *
     * @param cobro lo que se le cobra a la tienda por kilo o por pieza solo en este surtido; null para lo de siempre
     * @param porQue por qué se le cobra distinto; obligatorio con {@code cobro}
     */
    public record Linea(ProductoCatalogo producto, BigDecimal cantidad, Map<String, Long> precios, Long cobro,
                        String porQue) {
        public Linea(ProductoCatalogo producto, BigDecimal cantidad, Map<String, Long> precios) {
            this(producto, cantidad, precios, null, null);
        }
    }

    /** Cuánto cuesta sacar la cantidad del almacén, lote por lote. */
    public record Costeo(List<AlmacenService.SalidaLote> salidas, long costoCentavos, BigDecimal disponible,
                         boolean suficiente) {

        /** Costo por pieza o por kilo de lo que sí sale del almacén; 0 si no sale nada. */
        public long costoUnitarioCentavos() {
            BigDecimal sale = salidas.stream().map(AlmacenService.SalidaLote::cantidad)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            // Del costo de cada entrada y no del importe, que ya viene al centavo: el de 1 gramo daba $80 en vez de $75.
            return sale.signum() <= 0 ? 0 : salidas.stream().map(s -> s.cantidad().multiply(s.lote().costoExacto()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add).divide(sale, 0, RoundingMode.HALF_UP).longValue();
        }
    }

    /**
     * @param internoCentavos precio interno de bodega a sucursal (en surtidos anteriores a las reglas
     *                        de precio, igual al costo)
     */
    public record Resumen(String id, String folio, Instant fecha, String sucursal, FormaPago formaPago,
                          long costoCentavos, long ventaCentavos, int productos, String usuario, String ordenFolio,
                          String sucursalId, long internoCentavos) {

        /** De qué pedido salió, para mostrarlo: con uno, su folio; con varios, cuántos. Nulo si no salió de un pedido. */
        public String pedidos() {
            if (ordenFolio == null || ordenFolio.isBlank()) {
                return null;
            }
            int cuantos = ordenFolio.split(",").length;
            return cuantos == 1 ? ordenFolio : cuantos + " pedidos";
        }
    }

    public record DetalleLinea(String producto, Unidad unidad, BigDecimal cantidad, long costoCentavos,
                               long ventaCentavos, Map<String, Long> precios, long internoCentavos) {
    }

    /** Precio interno de una línea y la regla con la que se calculó ({@code null} = al costo). */
    public record PrecioInterno(long importeCentavos, ReglaPrecio regla) {
    }

    public record Detalle(Resumen resumen, List<DetalleLinea> lineas, String notas, long saldoCredito,
                          LlegadaSurtidoService.Encargados encargados) {
    }

    private final Database database;
    private final String dispositivoId;
    private final AlmacenService almacen;
    private final PreciosService precios;
    private final LoteRepository lotes = new LoteRepository();
    private final CaducidadRepository caducidades = new CaducidadRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final OrdenRepository ordenes = new OrdenRepository();
    private final com.cremerias.puntoventa.service.ReabastecimientoAutomatico reabastecimiento =
            new com.cremerias.puntoventa.service.ReabastecimientoAutomatico();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public SurtidoService(Database database, String dispositivoId, AlmacenService almacen, PreciosService precios) {
        this.database = database;
        this.dispositivoId = dispositivoId;
        this.almacen = almacen;
        this.precios = precios;
    }

    static ReglaPrecio.Canal canal(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT canal_precio FROM sucursales WHERE id = ?")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null
                        ? ReglaPrecio.Canal.valueOf(rs.getString(1)) : ReglaPrecio.Canal.BODEGA_SUCURSAL;
            }
        }
    }

    /** Precio interno que tendría una línea con este costo (para mostrarlo antes de registrar). */
    public PrecioInterno precioInterno(Sucursal sucursal, ProductoCatalogo producto, BigDecimal cantidad,
                                       long costoCentavos) {
        return database.con(c -> precioInterno(c, sucursal.id(), producto, costoCentavos,
                costoPromedio(lotes.paraVender(c, producto.id(), almacen.almacenId()), cantidad)));
    }

    /**
     * Lo que cuesta la cantidad con el promedio de lo que queda en el almacén (pesa más el lote que tiene más). Así la
     * tienda paga parejo aunque unos lotes hayan salido más caros que otros. 0 si no hay de dónde sacarlo.
     */
    static long costoPromedio(List<LoteRepository.Lote> enAlmacen, BigDecimal cantidad) {
        BigDecimal hay = BigDecimal.ZERO;
        BigDecimal valor = BigDecimal.ZERO;
        for (LoteRepository.Lote l : enAlmacen) {
            // Lo que entró sin costo (regalado o sin capturar) bajaría el precio de todo lo demás.
            if (l.existencia().signum() > 0 && l.costoUnitarioCentavos() > 0) {
                hay = hay.add(l.existencia());
                valor = valor.add(l.existencia().multiply(l.costoExacto()));
            }
        }
        return hay.signum() == 0 ? 0 : valor.multiply(cantidad).divide(hay, 0, RoundingMode.HALF_UP).longValue();
    }

    /**
     * Con ganancia configurada se calcula sobre el promedio, y nunca se cobra menos de lo que de verdad costó. Sin
     * ganancia, la tienda paga exactamente lo que costó.
     */
    private PrecioInterno precioInterno(Connection c, String sucursalId, ProductoCatalogo producto,
                                        long costoCentavos, long costoPromedio) throws SQLException {
        Optional<ReglaPrecio> regla = precios.reglaAplicable(c, canal(c, sucursalId), producto.id(),
                producto.categoriaId(), null, sucursalId, LocalDate.now());
        long importe = PreciosService.precio(regla, regla.isPresent() && costoPromedio > 0 ? costoPromedio : costoCentavos);
        return new PrecioInterno(regla.isPresent() ? Math.max(importe, costoCentavos) : importe, regla.orElse(null));
    }

    /** Costo de la cantidad según los lotes del almacén (primero el más antiguo). */
    public Costeo costear(ProductoCatalogo producto, BigDecimal cantidad) {
        return database.con(c -> {
            List<AlmacenService.SalidaLote> salidas = new ArrayList<>();
            BigDecimal restante = cantidad;
            BigDecimal disponible = BigDecimal.ZERO;
            long costo = 0;
            for (LoteRepository.Lote lote : lotes.paraVender(c, producto.id(), almacen.almacenId())) {
                if (lote.existencia().signum() <= 0) {
                    continue;
                }
                disponible = disponible.add(lote.existencia());
                if (restante.signum() > 0) {
                    BigDecimal toma = lote.existencia().min(restante);
                    long parte = lote.costoDe(toma);
                    salidas.add(new AlmacenService.SalidaLote(lote, toma, parte));
                    costo += parte;
                    restante = restante.subtract(toma);
                }
            }
            return new Costeo(salidas, costo, disponible, restante.signum() <= 0);
        });
    }

    /**
     * Precio de venta que da el margen al público sobre lo que cuesta sacar esta mercancía del almacén.
     * Solo trae las presentaciones cubiertas por un margen; sin costo no hay precio que calcular.
     */
    public Map<String, Long> preciosConMargen(String sucursalId, ProductoCatalogo producto, Costeo costeo) {
        long costo = costeo == null ? 0 : costeo.costoUnitarioCentavos();
        return costo <= 0 ? Map.of()
                : precios.preciosPublicosSugeridos(producto, costo, sucursalId, LocalDate.now());
    }

    /** Lo de un surtido cancelado va al final: muchas veces se canceló justo por llevar mal el precio. Va con {@code lotes l}. */
    private static final String CANCELADO = " " + """
            l.id IN (SELECT d.lote_destino_id FROM surtido_detalle d
                     JOIN cancelaciones_surtido x ON x.surtido_id = d.surtido_id)""";

    /** Últimos precios de cada presentación en la sucursal (para sugerirlos al surtir). */
    public Map<String, Long> preciosSugeridos(String sucursalId, String productoId) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT lp.presentacion_id, lp.precio_centavos
                    FROM lote_precios lp JOIN lotes l ON l.id = lp.lote_id
                    WHERE l.sucursal_id = ? AND l.producto_id = ?
                    ORDER BY """ + CANCELADO + """
                             , l.fecha_ingreso DESC, l.creado_en DESC""")) {
                ps.setString(1, sucursalId);
                ps.setString(2, productoId);
                try (ResultSet rs = ps.executeQuery()) {
                    Map<String, Long> precios = new HashMap<>();
                    while (rs.next()) {
                        precios.putIfAbsent(rs.getString(1), rs.getLong(2));
                    }
                    return precios;
                }
            }
        });
    }

    /**
     * El costo subió desde que se puso el precio que tiene la sucursal.
     *
     * @param costoAntes lo que costaba entonces, por unidad base
     * @param nuevos     presentación → precio con la ganancia de hoy; vacío si no hay ganancia de dónde sacarlo
     */
    public record Subida(long costoAntes, Map<String, Long> nuevos) {
    }

    /**
     * Si conviene subir el precio que la sucursal ya tenía. Se compara con el costo de cuando se puso ese precio,
     * no con el del surtido anterior: si una vez se dejó igual, la siguiente vuelve a avisar.
     */
    public Optional<Subida> subioElCosto(String sucursalId, ProductoCatalogo producto, Costeo costeo) {
        long costo = costeo == null ? 0 : costeo.costoUnitarioCentavos();
        if (costo <= 0) {
            return Optional.empty();
        }
        Map<String, Long> costoAlPoner = new HashMap<>();
        Map<String, Long> precioActual = new HashMap<>();
        Set<String> listas = new HashSet<>();
        database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT lp.presentacion_id, lp.precio_centavos, l.costo_unitario_centavos, lp.cambiado_en
                    FROM lote_precios lp JOIN lotes l ON l.id = lp.lote_id
                    WHERE l.sucursal_id = ? AND l.producto_id = ?
                    ORDER BY """ + CANCELADO + """
                             , l.fecha_ingreso DESC, l.creado_en DESC""")) {
                ps.setString(1, sucursalId);
                ps.setString(2, producto.id());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String id = rs.getString(1);
                        if (listas.contains(id)) {
                            continue;
                        }
                        if (precioActual.putIfAbsent(id, rs.getLong(2)) != null && precioActual.get(id) != rs.getLong(2)) {
                            listas.add(id); // de aquí para atrás tenía otro precio
                            continue;
                        }
                        if (rs.getLong(3) > 0) { // lo regalado no dice cuánto costaba
                            costoAlPoner.put(id, rs.getLong(3));
                        }
                        if (rs.getString(4) != null) {
                            listas.add(id); // se lo cambiaron ya con esta mercancía en la tienda
                        }
                    }
                }
            }
            return null;
        });
        List<String> subieron = producto.presentaciones().stream().filter(Presentacion::activo).map(Presentacion::id)
                .filter(id -> costoAlPoner.containsKey(id) && costo > costoAlPoner.get(id)).toList();
        if (subieron.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Long> conGanancia = preciosConMargen(sucursalId, producto, costeo);
        Map<String, Long> nuevos = new HashMap<>();
        boolean sinGanancia = false;
        for (String id : subieron) {
            Long nuevo = conGanancia.get(id);
            sinGanancia |= nuevo == null;
            if (nuevo != null && nuevo > precioActual.get(id)) {
                nuevos.put(id, nuevo);
            }
        }
        return nuevos.isEmpty() && !sinGanancia ? Optional.empty()
                : Optional.of(new Subida(costoAlPoner.get(subieron.getFirst()), nuevos));
    }

    /**
     * Precio promedio de cada presentación entre los lotes que la sucursal ya tiene del producto.
     *
     * @param precios       presentación → promedio en centavos (solo las que tienen precio en algún lote)
     * @param lotes         cuántos lotes se promediaron
     * @param conExistencia true si se promediaron los lotes con existencia; false si ninguno tenía
     *                      existencia y se usaron todos los lotes anteriores
     */
    public record PreciosPromedio(Map<String, Long> precios, int lotes, boolean conExistencia) {
    }

    /**
     * Promedio simple de los precios de los lotes de la sucursal que aún tienen existencia. Si
     * ninguno tiene, se promedian todos los lotes anteriores del producto en esa sucursal.
     */
    public PreciosPromedio preciosPromedio(String sucursalId, String productoId) {
        return database.con(c -> {
            Map<String, Map<String, Long>> precios = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT lp.lote_id, lp.presentacion_id, lp.precio_centavos
                    FROM lote_precios lp JOIN lotes l ON l.id = lp.lote_id
                    WHERE l.sucursal_id = ? AND l.producto_id = ?""")) {
                ps.setString(1, sucursalId);
                ps.setString(2, productoId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        precios.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getLong(3));
                    }
                }
            }
            List<LoteRepository.Lote> conPrecio = lotes.deProducto(c, productoId, sucursalId).stream()
                    .filter(l -> precios.containsKey(l.id())).toList();
            List<LoteRepository.Lote> conExistencia = conPrecio.stream().filter(l -> l.existencia().signum() > 0).toList();
            List<LoteRepository.Lote> promediados = conExistencia.isEmpty() ? conPrecio : conExistencia;
            Map<String, long[]> sumas = new LinkedHashMap<>(); // presentación → {suma, lotes}
            for (LoteRepository.Lote lote : promediados) {
                for (Map.Entry<String, Long> e : precios.get(lote.id()).entrySet()) {
                    long[] s = sumas.computeIfAbsent(e.getKey(), k -> new long[2]);
                    s[0] += e.getValue();
                    s[1]++;
                }
            }
            Map<String, Long> promedio = new LinkedHashMap<>();
            sumas.forEach((presentacion, s) -> promedio.put(presentacion,
                    BigDecimal.valueOf(s[0]).divide(BigDecimal.valueOf(s[1]), 0, RoundingMode.HALF_UP).longValue()));
            return new PreciosPromedio(promedio, promediados.size(), !conExistencia.isEmpty());
        });
    }

    /** Valor de la mercancía al precio de venta de la presentación principal. */
    /** Las presentaciones que se venderían en menos de lo que costaron; vacío si todas dejan algo. */
    public static List<String> bajoCosto(ProductoCatalogo producto, Map<String, Long> precios, long costoBaseCentavos) {
        if (costoBaseCentavos <= 0) {
            return List.of();
        }
        return producto.presentaciones().stream().filter(p -> p.activo() && precios.getOrDefault(p.id(), 0L) > 0)
                .filter(p -> precios.get(p.id()) < Dinero.importe(costoBaseCentavos, p.factor()))
                .map(p -> p.nombre() + " a " + Dinero.formatear(precios.get(p.id())) + " y cuesta "
                        + Dinero.formatear(Dinero.importe(costoBaseCentavos, p.factor()))).toList();
    }

    public static long valorVenta(ProductoCatalogo producto, BigDecimal cantidad, Map<String, Long> precios) {
        Presentacion principal = producto.principal();
        Long precio = principal == null ? null : precios.get(principal.id());
        if (precio == null) {
            return 0;
        }
        return cantidad.divide(principal.factor(), 10, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(precio)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    /** Registra el surtido. Si viene de una orden de reabastecimiento, la marca como aprobada. */
    public Detalle registrar(Sucursal sucursal, FormaPago formaPago, List<Linea> lineas, String notas, Usuario quien,
                             String ordenId) {
        return registrarConOrdenes(sucursal, formaPago, lineas, notas, quien, ordenId == null ? List.of() : List.of(ordenId));
    }

    /** Registra el surtido y aprueba, ligadas a él, las órdenes de reabastecimiento que atiende. */
    public Detalle registrarConOrdenes(Sucursal sucursal, FormaPago formaPago, List<Linea> lineas, String notas,
                                       Usuario quien, List<String> ordenIds) {
        return registrarConOrdenes(sucursal, formaPago, lineas, notas, null, quien, ordenIds);
    }

    /** También anota quién lo preparó y quién lo lleva, si se dijo. */
    public Detalle registrarConOrdenes(Sucursal sucursal, FormaPago formaPago, List<Linea> lineas, String notas,
                                       LlegadaSurtidoService.Encargados encargados, Usuario quien, List<String> ordenIds) {
        return registrarConOrdenes(sucursal, formaPago, lineas, notas, encargados, quien, ordenIds, 0);
    }

    /**
     * @param envioCentavos lo que costó llevarlo (gasolina, flete). Se reparte entre los productos según lo que cuestan y
     *                      queda en su costo en la tienda, para que la ganancia salga real. No se le cobra a la sucursal.
     */
    public Detalle registrarConOrdenes(Sucursal sucursal, FormaPago formaPago, List<Linea> lineas, String notas,
                                       LlegadaSurtidoService.Encargados encargados, Usuario quien, List<String> ordenIds,
                                       long envioCentavos) {
        return registrarConOrdenes(sucursal, formaPago, lineas, notas, encargados, quien, ordenIds, envioCentavos,
                List.of());
    }

    /** @param dejarPedidos productos de los que se manda solo una parte y el resto se le queda pedido a la tienda. */
    public Detalle registrarConOrdenes(Sucursal sucursal, FormaPago formaPago, List<Linea> lineas, String notas,
                                       LlegadaSurtidoService.Encargados encargados, Usuario quien, List<String> ordenIds,
                                       long envioCentavos, List<String> dejarPedidos) {
        return registrarConOrdenes(sucursal, formaPago, lineas, notas, encargados, quien, ordenIds, envioCentavos,
                dejarPedidos, List.of(), null);
    }

    /**
     * @param descartar productos de los que se manda solo una parte y lo demás ya no se va a mandar
     * @param porQue    por qué ya no se manda; obligatorio si hay algo que descartar
     */
    public Detalle registrarConOrdenes(Sucursal sucursal, FormaPago formaPago, List<Linea> lineas, String notas,
                                       LlegadaSurtidoService.Encargados encargados, Usuario quien, List<String> ordenIds,
                                       long envioCentavos, List<String> dejarPedidos, List<String> descartar, String porQue) {
        validar(sucursal, lineas);
        if (!descartar.isEmpty() && (porQue == null || porQue.isBlank())) {
            throw new IllegalArgumentException("Escribe por qué ya no se manda lo que falta.");
        }
        if (envioCentavos < 0) {
            throw new IllegalArgumentException("El costo del envío no puede ser negativo.");
        }
        Permisos.exigirAdministrador(quien, "surtir sucursales");
        String surtidoId = Ids.nuevo();
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            registrar(c, surtidoId, sucursal, formaPago, lineas, notas, quien, ordenIds, Map.of(), Map.of(), envioCentavos,
                    true);
            LlegadaSurtidoService.guardarEncargados(c, surtidoId, encargados, quien);
            for (String productoId : dejarPedidos) {
                reabastecimiento.dejarPedido(c, sucursal.id(), productoId, quien, dispositivoId);
            }
            for (String productoId : descartar) {
                reabastecimiento.descartar(c, sucursal.id(), productoId, porQue.strip(), quien, dispositivoId);
            }
            return null;
        });
        return detalle(surtidoId);
    }

    static void validar(Sucursal sucursal, List<Linea> lineas) {
        if (sucursal == null || sucursal.esAlmacen()) {
            throw new IllegalArgumentException("Elige la sucursal a surtir.");
        }
        if (lineas.isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un producto.");
        }
        java.util.Set<String> vistos = new java.util.HashSet<>();
        for (Linea l : lineas) {
            if (l.cantidad() == null || l.producto().unidad().normalizar(l.cantidad()).signum() <= 0) {
                throw new IllegalArgumentException("La cantidad de " + l.producto().nombre() + " debe ser mayor a cero.");
            }
            Cantidades.exigirCompletas(l.producto().nombre(), l.producto().unidad(), l.cantidad());
            if (l.cobro() != null && l.cobro() <= 0) {
                throw new IllegalArgumentException("Lo que se le cobra a la tienda por " + l.producto().nombre()
                        + " debe ser mayor a cero. Para cobrar lo de siempre, déjalo vacío.");
            }
            if (l.cobro() != null && (l.porQue() == null || l.porQue().isBlank())) {
                throw new IllegalArgumentException("Escribe por qué le cobras distinto a la tienda " + l.producto().nombre() + ".");
            }
            if (!vistos.add(l.producto().id())) {
                throw new IllegalArgumentException(l.producto().nombre() + " está dos veces: déjalo en un solo renglón.");
            }
            for (Presentacion p : l.producto().presentaciones()) {
                if (p.activo() && (l.precios().get(p.id()) == null || l.precios().get(p.id()) <= 0)) {
                    throw new IllegalArgumentException("Falta el precio de " + l.producto().nombre() + " · "
                            + p.nombre() + ".");
                }
            }
        }
    }

    /**
     * Registra el surtido dentro de una transacción ya abierta.
     *
     * @param seCobra    si la tienda deberá esta mercancía al recibirla (también la de contado, hasta que se confirme su pago)
     * @param lotesFijos producto → entradas del almacén de las que debe salir; los demás salen de la más antigua
     * @param importes   producto → lo que se le cobra, si ya está decidido (lo que se le descontó a la otra tienda)
     */
    void registrar(Connection c, String surtidoId, Sucursal sucursal, FormaPago formaPago, List<Linea> lineas, String notas,
                   Usuario quien, List<String> ordenIds, Map<String, List<String>> lotesFijos, Map<String, Long> importes,
                   boolean seCobra) throws SQLException {
        registrar(c, surtidoId, sucursal, formaPago, lineas, notas, quien, ordenIds, lotesFijos, importes, 0, seCobra);
    }

    private void registrar(Connection c, String surtidoId, Sucursal sucursal, FormaPago formaPago, List<Linea> lineas,
                           String notas, Usuario quien, List<String> ordenIds, Map<String, List<String>> lotesFijos,
                           Map<String, Long> importes, long envioCentavos, boolean seCobra) throws SQLException {
        java.util.Set<String> suspendidos = new com.cremerias.puntoventa.repository.SuspensionRepository()
                .deSucursal(c, sucursal.id());
        for (Linea l : lineas) {
            if (suspendidos.contains(l.producto().id())) {
                throw new IllegalStateException(sucursal.nombre() + " dejó de vender " + l.producto().nombre()
                        + ". Si lo va a vender otra vez, márcala en «¿Dónde se vende?».");
            }
        }
        String folio = bitacora.siguienteFolio(c, AccionBitacora.SURTIDO.prefijo(), dispositivoId);
        ReglaPrecio.Canal canal = canal(c, sucursal.id());
        List<long[]> totales = new ArrayList<>();
        List<PrecioInterno> internos = new ArrayList<>();
        List<String> especiales = new ArrayList<>();
        long costoTotal = 0;
        long ventaTotal = 0;
        long internoTotal = 0;
        List<List<AlmacenService.SalidaLote>> salidasPorLinea = new ArrayList<>();
        for (Linea l : lineas) {
            List<AlmacenService.SalidaLote> salidas = almacen.salidaParaSurtir(c, l.producto(), l.cantidad(),
                    lotesFijos.get(l.producto().id()));
            long costo = salidas.stream().mapToLong(AlmacenService.SalidaLote::costoCentavos).sum();
            long venta = valorVenta(l.producto(), l.cantidad(), l.precios());
            PrecioInterno interno = precioInterno(c, sucursal.id(), l.producto(), costo,
                    // De tienda a tienda sale una entrada en particular: se cobra con su costo, no con el promedio.
                    lotesFijos.containsKey(l.producto().id()) ? 0
                            : costoPromedio(lotes.paraVender(c, l.producto().id(), almacen.almacenId()), l.cantidad()));
            Long yaDecidido = importes.get(l.producto().id());
            if (!seCobra) {
                interno = new PrecioInterno(0, null); // así se sabe, al recibirlo, que no se le cobra
            } else if (yaDecidido != null) {
                interno = new PrecioInterno(yaDecidido, null);
            } else if (l.cobro() != null) {
                long importe = Math.max(1, Dinero.importe(l.cobro(), l.cantidad()));
                especiales.add(l.producto().nombre() + " a " + Dinero.formatear(l.cobro())
                        + (l.producto().unidad() == Unidad.KG ? " por kilo" : " por pieza") + " (lo normal eran "
                        + Dinero.formatear(interno.importeCentavos()) + " y se cobran " + Dinero.formatear(importe) + "). Motivo: " + l.porQue().strip());
                interno = new PrecioInterno(importe, null);
            }
            salidasPorLinea.add(salidas);
            totales.add(new long[]{costo, venta});
            internos.add(interno);
            costoTotal += costo;
            ventaTotal += venta;
            internoTotal += interno.importeCentavos();
        }
        if (envioCentavos > 0) {
            if (costoTotal <= 0) {
                throw new IllegalArgumentException("Esta mercancía no tiene costo: no se puede repartir el envío. Déjalo vacío.");
            }
            notas = (notas == null || notas.isBlank() ? "" : notas.strip() + " · ") + "Envío " + Dinero.formatear(envioCentavos)
                    + " (no se le cobra a la tienda)";
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO surtidos (id, folio, sucursal_id, forma_pago, total_costo_centavos, total_venta_centavos,
                                      usuario_id, fecha, notas, total_interno_centavos, canal, requiere_recepcion)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)""")) {
            ps.setString(1, surtidoId);
            ps.setString(2, folio);
            ps.setString(3, sucursal.id());
            ps.setString(4, formaPago.name());
            ps.setLong(5, costoTotal);
            ps.setLong(6, ventaTotal);
            ps.setString(7, quien.id());
            ps.setString(8, Tiempo.ahora());
            ps.setString(9, notas == null || notas.isBlank() ? null : notas.strip());
            ps.setLong(10, internoTotal);
            ps.setString(11, canal.name());
            ps.executeUpdate();
        }
        int renglon = 0;
        for (int i = 0; i < lineas.size(); i++) {
            Linea l = lineas.get(i);
            for (AlmacenService.SalidaLote s : salidasPorLinea.get(i)) {
                inventario.registrar(c, l.producto().id(), almacen.almacenId(), s.lote().id(), "SURTIDO_SALIDA",
                        s.cantidad().negate(), surtidoId, quien.id(), "Surtido " + folio);
            }
            PrecioInterno interno = internos.get(i);
            // Un renglón por cada fecha de caducidad. El último se lleva los centavos: entre todos suman lo mismo.
            java.time.Instant entra = Tiempo.leer(Tiempo.ahora());
            BigDecimal van = BigDecimal.ZERO;
            for (CaducidadRepository.Grupo<AlmacenService.SalidaLote> g : caducidades.porFecha(c, salidasPorLinea.get(i),
                    s -> s.lote().id())) {
                BigDecimal cantidad = g.salidas().stream().map(AlmacenService.SalidaLote::cantidad)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                long costo = g.salidas().stream().mapToLong(AlmacenService.SalidaLote::costoCentavos).sum();
                long venta = RecepcionSurtidoService.tramo(totales.get(i)[1], van, cantidad, l.cantidad());
                long importe = RecepcionSurtidoService.tramo(interno.importeCentavos(), van, cantidad, l.cantidad());
                van = van.add(cantidad);
                BigDecimal conEnvio = envioCentavos == 0 ? BigDecimal.valueOf(costo) : BigDecimal.valueOf(costo)
                        .add(BigDecimal.valueOf(envioCentavos).multiply(BigDecimal.valueOf(costo))
                                .divide(BigDecimal.valueOf(costoTotal), 4, RoundingMode.HALF_UP));
                long costoUnitario = conEnvio.divide(cantidad, 0, RoundingMode.HALF_UP).longValue();
                String lote = lotes.insertar(c, folio, l.producto().id(), sucursal.id(), "SURTIDO", surtidoId,
                        cantidad, costoUnitario, quien.id(), Tiempo.formatear(entra));
                entra = entra.plusMillis(1);
                if (g.caduca() != null) {
                    caducidades.poner(c, lote, g.caduca(), quien.id());
                }
                for (Map.Entry<String, Long> precio : l.precios().entrySet()) {
                    lotes.insertarPrecio(c, lote, precio.getKey(), precio.getValue());
                }
                inventario.registrar(c, l.producto().id(), sucursal.id(), lote, "SURTIDO_ENTRADA", cantidad,
                        surtidoId, quien.id(), "Surtido " + folio);
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO surtido_detalle (id, surtido_id, renglon, producto_id, cantidad, costo_total_centavos,
                                                     valor_venta_centavos, lote_destino_id, importe_interno_centavos,
                                                     regla_precio_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                    ps.setString(1, Ids.nuevo());
                    ps.setString(2, surtidoId);
                    ps.setInt(3, ++renglon);
                    ps.setString(4, l.producto().id());
                    ps.setBigDecimal(5, cantidad);
                    ps.setLong(6, costo);
                    ps.setLong(7, venta);
                    ps.setString(8, lote);
                    ps.setLong(9, importe);
                    ps.setString(10, interno.regla() == null ? null : interno.regla().id());
                    ps.executeUpdate();
                }
            }
        }
        // La tienda lo debe cuando lo recibe, a crédito o de contado (ver RecepcionSurtidoService.cobrarLoRecibido).
        RecepcionSurtidoService.noCobrarDosVeces(c, bitacora, dispositivoId, sucursal.id(), quien);
        List<String> folios = new ArrayList<>();
        for (String ordenId : ordenIds) {
            ordenes.resolver(c, ordenId, "APROBADA", quien.id(), null, surtidoId);
            ordenes.porId(c, ordenId).map(OrdenRepository.Orden::folio).ifPresent(folios::add);
        }
        // Si solo se mandó una parte y la tienda sigue en su mínimo, lo que falta se vuelve a pedir.
        if (!ordenIds.isEmpty()) {
            for (Linea l : lineas) {
                reabastecimiento.revisar(c, sucursal.id(), l.producto().id(), quien, dispositivoId);
            }
        }
        // Con cientos de pedidos, la lista de folios tapaba lo demás: cada pedido ya guarda qué surtido lo llevó.
        String orden = folios.isEmpty() ? "" : folios.size() > 5 ? " · surte " + folios.size() + " pedidos"
                : (folios.size() == 1 ? " · surte el pedido " : " · surte los pedidos ") + String.join(", ", folios);
        bitacora.registrar(c, AccionBitacora.SURTIDO, quien, dispositivoId, "surtidos", surtidoId,
                "A " + sucursal.nombre() + " (" + formaPago.nombre().toLowerCase() + "): "
                        + EnPalabras.plural(lineas.size(), "producto", "productos") + ", costo " + Dinero.formatear(costoTotal)
                        + (internoTotal == costoTotal ? "" : ", precio interno " + Dinero.formatear(internoTotal))
                        + ", valor de venta " + Dinero.formatear(ventaTotal) + orden
                        + (especiales.isEmpty() ? "" : ". Precio especial a la tienda: " + String.join("; ", especiales)), folio);
    }

    /**
     * Lo que costó cada unidad de un lote sin el envío: al regresar al almacén el viaje ya no cuenta, y si contara subiría
     * el precio sugerido de esa mercancía.
     */
    static long costoSinEnvio(Connection c, String loteId, long costoDelLote) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT costo_total_centavos, cantidad FROM surtido_detalle WHERE lote_destino_id = ?")) {
            ps.setString(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? BigDecimal.valueOf(rs.getLong(1)).divide(BigDecimal.valueOf(rs.getDouble(2)), 0,
                        RoundingMode.HALF_UP).longValue() : costoDelLote;
            }
        }
    }

    /** Lo mismo para esa cantidad: lo último que regresa se lleva los centavos que faltaban. */
    static long costoSinEnvio(Connection c, LoteRepository.Lote lote, BigDecimal cantidad) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT costo_total_centavos * 1.0 / cantidad FROM surtido_detalle WHERE lote_destino_id = ?")) {
            ps.setString(1, lote.id());
            try (ResultSet rs = ps.executeQuery()) {
                return !rs.next() ? lote.costoDe(cantidad) : new LoteRepository.Lote(lote.id(), lote.folio(),
                        lote.productoId(), lote.sucursalId(), lote.origen(), lote.cantidadInicial(), lote.existencia(),
                        lote.costoUnitarioCentavos(), lote.fechaIngreso(), BigDecimal.valueOf(rs.getDouble(1))).costoDe(cantidad);
            }
        }
    }

    public List<Resumen> listar(LocalDate desde, LocalDate hasta, String sucursalId) {
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT_RESUMEN + """
                    WHERE t.fecha >= ? AND t.fecha < ? AND (? IS NULL OR t.sucursal_id = ?)
                    ORDER BY t.fecha DESC""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, sucursalId);
                ps.setString(4, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Resumen> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(resumen(rs));
                    }
                    return lista;
                }
            }
        });
    }

    /**
     * Lo que se escribió a mano en un surtido, para corregirlo sin volver a ponerlo todo.
     *
     * @param precios    producto → presentación → precio de venta
     * @param especiales producto → lo que se le cobra a la tienda por kilo o por pieza, si no era lo de siempre
     */
    public record Escrito(long envioCentavos, String notas, Map<String, Map<String, Long>> precios,
                          Map<String, Especial> especiales) {

        public static final Escrito NADA = new Escrito(0, null, Map.of(), Map.of());
    }

    public record Especial(long cobroCentavos, String porQue) {
    }

    private static final java.util.regex.Pattern ENVIO = java.util.regex.Pattern.compile(
            "(?:^| · )Envío \\$([\\d,]+\\.\\d{2}) \\(no se le cobra a la tienda\\)$");

    public Escrito escrito(String surtidoId, Map<String, ProductoCatalogo> productos) {
        record Cobrado(BigDecimal cantidad, long interno) {
        }
        Map<String, Cobrado> cobrados = new HashMap<>();
        Map<String, Map<String, Long>> puestos = new HashMap<>();
        String[] textos = database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.producto_id, d.lote_destino_id, d.cantidad, COALESCE(d.importe_interno_centavos, d.costo_total_centavos)
                    FROM surtido_detalle d WHERE d.surtido_id = ?""")) {
                ps.setString(1, surtidoId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        cobrados.merge(rs.getString(1), new Cobrado(BigDecimal.valueOf(rs.getDouble(3)), rs.getLong(4)),
                                (x, y) -> new Cobrado(x.cantidad().add(y.cantidad()), x.interno() + y.interno()));
                        try (PreparedStatement pp = c.prepareStatement(
                                "SELECT presentacion_id, precio_centavos FROM lote_precios WHERE lote_id = ?")) {
                            pp.setString(1, rs.getString(2));
                            try (ResultSet rp = pp.executeQuery()) {
                                while (rp.next()) {
                                    puestos.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rp.getString(1), rp.getLong(2));
                                }
                            }
                        }
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT t.notas, (SELECT b.descripcion FROM bitacora b WHERE b.accion = 'SURTIDO' AND b.entidad_id = t.id)
                    FROM surtidos t WHERE t.id = ?""")) {
                ps.setString(1, surtidoId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? new String[]{rs.getString(1), rs.getString(2)} : new String[2];
                }
            }
        });
        String notas = textos[0];
        long envio = 0;
        var m = ENVIO.matcher(notas == null ? "" : notas);
        if (m.find()) {
            envio = new BigDecimal(m.group(1).replace(",", "")).movePointRight(2).longValueExact();
            notas = notas.substring(0, m.start());
        }
        Map<String, Especial> especiales = new HashMap<>();
        String hecho = textos[1] == null ? "" : textos[1];
        cobrados.forEach((id, x) -> {
            ProductoCatalogo p = productos.get(id);
            String marca = p == null ? null : p.nombre() + " a ";
            int i = marca == null || !hecho.contains(". Precio especial a la tienda: ") ? -1
                    : hecho.indexOf(marca, hecho.indexOf(". Precio especial a la tienda: "));
            int motivo = i < 0 ? -1 : hecho.indexOf("). Motivo: ", i);
            if (motivo >= 0) {
                String resto = hecho.substring(motivo + "). Motivo: ".length());
                // Detrás puede venir el de otro producto: «; Queso a $90.00 por kilo (lo normal eran…».
                String porQue = resto.split("; [^;]+ a \\$[\\d,.]+ por (?:kilo|pieza) \\(lo normal eran ", 2)[0];
                especiales.put(id, new Especial(BigDecimal.valueOf(x.interno()).divide(x.cantidad(), 0, RoundingMode.HALF_UP)
                        .longValue(), porQue));
            }
        });
        return new Escrito(envio, notas == null || notas.isBlank() ? null : notas, puestos, especiales);
    }

    /** Producto y cantidad (en su unidad base) de un surtido, en el orden en que se capturó. */
    public record CantidadSurtida(String productoId, BigDecimal cantidad) {
    }

    /** Lo que llevó un surtido, para repetirlo (las sucursales suelen pedir casi lo mismo cada vez). */
    public List<CantidadSurtida> cantidades(String surtidoId) {
        return database.con(c -> {
            List<CantidadSurtida> lista = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT producto_id, SUM(cantidad) FROM surtido_detalle WHERE surtido_id = ?
                    GROUP BY producto_id ORDER BY MIN(renglon)""")) {
                ps.setString(1, surtidoId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        lista.add(new CantidadSurtida(rs.getString(1),
                                BigDecimal.valueOf(rs.getDouble(2)).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros()));
                    }
                }
            }
            return lista;
        });
    }

    public Detalle detalle(String surtidoId) {
        return database.con(c -> {
            Resumen resumen;
            String notas;
            String sucursalId;
            try (PreparedStatement ps = c.prepareStatement(SELECT_RESUMEN + " WHERE t.id = ?")) {
                ps.setString(1, surtidoId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("No existe el surtido.");
                    }
                    resumen = resumen(rs);
                    notas = rs.getString("notas");
                    sucursalId = rs.getString("sucursal_id");
                }
            }
            Map<String, String> nombresPresentacion = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT id, nombre FROM presentaciones");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    nombresPresentacion.put(rs.getString(1), rs.getString(2));
                }
            }
            List<DetalleLinea> lineas = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.lote_destino_id, p.nombre || """ + RecepcionSurtidoService.CON_SU_FECHA + """
                           , p.unidad, d.cantidad, d.costo_total_centavos, d.valor_venta_centavos,
                           COALESCE(d.importe_interno_centavos, d.costo_total_centavos) AS interno
                    FROM surtido_detalle d JOIN productos p ON p.id = d.producto_id
                    WHERE d.surtido_id = ? ORDER BY d.renglon""")) {
                ps.setString(1, surtidoId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Long> precios = new LinkedHashMap<>();
                        try (PreparedStatement pp = c.prepareStatement("""
                                SELECT lp.presentacion_id, lp.precio_centavos FROM lote_precios lp
                                JOIN presentaciones pr ON pr.id = lp.presentacion_id
                                WHERE lp.lote_id = ? ORDER BY pr.es_principal DESC, pr.factor""")) {
                            pp.setString(1, rs.getString(1));
                            try (ResultSet rp = pp.executeQuery()) {
                                while (rp.next()) {
                                    precios.put(nombresPresentacion.get(rp.getString(1)), rp.getLong(2));
                                }
                            }
                        }
                        lineas.add(new DetalleLinea(rs.getString(2), Unidad.valueOf(rs.getString(3)),
                                BigDecimal.valueOf(rs.getDouble(4)).setScale(3, RoundingMode.HALF_UP), rs.getLong(5),
                                rs.getLong(6), precios, rs.getLong("interno")));
                    }
                }
            }
            return new Detalle(resumen, lineas, notas, CreditoService.saldo(c, sucursalId),
                    LlegadaSurtidoService.encargados(c, surtidoId));
        });
    }

    private static final String SELECT_RESUMEN = """
            SELECT t.id, t.folio, t.fecha, s.nombre AS sucursal, t.forma_pago, t.total_costo_centavos,
                   t.total_venta_centavos, t.notas, t.sucursal_id, u.nombre_completo AS usuario,
                   COALESCE(t.total_interno_centavos, t.total_costo_centavos) AS total_interno,
                   (SELECT COUNT(DISTINCT d.producto_id) FROM surtido_detalle d WHERE d.surtido_id = t.id) AS productos,
                   (SELECT GROUP_CONCAT(o.folio, ', ') FROM ordenes_reabastecimiento o WHERE o.surtido_id = t.id) AS orden
            FROM surtidos t
            JOIN sucursales s ON s.id = t.sucursal_id
            JOIN usuarios u ON u.id = t.usuario_id
            """;

    private static Resumen resumen(ResultSet rs) throws java.sql.SQLException {
        return new Resumen(rs.getString("id"), rs.getString("folio"), Tiempo.leer(rs.getString("fecha")),
                rs.getString("sucursal"), FormaPago.valueOf(rs.getString("forma_pago")),
                rs.getLong("total_costo_centavos"), rs.getLong("total_venta_centavos"), rs.getInt("productos"),
                rs.getString("usuario"), rs.getString("orden"), rs.getString("sucursal_id"), rs.getLong("total_interno"));
    }
}
