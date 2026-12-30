package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.InventarioSucursalService.EstadoInventario;
import com.cremerias.puntoventa.service.InventarioSucursalService.FilaDetallada;
import com.cremerias.puntoventa.service.admin.ComisionService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SobranteTemporadaService.Sobrante;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que va en camino, lo que sobró de temporada, de qué ventas salió una comisión y dos personas cambiando lo mismo. */
class CuatroDelMaestroTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private static final String QUESO = "Queso Oaxaca";
    private final LocalDate hoy = LocalDate.now();

    private void sql(String s) {
        Candados.sin(db, c -> c.createStatement().executeUpdate(s));
    }

    // ------------------------------------------------------------------ en camino

    private String mandar(ProductoCatalogo p, String cantidad) {
        Map<String, Long> precios = new HashMap<>();
        p.presentaciones().forEach(x -> precios.put(x.id(), BigDecimal.valueOf(9000).multiply(x.factor()).longValue()));
        return admin.surtidos().registrarConOrdenes(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cantidad), precios)), null, administrador, List.of()).resumen().id();
    }

    private FilaDetallada fila(ProductoCatalogo p) {
        return new InventarioSucursalService(db).listarDetallado(administrador, matriz, hoy, hoy).stream()
                .filter(f -> f.fila().producto().id().equals(p.id())).findFirst().orElseThrow();
    }

    private LimitesService.Fila limite(ProductoCatalogo p) {
        return admin.limites().listar(matriz.id()).stream().filter(f -> f.producto().id().equals(p.id())).findFirst().orElseThrow();
    }

    @Test
    void loQueVieneEnCaminoVaAparteHastaQueSeRecibe() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        FilaDetallada antes = fila(leche);
        BigDecimal habia = antes.fila().existencia();
        String surtido = mandar(leche, "7");

        FilaDetallada f = fila(leche);
        mismo(habia.toPlainString(), f.fila().existencia());
        mismo("7", f.fila().enCamino());
        assertEquals(antes.valorInventarioCentavos(), f.valorInventarioCentavos());
        assertEquals(antes.costoPromedioCentavos(), f.costoPromedioCentavos());
        mismo(habia.toPlainString(), limite(leche).existencia());
        mismo("7", limite(leche).enCamino());
        var donde = admin.limites().enSucursales(leche.id()).stream().filter(x -> x.sucursal().id().equals(matriz.id()))
                .findFirst().orElseThrow();
        mismo(habia.toPlainString(), donde.existencia());
        mismo("7", donde.enCamino());

        admin.recepciones().recibir(Ids.nuevo(), surtido, admin.recepciones().porRecibir(surtido).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), new BigDecimal("6"))).toList(), null, supervisor);
        mismo(habia.add(new BigDecimal("6")).toPlainString(), fila(leche).fila().existencia());
        mismo("0", fila(leche).fila().enCamino());
    }

    @Test
    void sinNadaEnLaTiendaDiceQueVieneYNoLoPideOtraVez() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), matriz, leche, AjusteService.Motivo.FALTANTE,
                existencia(leche.id(), matriz.id()).negate(), null, null, null, administrador);
        assertEquals(EstadoInventario.AGOTADO, fila(leche).estado());
        mandar(leche, "9");
        assertEquals(EstadoInventario.EN_CAMINO, fila(leche).estado());
        assertFalse(fila(leche).fila().agotado());
        assertTrue(fila(leche).costoPromedioCentavos() > 0);
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(leche, new BigDecimal("5"), new BigDecimal("20"))),
                administrador);
        assertTrue(admin.ordenes().pendientes().stream().noneMatch(o -> o.productoId().equals(leche.id())
                && o.sucursalId().equals(matriz.id())));
        assertFalse(limite(leche).enMinimo());
        // Lo que viene no se le puede quitar todavía para mandarlo a otra.
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(leche, BigDecimal.ONE, new BigDecimal("3"))), administrador);
        assertTrue(admin.control().deSobra(administrador).stream().noneMatch(x -> x.productoId().equals(leche.id())));
    }

    // ------------------------------------------------------------------ dos personas

    @Test
    void siOtraPersonaCambioLoMismoNoSeGuardaEncima() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        ProductoCatalogo queso = catalogoAdmin(QUESO);
        LimitesService.Fila l = limite(leche);
        LimitesService.Fila q = limite(queso);
        LimitesService.Antes vistoLeche = new LimitesService.Antes(l.minimo(), l.maximo());
        LimitesService.Antes vistoQueso = new LimitesService.Antes(q.minimo(), q.maximo());
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(leche, new BigDecimal("4"), new BigDecimal("44"))), administrador);

        List<LimitesService.Cambio> mios = List.of(
                new LimitesService.Cambio(leche, new BigDecimal("6"), new BigDecimal("66"), vistoLeche),
                new LimitesService.Cambio(queso, new BigDecimal("1"), new BigDecimal("77"), vistoQueso));
        var e = assertThrows(LimitesService.CambiadoPorOtro.class, () -> admin.limites().guardar(matriz, mios, administrador));
        assertEquals(1, e.cambios().size());
        assertEquals(leche.id(), e.cambios().getFirst().id());
        mismo("44", e.cambios().getFirst().maximo());
        mismo("44", limite(leche).maximo());
        mismo(q.maximo().toPlainString(), limite(queso).maximo()); // o todo o nada

        // Ya lo vio y decide quedarse con lo suyo.
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(leche, new BigDecimal("6"), new BigDecimal("66"),
                new LimitesService.Antes(new BigDecimal("4"), new BigDecimal("44"))), mios.get(1)), administrador);
        mismo("66", limite(leche).maximo());
        mismo("77", limite(queso).maximo());
        // Si los dos pusieron lo mismo no hay nada que preguntar.
        admin.limites().guardar(matriz, List.of(mios.getFirst()), administrador);

        assertThrows(LimitesService.CambiadoPorOtro.class, () -> admin.limites().guardarEnSucursales(leche, List.of(
                new LimitesService.CambioSucursal(matriz, BigDecimal.ONE, BigDecimal.TEN, vistoLeche)), administrador));
        mismo("66", limite(leche).maximo());
    }

    // ------------------------------------------------------------------ comisiones

    private ComisionService.Ganada ganada(String nombre) {
        return admin.comisiones().calcular(hoy.minusDays(1), hoy.plusDays(1)).stream().filter(g -> g.nombre().equals(nombre))
                .findFirst().orElseThrow();
    }

    @Test
    void laComisionDiceDeQueTicketsSalio() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        Turno turno = caja.abrir(cajero, 0);
        var una = vender(turno, articulo(LECHE), "2");
        vender(turno, articulo(QUESO), "0.500");
        var otra = vender(turno, articulo(LECHE), "3");
        admin.comisiones().guardar(new ComisionService.Regla(null, null, "Leches", ComisionService.Tipo.META_CANTIDAD,
                ComisionService.Medida.UNIDADES, leche.id(), leche.nombre(), leche.unidad(), new BigDecimal("5"), 0, 5000,
                ComisionService.Periodo.DIARIO, null, null, null, null, true), administrador);
        admin.comisiones().guardar(new ComisionService.Regla(null, null, "Todo", ComisionService.Tipo.META_TOTAL,
                ComisionService.Medida.UNIDADES, null, null, null, null, 100, 1000, ComisionService.Periodo.DIARIO, null, null,
                null, null, true), administrador);
        admin.comisiones().guardar(ComisionService.Regla.porGanancia(null, null, "Ganancia", BigDecimal.TEN, null, null,
                ComisionService.Periodo.DIARIO, null, null, null, null, true), administrador);

        var leches = admin.comisiones().deDonde(ganada("Leches"), administrador);
        assertEquals(java.util.Set.of(una.folio(), otra.folio()),
                leches.ventas().stream().map(ComisionService.Aporte::folio).collect(java.util.stream.Collectors.toSet()));
        // La suma es exactamente lo que dice la comisión.
        assertEquals(ganada("Leches").logrado(), leches.suma());
        assertEquals(3, admin.comisiones().deDonde(ganada("Todo"), administrador).ventas().size());
        assertEquals(ganada("Todo").logrado(), admin.comisiones().deDonde(ganada("Todo"), administrador).suma());
        assertEquals(ganada("Ganancia").logrado(), "Ganancia " + admin.comisiones().deDonde(ganada("Ganancia"), administrador).suma());
        assertThrows(RuntimeException.class, () -> admin.comisiones().deDonde(ganada("Todo"), supervisor));
    }

    // ------------------------------------------------------------------ temporada

    /** La leche se vuelve de temporada con esas fechas y todo lo que hay entró hace 60 días. */
    private ProductoCatalogo deTemporada(LocalDate desde, LocalDate fin, Integer cada) {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        sql("UPDATE productos SET disponibilidad = 'TEMPORADA', temporada_desde = '" + desde + "', temporada_fin = '" + fin
                + "', temporada_repetir_cada = " + cada + ", temporada_repetir_unidad = " + (cada == null ? "NULL" : "'ANIOS'")
                + " WHERE id = '" + leche.id() + "'");
        sql("UPDATE lotes SET fecha_ingreso = '" + hoy.minusDays(60) + "T12:00:00.000Z' WHERE producto_id = '" + leche.id() + "'");
        admin.productos().revisarTemporadas();
        return catalogoAdmin(LECHE);
    }

    private List<Sobrante> sobrantes() {
        return admin.sobrantesTemporada().listar(administrador);
    }

    @Test
    void loQueQuedoDeTemporadaSeVeYSeDecide() {
        assertTrue(sobrantes().isEmpty());
        ProductoCatalogo leche = deTemporada(hoy.minusDays(40), hoy.minusDays(2), null);
        assertFalse(leche.activo());
        BigDecimal enTienda = existencia(leche.id(), matriz.id());
        List<Sobrante> quedaron = sobrantes();
        assertEquals(2, quedaron.size());
        Sobrante tienda = quedaron.stream().filter(s -> s.lugar().id().equals(matriz.id())).findFirst().orElseThrow();
        assertEquals(0, enTienda.compareTo(tienda.cantidad()));
        assertEquals(hoy.minusDays(2), tienda.termino());
        assertTrue(tienda.costoCentavos() > 0);
        assertThrows(RuntimeException.class, () -> admin.sobrantesTemporada().listar(supervisor));

        // Regresarlo al almacén es una decisión: ya no vuelve a salir ni en la tienda ni como sobrante del almacén.
        BigDecimal delAlmacen = quedaron.stream().filter(s -> s.lugar().esAlmacen()).findFirst().orElseThrow().cantidad();
        admin.devolucionesSucursal().registrar(Ids.nuevo(), matriz, List.of(new DevolucionSucursalService.Linea(leche,
                tienda.cantidad(), DevolucionService.EstadoProducto.VENDIBLE)), "Terminó la temporada", true, administrador);
        assertEquals(1, sobrantes().size());
        Sobrante almacenado = sobrantes().getFirst();
        assertEquals(0, delAlmacen.compareTo(almacenado.cantidad()));

        // Darlo de baja dos veces con el mismo id solo lo saca una vez, y cuenta como pérdida.
        String id = Ids.nuevo();
        assertThrows(RuntimeException.class, () -> admin.sobrantesTemporada().darDeBaja(id, almacenado, supervisor));
        admin.sobrantesTemporada().darDeBaja(id, almacenado, administrador);
        admin.sobrantesTemporada().darDeBaja(id, almacenado, administrador);
        assertTrue(sobrantes().isEmpty());
        assertEquals(-almacenado.costoCentavos(), numero("SELECT costo_centavos FROM ajustes_inventario WHERE id = '" + id + "'"));
        assertEquals(1, numero("SELECT COUNT(*) FROM ajustes_inventario WHERE id = '" + id + "' AND motivo = 'DANO'"));
    }

    @Test
    void venderloUnosDiasMasLoVuelveAPrenderYDespuesSeApaga() {
        ProductoCatalogo leche = deTemporada(hoy.minusDays(40), hoy.minusDays(2), null);
        assertThrows(IllegalArgumentException.class, () -> admin.sobrantesTemporada().venderHasta(leche, hoy.minusDays(1), administrador));
        assertThrows(RuntimeException.class, () -> admin.sobrantesTemporada().venderHasta(leche, hoy.plusDays(3), supervisor));
        admin.sobrantesTemporada().venderHasta(leche, hoy.plusDays(3), administrador);
        assertTrue(catalogoAdmin(LECHE).activo());
        assertTrue(sobrantes().isEmpty());
        vender(caja.abrir(cajero, 0), articulo(LECHE), "1");
        assertThrows(IllegalStateException.class, () -> admin.sobrantesTemporada().venderHasta(catalogoAdmin(LECHE), hoy.plusDays(9), administrador));
    }

    @Test
    void siSeRepiteCadaAnioSeAcuerdaDelCicloQueTermino() {
        LocalDate desde = hoy.minusDays(40);
        ProductoCatalogo leche = deTemporada(desde, hoy.minusDays(2), 1);
        // Las fechas ya son las del próximo año, pero lo de este sigue ahí.
        assertTrue(leche.temporada().desde().isAfter(hoy));
        assertEquals(2, sobrantes().size());
        assertEquals(hoy.minusDays(2), sobrantes().getFirst().termino());
        assertThrows(IllegalArgumentException.class, () -> admin.sobrantesTemporada().venderHasta(leche, desde.plusYears(1), administrador));
        admin.sobrantesTemporada().venderHasta(leche, hoy.plusDays(3), administrador);
        Temporada t = catalogoAdmin(LECHE).temporada();
        assertEquals(desde, t.desde());
        assertEquals(hoy.plusDays(3), t.fin());
        assertTrue(t.repite());
        assertTrue(catalogoAdmin(LECHE).activo());
    }

    @Test
    void loCompradoParaLaTemporadaQueVieneNoEsSobrante() {
        deTemporada(hoy.plusDays(10), hoy.plusDays(40), null);
        assertTrue(sobrantes().isEmpty());
        deTemporada(hoy.plusDays(10), hoy.plusDays(40), 1);
        // Entró hace 60 días: después de que terminó la del año pasado.
        assertTrue(sobrantes().isEmpty());
    }
}
