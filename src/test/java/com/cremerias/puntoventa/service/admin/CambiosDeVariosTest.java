package com.cremerias.puntoventa.service.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.ResultadoLogin;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.AuthService;
import com.cremerias.puntoventa.service.DatosDemo;
import com.cremerias.puntoventa.service.DatosIniciales;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** «Marcar varios»: la categoría y la marca se ponen a varios de un jalón y «Deshacer» regresa todo. */
class CambiosDeVariosTest {

    @TempDir
    Path carpeta;

    private Database db;
    private ProductoAdminService productos;
    private Usuario admin;

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("varios.db"));
        new Migraciones(db).aplicar();
        PasswordHasher hasher = new PasswordHasher(4);
        String matriz = new DatosIniciales(db, hasher).sembrarSiVacia();
        new DatosDemo(db).cargarSiVacio(matriz);
        String dispositivo = db.con(c -> new DispositivoRepository().obtenerOCrear(c, matriz));
        AuthService auth = new AuthService(db, hasher, Clock.systemUTC(), dispositivo);
        productos = new ProductoAdminService(db, Clock.systemUTC(), dispositivo);
        admin = ((ResultadoLogin.Exitoso) auth.iniciarSesion("admin", "admin123".toCharArray(),
                ModoConexion.OFFLINE)).sesion().usuario();
    }

    private ProductoCatalogo buscar(String id) {
        return productos.listar().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void laCategoriaSePoneAVariosYDeshacerRegresaLaQueTenianCadaUno() {
        List<ProductoCatalogo> dos = productos.listar().stream()
                .filter(p -> p.categoria() != null).limit(2).toList();
        String antes0 = dos.get(0).categoria();
        String antes1 = dos.get(1).categoria();

        var antes = productos.ponerCategoria(dos, " Ofertas de enero ", admin);
        assertEquals("Ofertas de enero", buscar(dos.get(0).id()).categoria());
        assertEquals("Ofertas de enero", buscar(dos.get(1).id()).categoria());

        productos.regresarCategorias(antes, admin);
        assertEquals(antes0, buscar(dos.get(0).id()).categoria());
        assertEquals(antes1, buscar(dos.get(1).id()).categoria());
    }

    @Test
    void laMarcaSePoneAVariosYVaciaSeQuita() {
        List<ProductoCatalogo> tres = productos.listar().stream().limit(3).toList();
        var antes = productos.ponerMarca(tres, "Lala", admin);
        tres.forEach(p -> assertEquals("Lala", buscar(p.id()).marca()));

        var quitada = productos.ponerMarca(tres.stream().map(p -> buscar(p.id())).toList(), "  ", admin);
        tres.forEach(p -> assertNull(buscar(p.id()).marca()));

        assertEquals(0, productos.regresarMarcas(quitada, admin));
        assertEquals(0, productos.regresarMarcas(antes, admin));
        for (ProductoCatalogo p : tres) {
            assertEquals(p.marca(), buscar(p.id()).marca());
        }
    }

    @Test
    void deshacerNoPisaLoQueOtraPersonaCambioDespues() {
        List<ProductoCatalogo> dos = productos.listar().stream()
                .filter(p -> p.categoria() != null).limit(2).toList();
        var categorias = productos.ponerCategoria(dos, "Ofertas de enero", admin);
        var marcas = productos.ponerMarca(dos, "Lala", admin);
        productos.ponerCategoria(dos.subList(0, 1), "Otra", admin);
        productos.ponerMarca(dos.subList(0, 1), null, admin);

        assertEquals(1, productos.regresarCategorias(categorias, admin));
        assertEquals(1, productos.regresarMarcas(marcas, admin));
        assertEquals("Otra", buscar(dos.get(0).id()).categoria());
        assertNull(buscar(dos.get(0).id()).marca());
        assertEquals(dos.get(1).categoria(), buscar(dos.get(1).id()).categoria());
        assertEquals(dos.get(1).marca(), buscar(dos.get(1).id()).marca());
    }

    @Test
    void sinCategoriaNoSeAplica() {
        assertThrows(IllegalArgumentException.class,
                () -> productos.ponerCategoria(productos.listar().stream().limit(1).toList(), " ", admin));
    }

    @Test
    void losProductosDeSiempreTambienSeDeshabilitanDeUnJalon() {
        List<ProductoCatalogo> regulares = productos.listar().stream()
                .filter(p -> p.disponibilidad() == Disponibilidad.REGULAR).limit(2).toList();
        assertEquals(2, productos.cambiarActivo(regulares, false, admin).size());
        regulares.forEach(p -> assertTrue(!buscar(p.id()).activo()));
    }
}
