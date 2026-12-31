package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.service.InventarioSucursalService.EstadoInventario;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.PuestaEnMarchaService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Asignar productos a una sucursal antes de surtirla, y saber qué le falta para empezar a vender. */
class AsignarProductosTest extends EscenarioBase {

    private Sucursal nueva(String codigo) {
        admin.sucursales().guardar(null, codigo, "Cremería " + codigo, null, null, administrador);
        return admin.sucursales().activas().stream().filter(s -> s.codigo().equals(codigo)).findFirst().orElseThrow();
    }

    private static LimitesService.Cambio con(ProductoCatalogo p, String minimo, String maximo) {
        return new LimitesService.Cambio(p, new BigDecimal(minimo), new BigDecimal(maximo));
    }

    private LimitesService.Fila en(Sucursal s, ProductoCatalogo p) {
        return admin.limites().listar(s.id()).stream().filter(f -> f.producto().id().equals(p.id()))
                .findFirst().orElseThrow();
    }

    @Test
    void unaSucursalNuevaEligeDelCatalogoLoQueVaAVenderSinEsperarASurtirla() {
        Sucursal norte = nueva("NORTE");
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        long activos = admin.productos().listar().stream().filter(ProductoCatalogo::activo).count();
        assertTrue(admin.limites().listar(norte.id()).isEmpty());
        assertEquals(activos, admin.limites().porAsignar(norte.id()).size());

        LimitesService.Guardado g = admin.limites().asignar(norte,
                List.of(con(leche, "12", "48"), con(queso, "0", "0")), administrador);
        assertTrue(g.folio().startsWith("LIM-"));
        assertEquals(1, g.ordenesGeneradas()); // el queso va sin control: se vende, pero no se pide solo

        assertEquals(2, admin.limites().listar(norte.id()).size());
        mismo("48", en(norte, leche).maximo());
        List<LimitesService.PorAsignar> quedan = admin.limites().porAsignar(norte.id());
        assertEquals(activos - 2, quedan.size());
        assertTrue(quedan.stream().noneMatch(x -> x.producto().id().equals(leche.id())));

        // El pedido sale por todo el máximo, porque todavía no tiene nada.
        OrdenRepository.Orden orden = admin.ordenes().pendientes().getFirst();
        assertEquals(norte.id(), orden.sucursalId());
        mismo("48", orden.cantidadSugerida());
    }

    @Test
    void porAsignarDiceCuantoHayEnElAlmacen() {
        Sucursal norte = nueva("NORTE");
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        BigDecimal dicho = admin.limites().porAsignar(norte.id()).stream()
                .filter(x -> x.producto().id().equals(leche.id())).findFirst().orElseThrow().enAlmacen();
        assertEquals(0, enAlmacen.compareTo(dicho));
    }

    @Test
    void unProductoSinSucursalSeSenalaHastaQueSeAsigna() {
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        String nuevo = productoNuevo("Queso de prueba");
        assertTrue(admin.limites().sinSucursal().contains(nuevo));
        assertFalse(admin.limites().sinSucursal().contains(queso.id())); // la matriz ya lo tiene

        admin.limites().asignar(matriz, List.of(con(catalogoAdmin("Queso de prueba"), "0", "0")), administrador);
        assertFalse(admin.limites().sinSucursal().contains(nuevo));
    }

    @Test
    void asignarNoPisaLoQueLaSucursalYaTenia() {
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        admin.limites().guardar(matriz, List.of(con(leche, "10", "20")), administrador);
        assertThrows(IllegalArgumentException.class,
                () -> admin.limites().asignar(matriz, List.of(con(leche, "1", "2")), administrador));
        mismo("20", en(matriz, leche).maximo());
    }

    @Test
    void asignarValidaLoMismoQueMinimosYMaximos() {
        Sucursal norte = nueva("NORTE");
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        assertThrows(IllegalArgumentException.class, () -> admin.limites().asignar(norte, List.of(), administrador));
        assertThrows(IllegalArgumentException.class,
                () -> admin.limites().asignar(norte, List.of(con(leche, "10", "5")), administrador));
        assertThrows(IllegalArgumentException.class,
                () -> admin.limites().asignar(almacen, List.of(con(leche, "1", "5")), administrador));
        assertThrows(RuntimeException.class,
                () -> admin.limites().asignar(norte, List.of(con(leche, "1", "5")), supervisor));
        assertTrue(admin.limites().listar(norte.id()).isEmpty());
    }

    @Test
    void unProductoSeAsignaAVariasSucursalesDeUnaVez() {
        Sucursal norte = nueva("NORTE");
        Sucursal sur = nueva("SUR");
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        List<LimitesService.EnSucursal> antes = admin.limites().enSucursales(leche.id());
        assertEquals(admin.sucursales().activas().size(), antes.size());
        assertTrue(antes.stream().filter(x -> x.sucursal().id().equals(matriz.id())).allMatch(LimitesService.EnSucursal::asignado));
        assertTrue(antes.stream().filter(x -> x.sucursal().id().equals(norte.id())).noneMatch(LimitesService.EnSucursal::asignado));

        LimitesService.Guardado g = admin.limites().guardarEnSucursales(leche, List.of(
                new LimitesService.CambioSucursal(norte, new BigDecimal("6"), new BigDecimal("24")),
                new LimitesService.CambioSucursal(sur, BigDecimal.ZERO, BigDecimal.ZERO)), administrador);
        assertEquals(1, g.ordenesGeneradas());
        LimitesService.EnSucursal enNorte = admin.limites().enSucursales(leche.id()).stream()
                .filter(x -> x.sucursal().id().equals(norte.id())).findFirst().orElseThrow();
        assertTrue(enNorte.asignado());
        mismo("24", enNorte.maximo());
        assertEquals(1, admin.limites().listar(sur.id()).size());
        assertThrows(RuntimeException.class, () -> admin.limites().guardarEnSucursales(leche, List.of(
                new LimitesService.CambioSucursal(norte, new BigDecimal("9"), new BigDecimal("3"))), administrador));
    }

    @Test
    void loAsignadoSinSurtirNoSaleComoAgotadoNiAvisaAlSupervisor() {
        Sucursal norte = nueva("NORTE");
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        admin.limites().asignar(norte, List.of(con(leche, "12", "48")), administrador);
        InventarioSucursalService inventario = new InventarioSucursalService(db);
        LocalDate hoy = LocalDate.now();
        var fila = inventario.listarDetallado(administrador, norte, hoy, hoy).getFirst();
        assertEquals(EstadoInventario.SIN_SURTIR, fila.estado());
        assertFalse(fila.fila().agotado());
        assertFalse(fila.fila().enMinimo());
        assertTrue(inventario.enMinimo(norte.id()).isEmpty());

        String envio = admin.surtidos().registrar(norte, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(leche,
                new BigDecimal("5"), Map.of(leche.principal().id(), 2800L, otra(leche), 32000L))), null, administrador, null)
                .resumen().id();
        assertEquals(EstadoInventario.EN_CAMINO, // todavía no llega: ni agotado ni en la tienda
                inventario.listarDetallado(administrador, norte, hoy, hoy).getFirst().estado());
        admin.recepciones().recibir(com.cremerias.puntoventa.util.Ids.nuevo(), envio,
                admin.recepciones().porRecibir(envio).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
        assertEquals(EstadoInventario.POR_REABASTECER,
                inventario.listarDetallado(administrador, norte, hoy, hoy).getFirst().estado());
        assertEquals(1, inventario.enMinimo(norte.id()).size()); // ahora sí: llegó y está bajo su mínimo
    }

    private static String otra(ProductoCatalogo p) {
        return p.presentaciones().stream().filter(x -> !x.principal()).findFirst().orElseThrow().id();
    }

    @Test
    void elPrecioDeUnProductoNuevoSaleDelMargenYDeLoQueDeVerdadSeEnvia() {
        Sucursal norte = nueva("NORTE");
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        SurtidoService.Costeo costeo = admin.surtidos().costear(leche, new BigDecimal("10"));
        assertTrue(admin.surtidos().preciosSugeridos(norte.id(), leche.id()).isEmpty()); // nunca la ha tenido
        assertTrue(admin.surtidos().preciosConMargen(norte.id(), leche, costeo).isEmpty()); // sin margen no se inventa

        admin.precios().guardarRegla(new PreciosService.DatosRegla(null, ReglaPrecio.Canal.PUBLICO,
                ReglaPrecio.Tipo.RECARGO_COSTO, new BigDecimal("50"), null, null, null, null, LocalDate.now(), null, null),
                administrador);
        Map<String, Long> precios = admin.surtidos().preciosConMargen(norte.id(), leche, costeo);
        long costo = costeo.costoUnitarioCentavos();
        assertEquals(Math.round(costo * 1.5), precios.get(leche.principal().id()));
        assertEquals(Math.round(costo * 12 * 1.5), precios.get(otra(leche)));

        // Aunque se pida más de lo que hay, el costo por pieza es el de lo que sí sale.
        SurtidoService.Costeo deMas = admin.surtidos().costear(leche, new BigDecimal("999999"));
        assertFalse(deMas.suficiente());
        assertTrue(deMas.costoUnitarioCentavos() >= costo);
        assertEquals(0, admin.surtidos().costear(leche, BigDecimal.ZERO).costoUnitarioCentavos());
    }

    @Test
    void laPuestaEnMarchaDiceQueLeFaltaACadaSucursal() {
        PuestaEnMarchaService.Estado inicial = admin.puestaEnMarcha().revisar();
        assertTrue(inicial.productos());
        assertTrue(inicial.compra());
        assertTrue(inicial.precios());
        assertTrue(inicial.completo(), () -> "La matriz de ejemplo ya vende: " + inicial);

        Sucursal norte = nueva("NORTE");
        PuestaEnMarchaService.Estado conNorte = admin.puestaEnMarcha().revisar();
        assertFalse(conNorte.completo());
        assertEquals(List.of(norte.id()), conNorte.sinPersonal().stream().map(Sucursal::id).toList());
        assertEquals(List.of(norte.id()), conNorte.sinProductos().stream().map(Sucursal::id).toList());
        assertEquals(List.of(norte.id()), conNorte.sinSurtir().stream().map(Sucursal::id).toList());

        admin.usuarios().crear("Ana Norte", "ananorte", "secreto1".toCharArray(), Rol.SUPERVISOR, norte.id(), administrador);
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        admin.limites().asignar(norte, List.of(con(leche, "2", "10")), administrador);
        PuestaEnMarchaService.Estado casi = admin.puestaEnMarcha().revisar();
        assertTrue(casi.sinPersonal().isEmpty());
        assertTrue(casi.sinProductos().isEmpty());
        assertEquals(1, casi.sinSurtir().size());

        String envio = admin.surtidos().registrar(norte, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(leche,
                new BigDecimal("5"), Map.of(leche.principal().id(), 2800L, otra(leche), 32000L))), null, administrador, null)
                .resumen().id();
        // Mandado no es recibido: la tienda todavía no puede vender y el Inicio debe decir qué sigue.
        PuestaEnMarchaService.Estado enCamino = admin.puestaEnMarcha().revisar();
        assertFalse(enCamino.completo());
        assertTrue(enCamino.sinSurtir().isEmpty());
        assertEquals(List.of(norte.id()), enCamino.sinRecibir().stream().map(Sucursal::id).toList());
        admin.recepciones().recibir(com.cremerias.puntoventa.util.Ids.nuevo(), envio, admin.recepciones().porRecibir(envio).lineas()
                .stream().map(l -> new com.cremerias.puntoventa.service.admin.RecepcionSurtidoService.LineaRecibida(
                        l.surtidoDetalleId(), l.enviada(), null, BigDecimal.ZERO)).toList(), null, administrador);
        assertTrue(admin.puestaEnMarcha().revisar().completo());
    }

    @Test
    void elProductoNuevoSePuedeSeguirTrabajandoSinBuscarlo() {
        String id = productoNuevo("Queso de prueba");
        assertEquals("Queso de prueba", catalogoAdmin("Queso de prueba").nombre());
        assertEquals(id, catalogoAdmin("Queso de prueba").id());
    }

    /** Da de alta un producto por kilo, sin decir dónde se vende; devuelve su id. */
    private String productoNuevo(String nombre) {
        String id = Ids.nuevo();
        Presentacion kilo = new Presentacion(null, null, "Kilo", true, BigDecimal.ONE, null, true, true, BigDecimal.ZERO);
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Quesos", null, null, null, Unidad.KG,
                false, Disponibilidad.REGULAR, null, List.of(kilo), List.of(), new BigDecimal("1000"), null, null),
                id, administrador);
        return id;
    }
}
