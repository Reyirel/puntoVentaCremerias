package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.CaducidadService.Entrada;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.PaqueteService.Parte;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** La fecha de caducidad sigue a la mercancía, la clave del SAT llega de la factura y los paquetes se arman. */
class CaducidadYPaquetesTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private static final String QUESO = "Queso Oaxaca";
    private static final String REFRESCO = "Refresco de cola 600 ml";
    private final LocalDate hoy = LocalDate.now();

    /** Deja el almacén sin nada de ese producto y compra lo pedido. */
    private void comprar(String producto, String cantidad, long costo, LocalDate caduca, String sat) {
        if (admin.compras().proveedores().isEmpty()) {
            admin.compras().guardarProveedor(null, "Lácteos del Valle", null, null, null, null, administrador);
        }
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().getFirst(), null, hoy, List.of(
                new CompraService.Linea(catalogoAdmin(producto), null, new BigDecimal(cantidad), BigDecimal.ZERO, costo, caduca,
                        sat)), null, administrador);
    }

    private void vaciarAlmacen() {
        Candados.sin(db, c -> c.createStatement().executeUpdate(
                "DELETE FROM movimientos_inventario WHERE sucursal_id = '" + almacen.id() + "'"));
    }

    private List<Entrada> de(String producto, String lugarId) {
        return admin.caducidades().listar(administrador).stream()
                .filter(e -> e.producto().equals(producto) && e.lugarId().equals(lugarId)).toList();
    }

    @Test
    void laFechaSigueALaMercanciaHastaLaTiendaYDeRegreso() {
        vaciarAlmacen();
        comprar(LECHE, "10", 2000, hoy.plusDays(20), null);
        comprar(LECHE, "10", 2000, hoy.plusDays(5), null);
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        var precios = leche.presentaciones().stream().collect(Collectors.toMap(p -> p.id(), p -> 3000L));
        admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO, List.of(
                new SurtidoService.Linea(leche, new BigDecimal("12"), precios)), null, administrador, null);

        // Llevaba de las dos entradas: vale la fecha más próxima.
        assertTrue(de(LECHE, matriz.id()).stream().anyMatch(e -> hoy.plusDays(5).equals(e.caduca())));
        Entrada queda = de(LECHE, almacen.id()).getFirst();
        mismo("8", queda.cantidad());
        assertEquals(hoy.plusDays(5), queda.caduca());
        assertEquals(5, queda.dias(hoy));
        assertEquals(2, admin.caducidades().porCaducar(administrador, hoy, 7));
        assertEquals(0, admin.caducidades().porCaducar(administrador, hoy, 4));

        admin.caducidades().poner(administrador, queda.loteId(), null);
        assertNull(de(LECHE, almacen.id()).getFirst().caduca());
        assertThrows(RuntimeException.class, () -> admin.caducidades().poner(supervisor, queda.loteId(), hoy));
        assertThrows(RuntimeException.class, () -> admin.caducidades().listar(supervisor));
    }

    /** Pasó el tiempo: la entrada que caducaba mañana ya caducó. */
    private void yaCaduco(String producto) {
        Entrada e = de(producto, almacen.id()).stream().filter(x -> hoy.plusDays(1).equals(x.caduca())).findFirst().orElseThrow();
        admin.caducidades().poner(administrador, e.loteId(), hoy.minusDays(1));
    }

    private void convertir(ProductoCatalogo origen, String cantidad, ProductoCatalogo destino, String piezas) {
        new TransformacionService(db, dispositivo).registrar(Ids.nuevo(), almacen, origen, new BigDecimal(cantidad), destino,
                new BigDecimal(piezas), new BigDecimal("0.250"), null, null, administrador);
    }

    @Test
    void ajustarPorCaducidadSacaLoCaducadoYNoLoBueno() {
        vaciarAlmacen();
        comprar(LECHE, "10", 2000, hoy.plusDays(20), null);
        comprar(LECHE, "5", 3000, hoy.plusDays(1), null);
        yaCaduco(LECHE);
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        AjusteService ajustes = new AjusteService(db, dispositivo);

        ajustes.registrar(Ids.nuevo(), almacen, leche, AjusteService.Motivo.CADUCIDAD, new BigDecimal("-5"), null, null, null,
                administrador);
        List<Entrada> queda = de(LECHE, almacen.id());
        assertEquals(1, queda.size());
        mismo("10", queda.getFirst().cantidad());
        assertEquals(hoy.plusDays(20), queda.getFirst().caduca(), "lo bueno se queda");
        assertEquals(-15000, ajustes.listar(almacen.id(), hoy, hoy, administrador).getFirst().costoCentavos(), "cuesta lo que costó lo caducado");

        // Sin nada caducado (o sin fecha anotada) también se puede.
        ajustes.registrar(Ids.nuevo(), almacen, leche, AjusteService.Motivo.CADUCIDAD, new BigDecimal("-2"), null, null, null,
                administrador);
        mismo("8", de(LECHE, almacen.id()).getFirst().cantidad());
    }

    @Test
    void convertirNoUsaLoCaducado() {
        vaciarAlmacen();
        comprar(QUESO, "1", 10000, hoy.plusDays(1), null);
        yaCaduco(QUESO);
        comprar(QUESO, "9", 12000, hoy.plusDays(15), null);
        ProductoCatalogo queso = catalogoAdmin(QUESO);
        ProductoCatalogo paquete = catalogoAdmin(REFRESCO);

        convertir(queso, "5", paquete, "20");
        Entrada nuevo = de(REFRESCO, almacen.id()).getFirst();
        mismo("20", nuevo.cantidad());
        assertEquals(hoy.plusDays(15), nuevo.caduca(), "lo nuevo no nace caducado");
        assertEquals(60000, nuevo.costoCentavos());
        mismo("5", existencia(queso.id(), almacen.id()));

        // Quedan 4 kg buenos y 1 caducado: 5 no alcanzan, y se dice por qué.
        var error = assertThrows(IllegalStateException.class, () -> convertir(queso, "5", paquete, "20"));
        assertTrue(error.getMessage().contains("Lo que ya caducó ("), error.getMessage());
        mismo("5", existencia(queso.id(), almacen.id()));
    }

    @Test
    void laClaveDelSatLlegaDeLaFacturaSinCambiarLaQueYaEstaba() {
        String leche = catalogoAdmin(LECHE).id();
        comprar(LECHE, "1", 2000, null, "01010101");
        assertTrue(admin.clavesSat().de(leche).isEmpty(), "la genérica no dice nada");
        comprar(LECHE, "1", 2000, null, "50131701");
        assertEquals("50131701", admin.clavesSat().de(leche).orElseThrow());
        comprar(LECHE, "1", 2000, null, "50131801");
        assertEquals("50131701", admin.clavesSat().de(leche).orElseThrow());

        assertThrows(IllegalArgumentException.class, () -> admin.clavesSat().guardar(administrador, leche, "123"));
        assertThrows(RuntimeException.class, () -> admin.clavesSat().guardar(supervisor, leche, "50131801"));
        admin.clavesSat().guardar(administrador, leche, " ");
        assertTrue(admin.clavesSat().de(leche).isEmpty());
    }

    @Test
    void alArmarSaleLoQueLlevaYEntraElPaqueteConSuCosto() {
        vaciarAlmacen();
        String paquete = catalogoAdmin(REFRESCO).id();
        String leche = catalogoAdmin(LECHE).id();
        String queso = catalogoAdmin(QUESO).id();
        comprar(LECHE, "10", 2000, hoy.plusDays(9), null);
        comprar(QUESO, "1", 10000, hoy.plusDays(3), null);
        admin.paquetes().guardar(administrador, paquete, List.of(new Parte(leche, new BigDecimal("2")),
                new Parte(queso, new BigDecimal("0.250"))));

        var p = admin.paquetes().listar(administrador).getFirst();
        assertEquals(4, p.alcanza()); // el kilo de queso da para cuatro, la leche para cinco
        String id = Ids.nuevo();
        String folio = admin.paquetes().armar(administrador, id, paquete, 3);
        assertEquals(folio, admin.paquetes().armar(administrador, id, paquete, 3), "repetirlo no arma otra vez");

        mismo("4", existencia(leche, almacen.id()));
        mismo("0.25", existencia(queso, almacen.id()));
        mismo("3", existencia(paquete, almacen.id()));
        Entrada armado = de(REFRESCO, almacen.id()).getFirst();
        assertEquals(3 * (2 * 2000 + 2500), armado.costoCentavos());
        assertEquals(hoy.plusDays(3), armado.caduca(), "caduca con lo primero que caduque");

        // Si no alcanza no se mueve nada.
        assertThrows(RuntimeException.class, () -> admin.paquetes().armar(administrador, Ids.nuevo(), paquete, 2));
        mismo("4", existencia(leche, almacen.id()));
        assertThrows(RuntimeException.class, () -> admin.paquetes().armar(supervisor, Ids.nuevo(), paquete, 1));

        // Se armaron de más: se desarma y todo vuelve a su lugar.
        var ultimo = admin.paquetes().ultimoArmado(administrador, paquete).orElseThrow();
        assertEquals(3, ultimo.cuantos());
        admin.paquetes().desarmar(administrador, p, ultimo);
        mismo("10", existencia(leche, almacen.id()));
        mismo("1", existencia(queso, almacen.id()));
        mismo("0", existencia(paquete, almacen.id()));
        assertTrue(admin.paquetes().ultimoArmado(administrador, paquete).isEmpty());
        assertThrows(IllegalStateException.class, () -> admin.paquetes().desarmar(administrador, p, ultimo));
    }

    @Test
    void unPaqueteSePuedeCambiarYQuitarPeroNoLlevarOtroPaquete() {
        String paquete = catalogoAdmin(REFRESCO).id();
        String leche = catalogoAdmin(LECHE).id();
        String queso = catalogoAdmin(QUESO).id();
        var servicio = admin.paquetes();
        assertThrows(IllegalArgumentException.class, () -> servicio.guardar(administrador, paquete, List.of()));
        assertThrows(IllegalArgumentException.class, () -> servicio.guardar(administrador, paquete,
                List.of(new Parte(paquete, BigDecimal.ONE))));
        assertThrows(IllegalArgumentException.class, () -> servicio.guardar(administrador, queso,
                List.of(new Parte(leche, BigDecimal.ONE))), "se vende por kilo");
        assertThrows(IllegalArgumentException.class, () -> servicio.guardar(administrador, paquete,
                List.of(new Parte(leche, new BigDecimal("1.5")))));

        servicio.guardar(administrador, paquete, List.of(new Parte(leche, BigDecimal.ONE)));
        servicio.guardar(administrador, paquete, List.of(new Parte(queso, BigDecimal.ONE)));
        servicio.guardar(administrador, paquete, List.of(new Parte(leche, BigDecimal.TWO)));
        var p = servicio.listar(administrador).getFirst();
        assertEquals(1, p.componentes().size());
        mismo("2", p.componentes().getFirst().cantidad());
        assertThrows(IllegalArgumentException.class, () -> servicio.guardar(administrador, leche,
                List.of(new Parte(queso, BigDecimal.ONE))), "ya va dentro de otro");
        servicio.quitar(administrador, paquete);
        assertTrue(servicio.listar(administrador).isEmpty());
    }

    /** Al crear un paquete nuevo no se pregunta cuánto pesa: es lo que suma todo lo que lleva. */
    @Test
    void loQuePesaUnPaqueteEsLoQueSumaTodoLoQueLleva() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        ProductoCatalogo queso = catalogoAdmin(QUESO);
        BigDecimal esperado = leche.gramajeGramos().multiply(BigDecimal.TWO).add(new BigDecimal("250"));
        mismo(esperado.toPlainString(), com.cremerias.puntoventa.service.admin.PaqueteService.peso(List.of(
                new Parte(leche.id(), BigDecimal.TWO), new Parte(queso.id(), new BigDecimal("0.250"))), List.of(leche, queso)));
        assertThrows(IllegalArgumentException.class, () -> com.cremerias.puntoventa.service.admin.PaqueteService.peso(
                List.of(new Parte(leche.id(), BigDecimal.ONE)), List.of(queso)));
    }
}
