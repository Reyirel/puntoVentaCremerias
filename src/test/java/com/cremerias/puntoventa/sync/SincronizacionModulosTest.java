package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.Escala;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.AuthService;
import com.cremerias.puntoventa.service.CajaService;
import com.cremerias.puntoventa.service.CatalogoService;
import com.cremerias.puntoventa.service.DatosDemo;
import com.cremerias.puntoventa.service.DatosIniciales;
import com.cremerias.puntoventa.service.DevolucionService;
import com.cremerias.puntoventa.service.ReconciliacionService;
import com.cremerias.puntoventa.service.ResultadoAutorizacion;
import com.cremerias.puntoventa.service.ResultadoLogin;
import com.cremerias.puntoventa.service.VentaService;
import com.cremerias.puntoventa.service.admin.Administracion;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Escenarios sin conexión con dos cajas de la misma sucursal y una nube en memoria que se porta como
 * Supabase: guarda por llave, las tablas de movimientos son solo alta (reenviar no duplica) y baja lo
 * que cambió después del cursor de cada caja.
 */
class SincronizacionModulosTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path carpeta;

    private Path plantilla;
    private String sucursalId;
    private NubeMemoria nube;

    /** Una caja con su base local y sus servicios. */
    private final class Caja {
        final Database db;
        final String dispositivo;
        final CatalogoService catalogo;
        final CajaService caja;
        final VentaService ventas;
        final Administracion admin;
        final Sesion cajero;
        final Usuario supervisor;
        final Usuario administrador;
        Turno turno;

        Caja(String nombre) throws IOException {
            Path archivo = carpeta.resolve(nombre + ".db");
            Files.copy(plantilla, archivo);
            db = new Database(archivo);
            dispositivo = db.con(c -> new DispositivoRepository().obtenerOCrear(c, sucursalId));
            PasswordHasher hasher = new PasswordHasher(4);
            AuthService auth = new AuthService(db, hasher, Clock.systemDefaultZone(), dispositivo);
            catalogo = new CatalogoService(db, sucursalId);
            caja = new CajaService(db, dispositivo);
            ventas = new VentaService(db, dispositivo);
            admin = new Administracion(db, hasher, Clock.systemDefaultZone(), dispositivo);
            cajero = ((ResultadoLogin.Exitoso) auth.iniciarSesion("cajero", "cajero123".toCharArray(),
                    ModoConexion.OFFLINE)).sesion();
            administrador = ((ResultadoLogin.Exitoso) auth.iniciarSesion("admin", "admin123".toCharArray(),
                    ModoConexion.OFFLINE)).sesion().usuario();
            supervisor = ((ResultadoAutorizacion.Autorizado) auth.autorizar("supervisor", "super123".toCharArray(),
                    EnumSet.of(Rol.SUPERVISOR, Rol.ADMINISTRADOR), "prueba")).autorizador();
            turno = caja.abrir(cajero, 0);
        }

        Producto articulo(String nombre) {
            catalogo.recargar();
            return catalogo.buscar(nombre, 20).stream().filter(p -> p.nombre().equals(nombre)).findFirst().orElseThrow();
        }

        Ticket vender(String nombre, String cantidad) {
            return ventas.registrar(List.of(new VentaService.Renglon(articulo(nombre), new BigDecimal(cantidad))),
                    List.of(new Pago(MetodoPago.EFECTIVO, 10_000_000, null)), cajero, turno);
        }

        void sincronizar() throws Exception {
            new Subida(db).subir(nube);
            new Bajada(db).bajar(nube);
        }

        void ejecutar(String sql) {
            db.con(c -> c.createStatement().executeUpdate(sql));
        }

        long contar(String sql) {
            return db.con(c -> {
                ResultSet rs = c.createStatement().executeQuery(sql);
                rs.next();
                return rs.getLong(1);
            });
        }

        BigDecimal existencia(String producto) {
            String productoId = admin.productos().listar().stream().filter(p -> p.nombre().equals(producto))
                    .findFirst().orElseThrow().id();
            return db.con(c -> new com.cremerias.puntoventa.repository.LoteRepository().existencia(c, productoId, sucursalId));
        }
    }

    @BeforeEach
    void plantilla() {
        plantilla = carpeta.resolve("plantilla.db");
        Database db = new Database(plantilla);
        new Migraciones(db).aplicar();
        sucursalId = new DatosIniciales(db, new PasswordHasher(4)).sembrarSiVacia();
        new DatosDemo(db).cargarSiVacio(sucursalId);
        // Lo que ya existe se da por sincronizado (las dos cajas parten del mismo catálogo).
        db.con(c -> {
            c.createStatement().executeUpdate("UPDATE sync_outbox SET enviado_en = '2026-01-01T00:00:00.000Z'");
            c.createStatement().execute("PRAGMA wal_checkpoint(TRUNCATE)");
            return null;
        });
        nube = new NubeMemoria();
    }

    @Test
    void dosCajasSinConexionVendenLoMismoYAlSincronizarSeVeElNegativoParaReconciliar() throws Exception {
        Caja a = new Caja("a");
        Caja b = new Caja("b");
        // Hay 40 refrescos; cada caja, sin conexión, vende 30.
        a.vender("Refresco de cola 600 ml", "30");
        b.vender("Refresco de cola 600 ml", "30");

        a.sincronizar();
        b.sincronizar();
        a.sincronizar();

        for (Caja caja : List.of(a, b)) {
            assertEquals(2, caja.contar("SELECT COUNT(*) FROM ventas"));
            assertEquals(0, new BigDecimal("-20").compareTo(caja.existencia("Refresco de cola 600 ml")));
        }
        assertEquals(2, nube.filas("ventas"));
        // La reconciliación lo muestra al administrador; no se corrige sola.
        var negativos = new ReconciliacionService(a.db, a.dispositivo).negativos(a.administrador);
        assertEquals(1, negativos.size());
        assertEquals("Refresco de cola 600 ml", negativos.getFirst().producto());
        assertTrue(!negativos.getFirst().soloLotes());
        assertThrows(IllegalStateException.class, () -> new ReconciliacionService(a.db, a.dispositivo)
                .reacomodarLotes(sucursalId, negativos.getFirst().productoId(), a.administrador));
    }

    @Test
    void siSoloQuedanLotesEnNegativoSeReacomodanSinCambiarElTotal() throws Exception {
        Caja a = new Caja("a");
        Caja b = new Caja("b");
        var leche = a.admin.productos().listar().stream().filter(p -> p.nombre().equals("Leche entera 1 L"))
                .findFirst().orElseThrow();
        Map<String, Long> precios = new HashMap<>();
        leche.presentaciones().forEach(p -> precios.put(p.id(), p.principal() ? 2900L : 33000L));
        Sucursal matriz = a.admin.sucursales().listar().getFirst();
        a.admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO,
                List.of(new SurtidoService.Linea(leche, new BigDecimal("12"), precios)), null, a.administrador, null);
        a.sincronizar();
        b.sincronizar();
        // La entrega ya se recibió: lo que sigue en camino no sirve para acomodar.
        a.ejecutar("UPDATE surtidos SET requiere_recepcion = 0");
        b.ejecutar("UPDATE surtidos SET requiere_recepcion = 0");
        // Las dos cajas, sin conexión, toman del mismo lote viejo (48 piezas): 40 + 10.
        a.vender("Leche entera 1 L", "40");
        b.vender("Leche entera 1 L", "10");
        a.sincronizar();
        b.sincronizar();
        a.sincronizar();

        ReconciliacionService reconciliacion = new ReconciliacionService(a.db, a.dispositivo);
        var negativos = reconciliacion.negativos(a.administrador);
        assertEquals(1, negativos.size());
        assertTrue(negativos.getFirst().soloLotes());
        assertEquals(0, new BigDecimal("10").compareTo(a.existencia("Leche entera 1 L")));

        assertTrue(reconciliacion.reacomodarLotes(sucursalId, leche.id(), a.administrador).startsWith("AJU-"));
        assertTrue(reconciliacion.negativos(a.administrador).isEmpty());
        assertEquals(0, new BigDecimal("10").compareTo(a.existencia("Leche entera 1 L")));
        // El reacomodo también viaja a la otra caja.
        a.sincronizar();
        b.sincronizar();
        assertTrue(new ReconciliacionService(b.db, b.dispositivo).negativos(b.administrador).isEmpty());
    }

    @Test
    void losLotesEnNegativoSeAcomodanSolosSinTocarLoQueVieneEnCaminoNiLoCaducado() throws Exception {
        Caja a = new Caja("a");
        Caja b = new Caja("b");
        String nombre = "Leche entera 1 L";
        var leche = a.admin.productos().listar().stream().filter(p -> p.nombre().equals(nombre)).findFirst().orElseThrow();
        Map<String, Long> precios = new HashMap<>();
        leche.presentaciones().forEach(p -> precios.put(p.id(), p.principal() ? 2900L : 33000L));
        Sucursal matriz = a.admin.sucursales().listar().getFirst();
        a.admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO,
                List.of(new SurtidoService.Linea(leche, new BigDecimal("12"), precios)), null, a.administrador, null);
        a.sincronizar();
        b.sincronizar();
        a.vender(nombre, "40");
        b.vender(nombre, "10");
        a.sincronizar();
        b.sincronizar();
        a.sincronizar();
        ReconciliacionService reconciliacion = new ReconciliacionService(a.db, a.dispositivo);
        String nuevo = a.db.con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT l.id FROM lotes l JOIN surtidos s ON s.id = l.referencia_id"
                    + " WHERE l.origen = 'SURTIDO' AND l.sucursal_id = '" + sucursalId + "' AND l.producto_id = '"
                    + leche.id() + "' ORDER BY l.fecha_ingreso DESC LIMIT 1")) {
                assertTrue(rs.next());
                return rs.getString(1);
            }
        });

        // Si la entrega nueva sigue en camino, no puede tapar el faltante: hay que contar.
        a.ejecutar("UPDATE surtidos SET requiere_recepcion = 1 WHERE id = (SELECT referencia_id FROM lotes WHERE id = '"
                + nuevo + "')");
        var enCamino = reconciliacion.porContar(a.administrador);
        assertEquals(1, enCamino.size());
        assertEquals(0, new BigDecimal("-2").compareTo(enCamino.getFirst().existencia()));
        a.ejecutar("UPDATE surtidos SET requiere_recepcion = 0 WHERE id = (SELECT referencia_id FROM lotes WHERE id = '"
                + nuevo + "')");

        // Si solo alcanza con lo caducado, tampoco se acomoda solo.
        a.ejecutar("INSERT INTO caducidades_lote (id, caduca_el, usuario_id, creado_en, actualizado_en)"
                + " VALUES ('" + nuevo + "', '2020-01-01', '" + a.administrador.id() + "', '2020-01-01', '2020-01-01')");
        assertEquals(1, reconciliacion.porContar(a.administrador).size());
        a.ejecutar("DELETE FROM caducidades_lote WHERE id = '" + nuevo + "'");

        // Con la entrega recibida y vigente, nadie tiene que hacer nada y la existencia no cambia.
        assertTrue(reconciliacion.porContar(a.administrador).isEmpty());
        assertEquals(0, new BigDecimal("10").compareTo(a.existencia(nombre)));
    }

    @Test
    void siSePierdeLaRespuestaDeLaNubeElReintentoNoDuplicaNada() throws Exception {
        Caja a = new Caja("a");
        Caja b = new Caja("b");
        Ticket venta = a.vender("Leche entera 1 L", "2");
        String devolucion = Ids.nuevo();
        new DevolucionService(a.db, a.dispositivo).registrar(devolucion, venta.ventaId(), List.of(
                        new DevolucionService.LineaDevolucion(new DevolucionService(a.db, a.dispositivo).venta(venta.ventaId())
                                .renglones().getFirst().ventaDetalleId(), BigDecimal.ONE,
                                DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "No la quiso", a.turno, a.cajero.usuario(), a.supervisor);
        Sucursal matriz = a.admin.sucursales().listar().getFirst();
        new AjusteService(a.db, a.dispositivo).registrar(Ids.nuevo(), matriz,
                a.admin.productos().listar().stream().filter(p -> p.nombre().equals("Bolillo")).findFirst().orElseThrow(),
                AjusteService.Motivo.DANO, new BigDecimal("-3"), null, null, null, a.administrador);
        long encolados = a.contar("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL");

        // La nube guarda el lote pero la respuesta no llega: la caja no sabe que subió.
        nube.perderRespuesta = true;
        assertThrows(IOException.class, () -> new Subida(a.db).subir(nube));
        assertEquals(encolados, a.contar("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL AND intentos = 0"));

        // Al volver la conexión se reenvía todo: la nube no duplica (mismos ids, tablas solo alta).
        a.sincronizar();
        assertEquals(0, a.contar("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL"));
        assertEquals(1, nube.filas("ventas"));
        assertEquals(1, nube.filas("devoluciones_venta"));
        assertEquals(1, nube.filas("ajustes_inventario"));
        long movimientos = nube.filas("movimientos_inventario");

        // La otra caja recibe una sola vez cada cosa, y volver a sincronizar no cambia nada.
        b.sincronizar();
        b.sincronizar();
        assertEquals(1, b.contar("SELECT COUNT(*) FROM ventas"));
        assertEquals(1, b.contar("SELECT COUNT(*) FROM devoluciones_venta"));
        assertEquals(1, b.contar("SELECT COUNT(*) FROM devolucion_venta_detalle"));
        assertEquals(1, b.contar("SELECT COUNT(*) FROM ajustes_inventario"));
        assertEquals(movimientos, nube.filas("movimientos_inventario"));
        assertEquals(0, a.existencia("Leche entera 1 L").compareTo(b.existencia("Leche entera 1 L")));
        assertEquals(0, a.existencia("Bolillo").compareTo(b.existencia("Bolillo")));
        assertEquals(0, b.contar("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL"));
    }

    @Test
    void elCargoACreditoDeUnSurtidoLlegaUnaVezAunqueSeReintente() throws Exception {
        Caja almacen = new Caja("almacen");
        Caja sucursal = new Caja("sucursal");
        var queso = almacen.admin.productos().listar().stream().filter(p -> p.nombre().equals("Queso Oaxaca"))
                .findFirst().orElseThrow();
        Sucursal matriz = almacen.admin.sucursales().listar().getFirst();
        String surtidoId = almacen.admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(
                new SurtidoService.Linea(queso, new BigDecimal("5"), Map.of(queso.principal().id(), 21000L))), null,
                almacen.administrador, null).resumen().id();
        almacen.sincronizar();
        sucursal.sincronizar();
        // Lo reciben las dos sin saber una de la otra: se debe una sola vez.
        for (var equipo : List.of(almacen, sucursal)) {
            var linea = equipo.admin.recepciones().porRecibir(surtidoId).lineas().getFirst();
            equipo.admin.recepciones().recibir(Ids.nuevo(), surtidoId, List.of(new RecepcionSurtidoService.LineaRecibida(
                    linea.surtidoDetalleId(), linea.enviada())), null, equipo.administrador);
        }

        nube.perderRespuesta = true;
        assertThrows(IOException.class, () -> new Subida(almacen.db).subir(nube));
        almacen.sincronizar();
        almacen.sincronizar();
        sucursal.sincronizar();
        almacen.sincronizar();

        assertEquals(1, nube.filas("movimientos_credito"));
        assertEquals(almacen.admin.credito().saldo(matriz.id()), sucursal.admin.credito().saldo(matriz.id()));
        assertEquals(66500, sucursal.admin.credito().saldo(matriz.id()));
    }

    /** Lo de más llega a la sede y su decisión regresa a la tienda; las fotos suben, pero no bajan a las demás cajas. */
    @Test
    void loQueLlegoDeMasLoDecideLaSedeDesdeOtraCaja() throws Exception {
        Caja almacen = new Caja("almacen");
        Caja sucursal = new Caja("sucursal");
        var queso = almacen.admin.productos().listar().stream().filter(p -> p.nombre().equals("Queso Oaxaca"))
                .findFirst().orElseThrow();
        Sucursal matriz = almacen.admin.sucursales().listar().getFirst();
        String surtidoId = almacen.admin.surtidos().registrarConOrdenes(matriz, SurtidoService.FormaPago.EFECTIVO,
                List.of(new SurtidoService.Linea(queso, new BigDecimal("5"), Map.of(queso.principal().id(), 21000L))), null,
                new com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.Encargados("Rosa", "Toño"),
                almacen.administrador, List.of()).resumen().id();
        almacen.sincronizar(); // la primera vez confirma que la nube ya tiene las tablas nuevas
        almacen.sincronizar();
        sucursal.sincronizar();
        assertEquals("Toño", sucursal.admin.llegadas().encargados(surtidoId).llevo());

        String renglon = sucursal.admin.recepciones().porRecibir(surtidoId).lineas().getFirst().surtidoDetalleId();
        sucursal.admin.recepciones().recibir(Ids.nuevo(), surtidoId, List.of(new RecepcionSurtidoService.LineaRecibida(renglon,
                new BigDecimal("5"))), null, List.of(new com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.DeMas(
                queso.id(), BigDecimal.ONE)), List.of("Zm90bw=="), sucursal.supervisor);
        sucursal.sincronizar();
        almacen.sincronizar();

        assertEquals(1, nube.filas("fotos_surtido"));
        assertEquals(0, almacen.contar("SELECT COUNT(*) FROM fotos_surtido"));
        var x = almacen.admin.llegadas().sobrantes(true, almacen.administrador).getFirst();
        almacen.admin.llegadas().aclarar(x, matriz, queso, com.cremerias.puntoventa.service.admin.LlegadaSurtidoService
                .Decision.SE_QUEDA, null, almacen.administrador);
        almacen.sincronizar();
        sucursal.sincronizar();

        assertEquals(RecepcionSurtidoService.Estado.ACLARADO, sucursal.admin.recepciones().estado(surtidoId));
        assertEquals(0, almacen.existencia("Queso Oaxaca").compareTo(sucursal.existencia("Queso Oaxaca")));
        assertEquals(0, sucursal.contar("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL"));
    }

    /**
     * Surtido pendiente de recepción entre equipos: la bodega surte, la sucursal confirma desde su caja
     * con un faltante, la bodega lo ve al sincronizar (no antes) y su aclaración llega a la sucursal una vez.
     */
    @Test
    void unSurtidoPorRecibirSeConfirmaEnLaSucursalYLaBodegaVeLaDiferencia() throws Exception {
        Caja almacen = new Caja("almacen");
        Caja sucursal = new Caja("sucursal");
        var queso = almacen.admin.productos().listar().stream().filter(p -> p.nombre().equals("Queso Oaxaca"))
                .findFirst().orElseThrow();
        Sucursal matriz = almacen.admin.sucursales().listar().getFirst();
        String surtidoId = almacen.admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(queso, new BigDecimal("5"), Map.of(queso.principal().id(), 21000L))),
                null, almacen.administrador, null).resumen().id();
        almacen.sincronizar();
        sucursal.sincronizar();

        RecepcionSurtidoService enSucursal = sucursal.admin.recepciones();
        assertEquals(1, enSucursal.pendientes(matriz.id(), sucursal.supervisor).size());
        String renglon = enSucursal.porRecibir(surtidoId).lineas().getFirst().surtidoDetalleId();
        enSucursal.recibir(Ids.nuevo(), surtidoId, List.of(new RecepcionSurtidoService.LineaRecibida(renglon,
                new BigDecimal("4.5"))), null, sucursal.supervisor);
        assertEquals(RecepcionSurtidoService.Estado.CON_DIFERENCIA, enSucursal.estado(surtidoId));
        // Sin sincronizar, la bodega todavía lo ve enviado: no hay consistencia inmediata entre equipos.
        assertEquals(RecepcionSurtidoService.Estado.ENVIADO, almacen.admin.recepciones().estado(surtidoId));

        sucursal.sincronizar();
        almacen.sincronizar();
        assertEquals(RecepcionSurtidoService.Estado.CON_DIFERENCIA, almacen.admin.recepciones().estado(surtidoId));
        assertEquals(0, almacen.existencia("Queso Oaxaca").compareTo(sucursal.existencia("Queso Oaxaca")));
        RecepcionSurtidoService.Diferencia dif = almacen.admin.recepciones().diferencias(true, almacen.administrador)
                .getFirst();
        almacen.admin.recepciones().aclarar(Ids.nuevo(), dif, RecepcionSurtidoService.Decision.REINGRESO_ALMACEN, true,
                null, almacen.administrador);

        almacen.sincronizar();
        sucursal.sincronizar();
        sucursal.sincronizar();
        assertEquals(RecepcionSurtidoService.Estado.ACLARADO, enSucursal.estado(surtidoId));
        assertEquals(almacen.admin.credito().saldo(matriz.id()), sucursal.admin.credito().saldo(matriz.id()));
        assertEquals(1, nube.filas("recepciones_surtido"));
        assertEquals(1, nube.filas("recepcion_surtido_detalle"));
        assertEquals(1, nube.filas("aclaraciones_surtido"));
        assertEquals(1, nube.filas("movimientos_credito")); // solo se cobró lo que llegó bien, sin repetir
    }

    /** Devolución sin conexión en una caja de un ticket cobrado en otra: llega una vez y el inventario cuadra. */
    @Test
    void unaDevolucionSinConexionDeUnTicketDeOtraCajaLlegaUnaVez() throws Exception {
        Caja a = new Caja("a");
        Caja b = new Caja("b");
        Producto refresco = a.articulo("Refresco de cola 600 ml");
        Ticket venta = a.ventas.registrar(List.of(new VentaService.Renglon(refresco, new BigDecimal("5"))),
                List.of(new Pago(MetodoPago.TARJETA, 5 * refresco.precioCentavos(), "1234")), a.cajero, a.turno);
        a.sincronizar();
        b.sincronizar();

        // La caja B, ya sin conexión, recibe la devolución de 2 piezas del ticket de A (reembolso a la tarjeta).
        DevolucionService enB = new DevolucionService(b.db, b.dispositivo);
        String renglon = enB.buscarVentas(venta.folio(), sucursalId).getFirst().renglones().getFirst().ventaDetalleId();
        enB.registrar(Ids.nuevo(), venta.ventaId(), List.of(new DevolucionService.LineaDevolucion(renglon,
                        new BigDecimal("2"), DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.TARJETA, "No era el sabor", b.turno, b.cajero.usuario(), b.supervisor);
        assertTrue(a.existencia("Refresco de cola 600 ml").compareTo(b.existencia("Refresco de cola 600 ml")) < 0);

        b.sincronizar();
        b.sincronizar();
        a.sincronizar();
        assertEquals(1, nube.filas("devoluciones_venta"));
        assertEquals(1, a.contar("SELECT COUNT(*) FROM devoluciones_venta"));
        assertEquals(1, a.contar("SELECT COUNT(*) FROM devolucion_venta_detalle"));
        assertEquals(0, a.existencia("Refresco de cola 600 ml").compareTo(b.existencia("Refresco de cola 600 ml")));
        // En A ya cuenta lo devuelto: no se puede devolver otra vez más de lo que queda del ticket.
        assertEquals(new BigDecimal("3"), new DevolucionService(a.db, a.dispositivo).venta(venta.ventaId()).renglones()
                .getFirst().disponible().stripTrailingZeros());
    }

    @Test
    void unaCajaDesconectadaVendeConLasEscalasQueConoceYLuegoTomaLasNuevas() throws Exception {
        Caja admin = new Caja("admin");
        Caja desconectada = new Caja("desconectada");
        String refresco = admin.admin.productos().listar().stream().filter(p -> p.nombre().equals("Refresco de cola 600 ml"))
                .findFirst().orElseThrow().id();
        admin.admin.precios().guardarEscala(new PreciosService.DatosEscala(refresco, null, null, Escala.Nivel.MAYOREO,
                new BigDecimal("6"), Escala.Tipo.DESCUENTO_PCT, BigDecimal.TEN, null, LocalDate.now().minusDays(1), null),
                admin.administrador);
        admin.sincronizar();

        // Sin conexión la otra caja todavía cobra menudeo; ese ticket ya no cambia.
        Ticket antes = desconectada.vender("Refresco de cola 600 ml", "6");
        assertEquals(12000, antes.totalCentavos());
        desconectada.sincronizar();
        Ticket despues = desconectada.vender("Refresco de cola 600 ml", "6");
        assertEquals(10800, despues.totalCentavos());
        assertEquals(12000, desconectada.ventas.ticket(antes.ventaId()).totalCentavos());
    }

    @Test
    void lasCaducidadesYLosPaquetesLleganALaOtraCaja() throws Exception {
        Caja a = new Caja("a");
        Caja b = new Caja("b");
        java.util.function.Function<String, String> id = nombre -> a.admin.productos().listar().stream()
                .filter(p -> p.nombre().equals(nombre)).findFirst().orElseThrow().id();
        String refresco = id.apply("Refresco de cola 600 ml");
        String leche = id.apply("Leche entera 1 L");
        a.admin.clavesSat().guardar(a.administrador, leche, "50131701");
        a.admin.paquetes().guardar(a.administrador, refresco, List.of(
                new com.cremerias.puntoventa.service.admin.PaqueteService.Parte(leche, BigDecimal.ONE)));
        String lote = a.admin.caducidades().listar(a.administrador).getFirst().loteId();
        LocalDate fecha = LocalDate.now().plusDays(3);
        a.admin.caducidades().poner(a.administrador, lote, fecha);
        a.sincronizar(); // la primera vez averigua si la nube ya tiene las tablas nuevas; a la segunda las sube
        a.sincronizar();
        b.sincronizar();
        assertEquals("50131701", b.admin.clavesSat().de(leche).orElseThrow());
        assertEquals(1, b.admin.paquetes().listar(b.administrador).size());
        assertEquals(fecha, b.admin.caducidades().listar(b.administrador).getFirst().caduca());

        // Quitar también llega.
        b.admin.caducidades().poner(b.administrador, lote, null);
        b.admin.paquetes().quitar(b.administrador, refresco);
        b.sincronizar();
        a.sincronizar();
        assertEquals(0, a.admin.paquetes().listar(a.administrador).size());
        assertTrue(a.admin.caducidades().listar(a.administrador).stream().allMatch(e -> e.caduca() == null));
    }

    /** Lo que vende un chofer se captura en su teléfono y solo está en la nube: aquí baja y cuenta en los reportes. */
    @Test
    void loQueVendenLosChoferesCuentaEnLaGanancia() throws Exception {
        Caja a = new Caja("sede");
        String producto = a.admin.productos().listar().getFirst().id();
        String ruta = java.util.UUID.randomUUID().toString();
        String lote = java.util.UUID.randomUUID().toString();
        String venta = java.util.UUID.randomUUID().toString();
        String ahora = com.cremerias.puntoventa.util.Tiempo.ahora();
        a.db.con(c -> {
            var s = c.createStatement();
            s.executeUpdate("INSERT INTO sucursales (id, codigo, nombre, activo, es_almacen, tipo, creado_en, actualizado_en)"
                    + " VALUES ('" + ruta + "', 'R1', 'Ruta Uno', 1, 0, 'RUTA', '" + ahora + "', '" + ahora + "')");
            s.executeUpdate("INSERT INTO lotes (id, producto_id, sucursal_id, origen, cantidad_inicial, costo_unitario_centavos,"
                    + " fecha_ingreso, creado_en) VALUES ('" + lote + "', '" + producto + "', '" + ruta + "', 'SURTIDO', 2, 1000, '"
                    + ahora + "', '" + ahora + "')");
            // Vendió 3 y su carga decía 2: lo que sobra viene sin lote.
            for (String[] m : new String[][]{{"'" + lote + "'", "-2"}, {"NULL", "-1"}}) {
                s.executeUpdate("INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, lote_id, tipo, cantidad,"
                        + " referencia_id, fecha) VALUES ('" + java.util.UUID.randomUUID() + "', '" + producto + "', '" + ruta
                        + "', " + m[0] + ", 'VENTA', " + m[1] + ", '" + venta + "', '" + ahora + "')");
            }
            return null;
        });
        assertTrue(a.admin.sucursales().queVenden(true).stream().noneMatch(s -> s.id().equals(ruta)), "todavía no vende");
        enLaNube("ruta_ventas", "{\"id\":\"" + venta + "\",\"folio\":\"R-1\",\"jornada_id\":\"x\",\"sucursal_id\":\"" + ruta
                + "\",\"fecha\":\"" + ahora + "\",\"total_centavos\":5000,\"estado\":\"COMPLETADA\"}");
        enLaNube("ruta_venta_detalle", "{\"id\":\"" + java.util.UUID.randomUUID() + "\",\"venta_id\":\"" + venta
                + "\",\"producto_id\":\"" + producto + "\",\"cantidad\":3,\"cantidad_base\":3,\"importe_centavos\":5000}");
        a.sincronizar();

        var r = a.admin.reportes().quienGana(a.administrador, java.time.YearMonth.now()).stream()
                .filter(x -> x.sucursal().id().equals(ruta)).findFirst().orElseThrow();
        assertEquals(5000, r.venta());
        assertEquals(2000, r.ganancia());
        var antes = a.admin.reportes().comparar(a.administrador, java.time.YearMonth.now(),
                com.cremerias.puntoventa.service.admin.ReportesService.Contra.MES_PASADO, java.time.LocalDateTime.now().plusMinutes(1))
                .stream().filter(x -> x.sucursal().id().equals(ruta)).findFirst().orElseThrow();
        assertEquals(5000, antes.ahora());
        assertTrue(antes.gramosAhora().signum() >= 0);
        assertTrue(a.admin.reportes().cierreDelMes(a.administrador, java.time.LocalDate.now()).stream()
                .anyMatch(x -> x.sucursal().id().equals(ruta)));
        assertTrue(new com.cremerias.puntoventa.service.admin.QueComprarService(a.db).sugerencias(100_000).stream().anyMatch(x -> x.producto().id().equals(producto)),
                "lo que vende el chofer también se vuelve a pedir");
        assertEquals(0, a.contar("SELECT COUNT(*) FROM sync_outbox WHERE tabla LIKE 'ruta_%'"), "nunca se sube desde la caja");

        // La sede la cancela: deja de contar.
        enLaNube("ruta_ventas", "{\"id\":\"" + venta + "\",\"folio\":\"R-1\",\"sucursal_id\":\"" + ruta + "\",\"fecha\":\""
                + ahora + "\",\"total_centavos\":5000,\"estado\":\"CANCELADA\"}");
        a.sincronizar();
        r = a.admin.reportes().quienGana(a.administrador, java.time.YearMonth.now()).stream()
                .filter(x -> x.sucursal().id().equals(ruta)).findFirst().orElseThrow();
        assertEquals(0, r.venta());
        assertEquals(0, r.ganancia());
    }

    @Test
    void loPagadoEnUnaComputadoraNoSeCambiaEnLaOtra() throws Exception {
        Caja a = new Caja("uno");
        a.sincronizar();
        Caja b = new Caja("dos");
        b.sincronizar();
        java.time.LocalDate lunes = java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters
                .previousOrSame(java.time.DayOfWeek.MONDAY));
        String empleado = a.admin.usuarios().listar().stream().map(f -> f.usuario())
                .filter(u -> u.rol() == com.cremerias.puntoventa.model.Rol.CAJERO).findFirst().orElseThrow().id();
        String tienda = a.admin.sucursales().tiendas().getFirst().id();
        a.admin.nomina().guardar(a.administrador, tienda, empleado, lunes, 200000, 0);
        a.sincronizar();
        b.sincronizar();
        var enB = b.admin.nomina().capturada(b.administrador, tienda, empleado, lunes).orElseThrow();
        a.admin.nomina().pagar(a.administrador, List.of(enB));
        b.admin.nomina().pagar(b.administrador, List.of(enB)); // las dos a la vez, antes de enterarse
        a.sincronizar();
        b.sincronizar();
        a.sincronizar();
        assertEquals(1, a.contar("SELECT COUNT(*) FROM pagos_personal"));
        assertEquals(1, b.contar("SELECT COUNT(*) FROM pagos_personal"));
        assertThrows(IllegalStateException.class, () -> b.admin.nomina().guardar(b.administrador, tienda, empleado, lunes, 1, 0));
        a.admin.nomina().quitarPagado(a.administrador, List.of(enB));
        a.sincronizar();
        b.sincronizar();
        b.admin.nomina().guardar(b.administrador, tienda, empleado, lunes, 150000, 0);
    }

    @Test
    void lasFechasDeUnaComisionLleganALaOtraComputadora() throws Exception {
        Caja a = new Caja("a");
        Caja b = new Caja("b");
        a.sincronizar(); // la primera vez se sabe qué tablas tiene la nube
        b.sincronizar();
        java.time.LocalDate hoy = java.time.LocalDate.now();
        a.admin.comisiones().guardar(com.cremerias.puntoventa.service.admin.ComisionService.Regla.porGanancia(null, null, "Diciembre",
                BigDecimal.TEN, null, null, com.cremerias.puntoventa.service.admin.ComisionService.Periodo.DIARIO, null, null, null,
                null, true).conFechas(hoy, hoy.plusDays(5)), a.administrador);
        a.sincronizar();
        b.sincronizar();
        var enB = b.admin.comisiones().reglas().stream().filter(r -> r.nombre().equals("Diciembre")).findFirst().orElseThrow();
        assertEquals(hoy, enB.desde());
        assertEquals(hoy.plusDays(5), enB.hasta());
        b.admin.comisiones().guardar(enB.conFechas(null, null), b.administrador);
        b.sincronizar();
        a.sincronizar();
        assertEquals("", a.admin.comisiones().reglas().stream().filter(r -> r.nombre().equals("Diciembre")).findFirst().orElseThrow().fechas());
    }

    /** La sede pone tolerancia, un día libre y dice que no: la caja de la tienda se entera de las tres cosas. */
    @Test
    void laToleranciaLosDiasEspecialesYElNoDejarEntrarLleganALaCajaDeLaTienda() throws Exception {
        Caja sede = new Caja("a");
        Caja tienda = new Caja("b");
        sede.sincronizar(); // la primera vez se sabe qué tablas tiene la nube
        tienda.sincronizar();
        Usuario empleado = sede.cajero.usuario();
        java.time.ZoneId zona = java.time.ZoneId.systemDefault();
        java.time.LocalDate hoy = java.time.LocalDate.now();
        java.util.function.BiFunction<Caja, String, com.cremerias.puntoventa.service.AccesoService> accesos = (caja, hora) ->
                new com.cremerias.puntoventa.service.AccesoService(caja.db,
                        Clock.fixed(hoy.atTime(java.time.LocalTime.parse(hora)).atZone(zona).toInstant(), zona), caja.dispositivo);
        for (Caja caja : List.of(sede, tienda)) {
            caja.db.con(c -> c.createStatement().executeUpdate("DELETE FROM sesiones"));
        }
        var semana = java.util.Arrays.stream(java.time.DayOfWeek.values()).map(d -> new com.cremerias.puntoventa.model.HorarioDia(d,
                true, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(17, 0), null, null)).toList();
        accesos.apply(sede, "08:00").guardarHorario(List.of(empleado), semana, 10, sede.administrador);
        accesos.apply(sede, "08:00").guardarDiasEspeciales(List.of(empleado), hoy.plusDays(1), hoy.plusDays(2),
                new com.cremerias.puntoventa.model.HorarioDia(java.time.DayOfWeek.MONDAY, true, java.time.LocalTime.of(10, 30),
                        java.time.LocalTime.of(14, 0), null, null), "Inventario", sede.administrador);
        sede.sincronizar();
        tienda.sincronizar();

        var enTienda = accesos.apply(tienda, "09:20");
        assertEquals(10, enTienda.tolerancia(empleado.id()));
        var dias = enTienda.diasEspeciales(empleado.id(), tienda.administrador);
        assertEquals(2, dias.size());
        assertEquals(java.time.LocalTime.of(10, 30), dias.getFirst().horario().entrada());
        var bloqueo = tienda.db.enTransaccion(c -> enTienda.verificarEntrada(c, empleado)).orElseThrow();
        tienda.sincronizar();
        sede.sincronizar();

        var visto = accesos.apply(sede, "09:25").pendientes().getFirst();
        assertEquals(DispositivoRepository.nombreCaja(tienda.dispositivo), visto.caja());
        accesos.apply(sede, "09:25").rechazar(bloqueo.id(), "Hoy no", sede.administrador);
        accesos.apply(sede, "09:25").quitarDiasEspeciales(dias, empleado, sede.administrador);
        sede.sincronizar();
        tienda.sincronizar();

        assertEquals("Hoy no", tienda.db.enTransaccion(c -> enTienda.verificarEntrada(c, empleado)).orElseThrow().rechazo());
        assertTrue(enTienda.diasEspeciales(empleado.id(), tienda.administrador).isEmpty());

        // Si en la sede cambian de idea, el permiso manda.
        accesos.apply(sede, "09:30").autorizar(bloqueo.id(), sede.administrador);
        sede.sincronizar();
        tienda.sincronizar();
        assertTrue(tienda.db.enTransaccion(c -> enTienda.verificarEntrada(c, empleado)).isEmpty());
        assertEquals(0, sede.contar("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL AND tabla IN "
                + "('tolerancias_horario', 'dias_especiales', 'rechazos_acceso')"));
    }

    @Test
    void loQuePideCaducidadYLoQueUnaTiendaDejoDeVenderLleganALasDemasCajas() throws Exception {
        Caja a = new Caja("uno");
        a.sincronizar();
        Caja b = new Caja("dos");
        b.sincronizar();
        var producto = a.admin.productos().listar().getFirst();
        var tienda = a.admin.sucursales().tiendas().getFirst();
        a.admin.caducidades().pedirSiempre(a.administrador, producto.id(), true);
        a.admin.limites().guardarEnSucursales(producto, List.of(), List.of(tienda), a.administrador);
        b.admin.limites().guardarEnSucursales(producto, List.of(), List.of(tienda), b.administrador); // las dos a la vez
        a.sincronizar();
        b.sincronizar();
        a.sincronizar();
        assertEquals(1, a.contar("SELECT COUNT(*) FROM suspensiones_sucursal"));
        assertEquals(1, b.contar("SELECT COUNT(*) FROM suspensiones_sucursal WHERE suspendido_en IS NOT NULL"));
        assertTrue(b.admin.caducidades().obligatorios().contains(producto.id()));

        b.admin.caducidades().pedirSiempre(b.administrador, producto.id(), false);
        b.admin.limites().asignar(tienda, List.of(new com.cremerias.puntoventa.service.admin.LimitesService.Cambio(producto,
                java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO)), b.administrador);
        b.sincronizar();
        a.sincronizar();
        assertEquals(0, a.contar("SELECT COUNT(*) FROM suspensiones_sucursal WHERE suspendido_en IS NOT NULL"));
        assertTrue(a.admin.caducidades().obligatorios().isEmpty());
        assertEquals(0, a.contar("SELECT COUNT(*) FROM sync_outbox WHERE enviado_en IS NULL AND tabla = 'suspensiones_sucursal'"));
    }

    private void enLaNube(String tabla, String fila) throws Exception {
        ObjectNode cambio = JSON.createObjectNode().put("tabla", tabla);
        cambio.set("fila", JSON.readTree(fila));
        ObjectNode parametros = JSON.createObjectNode();
        parametros.putArray("p_cambios").add(cambio);
        nube.rpc("subir_cambios", parametros);
    }

    /**
     * Nube en memoria con el comportamiento de {@code subir_cambios} y {@code bajar_cambios}: por llave,
     * solo alta en las tablas sin permiso de cambio, {@code sincronizado_en} lo pone la nube.
     */
    private static final class NubeMemoria implements Nube {

        /** Tablas con permiso de UPDATE en la nube (las demás son solo alta). */
        private static final Set<String> CON_CAMBIOS = Set.of("sucursales", "dispositivo", "usuarios", "sesiones",
                "categorias", "productos", "presentaciones", "turnos_caja", "ventas", "limites_sucursal",
                "ordenes_reabastecimiento", "reglas_comision", "comisiones_ganancia", "metas_sucursal", "horarios", "bloqueos_acceso",
                "configuracion_general", "alertas_sucursal", "gastos", "nomina_semanal", "reglas_precio",
                "escalas_precio", "proveedores", "devoluciones_venta", "surtido_encargados", "sobrantes_surtido",
                "fotos_surtido", "caducidades_lote", "claves_sat", "componentes_paquete", "cargas_combustible",
                "ruta_ventas", "pagos_personal", "productos_con_caducidad", "suspensiones_sucursal",
                "tolerancias_horario", "dias_especiales", "rechazos_acceso", "vigencias_comision",
                "condiciones_comision");

        private final Map<String, LinkedHashMap<String, ObjectNode>> tablas = new HashMap<>();
        private Instant reloj = Instant.now().minusSeconds(3600);
        boolean perderRespuesta;

        long filas(String tabla) {
            return tablas.getOrDefault(tabla, new LinkedHashMap<>()).size();
        }

        @Override
        public JsonNode rpc(String funcion, ObjectNode parametros) throws IOException, ErrorNube {
            return switch (funcion) {
                case "subir_cambios" -> {
                    for (JsonNode cambio : parametros.get("p_cambios")) {
                        String tabla = cambio.path("tabla").asText();
                        ObjectNode fila = ((ObjectNode) cambio.get("fila")).deepCopy();
                        String llave = fila.path(TablasNube.llave(tabla)).asText();
                        LinkedHashMap<String, ObjectNode> filas = tablas.computeIfAbsent(tabla, t -> new LinkedHashMap<>());
                        if (filas.containsKey(llave) && !CON_CAMBIOS.contains(tabla)) {
                            continue; // on conflict do nothing
                        }
                        reloj = reloj.plusMillis(1);
                        fila.put("sincronizado_en", OffsetDateTime.ofInstant(reloj, ZoneOffset.UTC).toString());
                        filas.put(llave, fila);
                    }
                    if (perderRespuesta) {
                        perderRespuesta = false;
                        throw new IOException("Se cortó la conexión antes de la respuesta");
                    }
                    yield IntNode.valueOf(parametros.get("p_cambios").size());
                }
                case "bajar_cambios" -> bajar(parametros);
                default -> throw new ErrorNube(404, "No existe " + funcion);
            };
        }

        private JsonNode bajar(ObjectNode parametros) {
            int limite = parametros.get("p_limite").asInt();
            ObjectNode respuesta = JSON.createObjectNode();
            parametros.get("p_cursores").fields().forEachRemaining(entrada -> {
                String tabla = entrada.getKey();
                String llave = TablasNube.llave(tabla);
                JsonNode cursor = entrada.getValue();
                List<ObjectNode> lista = new ArrayList<>(tablas.getOrDefault(tabla, new LinkedHashMap<>()).values());
                lista.sort(Comparator.comparing((ObjectNode f) -> OffsetDateTime.parse(f.path("sincronizado_en").asText()))
                        .thenComparing(f -> f.path(llave).asText()));
                ArrayNode filas = JSON.createArrayNode();
                lista.stream().filter(f -> !cursor.has("desde") || despues(f, llave, cursor)).limit(limite)
                        .forEach(filas::add);
                respuesta.set(tabla, filas);
            });
            return respuesta;
        }

        private static boolean despues(JsonNode fila, String llave, JsonNode cursor) {
            OffsetDateTime f = OffsetDateTime.parse(fila.path("sincronizado_en").asText());
            OffsetDateTime d = OffsetDateTime.parse(cursor.path("desde").asText());
            int c = f.compareTo(d);
            return c > 0 || (c == 0 && fila.path(llave).asText().compareTo(cursor.path("llave").asText("")) > 0);
        }

        @Override
        public ArrayNode consultar(String consulta) {
            return JSON.createArrayNode();
        }
    }
}
