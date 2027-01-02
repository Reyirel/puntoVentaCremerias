package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.CaducidadRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.Peps;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Productos armados con otros (una despensa, una charola). Se arman en el almacén: salen los componentes y entra el
 * paquete con lo que costaron. De ahí en adelante es un producto como cualquiera: se surte, se escanea y se vende.
 */
public class PaqueteService {

    /** @param cantidad lo que lleva un paquete, en la unidad del componente */
    public record Parte(String productoId, BigDecimal cantidad) {
    }

    /** @param hay lo que hay del componente en el almacén */
    public record Componente(String productoId, String nombre, Unidad unidad, BigDecimal cantidad, BigDecimal hay) {
        int alcanza() {
            return hay.signum() <= 0 ? 0 : hay.divide(cantidad, 0, RoundingMode.FLOOR).intValue();
        }
    }

    public record Paquete(String productoId, String nombre, List<Componente> componentes, BigDecimal hay) {
        /** Cuántos se pueden armar con lo que hay en el almacén. */
        public int alcanza() {
            return componentes.stream().mapToInt(Componente::alcanza).min().orElse(0);
        }
    }

    private final Database database;
    private final String dispositivoId;
    private final String almacenId;
    private final LoteRepository lotes = new LoteRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final CaducidadRepository caducidades = new CaducidadRepository();

    PaqueteService(Database database, String dispositivoId, String almacenId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
        this.almacenId = almacenId;
    }

    public List<Paquete> listar(Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver los paquetes");
        return database.con(c -> leer(c, null));
    }

    private List<Paquete> leer(Connection c, String paqueteId) throws SQLException {
        Map<String, Paquete> paquetes = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT p.id, p.nombre, x.id, x.nombre, x.unidad, k.cantidad
                FROM componentes_paquete k
                JOIN productos p ON p.id = k.paquete_id
                JOIN productos x ON x.id = k.componente_id
                WHERE k.eliminado_en IS NULL AND p.eliminado_en IS NULL AND (?1 IS NULL OR p.id = ?1)
                ORDER BY p.nombre COLLATE NOCASE, x.nombre COLLATE NOCASE""")) {
            ps.setString(1, paqueteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String id = rs.getString(1);
                    if (!paquetes.containsKey(id)) {
                        paquetes.put(id, new Paquete(id, rs.getString(2), new ArrayList<>(), lotes.existencia(c, id, almacenId)));
                    }
                    paquetes.get(id).componentes().add(new Componente(rs.getString(3), rs.getString(4),
                            Unidad.valueOf(rs.getString(5)),
                            BigDecimal.valueOf(rs.getDouble(6)).setScale(3, RoundingMode.HALF_UP),
                            lotes.existencia(c, rs.getString(3), almacenId)));
                }
            }
        }
        return List.copyOf(paquetes.values());
    }

    /** Lo que pesa un paquete en gramos: lo que suma todo lo que lleva. */
    public static BigDecimal peso(List<Parte> partes, List<ProductoCatalogo> productos) {
        BigDecimal total = BigDecimal.ZERO;
        for (Parte parte : partes) {
            ProductoCatalogo p = productos.stream().filter(x -> x.id().equals(parte.productoId())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Uno de los productos que lleva ya no está en tus productos."));
            BigDecimal uno = p.gramajeGramos() != null ? p.gramajeGramos()
                    : p.unidad() == Unidad.KG ? new BigDecimal("1000") : BigDecimal.ZERO;
            if (uno.signum() <= 0) {
                throw new IllegalArgumentException("A " + p.nombre() + " le falta cuánto pesa. Ponlo en «Productos» y vuelve a intentarlo.");
            }
            total = total.add(uno.multiply(parte.cantidad()));
        }
        return total.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    /** Dice qué lleva el paquete; lo que tenía antes se reemplaza. */
    public void guardar(Usuario quien, String paqueteId, List<Parte> partes) {
        Permisos.exigirAdministrador(quien, "cambiar los paquetes");
        if (paqueteId == null) {
            throw new IllegalArgumentException("Elige el producto que se arma.");
        }
        if (partes == null || partes.isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un producto de los que lleva.");
        }
        Set<String> ids = new HashSet<>();
        for (Parte p : partes) {
            if (p.cantidad() == null || p.cantidad().signum() <= 0) {
                throw new IllegalArgumentException("Las cantidades deben ser mayores a cero.");
            }
            if (p.productoId().equals(paqueteId)) {
                throw new IllegalArgumentException("Un paquete no puede llevarse a sí mismo.");
            }
            if (!ids.add(p.productoId())) {
                throw new IllegalArgumentException("Hay un producto repetido: junta sus cantidades.");
            }
        }
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String[] paquete = producto(c, paqueteId);
            if (!"PZA".equals(paquete[1])) {
                throw new IllegalArgumentException(paquete[0] + " se vende por kilo. Un paquete se vende por pieza.");
            }
            if (existe(c, "SELECT 1 FROM componentes_paquete WHERE componente_id = ? AND eliminado_en IS NULL", paqueteId)) {
                throw new IllegalArgumentException(paquete[0] + " ya va dentro de otro paquete.");
            }
            List<String> textos = new ArrayList<>();
            for (Parte p : partes) {
                String[] x = producto(c, p.productoId());
                if (existe(c, "SELECT 1 FROM componentes_paquete WHERE paquete_id = ? AND eliminado_en IS NULL", p.productoId())) {
                    throw new IllegalArgumentException(x[0] + " también es un paquete. Agrega lo que lleva por separado.");
                }
                if ("PZA".equals(x[1]) && p.cantidad().stripTrailingZeros().scale() > 0) {
                    throw new IllegalArgumentException(x[0] + " se cuenta por piezas enteras.");
                }
                textos.add(Cantidades.formatear(Unidad.valueOf(x[1]), p.cantidad()) + " de " + x[0]);
            }
            quitar(c, paqueteId, quien);
            String ahora = Tiempo.ahora();
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO componentes_paquete (id, paquete_id, componente_id, cantidad, usuario_id, creado_en, actualizado_en)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET cantidad = excluded.cantidad, usuario_id = excluded.usuario_id,
                                                   actualizado_en = excluded.actualizado_en, eliminado_en = NULL""")) {
                for (Parte p : partes) {
                    ps.setString(1, UUID.nameUUIDFromBytes((paqueteId + "|" + p.productoId())
                            .getBytes(StandardCharsets.UTF_8)).toString());
                    ps.setString(2, paqueteId);
                    ps.setString(3, p.productoId());
                    ps.setBigDecimal(4, p.cantidad());
                    ps.setString(5, quien.id());
                    ps.setString(6, ahora);
                    ps.setString(7, ahora);
                    ps.executeUpdate();
                }
            }
            bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", paqueteId,
                    paquete[0] + " se arma con " + String.join(", ", textos));
            return null;
        });
    }

    /** Deja de ser un paquete. El producto y lo que ya se armó se quedan. */
    public void quitar(Usuario quien, String paqueteId) {
        Permisos.exigirAdministrador(quien, "cambiar los paquetes");
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            quitar(c, paqueteId, quien);
            bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", paqueteId,
                    producto(c, paqueteId)[0] + " ya no se arma con otros productos");
            return null;
        });
    }

    private static void quitar(Connection c, String paqueteId, Usuario quien) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE componentes_paquete SET eliminado_en = ?1, actualizado_en = ?1, usuario_id = ?2
                WHERE paquete_id = ?3 AND eliminado_en IS NULL""")) {
            ps.setString(1, Tiempo.ahora());
            ps.setString(2, quien.id());
            ps.setString(3, paqueteId);
            ps.executeUpdate();
        }
    }

    /**
     * Arma paquetes en el almacén: salen los componentes, de lo más antiguo, y entra el paquete con su costo y la
     * caducidad más próxima. Repetirlo con el mismo {@code id} no arma dos veces. Devuelve el folio.
     */
    public String armar(Usuario quien, String id, String paqueteId, int cuantos) {
        Permisos.exigirAdministrador(quien, "armar paquetes");
        if (cuantos <= 0) {
            throw new IllegalArgumentException("Escribe cuántos vas a armar.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = CompraService.folioDe(c, "paquetes_armados", id);
            if (ya.isPresent()) {
                return ya.get();
            }
            Paquete paquete = leer(c, paqueteId).stream().findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Primero di qué lleva ese paquete."));
            String folio = bitacora.siguienteFolio(c, AccionBitacora.TRANSFORMACION.prefijo(), dispositivoId);
            BigDecimal piezas = BigDecimal.valueOf(cuantos);
            long costo = 0;
            for (Componente x : paquete.componentes()) {
                for (Peps.Salida s : Peps.salidaVigente(c, x.productoId(), x.nombre(), x.unidad(), almacenId,
                        x.cantidad().multiply(piezas))) {
                    inventario.registrar(c, x.productoId(), almacenId, s.lote().id(), "TRANSFORMACION_SALIDA",
                            s.cantidad().negate(), id, quien.id(), "Para armar " + paquete.nombre() + " " + folio);
                    costo += s.costoCentavos();
                }
            }
            long costoUnitario = BigDecimal.valueOf(costo).divide(piezas, 0, RoundingMode.HALF_UP).longValueExact();
            String lote = lotes.insertar(c, folio, paqueteId, almacenId, "ENTRADA", id, piezas, costoUnitario, quien.id());
            caducidades.heredar(c, lote, id, null, quien.id());
            caducidades.exigirHeredada(c, lote, paqueteId, paquete.nombre());
            inventario.registrar(c, paqueteId, almacenId, lote, "TRANSFORMACION_ENTRADA", piezas, id, quien.id(),
                    "Armado " + folio);
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO paquetes_armados (id, folio, paquete_id, cantidad, costo_centavos, lote_id, usuario_id, fecha)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, id);
                ps.setString(2, folio);
                ps.setString(3, paqueteId);
                ps.setInt(4, cuantos);
                ps.setLong(5, costo);
                ps.setString(6, lote);
                ps.setString(7, quien.id());
                ps.setString(8, Tiempo.ahora());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.TRANSFORMACION, quien, dispositivoId, "paquetes_armados", id,
                    "Se armaron " + EnPalabras.plural(cuantos, "paquete", "paquetes") + " de " + paquete.nombre()
                            + " (costo " + Dinero.formatear(costo) + ", " + Dinero.formatear(costoUnitario) + " c/u)", folio);
        });
    }

    /** Lo último que se armó de un paquete. */
    public record Armado(String id, String folio, int cuantos, java.time.Instant fecha, String loteId) {
    }

    public Optional<Armado> ultimoArmado(Usuario quien, String paqueteId) {
        Permisos.exigirAdministrador(quien, "ver los paquetes");
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT id, folio, cantidad, fecha, lote_id FROM paquetes_armados k"
                    + " WHERE paquete_id = ? AND NOT " + com.cremerias.puntoventa.service.DeshacerConversion.DESHECHA
                    .formatted("k.lote_id") + " ORDER BY fecha DESC, rowid DESC LIMIT 1")) {
                ps.setString(1, paqueteId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(new Armado(rs.getString(1), rs.getString(2), rs.getInt(3),
                            Tiempo.leer(rs.getString(4)), rs.getString(5))) : Optional.<Armado>empty();
                }
            }
        });
    }

    /** Desarma lo que se armó por error: cada cosa vuelve a su entrada del almacén. Devuelve el folio. */
    public String desarmar(Usuario quien, Paquete paquete, Armado x) {
        Permisos.exigirAdministrador(quien, "desarmar paquetes");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            com.cremerias.puntoventa.service.DeshacerConversion.aplicar(c, inventario, x.id(), x.loteId(), paquete.nombre(),
                    "Se desarmó " + x.folio(), quien);
            return bitacora.registrar(c, AccionBitacora.TRANSFORMACION, quien, dispositivoId, "paquetes_armados", x.id(),
                    "Se desarmaron " + EnPalabras.plural(x.cuantos(), "paquete", "paquetes") + " de " + paquete.nombre() + " ("
                            + x.folio() + "): lo que llevaban volvió al almacén");
        });
    }

    /** Nombre y unidad. */
    private static String[] producto(Connection c, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT nombre, unidad FROM productos WHERE id = ? AND eliminado_en IS NULL")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("Uno de los productos ya no existe.");
                }
                return new String[] {rs.getString(1), rs.getString(2)};
            }
        }
    }

    private static boolean existe(Connection c, String sql, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}
