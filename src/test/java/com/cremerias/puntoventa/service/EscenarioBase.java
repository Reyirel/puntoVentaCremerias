package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.admin.Administracion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;

/**
 * Base aislada para las pruebas de los módulos nuevos: base SQLite temporal con el catálogo de
 * ejemplo (almacén central y sucursal MATRIZ), los tres usuarios de ejemplo y los servicios.
 */
abstract class EscenarioBase {

    @TempDir
    Path carpeta;

    Database db;
    String dispositivo;
    AuthService auth;
    Administracion admin;
    CatalogoService catalogo;
    CajaService caja;
    VentaService ventas;
    Sucursal matriz;
    Sucursal almacen;
    Usuario administrador;
    Sesion cajero;
    Usuario supervisor;

    private static byte[] base;
    private static java.time.LocalDate deCuando;

    /** Armar la base (migraciones y ejemplo) es lo que más tarda: se arma una vez y cada prueba usa su propia copia. */
    private static synchronized Path copiaDeLaBase(Path destino, PasswordHasher hasher) {
        try {
            if (base == null || !java.time.LocalDate.now().equals(deCuando)) {
                Path original = java.nio.file.Files.createTempDirectory("base").resolve("original.db");
                Database armada = new Database(original);
                new Migraciones(armada).aplicar();
                new DatosDemo(armada).cargarSiVacio(new DatosIniciales(armada, hasher).sembrarSiVacia());
                // Copia completa aunque queden escrituras en el archivo aparte de SQLite.
                Path entera = original.resolveSibling("entera.db");
                armada.con(c -> c.createStatement().execute("VACUUM INTO '" + entera.toString().replace("'", "''") + "'"));
                base = java.nio.file.Files.readAllBytes(entera);
                deCuando = java.time.LocalDate.now();
                java.nio.file.Files.deleteIfExists(entera);
            }
            return java.nio.file.Files.write(destino, base);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @BeforeEach
    void prepararEscenario() {
        PasswordHasher hasher = new PasswordHasher(4);
        db = new Database(copiaDeLaBase(carpeta.resolve("escenario.db"), hasher));
        String matrizId = db.con(c -> {
            ResultSet rs = c.createStatement().executeQuery("SELECT id FROM sucursales WHERE codigo = 'MATRIZ'");
            rs.next();
            return rs.getString(1);
        });
        dispositivo = db.con(c -> new DispositivoRepository().obtenerOCrear(c, matrizId));
        auth = new AuthService(db, hasher, Clock.systemDefaultZone(), dispositivo);
        admin = new Administracion(db, hasher, Clock.systemDefaultZone(), dispositivo);
        catalogo = new CatalogoService(db, matrizId);
        catalogo.recargar();
        caja = new CajaService(db, dispositivo);
        ventas = new VentaService(db, dispositivo);
        matriz = admin.sucursales().listar().stream().filter(s -> s.id().equals(matrizId)).findFirst().orElseThrow();
        almacen = admin.sucursales().almacen().orElseThrow();
        administrador = entrar("admin", "admin123").usuario();
        cajero = entrar("cajero", "cajero123");
        supervisor = ((ResultadoAutorizacion.Autorizado) auth.autorizar("supervisor", "super123".toCharArray(),
                EnumSet.of(Rol.SUPERVISOR, Rol.ADMINISTRADOR), "prueba")).autorizador();
    }

    Sesion entrar(String usuario, String clave) {
        return ((ResultadoLogin.Exitoso) auth.iniciarSesion(usuario, clave.toCharArray(), ModoConexion.OFFLINE)).sesion();
    }

    ProductoCatalogo catalogoAdmin(String nombre) {
        return admin.productos().listar().stream().filter(p -> p.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    /** Artículo de la caja por su nombre exacto («Leche entera 1 L · Caja 12 pzas»). */
    Producto articulo(String nombre) {
        catalogo.recargar();
        return catalogo.buscar(nombre, 20).stream().filter(p -> p.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    Ticket vender(Turno turno, Producto producto, String cantidad) {
        return vender(turno, List.of(new VentaService.Renglon(producto, new BigDecimal(cantidad))));
    }

    Ticket vender(Turno turno, List<VentaService.Renglon> renglones) {
        return ventas.registrar(renglones, List.of(new Pago(MetodoPago.EFECTIVO, 10_000_000, null)), cajero, turno);
    }

    BigDecimal existencia(String productoId, String sucursalId) {
        return db.con(c -> new com.cremerias.puntoventa.repository.LoteRepository().existencia(c, productoId, sucursalId));
    }

    /** Las versiones anteriores dejaban borrar una comisión ya pagada: lo que quedó así tiene que seguir cuadrando. */
    void borradaPorUnaVersionAnterior(String reglaId) {
        String ahora = com.cremerias.puntoventa.util.Tiempo.ahora();
        db.con(c -> c.createStatement().executeUpdate("UPDATE reglas_comision SET eliminado_en = CASE WHEN activo = 0 THEN "
                + "actualizado_en ELSE '" + ahora + "' END, activo = 0, actualizado_en = '" + ahora + "' WHERE id = '" + reglaId + "'"));
    }

    String consultar(String sql) {
        return db.con(c -> {
            ResultSet rs = c.createStatement().executeQuery(sql);
            return rs.next() ? rs.getString(1) : null;
        });
    }

    long numero(String sql) {
        return db.con(c -> {
            ResultSet rs = c.createStatement().executeQuery(sql);
            rs.next();
            return rs.getLong(1);
        });
    }

    static void mismo(String esperado, BigDecimal real) {
        org.junit.jupiter.api.Assertions.assertEquals(0, new BigDecimal(esperado).compareTo(real),
                () -> "Se esperaba " + esperado + " y quedó " + real);
    }
}
