package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.InventarioInicialService;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Costo exacto hasta el último centavo, caducidad obligatoria y dejar de vender en una sola tienda. */
class TresDelMaestroTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    /** Deja al producto sin nada en ningún lado, para que solo cuente lo que entra en la prueba. */
    private ProductoCatalogo vacio(String nombre) {
        ProductoCatalogo p = catalogoAdmin(nombre);
        for (Sucursal s : List.of(almacen, matriz)) {
            BigDecimal hay = existencia(p.id(), s.id());
            if (hay.signum() > 0) {
                new AjusteService(db, dispositivo).registrar(Ids.nuevo(), s, p, AjusteService.Motivo.FALTANTE,
                        hay.negate(), null, null, "Prueba", administrador);
            }
        }
        db.con(c -> c.createStatement().executeUpdate("UPDATE ajustes_inventario SET fecha = '2020-01-01T00:00:00.000Z'"));
        return p;
    }

    private String comprar(ProductoCatalogo p, String pagadas, String regaladas, long costo, LocalDate caduca) {
        String nombre = "Prov " + Ids.nuevo();
        admin.compras().guardarProveedor(null, nombre, null, null, null, null, administrador);
        var proveedor = admin.compras().proveedores().stream().filter(x -> x.nombre().equals(nombre)).findFirst().orElseThrow();
        String id = Ids.nuevo();
        admin.compras().registrar(id, proveedor, null, LocalDate.now(), List.of(new CompraService.Linea(p, null,
                new BigDecimal(pagadas), new BigDecimal(regaladas), costo, caduca, null)), null, administrador);
        return id;
    }

    private Map<String, Long> precios(ProductoCatalogo p, long precio) {
        Map<String, Long> precios = new HashMap<>();
        p.presentaciones().forEach(x -> precios.put(x.id(), BigDecimal.valueOf(precio).multiply(x.factor()).longValue()));
        return precios;
    }

    private void surtir(ProductoCatalogo p, String cantidad) {
        admin.surtidos().registrarConOrdenes(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cantidad), precios(p, 20000))), null, administrador, List.of());
        // Como si la tienda ya lo hubiera recibido completo.
        db.con(c -> c.createStatement().executeUpdate("UPDATE surtidos SET requiere_recepcion = 0"));
    }

    private long valorEn(ProductoCatalogo p, Sucursal s) {
        return db.con(c -> new LoteRepository().deProducto(c, p.id(), s.id()).stream().mapToLong(LoteRepository.Lote::valor).sum());
    }

    // ------------------------------------------------------------------ centavos

    @Test
    void docePiezasDeMilPesosSumanMilPesosAlAcabarse() {
        ProductoCatalogo leche = vacio(LECHE);
        comprar(leche, "10", "2", 10000, null);
        assertEquals(100_000, valorEn(leche, almacen));
        surtir(leche, "5");
        surtir(leche, "7");
        assertEquals(0, valorEn(leche, almacen));
        assertEquals(100_000, numero("SELECT SUM(costo_total_centavos) FROM surtido_detalle"));
        assertEquals(100_000, valorEn(leche, matriz));

        Turno turno = caja.abrir(cajero, 0);
        long vendido = 0;
        for (int i = 0; i < 12; i++) {
            vendido += vender(turno, articulo(LECHE), "1").totalCentavos();
        }
        assertEquals(0, valorEn(leche, matriz));
        LocalDate hoy = LocalDate.now();
        assertEquals(vendido - 100_000, ventas.gananciaEn(matriz.id(), hoy, hoy, administrador));
        var fila = new InventarioSucursalService(db).listarDetallado(administrador, matriz, hoy, hoy).stream()
                .filter(f -> f.fila().producto().id().equals(leche.id())).findFirst().orElseThrow();
        assertEquals(vendido - 100_000, fila.gananciaCentavos());
        long costo = db.con(c -> new com.cremerias.puntoventa.repository.IndicadoresRepository().costoVenta(c, matriz.id(),
                java.time.Instant.now().minusSeconds(3600), java.time.Instant.now().plusSeconds(60)));
        assertEquals(100_000, costo);
    }

    @Test
    void regresarloPorPartesTampocoPierdeCentavos() {
        ProductoCatalogo leche = vacio(LECHE);
        comprar(leche, "10", "2", 10000, null);
        surtir(leche, "12");
        for (String cuantas : List.of("5", "4", "3")) {
            admin.devolucionesSucursal().registrar(Ids.nuevo(), matriz, List.of(new DevolucionSucursalService.Linea(leche,
                    new BigDecimal(cuantas), DevolucionService.EstadoProducto.VENDIBLE)), "No se vendió", true,
                    administrador);
        }
        assertEquals(100_000, numero("SELECT SUM(costo_centavos) FROM devolucion_sucursal_detalle"));
        assertEquals(100_000, valorEn(leche, almacen));
    }

    /** Con cualquier compra y cualquier forma de sacarla, lo que salió más lo que queda es justo lo pagado. */
    @Test
    void salgaComoSalgaSiempreSumaLoPagado() {
        Random azar = new Random(7);
        for (int i = 0; i < 20_000; i++) {
            BigDecimal inicial = BigDecimal.valueOf(1 + azar.nextInt(9000), azar.nextBoolean() ? 0 : 3);
            long total = azar.nextInt(500_000);
            BigDecimal exacto = BigDecimal.valueOf(total * 1.0 / inicial.doubleValue());
            BigDecimal queda = inicial;
            long salio = 0;
            for (int n = 0; n < 6 && queda.signum() > 0; n++) {
                BigDecimal toma = n == 5 ? queda : queda.multiply(BigDecimal.valueOf(azar.nextInt(100), 2))
                        .setScale(3, java.math.RoundingMode.HALF_UP);
                var lote = new LoteRepository.Lote("x", null, "p", "s", "ENTRADA", inicial, queda, 0, null, exacto);
                long costo = lote.costoDe(toma);
                assertTrue(costo >= 0);
                salio += costo;
                queda = queda.subtract(toma);
            }
            assertEquals(total, salio, () -> inicial + " por " + total);
        }
    }

    // ------------------------------------------------------------------ caducidad

    @Test
    void loQuePideCaducidadNoEntraSinFecha() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.caducidades().pedirSiempre(administrador, leche.id(), true);
        assertTrue(admin.caducidades().obligatorios().contains(leche.id()));
        BigDecimal antes = existencia(leche.id(), almacen.id());
        var error = assertThrows(IllegalArgumentException.class, () -> comprar(leche, "5", "0", 1000, null));
        assertTrue(error.getMessage().contains(LECHE), error.getMessage());
        mismo(antes.toPlainString(), existencia(leche.id(), almacen.id()));

        String compra = comprar(leche, "5", "0", 1000, LocalDate.now().plusDays(20));
        String lote = consultar("SELECT lote_id FROM compra_detalle WHERE compra_id = '" + compra + "'");
        assertThrows(IllegalArgumentException.class, () -> admin.caducidades().poner(administrador, lote, null));
        admin.caducidades().poner(administrador, lote, LocalDate.now().plusDays(25)); // corregirla sí se puede

        assertThrows(RuntimeException.class, () -> admin.caducidades().pedirSiempre(supervisor, leche.id(), false));
        admin.caducidades().pedirSiempre(administrador, leche.id(), false);
        comprar(leche, "5", "0", 1000, null);
    }

    @Test
    void loQueYaTeniaTambienPideSuFecha() {
        admin.sucursales().guardar(null, "NOR", "Norte", null, null, administrador);
        Sucursal norte = admin.sucursales().listar().stream().filter(s -> s.nombre().equals("Norte")).findFirst().orElseThrow();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.caducidades().pedirSiempre(administrador, leche.id(), true);
        assertThrows(IllegalArgumentException.class, () -> admin.inventarioInicial().registrar(norte,
                List.of(new InventarioInicialService.Linea(leche, BigDecimal.TEN, 1000, precios(leche, 2000), null)), administrador));
        admin.inventarioInicial().registrar(norte, List.of(new InventarioInicialService.Linea(leche, BigDecimal.TEN, 1000,
                precios(leche, 2000), LocalDate.now().plusDays(9))), administrador);
        mismo("10", existencia(leche.id(), norte.id()));
    }

    // ------------------------------------------------------------------ dejar de vender en una tienda

    private LimitesService.EnSucursal enMatriz(ProductoCatalogo p) {
        return admin.limites().enSucursales(p.id()).stream().filter(x -> x.sucursal().id().equals(matriz.id()))
                .findFirst().orElseThrow();
    }

    @Test
    void unaTiendaDejaDeVenderloSinPerderSuMercanciaNiSusMinimos() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        Producto enCaja = articulo(LECHE);
        BigDecimal hay = existencia(leche.id(), matriz.id());
        admin.limites().guardarEnSucursales(leche, List.of(new LimitesService.CambioSucursal(matriz, hay.add(BigDecimal.ONE),
                hay.add(BigDecimal.TEN))), administrador);
        assertEquals(1, numero("SELECT COUNT(*) FROM ordenes_reabastecimiento WHERE estado = 'PENDIENTE' AND producto_id = '"
                + leche.id() + "'"));

        assertThrows(RuntimeException.class, () -> admin.limites().guardarEnSucursales(leche, List.of(), List.of(matriz), supervisor));
        admin.limites().guardarEnSucursales(leche, List.of(), List.of(matriz), administrador);

        assertFalse(enMatriz(leche).loVende());
        mismo(hay.toPlainString(), existencia(leche.id(), matriz.id()));
        mismo(hay.add(BigDecimal.TEN).toPlainString(), enMatriz(leche).maximo());
        assertEquals(0, numero("SELECT COUNT(*) FROM ordenes_reabastecimiento WHERE estado = 'PENDIENTE' AND producto_id = '"
                + leche.id() + "'"), "ya no se pide");
        assertTrue(new InventarioSucursalService(db).enMinimo(matriz.id()).stream().noneMatch(b -> b.productoId().equals(leche.id())));
        assertTrue(admin.limites().listar(matriz.id()).stream().noneMatch(f -> f.producto().id().equals(leche.id())));
        assertTrue(admin.limites().porAsignar(matriz.id()).stream().anyMatch(f -> f.producto().id().equals(leche.id())));
        var suya = new InventarioSucursalService(db).listar(matriz.id()).stream()
                .filter(f -> f.producto().id().equals(leche.id())).findFirst().orElseThrow();
        assertTrue(suya.suspendido() && !suya.porReabastecer(), "se sigue viendo lo que queda");

        // La caja no lo vende, y dice por qué, aunque la pantalla no se haya enterado.
        Turno turno = caja.abrir(cajero, 0);
        assertThrows(IllegalStateException.class, () -> vender(turno, enCaja, "1"));
        assertEquals(0, articulo(LECHE).existencia().signum());
        assertTrue(catalogo.porQueNoSeVende(leche.id()).contains("ya no lo venda"));
        var error = assertThrows(IllegalStateException.class, () -> surtir(leche, "1"));
        assertTrue(error.getMessage().contains("dejó de vender"), error.getMessage());

        // Lo que queda sí puede regresar al almacén.
        admin.devolucionesSucursal().registrar(Ids.nuevo(), matriz, List.of(new DevolucionSucursalService.Linea(leche,
                BigDecimal.ONE, DevolucionService.EstadoProducto.VENDIBLE)), "Ya no se vende", true, administrador);

        // Y volver a venderlo es marcarla otra vez.
        admin.limites().guardarEnSucursales(leche, List.of(new LimitesService.CambioSucursal(matriz, BigDecimal.ONE,
                hay.add(BigDecimal.TEN))), administrador);
        assertTrue(enMatriz(leche).loVende());
        vender(turno, articulo(LECHE), "1");
        surtir(leche, "1");
        assertEquals("", catalogo.porQueNoSeVende(leche.id()));
    }

    @Test
    void agregarloDesdeLaTiendaTambienLoVuelveAVender() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.limites().guardarEnSucursales(leche, List.of(), List.of(matriz), administrador);
        admin.limites().asignar(matriz, List.of(new LimitesService.Cambio(leche, BigDecimal.ONE, BigDecimal.TEN)), administrador);
        assertTrue(enMatriz(leche).loVende());
        mismo("10", enMatriz(leche).maximo());
    }
}
