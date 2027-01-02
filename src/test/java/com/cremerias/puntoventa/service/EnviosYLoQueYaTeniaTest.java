package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.InventarioInicialService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que no llega de un envío entre tiendas, y «Lo que ya tenía» capturado en dos computadoras. */
class EnviosYLoQueYaTeniaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private Sucursal norte() {
        admin.sucursales().guardar(null, "NTE", "Cremería Norte", null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> "NTE".equals(s.codigo())).findFirst().orElseThrow();
    }

    private RecepcionSurtidoService.Diferencia mandarYQueFalten(Sucursal norte, ProductoCatalogo leche, String manda,
                                                                String llegan, boolean pasarDeuda) {
        String envio = Ids.nuevo();
        admin.traslados().enviar(envio, matriz, norte, List.of(new TrasladoService.Linea(leche, new BigDecimal(manda))),
                pasarDeuda, administrador);
        assertEquals(matriz.nombre(), admin.recepciones().tiendaQueLoMando(envio).orElseThrow());
        admin.recepciones().recibir(Ids.nuevo(), envio, List.of(new RecepcionSurtidoService.LineaRecibida(
                admin.recepciones().porRecibir(envio).lineas().getFirst().surtidoDetalleId(), new BigDecimal(llegan))), null,
                administrador);
        return admin.recepciones().diferencias(true, administrador).getFirst();
    }

    private void surtirYRecibir(ProductoCatalogo leche, String cuanto) {
        var s = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(leche,
                new BigDecimal(cuanto), leche.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 5000L)))), null,
                administrador, null);
        admin.recepciones().recibir(Ids.nuevo(), s.resumen().id(), admin.recepciones().porRecibir(s.resumen().id()).lineas()
                .stream().map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null,
                administrador);
    }

    @Test
    void unEnvioMalCapturadoSeCorrigeYVuelveASalirDeLaTiendaNoDelAlmacen() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        surtirYRecibir(leche, "10");
        BigDecimal enMatriz = existencia(leche.id(), matriz.id());
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        long debeMatriz = admin.credito().saldo(matriz.id());
        String mal = Ids.nuevo();
        admin.traslados().enviar(mal, matriz, norte, List.of(new TrasladoService.Linea(leche, new BigDecimal("6"))), true, administrador);

        admin.recepciones().cancelar(Ids.nuevo(), mal, "Se capturó mal", administrador);
        assertEquals(0, enMatriz.compareTo(existencia(leche.id(), matriz.id())));
        assertEquals(debeMatriz, admin.credito().saldo(matriz.id()));
        assertEquals(0, admin.credito().saldo(norte.id()));
        // Cancelado todavía se sabe de qué tienda salió y qué llevaba.
        assertEquals(matriz.id(), admin.recepciones().idDeLaQueLoMando(mal).orElseThrow());
        assertEquals(0, new BigDecimal("6").compareTo(admin.surtidos().cantidades(mal).getFirst().cantidad()));

        admin.traslados().enviar(Ids.nuevo(), matriz, norte, List.of(new TrasladoService.Linea(leche, new BigDecimal("4"))), true,
                administrador);
        assertEquals(0, enMatriz.subtract(new BigDecimal("4")).compareTo(existencia(leche.id(), matriz.id())));
        assertEquals(0, enAlmacen.compareTo(existencia(leche.id(), almacen.id())));
        assertEquals(debeMatriz, admin.credito().saldo(matriz.id()) + admin.credito().saldo(norte.id()));
    }

    @Test
    void loQueNoLlegoDeUnEnvioRegresaALaTiendaQueLoMandoConSuDeuda() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        surtirYRecibir(leche, "10");
        BigDecimal enMatriz = existencia(leche.id(), matriz.id());
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        long deudas = admin.credito().saldo(matriz.id()) + admin.credito().saldo(norte.id());

        // Todo lo que tiene, así sale de varias entradas.
        String todo = enMatriz.toPlainString();
        var dif = mandarYQueFalten(norte, leche, todo, enMatriz.subtract(new BigDecimal("7")).toPlainString(), true);
        admin.recepciones().aclarar(Ids.nuevo(), dif, RecepcionSurtidoService.Decision.REINGRESO_ALMACEN, true, null, administrador);

        mismo("7", existencia(leche.id(), matriz.id()));
        mismo(enMatriz.subtract(new BigDecimal("7")).toPlainString(), existencia(leche.id(), norte.id()));
        mismo(enAlmacen.toPlainString(), existencia(leche.id(), almacen.id()));
        assertEquals(deudas, admin.credito().saldo(matriz.id()) + admin.credito().saldo(norte.id()), "nadie deja de deber");
        assertTrue(admin.recepciones().diferencias(true, administrador).isEmpty());
        assertEquals("0", consultar("""
                SELECT COUNT(*) FROM (SELECT m.lote_id FROM movimientos_inventario m JOIN lotes l ON l.id = m.lote_id
                GROUP BY m.lote_id HAVING SUM(m.cantidad) > l.cantidad_inicial + 0.0005 OR SUM(m.cantidad) < -0.0005)"""),
                "ninguna entrada queda con más de lo que entró");
        assertEquals("1", consultar("SELECT COUNT(*) FROM bitacora WHERE accion = 'ACLARACION_SURTIDO' AND descripcion LIKE '%regresó a "
                + matriz.nombre() + "%'"));
    }

    @Test
    void sinPasarLaDeudaSoloRegresaLaMercancia() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        BigDecimal enMatriz = existencia(leche.id(), matriz.id());
        long debe = admin.credito().saldo(matriz.id());
        var dif = mandarYQueFalten(norte, leche, "5", "3", false);
        admin.recepciones().aclarar(Ids.nuevo(), dif, RecepcionSurtidoService.Decision.REINGRESO_ALMACEN, true, null, administrador);
        mismo(enMatriz.subtract(new BigDecimal("3")).toPlainString(), existencia(leche.id(), matriz.id()));
        assertEquals(debe, admin.credito().saldo(matriz.id()));
        assertEquals(0, admin.credito().saldo(norte.id()));
    }

    @Test
    void siSePerdioNoRegresaANinguna() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        BigDecimal enMatriz = existencia(leche.id(), matriz.id());
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        var dif = mandarYQueFalten(norte, leche, "5", "3", false);
        admin.recepciones().aclarar(Ids.nuevo(), dif, RecepcionSurtidoService.Decision.PERDIDA, true, null, administrador);
        mismo(enMatriz.subtract(new BigDecimal("5")).toPlainString(), existencia(leche.id(), matriz.id()));
        mismo(enAlmacen.toPlainString(), existencia(leche.id(), almacen.id()));
    }

    @Test
    void siOtraComputadoraCapturoOtraCantidadSeAvisaHastaContarlo() {
        String lote = consultar("SELECT id FROM lotes WHERE sucursal_id = '" + matriz.id() + "' LIMIT 1");
        BigDecimal cantidad = new BigDecimal(consultar("SELECT cantidad_inicial FROM lotes WHERE id = '" + lote + "'"));
        long costo = Long.parseLong(consultar("SELECT costo_unitario_centavos FROM lotes WHERE id = '" + lote + "'"));
        assertNull(db.con(c -> InventarioInicialService.distinto(c, lote, cantidad, costo)), "lo mismo no es noticia");
        assertNull(db.con(c -> InventarioInicialService.distinto(c, Ids.nuevo(), cantidad, costo)), "aquí no se había capturado");
        db.enTransaccion(c -> {
            InventarioInicialService.anotar(c, InventarioInicialService.distinto(c, lote, cantidad.add(BigDecimal.TWO), costo + 100));
            return null;
        });
        var aviso = admin.inventarioInicial().porRevisar();
        assertEquals(1, aviso.size());
        assertTrue(aviso.getFirst().detalle().contains("Aquí se había puesto"), aviso.getFirst().detalle());
        db.enTransaccion(c -> c.createStatement().executeUpdate("INSERT INTO bitacora (id, folio, fecha, accion, entidad, descripcion)"
                + " VALUES ('x', 'CON-X', '2099-01-01T00:00:00.000Z', 'CONTEO', 'conteo:" + matriz.id() + "', 'Conteo')"));
        assertTrue(admin.inventarioInicial().porRevisar().isEmpty());
    }
}
