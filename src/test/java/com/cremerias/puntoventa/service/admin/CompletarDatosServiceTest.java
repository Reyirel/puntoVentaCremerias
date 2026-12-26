package com.cremerias.puntoventa.service.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.service.ResultadoLogin;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.AuthService;
import com.cremerias.puntoventa.service.DatosDemo;
import com.cremerias.puntoventa.service.DatosIniciales;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Lo que les falta a los productos se cuenta, se completa uno a uno y no se repite un código. */
class CompletarDatosServiceTest {

    @TempDir
    Path carpeta;

    private Database db;
    private CompletarDatosService completar;
    private Usuario admin;

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("completar.db"));
        new Migraciones(db).aplicar();
        PasswordHasher hasher = new PasswordHasher(4);
        String matriz = new DatosIniciales(db, hasher).sembrarSiVacia();
        new DatosDemo(db).cargarSiVacio(matriz);
        String dispositivo = db.con(c -> new DispositivoRepository().obtenerOCrear(c, matriz));
        AuthService auth = new AuthService(db, hasher, Clock.systemUTC(), dispositivo);
        completar = new CompletarDatosService(db, dispositivo);
        admin = ((ResultadoLogin.Exitoso) auth.iniciarSesion("admin", "admin123".toCharArray(),
                ModoConexion.OFFLINE)).sesion().usuario();
    }

    private void quitarCodigosDe(String productoId) {
        db.con(c -> {
            c.createStatement().executeUpdate("UPDATE productos SET codigo_barras = NULL WHERE id = '" + productoId + "'");
            return c.createStatement().executeUpdate(
                    "UPDATE presentaciones SET codigo_barras = NULL WHERE producto_id = '" + productoId + "'");
        });
    }

    private String productoPorPieza(int n) {
        return db.con(c -> {
            var rs = c.createStatement().executeQuery("SELECT id FROM productos WHERE unidad = 'PZA' AND activo = 1"
                    + " AND eliminado_en IS NULL ORDER BY nombre LIMIT 1 OFFSET " + n);
            return rs.next() ? rs.getString(1) : null;
        });
    }

    @Test
    void unProductoSinCodigoSeCuentaYAlEscanearloDejaDeContarse() {
        int antes = completar.contarSinCodigo();
        String id = productoPorPieza(0);
        quitarCodigosDe(id);
        assertEquals(antes + 1, completar.contarSinCodigo());

        var pendiente = completar.sinCodigo().stream().filter(p -> p.productoId().equals(id)).findFirst().orElseThrow();
        completar.ponerCodigo(pendiente, " 7501234567890 ", admin);
        assertEquals(antes, completar.contarSinCodigo());
        assertEquals("7501234567890", db.con(c -> {
            var rs = c.createStatement().executeQuery(
                    "SELECT codigo_barras FROM presentaciones WHERE id = '" + pendiente.presentacionId() + "'");
            return rs.next() ? rs.getString(1) : null;
        }));
    }

    @Test
    void unCodigoQueYaTieneOtroProductoNoSeGuarda() {
        String usado = db.con(c -> {
            var rs = c.createStatement().executeQuery(
                    "SELECT codigo_barras FROM presentaciones WHERE codigo_barras IS NOT NULL LIMIT 1");
            return rs.next() ? rs.getString(1) : null;
        });
        String id = productoPorPieza(1);
        quitarCodigosDe(id);
        var pendiente = completar.sinCodigo().stream().filter(p -> p.productoId().equals(id)).findFirst().orElseThrow();
        var error = assertThrows(IllegalArgumentException.class, () -> completar.ponerCodigo(pendiente, usado, admin));
        assertTrue(error.getMessage().startsWith("Ese código ya lo tiene"), error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> completar.ponerCodigo(pendiente, "  ", admin));
    }

    @Test
    void unProductoSinCategoriaSeLaPoneAunqueLaCategoriaSeaNueva() {
        String id = productoPorPieza(0);
        db.con(c -> c.createStatement().executeUpdate("UPDATE productos SET categoria_id = NULL WHERE id = '" + id + "'"));
        var pendiente = completar.sinCategoria().stream().filter(p -> p.productoId().equals(id)).findFirst().orElseThrow();
        int antes = completar.contarSinCategoria();
        completar.ponerCategoria(pendiente, "Botanas", admin);
        assertEquals(antes - 1, completar.contarSinCategoria());
    }
}
