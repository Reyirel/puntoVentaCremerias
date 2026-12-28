package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Al surtir se avisa si el costo subió y el precio de la tienda se quedó atrás. */
class SubioElCostoTest extends EscenarioBase {

    private ProductoCatalogo queso;

    @BeforeEach
    void productoNuevo() {
        admin.productos().guardar(new ProductoAdminService.Datos(null, "Queso que sube", "Prueba", null, null, null,
                Unidad.KG, false, Disponibilidad.REGULAR, null,
                List.of(new Presentacion(null, null, "Kilo", true, BigDecimal.ONE, null, true, true)), List.of(),
                new BigDecimal("1000"), null, null), administrador);
        queso = catalogoAdmin("Queso que sube");
        admin.compras().guardarProveedor(null, "Proveedor que sube", null, null, null, null, administrador);
    }

    private void ganancia50() {
        admin.precios().guardarRegla(new PreciosService.DatosRegla(null, ReglaPrecio.Canal.PUBLICO,
                ReglaPrecio.Tipo.RECARGO_COSTO, new BigDecimal("50"), null, queso.id(), null, null, LocalDate.now(), null,
                null), administrador);
    }

    private void comprar(long costo) {
        var proveedor = admin.compras().proveedores().stream().filter(p -> p.nombre().equals("Proveedor que sube"))
                .findFirst().orElseThrow();
        admin.compras().registrar(Ids.nuevo(), proveedor, Ids.nuevo(), LocalDate.now(), List.of(new CompraService.Linea(queso,
                null, BigDecimal.TEN, BigDecimal.ZERO, costo)), null, administrador);
    }

    private void surtir(long precio) {
        admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(queso,
                BigDecimal.TEN, Map.of(queso.principal().id(), precio))), null, administrador, null);
    }

    private Optional<SurtidoService.Subida> subida() {
        return admin.surtidos().subioElCosto(matriz.id(), queso, admin.surtidos().costear(queso, BigDecimal.TEN));
    }

    @Test
    void proponeElPrecioConGananciaHastaQueSeCambia() {
        ganancia50();
        comprar(100_00);
        assertTrue(subida().isEmpty(), "la primera vez no hay precio anterior");
        surtir(150_00);
        comprar(140_00);
        assertEquals(100_00, subida().orElseThrow().costoAntes());
        assertEquals(Map.of(queso.principal().id(), 210_00L), subida().orElseThrow().nuevos());

        surtir(150_00); // se fue con el precio de antes
        comprar(140_00);
        assertEquals(Map.of(queso.principal().id(), 210_00L), subida().orElseThrow().nuevos(), "vuelve a avisar");

        surtir(210_00);
        comprar(140_00);
        assertTrue(subida().isEmpty());
    }

    @Test
    void callaSiElCostoNoSubioAunqueElPrecioSeaBajoAProposito() {
        ganancia50();
        comprar(100_00);
        surtir(120_00);
        comprar(100_00);
        assertTrue(subida().isEmpty());
        surtir(120_00);
        comprar(90_00);
        assertTrue(subida().isEmpty());
    }

    @Test
    void callaSiElPrecioSeCambioEnLaTiendaConElCostoNuevo() {
        ganancia50();
        comprar(100_00);
        surtir(150_00);
        comprar(140_00);
        surtir(150_00);
        admin.precioEnTienda().cambiar(queso, List.of(matriz), Map.of(queso.principal().id(), 180_00L), "Subió el costo", administrador);
        comprar(140_00);
        assertTrue(subida().isEmpty());
    }

    @Test
    void sinGananciaSoloDiceQueSubio() {
        comprar(100_00);
        surtir(150_00);
        comprar(140_00);
        assertTrue(subida().orElseThrow().nuevos().isEmpty());
    }
}
