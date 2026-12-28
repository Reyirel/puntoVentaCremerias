package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Carrito;
import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.admin.CaducidadService;
import com.cremerias.puntoventa.service.admin.ComisionService.Extras;
import com.cremerias.puntoventa.service.admin.ComisionService.Ganada;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Tipo;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.InventarioInicialService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo grave que salió en la tercera ronda de probadores: dinero y mercancía que no cuadraban. */
class QuintaRondaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private static final LocalDate HOY = LocalDate.now();
    private static final LocalDate PRONTO = HOY.plusDays(1);
    private static final LocalDate LEJOS = HOY.plusDays(30);

    // ---- Lo que dice la pantalla es lo que se cobra ----

    @Test
    void laCajaDadaDeAltaDespuesCobraLoMismoQueDiceLaPantalla() {
        String id = Ids.nuevo();
        Presentacion pieza = new Presentacion(null, null, "Pieza", false, BigDecimal.ONE, null, true, true);
        Presentacion caja10 = new Presentacion(null, null, "Caja 10", false, BigDecimal.TEN, null, false, true);
        guardarProducto(id, "Yogurt", List.of(pieza, caja10));
        Map<String, String> formas = producto(id).presentaciones().stream()
                .collect(Collectors.toMap(Presentacion::nombre, Presentacion::id));
        // Lo viejo solo tiene precio por pieza; lo nuevo ya trae el de la caja.
        lote(id, "15", Map.of(formas.get("Pieza"), 1000L));
        lote(id, "20", Map.of(formas.get("Pieza"), 1000L, formas.get("Caja 10"), 8000L));
        catalogo.recargar();
        Carrito carrito = new Carrito();
        carrito.agregar(catalogo.porId(formas.get("Pieza")).orElseThrow(), new BigDecimal("12"));
        assertEquals(8000 + 2 * 1000, carrito.total());
        Ticket ticket = vender(caja.abrir(cajero, 0), carrito.lineas().stream()
                .map(l -> new VentaService.Renglon(l.producto(), l.getCantidad())).toList());
        assertEquals(carrito.total(), ticket.totalCentavos());
    }

    // ---- Cada caja con su propia fecha de caducidad ----

    @Test
    void loSurtidoLlegaConLaFechaDeCadaEntrada() {
        Sucursal norte = tienda("NTE");
        ProductoCatalogo p = dosFechas();
        String surtido = surtir(norte, p, "50");
        var renglones = admin.recepciones().porRecibir(surtido).lineas();
        assertEquals(2, renglones.size());
        assertTrue(renglones.stream().allMatch(l -> l.toString().contains("caduca")), "se distingue cuál es cuál: " + renglones);
        recibir(surtido);
        assertEquals(Map.of(PRONTO, 2L, LEJOS, 48L), porFecha(p, norte));
        assertEquals(50 * 1000, admin.credito().saldo(norte.id()), "partirlo por fecha no cambia lo que debe");
    }

    @Test
    void alEnviarAOtraTiendaYAlRegresarTampocoSeJuntanLasFechas() {
        Sucursal norte = tienda("NTE");
        Sucursal sur = tienda("SUR");
        ProductoCatalogo p = dosFechas();
        recibir(surtir(norte, p, "50"));
        String envio = Ids.nuevo();
        admin.traslados().enviar(envio, norte, sur, List.of(new TrasladoService.Linea(p, new BigDecimal("10"))), false, administrador);
        recibir(envio);
        assertEquals(Map.of(PRONTO, 2L, LEJOS, 8L), porFecha(p, sur));
        regresar(sur, p, "10");
        assertEquals(Map.of(PRONTO, 2L, LEJOS, 8L), porFecha(p, almacen));
    }

    // ---- Regresar lo que la tienda ya tenía no baja su deuda ----

    @Test
    void regresarLoQueYaTeniaNoLeDejaSaldoAFavor() {
        Sucursal norte = tienda("NTE");
        ProductoCatalogo p = nuevo("Dulce");
        admin.inventarioInicial().registrar(norte, List.of(new InventarioInicialService.Linea(p, BigDecimal.TEN, 2000,
                precio(p, 4000), null)), administrador);
        regresar(norte, p, "10");
        assertEquals(0, admin.credito().saldo(norte.id()));
    }

    @Test
    void regresarLoSurtidoSiBajaLaDeuda() {
        Sucursal norte = tienda("NTE");
        ProductoCatalogo p = dosFechas();
        recibir(surtir(norte, p, "10"));
        regresar(norte, p, "10");
        assertEquals(0, admin.credito().saldo(norte.id()));
    }

    // ---- Una comisión borrada y vuelta a hacer no se paga dos veces ----

    @Test
    void borrarUnaComisionPagadaYHacerlaOtraVezNoLaPagaDosVeces() {
        venderAyer();
        comision("Vieja", "10", 1000);
        admin.comisiones().pagar(ganadas("Vieja"), administrador);
        admin.comisiones().eliminar(regla("Vieja"), administrador);
        comision("Igual", "10", 1000);
        assertEquals(0, porPagar("Igual"));
        admin.comisiones().eliminar(regla("Igual"), administrador);
        comision("Con otro importe", "10", 1500);
        assertEquals(0, porPagar("Con otro importe"), "es como haberla editado: lo ya pagado se queda igual");
    }

    @Test
    void lasQueExistieronALaVezSiSePaganCadaUna() {
        venderAyer();
        comision("Una", "10", 1000);
        comision("Otra", "5", 750);
        admin.comisiones().pagar(ganadas("Una"), administrador);
        admin.comisiones().eliminar(regla("Una"), administrador);
        assertEquals(1500, porPagar("Otra"));
    }

    private void venderAyer() {
        vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        db.con(c -> c.createStatement().executeUpdate("UPDATE ventas SET fecha = '" + HOY.minusDays(1) + "T18:00:00.000Z'"));
    }

    private void comision(String nombre, String cada, long importe) {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.comisiones().guardar(new Regla(null, null, nombre, Tipo.POR_CANTIDAD, Medida.UNIDADES, leche.id(), null, leche.unidad(),
                new BigDecimal(cada), 0, importe, Periodo.DIARIO, null, null, null, null, true)
                .con(new Extras(null, null, null, 0, false)), administrador);
    }

    private Regla regla(String nombre) {
        return admin.comisiones().reglas().stream().filter(r -> r.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    private List<Ganada> ganadas(String nombre) {
        return admin.comisiones().calcular(HOY.minusDays(1), HOY.minusDays(1)).stream().filter(g -> nombre.equals(g.nombre())).toList();
    }

    private long porPagar(String nombre) {
        return ganadas(nombre).stream().filter(g -> !g.pagada()).mapToLong(Ganada::comisionCentavos).sum();
    }

    // ---- Ayudas ----

    private Sucursal tienda(String codigo) {
        admin.sucursales().guardar(null, codigo, "Tienda " + codigo, null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> codigo.equals(s.codigo())).findFirst().orElseThrow();
    }

    private void guardarProducto(String id, String nombre, List<Presentacion> formas) {
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Prueba", null, null, null, Unidad.PZA, false,
                Disponibilidad.REGULAR, null, formas, List.of(), new BigDecimal("1000"), null, null), id, administrador);
    }

    private ProductoCatalogo producto(String id) {
        return admin.productos().listar().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    private ProductoCatalogo nuevo(String nombre) {
        String id = Ids.nuevo();
        guardarProducto(id, nombre, List.of(new Presentacion(null, null, "Pieza", false, BigDecimal.ONE, null, true, true)));
        return producto(id);
    }

    /** En el almacén: 2 que caducan mañana y 48 que caducan en un mes. */
    private ProductoCatalogo dosFechas() {
        ProductoCatalogo p = nuevo("Crema");
        admin.compras().guardarProveedor(null, "Lala", null, null, null, null, administrador);
        comprar(p, "2", PRONTO);
        comprar(p, "48", LEJOS);
        return p;
    }

    private void comprar(ProductoCatalogo p, String cantidad, LocalDate caduca) {
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().getFirst(), null, HOY, List.of(new CompraService.Linea(
                p, null, new BigDecimal(cantidad), BigDecimal.ZERO, 1000, caduca, null)), null, administrador);
    }

    private static Map<String, Long> precio(ProductoCatalogo p, long centavos) {
        return p.presentaciones().stream().collect(Collectors.toMap(Presentacion::id, x -> centavos));
    }

    private String surtir(Sucursal destino, ProductoCatalogo p, String cantidad) {
        return admin.surtidos().registrarConOrdenes(destino, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cantidad), precio(p, 1800))), null, null, administrador, List.of(), 0, List.of(), List.of(), null)
                .resumen().id();
    }

    private void recibir(String envio) {
        admin.recepciones().recibir(Ids.nuevo(), envio, admin.recepciones().porRecibir(envio).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
    }

    private void regresar(Sucursal de, ProductoCatalogo p, String cantidad) {
        admin.devolucionesSucursal().registrar(Ids.nuevo(), de, List.of(new DevolucionSucursalService.Linea(p, new BigDecimal(cantidad),
                DevolucionService.EstadoProducto.VENDIBLE)), "No se vendió", true, administrador);
    }

    private Map<LocalDate, Long> porFecha(ProductoCatalogo p, Sucursal lugar) {
        return new TreeMap<>(admin.caducidades().listar(administrador).stream()
                .filter(e -> e.productoId().equals(p.id()) && e.lugarId().equals(lugar.id()) && e.cantidad().signum() > 0)
                .collect(Collectors.groupingBy(CaducidadService.Entrada::caduca,
                        Collectors.summingLong(e -> e.cantidad().longValue()))));
    }

    private void lote(String productoId, String cantidad, Map<String, Long> precios) {
        db.enTransaccion(c -> {
            LoteRepository lotes = new LoteRepository();
            String id = lotes.insertar(c, null, productoId, matriz.id(), "INICIAL", null, new BigDecimal(cantidad), 500, null);
            for (var e : precios.entrySet()) {
                lotes.insertarPrecio(c, id, e.getKey(), e.getValue());
            }
            new InventarioRepository().registrar(c, productoId, matriz.id(), id, "ENTRADA", new BigDecimal(cantidad), null, null, "prueba");
            return null;
        });
        try {
            Thread.sleep(2); // el orden de las entradas va por la hora
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
