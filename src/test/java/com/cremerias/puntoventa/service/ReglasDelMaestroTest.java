package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Los ejemplos del documento maestro que Hazel pidió seguir: merma, cobro al recibir y pérdidas. */
class ReglasDelMaestroTest extends EscenarioBase {

    private static final LocalDate HOY = LocalDate.now();

    private ProductoCatalogo alta(String nombre, Unidad unidad, boolean sujeto, String mermaGramos, BigDecimal mermaPct) {
        boolean kilo = unidad == Unidad.KG;
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Prueba", null, null, null, unidad, sujeto,
                com.cremerias.puntoventa.model.Disponibilidad.REGULAR, null, List.of(new Presentacion(null, null,
                kilo ? "Kilo" : "Pieza", kilo, BigDecimal.ONE, null, true, true, mermaPct)), List.of(), new BigDecimal("1000"),
                mermaGramos == null ? null : new BigDecimal(mermaGramos), null), administrador);
        ProductoCatalogo p = catalogoAdmin(nombre);
        admin.compras().guardarProveedor(null, "Prov " + nombre, null, null, null, null, administrador);
        admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().stream().filter(x -> x.nombre().equals("Prov " + nombre))
                .findFirst().orElseThrow(), null, HOY, List.of(new CompraService.Linea(p, null, new BigDecimal("200"),
                BigDecimal.ZERO, 10000)), null, administrador);
        return p;
    }

    private String surtir(ProductoCatalogo p, String cantidad) {
        return admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cantidad), Map.of(p.principal().id(), 13000L))), null, administrador, null).resumen().id();
    }

    private void recibir(String surtido, String bien, String danadas) {
        String linea = admin.recepciones().porRecibir(surtido).lineas().getFirst().surtidoDetalleId();
        admin.recepciones().recibir(Ids.nuevo(), surtido, List.of(new RecepcionSurtidoService.LineaRecibida(linea,
                new BigDecimal(bien), null, new BigDecimal(danadas))), null, supervisor);
    }

    private long perdidas() {
        return new IndicadoresService(db, dispositivo, admin.gastos(), admin.nomina(), admin.credito()).calcularUtilidad(administrador, matriz.id(), HOY, HOY).mermasCentavos();
    }

    private Producto enCaja(String nombre) {
        catalogo.recargar();
        return articulo(nombre);
    }

    @Test
    void unKiloConTreintaGramosDeMermaDejaOchoNovecientosSetenta() {
        ProductoCatalogo queso = alta("Queso caso base", Unidad.KG, true, "30", BigDecimal.ZERO);
        assertEquals(0, new BigDecimal("3").compareTo(queso.principal().mermaPct()));
        recibir(surtir(queso, "10"), "10", "0");
        Turno turno = caja.abrir(cajero, 0);
        long antes = perdidas();
        assertEquals(13000, vender(turno, enCaja("Queso caso base"), "1").totalCentavos());
        mismo("8.970", existencia(queso.id(), matriz.id()));
        assertEquals(300, perdidas() - antes); // la merma cuesta $3
        assertEquals("1000", consultar("SELECT CAST(gramos_netos AS INTEGER) FROM venta_detalle WHERE producto_id = '" + queso.id() + "'"));
        // P04: 500 g consumen 515 g.
        vender(turno, enCaja("Queso caso base"), "0.500");
        mismo("8.455", existencia(queso.id(), matriz.id()));
        // Quedan 8.455 kg: venderlos completos pide más de lo que hay, por la merma.
        assertThrows(RuntimeException.class, () -> vender(turno, enCaja("Queso caso base"), "8.455"));
    }

    @Test
    void loQueSeMarcoAntesParaTodoElProductoTambienSeDescuenta() {
        ProductoCatalogo jamon = alta("Jamón de antes", Unidad.KG, false, null, BigDecimal.ZERO);
        db.con(c -> c.createStatement().executeUpdate("UPDATE productos SET sujeto_merma = 1, merma_gramos = 30 WHERE id = '"
                + jamon.id() + "'"));
        recibir(surtir(jamon, "10"), "10", "0");
        vender(caja.abrir(cajero, 0), enCaja("Jamón de antes"), "1");
        mismo("8.970", existencia(jamon.id(), matriz.id()));
        // Al volver a guardarlo queda en su presentación, sin repetirse.
        ProductoCatalogo leido = catalogoAdmin("Jamón de antes");
        admin.productos().guardar(new ProductoAdminService.Datos(leido.id(), leido.nombre(), leido.categoria(), null, null, null,
                leido.unidad(), true, leido.disponibilidad(), null, leido.presentaciones(), List.of(), leido.gramajeGramos(),
                null, null), administrador);
        assertEquals(0, new BigDecimal("3").compareTo(catalogoAdmin("Jamón de antes").principal().mermaPct()));
        assertEquals(0, numero("SELECT merma_gramos FROM productos WHERE id = '" + jamon.id() + "'"));
    }

    @Test
    void sujetoAMermaSinDecirCuantoNoSeGuarda() {
        assertThrows(IllegalArgumentException.class, () -> alta("Sin merma", Unidad.KG, true, null, BigDecimal.ZERO));
    }

    @Test
    void deCienLlegan90BuenasCincoDanadasYCincoFaltantes() {
        ProductoCatalogo pieza = alta("Pieza de cien", Unidad.PZA, false, null, BigDecimal.ZERO);
        long perdido = perdidas();
        String surtido = surtir(pieza, "100");
        recibir(surtido, "90", "5");
        mismo("90", existencia(pieza.id(), matriz.id()));
        assertEquals(90 * 10000, admin.credito().saldo(matriz.id()));
        assertEquals(perdido, perdidas(), "mientras no se decide no es pérdida");

        var difs = admin.recepciones().diferencias(true, administrador);
        var danado = difs.stream().filter(d -> d.motivo() == RecepcionSurtidoService.Motivo.DANADO).findFirst().orElseThrow();
        var falto = difs.stream().filter(d -> d.motivo() == RecepcionSurtidoService.Motivo.NO_LLEGO).findFirst().orElseThrow();
        admin.recepciones().aclarar(Ids.nuevo(), danado, RecepcionSurtidoService.Decision.PERDIDA, true, null, administrador);
        assertEquals(90 * 10000, admin.credito().saldo(matriz.id()));
        assertEquals(5 * 10000, perdidas() - perdido);
        admin.recepciones().aclarar(Ids.nuevo(), falto, RecepcionSurtidoService.Decision.REINGRESO_ALMACEN, false, null, administrador);
        assertEquals(90 * 10000, admin.credito().saldo(matriz.id()), "lo que regresó no se cobra");
        assertEquals(5 * 10000, perdidas() - perdido);

        // Lo que la tienda regresa dañado también es pérdida; lo bueno, no.
        admin.devolucionesSucursal().registrar(Ids.nuevo(), matriz, List.of(
                new DevolucionSucursalService.Linea(pieza, new BigDecimal("2"), DevolucionService.EstadoProducto.DANADO),
                new DevolucionSucursalService.Linea(pieza, new BigDecimal("3"), DevolucionService.EstadoProducto.VENDIBLE)),
                "Prueba", true, administrador);
        assertEquals(7 * 10000, perdidas() - perdido);
        assertEquals(85 * 10000, admin.credito().saldo(matriz.id()));
    }

    @Test
    void siNoLlegoNadaNoDebeNada() {
        ProductoCatalogo pieza = alta("Pieza perdida", Unidad.PZA, false, null, BigDecimal.ZERO);
        recibir(surtir(pieza, "4"), "0", "0");
        assertEquals(0, admin.credito().saldo(matriz.id()));
        admin.recepciones().aclarar(Ids.nuevo(), admin.recepciones().diferencias(true, administrador).getFirst(),
                RecepcionSurtidoService.Decision.PERDIDA, false, null, administrador);
        assertEquals(4 * 10000, admin.credito().saldo(matriz.id()));
    }

    @Test
    void loQueSalioConLaVersionAnteriorNoSeCobraDosVeces() {
        ProductoCatalogo pieza = alta("Pieza de antes", Unidad.PZA, false, null, BigDecimal.ZERO);
        String surtido = surtir(pieza, "10");
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO movimientos_credito (id, folio, sucursal_id, tipo, monto_centavos,"
                + " surtido_id, usuario_id, fecha, concepto, referencia_id) SELECT 'viejo', folio, sucursal_id, 'CARGO', 100000, id,"
                + " usuario_id, fecha, 'SURTIDO', id FROM surtidos WHERE id = '" + surtido + "'"));
        recibir(surtido, "9", "0");
        assertEquals(100000, admin.credito().saldo(matriz.id()));
        admin.recepciones().aclarar(Ids.nuevo(), admin.recepciones().diferencias(true, administrador).getFirst(),
                RecepcionSurtidoService.Decision.PERDIDA, true, null, administrador);
        assertEquals(90000, admin.credito().saldo(matriz.id()));
    }

    @Test
    void elCanceladoQueSiLlegoSeCobraUnaSolaVezAlVolverloASurtir() {
        ProductoCatalogo pieza = alta("Pieza cancelada", Unidad.PZA, false, null, BigDecimal.ZERO);
        String primero = surtir(pieza, "10");
        recibir(primero, "10", "0");
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO cancelaciones_surtido (id, folio, surtido_id, motivo, usuario_id,"
                + " fecha) VALUES ('" + Ids.nuevo() + "', 'CSU-1', '" + primero + "', 'Prueba', '" + administrador.id() + "', '"
                + com.cremerias.puntoventa.util.Tiempo.formatear(java.time.Instant.now().minusSeconds(5)) + "')"));
        assertEquals(100000, admin.credito().saldo(matriz.id()));
        String otra = surtir(pieza, "10");
        recibir(otra, "10", "0");
        assertEquals(100000, admin.credito().saldo(matriz.id()));
    }

    @Test
    void siPagaAntesDeRecibirLeQuedaAFavorYSeDescuentaAlRecibir() {
        ProductoCatalogo pieza = alta("Pieza pagada", Unidad.PZA, false, null, BigDecimal.ZERO);
        String surtido = surtir(pieza, "10");
        Turno turno = caja.abrir(cajero, 100000);
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, 100000,
                com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO, cajero.usuario(), supervisor);
        admin.credito().confirmar(admin.credito().porConfirmar(List.of(matriz), administrador).getFirst(), administrador);
        assertEquals(-100000, admin.credito().saldo(matriz.id()));
        recibir(surtido, "10", "0");
        assertEquals(0, admin.credito().saldo(matriz.id()));
        assertTrue(admin.credito().notasPendientes(matriz.id(), HOY).isEmpty());
    }
}
