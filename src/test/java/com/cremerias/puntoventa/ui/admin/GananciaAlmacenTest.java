package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GananciaAlmacenTest {

    @Test
    void diceCuantoGanaElAlmacenConElPedido() {
        assertEquals("El almacén gana $200.00 (20 % sobre lo que costó)", DialogoSurtido.ganancia(20000, 100000));
        assertEquals("El almacén gana $10.00 (33.3 % sobre lo que costó)", DialogoSurtido.ganancia(1000, 3000));
        assertEquals("El almacén pierde $5.00 (10 % sobre lo que costó)", DialogoSurtido.ganancia(-500, 5000));
    }

    @Test
    void alAbrirSinProductosNoTruena() {
        assertEquals("", DialogoSurtido.ganancia(0, 0));
    }
}
