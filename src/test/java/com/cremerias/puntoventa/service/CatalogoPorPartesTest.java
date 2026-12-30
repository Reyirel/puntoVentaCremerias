package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Turno;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Al cobrar solo se releen los productos de la venta: tiene que quedar igual que releyendo toda la tienda. */
class CatalogoPorPartesTest extends EscenarioBase {

    private void vender(Producto p, String cantidad) {
        Turno turno = caja.turnoAbierto().orElseGet(() -> caja.abrir(cajero, 50000));
        ventas.registrar(List.of(new VentaService.Renglon(p, new BigDecimal(cantidad))),
                List.of(new com.cremerias.puntoventa.model.Pago(com.cremerias.puntoventa.model.MetodoPago.EFECTIVO,
                        10_000_000, null)), cajero, turno);
    }

    @Test
    void quedaIgualQueReleyendoTodaLaTienda() {
        Producto leche = articulo("Leche entera 1 L");
        List<Producto> antes = catalogo.todos();
        vender(leche, "2");
        catalogo.recargar(List.of(leche.productoId()));
        List<Producto> porPartes = catalogo.todos();
        assertNotEquals(antes, porPartes);
        catalogo.recargar();
        assertEquals(catalogo.todos(), porPartes);
        assertEquals(leche.existencia().subtract(new BigDecimal("2")), catalogo.porId(leche.id()).orElseThrow().existencia());
    }

    @Test
    void loQueSeDejaDeVenderSaleYVuelve() {
        Producto leche = articulo("Leche entera 1 L");
        List<Producto> todos = catalogo.todos();
        activo(leche, 0);
        catalogo.recargar(List.of(leche.productoId()));
        List<Producto> sinLeche = catalogo.todos();
        assertEquals(0, sinLeche.stream().filter(p -> p.productoId().equals(leche.productoId())).count());
        assertEquals(java.util.Optional.empty(), catalogo.resolverCodigo(leche.codigoBarras()));
        activo(leche, 1);
        catalogo.recargar(List.of(leche.productoId()));
        assertEquals(todos, catalogo.todos());
    }

    @Test
    void elRepasoDeFondoTraeLoDeLasDemas() {
        Producto leche = articulo("Leche entera 1 L");
        Producto queso = articulo("Queso Oaxaca");
        vender(queso, "0.500");
        catalogo.recargar(List.of(leche.productoId()));
        assertEquals(queso.existencia(), catalogo.porId(queso.id()).orElseThrow().existencia());
        catalogo.repasar();
        BigDecimal medio = new BigDecimal("0.500");
        assertEquals(queso.existencia().subtract(queso.base(medio)).subtract(queso.mermaBase(medio)).setScale(3, java.math.RoundingMode.HALF_UP), catalogo.porId(queso.id()).orElseThrow().existencia());
    }

    private void activo(Producto p, int si) {
        db.enTransaccion(c -> {
            try (var ps = c.prepareStatement("UPDATE productos SET activo = ? WHERE id = ?")) {
                ps.setInt(1, si);
                ps.setString(2, p.productoId());
                return ps.executeUpdate();
            }
        });
    }
}
