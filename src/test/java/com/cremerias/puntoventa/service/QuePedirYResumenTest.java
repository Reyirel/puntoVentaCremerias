package com.cremerias.puntoventa.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.EscritosDosFormas;
import com.cremerias.puntoventa.service.admin.QueComprarService;
import com.cremerias.puntoventa.service.admin.QueComprarService.Sugerencia;
import com.cremerias.puntoventa.service.admin.ResumenDiaService;
import com.cremerias.puntoventa.util.Ids;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** «Qué pedir», el resumen del día, cómo va cada persona y lo escrito de dos formas. */
class QuePedirYResumenTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private Sugerencia leche(int dias) {
        return new QueComprarService(db).sugerencias(dias).stream()
                .filter(s -> s.producto().nombre().equals(LECHE)).findFirst().orElse(null);
    }

    private void vaciarAlmacen(String producto) {
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE movimientos_inventario SET cantidad = 0 "
                + "WHERE producto_id = '" + producto + "' AND sucursal_id = '" + almacen.id() + "'"));
    }

    @Test
    void loQueNoSeVendeNoSePideYLoQueSeAcabaSePideEnCajasCompletasASuUltimoProveedor() {
        assertEquals(List.of(), new QueComprarService(db).sugerencias(30));

        ProductoCatalogo p = catalogoAdmin(LECHE);
        Presentacion caja = p.presentaciones().stream().filter(x -> x.nombre().equals("Caja 12 pzas")).findFirst().orElseThrow();
        for (String proveedor : List.of("Lácteos Viejos", "Lácteos del Norte")) {
            admin.compras().guardarProveedor(null, proveedor, null, null, null, null, administrador);
            admin.compras().registrar(Ids.nuevo(), admin.compras().proveedores().stream()
                            .filter(x -> x.nombre().equals(proveedor)).findFirst().orElseThrow(), null, LocalDate.now(),
                    List.of(new CompraService.Linea(p, caja, BigDecimal.ONE, BigDecimal.ZERO, 30000)), null, administrador);
        }
        vaciarAlmacen(p.id());
        Turno turno = caja().abrir(cajero, 0);
        vender(turno, articulo(LECHE), "14");

        // 14 piezas en lo que cuenta como una semana: 2 al día.
        BigDecimal queda = existencia(p.id(), matriz.id());
        Sugerencia s = leche(400);
        assertEquals("Lácteos del Norte", s.proveedor());
        assertEquals(queda.divide(new BigDecimal(2), 0, RoundingMode.DOWN).intValue(), s.dias());
        assertEquals(0, s.pedir().compareTo(new BigDecimal(800).subtract(queda)
                .divide(new BigDecimal(12), 0, RoundingMode.CEILING)));
        assertEquals("""
                Hola, este es nuestro pedido:
                • 3 × Caja 12 pzas de Leche entera 1 L
                ¿Cuándo nos llega? Gracias.""", QueComprarService.mensaje(java.util.Map.of(s, new BigDecimal("3"))));
    }

    private CajaService caja() {
        return caja;
    }

    @Test
    void elResumenDiceLoVendidoElFaltanteYLoCancelado() {
        Turno turno = caja.abrir(cajero, 10_000);
        long total = vender(turno, articulo(LECHE), "2").totalCentavos();
        String cancelada = vender(turno, articulo(LECHE), "1").ventaId();
        ventas.cancelar(cancelada, turno, cajero.usuario(), supervisor, "Error");
        var servicio = new ResumenDiaService(db);
        LocalDate hoy = LocalDate.now();
        assertTrue(ResumenDiaService.texto(hoy, servicio.tiendas(hoy), false).contains("Falta 1 corte de caja"));

        caja.cerrar(turno, caja.resumen(turno).efectivoEsperado() - 500, null, cajero.usuario());
        var tienda = servicio.tiendas(hoy).stream().filter(t -> t.nombre().equals(matriz.nombre())).findFirst().orElseThrow();
        assertEquals(total, tienda.ventas());
        assertEquals(-500, tienda.diferencia());
        String texto = ResumenDiaService.texto(hoy, servicio.tiendas(hoy), false);
        assertTrue(texto.contains("Faltaron $5.00 en caja"), texto);
        assertTrue(texto.contains("1 venta cancelada"), texto);
        assertFalse(texto.contains("corte de caja"), texto);

        var persona = servicio.persona(cajero.usuario().id(), hoy, hoy);
        assertEquals(new ResumenDiaService.Persona(total, 1, 1, 1, 1, 500, 0), persona);
        assertEquals(new ResumenDiaService.Persona(0, 0, 0, 0, 0, 0, 0),
                servicio.persona(administrador.id(), hoy, hoy));
    }

    @Test
    void elResumenComparaConLaSemanaPasadaSoloSiElDiaYaTermino() {
        var tiendas = List.of(new ResumenDiaService.Tienda("Centro", 12_000, 3, 0, 1, 0, 0, 10_000),
                new ResumenDiaService.Tienda("Norte", 0, 0, 0, 0, 0, 0, 0));
        LocalDate viernes = LocalDate.of(2026, 12, 25);
        String ayer = ResumenDiaService.texto(viernes, tiendas, true);
        assertTrue(ayer.contains("(20 % más que el viernes pasado)"), ayer);
        assertTrue(ayer.contains("La caja cuadró") && ayer.contains("Sin ventas: Norte"), ayer);
        var muchas = new java.util.ArrayList<>(tiendas);
        for (int i = 1; i <= 21; i++) {
            muchas.add(new ResumenDiaService.Tienda("Tienda " + i, 0, 0, 0, 0, 0, 0, 0));
        }
        String largo = ResumenDiaService.texto(viernes, muchas, true);
        assertTrue(largo.contains("Sin ventas (22 tiendas): Norte, Tienda 1,"), largo);
        assertTrue(largo.lines().count() < 10, largo);
        assertFalse(ResumenDiaService.texto(viernes, tiendas, false).contains("pasado"));
    }

    @Test
    void encuentraLaMismaMarcaEscritaDeDosFormasYNoConfundeMarcasDistintas() {
        List<ProductoCatalogo> cinco = admin.productos().listar().stream().limit(5).toList();
        admin.productos().ponerMarca(admin.productos().listar(), "", administrador);
        admin.productos().ponerMarca(cinco.subList(0, 2), "Lala", administrador);
        admin.productos().ponerMarca(cinco.subList(2, 3), "LALA", administrador);
        admin.productos().ponerMarca(cinco.subList(3, 4), "Alpura", administrador);
        var marcas = EscritosDosFormas.buscar(admin.productos().listar()).stream().filter(EscritosDosFormas::esMarca).toList();
        assertEquals(1, marcas.size());
        assertEquals("Lala", marcas.getFirst().principal().texto());
        assertEquals(List.of(cinco.get(2).id()), marcas.getFirst().cambian("Lala").stream().map(ProductoCatalogo::id).toList());
    }
}
