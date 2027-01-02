package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.service.ReabastecimientoAutomatico;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.CaducidadRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lo que pasa con un surtido después de registrarse (la mercancía ya entró a la sucursal, como en el
 * proceso actual):
 * <ul>
 *   <li><b>Recepción</b>: la sucursal confirma lo que llegó, renglón por renglón. Si llegó menos, la
 *       diferencia sale del lote de la sucursal (no se cuenta en dos lugares) y queda por aclarar.</li>
 *   <li><b>Aclaración</b>: el administrador decide si la diferencia regresó al almacén o fue una pérdida
 *       en el traslado, y si se acredita al saldo de la sucursal.</li>
 *   <li><b>Cancelación</b>: solo si la sucursal no ha recibido ni vendido nada de lo surtido; la mercancía
 *       vuelve a los lotes del almacén de donde salió y el cargo a crédito se cancela con una nota.</li>
 * </ul>
 * El estado de cada surtido se deduce de estos documentos: no se edita el surtido.
 */
public class RecepcionSurtidoService {

    public enum Estado {
        ENVIADO("Por recibir"), RECIBIDO("Recibido"), CON_DIFERENCIA("Recibido con diferencia"),
        ACLARADO("Diferencia aclarada"), CANCELADO("Cancelado");

        private final String nombre;

        Estado(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }
    }

    public enum Decision {
        REINGRESO_ALMACEN("Regresó al almacén"), PERDIDA("Pérdida en el traslado"),
        /** En la tienda contaron de menos. Se guarda como {@link #REINGRESO_ALMACEN} con su nota: no es pérdida de nadie. */
        SI_LLEGO("Sí llegó: contaron mal");

        private final String nombre;

        Decision(String nombre) {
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

    private static final String SI_LLEGO_BIEN = "Sí llegó: se había contado mal";
    /** La decisión de {@code aclaraciones_surtido a}, para las consultas. */
    static final String DECISION = " CASE WHEN a.nota LIKE '" + SI_LLEGO_BIEN + "%' THEN 'SI_LLEGO' ELSE a.decision END ";

    /** Renglón enviado: lo que salió del almacén y el lote donde entró a la sucursal. */
    public record LineaEnviada(String surtidoDetalleId, String productoId, String producto, Unidad unidad,
                               BigDecimal enviada, String loteId, BigDecimal existenciaLote) {
    }

    public record PorRecibir(String surtidoId, String folio, Instant fecha, String sucursalId, String sucursal,
                             String formaPago, List<LineaEnviada> lineas) {
    }

    /** Por qué un renglón llegó incompleto. */
    public enum Motivo {
        NO_LLEGO("No llegó"), DANADO("Llegó dañado");

        private final String nombre;

        Motivo(String nombre) {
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
     * Lo que la sucursal dice que recibió de un renglón y, si falta algo, por qué (sin motivo se toma
     * como «no llegó»). Lo dañado tampoco entra a la existencia: no se puede vender.
     *
     * @param danada cuánto de lo que falta llegó dañado, si fueron las dos cosas; nulo = todo es por {@code motivo}
     */
    public record LineaRecibida(String surtidoDetalleId, BigDecimal recibida, Motivo motivo, BigDecimal danada) {
        public LineaRecibida(String surtidoDetalleId, BigDecimal recibida, Motivo motivo) {
            this(surtidoDetalleId, recibida, motivo, null);
        }

        public LineaRecibida(String surtidoDetalleId, BigDecimal recibida) {
            this(surtidoDetalleId, recibida, null);
        }
    }

    /** @param cobradaAlSalir se mandó con una versión anterior, que cobraba todo al salir: aclararla da una nota de crédito */
    public record Diferencia(String recepcionDetalleId, String surtidoId, String surtidoFolio, String sucursalId,
                             String sucursal, String producto, Unidad unidad, BigDecimal cantidad, long costoCentavos,
                             long internoCentavos, boolean cobradaAlSalir, Decision decision, String aclaracionFolio,
                             Motivo motivo) {

        public boolean aclarada() {
            return decision != null;
        }
    }

    private final Database database;
    private final String dispositivoId;
    private final String almacenId;
    private final LoteRepository lotes = new LoteRepository();
    private final CaducidadRepository caducidades = new CaducidadRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final ReabastecimientoAutomatico reabastecimiento = new ReabastecimientoAutomatico();

    public RecepcionSurtidoService(Database database, String dispositivoId, String almacenId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
        this.almacenId = almacenId;
    }

    // ================================================================== estado

    public Estado estado(String surtidoId) {
        return estados(List.of(surtidoId)).getOrDefault(surtidoId, Estado.ENVIADO);
    }

    /** Estado de varios surtidos a la vez (para las listas). */
    public Map<String, Estado> estados(Collection<String> surtidoIds) {
        return database.con(c -> {
            Map<String, Estado> estados = new HashMap<>();
            for (String id : surtidoIds) {
                estados.put(id, estado(c, id));
            }
            return estados;
        });
    }

    static Estado estado(Connection c, String surtidoId) throws SQLException {
        if (existe(c, "SELECT 1 FROM cancelaciones_surtido WHERE surtido_id = ?", surtidoId)) {
            return Estado.CANCELADO;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT r.con_diferencia,
                       (SELECT COUNT(*) FROM recepcion_surtido_detalle d WHERE d.recepcion_id = r.id AND d.diferencia > 0),
                       (SELECT COUNT(*) FROM recepcion_surtido_detalle d
                        JOIN aclaraciones_surtido a ON a.recepcion_detalle_id = d.id WHERE d.recepcion_id = r.id)
                FROM recepciones_surtido r WHERE r.surtido_id = ?""")) {
            ps.setString(1, surtidoId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    // Los surtidos de antes de la confirmación ya entraron a la sucursal: cuentan como recibidos.
                    return existe(c, "SELECT 1 FROM surtidos WHERE id = ? AND requiere_recepcion = 0", surtidoId)
                            ? Estado.RECIBIDO : Estado.ENVIADO;
                }
                if (existe(c, "SELECT 1 FROM sobrantes_surtido WHERE surtido_id = ? AND decision IS NULL", surtidoId)) {
                    return Estado.CON_DIFERENCIA;
                }
                if (rs.getInt(1) == 0) {
                    return existe(c, "SELECT 1 FROM sobrantes_surtido WHERE surtido_id = ?", surtidoId)
                            ? Estado.ACLARADO : Estado.RECIBIDO;
                }
                return rs.getInt(3) >= rs.getInt(2) ? Estado.ACLARADO : Estado.CON_DIFERENCIA;
            }
        }
    }

    // ================================================================== recepción

    /** Surtidos de la sucursal que aún no se reciben (ni se cancelaron), del más antiguo al más nuevo. */
    public List<PorRecibir> pendientes(String sucursalId, Usuario quien) {
        Permisos.exigirAlcance(quien, sucursalId, "ver los surtidos por recibir");
        return database.con(c -> {
            List<String> ids = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT t.id FROM surtidos t
                    WHERE t.sucursal_id = ? AND t.requiere_recepcion = 1
                      AND NOT EXISTS (SELECT 1 FROM recepciones_surtido r WHERE r.surtido_id = t.id)
                      AND NOT EXISTS (SELECT 1 FROM cancelaciones_surtido x WHERE x.surtido_id = t.id)
                    ORDER BY t.fecha""")) {
                ps.setString(1, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ids.add(rs.getString(1));
                    }
                }
            }
            List<PorRecibir> lista = new ArrayList<>();
            for (String id : ids) {
                lista.add(porRecibir(c, id));
            }
            return lista;
        });
    }

    public PorRecibir porRecibir(String surtidoId) {
        return database.con(c -> porRecibir(c, surtidoId));
    }

    PorRecibir porRecibir(Connection c, String surtidoId) throws SQLException {
        String folio;
        Instant fecha;
        String sucursalId;
        String sucursal;
        String formaPago;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT t.folio, t.fecha, t.sucursal_id, s.nombre, t.forma_pago
                FROM surtidos t JOIN sucursales s ON s.id = t.sucursal_id WHERE t.id = ?""")) {
            ps.setString(1, surtidoId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("No existe el surtido.");
                }
                folio = rs.getString(1);
                fecha = Tiempo.leer(rs.getString(2));
                sucursalId = rs.getString(3);
                sucursal = rs.getString(4);
                formaPago = rs.getString(5);
            }
        }
        List<LineaEnviada> lineas = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT d.id, d.producto_id, p.nombre || """ + CON_SU_FECHA + """
                       , p.unidad, d.cantidad, d.lote_destino_id,
                       COALESCE(e.existencia, 0)
                FROM surtido_detalle d
                JOIN productos p ON p.id = d.producto_id
                LEFT JOIN v_existencias_lote e ON e.lote_id = d.lote_destino_id
                WHERE d.surtido_id = ? ORDER BY d.renglon""")) {
            ps.setString(1, surtidoId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Unidad unidad = Unidad.valueOf(rs.getString(4));
                    lineas.add(new LineaEnviada(rs.getString(1), rs.getString(2), rs.getString(3), unidad,
                            unidad.normalizar(BigDecimal.valueOf(rs.getDouble(5))), rs.getString(6),
                            BigDecimal.valueOf(rs.getDouble(7)).setScale(3, RoundingMode.HALF_UP)));
                }
            }
        }
        return new PorRecibir(surtidoId, folio, fecha, sucursalId, sucursal, formaPago, lineas);
    }

    /**
     * La sucursal confirma lo que recibió (idempotente por {@code recepcionId}). Lo que no llegó sale del
     * lote de la sucursal y queda pendiente de aclarar. Devuelve el folio.
     */
    public String recibir(String recepcionId, String surtidoId, List<LineaRecibida> lineas, String notas, Usuario quien) {
        return recibir(recepcionId, surtidoId, lineas, notas, List.of(), List.of(), quien);
    }

    /** Además de lo enviado, lo que llegó de más o no venía (la sede decide qué se hace) y las fotos. */
    public String recibir(String recepcionId, String surtidoId, List<LineaRecibida> lineas, String notas,
                          List<LlegadaSurtidoService.DeMas> deMas, List<String> fotos, Usuario quien) {
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            return recibir(c, recepcionId, surtidoId, lineas, notas, deMas, fotos, quien);
        });
    }

    String recibir(Connection c, String recepcionId, String surtidoId, List<LineaRecibida> lineas, String notas,
                   List<LlegadaSurtidoService.DeMas> deMas, List<String> fotos, Usuario quien) throws SQLException {
        Optional<String> ya = folio(c, "recepciones_surtido", recepcionId);
        if (ya.isPresent()) {
            return ya.get();
        }
        PorRecibir surtido = porRecibir(c, surtidoId);
        Permisos.exigirSupervisorOAdministrador(quien, surtido.sucursalId(), "confirmar la recepción de un surtido");
        Estado estado = estado(c, surtidoId);
        if (estado == Estado.CANCELADO) {
            throw new IllegalStateException("El surtido " + surtido.folio() + " se canceló.");
        }
        if (estado != Estado.ENVIADO) {
            throw new IllegalStateException("La recepción del surtido " + surtido.folio() + " ya se registró.");
        }
        Map<String, BigDecimal> recibido = new HashMap<>();
        Map<String, Motivo> motivos = new HashMap<>();
        Map<String, BigDecimal> danadas = new HashMap<>();
        for (LineaRecibida l : lineas) {
            recibido.put(l.surtidoDetalleId(), l.recibida());
            if (l.motivo() != null) {
                motivos.put(l.surtidoDetalleId(), l.motivo());
            }
            if (l.danada() != null) {
                danadas.put(l.surtidoDetalleId(), l.danada());
            }
        }
        String folio = bitacora.siguienteFolio(c, AccionBitacora.RECEPCION_SURTIDO.prefijo(), dispositivoId);
        List<String> diferencias = new ArrayList<>();
        java.util.Set<String> pendientesDeRevisar = new java.util.LinkedHashSet<>();
        List<Object[]> detalle = new ArrayList<>();
        for (LineaEnviada e : surtido.lineas()) {
            BigDecimal llego = recibido.get(e.surtidoDetalleId());
            if (llego == null) {
                throw new IllegalArgumentException("Indica cuánto llegó de " + e.producto() + ".");
            }
            llego = e.unidad().normalizar(llego);
            if (llego.signum() < 0) {
                throw new IllegalArgumentException("Lo recibido de " + e.producto() + " no puede ser negativo.");
            }
            if (llego.compareTo(e.enviada()) > 0) {
                throw new IllegalArgumentException("De " + e.producto() + " se enviaron "
                        + Cantidades.formatear(e.unidad(), e.enviada()) + ": lo que llegó de más se anota aparte.");
            }
            BigDecimal diferencia = e.enviada().subtract(llego);
            BigDecimal danada = e.unidad().normalizar(danadas.getOrDefault(e.surtidoDetalleId(),
                    motivos.get(e.surtidoDetalleId()) == Motivo.DANADO ? diferencia : BigDecimal.ZERO));
            if (danada.signum() < 0 || danada.compareTo(diferencia) > 0) {
                throw new IllegalArgumentException("De " + e.producto() + " faltan "
                        + Cantidades.formatear(e.unidad(), diferencia) + ": no pueden ser más las dañadas.");
            }
            if (diferencia.signum() > 0) {
                if (diferencia.compareTo(e.existenciaLote()) > 0) {
                    throw new IllegalStateException("De " + e.producto() + " ya se vendió parte de lo surtido: no pueden"
                            + " faltar " + Cantidades.formatear(e.unidad(), diferencia) + ".");
                }
                pendientesDeRevisar.add(e.productoId());
            }
            // Si unas llegaron dañadas y otras no llegaron, son dos renglones: la sede decide cada cosa por separado.
            BigDecimal noLlego = diferencia.subtract(danada);
            boolean lasDos = danada.signum() > 0 && noLlego.signum() > 0;
            for (Motivo motivo : Motivo.values()) {
                BigDecimal parte = motivo == Motivo.DANADO ? danada : noLlego;
                if (parte.signum() <= 0) {
                    continue;
                }
                inventario.registrar(c, e.productoId(), surtido.sucursalId(), e.loteId(), "DIFERENCIA_SURTIDO",
                        parte.negate(), recepcionId, quien.id(), (motivo == Motivo.DANADO ? "Llegó dañado en el surtido "
                                : "No llegó en el surtido ") + surtido.folio());
                diferencias.add(e.producto() + (motivo == Motivo.DANADO ? " llegaron dañados " : " faltan ")
                        + Cantidades.formatear(e.unidad(), parte));
                detalle.add(lasDos && motivo == Motivo.DANADO ? new Object[]{e, BigDecimal.ZERO, parte, motivo, parte}
                        : new Object[]{e, llego, parte, motivo, llego.add(parte)});
            }
            if (diferencia.signum() == 0) {
                detalle.add(new Object[]{e, llego, diferencia, null, e.enviada()});
            }
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO recepciones_surtido (id, folio, surtido_id, sucursal_id, con_diferencia, notas, usuario_id,
                                                 fecha)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, recepcionId);
            ps.setString(2, folio);
            ps.setString(3, surtidoId);
            ps.setString(4, surtido.sucursalId());
            ps.setInt(5, diferencias.isEmpty() ? 0 : 1);
            ps.setString(6, notas == null || notas.isBlank() ? null : notas.strip());
            ps.setString(7, quien.id());
            ps.setString(8, Tiempo.ahora());
            ps.executeUpdate();
        }
        for (Object[] x : detalle) {
            LineaEnviada e = (LineaEnviada) x[0];
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO recepcion_surtido_detalle (id, recepcion_id, surtido_detalle_id, producto_id, lote_id,
                                                           cantidad_enviada, cantidad_recibida, diferencia, motivo)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, Ids.nuevo());
                ps.setString(2, recepcionId);
                ps.setString(3, e.surtidoDetalleId());
                ps.setString(4, e.productoId());
                ps.setString(5, e.loteId());
                ps.setBigDecimal(6, (BigDecimal) x[4]);
                ps.setBigDecimal(7, (BigDecimal) x[1]);
                ps.setBigDecimal(8, (BigDecimal) x[2]);
                ps.setString(9, x[3] == null ? null : ((Motivo) x[3]).name());
                ps.executeUpdate();
            }
        }
        // Lo que no llegó (o llegó dañado) se quita de la sucursal: si eso la deja en su mínimo, se vuelve a pedir.
        for (String productoId : pendientesDeRevisar) {
            reabastecimiento.revisar(c, surtido.sucursalId(), productoId, quien, dispositivoId);
        }
        diferencias.addAll(LlegadaSurtidoService.guardar(c, recepcionId, surtido, deMas, fotos, quien));
        long cobrado = cobrarLoRecibido(c, recepcionId, surtido, quien);
        noCobrarDosVeces(c, bitacora, dispositivoId, surtido.sucursalId(), quien);
        return bitacora.registrar(c, AccionBitacora.RECEPCION_SURTIDO, quien, dispositivoId, "recepciones_surtido",
                recepcionId, surtido.sucursal() + " recibió el surtido " + surtido.folio()
                        + (diferencias.isEmpty() ? " completo" : " con diferencias: " + String.join(", ", diferencias))
                        + (cobrado > 0 ? " · debe " + Dinero.formatear(cobrado) : ""),
                folio);
    }

    /**
     * La tienda debe solo lo que recibió bien, al precio interno. Lo que falta o llegó dañado queda aparte hasta que la
     * sede decide quién lo paga. Lo que salió con una versión anterior ya se había cobrado completo al mandarlo.
     */
    private long cobrarLoRecibido(Connection c, String recepcionId, PorRecibir surtido, Usuario quien) throws SQLException {
        if (existe(c, "SELECT 1 FROM movimientos_credito WHERE surtido_id = ? AND tipo = 'CARGO'", surtido.surtidoId())) {
            return 0;
        }
        long total = 0;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(importe_interno_centavos, costo_total_centavos), 0, cantidad FROM surtido_detalle
                WHERE surtido_id = ?1
                UNION ALL
                SELECT COALESCE(sd.importe_interno_centavos, sd.costo_total_centavos), d.diferencia, sd.cantidad
                FROM recepcion_surtido_detalle d JOIN surtido_detalle sd ON sd.id = d.surtido_detalle_id
                WHERE d.recepcion_id = ?2 AND d.diferencia > 0""")) {
            ps.setString(1, surtido.surtidoId());
            ps.setString(2, recepcionId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal falta = BigDecimal.valueOf(rs.getDouble(2));
                    total += falta.signum() == 0 ? rs.getLong(1)
                            : -proporcion(rs.getLong(1), falta, BigDecimal.valueOf(rs.getDouble(3)));
                }
            }
        }
        if (total <= 0) {
            return 0;
        }
        // Si dos computadoras sin internet reciben el mismo surtido, en la nube queda un solo cargo.
        String id = java.util.UUID.nameUUIDFromBytes(("cargo:" + surtido.surtidoId())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        CreditoService.insertarMovimiento(c, id, surtido.folio(), surtido.sucursalId(), "CARGO",
                CreditoService.Concepto.SURTIDO.name(), total, surtido.surtidoId(), recepcionId, null, quien.id());
        return total;
    }

    /**
     * Un surtido cancelado que la tienda sí recibió se cobró al recibirlo. Cuando ya se le volvió a surtir lo mismo, ese
     * primer cobro se quita: no debe pagarlo dos veces.
     */
    static void noCobrarDosVeces(Connection c, BitacoraRepository bitacora, String dispositivoId, String sucursalId,
                                 Usuario quien) throws SQLException {
        java.util.Set<String> sinResolver = canceladosQueLlegaron(c);
        List<Object[]> cobrados = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT t.id, t.folio, s.nombre,
                       SUM(CASE m.tipo WHEN 'CARGO' THEN m.monto_centavos ELSE -m.monto_centavos END) AS debe
                FROM cancelaciones_surtido x
                JOIN surtidos t ON t.id = x.surtido_id
                JOIN sucursales s ON s.id = t.sucursal_id
                JOIN movimientos_credito m ON m.surtido_id = t.id
                WHERE t.sucursal_id = ? AND EXISTS (SELECT 1 FROM recepciones_surtido r WHERE r.surtido_id = t.id)
                GROUP BY t.id HAVING debe > 0""")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    cobrados.add(new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)});
                }
            }
        }
        for (Object[] x : cobrados) {
            if (!sinResolver.contains((String) x[0])) {
                CreditoService.notaDeCredito(c, bitacora, dispositivoId, sucursalId, (String) x[2],
                        CreditoService.Concepto.CANCELACION, (long) x[3], (String) x[0], (String) x[0],
                        "Se volvió a surtir lo del cancelado " + x[1], quien);
            }
        }
    }

    // ================================================================== diferencias

    /** Diferencias de recepción, las pendientes primero (el administrador las aclara). */
    public List<Diferencia> diferencias(boolean soloPendientes, Usuario quien) {
        Permisos.exigirAdministrador(quien, "aclarar diferencias de surtidos");
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.id, t.id, t.folio, t.sucursal_id, s.nombre, p.nombre, p.unidad, d.diferencia,
                           ROUND(d.diferencia * l.costo_exacto),
                           COALESCE(sd.importe_interno_centavos, sd.costo_total_centavos) AS interno, sd.cantidad,
                           EXISTS (SELECT 1 FROM movimientos_credito k WHERE k.surtido_id = t.id AND k.tipo = 'CARGO'
                                   AND k.referencia_id = t.id),
                           """ + DECISION + """
                           , a.folio, d.motivo
                    FROM recepcion_surtido_detalle d
                    JOIN recepciones_surtido r ON r.id = d.recepcion_id
                    JOIN surtidos t ON t.id = r.surtido_id
                    JOIN sucursales s ON s.id = t.sucursal_id
                    JOIN productos p ON p.id = d.producto_id
                    JOIN v_lotes l ON l.id = d.lote_id
                    JOIN surtido_detalle sd ON sd.id = d.surtido_detalle_id
                    LEFT JOIN aclaraciones_surtido a ON a.recepcion_detalle_id = d.id
                    WHERE d.diferencia > 0 AND (? = 0 OR a.id IS NULL)
                    ORDER BY (a.id IS NOT NULL), r.fecha""")) {
                ps.setInt(1, soloPendientes ? 1 : 0);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Diferencia> lista = new ArrayList<>();
                    while (rs.next()) {
                        Unidad unidad = Unidad.valueOf(rs.getString(7));
                        BigDecimal cantidad = unidad.normalizar(BigDecimal.valueOf(rs.getDouble(8)));
                        long costo = rs.getLong(9);
                        long interno = proporcion(rs.getLong("interno"), cantidad, BigDecimal.valueOf(rs.getDouble(11)));
                        String decision = rs.getString(13);
                        lista.add(new Diferencia(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                                rs.getString(5), rs.getString(6), unidad, cantidad, costo, interno,
                                rs.getBoolean(12), decision == null ? null : Decision.valueOf(decision),
                                rs.getString(14), "DANADO".equals(rs.getString(15)) ? Motivo.DANADO : Motivo.NO_LLEGO));
                    }
                    return lista;
                }
            }
        });
    }

    /**
     * El administrador aclara una diferencia (idempotente por {@code aclaracionId}). Si regresó al almacén,
     * entra en un lote nuevo con el mismo costo; si venía de otra tienda, regresa a esa. Devuelve el folio.
     *
     * @param absorbeCentral la tienda no paga lo que no recibió bien. Si es falso y se perdió, se le cobra a precio interno
     *                       (lo que regresó al almacén nunca se le cobra)
     */
    public String aclarar(String aclaracionId, Diferencia diferencia, Decision decision, boolean absorbeCentral, String nota,
                          Usuario quien) {
        Permisos.exigirAdministrador(quien, "aclarar diferencias de surtidos");
        if (decision == null) {
            throw new IllegalArgumentException("Elige qué pasó con la diferencia.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = folio(c, "aclaraciones_surtido", aclaracionId);
            if (ya.isPresent()) {
                return ya.get();
            }
            if (existe(c, "SELECT 1 FROM aclaraciones_surtido WHERE recepcion_detalle_id = ?",
                    diferencia.recepcionDetalleId())) {
                throw new IllegalStateException("Esa diferencia ya se aclaró.");
            }
            String folio = bitacora.siguienteFolio(c, AccionBitacora.ACLARACION_SURTIDO.prefijo(), dispositivoId);
            Optional<Traslado> traslado = decision == Decision.REINGRESO_ALMACEN ? traslado(c, diferencia.surtidoId())
                    : Optional.empty();
            boolean siLlego = decision == Decision.SI_LLEGO;
            if (siLlego) {
                entrarALaTienda(c, diferencia, aclaracionId, quien);
            } else if (traslado.isPresent()) {
                regresarALaTienda(c, traslado.get(), diferencia, aclaracionId, folio, quien);
            } else if (decision == Decision.REINGRESO_ALMACEN) {
                String productoId;
                long costoUnitario;
                String loteOrigen;
                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT d.producto_id, l.costo_unitario_centavos, l.id FROM recepcion_surtido_detalle d
                        JOIN lotes l ON l.id = d.lote_id WHERE d.id = ?""")) {
                    ps.setString(1, diferencia.recepcionDetalleId());
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        productoId = rs.getString(1);
                        costoUnitario = rs.getLong(2);
                        loteOrigen = rs.getString(3);
                        costoUnitario = SurtidoService.costoSinEnvio(c, loteOrigen, costoUnitario);
                    }
                }
                String lote = lotes.insertar(c, folio, productoId, almacenId, "ENTRADA", aclaracionId, diferencia.cantidad(),
                        costoUnitario, quien.id());
                caducidades.copiar(c, lote, loteOrigen, quien.id());
                inventario.registrar(c, productoId, almacenId, lote, "DIFERENCIA_SURTIDO", diferencia.cantidad(),
                        aclaracionId, quien.id(), "Regresó del surtido " + diferencia.surtidoFolio());
            }
            long acreditado = 0;
            long cobrado = 0;
            if (siLlego) {
                // Lo recibió: lo paga como lo demás del surtido. Si se cobró todo al salir, ya lo debía.
                if (!diferencia.cobradaAlSalir() && diferencia.internoCentavos() > 0) {
                    cobrado = diferencia.internoCentavos();
                    CreditoService.insertarMovimiento(c, Ids.nuevo(), folio, diferencia.sucursalId(), "CARGO",
                            CreditoService.Concepto.DIFERENCIA_ENTREGA.name(), cobrado, diferencia.surtidoId(), aclaracionId,
                            "Sí llegó del surtido " + diferencia.surtidoFolio(), quien.id());
                }
            } else if (!diferencia.cobradaAlSalir()) {
                if (!absorbeCentral && decision == Decision.PERDIDA && diferencia.internoCentavos() > 0) {
                    cobrado = diferencia.internoCentavos();
                    CreditoService.insertarMovimiento(c, Ids.nuevo(), folio, diferencia.sucursalId(), "CARGO",
                            CreditoService.Concepto.DIFERENCIA_ENTREGA.name(), cobrado, diferencia.surtidoId(), aclaracionId,
                            "La tienda paga lo que se perdió del surtido " + diferencia.surtidoFolio(), quien.id());
                }
            } else if (absorbeCentral && diferencia.internoCentavos() > 0) {
                acreditado = CreditoService.notaDeCredito(c, bitacora, dispositivoId, diferencia.sucursalId(),
                        diferencia.sucursal(), CreditoService.Concepto.DIFERENCIA_ENTREGA, diferencia.internoCentavos(),
                        diferencia.surtidoId(), aclaracionId, "Diferencia del surtido " + diferencia.surtidoFolio(), quien);
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO aclaraciones_surtido (id, folio, recepcion_detalle_id, decision, cantidad,
                                                      nota_credito_centavos, nota, usuario_id, fecha)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, aclaracionId);
                ps.setString(2, folio);
                ps.setString(3, diferencia.recepcionDetalleId());
                ps.setString(4, (siLlego ? Decision.REINGRESO_ALMACEN : decision).name());
                ps.setBigDecimal(5, diferencia.cantidad());
                ps.setLong(6, acreditado);
                String escrita = nota == null || nota.isBlank() ? null : nota.strip();
                ps.setString(7, !siLlego ? escrita : SI_LLEGO_BIEN + (escrita == null ? "" : ". " + escrita));
                ps.setString(8, quien.id());
                ps.setString(9, Tiempo.ahora());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.ACLARACION_SURTIDO, quien, dispositivoId, "aclaraciones_surtido",
                    aclaracionId, "Surtido " + diferencia.surtidoFolio() + " · " + diferencia.producto() + " "
                            + Cantidades.formatear(diferencia.unidad(), diferencia.cantidad()) + ": "
                            + traslado.map(t -> "regresó a " + t.origen()).orElse(decision.nombre().toLowerCase())
                            + (acreditado > 0 ? " · se acreditaron " + Dinero.formatear(acreditado) : "")
                            + (cobrado > 0 ? siLlego ? " · la tienda lo debe: " : " · lo paga la tienda: " + Dinero.formatear(cobrado) : ""), folio);
        });
    }

    /** Lo que la tienda contó de menos vuelve a la entrada de ese surtido. Si ya lo contó después, su inventario ya está bien. */
    private void entrarALaTienda(Connection c, Diferencia diferencia, String aclaracionId, Usuario quien) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT d.producto_id, d.lote_id, r.fecha FROM recepcion_surtido_detalle d
                JOIN recepciones_surtido r ON r.id = d.recepcion_id WHERE d.id = ?""")) {
            ps.setString(1, diferencia.recepcionDetalleId());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                if (!com.cremerias.puntoventa.service.AjusteService.seRevisoDespues(c, null, rs.getString(1),
                        diferencia.sucursalId(), rs.getString(3), false)) {
                    inventario.registrar(c, rs.getString(1), diferencia.sucursalId(), rs.getString(2), "DIFERENCIA_SURTIDO",
                            diferencia.cantidad(), aclaracionId, quien.id(), "Sí llegó en el surtido " + diferencia.surtidoFolio());
                }
            }
        }
    }

    /** La tienda de donde salió, si es un envío de tienda a tienda: ahí regresa lo que no llegó. */
    public Optional<String> tiendaQueLoMando(String surtidoId) {
        return database.con(c -> traslado(c, surtidoId).map(Traslado::origen));
    }

    /** Lo mismo, con su identificador: para volver a abrir ese envío desde la tienda de donde salió. */
    public Optional<String> idDeLaQueLoMando(String surtidoId) {
        return database.con(c -> traslado(c, surtidoId).map(Traslado::origenId));
    }

    /**
     * Lo que no llegó de un envío entre tiendas se quedó en la que lo mandaba: vuelve a las entradas de donde salió y, si se
     * le había descontado de su deuda, esa parte la vuelve a deber.
     */
    private void regresarALaTienda(Connection c, Traslado traslado, Diferencia diferencia, String aclaracionId, String folio,
                                   Usuario quien) throws SQLException {
        String productoId;
        String loteLlegada;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT producto_id, lote_id FROM recepcion_surtido_detalle WHERE id = ?")) {
            ps.setString(1, diferencia.recepcionDetalleId());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                productoId = rs.getString(1);
                loteLlegada = rs.getString(2);
            }
        }
        record Salida(String loteId, BigDecimal cabe) {
        }
        // Primero la que caduca el mismo día; lo que ya regresó de este envío no se vuelve a contar.
        List<Salida> salidas = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT m.lote_id, -SUM(m.cantidad) - COALESCE((
                           SELECT SUM(r.cantidad) FROM movimientos_inventario r
                           JOIN aclaraciones_surtido a ON a.id = r.referencia_id
                           JOIN recepcion_surtido_detalle d ON d.id = a.recepcion_detalle_id
                           JOIN recepciones_surtido e ON e.id = d.recepcion_id
                           WHERE r.lote_id = m.lote_id AND r.tipo = 'DIFERENCIA_SURTIDO' AND r.cantidad > 0
                             AND e.surtido_id = ?), 0)
                FROM movimientos_inventario m
                LEFT JOIN caducidades_lote k ON k.id = m.lote_id
                WHERE m.referencia_id = ? AND m.tipo = 'DEVOLUCION_SUCURSAL_SALIDA' AND m.producto_id = ?
                GROUP BY m.lote_id
                ORDER BY (k.caduca_el IS (SELECT caduca_el FROM caducidades_lote WHERE id = ?)) DESC, k.caduca_el DESC,
                         m.lote_id""")) {
            ps.setString(1, diferencia.surtidoId());
            ps.setString(2, traslado.devolucionId());
            ps.setString(3, productoId);
            ps.setString(4, loteLlegada);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    salidas.add(new Salida(rs.getString(1), BigDecimal.valueOf(rs.getDouble(2)).setScale(3, RoundingMode.HALF_UP)));
                }
            }
        }
        BigDecimal falta = diferencia.cantidad();
        for (Salida s : salidas) {
            BigDecimal aqui = falta.min(s.cabe());
            if (aqui.signum() > 0) {
                inventario.registrar(c, productoId, traslado.origenId(), s.loteId(), "DIFERENCIA_SURTIDO", aqui, aclaracionId,
                        quien.id(), "Regresó del envío " + diferencia.surtidoFolio());
                falta = falta.subtract(aqui);
            }
        }
        if (falta.signum() > 0) {
            throw new IllegalStateException(traslado.origen() + " no mandó tanto de " + diferencia.producto()
                    + " en ese envío. Actualiza la lista y vuelve a intentar.");
        }
        if (traslado.descontadoCentavos() <= 0) {
            return;
        }
        long total;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT SUM(COALESCE(importe_interno_centavos, costo_total_centavos)) FROM surtido_detalle
                WHERE surtido_id = ?""")) {
            ps.setString(1, diferencia.surtidoId());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                total = rs.getLong(1);
            }
        }
        long vuelveADeber = proporcion(traslado.descontadoCentavos(), BigDecimal.valueOf(diferencia.internoCentavos()),
                BigDecimal.valueOf(total));
        if (vuelveADeber > 0) {
            CreditoService.insertarMovimiento(c, Ids.nuevo(), folio, traslado.origenId(), "CARGO",
                    CreditoService.Concepto.DIFERENCIA_ENTREGA.name(), vuelveADeber, null, aclaracionId,
                    "Se quedó con lo que no llegó a " + diferencia.sucursal(), quien.id());
        }
    }

    // ================================================================== cancelación

    /**
     * Cancela un surtido que la sucursal todavía no recibe ni ha vendido (idempotente por
     * {@code cancelacionId}): la mercancía vuelve a los lotes del almacén de donde salió y, si fue a
     * crédito, el cargo se cancela con una nota de crédito. Devuelve el folio.
     */
    public String cancelar(String cancelacionId, String surtidoId, String motivo, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cancelar surtidos");
        String motivoLimpio = Permisos.exigirTexto(motivo, "Escribe el motivo de la cancelación.");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = folio(c, "cancelaciones_surtido", cancelacionId);
            if (ya.isPresent()) {
                return ya.get();
            }
            PorRecibir surtido = cancelable(c, surtidoId);
            String folio = bitacora.siguienteFolio(c, AccionBitacora.CANCELACION_SURTIDO.prefijo(), dispositivoId);
            for (LineaEnviada e : surtido.lineas()) {
                inventario.registrar(c, e.productoId(), surtido.sucursalId(), e.loteId(), "CANCELACION_SURTIDO",
                        e.enviada().negate(), cancelacionId, quien.id(), "Cancelación del surtido " + surtido.folio());
            }
            Optional<Traslado> traslado = traslado(c, surtidoId);
            // Regresa a los mismos lotes de donde salió: los de la tienda que lo mandó o los del almacén.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT producto_id, lote_id, -cantidad FROM movimientos_inventario
                    WHERE referencia_id = ? AND tipo = ?""")) {
                ps.setString(1, traslado.isPresent() ? traslado.get().devolucionId() : surtidoId);
                ps.setString(2, traslado.isPresent() ? "DEVOLUCION_SUCURSAL_SALIDA" : "SURTIDO_SALIDA");
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        inventario.registrar(c, rs.getString(1), traslado.isPresent() ? traslado.get().origenId() : almacenId,
                                rs.getString(2), "CANCELACION_SURTIDO",
                                BigDecimal.valueOf(rs.getDouble(3)).setScale(3, RoundingMode.HALF_UP), cancelacionId,
                                quien.id(), "Cancelación del surtido " + surtido.folio());
                    }
                }
            }
            long acreditado = 0;
            long cargo = 0;
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COALESCE(SUM(monto_centavos), 0) FROM movimientos_credito
                    WHERE surtido_id = ? AND tipo = 'CARGO'""")) {
                ps.setString(1, surtidoId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    cargo = rs.getLong(1);
                }
            }
            acreditado = CreditoService.notaDeCredito(c, bitacora, dispositivoId, surtido.sucursalId(),
                    surtido.sucursal(), CreditoService.Concepto.CANCELACION, cargo, surtidoId, cancelacionId,
                    "Cancelación del surtido " + surtido.folio(), quien);
            // A la que mandaba se le había descontado de su deuda: como se queda con la mercancía, la vuelve a deber.
            if (traslado.isPresent() && traslado.get().descontadoCentavos() > 0) {
                CreditoService.insertarMovimiento(c, Ids.nuevo(), folio, traslado.get().origenId(), "CARGO",
                        CreditoService.Concepto.CANCELACION.name(), traslado.get().descontadoCentavos(), null, cancelacionId,
                        "Se canceló lo que mandaba a " + surtido.sucursal(), quien.id());
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO cancelaciones_surtido (id, folio, surtido_id, motivo, usuario_id, fecha)
                    VALUES (?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, cancelacionId);
                ps.setString(2, folio);
                ps.setString(3, surtidoId);
                ps.setString(4, motivoLimpio);
                ps.setString(5, quien.id());
                ps.setString(6, Tiempo.ahora());
                ps.executeUpdate();
            }
            // La tienda se quedó sin lo que iba en camino: si le hace falta, se vuelve a pedir.
            for (String productoId : surtido.lineas().stream().map(LineaEnviada::productoId).distinct().toList()) {
                reabastecimiento.revisar(c, surtido.sucursalId(), productoId, quien, dispositivoId);
            }
            return bitacora.registrar(c, AccionBitacora.CANCELACION_SURTIDO, quien, dispositivoId, "cancelaciones_surtido",
                    cancelacionId, "Surtido " + surtido.folio() + " a " + surtido.sucursal() + " cancelado: la mercancía"
                            + " regresó a" + traslado.map(t -> " " + t.origen()).orElse("l almacén") + (acreditado > 0 ? " y se acreditaron " + Dinero.formatear(acreditado)
                            : "") + " · " + motivoLimpio, folio);
        });
    }

    private PorRecibir cancelable(Connection c, String surtidoId) throws SQLException {
        PorRecibir surtido = porRecibir(c, surtidoId);
        Estado estado = estado(c, surtidoId);
        if (estado == Estado.CANCELADO) {
            throw new IllegalStateException("El surtido " + surtido.folio() + " ya estaba cancelado.");
        }
        if (estado != Estado.ENVIADO) {
            throw new IllegalStateException("La sucursal ya recibió el surtido " + surtido.folio()
                    + ": para regresar mercancía registra una devolución de sucursal.");
        }
        for (LineaEnviada e : surtido.lineas()) {
            if (e.existenciaLote().compareTo(e.enviada()) < 0) {
                throw new IllegalStateException("La sucursal ya vendió o movió " + e.producto() + " de este surtido:"
                        + " registra una devolución de sucursal por lo que quede.");
            }
        }
        return surtido;
    }

    /** Falla con el motivo si no se puede cancelar; no cambia nada (se revisa antes de apartarlo en la nube). */
    public void revisarCancelacion(String surtidoId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cancelar surtidos");
        database.con(c -> cancelable(c, surtidoId));
    }

    /** El surtido todavía no sale de esta computadora: ninguna tienda lo pudo recibir. */
    public boolean sinSubir(String surtidoId) {
        return database.con(c -> existe(c, "SELECT 1 FROM sync_outbox WHERE tabla = 'surtidos' AND registro_id = ?"
                + " AND enviado_en IS NULL", surtidoId));
    }

    /**
     * Surtidos cancelados que la tienda sí recibió (estaba sin internet y no supo): tiene la mercancía, pero ya no
     * le cuenta. Se arregla surtiéndolo otra vez; por eso deja de salir cuando hay otro surtido con lo mismo.
     */
    public java.util.Set<String> canceladosQueLlegaron() {
        return database.con(RecepcionSurtidoService::canceladosQueLlegaron);
    }

    /**
     * Surtidos que se recibieron en dos computadoras sin internet: aquí quedó una recepción y la otra espera sin caber.
     * Lo que faltó se descontó dos veces. Solo de los últimos 15 días.
     */
    public java.util.List<String> recibidosDosVeces() {
        String desde = Tiempo.formatear(java.time.Instant.now().minus(15, java.time.temporal.ChronoUnit.DAYS));
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT DISTINCT s.folio, t.nombre FROM bajada_en_espera b
                    JOIN surtidos s ON s.id = json_extract(b.fila, '$.surtido_id')
                    JOIN sucursales t ON t.id = s.sucursal_id
                    JOIN recepciones_surtido r ON r.surtido_id = s.id AND r.id <> b.registro_id
                    WHERE b.tabla = 'recepciones_surtido' AND b.desde >= ? ORDER BY s.folio""")) {
                ps.setString(1, desde);
                try (ResultSet rs = ps.executeQuery()) {
                    java.util.List<String> lista = new java.util.ArrayList<>();
                    while (rs.next()) {
                        lista.add("Surtido " + rs.getString(1) + " de " + rs.getString(2)
                                + ": se recibió en dos computadoras. Si algo faltó, se descontó dos veces");
                    }
                    return lista;
                }
            }
        });
    }

    static java.util.Set<String> canceladosQueLlegaron(Connection c) throws SQLException {
        java.util.Set<String> ids = new java.util.HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT t.id FROM cancelaciones_surtido x
                JOIN surtidos t ON t.id = x.surtido_id
                JOIN recepciones_surtido r ON r.surtido_id = t.id
                WHERE NOT EXISTS (
                    SELECT 1 FROM surtidos t2 WHERE t2.sucursal_id = t.sucursal_id AND t2.id <> t.id AND t2.fecha > x.fecha
                      AND NOT EXISTS (SELECT 1 FROM cancelaciones_surtido x2 WHERE x2.surtido_id = t2.id)
                      AND NOT EXISTS (SELECT 1 FROM surtido_detalle d WHERE d.surtido_id = t.id AND NOT EXISTS (
                          SELECT 1 FROM surtido_detalle d2 WHERE d2.surtido_id = t2.id AND d2.producto_id = d.producto_id)))
                """); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ids.add(rs.getString(1));
            }
        }
        return ids;
    }

    /** De qué tienda venía un envío de tienda a tienda, y cuánto se le descontó de su deuda por mandarlo. */
    private record Traslado(String devolucionId, String origenId, String origen, long descontadoCentavos) {
    }

    /**
     * Vacío si el surtido salió del almacén. La tienda se toma de su devolución y no del nombre que quedó en las notas:
     * se lo pudieron cambiar después. Todo lo que salió tiene que venir de esa devolución.
     */
    private static Optional<Traslado> traslado(Connection c, String surtidoId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT d.id, d.sucursal_id, s.nombre, d.nota_credito_centavos
                FROM surtidos t
                JOIN movimientos_inventario m ON m.referencia_id = t.id AND m.tipo = 'SURTIDO_SALIDA'
                JOIN devolucion_sucursal_detalle x ON x.lote_destino_id = m.lote_id
                JOIN devoluciones_sucursal d ON d.id = x.devolucion_id
                JOIN sucursales s ON s.id = d.sucursal_id
                WHERE t.id = ? AND t.notas LIKE ? || '%' AND d.motivo LIKE ? || '%'
                  AND NOT EXISTS (SELECT 1 FROM movimientos_inventario o
                                  WHERE o.referencia_id = t.id AND o.tipo = 'SURTIDO_SALIDA' AND o.lote_id NOT IN (
                                      SELECT y.lote_destino_id FROM devolucion_sucursal_detalle y
                                      WHERE y.devolucion_id = d.id AND y.lote_destino_id IS NOT NULL))
                LIMIT 1""")) {
            ps.setString(1, surtidoId);
            ps.setString(2, TrasladoService.LO_MANDA);
            ps.setString(3, TrasladoService.SE_MANDO);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Traslado(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)))
                        : Optional.empty();
            }
        }
    }

    // ================================================================== utilidades

    /**
     * Si un producto viene en varios renglones (caducan en fechas distintas), cada uno lleva su fecha junto al nombre
     * para saber cuál es cuál. Va en consultas con {@code surtido_detalle d}.
     */
    static final String CON_SU_FECHA = """
            CASE WHEN (SELECT COUNT(*) FROM surtido_detalle o WHERE o.surtido_id = d.surtido_id
                       AND o.producto_id = d.producto_id) = 1 THEN ''
                 ELSE COALESCE((SELECT strftime(' (caduca %d/%m/%Y)', k.caduca_el) FROM caducidades_lote k
                                WHERE k.id = d.lote_destino_id), ' (sin fecha de caducidad)') END""";

    /** Lo que le toca a {@code parte} de un importe que se va repartiendo: al terminar suma exactamente el total. */
    static long tramo(long importe, BigDecimal van, BigDecimal parte, BigDecimal total) {
        return proporcion(importe, van.add(parte), total) - proporcion(importe, van, total);
    }

    /** Parte proporcional de un importe (el precio interno de una parte de la línea). */
    static long proporcion(long importe, BigDecimal parte, BigDecimal total) {
        if (total.signum() == 0) {
            return 0;
        }
        return BigDecimal.valueOf(importe).multiply(parte).divide(total, 0, RoundingMode.HALF_UP).longValueExact();
    }

    private static boolean existe(Connection c, String sql, String valor) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, valor);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static Optional<String> folio(Connection c, String tabla, String id) throws SQLException {
        return CompraService.folioDe(c, tabla, id);
    }
}
