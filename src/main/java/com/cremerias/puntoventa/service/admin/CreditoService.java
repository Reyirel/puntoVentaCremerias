package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.PagoAlmacen;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Crédito de cada sucursal con el almacén: cargos (lo que recibió de cada surtido, al precio interno) y abonos.
 * Un abono es un pago o una nota de crédito (devolución, diferencia de entrega, cancelación de un
 * surtido); el saldo siempre es cargos − abonos. Si queda negativo es dinero a favor de la tienda (devolvió
 * algo que ya había pagado, o mandó de más) y se descuenta solo de su próximo surtido.
 */
public class CreditoService {

    /** Concepto de un movimiento de crédito. */
    public enum Concepto {
        SURTIDO("Surtido"), PAGO("Abono"), DEVOLUCION("Nota de crédito por devolución"),
        DIFERENCIA_ENTREGA("Diferencia de entrega"),
        CANCELACION("Nota de crédito por cancelación"), AJUSTE("Se quitó un abono");

        private final String nombre;

        Concepto(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }
    }

    /** @param enCamino lo que se le mandó y todavía no recibe: se le cobra al recibirlo */
    public record Saldo(Sucursal sucursal, long cargos, long abonos, long enCamino) {
        public long saldo() {
            return cargos - abonos;
        }
    }

    /**
     * @param surtidoId    surtido del cargo (o del que se cancela/acredita), si aplica
     * @param referenciaId documento que originó el movimiento (surtido, devolución, aclaración…)
     */
    public record Movimiento(String id, String folio, String tipo, long montoCentavos, String nota, Instant fecha,
                             String usuario, Concepto concepto, String surtidoId, String referenciaId) {

        public boolean esCargo() {
            return "CARGO".equals(tipo);
        }
    }

    /** Abono registrado: para el ticket. */
    public record Abono(String folio, Sucursal sucursal, long montoCentavos, long saldoAnterior, long saldoNuevo,
                        String nota, Instant fecha, String usuario) {
    }

    /**
     * Cargo con lo que aún falta pagar. Los abonos se aplican primero a la nota que mencionan (una
     * cancelación o diferencia de ese surtido) y el resto a los cargos más antiguos.
     */
    public record NotaPendiente(String cargoId, String folio, String surtidoId, Instant fecha, long importeCentavos,
                                long abonadoCentavos, long pendienteCentavos, long dias) {
    }

    /** Saldo pendiente por antigüedad de la nota. */
    public record Antiguedad(long de0a30, long de31a60, long de61a90, long masDe90) {
        public long total() {
            return de0a30 + de31a60 + de61a90 + masDe90;
        }
    }

    /** Dinero que una tienda sacó de su caja para pagarle al almacén y que nadie ha confirmado. */
    public record PagoPorConfirmar(String movimientoId, Sucursal sucursal, long montoCentavos, Instant fecha,
                                   String usuario) {
    }

    /**
     * Lo que ve la tienda antes de pagar.
     *
     * @param sinConfirmar pagos que ya sacó de su caja y la sede todavía no confirma
     */
    public record Cuenta(long saldo, long enCamino, long sinConfirmar) {
    }

    /** El pago se quiere confirmar y la tienda no debe: puede ser otro pago de verdad o uno que ya se anotó. */
    public static class YaNoDebe extends IllegalStateException {
        YaNoDebe(String mensaje) {
            super(mensaje);
        }
    }

    /** El abono {@code k} se quitó: hay un cargo que lo regresa. */
    private static final String SE_QUITO = "EXISTS (SELECT 1 FROM movimientos_credito q WHERE q.referencia_id = k.id "
            + "AND q.tipo = 'CARGO' AND q.concepto = 'AJUSTE')";

    /** Con esto termina lo que se anota al descartar un pago; sigue el folio del abono hecho a mano. */
    private static final String EN_EL_ABONO = " en el abono ";

    /** El folio del abono con el que se descartó en {@code b}; vacío si no se encontró cuál era. */
    private static final String FOLIO_DEL_ABONO = "CASE WHEN instr(b.descripcion, '" + EN_EL_ABONO + "') > 0 THEN "
            + "substr(b.descripcion, instr(b.descripcion, '" + EN_EL_ABONO + "') + " + EN_EL_ABONO.length() + ") END";

    /** El retiro {@code m} no lo ha confirmado ni descartado la sede, o el abono con que se hizo ya se quitó. */
    private static final String SIN_CONFIRMAR = " NOT EXISTS (SELECT 1 FROM movimientos_credito k WHERE k.referencia_id = m.id "
            + "AND NOT " + SE_QUITO + ") AND NOT EXISTS (SELECT 1 FROM bitacora b WHERE b.entidad_id = m.id "
            + "AND b.entidad = 'movimientos_caja' AND NOT EXISTS (SELECT 1 FROM movimientos_credito k WHERE k.folio = "
            + FOLIO_DEL_ABONO + " AND " + SE_QUITO + ")) ";

    /** La tienda no se entera cuando la sede quita un pago repetido: después de estos días ya no se le muestra. */
    private static final int DIAS_SIN_CONFIRMAR = 30;

    private final Database database;
    private final String dispositivoId;
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public CreditoService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Saldo (cargos − abonos) de una sola sucursal, para el módulo Indicadores. */
    public long saldo(String sucursalId) {
        return database.con(c -> saldo(c, sucursalId));
    }

    public List<Saldo> saldos(List<Sucursal> sucursales) {
        return database.con(c -> {
            List<Saldo> lista = new ArrayList<>();
            for (Sucursal s : sucursales) {
                lista.add(new Saldo(s, suma(c, s.id(), "CARGO"), suma(c, s.id(), "ABONO"), enCamino(c, s.id())));
            }
            return lista;
        });
    }

    /** Cuánto debe la tienda: lo ve su supervisor o el administrador, no el cajero. */
    public Cuenta cuenta(String sucursalId, Usuario quien) {
        Permisos.exigirSupervisorOAdministrador(quien, sucursalId, "ver lo que debe la tienda");
        return database.con(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COALESCE(SUM(m.monto_centavos), 0)
                    FROM movimientos_caja m JOIN turnos_caja t ON t.id = m.turno_id
                    WHERE m.tipo = 'RETIRO' AND t.sucursal_id = ? AND m.fecha >= ? AND """ + " " + PagoAlmacen.ES_SQL
                    + " AND" + SIN_CONFIRMAR)) {
                ps.setString(1, sucursalId);
                ps.setString(2, Tiempo.formatear(Instant.now().minus(DIAS_SIN_CONFIRMAR, ChronoUnit.DAYS)));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return new Cuenta(saldo(c, sucursalId), enCamino(c, sucursalId), rs.getLong(1));
                }
            }
        });
    }

    private static long enCamino(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COALESCE(SUM(t.total_interno_centavos), 0) FROM surtidos t
                WHERE t.sucursal_id = ? AND t.requiere_recepcion = 1
                  AND NOT EXISTS (SELECT 1 FROM recepciones_surtido r WHERE r.surtido_id = t.id)
                  AND NOT EXISTS (SELECT 1 FROM cancelaciones_surtido x WHERE x.surtido_id = t.id)
                  AND NOT EXISTS (SELECT 1 FROM movimientos_credito m WHERE m.surtido_id = t.id)""")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    public List<Movimiento> movimientos(String sucursalId) {
        return database.con(c -> movimientos(c, sucursalId));
    }

    private static List<Movimiento> movimientos(Connection c, String sucursalId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT m.id, m.folio, m.tipo, m.monto_centavos, m.nota, m.fecha, u.nombre_completo, m.concepto,
                       m.surtido_id, m.referencia_id
                FROM movimientos_credito m JOIN usuarios u ON u.id = m.usuario_id
                WHERE m.sucursal_id = ? ORDER BY m.fecha DESC, m.rowid DESC""")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                List<Movimiento> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(new Movimiento(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                            rs.getString(5), Tiempo.leer(rs.getString(6)), rs.getString(7),
                            concepto(rs.getString(3), rs.getString(8)), rs.getString(9), rs.getString(10)));
                }
                return lista;
            }
        }
    }

    public Abono abonar(Sucursal sucursal, long monto, String nota, Usuario quien) {
        Permisos.exigirAdministrador(quien, "registrar abonos");
        if (monto <= 0) {
            throw new IllegalArgumentException("El abono debe ser mayor a cero.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            // Escrito a mano, un abono mayor a la deuda casi siempre es un cero de más.
            long saldo = saldo(c, sucursal.id());
            if (monto > saldo) {
                throw new IllegalArgumentException(saldo <= 0 ? sucursal.nombre() + " no debe nada."
                        : "El abono no puede ser mayor al saldo (" + Dinero.formatear(saldo) + ").");
            }
            return abonar(c, sucursal, monto, null, nota, quien);
        });
    }

    /** Un abono de lo mismo que ya se anotó ese día y no se ha quitado: casi siempre es el mismo dinero dos veces. */
    public Optional<Movimiento> abonoIgual(String sucursalId, long monto, LocalDate dia) {
        List<Movimiento> todos = movimientos(sucursalId);
        java.util.Set<String> quitados = quitados(todos);
        return todos.stream().filter(m -> !m.esCargo() && m.concepto() == Concepto.PAGO && m.montoCentavos() == monto
                && !quitados.contains(m.id())
                && m.fecha().atZone(ZoneId.systemDefault()).toLocalDate().equals(dia)).findFirst();
    }

    private Abono abonar(Connection c, Sucursal sucursal, long monto, String referenciaId, String nota, Usuario quien)
            throws SQLException {
        long saldo = saldo(c, sucursal.id());
        String folio = bitacora.siguienteFolio(c, AccionBitacora.ABONO_CREDITO.prefijo(), dispositivoId);
        // Confirmar el mismo pago en dos computadoras sin internet da el mismo número: en la nube queda un solo abono.
        // Si ya se había confirmado y se quitó, éste es otro abono y lleva otro número.
        int quitados = referenciaId == null ? 0 : contarAbonos(c, referenciaId);
        String id = referenciaId == null ? Ids.nuevo()
                : idFijo("abono:" + referenciaId + (quitados == 0 ? "" : ":" + quitados));
        String ahora = insertarMovimiento(c, id, folio, sucursal.id(), "ABONO", Concepto.PAGO.name(), monto, null, referenciaId,
                nota == null || nota.isBlank() ? null : nota.strip(), quien.id());
        bitacora.registrar(c, AccionBitacora.ABONO_CREDITO, quien, dispositivoId, "movimientos_credito", id,
                sucursal.nombre() + ": abono de " + Dinero.formatear(monto) + ", saldo " + Dinero.saldo(saldo)
                        + " → " + Dinero.saldo(saldo - monto)
                        + (nota != null && nota.startsWith("De su caja salieron") ? ". " + nota : ""), folio);
        return new Abono(folio, sucursal, monto, saldo, saldo - monto, nota, Tiempo.leer(ahora), quien.nombreCompleto());
    }

    private static String idFijo(String clave) {
        return java.util.UUID.nameUUIDFromBytes(clave.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private static int contarAbonos(Connection c, String referenciaId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM movimientos_credito WHERE referencia_id = ? AND tipo = 'ABONO'")) {
            ps.setString(1, referenciaId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /**
     * Quita un abono mal anotado: no se borra, se anota un cargo por lo mismo ligado a él. La tienda vuelve a deber ese
     * dinero y ninguna caja ni corte se mueve. Si venía de un retiro de su caja, ese pago vuelve a quedar por confirmar.
     */
    public String quitarAbono(String abonoId, String motivo, Usuario quien) {
        Permisos.exigirAdministrador(quien, "quitar abonos");
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("Escribe por qué se quita.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String sucursalId;
            String sucursal;
            String folioAbono;
            long monto;
            try (PreparedStatement ps = c.prepareStatement("SELECT k.sucursal_id, s.nombre, k.folio, k.monto_centavos, "
                    + SE_QUITO + " FROM movimientos_credito k JOIN sucursales s ON s.id = k.sucursal_id "
                    + "WHERE k.id = ? AND k.tipo = 'ABONO' AND k.concepto = 'PAGO'")) {
                ps.setString(1, abonoId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("Solo se quitan los abonos.");
                    }
                    if (rs.getBoolean(5)) {
                        throw new IllegalStateException("Ese abono ya se había quitado.");
                    }
                    sucursalId = rs.getString(1);
                    sucursal = rs.getString(2);
                    folioAbono = rs.getString(3);
                    monto = rs.getLong(4);
                }
            }
            long saldo = saldo(c, sucursalId);
            String folio = bitacora.siguienteFolio(c, AccionBitacora.ABONO_CREDITO.prefijo(), dispositivoId);
            // Quitarlo en dos computadoras sin internet da el mismo número: en la nube se quita una sola vez.
            String id = idFijo("quitar:" + abonoId);
            insertarMovimiento(c, id, folio, sucursalId, "CARGO", Concepto.AJUSTE.name(), monto, null, abonoId,
                    motivo.strip() + " · abono " + folioAbono, quien.id());
            return bitacora.registrar(c, AccionBitacora.ABONO_CREDITO, quien, dispositivoId, "movimientos_credito", id,
                    sucursal + ": se quitó el abono " + folioAbono + " de " + Dinero.formatear(monto) + " (" + motivo.strip()
                            + "), saldo " + Dinero.saldo(saldo) + " → " + Dinero.saldo(saldo + monto), folio);
        });
    }

    /** Los retiros «Pago al almacén» de las tiendas que la sede aún no confirma, del más antiguo al más nuevo. */
    public List<PagoPorConfirmar> porConfirmar(List<Sucursal> tiendas, Usuario quien) {
        Permisos.exigirAdministrador(quien, "confirmar los pagos de las tiendas");
        Map<String, Sucursal> porId = new LinkedHashMap<>();
        tiendas.forEach(s -> porId.put(s.id(), s));
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT m.id, t.sucursal_id, m.monto_centavos, m.fecha, u.nombre_completo
                    FROM movimientos_caja m JOIN turnos_caja t ON t.id = m.turno_id JOIN usuarios u ON u.id = m.usuario_id
                    WHERE m.tipo = 'RETIRO' AND """ + " " + PagoAlmacen.ES_SQL + " AND" + SIN_CONFIRMAR + "ORDER BY m.fecha")) {
                try (ResultSet rs = ps.executeQuery()) {
                    List<PagoPorConfirmar> lista = new ArrayList<>();
                    while (rs.next()) {
                        Sucursal s = porId.get(rs.getString(2));
                        if (s != null) {
                            lista.add(new PagoPorConfirmar(rs.getString(1), s, rs.getLong(3), Tiempo.leer(rs.getString(4)),
                                    rs.getString(5)));
                        }
                    }
                    return lista;
                }
            }
        });
    }

    /** La sede recibió el dinero: baja lo que debe la tienda. Si mandó de más, lo que sobra le queda a favor. */
    public Abono confirmar(PagoPorConfirmar pago, Usuario quien) {
        return confirmar(pago, false, quien);
    }

    /** @param aunqueNoDeba ya se revisó que es otro pago: se anota y todo le queda a favor a la tienda */
    public Abono confirmar(PagoPorConfirmar pago, boolean aunqueNoDeba, Usuario quien) {
        return confirmar(pago, aunqueNoDeba, pago.montoCentavos(), null, quien);
    }

    /**
     * @param recibido lo que de verdad llegó: solo eso baja la deuda
     * @param porQue   qué pasó con lo que faltó; obligatorio si llegó menos de lo que salió de la caja
     */
    public Abono confirmar(PagoPorConfirmar pago, boolean aunqueNoDeba, long recibido, String porQue, Usuario quien) {
        Permisos.exigirAdministrador(quien, "confirmar los pagos de las tiendas");
        if (recibido <= 0) {
            throw new IllegalArgumentException("Escribe cuánto te llegó.");
        }
        if (recibido > pago.montoCentavos()) {
            throw new IllegalArgumentException("De su caja salieron " + Dinero.formatear(pago.montoCentavos())
                    + ": no pudo llegar más. Si te dieron otro dinero, anótalo aparte con «Registrar abono».");
        }
        boolean completo = recibido == pago.montoCentavos();
        if (!completo && (porQue == null || porQue.isBlank())) {
            throw new IllegalArgumentException("Escribe qué pasó con lo que faltó.");
        }
        String nota = completo ? "Efectivo de su caja" : "De su caja salieron " + Dinero.formatear(pago.montoCentavos())
                + " y llegaron " + Dinero.formatear(recibido) + ": " + porQue.strip();
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            exigirSinConfirmar(c, pago);
            long saldo = saldo(c, pago.sucursal().id());
            // Pagó antes de confirmar lo que viene en camino: le queda a favor y se descuenta al recibirlo.
            if (!aunqueNoDeba && saldo <= 0 && enCamino(c, pago.sucursal().id()) == 0) {
                throw new YaNoDebe(pago.sucursal().nombre() + " ya no debe nada. Si este pago ya lo habías "
                        + "abonado, pulsa «Ya estaba anotado».");
            }
            return abonar(c, pago.sucursal(), recibido, pago.movimientoId(), nota, quien);
        });
    }

    /** El pago ya se había abonado a mano: sale de la lista sin mover el saldo. Si después se quita ese abono, vuelve a salir. */
    public String descartar(PagoPorConfirmar pago, Usuario quien) {
        Permisos.exigirAdministrador(quien, "confirmar los pagos de las tiendas");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            exigirSinConfirmar(c, pago);
            String abono = abonoAMano(c, pago);
            return bitacora.registrar(c, AccionBitacora.ABONO_CREDITO, quien, dispositivoId, "movimientos_caja",
                    pago.movimientoId(), pago.sucursal().nombre() + ": el pago de " + Dinero.formatear(pago.montoCentavos())
                            + " ya estaba anotado" + (abono == null ? "" : EN_EL_ABONO + abono));
        });
    }

    /**
     * El folio del abono a mano de esa tienda en que se anotó el pago: el del mismo importe o, si juntaron varios pagos en
     * uno, el que todavía tiene lugar para este. Entre iguales, el de fecha más cercana.
     */
    private static String abonoAMano(Connection c, PagoPorConfirmar pago) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT k.folio FROM movimientos_credito k
                WHERE k.sucursal_id = ?1 AND k.tipo = 'ABONO' AND k.concepto = 'PAGO' AND k.referencia_id IS NULL
                  AND NOT """ + " " + SE_QUITO + """

                  AND k.monto_centavos >= ?2 + (SELECT COALESCE(SUM(m.monto_centavos), 0)
                      FROM turnos_caja t JOIN movimientos_caja m ON m.turno_id = t.id
                      WHERE t.sucursal_id = ?1 AND m.tipo = 'RETIRO' AND EXISTS (
                          SELECT 1 FROM bitacora b WHERE b.entidad_id = m.id AND b.entidad = 'movimientos_caja'
                            AND k.folio = """ + " " + FOLIO_DEL_ABONO + """
                ))
                ORDER BY k.monto_centavos <> ?2, abs(julianday(k.fecha) - julianday(?3)) LIMIT 1""")) {
            ps.setString(1, pago.sucursal().id());
            ps.setLong(2, pago.montoCentavos());
            ps.setString(3, Tiempo.formatear(pago.fecha()));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static void exigirSinConfirmar(Connection c, PagoPorConfirmar pago) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM movimientos_caja m WHERE m.id = ? AND" + SIN_CONFIRMAR)) {
            ps.setString(1, pago.movimientoId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("Ese pago ya se había confirmado.");
                }
            }
        }
    }

    /**
     * Nota de crédito dentro de otra operación (devolución, diferencia, cancelación). Se acredita completa: si la
     * tienda ya había pagado esa mercancía, le queda a favor. Devuelve lo acreditado.
     */
    static long notaDeCredito(Connection c, BitacoraRepository bitacora, String dispositivoId, String sucursalId,
                              String sucursalNombre, Concepto concepto, long monto, String surtidoId, String referenciaId,
                              String nota, Usuario quien) throws SQLException {
        if (monto <= 0) {
            return 0;
        }
        long saldo = saldo(c, sucursalId);
        String folio = bitacora.siguienteFolio(c, AccionBitacora.NOTA_CREDITO.prefijo(), dispositivoId);
        String id = Ids.nuevo();
        insertarMovimiento(c, id, folio, sucursalId, "ABONO", concepto.name(), monto, surtidoId, referenciaId, nota,
                quien.id());
        bitacora.registrar(c, AccionBitacora.NOTA_CREDITO, quien, dispositivoId, "movimientos_credito", id,
                sucursalNombre + ": " + concepto.nombre().toLowerCase() + " por " + Dinero.formatear(monto)
                        + ", saldo " + Dinero.saldo(saldo) + " → " + Dinero.saldo(saldo - monto), folio);
        return monto;
    }

    /** Inserta un movimiento de crédito. Devuelve la fecha con que quedó. */
    static String insertarMovimiento(Connection c, String id, String folio, String sucursalId, String tipo,
                                     String concepto, long monto, String surtidoId, String referenciaId, String nota,
                                     String usuarioId) throws SQLException {
        String ahora = Tiempo.ahora();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO movimientos_credito (id, folio, sucursal_id, tipo, monto_centavos, surtido_id, nota, usuario_id,
                                                 fecha, concepto, referencia_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, id);
            ps.setString(2, folio);
            ps.setString(3, sucursalId);
            ps.setString(4, tipo);
            ps.setLong(5, monto);
            ps.setString(6, surtidoId);
            ps.setString(7, nota);
            ps.setString(8, usuarioId);
            ps.setString(9, ahora);
            ps.setString(10, concepto);
            ps.setString(11, referenciaId);
            ps.executeUpdate();
        }
        return ahora;
    }

    /** Cargos con lo que aún se debe de cada uno (los ya pagados no aparecen), del más antiguo al más nuevo. */
    public List<NotaPendiente> notasPendientes(String sucursalId, LocalDate hoy) {
        return database.con(c -> notasPendientes(movimientos(c, sucursalId), hoy));
    }

    /** Los abonos que se quitaron. */
    public static java.util.Set<String> quitados(List<Movimiento> movimientos) {
        return movimientos.stream().filter(m -> m.esCargo() && m.concepto() == Concepto.AJUSTE)
                .map(Movimiento::referenciaId).collect(java.util.stream.Collectors.toSet());
    }

    static List<NotaPendiente> notasPendientes(List<Movimiento> todos, LocalDate hoy) {
        // Un abono quitado y su corrección se anulan: lo que se vuelve a deber es la nota de antes, con sus días.
        java.util.Set<String> quitados = quitados(todos);
        java.util.Set<String> estan = todos.stream().map(Movimiento::id).collect(java.util.stream.Collectors.toSet());
        List<Movimiento> movimientos = todos.stream().filter(m -> !quitados.contains(m.id())
                && !(m.esCargo() && m.concepto() == Concepto.AJUSTE && estan.contains(m.referenciaId()))).toList();
        List<Movimiento> cargos = new ArrayList<>(movimientos.stream().filter(Movimiento::esCargo).toList());
        cargos.sort((a, b) -> a.fecha().compareTo(b.fecha()));
        Map<String, long[]> abonado = new LinkedHashMap<>();
        cargos.forEach(cg -> abonado.put(cg.id(), new long[]{0}));
        long libre = 0;
        // Primero las notas de crédito que mencionan su surtido; el resto (pagos) al cargo más antiguo.
        for (Movimiento m : movimientos) {
            if (m.esCargo()) {
                continue;
            }
            long monto = m.montoCentavos();
            if (m.concepto() != Concepto.PAGO && m.surtidoId() != null) {
                for (Movimiento cargo : cargos) {
                    if (m.surtidoId().equals(cargo.surtidoId())) {
                        long[] a = abonado.get(cargo.id());
                        long aplica = Math.min(monto, cargo.montoCentavos() - a[0]);
                        a[0] += aplica;
                        monto -= aplica;
                        break;
                    }
                }
            }
            libre += monto;
        }
        for (Movimiento cargo : cargos) {
            long[] a = abonado.get(cargo.id());
            long aplica = Math.min(libre, cargo.montoCentavos() - a[0]);
            a[0] += aplica;
            libre -= aplica;
        }
        List<NotaPendiente> pendientes = new ArrayList<>();
        for (Movimiento cargo : cargos) {
            long pagado = abonado.get(cargo.id())[0];
            long pendiente = cargo.montoCentavos() - pagado;
            if (pendiente > 0) {
                long dias = ChronoUnit.DAYS.between(cargo.fecha().atZone(ZoneId.systemDefault()).toLocalDate(), hoy);
                pendientes.add(new NotaPendiente(cargo.id(), cargo.folio(), cargo.surtidoId(), cargo.fecha(),
                        cargo.montoCentavos(), pagado, pendiente, Math.max(0, dias)));
            }
        }
        return pendientes;
    }

    /** Saldo pendiente de la sucursal por antigüedad de sus notas: 0–30, 31–60, 61–90 y más de 90 días. */
    public Antiguedad antiguedad(String sucursalId, LocalDate hoy) {
        return antiguedad(notasPendientes(sucursalId, hoy));
    }

    static Antiguedad antiguedad(List<NotaPendiente> notas) {
        long a = 0;
        long b = 0;
        long c = 0;
        long d = 0;
        for (NotaPendiente n : notas) {
            if (n.dias() <= 30) {
                a += n.pendienteCentavos();
            } else if (n.dias() <= 60) {
                b += n.pendienteCentavos();
            } else if (n.dias() <= 90) {
                c += n.pendienteCentavos();
            } else {
                d += n.pendienteCentavos();
            }
        }
        return new Antiguedad(a, b, c, d);
    }

    static long saldo(Connection c, String sucursalId) throws SQLException {
        return suma(c, sucursalId, "CARGO") - suma(c, sucursalId, "ABONO");
    }

    private static long suma(Connection c, String sucursalId, String tipo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(SUM(monto_centavos), 0) FROM movimientos_credito WHERE sucursal_id = ? AND tipo = ?")) {
            ps.setString(1, sucursalId);
            ps.setString(2, tipo);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static Concepto concepto(String tipo, String texto) {
        if (texto == null) {
            return "CARGO".equals(tipo) ? Concepto.SURTIDO : Concepto.PAGO;
        }
        return Concepto.valueOf(texto);
    }
}
