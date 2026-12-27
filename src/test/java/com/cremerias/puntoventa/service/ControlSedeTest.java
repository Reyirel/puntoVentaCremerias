package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.service.admin.ComisionService;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.ControlService;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.Reparto;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Lo que la sede revisa: entregas que no cuadran, lo que sobra, el reparto, proveedores, pagos, horarios y envíos. */
class ControlSedeTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private Sucursal norte() {
        admin.sucursales().guardar(null, "NTE", "Cremería Norte", null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> "NTE".equals(s.codigo())).findFirst().orElseThrow();
    }

    private SurtidoService.Linea linea(ProductoCatalogo p, String cantidad) {
        return new SurtidoService.Linea(p, new BigDecimal(cantidad),
                p.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 5000L)));
    }

    private String surtir(ProductoCatalogo p, String cantidad, long envio) {
        return admin.surtidos().registrarConOrdenes(matriz, SurtidoService.FormaPago.CREDITO, List.of(linea(p, cantidad)), null,
                new LlegadaSurtidoService.Encargados("Rosa", "Toño"), administrador, List.of(), envio).resumen().id();
    }

    @Test
    void repartirNuncaPasaDeLoQueHayNiDeLoQuePiden() {
        Map<String, BigDecimal> r = Reparto.entre(Unidad.PZA, new BigDecimal("10"), List.of(
                new Reparto.Pide("a", new BigDecimal("12"), new BigDecimal("3")),
                new Reparto.Pide("b", new BigDecimal("6"), BigDecimal.ZERO),
                new Reparto.Pide("c", new BigDecimal("2"), new BigDecimal("1"))));
        mismo("6", r.get("a"));
        mismo("3", r.get("b"));
        mismo("1", r.get("c"));
        // La pieza que no se puede partir es para quien menos tiene.
        r = Reparto.entre(Unidad.PZA, BigDecimal.ONE, List.of(new Reparto.Pide("a", BigDecimal.TEN, BigDecimal.TEN),
                new Reparto.Pide("b", BigDecimal.TEN, BigDecimal.ONE)));
        mismo("0", r.get("a"));
        mismo("1", r.get("b"));
        r = Reparto.entre(Unidad.KG, BigDecimal.ONE, List.of(new Reparto.Pide("a", BigDecimal.TEN, BigDecimal.ZERO),
                new Reparto.Pide("b", BigDecimal.TEN, BigDecimal.ZERO), new Reparto.Pide("c", BigDecimal.TEN, BigDecimal.ZERO)));
        mismo("1", r.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        r = Reparto.entre(Unidad.PZA, BigDecimal.TEN, List.of(new Reparto.Pide("a", BigDecimal.TWO, BigDecimal.ZERO)));
        mismo("2", r.get("a"));
        r = Reparto.entre(Unidad.PZA, new BigDecimal("-3"), List.of(new Reparto.Pide("a", BigDecimal.TWO, BigDecimal.ZERO)));
        mismo("0", r.get("a"));
    }

    @Test
    void elEnvioSeSumaAlCostoEnLaTiendaYNoALaDeuda() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        String sin = surtir(leche, "10", 0);
        String con = surtir(leche, "10", 5000);
        String costo = "SELECT costo_unitario_centavos FROM lotes WHERE origen = 'SURTIDO' AND referencia_id = '%s'";
        assertEquals(numero(costo.formatted(sin)) + 500, numero(costo.formatted(con)));
        String total = "SELECT total_interno_centavos FROM surtidos WHERE id = '%s'";
        assertEquals(numero(total.formatted(sin)), numero(total.formatted(con)));
        assertEquals("Envío $50.00 (no se le cobra a la tienda)", consultar("SELECT notas FROM surtidos WHERE id = '" + con + "'"));
        assertThrows(IllegalArgumentException.class, () -> surtir(leche, "1", -1));
    }

    @Test
    void loQueRegresaAlAlmacenNoTraeElCostoDelEnvio() {
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        String sin = surtir(queso, "10", 0);
        long costo = numero("SELECT costo_unitario_centavos FROM lotes WHERE referencia_id = '" + sin + "'");
        var primero = admin.recepciones().porRecibir(sin).lineas().getFirst();
        admin.recepciones().recibir(Ids.nuevo(), sin, List.of(new RecepcionSurtidoService.LineaRecibida(
                primero.surtidoDetalleId(), primero.enviada())), null, supervisor);
        String con = surtir(queso, "10", 5000);
        var l = admin.recepciones().porRecibir(con).lineas().getFirst();
        admin.recepciones().recibir(Ids.nuevo(), con, List.of(new RecepcionSurtidoService.LineaRecibida(
                l.surtidoDetalleId(), new BigDecimal("8"))), null, supervisor);
        admin.recepciones().aclarar(Ids.nuevo(), admin.recepciones().diferencias(true, administrador).getFirst(),
                RecepcionSurtidoService.Decision.REINGRESO_ALMACEN, false, null, administrador);
        assertEquals(costo, numero("SELECT costo_unitario_centavos FROM lotes WHERE sucursal_id = '" + almacen.id()
                + "' ORDER BY rowid DESC LIMIT 1"));
        // Se regresa todo: también lo que venía con envío entra al almacén con lo que costó la mercancía.
        String id = Ids.nuevo();
        BigDecimal todo = existencia(queso.id(), matriz.id());
        admin.devolucionesSucursal().registrar(id, matriz, List.of(new com.cremerias.puntoventa.service.admin
                .DevolucionSucursalService.Linea(queso, todo, EstadoProducto.VENDIBLE)), "Sobró", false, administrador);
        long esperado = numero("SELECT ROUND(SUM(-m.cantidad * COALESCE(d.costo_total_centavos / d.cantidad, "
                + "l.costo_unitario_centavos)) / SUM(-m.cantidad)) FROM movimientos_inventario m JOIN lotes l ON l.id = m.lote_id "
                + "LEFT JOIN surtido_detalle d ON d.lote_destino_id = l.id WHERE m.referencia_id = '" + id + "' AND m.cantidad < 0");
        assertEquals(esperado, numero("SELECT costo_unitario_centavos FROM lotes WHERE referencia_id = '" + id + "'"), 1);
    }

    @Test
    void siSoloSeMandaUnaParteLoQueFaltaSeVuelveAPedir() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.limites().guardar(norte, List.of(new LimitesService.Cambio(leche, new BigDecimal("5"), new BigDecimal("20"))),
                administrador);
        OrdenRepository.Orden orden = suya(norte);
        mismo("20", orden.cantidadSugerida());
        admin.surtidos().registrarConOrdenes(norte, SurtidoService.FormaPago.EFECTIVO, List.of(linea(leche, "4")), null, null,
                administrador, List.of(orden.id()));
        OrdenRepository.Orden otra = suya(norte);
        assertNotEquals(orden.id(), otra.id());
        mismo("16", otra.cantidadSugerida());
        // Con lo suficiente para pasar de su mínimo ya no se pide.
        admin.surtidos().registrarConOrdenes(norte, SurtidoService.FormaPago.EFECTIVO, List.of(linea(leche, "10")), null, null,
                administrador, List.of(otra.id()));
        assertTrue(admin.ordenes().pendientes().stream().noneMatch(o -> o.sucursalId().equals(norte.id())));
    }

    private OrdenRepository.Orden suya(Sucursal s) {
        return admin.ordenes().pendientes().stream().filter(o -> o.sucursalId().equals(s.id())).findFirst().orElseThrow();
    }

    @Test
    void unaTiendaDeshabilitadaNoApartaMercancia() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.limites().guardar(norte, List.of(new LimitesService.Cambio(leche, BigDecimal.ONE, BigDecimal.TEN)), administrador);
        String id = suya(norte).id();
        assertTrue(admin.control().reparto(Map.of(leche.id(), BigDecimal.TEN)).containsKey(id));
        db.con(c -> c.createStatement().execute("UPDATE sucursales SET activo = 0 WHERE id = '" + norte.id() + "'"));
        assertFalse(admin.control().reparto(Map.of(leche.id(), BigDecimal.TEN)).containsKey(id));
    }

    @Test
    void loQueNoCuadroDiceQuienLoPreparoYQuienLoLlevo() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        String surtido = surtir(leche, "10", 0);
        var l = admin.recepciones().porRecibir(surtido).lineas().getFirst();
        admin.recepciones().recibir(Ids.nuevo(), surtido, List.of(new RecepcionSurtidoService.LineaRecibida(
                l.surtidoDetalleId(), new BigDecimal("7"))), null, List.of(new LlegadaSurtidoService.DeMas(
                catalogoAdmin("Queso Oaxaca").id(), BigDecimal.ONE)), List.of(), supervisor);
        LocalDate hoy = LocalDate.now();
        var lista = admin.control().noCuadro(administrador, hoy, hoy);
        assertEquals(2, lista.size());
        var falto = lista.stream().filter(x -> x.que() == ControlService.Que.FALTO).findFirst().orElseThrow();
        mismo("3", falto.cantidad());
        assertEquals("Rosa", falto.preparo());
        assertEquals("Toño", falto.llevo());
        assertTrue(falto.costoCentavos() > 0);
        assertNull(falto.decision());
        assertTrue(lista.stream().anyMatch(x -> x.que() == ControlService.Que.NO_VENIA && x.costoCentavos() == 0));
        assertTrue(admin.control().noCuadro(administrador, hoy.minusDays(9), hoy.minusDays(1)).isEmpty());
        assertThrows(RuntimeException.class, () -> admin.control().noCuadro(supervisor, hoy, hoy));

        admin.recepciones().aclarar(Ids.nuevo(), admin.recepciones().diferencias(true, administrador).getFirst(),
                RecepcionSurtidoService.Decision.PERDIDA, false, null, administrador);
        assertTrue(admin.control().noCuadro(administrador, hoy, hoy).stream()
                .anyMatch(x -> "Pérdida en el traslado".equals(x.decision())));
    }

    @Test
    void loQueSobraSeProponeALaTiendaQueLeFalta() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        BigDecimal hay = existencia(leche.id(), matriz.id());
        BigDecimal maximo = hay.subtract(new BigDecimal("5"));
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(leche, BigDecimal.ONE, maximo)), administrador);
        var sobra = admin.control().deSobra(administrador).stream().filter(x -> x.productoId().equals(leche.id())).findFirst().orElseThrow();
        mismo("5", sobra.sobra());
        assertNull(sobra.destinoId(), "a la otra tienda no se le ha puesto cuánto vende");

        admin.limites().guardar(norte, List.of(new LimitesService.Cambio(leche, BigDecimal.ONE, new BigDecimal("3"))), administrador);
        sobra = admin.control().deSobra(administrador).stream().filter(x -> x.productoId().equals(leche.id())).findFirst().orElseThrow();
        assertEquals(norte.id(), sobra.destinoId());
        mismo("3", sobra.mandar());

        // Norte ya pidió: si el almacén no tiene, no le toca nada.
        OrdenRepository.Orden orden = admin.ordenes().pendientes().stream()
                .filter(o -> o.sucursalId().equals(norte.id())).findFirst().orElseThrow();
        mismo("0", admin.control().reparto(Map.of()).get(orden.id()));
        mismo("2", admin.control().reparto(Map.of(leche.id(), BigDecimal.TWO)).get(orden.id()));
        assertThrows(RuntimeException.class, () -> admin.control().deSobra(supervisor));
    }

    @Test
    void comparaLoUltimoQueCobroCadaProveedorYaConLoRegalado() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        for (String nombre : List.of("Caro", "Barato")) {
            admin.compras().guardarProveedor(null, nombre, null, null, null, null, administrador);
        }
        Map<String, CompraService.Proveedor> p = admin.compras().proveedores().stream()
                .collect(Collectors.toMap(CompraService.Proveedor::nombre, x -> x));
        comprar(p.get("Barato"), leche, "10", "2", 2400);
        assertTrue(admin.control().proveedores(administrador).isEmpty(), "con uno solo no hay qué comparar");
        comprar(p.get("Caro"), leche, "10", "0", 2300);
        var c = admin.control().proveedores(administrador).getFirst();
        assertEquals("Barato", c.mejor().proveedor());
        assertEquals(2000, c.mejor().costoCentavos()); // 10 pagadas y 2 regaladas
        assertEquals("Caro", c.ultima().proveedor());
        assertEquals(300, c.deMas());
        assertThrows(RuntimeException.class, () -> admin.control().proveedores(supervisor));
    }

    private void comprar(CompraService.Proveedor proveedor, ProductoCatalogo producto, String pagadas, String regaladas, long costo) {
        admin.compras().registrar(Ids.nuevo(), proveedor, null, LocalDate.now(), List.of(new CompraService.Linea(producto, null,
                new BigDecimal(pagadas), new BigDecimal(regaladas), costo)), null, administrador);
    }

    @Test
    void comparaElSueldoConUnaParteDeLaGanancia() {
        db.con(c -> c.createStatement().execute("UPDATE lotes SET costo_unitario_centavos = 1000"));
        var ticket = vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        db.con(c -> c.createStatement().execute("INSERT INTO nomina_semanal (id, sucursal_id, usuario_id, semana_inicio, "
                + "salario_centavos, comida_centavos, creado_en, actualizado_en) VALUES ('" + Ids.nuevo() + "', '" + matriz.id()
                + "', '" + cajero.usuario().id() + "', '" + YearMonth.now().atDay(1) + "', 150000, 10000, 'x', 'x')"));
        ComisionService.Pago pago = admin.comisiones().compararPagos(YearMonth.now(), administrador).getFirst();
        assertEquals(ticket.totalCentavos(), pago.vendio());
        assertEquals(ticket.totalCentavos() - 10_000, pago.ganancia());
        assertEquals(160_000, pago.sueldo());
        assertEquals(160_000, pago.total());
        assertEquals(Math.round(pago.ganancia() * 0.05), pago.conPorcentaje(new BigDecimal("5")));
        assertThrows(RuntimeException.class, () -> admin.comisiones().compararPagos(YearMonth.now(), supervisor));
    }

    @Test
    void unHorarioSePoneATodaLaSucursal() {
        List<Usuario> dos = List.of(cajero.usuario(), supervisor);
        List<HorarioDia> semana = Arrays.stream(DayOfWeek.values())
                .map(d -> new HorarioDia(d, true, LocalTime.of(8, 0), LocalTime.of(20, 0), null, null)).toList();
        auth.accesos().guardarHorario(dos, semana, administrador);
        for (Usuario u : dos) {
            assertEquals(LocalTime.of(8, 0), auth.accesos().horario(u.id()).get(DayOfWeek.MONDAY).entrada());
        }
        assertEquals(2, numero("SELECT COUNT(*) FROM bitacora WHERE accion = 'HORARIO_ACTUALIZADO'"));
    }
}
