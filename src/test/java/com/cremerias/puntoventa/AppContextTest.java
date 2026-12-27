package com.cremerias.puntoventa;

import com.cremerias.puntoventa.config.AppPaths;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.repository.ConfigLocalRepository;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.DatosDemo;
import com.cremerias.puntoventa.service.DatosIniciales;
import com.cremerias.puntoventa.service.ResultadoLogin;
import com.cremerias.puntoventa.sync.ConfigNube;
import com.cremerias.puntoventa.sync.EstadoNube;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cómo arranca una caja según su conexión con la nube (sin red: Supabase no se alcanza). */
class AppContextTest {

    private static final String HOME = "cremerias.home";

    @TempDir
    Path carpeta;

    private String homeAnterior;

    @BeforeEach
    void usarCarpetaTemporal() {
        homeAnterior = System.getProperty(HOME);
        System.setProperty(HOME, carpeta.toString());
    }

    @AfterEach
    void restaurar() {
        cerrarArchivoDeLog();
        if (homeAnterior == null) {
            System.clearProperty(HOME);
        } else {
            System.setProperty(HOME, homeAnterior);
        }
    }

    /**
     * El log se escribe dentro de la carpeta de la caja ({@code cremerias.home}), que aquí es la
     * temporal de la prueba. En Windows un archivo abierto no se puede borrar, así que se cierra antes
     * de que JUnit limpie la carpeta. Por reflexión: el módulo de la app no depende de logback.
     */
    private static void cerrarArchivoDeLog() {
        Object fabrica = org.slf4j.LoggerFactory.getILoggerFactory();
        try {
            fabrica.getClass().getMethod("reset").invoke(fabrica);
        } catch (ReflectiveOperationException e) {
            // Otra implementación de SLF4J: no hay archivo que cerrar.
        }
    }

    @Test
    void unaComputadoraNuevaNoCreaLosUsuariosDeEjemplo() {
        try (AppContext contexto = AppContext.iniciar()) {
            assertTrue(contexto.porConectarALaNube());
            assertEquals(0, contar(contexto.database(), "SELECT COUNT(*) FROM usuarios"));
            assertEquals(0, contar(contexto.database(), "SELECT COUNT(*) FROM productos"));
        }
    }

    @Test
    void laCajaDePruebaArrancaLimpiaConSoloElAdministradorYSinNube() throws Exception {
        // Aunque tenga la conexión guardada, la caja de prueba no la usa.
        cuentaHechaAMano().guardar(AppPaths.configNube());
        System.setProperty("cremerias.soloLocal", "true");
        try (AppContext contexto = AppContext.iniciar()) {
            assertFalse(contexto.porConectarALaNube());
            assertEquals(EstadoNube.SOLO_LOCAL, contexto.sincronizador().estadoProperty().get());
            assertEquals(1, contar(contexto.database(), "SELECT COUNT(*) FROM usuarios"));
            assertEquals(0, contar(contexto.database(), "SELECT COUNT(*) FROM productos"));
            assertEquals(0, contar(contexto.database(), "SELECT COUNT(*) FROM sucursales WHERE es_almacen = 0"));
            assertTrue(contexto.auth().iniciarSesion("admin", "admin123".toCharArray(), ModoConexion.OFFLINE)
                    instanceof ResultadoLogin.Exitoso);
        } finally {
            System.clearProperty("cremerias.soloLocal");
        }
    }

    @Test
    void unaCajaConCuentaHechaAManoQueNuncaRecibioNadaSeVuelveAConectar() throws Exception {
        // Como la computadora que se conectó con una cuenta creada en el panel: no veía la nube,
        // creó los datos de ejemplo y su registro falla porque su sucursal no existe en la nube.
        Database database = baseConDatosDeEjemplo();
        cuentaHechaAMano().guardar(AppPaths.configNube());
        int encolados = contar(database, "SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL");

        try (AppContext contexto = AppContext.iniciar()) {
            // No sincroniza con esa cuenta: se conecta cuando entre un administrador de la nube.
            assertTrue(contexto.porConectarALaNube());
            assertEquals(EstadoNube.SOLO_LOCAL, contexto.sincronizador().estadoProperty().get());
            // No se tocó nada todavía: los datos se cambian por los de la nube al conectarse.
            assertEquals(encolados, contar(contexto.database(), "SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL"));
        }
    }

    @Test
    void unaCajaQueYaRecibioDatosDeLaNubeSigueConectada() throws Exception {
        Database database = baseConDatosDeEjemplo();
        database.enTransaccion(c -> {
            new ConfigLocalRepository().guardar(c, "nube.bajada.usuarios", "2026-10-07T05:00:00+00:00|x");
            return null;
        });
        cuentaHechaAMano().guardar(AppPaths.configNube());

        try (AppContext contexto = AppContext.iniciar()) {
            assertFalse(contexto.porConectarALaNube());
            assertEquals(EstadoNube.SIN_CONEXION, contexto.sincronizador().estadoProperty().get());
        }
    }

    /**
     * La nube se rehízo y no conoce esta computadora: un cajero no la conecta (se mezclarían datos viejos con los
     * de la empresa) y a un administrador se le pregunta, también al segundo intento, cuando la nube ya la conoce.
     */
    @Test
    void siLaNubeNoConoceLaCajaSoloUnAdministradorDecideQueHacerConLosDatosDeAntes() throws Exception {
        Database database = baseConDatosDeEjemplo();
        database.enTransaccion(c -> {
            new ConfigLocalRepository().guardar(c, "nube.bajada.usuarios", "2026-10-07T05:00:00+00:00|x");
            return null;
        });
        cuentaHechaAMano().guardar(AppPaths.configNube());
        String conexionAntes = java.nio.file.Files.readString(AppPaths.configNube());
        int productos = contar(database, "SELECT COUNT(*) FROM productos");

        try (var servidor = new java.net.ServerSocket(0, 20, java.net.InetAddress.getLoopbackAddress());
             AppContext contexto = AppContext.iniciar()) {
            var vueltas = new java.util.concurrent.atomic.AtomicInteger();
            Thread.ofVirtual().start(() -> responder(servidor, vueltas));
            var proyecto = new com.cremerias.puntoventa.sync.ProyectoNube(
                    java.net.URI.create("http://127.0.0.1:" + servidor.getLocalPort()), "sb_publishable_x");

            var cajero = org.junit.jupiter.api.Assertions.assertThrows(com.cremerias.puntoventa.sync.DatosPorDecidir.class,
                    () -> contexto.conectar(proyecto, "cajera", "x".toCharArray(), false));
            assertFalse(cajero.administrador());
            var jefe = org.junit.jupiter.api.Assertions.assertThrows(com.cremerias.puntoventa.sync.DatosPorDecidir.class,
                    () -> contexto.conectar(proyecto, "Jefa", "x".toCharArray(), null));
            assertTrue(jefe.administrador());
            assertTrue(jefe.loQueHay().startsWith(productos + " producto"), jefe.loQueHay());
            assertEquals(2, vueltas.get());
            // No cambió nada: ni la conexión guardada ni los datos.
            assertEquals(conexionAntes, java.nio.file.Files.readString(AppPaths.configNube()));
            assertEquals(productos, contar(contexto.database(), "SELECT COUNT(*) FROM productos"));
        }
    }

    /** Una nube mínima: conecta la caja (nueva la primera vez), le da sesión y dice quién es administrador. */
    private static void responder(java.net.ServerSocket servidor, java.util.concurrent.atomic.AtomicInteger vueltas) {
        while (!servidor.isClosed()) {
            try (var s = servidor.accept()) {
                var in = new java.io.BufferedInputStream(s.getInputStream());
                StringBuilder cabeza = new StringBuilder();
                while (cabeza.indexOf("\r\n\r\n") < 0) {
                    cabeza.append((char) in.read());
                }
                var largo = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(cabeza);
                if (largo.find()) {
                    in.readNBytes(Integer.parseInt(largo.group(1)));
                }
                String cuerpo = cabeza.indexOf("vincular-caja") > 0
                        ? "{\"correo\":\"c@x\",\"contrasena\":\"y\",\"ya_registrada\":" + (vueltas.getAndIncrement() > 0) + "}"
                        : cabeza.indexOf("/auth/v1/token") > 0 ? "{\"access_token\":\"t\",\"expires_in\":3600}"
                        : "[{\"usuario\":\"jefa\",\"rol\":\"ADMINISTRADOR\",\"activo\":true,\"eliminado_en\":null}]";
                s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n"
                        + "Content-Length: " + cuerpo.length() + "\r\n\r\n" + cuerpo).getBytes());
            } catch (java.io.IOException e) {
                return;
            }
        }
    }

    private static Database baseConDatosDeEjemplo() {
        AppPaths.crearDirectorios();
        Database database = new Database(AppPaths.baseDeDatos());
        new Migraciones(database).aplicar();
        String sucursal = new DatosIniciales(database, new PasswordHasher(4)).sembrarSiVacia();
        new DatosDemo(database).cargarSiVacio(sucursal);
        database.enTransaccion(c -> new DispositivoRepository().obtenerOCrear(c, sucursal));
        return database;
    }

    private static ConfigNube cuentaHechaAMano() {
        return new ConfigNube(URI.create("http://127.0.0.1:1"), "sb_publishable_abc",
                "caja-dev@cremerias.local", "secreta");
    }

    private static int contar(Database database, String sql) {
        return database.con(c -> {
            try (var st = c.createStatement(); var rs = st.executeQuery(sql)) {
                return rs.getInt(1);
            }
        });
    }
}
