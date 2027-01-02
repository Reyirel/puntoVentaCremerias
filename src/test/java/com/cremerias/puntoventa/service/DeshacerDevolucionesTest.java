package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.repository.IndicadoresRepository;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que se anotó por error al regresar o recibir mercancía se corrige sin dejar pérdidas ni deudas que no son. */
class DeshacerDevolucionesTest extends EscenarioBase {

    private static final LocalDate HOY = LocalDate.now();
    private ProductoCatalogo queso;

    @BeforeEach
    void datos() {
        queso = catalogoAdmin("Queso Oaxaca");
    }

    private String surtir(String cantidad) {
        return admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(queso,
                new BigDecimal(cantidad), queso.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 30000L)))), null,
                administrador, null).resumen().id();
    }

    private void recibir(String surtidoId, String cantidad) {
        admin.recepciones().recibir(Ids.nuevo(), surtidoId, admin.recepciones().porRecibir(surtidoId).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), new BigDecimal(cantidad))).toList(), null,
                administrador);
    }

    private long debe() {
        return admin.credito().saldo(matriz.id());
    }

    private String regresar(String cantidad, DevolucionService.EstadoProducto estado) {
        String id = Ids.nuevo();
        admin.devolucionesSucursal().registrar(id, matriz, List.of(new DevolucionSucursalService.Linea(queso,
                new BigDecimal(cantidad), estado)), "No se vendió", true, administrador);
        return id;
    }

    private List<DevolucionSucursalService.Resumen> devoluciones() {
        return admin.devolucionesSucursal().listar(HOY, HOY, null, administrador);
    }

    private long[] ganancias() {
        var i = new IndicadoresRepository();
        Instant desde = HOY.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant();
        return db.con(c -> new long[]{i.mermasCentavos(c, matriz.id(), desde, desde.plusSeconds(200_000)),
                i.gananciaAlmacen(c, matriz.id(), desde, desde.plusSeconds(200_000))});
    }

    @Test
    void laDevolucionDeUnaTiendaSeDeshaceConSuDeuda() {
        recibir(surtir("10"), "10");
        BigDecimal tienda = existencia(queso.id(), matriz.id());
        BigDecimal bodega = existencia(queso.id(), almacen.id());
        long debia = debe();
        long[] gano = ganancias();

        // Todo: lo más viejo de la tienda es lo que ya tenía, que nunca se le cobró.
        String id = regresar(tienda.toPlainString(), DevolucionService.EstadoProducto.VENDIBLE);
        assertTrue(debe() < debia);
        assertTrue(devoluciones().getFirst().sePuedeDeshacer());
        admin.devolucionesSucursal().deshacer(id, administrador);

        mismo(tienda.toPlainString(), existencia(queso.id(), matriz.id()));
        mismo(bodega.toPlainString(), existencia(queso.id(), almacen.id()));
        assertEquals(debia, debe());
        org.junit.jupiter.api.Assertions.assertArrayEquals(gano, ganancias());
        assertTrue(devoluciones().isEmpty());
        assertThrows(IllegalStateException.class, () -> admin.devolucionesSucursal().deshacer(id, administrador));

        // Y ya bien: al regresar todo no queda nada que pagar, como si nunca hubiera habido error.
        regresar(tienda.toPlainString(), DevolucionService.EstadoProducto.VENDIBLE);
        assertEquals(0, debe());
    }

    @Test
    void noSeDeshaceLoDanadoNiLoQueYaSalioDelAlmacen() {
        recibir(surtir("10"), "10");
        String danado = regresar("1", DevolucionService.EstadoProducto.DANADO);
        assertFalse(devoluciones().getFirst().sePuedeDeshacer());
        assertThrows(IllegalStateException.class, () -> admin.devolucionesSucursal().deshacer(danado, administrador));

        String buena = regresar("2", DevolucionService.EstadoProducto.VENDIBLE);
        BigDecimal todo = existencia(queso.id(), almacen.id());
        surtir(todo.toPlainString());
        long debia = debe();
        assertThrows(IllegalStateException.class, () -> admin.devolucionesSucursal().deshacer(buena, administrador));
        assertEquals(debia, debe());
        mismo("0", existencia(queso.id(), almacen.id()));
        assertThrows(IllegalStateException.class, () -> admin.devolucionesSucursal().deshacer(buena, supervisor));
    }

    @Test
    void laDevolucionAProveedorSeDeshaceYLaCompraSePuedeCorregir() throws Exception {
        admin.compras().guardarProveedor(null, "Lala", null, null, null, null, administrador);
        var lala = admin.compras().proveedores().getFirst();
        var compra = admin.compras().registrar(Ids.nuevo(), lala, "F-1", HOY, List.of(new CompraService.Linea(queso, null,
                BigDecimal.TEN, BigDecimal.ZERO, 13500)), null, administrador);
        BigDecimal antes = existencia(queso.id(), almacen.id());
        String id = Ids.nuevo();
        admin.compras().devolverAProveedor(id, lala, compra.resumen().id(), List.of(new CompraService.LineaDevolucion(queso, null,
                new BigDecimal("9"))), "Llegó mal", CompraService.Tratamiento.NOTA_CREDITO, null, administrador);
        assertEquals(1, admin.compras().devolucionesProveedor(HOY, HOY).size());
        assertThrows(IllegalStateException.class, () -> admin.compras().quitar(compra.resumen().id(), administrador));

        admin.compras().deshacerDevolucion(id, administrador);
        mismo(antes.toPlainString(), existencia(queso.id(), almacen.id()));
        assertTrue(admin.compras().devolucionesProveedor(HOY, HOY).isEmpty());
        assertThrows(IllegalStateException.class, () -> admin.compras().deshacerDevolucion(id, administrador));
        admin.compras().quitar(compra.resumen().id(), administrador);
        mismo(antes.subtract(BigDecimal.TEN).toPlainString(), existencia(queso.id(), almacen.id()));

        // Si después se contó, lo que hay ya es lo correcto.
        String otra = Ids.nuevo();
        admin.compras().devolverAProveedor(otra, lala, null, List.of(new CompraService.LineaDevolucion(queso, null, BigDecimal.ONE)),
                "Llegó mal", CompraService.Tratamiento.POR_DEFINIR, null, administrador);
        Thread.sleep(5);
        admin.conteos().anotar(almacen, queso, existencia(queso.id(), almacen.id()), BigDecimal.ZERO, administrador);
        assertThrows(IllegalStateException.class, () -> admin.compras().deshacerDevolucion(otra, administrador));
    }

    @Test
    void siEnLaTiendaContaronMalEntraASuInventarioYLoDebeSinSerPerdida() {
        BigDecimal tienda = existencia(queso.id(), matriz.id());
        BigDecimal bodega = existencia(queso.id(), almacen.id());
        String bien = surtir("10");
        recibir(bien, "10");
        long completo = debe();
        long[] gano = ganancias();

        recibir(surtir("10"), "1");
        var dif = admin.recepciones().diferencias(true, administrador).getFirst();
        admin.recepciones().aclarar(Ids.nuevo(), dif, RecepcionSurtidoService.Decision.SI_LLEGO, true, "Estaba en el refri", administrador);

        mismo(tienda.add(new BigDecimal("20")).toPlainString(), existencia(queso.id(), matriz.id()));
        mismo(bodega.subtract(new BigDecimal("20")).toPlainString(), existencia(queso.id(), almacen.id()));
        assertEquals(completo * 2, debe());
        org.junit.jupiter.api.Assertions.assertArrayEquals(gano, ganancias());
        assertTrue(admin.recepciones().diferencias(true, administrador).isEmpty());
        assertEquals(RecepcionSurtidoService.Decision.SI_LLEGO, admin.recepciones().diferencias(false, administrador).getFirst().decision());
        assertEquals("Sí llegó: contaron mal", admin.control().noCuadro(administrador, HOY, HOY).getFirst().decision());
    }

    @Test
    void siYaLoContaronDespuesSoloSeCobra() throws Exception {
        recibir(surtir("10"), "1");
        Thread.sleep(5);
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), matriz, queso, AjusteService.Motivo.SOBRANTE, new BigDecimal("9"),
                null, null, AjusteService.CONTEO, administrador);
        BigDecimal contado = existencia(queso.id(), matriz.id());
        long debia = debe();
        var dif = admin.recepciones().diferencias(true, administrador).getFirst();
        admin.recepciones().aclarar(Ids.nuevo(), dif, RecepcionSurtidoService.Decision.SI_LLEGO, true, null, administrador);
        mismo(contado.toPlainString(), existencia(queso.id(), matriz.id()));
        assertEquals(debia * 10, debe());
    }

    @Test
    void alCorregirUnSurtidoNoSePierdeLoQueSeEscribioAMano() {
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        java.util.Map<String, ProductoCatalogo> productos = java.util.Map.of(queso.id(), queso, leche.id(), leche);
        var antes = admin.surtidos().preciosSugeridos(matriz.id(), queso.id());
        var deQueso = queso.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 99900L));
        var deLeche = leche.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 5000L));
        String id = admin.surtidos().registrarConOrdenes(matriz, SurtidoService.FormaPago.CREDITO, List.of(
                new SurtidoService.Linea(queso, new BigDecimal("2"), deQueso, 7500L, "Va golpeado; se vende hoy"),
                new SurtidoService.Linea(leche, new BigDecimal("3"), deLeche, 1000L, "Cliente de años")), "Frágil · con hielo", null,
                administrador, List.of(), 123450).resumen().id();
        admin.recepciones().cancelar(Ids.nuevo(), id, "Se capturó mal", administrador);

        SurtidoService.Escrito e = admin.surtidos().escrito(id, productos);
        assertEquals(123450, e.envioCentavos());
        assertEquals("Frágil · con hielo", e.notas());
        assertEquals(deQueso, e.precios().get(queso.id()));
        assertEquals(new SurtidoService.Especial(7500, "Va golpeado; se vende hoy"), e.especiales().get(queso.id()));
        assertEquals(new SurtidoService.Especial(1000, "Cliente de años"), e.especiales().get(leche.id()));
        // Se canceló: ese precio ya no se propone en el siguiente surtido.
        assertEquals(antes, admin.surtidos().preciosSugeridos(matriz.id(), queso.id()));

        String normal = surtir("1");
        assertEquals(0, admin.surtidos().escrito(normal, productos).envioCentavos());
        assertTrue(admin.surtidos().escrito(normal, productos).especiales().isEmpty());
    }
}
