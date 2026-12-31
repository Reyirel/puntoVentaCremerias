package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.service.SinVentaService;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Aviso de productos con existencia que no se han vendido: plazo en días de cada sucursal (para los
 * productos sin aviso propio) y la lista de pendientes para el administrador.
 */
public class AlertaService {

    /**
     * Los avisos del Inicio que se pueden apagar: solo los que informan. Donde hay alguien esperando, dinero de por
     * medio o producto por caducar no se apaga nada.
     */
    public enum Aviso {
        POR_ACABARSE("Productos que se van a acabar"),
        SIN_CODIGO("Productos sin código de barras"),
        SIN_CATEGORIA("Productos sin categoría"),
        DOS_FORMAS("Marcas o categorías escritas de dos formas"),
        PAGOS_DEL_MES("Pagos de cada mes sin registrar (renta, luz…)"),
        SIN_COSTO("Productos sin compra registrada"),
        TEMPORADA("Productos de temporada que sobraron"),
        SIN_VENTA("Productos que no se venden");

        private final String nombre;

        Aviso(String nombre) {
            this.nombre = nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    private static final String APAGADOS = "avisos.apagados";

    private final Database database;
    private final String dispositivoId;
    private final SinVentaService sinVenta;
    private final Clock reloj;
    /** Lo último que se revisó: Inicio y el contador del menú lo piden casi juntos, y con decenas de tiendas tarda. */
    private Revision ultima;

    private record Revision(long cambios, java.time.Instant cuando, List<SinVentaService.SinVenta> lista) {
    }
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public AlertaService(Database database, Clock reloj, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
        this.reloj = reloj;
        this.sinVenta = new SinVentaService(database, reloj);
    }

    /** Los que se apagaron, para todas las computadoras. */
    public Set<Aviso> apagados() {
        return database.con(c -> {
            Set<Aviso> apagados = EnumSet.noneOf(Aviso.class);
            try (PreparedStatement ps = c.prepareStatement("SELECT valor FROM configuracion_general WHERE clave = ?")) {
                ps.setString(1, APAGADOS);
                try (ResultSet rs = ps.executeQuery()) {
                    List<String> valores = rs.next() ? List.of(rs.getString(1).split(",")) : List.of();
                    // Uno que esta versión no conozca se ignora.
                    for (Aviso x : Aviso.values()) {
                        if (valores.contains(x.name())) {
                            apagados.add(x);
                        }
                    }
                }
            }
            return apagados;
        });
    }

    public void guardarApagados(Set<Aviso> apagados, Usuario quien) {
        Permisos.exigirAdministrador(quien, "elegir los avisos");
        List<Aviso> lista = Arrays.stream(Aviso.values()).filter(apagados::contains).toList();
        if (lista.equals(List.copyOf(apagados()))) {
            return;
        }
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            // Una computadora recién conectada se queda con lo de la nube, que puede no traer el renglón: se crea aquí.
            // Cambiarlo es lo que lo manda a la nube.
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO configuracion_general (clave, valor, actualizado_en) VALUES (?, '', ?) ON CONFLICT (clave) DO NOTHING")) {
                ps.setString(1, APAGADOS);
                ps.setString(2, Tiempo.ahora());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE configuracion_general SET valor = ?, actualizado_en = ? WHERE clave = ?")) {
                ps.setString(1, lista.stream().map(Aviso::name).collect(Collectors.joining(",")));
                ps.setString(2, Tiempo.ahora());
                ps.setString(3, APAGADOS);
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.CONFIGURACION, quien, dispositivoId, "configuracion_general", null,
                    lista.isEmpty() ? "Avisos del Inicio: todos encendidos" : "Avisos del Inicio apagados: "
                            + lista.stream().map(Aviso::toString).collect(Collectors.joining(", ")));
        });
    }

    /** Días configurados para esa sucursal, o el valor por defecto si aún no se ha definido. */
    public int diasSinVenta(String sucursalId) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT dias_sin_venta FROM alertas_sucursal WHERE sucursal_id = ?")) {
                ps.setString(1, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : SinVentaService.DIAS_POR_DEFECTO;
                }
            }
        });
    }

    public String guardarDiasSinVenta(Sucursal sucursal, int dias, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cambiar los avisos de días sin venta");
        if (dias < 1 || dias > 365) {
            throw new IllegalArgumentException("Los días deben estar entre 1 y 365.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO alertas_sucursal (sucursal_id, dias_sin_venta, actualizado_en) VALUES (?, ?, ?)
                    ON CONFLICT (sucursal_id) DO UPDATE SET
                        dias_sin_venta = excluded.dias_sin_venta, actualizado_en = excluded.actualizado_en""")) {
                ps.setString(1, sucursal.id());
                ps.setInt(2, dias);
                ps.setString(3, Tiempo.ahora());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.CONFIGURACION, quien, dispositivoId, "alertas_sucursal",
                    sucursal.id(), sucursal.nombre() + ": aviso de productos sin venta a " + dias + " días");
        });
    }

    /**
     * Productos sin venta que le tocan al administrador en todas las sucursales: los que tienen
     * aviso propio para el administrador y los que no, con el plazo en días de su sucursal.
     */
    public synchronized List<SinVentaService.SinVenta> productosSinVenta() {
        // Todo lo que se cambia aquí se apunta para subir: si no hay nada nuevo apuntado, lo revisado sigue valiendo.
        long cambios = database.con(c -> {
            try (var st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT seq FROM sqlite_sequence WHERE name = 'sync_outbox'")) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        });
        java.time.Instant ahora = reloj.instant();
        if (ultima == null || ultima.cambios() != cambios || ahora.isBefore(ultima.cuando())
                || java.time.Duration.between(ultima.cuando(), ahora).getSeconds() >= 30) {
            ultima = new Revision(cambios, ahora, List.copyOf(sinVenta.pendientes(Rol.ADMINISTRADOR, null)));
        }
        return ultima.lista();
    }
}
