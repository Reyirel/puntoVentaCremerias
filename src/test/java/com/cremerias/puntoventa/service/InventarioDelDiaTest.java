package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.ConteoService;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.util.Ids;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pedidos de temporada, qué contar hoy y mandar de una tienda a otra. */
class InventarioDelDiaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private Sucursal norte() {
        admin.sucursales().guardar(null, "NTE", "Cremería Norte", null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> "NTE".equals(s.codigo())).findFirst().orElseThrow();
    }

    private void temporada(ProductoCatalogo p, LocalDate desde, LocalDate fin) {
        db.con(c -> c.createStatement().execute("UPDATE productos SET disponibilidad = 'TEMPORADA', temporada_desde = '"
                + desde + "', temporada_fin = '" + fin + "' WHERE id = '" + p.id() + "'"));
    }

    private void ponerMinimo(ProductoCatalogo p) {
        BigDecimal hay = existencia(p.id(), matriz.id());
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(p, hay.add(BigDecimal.ONE), hay.add(BigDecimal.TEN))),
                administrador);
    }

    @Test
    void loQueNoEsDeTemporadaNoSePideSolo() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        LocalDate hoy = LocalDate.now();
        temporada(leche, hoy.minusDays(60), hoy.minusDays(1));
        ponerMinimo(leche);
        assertEquals(0, numero("SELECT COUNT(*) FROM ordenes_reabastecimiento"));

        temporada(leche, hoy.minusDays(5), hoy);
        ponerMinimo(leche);
        assertEquals(1, admin.ordenes().contarPendientes(), "el último día todavía se pide");
    }

    @Test
    void elPedidoDeUnProductoDeshabilitadoSeEscondeYRegresaConEl() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        ponerMinimo(leche);
        assertEquals(1, admin.ordenes().pendientes().size());
        db.con(c -> c.createStatement().execute("UPDATE productos SET activo = 0 WHERE id = '" + leche.id() + "'"));
        assertEquals(0, admin.ordenes().contarPendientes());
        assertTrue(admin.ordenes().pendientes().isEmpty());
        db.con(c -> c.createStatement().execute("UPDATE productos SET activo = 1 WHERE id = '" + leche.id() + "'"));
        assertEquals(1, admin.ordenes().pendientes().size());
    }

    /** Una caja sin internet vendió antes del conteo y subió después: esa mercancía no es faltante. */
    @Test
    void loQueOtraCajaVendioAntesDeContarYLlegoTardeNoEsFaltante() {
        String leche = catalogoAdmin(LECHE).id();
        ConteoService.Momento m = admin.conteos().momento();
        mismo("0", admin.conteos().llegoTarde(leche, matriz.id(), m));
        llega(leche, "z1", -2, m.cuando().minusSeconds(600), "VENTA");
        llega(leche, "z2", -1, m.cuando().plusSeconds(60), "VENTA");
        llega(leche, "z3", 5, m.cuando().minusSeconds(600), "SURTIDO_ENTRADA");
        mismo("-2", admin.conteos().llegoTarde(leche, matriz.id(), m));
        mismo("0", admin.conteos().llegoTarde(leche, matriz.id(),
                new ConteoService.Momento(m.cuando(), admin.conteos().momento().ultimo())));
    }

    private void llega(String producto, String id, int cantidad, java.time.Instant cuando, String tipo) {
        db.con(c -> c.createStatement().execute("INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, tipo, "
                + "cantidad, fecha) VALUES ('" + id + "', '" + producto + "', '" + matriz.id() + "', '" + tipo + "', "
                + cantidad + ", '" + com.cremerias.puntoventa.util.Tiempo.formatear(cuando) + "')"));
    }

    @Test
    void cadaDiaTocanDiezYLoContadoNoVuelveASalir() {
        vender(caja.abrir(cajero, 0), articulo(LECHE), "5");
        List<ConteoService.PorContar> lista = admin.conteos().deHoy(matriz, administrador);
        assertTrue(lista.size() > 2 && lista.size() <= ConteoService.POR_DIA);
        assertEquals(LECHE, lista.getFirst().producto().nombre(), "primero lo que más se vende");
        assertEquals("De lo que más se vende", lista.getFirst().razon());
        mismo(existencia(lista.getFirst().producto().id(), matriz.id()).toPlainString(), lista.getFirst().existencia());

        admin.conteos().anotar(matriz, lista.getFirst().producto(), lista.getFirst().existencia(), BigDecimal.ZERO, administrador);
        List<ConteoService.PorContar> despues = admin.conteos().deHoy(matriz, administrador);
        assertTrue(despues.size() <= ConteoService.POR_DIA - 1, "lo de hoy se acaba: no salen otros en su lugar");
        assertFalse(despues.stream().anyMatch(x -> x.producto().nombre().equals(LECHE)));
        // En el almacén es otra cuenta.
        assertEquals(ConteoService.POR_DIA, admin.conteos().deHoy(almacen, administrador).size());
        assertThrows(IllegalStateException.class, () -> admin.conteos().deHoy(matriz, supervisor));
    }

    private void contadoHace(int dias) {
        Candados.sin(db, c -> c.createStatement().execute("UPDATE bitacora SET fecha = '" + LocalDate.now().minusDays(dias)
                + "T18:00:00.000Z' WHERE accion = 'CONTEO'"));
    }

    @Test
    void loQueMasSeVendeVuelveCadaSemanaYLoQueNoCuadroAntes() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        vender(caja.abrir(cajero, 0), articulo(LECHE), "5");
        admin.conteos().anotar(matriz, leche, BigDecimal.TEN, BigDecimal.ZERO, administrador);
        contadoHace(5);
        assertTrue(admin.conteos().deHoy(matriz, administrador).stream().noneMatch(x -> x.producto().id().equals(leche.id())));
        contadoHace(8);
        assertTrue(admin.conteos().deHoy(matriz, administrador).stream().anyMatch(x -> x.producto().id().equals(leche.id())));

        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), matriz, leche, AjusteService.Motivo.FALTANTE,
                BigDecimal.ONE.negate(), null, null, null, administrador);
        db.con(c -> c.createStatement().execute("UPDATE ajustes_inventario SET fecha = '" + LocalDate.now().minusDays(4)
                + "T18:00:00.000Z'"));
        assertEquals("La última vez no cuadró", admin.conteos().deHoy(matriz, administrador).stream()
                .filter(x -> x.producto().id().equals(leche.id())).findFirst().orElseThrow().razon());
    }

    @Test
    void deTiendaATiendaSaleDeUnaEntraALaOtraYElAlmacenQuedaIgual() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        BigDecimal antes = existencia(leche.id(), matriz.id());
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        long costo = numero("SELECT costo_unitario_centavos FROM lotes WHERE producto_id = '" + leche.id()
                + "' AND sucursal_id = '" + matriz.id() + "' ORDER BY fecha_ingreso LIMIT 1");
        String id = Ids.nuevo();
        List<TrasladoService.Linea> lineas = List.of(new TrasladoService.Linea(leche, new BigDecimal("2")),
                new TrasladoService.Linea(leche, new BigDecimal("3")));

        String folio = admin.traslados().enviar(id, matriz, norte, lineas, false, administrador);

        mismo(antes.subtract(new BigDecimal("5")).toPlainString(), existencia(leche.id(), matriz.id()));
        mismo("5", existencia(leche.id(), norte.id()));
        mismo(enAlmacen.toPlainString(), existencia(leche.id(), almacen.id()));
        // Llega con lo que costó, no con el costo de lo más viejo del almacén, y con el precio de la otra tienda.
        assertEquals(costo, numero("SELECT costo_unitario_centavos FROM lotes WHERE sucursal_id = '" + norte.id() + "'"));
        assertEquals(admin.surtidos().preciosSugeridos(matriz.id(), leche.id()),
                admin.surtidos().preciosSugeridos(norte.id(), leche.id()));
        assertEquals(0, admin.credito().saldo(norte.id()));
        // Repetirlo (doble clic) no lo manda dos veces.
        assertEquals(folio, admin.traslados().enviar(id, matriz, norte, lineas, false, administrador));
        mismo("5", existencia(leche.id(), norte.id()));
    }

    @Test
    void laDeudaPasaDeUnaTiendaAOtra() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        // Se vacía la tienda para que lo que salga sea lo que se le surtió a crédito.
        Candados.sin(db, c -> c.createStatement().execute("DELETE FROM movimientos_inventario WHERE sucursal_id = '" + matriz.id() + "'"));
        Map<String, Long> precios = new HashMap<>();
        leche.presentaciones().forEach(p -> precios.put(p.id(), 100_000L));
        String surtido = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(leche, BigDecimal.TEN, precios)), null, administrador, null).resumen().id();
        // Mientras viene en camino no se puede mandar a otra tienda.
        assertThrows(IllegalStateException.class, () -> admin.traslados().enviar(Ids.nuevo(), matriz, norte,
                List.of(new TrasladoService.Linea(leche, BigDecimal.ONE)), true, administrador));
        admin.recepciones().recibir(Ids.nuevo(), surtido, admin.recepciones().porRecibir(surtido).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
        long debia = admin.credito().saldo(matriz.id());
        assertTrue(debia > 0);

        admin.traslados().enviar(Ids.nuevo(), matriz, norte, List.of(new TrasladoService.Linea(leche, new BigDecimal("4"))),
                true, administrador);

        assertEquals(0, admin.credito().saldo(norte.id()), "la otra lo debe hasta que lo recibe");
        String enviado = admin.recepciones().pendientes(norte.id(), administrador).getFirst().surtidoId();
        admin.recepciones().recibir(Ids.nuevo(), enviado, admin.recepciones().porRecibir(enviado).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
        assertEquals(debia * 6 / 10, admin.credito().saldo(matriz.id()));
        assertEquals(debia * 4 / 10, admin.credito().saldo(norte.id()));
    }

    @Test
    void cancelarElEnvioLoRegresaALaTiendaAunqueHayaCambiadoDeNombre() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        BigDecimal antes = existencia(leche.id(), matriz.id());
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        String id = Ids.nuevo();
        admin.traslados().enviar(id, matriz, norte, List.of(new TrasladoService.Linea(leche, new BigDecimal("4"))), false,
                administrador);
        String nombre = matriz.nombre();
        admin.sucursales().guardar(matriz.id(), matriz.codigo(), "Tienda del Mercado", null, null, administrador);
        // Otra se queda con el nombre de antes: tampoco se debe confundir con ella.
        admin.sucursales().guardar(norte.id(), norte.codigo(), nombre, null, null, administrador);

        admin.recepciones().cancelar(Ids.nuevo(), id, "Ya no hizo falta", administrador);

        mismo(antes.toPlainString(), existencia(leche.id(), matriz.id()));
        mismo("0", existencia(leche.id(), norte.id()));
        mismo(enAlmacen.toPlainString(), existencia(leche.id(), almacen.id()));
    }

    @Test
    void cancelarUnSurtidoDelAlmacenRegresaAlAlmacenDigaLoQueDigaLaNota() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        BigDecimal enTienda = existencia(leche.id(), matriz.id());
        BigDecimal enAlmacen = existencia(leche.id(), almacen.id());
        Map<String, Long> precios = new HashMap<>();
        leche.presentaciones().forEach(p -> precios.put(p.id(), 100_000L));
        String id = admin.surtidos().registrar(norte, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(leche,
                BigDecimal.TEN, precios)), "Lo manda " + matriz.nombre(), administrador, null).resumen().id();
        admin.recepciones().cancelar(Ids.nuevo(), id, "Me equivoqué", administrador);
        mismo(enAlmacen.toPlainString(), existencia(leche.id(), almacen.id()));
        mismo(enTienda.toPlainString(), existencia(leche.id(), matriz.id()));
    }

    @Test
    void siNoAlcanzaNoSeMueveNadaYSoloLaSedeManda() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        BigDecimal antes = existencia(leche.id(), matriz.id());
        assertThrows(IllegalStateException.class, () -> admin.traslados().enviar(Ids.nuevo(), matriz, norte,
                List.of(new TrasladoService.Linea(leche, BigDecimal.ONE), new TrasladoService.Linea(queso, new BigDecimal("9999"))),
                false, administrador));
        mismo(antes.toPlainString(), existencia(leche.id(), matriz.id()));
        List<TrasladoService.Linea> una = List.of(new TrasladoService.Linea(leche, BigDecimal.ONE));
        assertThrows(IllegalStateException.class, () -> admin.traslados().enviar(Ids.nuevo(), matriz, norte, una, false, supervisor));
        assertThrows(IllegalArgumentException.class, () -> admin.traslados().enviar(Ids.nuevo(), matriz, matriz, una, false, administrador));
        assertThrows(IllegalArgumentException.class, () -> admin.traslados().enviar(Ids.nuevo(), almacen, norte, una, false, administrador));
    }
}
