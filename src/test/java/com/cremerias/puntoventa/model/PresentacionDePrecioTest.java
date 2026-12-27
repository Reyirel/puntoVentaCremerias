package com.cremerias.puntoventa.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** En la caja, el precio de una caja de 12 no puede decir «por pieza». */
class PresentacionDePrecioTest {

    @Test
    void elPrecioDiceDeQueEs() {
        assertEquals("caja", Producto.presentacionDe("Leche entera 1 L · Caja 12 pzas"));
        assertEquals("bolsa", Producto.presentacionDe("Bolillo · Bolsa 10 pzas"));
        assertEquals("paquete", Producto.presentacionDe("Agua natural 1 L · 12 pzas"));
        assertEquals("paquete", Producto.presentacionDe("Agua natural 1 L"));
        assertEquals("cajas", Producto.enPlural("caja"));
        assertEquals("costales", Producto.enPlural("costal"));
        assertEquals("six", Producto.enPlural("six"));
    }
}
