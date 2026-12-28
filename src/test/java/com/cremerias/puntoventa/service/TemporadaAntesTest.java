package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.repository.OrdenRepository.Orden;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.LecturaCodigo;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Maestro 140, 225 y P02: preparar una temporada que viene, pedir al empezar y respetar lo que se apagó a mano. */
class TemporadaAntesTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private final LocalDate hoy = LocalDate.now();

    private void sql(String sql) {
        db.enTransaccion(c -> c.createStatement().executeUpdate(sql));
    }

    /** La leche se vuelve de temporada con esas fechas, sin nada en ningún lado y con mínimo 5 y máximo 20 en la tienda. */
    private ProductoCatalogo temporada(LocalDate desde, LocalDate fin) {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        sql("DELETE FROM movimientos_inventario WHERE producto_id = '" + leche.id() + "'");
        sql("DELETE FROM ordenes_reabastecimiento");
        sql("UPDATE productos SET disponibilidad = 'TEMPORADA', activo = 0, temporada_desde = '" + desde
                + "', temporada_fin = '" + fin + "' WHERE id = '" + leche.id() + "'");
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(catalogoAdmin(LECHE), new BigDecimal("5"),
                new BigDecimal("20"))), administrador);
        return catalogoAdmin(LECHE);
    }

    private void moverFechas(LocalDate desde, LocalDate fin) {
        sql("UPDATE productos SET temporada_desde = '" + desde + "', temporada_fin = '" + fin + "' WHERE nombre = '" + LECHE + "'");
    }

    private List<Orden> pedidos() {
        return admin.ordenes().pendientes().stream().filter(o -> o.producto().equals(LECHE)).toList();
    }

    private void comprar(ProductoCatalogo p, String cantidad) {
        admin.compras().guardarProveedor(null, "Lácteos del Valle", null, null, null, null, administrador);
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().getFirst(), null, hoy, List.of(
                new CompraService.Linea(p, null, new BigDecimal(cantidad), BigDecimal.ZERO, 2000, null, null)), null, administrador);
    }

    private void editarNombre(String nuevo, Disponibilidad disponibilidad) {
        ProductoCatalogo p = catalogoAdmin(LECHE);
        admin.productos().guardar(new ProductoAdminService.Datos(p.id(), nuevo, p.categoria(), p.marca(), p.clave(),
                p.codigoInventario(), p.unidad(), p.sujetoMerma(), disponibilidad, p.temporada(), p.presentaciones(), List.of(),
                p.gramajeGramos(), p.mermaGramos(), p.avisoSinVenta()), administrador);
    }

    @Test
    void seCompraYSeMandaAntesDeQueEmpiecePeroNoSeVendeNiSePideSolo() {
        ProductoCatalogo leche = temporada(hoy.plusDays(4), hoy.plusDays(30));
        assertTrue(leche.porEmpezar(hoy));
        comprar(leche, "50");
        admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(leche,
                new BigDecimal("12"), leche.presentaciones().stream().collect(Collectors.toMap(p -> p.id(), p -> 3000L)))),
                null, administrador, null);
        mismo("38", existencia(leche.id(), almacen.id()));
        mismo("12", existencia(leche.id(), matriz.id()));

        String codigo = leche.presentaciones().stream().map(p -> p.codigoBarras()).filter(x -> x != null).findFirst().orElseThrow();
        assertTrue(LecturaCodigo.interpretar(codigo, List.of(leche)).isPresent(), "se puede escanear al surtir y recibir");
        catalogo.recargar();
        assertTrue(catalogo.buscar(LECHE, 20).isEmpty(), "la caja todavía no lo vende");
        admin.productos().revisarTemporadas();
        assertEquals(0, admin.limites().revisarMinimos(matriz.id()));
        assertFalse(catalogoAdmin(LECHE).activo());

        moverFechas(hoy, hoy.plusDays(30));
        assertEquals(1, admin.productos().revisarTemporadas());
        catalogo.recargar();
        assertFalse(catalogo.buscar(LECHE, 20).isEmpty(), "el primer día ya se vende");
        assertTrue(admin.sobrantesTemporada().listar(administrador).isEmpty());
    }

    @Test
    void loQueYaTerminoOSeApagoNoSePuedeComprar() {
        ProductoCatalogo terminada = temporada(hoy.minusDays(30), hoy.minusDays(2));
        assertThrows(IllegalArgumentException.class, () -> comprar(terminada, "5"));
        moverFechas(hoy.minusDays(5), hoy.plusDays(5));
        assertThrows(IllegalArgumentException.class, () -> comprar(catalogoAdmin(LECHE), "5"));
    }

    @Test
    void alEmpezarLaTemporadaSePideUnaSolaVez() {
        temporada(hoy.plusDays(4), hoy.plusDays(30));
        assertTrue(pedidos().isEmpty());
        moverFechas(hoy, hoy.plusDays(30));
        admin.productos().revisarTemporadas();
        admin.limites().revisarMinimos(matriz.id());
        admin.limites().revisarMinimos(matriz.id());
        assertEquals(1, pedidos().size());
        mismo("20", pedidos().getFirst().cantidadSugerida());

        // Rechazado en esta temporada no se vuelve a pedir; lo rechazado en la anterior no detiene la nueva.
        admin.ordenes().rechazar(pedidos().getFirst(), "No hay", administrador);
        admin.limites().revisarMinimos(matriz.id());
        assertTrue(pedidos().isEmpty());
        sql("UPDATE ordenes_reabastecimiento SET creado_en = '2020-01-01T12:00:00.000Z', resuelto_en = '2020-01-02T12:00:00.000Z'");
        sql("UPDATE limites_sucursal SET actualizado_en = '2020-01-01T12:00:00.000Z'");
        admin.limites().revisarMinimos(matriz.id());
        assertEquals(1, pedidos().size());
    }

    @Test
    void loQueCaducaDeNocheSePideSinEsperarUnaVenta() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(leche, BigDecimal.ONE, new BigDecimal("20"))),
                administrador);
        sql("DELETE FROM ordenes_reabastecimiento");
        assertTrue(existencia(leche.id(), matriz.id()).compareTo(BigDecimal.ONE) > 0);
        for (var e : admin.caducidades().listar(administrador)) {
            if (e.producto().equals(LECHE) && e.lugarId().equals(matriz.id())) {
                admin.caducidades().poner(administrador, e.loteId(), hoy.minusDays(1));
            }
        }
        sql("DELETE FROM ordenes_reabastecimiento");
        admin.limites().revisarMinimos(matriz.id());
        assertEquals(1, pedidos().size());
    }

    @Test
    void editarUnoApagadoAManoNoLoVuelveAPonerALaVenta() {
        temporada(hoy.minusDays(5), hoy.plusDays(5));
        assertEquals(1, admin.productos().revisarTemporadas());
        admin.productos().cambiarActivo(catalogoAdmin(LECHE), false, administrador);
        editarNombre(LECHE, Disponibilidad.TEMPORADA);
        assertFalse(catalogoAdmin(LECHE).activo());
        editarNombre(LECHE, Disponibilidad.REGULAR);
        assertFalse(catalogoAdmin(LECHE).activo(), "tampoco al dejar de ser de temporada");

        admin.productos().cambiarActivo(catalogoAdmin(LECHE), true, administrador);
        assertTrue(catalogoAdmin(LECHE).activo());
    }
}
