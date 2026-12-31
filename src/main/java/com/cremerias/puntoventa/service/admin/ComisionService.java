package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.CondicionComisionRepository;
import com.cremerias.puntoventa.repository.PagoPersonalRepository;
import com.cremerias.puntoventa.repository.PagoPersonalRepository.Bono;
import com.cremerias.puntoventa.repository.VentaRepository;
import com.cremerias.puntoventa.repository.VigenciaComisionRepository;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Masa;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Comisiones para los empleados:
 * <ul>
 *   <li>Meta de producto: al vender cierta cantidad (gramos o piezas) de un producto en el periodo.</li>
 *   <li>Meta de venta: al vender cierto importe en el periodo.</li>
 *   <li>Por producto vendido: una comisión por cada cierta cantidad vendida de un producto.</li>
 * </ul>
 */
public class ComisionService {

    public enum Tipo {
        META_CANTIDAD("Meta de producto"),
        META_TOTAL("Meta de venta"),
        POR_CANTIDAD("Por producto vendido"),
        /** Un porcentaje de lo ganado (precio menos costo). Se guarda aparte, en comisiones_ganancia. */
        POR_GANANCIA("Por ganancia");

        private final String nombre;

        Tipo(String nombre) {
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

    /** En qué se mide la meta de producto: gramos (gramaje neto vendido) o piezas. */
    public enum Medida {
        GRAMOS("Peso"), UNIDADES("Piezas");

        private final String nombre;

        Medida(String nombre) {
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

    public enum Periodo {
        DIARIO("Diario"), SEMANAL("Semanal"), MENSUAL("Mensual");

        private final String nombre;

        Periodo(String nombre) {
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

    /** Cómo se divide entre el equipo lo que ganaron juntos. */
    public enum Reparto {
        IGUAL("Partes iguales"), SEGUN_VENTA("Según lo que vendió cada quien");

        private final String nombre;

        Reparto(String nombre) {
            this.nombre = nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    /** Con esto termina la condición de las que no se juntan; así también se reconocen las ya pagadas. */
    private static final String SOLO_LA_MEJOR = " · solo se paga la mejor";

    /**
     * Lo que se le puede agregar a cualquier comisión.
     *
     * @param presentacionId solo cuenta lo vendido en esa presentación (por caja); nulo: cualquiera
     * @param reparto        nulo: cada quien gana lo suyo; si no, la meta es de toda la tienda junta y se divide entre
     *                       quienes vendieron ahí en el periodo
     * @param topeCentavos   lo más que se le paga a cada persona en el periodo; 0: sin tope
     * @param soloLaMejor    si alguien gana varias de estas en el mismo periodo, solo se le paga la que más le deja
     */
    public record Extras(String presentacionId, String presentacion, Reparto reparto, long topeCentavos, boolean soloLaMejor) {

        public static final Extras NINGUNO = new Extras(null, null, null, 0, false);

        private String texto() {
            return (reparto == null ? "" : reparto == Reparto.IGUAL ? " · en equipo, partes iguales" : " · en equipo, según lo que vendió cada quien")
                    + (topeCentavos > 0 ? " · hasta " + Dinero.formatear(topeCentavos) + " por persona" : "")
                    + (soloLaMejor ? SOLO_LA_MEJOR : "");
        }
    }

    /**
     * Regla de comisión. usuarioId/sucursalId nulos = aplica a todos.
     * {@code cantidadMeta} está en gramos si la medida es GRAMOS, o en unidades base si es UNIDADES.
     * Solo cuentan las ventas de {@code desde} a {@code hasta}, los dos incluidos; nulos = sin límite.
     */
    public record Regla(String id, String folio, String nombre, Tipo tipo, Medida medida, String productoId,
                        String producto, Unidad unidad, BigDecimal cantidadMeta, long importeMetaCentavos,
                        long comisionCentavos, Periodo periodo, String usuarioId, String usuario, String sucursalId,
                        String sucursal, boolean activo, BigDecimal porcentaje, String categoriaId, String categoria,
                        LocalDate desde, LocalDate hasta, Extras extras) {

        public Regla {
            extras = extras == null ? Extras.NINGUNO : extras;
        }

        public Regla(String id, String folio, String nombre, Tipo tipo, Medida medida, String productoId,
                     String producto, Unidad unidad, BigDecimal cantidadMeta, long importeMetaCentavos,
                     long comisionCentavos, Periodo periodo, String usuarioId, String usuario, String sucursalId,
                     String sucursal, boolean activo) {
            this(id, folio, nombre, tipo, medida, productoId, producto, unidad, cantidadMeta, importeMetaCentavos,
                    comisionCentavos, periodo, usuarioId, usuario, sucursalId, sucursal, activo, null, null, null, null, null, null);
        }

        /** @param categoriaId null para todos los productos */
        public static Regla porGanancia(String id, String folio, String nombre, BigDecimal porcentaje,
                                        String categoriaId, String categoria, Periodo periodo, String usuarioId,
                                        String usuario, String sucursalId, String sucursal, boolean activo) {
            return new Regla(id, folio, nombre, Tipo.POR_GANANCIA, Medida.UNIDADES, null, null, null, null, 0, 0,
                    periodo, usuarioId, usuario, sucursalId, sucursal, activo, porcentaje, categoriaId, categoria,
                    null, null, null);
        }

        public Regla con(Extras nuevos) {
            return new Regla(id, folio, nombre, tipo, medida, productoId, producto, unidad, cantidadMeta, importeMetaCentavos,
                    comisionCentavos, periodo, usuarioId, usuario, sucursalId, sucursal, activo, porcentaje, categoriaId,
                    categoria, desde, hasta, nuevos);
        }

        public boolean enEquipo() {
            return extras.reparto() != null;
        }

        public Regla conFechas(LocalDate nuevoDesde, LocalDate nuevoHasta) {
            return new Regla(id, folio, nombre, tipo, medida, productoId, producto, unidad, cantidadMeta, importeMetaCentavos,
                    comisionCentavos, periodo, usuarioId, usuario, sucursalId, sucursal, activo, porcentaje, categoriaId,
                    categoria, nuevoDesde, nuevoHasta, extras);
        }

        public boolean valeEn(LocalDate dia) {
            return (desde == null || !dia.isBefore(desde)) && (hasta == null || !dia.isAfter(hasta));
        }

        /** «Vale del 5 ene 2027 al 10 ene 2027»; vacío si vale siempre. */
        public String fechas() {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("es-MX"));
            return desde == null && hasta == null ? "" : desde == null ? "Vale hasta el " + f.format(hasta)
                    : hasta == null ? "Vale desde el " + f.format(desde)
                    : "Vale del " + f.format(desde) + " al " + f.format(hasta);
        }

        private String condicion() {
            return descripcion() + (fechas().isEmpty() ? "" : " · " + fechas());
        }

        /** Lo que se pagó pedía lo mismo que hoy, y las fechas de hoy no le quitan días a ese periodo. */
        private boolean esLaDe(Bono b) {
            return b.condicion().equals(condicion())
                    || b.condicion().split(" · Vale ")[0].equals(descripcion()) && valeEn(b.inicio()) && valeEn(b.fin());
        }

        /** "$50.00 al vender 5 kg de Queso Oaxaca": primero cuánto se paga, que es lo que no debe cortarse. */
        public String descripcion() {
            return switch (tipo) {
                case META_CANTIDAD -> Dinero.formatear(comisionCentavos) + " al vender " + meta() + " de " + (producto == null ? "todos los productos" : producto);
                case META_TOTAL -> Dinero.formatear(comisionCentavos) + " al vender "
                        + Dinero.formatear(importeMetaCentavos);
                case POR_CANTIDAD -> Dinero.formatear(comisionCentavos) + " por cada " + meta() + " de " + producto;
                case POR_GANANCIA -> porcentaje.stripTrailingZeros().toPlainString() + " % de lo que se gana en "
                        + (categoria == null ? "todo lo que venda" : categoria);
            } + extras.texto();
        }

        private String meta() {
            return enSuMedida(this, cantidadMeta);
        }
    }

    /**
     * Comisión ganada por un empleado con una regla en un periodo.
     *
     * @param regla      nula si ya se pagó y la regla se eliminó después
     * @param condicion  lo que pedía la regla; en una pagada, lo que pedía el día que se pagó
     * @param pagoId     nulo si falta pagarla
     * @param diferencia en una pagada con su regla igual, cuánto más (o menos) saldría con las ventas de hoy
     */
    public record Ganada(String usuarioId, String usuario, Regla regla, String nombre, String condicion, String periodo,
                         LocalDate inicio, LocalDate fin, String logrado, long comisionCentavos, String pagoId,
                         long diferencia) {

        private static Ganada de(Venta v, Regla r, String logrado, long comision) {
            return new Ganada(v.usuarioId(), v.usuario(), r, r.nombre(), r.condicion(),
                    ComisionService.periodo(r.periodo(), v.dia()), ComisionService.inicio(r.periodo(), v.dia()),
                    ComisionService.fin(r.periodo(), v.dia()), logrado, comision, null, 0);
        }

        public boolean pagada() {
            return pagoId != null;
        }

        /** Falta pagarla y su periodo ya terminó: mientras corre, puede cambiar. */
        public boolean porPagar(LocalDate hoy) {
            return pagoId == null && fin.isBefore(hoy);
        }

        private boolean mismoPeriodo(Bono b) {
            return inicio.equals(b.inicio()) && fin.equals(b.fin());
        }
    }

    /**
     * Cómo va una persona con una meta en el periodo que corre hoy.
     *
     * @param falta nulo si ya la cumplió
     * @param parte de 0 a 1, para la barra
     */
    public record Avance(String usuario, Regla regla, String periodo, String lleva, String falta, double parte) {
        public boolean cumplida() {
            return falta == null;
        }
    }

    /** Lo que dejó y lo que se le pagó a una persona en un mes. */
    public record Pago(String usuarioId, String nombre, long vendio, long ganancia, long sueldo, long comision) {
        public long total() {
            return sueldo + comision;
        }

        /** Lo que recibiría si solo se le pagara ese porcentaje de la ganancia. */
        public long conPorcentaje(BigDecimal porcentaje) {
            return BigDecimal.valueOf(Math.max(0, ganancia)).multiply(porcentaje)
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
        }
    }

    /** Una venta que cuenta para una comisión. {@code cuanto}: lo que sumó, en lo que mide la comisión. */
    public record Aporte(String ventaId, String folio, java.time.Instant fecha, String sucursal, long total, String cuanto) {
    }

    /** @param suma todo lo de la lista, para compararlo con lo logrado */
    public record DeDonde(List<Aporte> ventas, String suma) {
    }

    private record Venta(String id, String usuarioId, String usuario, String sucursalId, LocalDate dia, long total,
                         Map<String, BigDecimal> cantidades, Map<String, BigDecimal> gramos,
                         Map<String, BigDecimal> presentaciones, Map<String, Long> ganancias) {
    }

    private final Database database;
    private final String dispositivoId;
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final PagoPersonalRepository pagos = new PagoPersonalRepository();
    private final VigenciaComisionRepository vigencias = new VigenciaComisionRepository();
    private final CondicionComisionRepository condiciones = new CondicionComisionRepository();

    public ComisionService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    public List<Regla> reglas() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT r.*, p.nombre AS producto, p.unidad AS unidad_producto, u.nombre_completo AS usuario,
                           s.nombre AS sucursal
                    FROM reglas_comision r
                    LEFT JOIN productos p ON p.id = r.producto_id
                    LEFT JOIN usuarios u ON u.id = r.usuario_id
                    LEFT JOIN sucursales s ON s.id = r.sucursal_id
                    WHERE r.eliminado_en IS NULL
                    ORDER BY r.activo DESC, r.nombre COLLATE NOCASE""");
                 ResultSet rs = ps.executeQuery()) {
                List<Regla> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(new Regla(rs.getString("id"), rs.getString("folio"), rs.getString("nombre"),
                            Tipo.valueOf(rs.getString("tipo")), Medida.valueOf(rs.getString("medida")),
                            rs.getString("producto_id"), rs.getString("producto"),
                            rs.getString("unidad_producto") == null ? null : Unidad.valueOf(rs.getString("unidad_producto")),
                            BigDecimal.valueOf(rs.getDouble("cantidad_meta")).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros(),
                            rs.getLong("importe_meta_centavos"), rs.getLong("comision_centavos"),
                            Periodo.valueOf(rs.getString("periodo")), rs.getString("usuario_id"), rs.getString("usuario"),
                            rs.getString("sucursal_id"), rs.getString("sucursal"), rs.getBoolean("activo")));
                }
                lista.addAll(porGanancia(c));
                Map<String, VigenciaComisionRepository.Fechas> fechas = vigencias.todas(c);
                lista.replaceAll(r -> fechas.containsKey(r.id())
                        ? r.conFechas(fechas.get(r.id()).desde(), fechas.get(r.id()).hasta()) : r);
                Map<String, CondicionComisionRepository.Fila> extras = condiciones.todas(c);
                lista.replaceAll(r -> {
                    CondicionComisionRepository.Fila f = extras.get(r.id());
                    return f == null ? r : r.con(new Extras(f.presentacionId(), f.presentacion(),
                            f.reparto() == null ? null : Reparto.valueOf(f.reparto()), f.topeCentavos(), f.soloLaMejor()));
                });
                return lista;
            }
        });
    }

    private static List<Regla> porGanancia(Connection c) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT r.*, k.nombre AS categoria, u.nombre_completo AS usuario, s.nombre AS sucursal
                FROM comisiones_ganancia r
                LEFT JOIN categorias k ON k.id = r.categoria_id
                LEFT JOIN usuarios u ON u.id = r.usuario_id
                LEFT JOIN sucursales s ON s.id = r.sucursal_id
                WHERE r.eliminado_en IS NULL
                ORDER BY r.activo DESC, r.nombre COLLATE NOCASE""");
             ResultSet rs = ps.executeQuery()) {
            List<Regla> lista = new ArrayList<>();
            while (rs.next()) {
                lista.add(Regla.porGanancia(rs.getString("id"), rs.getString("folio"), rs.getString("nombre"),
                        BigDecimal.valueOf(rs.getDouble("porcentaje")), rs.getString("categoria_id"),
                        rs.getString("categoria"), Periodo.valueOf(rs.getString("periodo")), rs.getString("usuario_id"),
                        rs.getString("usuario"), rs.getString("sucursal_id"), rs.getString("sucursal"),
                        rs.getBoolean("activo")));
            }
            return lista;
        }
    }

    private static String tabla(Regla r) {
        return r.tipo() == Tipo.POR_GANANCIA ? "comisiones_ganancia" : "reglas_comision";
    }

    private static void guardarPorGanancia(Connection c, Regla r, String id, String folio, String ahora)
            throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO comisiones_ganancia (id, folio, nombre, porcentaje, categoria_id, periodo, usuario_id,
                                                 sucursal_id, activo, creado_en, actualizado_en)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET nombre = excluded.nombre, porcentaje = excluded.porcentaje,
                    categoria_id = excluded.categoria_id, periodo = excluded.periodo, usuario_id = excluded.usuario_id,
                    sucursal_id = excluded.sucursal_id, activo = excluded.activo,
                    actualizado_en = excluded.actualizado_en""")) {
            ps.setString(1, id);
            ps.setString(2, folio);
            ps.setString(3, r.nombre().strip());
            ps.setDouble(4, r.porcentaje().doubleValue());
            ps.setString(5, r.categoriaId());
            ps.setString(6, r.periodo().name());
            ps.setString(7, r.usuarioId());
            ps.setString(8, r.sucursalId());
            ps.setBoolean(9, r.activo());
            ps.setString(10, ahora);
            ps.setString(11, ahora);
            ps.executeUpdate();
        }
    }

    /** Crea (id nulo) o edita una regla. Devuelve el folio. */
    public String guardar(Regla r, Usuario quien) {
        Permisos.exigirAdministrador(quien, "guardar reglas de comisión");
        validar(r);
        exigirSinRepetir(r);
        String cambia = r.id() == null ? null : loQueYaNoSeCambia(r);
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String ahora = Tiempo.ahora();
            boolean nueva = r.id() == null;
            String id = nueva ? Ids.nuevo() : r.id();
            if (cambia != null && pagos.tieneBonos(c, id)) {
                throw new IllegalStateException("Esta comisión ya tiene pagos: " + cambia + " no se cambia, porque se pagaría de "
                        + "más o de menos. Ponle fecha en «Hasta» y crea otra que empiece al día siguiente.");
            }
            String folio = bitacora.siguienteFolio(c, AccionBitacora.REGLA_COMISION_CREADA.prefijo(), dispositivoId);
            if (r.tipo() == Tipo.POR_GANANCIA) {
                guardarPorGanancia(c, r, id, folio, ahora);
            } else if (nueva) {
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO reglas_comision (id, folio, nombre, tipo, producto_id, cantidad_meta, importe_meta_centavos,
                                                     comision_centavos, periodo, usuario_id, sucursal_id, activo, medida,
                                                     creado_en, actualizado_en)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                    ps.setString(1, id);
                    ps.setString(2, folio);
                    llenar(ps, 3, r);
                    ps.setString(14, ahora);
                    ps.setString(15, ahora);
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE reglas_comision SET nombre = ?, tipo = ?, producto_id = ?, cantidad_meta = ?,
                               importe_meta_centavos = ?, comision_centavos = ?, periodo = ?, usuario_id = ?,
                               sucursal_id = ?, activo = ?, medida = ?, actualizado_en = ?
                        WHERE id = ?""")) {
                    llenar(ps, 1, r);
                    ps.setString(12, ahora);
                    ps.setString(13, id);
                    ps.executeUpdate();
                }
            }
            vigencias.poner(c, id, r.desde(), r.hasta(), quien.id());
            condiciones.poner(c, id, new CondicionComisionRepository.Fila(r.extras().presentacionId(), null,
                    r.enEquipo() ? r.extras().reparto().name() : null, r.extras().topeCentavos(), r.extras().soloLaMejor()), quien.id());
            return bitacora.registrar(c, nueva ? AccionBitacora.REGLA_COMISION_CREADA : AccionBitacora.REGLA_COMISION_EDITADA,
                    quien, dispositivoId, tabla(r), id, r.nombre().strip() + ": " + r.condicion()
                            + " (" + r.periodo().nombre().toLowerCase() + (r.activo() ? "" : ", inactiva") + ")", folio);
        });
    }

    /** Qué se le quiere cambiar de lo que dice por qué ventas se paga; null si nada de eso cambia. */
    private String loQueYaNoSeCambia(Regla r) {
        Regla antes = reglas().stream().filter(x -> x.id().equals(r.id())).findFirst().orElse(null);
        if (antes == null) {
            return null;
        }
        if (r.periodo() != antes.periodo()) {
            return "su periodo";
        }
        if (!java.util.Objects.equals(r.productoId(), antes.productoId())
                || !java.util.Objects.equals(r.categoriaId(), antes.categoriaId())
                || !java.util.Objects.equals(r.extras().presentacionId(), antes.extras().presentacionId())) {
            return "su producto";
        }
        if (!java.util.Objects.equals(r.usuarioId(), antes.usuarioId())) {
            return "a quién se le paga";
        }
        return java.util.Objects.equals(r.sucursalId(), antes.sucursalId()) ? null : "su tienda";
    }

    /** Si ya se le pagó a alguien con ella: entonces su periodo no se cambia. */
    public boolean tienePagos(Regla r) {
        return database.con(c -> pagos.tieneBonos(c, r.id()));
    }

    /**
     * Lo que ya ganaron en los últimos tres meses, contando lo que va de esta semana o mes, y dejaría de salir por pagar si
     * esa comisión se borra o se apaga. Si
     * otra de las que no se juntan toma su lugar, solo cuenta la diferencia.
     */
    public long sePerderia(Regla r) {
        LocalDate hoy = hoy();
        List<Regla> activas = reglas().stream().filter(Regla::activo).toList();
        if (activas.stream().noneMatch(x -> x.id().equals(r.id()))) {
            return 0;
        }
        return Math.max(0, porPagar(activas, hoy) - porPagar(activas.stream().filter(x -> !x.id().equals(r.id())).toList(), hoy));
    }

    private long porPagar(List<Regla> activas, LocalDate hoy) {
        return calcular(activas, hoy.minusMonths(3), hoy).stream().filter(g -> !g.pagada()).mapToLong(Ganada::comisionCentavos).sum();
    }

    /** Dos comisiones que piden lo mismo a las mismas personas pagarían dos veces por la misma venta. */
    private void exigirSinRepetir(Regla r) {
        if (!r.activo()) {
            return;
        }
        for (Regla otra : reglas()) {
            if (otra.activo() && !otra.id().equals(r.id()) && pideLoMismo(otra, r)) {
                throw new IllegalArgumentException("Ya hay una comisión igual («" + otra.nombre()
                        + "») y se pagarían las dos. Cambia esa en vez de crear otra.");
            }
        }
    }

    /**
     * Las otras comisiones por lo mismo que se le sumarían a alguien (una para todos y otra para una persona). Vacío si ya
     * se dijo que no se juntan o si al editarla no cambió por qué ni a quién se le paga: eso ya se había decidido.
     */
    public List<Regla> tambienPagan(Regla antes, Regla r) {
        if (!r.activo() || antes != null && antes.activo() && porLoMismo(antes, r)
                && java.util.Objects.equals(antes.usuarioId(), r.usuarioId())
                && java.util.Objects.equals(antes.sucursalId(), r.sucursalId())) {
            return List.of();
        }
        return reglas().stream().filter(o -> o.activo() && !o.id().equals(r.id()) && porLoMismo(o, r)
                && seCruzan(o.usuarioId(), r.usuarioId()) && seCruzan(o.sucursalId(), r.sucursalId())
                && !(o.extras().soloLaMejor() && r.extras().soloLaMejor()) && !pideLoMismo(o, r)
                && !seAcaba(o, r) && !seAcaba(r, o)
                && (o.hasta() == null || !o.hasta().isBefore(hoy()))).toList();
    }

    /** Nulo es «todos»: le toca a cualquiera. */
    private static boolean seCruzan(String uno, String otro) {
        return uno == null || otro == null || uno.equals(otro);
    }

    private static boolean porLoMismo(Regla a, Regla b) {
        return a.tipo() == b.tipo() && a.periodo() == b.periodo()
                && java.util.Objects.equals(a.productoId(), b.productoId())
                && java.util.Objects.equals(a.categoriaId(), b.categoriaId())
                && java.util.Objects.equals(a.extras().presentacionId(), b.extras().presentacionId());
    }

    /** La guarda y deja dicho en ella y en las otras que no se juntan: a cada quien se le paga solo la mejor. */
    public String guardar(Regla r, List<Regla> sinJuntar, Usuario quien) {
        for (Regla otra : sinJuntar) {
            if (!otra.extras().soloLaMejor()) {
                guardar(otra.con(soloLaMejor(otra.extras())), quien);
            }
        }
        return guardar(sinJuntar.isEmpty() ? r : r.con(soloLaMejor(r.extras())), quien);
    }

    private static Extras soloLaMejor(Extras e) {
        return new Extras(e.presentacionId(), e.presentacion(), e.reparto(), e.topeCentavos(), true);
    }

    /** Termina antes de que empiece la otra: nunca se pagan juntas. */
    private static boolean seAcaba(Regla una, Regla otra) {
        return una.hasta() != null && otra.desde() != null && una.hasta().isBefore(otra.desde());
    }

    private static boolean pideLoMismo(Regla a, Regla b) {
        if (a.tipo() != b.tipo() || a.periodo() != b.periodo() || !java.util.Objects.equals(a.usuarioId(), b.usuarioId())
                || !java.util.Objects.equals(a.sucursalId(), b.sucursalId()) || a.enEquipo() != b.enEquipo()
                || !java.util.Objects.equals(a.extras().presentacionId(), b.extras().presentacionId())
                || seAcaba(a, b) || seAcaba(b, a)) {
            return false;
        }
        return switch (a.tipo()) {
            case POR_GANANCIA -> java.util.Objects.equals(a.categoriaId(), b.categoriaId());
            case META_TOTAL -> a.importeMetaCentavos() == b.importeMetaCentavos();
            case META_CANTIDAD, POR_CANTIDAD -> java.util.Objects.equals(a.productoId(), b.productoId())
                    && a.medida() == b.medida() && a.cantidadMeta().compareTo(b.cantidadMeta()) == 0;
        };
    }

    private static void llenar(PreparedStatement ps, int i, Regla r) throws java.sql.SQLException {
        ps.setString(i, r.nombre().strip());
        ps.setString(i + 1, r.tipo().name());
        ps.setString(i + 2, r.tipo() == Tipo.META_TOTAL ? null : r.productoId());
        if (r.tipo() == Tipo.META_TOTAL) {
            ps.setNull(i + 3, java.sql.Types.REAL);
            ps.setLong(i + 4, r.importeMetaCentavos());
        } else {
            ps.setBigDecimal(i + 3, r.cantidadMeta());
            ps.setNull(i + 4, java.sql.Types.INTEGER);
        }
        ps.setLong(i + 5, r.comisionCentavos());
        ps.setString(i + 6, r.periodo().name());
        ps.setString(i + 7, r.usuarioId());
        ps.setString(i + 8, r.sucursalId());
        ps.setBoolean(i + 9, r.activo());
        ps.setString(i + 10, (r.medida() == null ? Medida.UNIDADES : r.medida()).name());
    }

    public String eliminar(Regla r, Usuario quien) {
        Permisos.exigirAdministrador(quien, "eliminar reglas de comisión");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            // Lo pagado debe poder enseñar de qué tickets salió: una comisión con pagos se termina, no se borra.
            if (pagos.tieneBonos(c, r.id())) {
                throw new IllegalStateException("«" + r.nombre() + "» ya se pagó y no se borra, para que siempre se vea de qué "
                        + "ventas salió. Si ya no la vas a dar, edítala y en «Más opciones» ponle fecha en «Hasta».");
            }
            String ahora = Tiempo.ahora();
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE " + tabla(r) + " SET eliminado_en = CASE WHEN activo = 0 THEN actualizado_en ELSE ? END, activo = 0,"
                            // Si ya estaba apagada dejó de contar desde entonces: la que la reemplazó sigue siendo su reemplazo.
                            + " actualizado_en = ? WHERE id = ?")) {
                ps.setString(1, ahora);
                ps.setString(2, ahora);
                ps.setString(3, r.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.REGLA_COMISION_ELIMINADA, quien, dispositivoId,
                    tabla(r), r.id(), r.nombre());
        });
    }

    /** «Deshacer» justo después de eliminar una comisión por error: vuelve como estaba. */
    public String restaurar(Regla r, Usuario quien) {
        Permisos.exigirAdministrador(quien, "recuperar comisiones");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE " + tabla(r) + " SET eliminado_en = NULL, activo = ?, actualizado_en = ? WHERE id = ?")) {
                ps.setInt(1, r.activo() ? 1 : 0);
                ps.setString(2, Tiempo.ahora());
                ps.setString(3, r.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.REGLA_COMISION_EDITADA, quien, dispositivoId,
                    tabla(r), r.id(), "Se deshizo la eliminación: " + r.nombre());
        });
    }

    /** Sueldo (semanas que empiezan en el mes) y comisión de cada quien contra la ganancia que dejó. */
    public List<Pago> compararPagos(java.time.YearMonth mes, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "comparar los pagos");
        LocalDate desde = mes.atDay(1);
        LocalDate hasta = mes.atEndOfMonth();
        Map<String, String> nombres = new LinkedHashMap<>();
        Map<String, long[]> suma = new LinkedHashMap<>(); // vendió, ganancia, sueldo, comisión
        // Las ventas del mes se leen una sola vez para lo vendido y para las comisiones: son decenas de miles.
        List<Regla> activas = reglas().stream().filter(Regla::activo).toList();
        List<Venta> ventas = ventas(primerDia(activas, desde), hasta, true);
        for (Venta v : ventas) {
            if (v.dia().isBefore(desde)) {
                continue; // de la semana que empezó el mes pasado: solo cuenta para la comisión
            }
            nombres.putIfAbsent(v.usuarioId(), v.usuario());
            long[] s = suma.computeIfAbsent(v.usuarioId(), k -> new long[4]);
            s[0] += v.total();
            s[1] += v.ganancias().values().stream().mapToLong(Long::longValue).sum();
        }
        for (Ganada g : calcular(activas, desde, hasta, ventas)) {
            nombres.putIfAbsent(g.usuarioId(), g.usuario());
            suma.computeIfAbsent(g.usuarioId(), k -> new long[4])[3] += g.comisionCentavos();
        }
        database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT n.usuario_id, u.nombre_completo, SUM(n.salario_centavos + n.comida_centavos)
                    FROM nomina_semanal n JOIN usuarios u ON u.id = n.usuario_id
                    WHERE n.semana_inicio >= ? AND n.semana_inicio <= ? GROUP BY n.usuario_id""")) {
                ps.setString(1, desde.toString());
                ps.setString(2, hasta.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        nombres.putIfAbsent(rs.getString(1), rs.getString(2));
                        suma.computeIfAbsent(rs.getString(1), k -> new long[4])[2] += rs.getLong(3);
                    }
                }
            }
            return null;
        });
        return suma.entrySet().stream().map(e -> new Pago(e.getKey(), nombres.get(e.getKey()), e.getValue()[0], e.getValue()[1],
                        e.getValue()[2], e.getValue()[3]))
                .sorted(java.util.Comparator.comparingLong(Pago::ganancia).reversed()).toList();
    }

    /**
     * Comisiones ganadas entre dos fechas (inclusive), por empleado, regla y periodo. Lo que ya se pagó sale con lo que
     * se pagó, aunque después haya cambiado la regla o el cliente haya regresado algo.
     */
    public List<Ganada> calcular(LocalDate desde, LocalDate hasta) {
        return calcular(reglas().stream().filter(Regla::activo).toList(), desde, hasta);
    }

    private List<Ganada> calcular(List<Regla> reglas, LocalDate desde, LocalDate hasta) {
        return calcular(reglas, desde, hasta, ventas(primerDia(reglas, desde), hasta,
                reglas.stream().anyMatch(r -> r.tipo() == Tipo.POR_GANANCIA)));
    }

    /** @param ventas las de {@link #primerDia} hasta «hasta» */
    private List<Ganada> calcular(List<Regla> reglas, LocalDate desde, LocalDate hasta, List<Venta> ventas) {
        List<Ganada> deHoy = conVentas(reglas, desde, hasta, ventas);
        LocalDate antes = deHoy.stream().map(Ganada::inicio).min(LocalDate::compareTo).filter(d -> d.isBefore(desde)).orElse(desde);
        LocalDate despues = deHoy.stream().map(Ganada::fin).max(LocalDate::compareTo).filter(h -> h.isAfter(hasta)).orElse(hasta);
        List<Bono> bonos = database.con(c -> pagos.bonos(c, antes, despues));
        java.util.Set<String> reemplazos = database.con(ComisionService::reemplazos);
        List<Ganada> lista = new ArrayList<>();
        Map<String, Long> saldria = new java.util.HashMap<>(); // pago → lo que saldría hoy
        Map<String, Long> mejorHoy = new java.util.HashMap<>(); // persona y periodo → lo que deja hoy la mejor de las que no se juntan
        Map<String, Long> compartido = compartidos(deHoy, bonos, reglas, reemplazos); // pago → lo que falta por descontar de él
        for (Ganada g : deHoy) {
            // Se borró y se hizo otra igual o sobre lo mismo: lo que se pagó con aquella cuenta como pagado con esta.
            List<Bono> suyos = bonos.stream().filter(b -> !compartido.containsKey(b.id()) && cubre(g, b, reglas, reemplazos)).toList();
            // Si la regla pasó de semanal a mensual, las semanas ya pagadas se restan: no se pagan otra vez.
            long yaPagado = suyos.stream().filter(b -> !g.mismoPeriodo(b)).mapToLong(Bono::importe).sum();
            // Una se cambió por varias: lo que se pagó con aquella se descuenta una sola vez entre todas.
            for (Bono b : bonos) {
                if (compartido.getOrDefault(b.id(), 0L) > 0 && cubre(g, b, reglas, reemplazos)
                        && !(g.regla().extras().soloLaMejor() && g.mismoPeriodo(b) && noSeJunta(b))) { // esa se resta abajo
                    long parte = Math.min(compartido.get(b.id()), Math.max(0, g.comisionCentavos() - yaPagado));
                    yaPagado += parte;
                    compartido.merge(b.id(), -parte, Long::sum);
                }
            }
            if (g.regla().extras().soloLaMejor()) {
                mejorHoy.put(grupo(g.usuarioId(), g.inicio(), g.fin()), Math.max(0, g.comisionCentavos() - yaPagado));
                // Ya se le pagó otra de las que no se juntan: esta solo completa lo que falte.
                yaPagado += bonos.stream().filter(b -> !g.regla().id().equals(b.reglaId()) && g.usuarioId().equals(b.usuarioId())
                        && g.mismoPeriodo(b) && noSeJunta(b)).mapToLong(Bono::importe).sum();
            }
            long queda = Math.max(0, g.comisionCentavos() - yaPagado);
            java.util.Optional<Bono> pagado = suyos.stream().filter(g::mismoPeriodo).findFirst();
            if (pagado.isPresent()) {
                saldria.put(pagado.get().id(), queda);
            } else if (queda > 0) {
                lista.add(new Ganada(g.usuarioId(), g.usuario(), g.regla(), g.nombre(), g.condicion(), g.periodo(), g.inicio(),
                        g.fin(), g.logrado(), queda, null, 0));
            }
        }
        Map<String, Long> diferencias = new java.util.HashMap<>(); // pago → cuánto más o menos saldría hoy
        for (Bono b : bonos) {
            if (!noSeJunta(b) && sigueIgual(b, reglas)) {
                diferencias.put(b.id(), saldria.getOrDefault(b.id(), 0L) - b.importe());
            }
        }
        // De las que no se juntan se compara todo lo que se le pagó en ese periodo contra la mejor de hoy.
        bonos.stream().filter(ComisionService::noSeJunta)
                .collect(java.util.stream.Collectors.groupingBy(b -> grupo(b.usuarioId(), b.inicio(), b.fin())))
                .forEach((cual, suyos) -> comparar(suyos, mejorHoy.getOrDefault(cual, 0L), reglas, saldria, diferencias));
        for (Bono b : bonos) {
            if (b.fin().isBefore(desde) || b.fin().isAfter(hasta)) {
                continue;
            }
            Regla r = reglas.stream().filter(x -> x.id().equals(b.reglaId())).findFirst().orElse(null);
            lista.add(new Ganada(b.usuarioId(), b.usuario(), r, b.concepto(), b.condicion(), b.periodo(), b.inicio(), b.fin(),
                    b.logrado(), b.importe(), b.id(), diferencias.getOrDefault(b.id(), 0L)));
        }
        return lista;
    }

    /** Ese pago cuenta como de esta comisión: es suyo, o de una que se borró o apagó y que esta reemplaza. */
    private static boolean cubre(Ganada g, Bono b, List<Regla> reglas, java.util.Set<String> reemplazos) {
        return g.usuarioId().equals(b.usuarioId()) && !b.fin().isBefore(g.inicio()) && !b.inicio().isAfter(g.fin())
                // Lo pagado por días en que esta todavía no valía (o ya no) es de otras ventas.
                && (g.regla().desde() == null || !b.fin().isBefore(g.regla().desde()))
                && (g.regla().hasta() == null || !b.inicio().isAfter(g.regla().hasta()))
                && (g.regla().id().equals(b.reglaId()) || reglas.stream().noneMatch(x -> x.id().equals(b.reglaId()))
                && !reemplazos.contains(g.regla().id() + "≠" + b.reglaId())
                && (g.regla().esLaDe(b) || reemplazos.contains(g.regla().id() + ">" + b.reglaId())));
    }

    /** Los pagos de una comisión que se cambió por dos o más, con su importe. */
    private static Map<String, Long> compartidos(List<Ganada> deHoy, List<Bono> bonos, List<Regla> reglas,
                                                 java.util.Set<String> reemplazos) {
        java.util.Set<String> activas = reglas.stream().map(Regla::id).collect(java.util.stream.Collectors.toSet());
        Map<String, Long> compartidos = new java.util.HashMap<>();
        for (Bono b : bonos) {
            if (!activas.contains(b.reglaId()) && deHoy.stream().filter(g -> cubre(g, b, reglas, reemplazos))
                    .map(g -> g.regla().id()).distinct().limit(2).count() > 1) {
                compartidos.put(b.id(), b.importe());
            }
        }
        return compartidos;
    }

    private static String grupo(String usuarioId, LocalDate inicio, LocalDate fin) {
        return usuarioId + "/" + inicio + "/" + fin;
    }

    /** La comisión con la que se pagó sigue pidiendo lo mismo: si hoy sale otra cantidad, es por las ventas. */
    private static boolean sigueIgual(Bono b, List<Regla> reglas) {
        return reglas.stream().filter(r -> r.id().equals(b.reglaId())).anyMatch(r -> r.esLaDe(b)
                && (r.usuarioId() == null || r.usuarioId().equals(b.usuarioId()))
                && inicio(r.periodo(), b.fin()).equals(b.inicio()) && fin(r.periodo(), b.inicio()).equals(b.fin()));
    }

    /** Reparte entre esos pagos lo que se pagó de más, primero en los que ya no son la mejor; ninguno pasa de lo que se pagó. */
    private static void comparar(List<Bono> suyos, long mejorHoy, List<Regla> reglas, Map<String, Long> saldria,
                                 Map<String, Long> diferencias) {
        List<Bono> iguales = suyos.stream().filter(b -> sigueIgual(b, reglas)).toList();
        long pagado = suyos.stream().mapToLong(Bono::importe).sum();
        long deIguales = iguales.stream().mapToLong(Bono::importe).sum();
        // Lo de una comisión que se cambió o se borró no se reclama: eso no fue por las ventas. Solo cuenta si se pagó
        // antes, porque entonces estas nada más completaron lo que faltaba.
        String primera = iguales.stream().map(Bono::pagadoEn).min(String::compareTo).orElse("");
        long cambiadasAntes = suyos.stream().filter(b -> !iguales.contains(b) && b.pagadoEn().compareTo(primera) < 0)
                .mapToLong(Bono::importe).sum();
        long deMas = deIguales + cambiadasAntes - Math.max(mejorHoy, cambiadasAntes);
        if (deMas < 0) {
            deMas = Math.min(0, pagado - mejorHoy); // lo que falta se cuenta contra todo lo pagado
        }
        for (Bono b : iguales.stream().sorted(java.util.Comparator.comparing((Bono b) -> saldria.containsKey(b.id()))
                .thenComparing(java.util.Comparator.comparingLong(Bono::importe).reversed()).thenComparing(Bono::id)).toList()) {
            if (deMas > 0) {
                long suya = Math.min(deMas, b.importe());
                diferencias.put(b.id(), -suya);
                deMas -= suya;
            } else if (deMas < 0 && saldria.containsKey(b.id())) {
                diferencias.put(b.id(), -deMas); // la mejor hoy deja más
            }
        }
    }

    /**
     * "nueva>vieja": comisiones hechas después de borrar o apagar otra que contaba lo mismo (mismo tipo, producto o categoría y forma de
     * venderse), aunque ahora pague otra cantidad. Es como haberla editado. Dos que existieron a la vez no son reemplazo.
     * "nueva≠vieja": cada una es de una tienda distinta, así que cuentan otras ventas aunque pidan lo mismo.
     */
    private static java.util.Set<String> reemplazos(Connection c) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                WITH r AS (
                    SELECT id, tipo || '|' || medida || '|' || COALESCE(producto_id, '') AS que, creado_en, eliminado_en, sucursal_id,
                           COALESCE(eliminado_en, CASE WHEN activo = 0 THEN actualizado_en END) AS dejo_de_contar
                    FROM reglas_comision
                    UNION ALL
                    SELECT id, 'POR_GANANCIA|' || COALESCE(categoria_id, ''), creado_en, eliminado_en, sucursal_id,
                           COALESCE(eliminado_en, CASE WHEN activo = 0 THEN actualizado_en END) FROM comisiones_ganancia)
                SELECT n.id || CASE WHEN n.sucursal_id <> v.sucursal_id THEN '≠' ELSE '>' END || v.id FROM r n JOIN r v ON v.que = n.que AND v.dejo_de_contar <= n.creado_en
                LEFT JOIN condiciones_comision cn ON cn.id = n.id
                LEFT JOIN condiciones_comision cv ON cv.id = v.id
                WHERE n.eliminado_en IS NULL AND cn.presentacion_id IS cv.presentacion_id""");
             ResultSet rs = ps.executeQuery()) {
            java.util.Set<String> pares = new java.util.HashSet<>();
            while (rs.next()) {
                pares.add(rs.getString(1));
            }
            return pares;
        }
    }

    private static boolean noSeJunta(Bono b) {
        return b.condicion().contains(SOLO_LA_MEJOR);
    }

    /** Las metas activas de cada quien en el día, la semana o el mes que corre, también de quien aún no vende nada. */
    public List<Avance> avances(Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver el avance de las comisiones");
        LocalDate hoy = hoy();
        List<Regla> metas = reglas().stream().filter(r -> r.activo() && r.valeEn(hoy)
                && (r.tipo() == Tipo.META_TOTAL || r.tipo() == Tipo.META_CANTIDAD)).toList();
        if (metas.isEmpty()) {
            return List.of();
        }
        LocalDate desde = metas.stream().map(r -> inicio(r.periodo(), hoy)).min(LocalDate::compareTo).orElse(hoy);
        List<Venta> ventas = ventas(desde, hoy, false);
        record Persona(String id, String nombre, String sucursalId) { }
        List<Persona> venden = database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT id, nombre_completo, sucursal_id FROM usuarios "
                    + "WHERE activo = 1 AND eliminado_en IS NULL AND rol IN ('CAJERO', 'SUPERVISOR')");
                 ResultSet rs = ps.executeQuery()) {
                List<Persona> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(new Persona(rs.getString(1), rs.getString(2), rs.getString(3)));
                }
                return lista;
            }
        });
        Map<String, String> tiendas = database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT id, nombre FROM sucursales WHERE es_almacen = 0 "
                    + "AND activo = 1 AND eliminado_en IS NULL ORDER BY nombre COLLATE NOCASE");
                 ResultSet rs = ps.executeQuery()) {
                Map<String, String> mapa = new LinkedHashMap<>();
                while (rs.next()) {
                    mapa.put(rs.getString(1), rs.getString(2));
                }
                return mapa;
            }
        });
        List<Avance> avances = new ArrayList<>();
        for (Regla r : metas) {
            Map<String, String> quienes = new LinkedHashMap<>();
            venden.stream().filter(p -> r.usuarioId() == null || r.usuarioId().equals(p.id()))
                    .filter(p -> r.sucursalId() == null || r.sucursalId().equals(p.sucursalId()))
                    .forEach(p -> quienes.put(p.id(), p.nombre()));
            List<Venta> suyas = ventas.stream().filter(v -> cuenta(r, v) && !v.dia().isBefore(inicio(r.periodo(), hoy))).toList();
            if (r.enEquipo()) {
                tiendas.forEach((id, nombre) -> {
                    if (r.sucursalId() == null || r.sucursalId().equals(id)) {
                        avances.add(avance("Todos en " + nombre, r, hoy, suyas.stream().filter(v -> v.sucursalId().equals(id)).toList()));
                    }
                });
                continue;
            }
            suyas.forEach(v -> quienes.putIfAbsent(v.usuarioId(), v.usuario()));
            quienes.forEach((id, nombre) -> avances.add(avance(nombre, r, hoy,
                    suyas.stream().filter(v -> v.usuarioId().equals(id)).toList())));
        }
        // Primero quien está más cerca; lo ya cumplido, al final.
        avances.sort(java.util.Comparator.comparing(Avance::cumplida)
                .thenComparing(java.util.Comparator.comparingDouble(Avance::parte).reversed()).thenComparing(Avance::usuario));
        return avances;
    }

    private static Avance avance(String usuario, Regla r, LocalDate hoy, List<Venta> ventas) {
        boolean dinero = r.tipo() == Tipo.META_TOTAL;
        BigDecimal lleva = dinero ? BigDecimal.valueOf(ventas.stream().mapToLong(Venta::total).sum()) : cantidad(r, ventas);
        BigDecimal meta = dinero ? BigDecimal.valueOf(r.importeMetaCentavos()) : r.cantidadMeta();
        BigDecimal falta = meta.subtract(lleva);
        java.util.function.Function<BigDecimal, String> decir = x -> dinero ? Dinero.formatear(x.longValue()) : enSuMedida(r, x);
        return new Avance(usuario, r, periodo(r.periodo(), hoy), decir.apply(lleva), falta.signum() <= 0 ? null : decir.apply(falta),
                meta.signum() <= 0 ? 1 : Math.clamp(lleva.doubleValue() / meta.doubleValue(), 0, 1));
    }

    private static boolean cuenta(Regla regla, Venta v) {
        return (regla.usuarioId() == null || regla.usuarioId().equals(v.usuarioId()))
                && (regla.sucursalId() == null || regla.sucursalId().equals(v.sucursalId())) && regla.valeEn(v.dia());
    }

    /** Los gramos son los que tenía el producto al venderse, no los de hoy. */
    private static BigDecimal cantidad(Regla regla, List<Venta> ventas) {
        if (regla.extras().presentacionId() != null) {
            return ventas.stream().map(v -> v.presentaciones().getOrDefault(regla.extras().presentacionId(), BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        return regla.productoId() == null
                ? ventas.stream().flatMap(v -> v.gramos().values().stream()).reduce(BigDecimal.ZERO, BigDecimal::add)
                : ventas.stream().map(v -> (regla.medida() == Medida.GRAMOS ? v.gramos() : v.cantidades())
                        .getOrDefault(regla.productoId(), BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String enSuMedida(Regla regla, BigDecimal cantidad) {
        if (regla.extras().presentacionId() != null) {
            return cantidad.stripTrailingZeros().toPlainString() + " × «" + regla.extras().presentacion() + "»";
        }
        return regla.medida() == Medida.GRAMOS ? Masa.formatear(cantidad) : Cantidades.formatear(regla.unidad(), cantidad);
    }

    /**
     * De qué ventas salió una comisión, ya sin lo que los clientes regresaron. Solo las que sumaron algo: con una meta de
     * queso no salen los tickets sin queso. Si es en equipo, son las de toda su tienda. Vacía si la comisión se eliminó: ya no se sabe qué contaba.
     */
    public DeDonde deDonde(Ganada g, Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver de qué ventas salió una comisión");
        Regla r = g.regla();
        if (r == null) {
            return new DeDonde(List.of(), null);
        }
        record Suma(Venta venta, BigDecimal valor) { }
        List<Venta> todas = ventas(g.inicio(), g.fin(), r.tipo() == Tipo.POR_GANANCIA).stream().filter(v -> cuenta(r, v)).toList();
        // Las tiendas donde le toca parte. Si ya no le toca en ninguna (se canceló algo después de pagarla), donde vendió.
        java.util.Set<String> vendio = todas.stream().filter(v -> v.usuarioId().equals(g.usuarioId())).map(Venta::sucursalId)
                .collect(java.util.stream.Collectors.toSet());
        java.util.Set<String> conParte = !r.enEquipo() ? vendio : vendio.stream().filter(s -> repartir(r, todas.stream()
                        .filter(v -> v.sucursalId().equals(s)).toList(), 0).keySet().stream().anyMatch(v -> v.usuarioId().equals(g.usuarioId())))
                .collect(java.util.stream.Collectors.toSet());
        java.util.Set<String> donde = conParte.isEmpty() ? vendio : conParte;
        // La que no llegó a la meta no le dejó nada, así que tampoco sale aquí.
        java.util.Set<String> llegaron = donde.stream().filter(s ->
                        resultado(r, todas.stream().filter(v -> v.sucursalId().equals(s)).toList()) != null)
                .collect(java.util.stream.Collectors.toSet());
        // Si ya no llega ninguna (se canceló algo después de pagarla), se enseñan todas.
        java.util.Set<String> dondeVendio = llegaron.isEmpty() ? donde : llegaron;
        List<Suma> suyas = todas.stream()
                .filter(v -> r.enEquipo() ? dondeVendio.contains(v.sucursalId()) : v.usuarioId().equals(g.usuarioId()))
                .map(v -> new Suma(v, aporta(r, v))).filter(x -> x.valor().signum() != 0).toList();
        List<Aporte> aportes = database.con(c -> {
            List<Aporte> lista = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT v.folio, v.fecha, s.nombre FROM ventas v "
                    + "JOIN sucursales s ON s.id = v.sucursal_id WHERE v.id = ?")) {
                for (Suma x : suyas) {
                    ps.setString(1, x.venta().id());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            lista.add(new Aporte(x.venta().id(), rs.getString(1), Tiempo.leer(rs.getString(2)), rs.getString(3),
                                    x.venta().total(), decir(r, x.valor())));
                        }
                    }
                }
            }
            return lista;
        });
        return new DeDonde(aportes.stream().sorted(java.util.Comparator.comparing(Aporte::fecha).reversed()).toList(),
                decir(r, suyas.stream().map(Suma::valor).reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    private static BigDecimal aporta(Regla r, Venta v) {
        return switch (r.tipo()) {
            case META_TOTAL -> BigDecimal.valueOf(v.total());
            case POR_GANANCIA -> BigDecimal.valueOf(ganancia(r, v));
            case META_CANTIDAD, POR_CANTIDAD -> cantidad(r, List.of(v));
        };
    }

    private static long ganancia(Regla r, Venta v) {
        return r.categoriaId() == null ? v.ganancias().values().stream().mapToLong(Long::longValue).sum()
                : v.ganancias().getOrDefault(r.categoriaId(), 0L);
    }

    private static String decir(Regla r, BigDecimal valor) {
        return r.tipo() == Tipo.META_TOTAL || r.tipo() == Tipo.POR_GANANCIA ? Dinero.formatear(valor.longValue())
                : enSuMedida(r, valor);
    }

    /** Marca pagados esos bonos: se quedan en ese importe pase lo que pase después con la regla. */
    public String pagar(List<Ganada> ganadas, Usuario quien) {
        Permisos.exigirAdministrador(quien, "marcar comisiones como pagadas");
        if (ganadas.isEmpty()) {
            throw new IllegalArgumentException("No hay comisiones por pagar.");
        }
        LocalDate desde = ganadas.stream().map(Ganada::inicio).min(LocalDate::compareTo).orElseThrow();
        LocalDate hasta = ganadas.stream().map(Ganada::fin).max(LocalDate::compareTo).orElseThrow();
        LocalDate hoy = hoy();
        // Se vuelve a calcular: mientras la pantalla estaba abierta pudo entrar una venta o pagarse en otro lado.
        List<Ganada> actuales = calcular(desde, hasta);
        for (Ganada g : ganadas) {
            if (!g.porPagar(hoy)) {
                throw new IllegalStateException("«" + g.nombre() + "» de " + g.usuario() + (g.pagada() ? " ya está pagada."
                        : " todavía va corriendo: se paga cuando termine."));
            }
            if (actuales.stream().noneMatch(x -> !x.pagada() && x.regla().id().equals(g.regla().id())
                    && x.usuarioId().equals(g.usuarioId()) && x.inicio().equals(g.inicio()) && x.fin().equals(g.fin())
                    && x.comisionCentavos() == g.comisionCentavos())) {
                throw new IllegalStateException("La comisión de " + g.usuario()
                        + " cambió mientras la veías. Vuelve a abrir la lista y revísala.");
            }
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String folio = null;
            for (Ganada g : ganadas) {
                pagos.pagarBono(c, g.usuarioId(), g.regla().id(), g.nombre(), g.condicion(), g.periodo(), g.inicio(), g.fin(),
                        g.logrado(), g.comisionCentavos(), quien.id());
                folio = bitacora.registrar(c, AccionBitacora.PAGO_MARCADO, quien, dispositivoId, "pagos_personal",
                        g.usuarioId(), g.usuario() + ", " + g.nombre() + ", " + g.periodo() + ": "
                                + Dinero.formatear(g.comisionCentavos()));
            }
            return folio;
        });
    }

    /** Se marcaron por error: vuelven a calcularse con la regla y las ventas de hoy. Queda en el historial. */
    public String quitarPagado(List<Ganada> ganadas, Usuario quien) {
        Permisos.exigirAdministrador(quien, "quitar lo pagado");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String folio = null;
            for (Bono b : pagos.bonos(c, ganadas.stream().map(Ganada::inicio).min(LocalDate::compareTo).orElseThrow(),
                    ganadas.stream().map(Ganada::fin).max(LocalDate::compareTo).orElseThrow())) {
                if (ganadas.stream().anyMatch(g -> g.usuarioId().equals(b.usuarioId()) && g.mismoPeriodo(b)
                        && (g.pagada() ? g.pagoId().equals(b.id()) : g.regla().id().equals(b.reglaId())))
                        && pagos.quitarBono(c, b.id())) {
                    folio = bitacora.registrar(c, AccionBitacora.PAGO_QUITADO, quien, dispositivoId, "pagos_personal",
                            b.usuarioId(), b.usuario() + ", " + b.concepto() + ", " + b.periodo() + ": "
                                    + Dinero.formatear(b.importe()));
                }
            }
            return folio;
        });
    }

    private static LocalDate hoy() {
        return Tiempo.leer(Tiempo.ahora()).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /** Desde qué día hacen falta ventas: una semana o un mes partidos se cuentan completos. */
    private static LocalDate primerDia(List<Regla> reglas, LocalDate desde) {
        return reglas.stream().map(r -> inicio(r.periodo(), desde)).min(LocalDate::compareTo).orElse(desde);
    }

    /** Lo que sale con las ventas y las reglas de hoy, sin ver qué se pagó. */
    private List<Ganada> conVentas(List<Regla> reglas, LocalDate desde, LocalDate hasta, List<Venta> ventas) {
        LocalDate hoy = hoy();
        List<Ganada> ganadas = new ArrayList<>();
        for (Regla regla : reglas) {
            // empleado (o tienda, si es en equipo) → periodo → ventas. Una semana o un mes partidos se cuentan completos, donde terminan.
            Map<String, Map<String, List<Venta>>> grupos = new LinkedHashMap<>();
            for (Venta v : ventas) {
                if (!cuenta(regla, v)) {
                    continue;
                }
                if (!tocaPagar(regla.periodo(), v.dia(), desde, hasta, hoy)) {
                    continue;
                }
                grupos.computeIfAbsent(regla.enEquipo() ? v.sucursalId() : v.usuarioId(), k -> new LinkedHashMap<>())
                        .computeIfAbsent(periodo(regla.periodo(), v.dia()), k -> new ArrayList<>()).add(v);
            }
            // Quien vendió en dos tiendas junta lo que le tocó en cada equipo.
            Map<String, Ganada> suyas = new LinkedHashMap<>();
            for (Map<String, List<Venta>> porPeriodo : grupos.values()) {
                for (List<Venta> lista : porPeriodo.values()) {
                    Resultado x = resultado(regla, lista);
                    if (x == null) {
                        continue;
                    }
                    if (!regla.enEquipo()) {
                        suyas.put(suyas.size() + "", Ganada.de(lista.getFirst(), regla, x.logrado(), conTope(regla, x.comision())));
                        continue;
                    }
                    repartir(regla, lista, x.comision()).forEach((una, parte) -> suyas.merge(una.usuarioId() + "/"
                            + inicio(regla.periodo(), una.dia()), Ganada.de(una, regla, "Entre todos: " + x.logrado(), conTope(regla, parte)),
                            (a, b) -> Ganada.de(una, regla, a.logrado() + " y " + x.logrado(),
                                    conTope(regla, a.comisionCentavos() + b.comisionCentavos()))));
                }
            }
            suyas.values().stream().filter(g -> g.comisionCentavos() > 0).forEach(ganadas::add);
        }
        return soloLaMejor(ganadas);
    }

    private record Resultado(String logrado, long comision) {
    }

    /** Lo que se gana con esas ventas; nulo si no alcanzó. */
    private static Resultado resultado(Regla regla, List<Venta> lista) {
        return switch (regla.tipo()) {
            case META_TOTAL -> {
                long total = lista.stream().mapToLong(Venta::total).sum();
                yield total < regla.importeMetaCentavos() ? null : new Resultado(Dinero.formatear(total), regla.comisionCentavos());
            }
            case POR_GANANCIA -> {
                long ganancia = lista.stream().mapToLong(v -> ganancia(regla, v)).sum();
                long comision = BigDecimal.valueOf(ganancia).multiply(regla.porcentaje())
                        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
                yield comision <= 0 ? null : new Resultado("Ganancia " + Dinero.formatear(ganancia), comision);
            }
            case META_CANTIDAD, POR_CANTIDAD -> {
                BigDecimal cantidad = cantidad(regla, lista);
                long veces = regla.tipo() == Tipo.META_CANTIDAD
                        ? (cantidad.compareTo(regla.cantidadMeta()) >= 0 ? 1 : 0)
                        : cantidad.divide(regla.cantidadMeta(), 0, RoundingMode.DOWN).longValue();
                yield veces <= 0 ? null : new Resultado(enSuMedida(regla, cantidad), veces * regla.comisionCentavos());
            }
        };
    }

    private static long conTope(Regla r, long comision) {
        return r.extras().topeCentavos() > 0 ? Math.min(comision, r.extras().topeCentavos()) : comision;
    }

    /**
     * Lo que ganó la tienda, dividido entre quienes vendieron ahí. Los centavos que no se pueden partir van uno a uno a
     * los primeros por su id: la suma siempre da exacta y sale igual en todas las cajas.
     *
     * @return una venta de cada quien, para saber de quién es, y lo que le toca
     */
    private static Map<Venta, Long> repartir(Regla regla, List<Venta> lista, long comision) {
        Map<String, Venta> quien = new java.util.TreeMap<>();
        Map<String, BigDecimal> peso = new java.util.TreeMap<>();
        for (Venta v : lista) {
            quien.putIfAbsent(v.usuarioId(), v);
            if (regla.extras().reparto() == Reparto.IGUAL) {
                // A quien le regresaron todo lo que vendió no le toca.
                if (v.total() > 0 || v.cantidades().values().stream().anyMatch(q -> q.signum() > 0)) {
                    peso.put(v.usuarioId(), BigDecimal.ONE);
                }
            } else {
                peso.merge(v.usuarioId(), aporta(regla, v), BigDecimal::add);
            }
        }
        peso.values().removeIf(p -> p.signum() <= 0); // vendió con pérdida o le regresaron todo
        BigDecimal suma = peso.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Long> parte = new LinkedHashMap<>();
        peso.forEach((id, p) -> parte.put(id, BigDecimal.valueOf(comision).multiply(p).divide(suma, 0, RoundingMode.DOWN).longValue()));
        long sobra = comision - parte.values().stream().mapToLong(Long::longValue).sum();
        for (Map.Entry<String, Long> e : parte.entrySet()) {
            if (sobra-- <= 0) {
                break;
            }
            e.setValue(e.getValue() + 1);
        }
        Map<Venta, Long> resultado = new LinkedHashMap<>();
        parte.forEach((id, p) -> resultado.put(quien.get(id), p));
        return resultado;
    }

    /** De las que no se juntan, a cada quien se le deja una por periodo: la que más le deja. */
    private static List<Ganada> soloLaMejor(List<Ganada> ganadas) {
        Map<String, Ganada> mejor = new java.util.HashMap<>();
        for (Ganada g : ganadas) {
            if (g.regla().extras().soloLaMejor()) {
                mejor.merge(g.usuarioId() + "/" + g.inicio() + "/" + g.fin(), g, (a, b) -> b.comisionCentavos() > a.comisionCentavos() ? b : a);
            }
        }
        return ganadas.stream().filter(g -> !g.regla().extras().soloLaMejor() || mejor.containsValue(g)).toList();
    }

    /**
     * Lo ganado en cada venta, producto por producto: lo cobrado menos lo que costó la mercancía de la que salió, ya
     * sin lo que el cliente regresó. Un producto que entró sin costo no cuenta: parecería que todo fue ganancia.
     */
    private static void ponerGanancias(Connection c, Map<String, Venta> ventas, LocalDate desde, LocalDate hasta,
                                       ZoneId zona) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT x.venta_id, COALESCE(p.categoria_id, ''), ROUND(SUM(x.importe) - SUM(x.costo))
                FROM (
                    SELECT y.venta_id, y.producto_id, SUM(y.importe) AS importe, SUM(y.costo) AS costo FROM (
                        SELECT v.id AS venta_id, d.producto_id, d.importe_centavos AS importe, 0 AS costo,
                               NULL AS con_costo
                        FROM ventas v JOIN venta_detalle d ON d.venta_id = v.id
                        WHERE v.fecha >= ?1 AND v.fecha < ?2 AND v.estado = 'COMPLETADA'
                        UNION ALL
                        -- Sin reembolso, el dinero se quedó: solo regresó la mercancía.
                        SELECT v.id, e.producto_id,
                               CASE d.metodo_reembolso WHEN 'SIN_REEMBOLSO' THEN 0 ELSE -e.importe_centavos END, 0, NULL
                        FROM ventas v JOIN devoluciones_venta d ON d.venta_id = v.id
                        JOIN devolucion_venta_detalle e ON e.devolucion_id = d.id
                        WHERE v.fecha >= ?1 AND v.fecha < ?2 AND v.estado = 'COMPLETADA'
                        UNION ALL
                        SELECT v.id, m.producto_id, 0, -m.cantidad * COALESCE(l.costo_exacto, 0),
                               COALESCE(l.costo_unitario_centavos, 0) > 0
                        FROM ventas v JOIN movimientos_inventario m ON m.referencia_id = v.id AND m.tipo = 'VENTA'
                        LEFT JOIN v_lotes l ON l.id = m.lote_id
                        WHERE v.fecha >= ?1 AND v.fecha < ?2 AND v.estado = 'COMPLETADA'
                        UNION ALL
                        SELECT v.id, m.producto_id, 0, -m.cantidad * COALESCE(l.costo_exacto, 0), NULL
                        FROM ventas v JOIN devoluciones_venta d ON d.venta_id = v.id
                        JOIN movimientos_inventario m ON m.referencia_id = d.id AND m.tipo = 'DEVOLUCION_CLIENTE'
                        LEFT JOIN v_lotes l ON l.id = m.lote_id
                        WHERE v.fecha >= ?1 AND v.fecha < ?2 AND v.estado = 'COMPLETADA'
                    ) y GROUP BY y.venta_id, y.producto_id
                    HAVING MIN(y.con_costo) = 1
                ) x JOIN productos p ON p.id = x.producto_id
                GROUP BY x.venta_id, p.categoria_id""")) {
            ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
            ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Venta v = ventas.get(rs.getString(1));
                    if (v != null) {
                        v.ganancias().put(rs.getString(2), rs.getLong(3));
                    }
                }
            }
        }
    }

    private List<Venta> ventas(LocalDate desde, LocalDate hasta, boolean conGanancia) {
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            Map<String, Venta> ventas = new LinkedHashMap<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT v.id, v.usuario_id, u.nombre_completo, v.sucursal_id, v.fecha,
                           v.total_centavos - COALESCE((SELECT SUM(x.reembolso_centavos) FROM devoluciones_venta x
                                                        WHERE x.venta_id = v.id), 0),
                           d.producto_id, COALESCE(d.cantidad_base, d.cantidad)
                           - COALESCE((SELECT SUM(y.cantidad_base) FROM devolucion_venta_detalle y
                                       WHERE y.venta_detalle_id = d.id), 0) AS cantidad,
                           """ + VentaRepository.GRAMOS_VENDIDOS + """
                           , d.presentacion_id, COALESCE(d.cantidad_base, d.cantidad) / d.cantidad AS factor
                    FROM ventas v
                    JOIN usuarios u ON u.id = v.usuario_id
                    JOIN venta_detalle d ON d.venta_id = v.id
                    JOIN productos p ON p.id = d.producto_id
                    WHERE v.estado = 'COMPLETADA' AND v.fecha >= ? AND v.fecha < ?""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Venta v = ventas.computeIfAbsent(rs.getString(1), id -> {
                            try {
                                return new Venta(id, rs.getString(2), rs.getString(3), rs.getString(4),
                                        Tiempo.leer(rs.getString(5)).atZone(zona).toLocalDate(), rs.getLong(6),
                                        new LinkedHashMap<>(), new java.util.HashMap<>(), new java.util.HashMap<>(), new java.util.HashMap<>());
                            } catch (java.sql.SQLException ex) {
                                throw new IllegalStateException(ex);
                            }
                        });
                        BigDecimal cantidad = BigDecimal.valueOf(rs.getDouble(8)).setScale(3, RoundingMode.HALF_UP);
                        v.cantidades().merge(rs.getString(7), cantidad, BigDecimal::add);
                        v.gramos().merge(rs.getString(7), cantidad.multiply(BigDecimal.valueOf(rs.getDouble(9))),
                                BigDecimal::add);
                        if (rs.getString(10) != null) {
                            v.presentaciones().merge(rs.getString(10), cantidad.divide(BigDecimal.valueOf(rs.getDouble(11)), 3,
                                    RoundingMode.HALF_UP), BigDecimal::add);
                        }
                    }
                }
            }
            if (conGanancia) {
                ponerGanancias(c, ventas, desde, hasta, zona);
            }
            return new ArrayList<>(ventas.values());
        });
    }

    static LocalDate inicio(Periodo periodo, LocalDate dia) {
        return switch (periodo) {
            case DIARIO -> dia;
            case SEMANAL -> dia.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MENSUAL -> dia.withDayOfMonth(1);
        };
    }

    static LocalDate fin(Periodo periodo, LocalDate dia) {
        return switch (periodo) {
            case DIARIO -> dia;
            case SEMANAL -> dia.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            case MENSUAL -> dia.with(TemporalAdjusters.lastDayOfMonth());
        };
    }

    /**
     * Cada semana o mes se paga una sola vez y completo: en las fechas donde termina. Si todavía va corriendo,
     * se muestra lo que lleva cuando las fechas llegan hasta hoy.
     */
    static boolean tocaPagar(Periodo periodo, LocalDate dia, LocalDate desde, LocalDate hasta, LocalDate hoy) {
        LocalDate fin = fin(periodo, dia);
        return !fin.isBefore(desde) && (!fin.isAfter(hasta) || !hasta.isBefore(hoy));
    }

    static String periodo(Periodo periodo, LocalDate dia) {
        Locale es = Locale.forLanguageTag("es-MX");
        return switch (periodo) {
            case DIARIO -> dia.format(DateTimeFormatter.ofPattern("d MMM yyyy", es));
            case SEMANAL -> {
                LocalDate lunes = dia.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                yield "Semana del " + lunes.format(DateTimeFormatter.ofPattern("d MMM", es)) + " al "
                        + lunes.plusDays(6).format(DateTimeFormatter.ofPattern("d MMM yyyy", es));
            }
            case MENSUAL -> dia.format(DateTimeFormatter.ofPattern("MMMM yyyy", es));
        };
    }

    private static void validar(Regla r) {
        if (r.nombre() == null || r.nombre().isBlank()) {
            throw new IllegalArgumentException("Escribe un nombre para la comisión.");
        }
        if (r.desde() != null && r.hasta() != null && r.hasta().isBefore(r.desde())) {
            throw new IllegalArgumentException("Revisa las fechas: termina antes de empezar.");
        }
        if (r.enEquipo() && r.usuarioId() != null) {
            throw new IllegalArgumentException("Si es en equipo, no se elige a un solo empleado.");
        }
        if (r.extras().topeCentavos() < 0) {
            throw new IllegalArgumentException("El tope debe ser mayor a cero.");
        }
        if (r.extras().presentacionId() != null && (r.productoId() == null || r.medida() != Medida.UNIDADES
                || r.tipo() != Tipo.META_CANTIDAD && r.tipo() != Tipo.POR_CANTIDAD)) {
            throw new IllegalArgumentException("Para contar por caja o paquete, elige el producto y mídelo en piezas.");
        }
        if (r.tipo() == Tipo.POR_GANANCIA) {
            if (r.porcentaje() == null || r.porcentaje().signum() <= 0
                    || r.porcentaje().compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException("El porcentaje debe ser mayor a 0 y hasta 100.");
            }
            return;
        }
        if (r.comisionCentavos() <= 0) {
            throw new IllegalArgumentException("La comisión debe ser mayor a cero.");
        }
        if (r.tipo() == Tipo.META_TOTAL) {
            if (r.importeMetaCentavos() <= 0) {
                throw new IllegalArgumentException("Escribe el importe de la meta.");
            }
        } else {
            // Una meta de peso puede sumar todo lo vendido; piezas de cosas distintas no se suman.
            if (r.productoId() == null && (r.tipo() != Tipo.META_CANTIDAD || r.medida() != Medida.GRAMOS)) {
                throw new IllegalArgumentException("Elige el producto.");
            }
            if (r.cantidadMeta() == null || r.cantidadMeta().signum() <= 0) {
                throw new IllegalArgumentException("Escribe la cantidad (gramos o piezas).");
            }
            if (r.medida() == Medida.UNIDADES && r.unidad() == Unidad.KG && r.extras().presentacionId() == null) {
                throw new IllegalArgumentException("Los productos por kilo se miden en gramos.");
            }
        }
    }
}
