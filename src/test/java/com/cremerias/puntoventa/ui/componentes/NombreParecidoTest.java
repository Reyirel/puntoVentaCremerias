package com.cremerias.puntoventa.ui.componentes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class NombreParecidoTest {

    private static final List<String> PRODUCTOS = List.of("Leche Entera 1L", "Queso Oaxaca", "Crema ácida 500 gr",
            "Yogur natural", "Pan");

    private static Optional<String> parecido(String escrito) {
        return NombreParecido.buscar(escrito, PRODUCTOS);
    }

    @Test
    void reconoceLoMismoEscritoDistinto() {
        assertEquals(Optional.of("Leche Entera 1L"), parecido("leche entera 1 lt"));
        assertEquals(Optional.of("Leche Entera 1L"), parecido("LECHE  ENTERA 1 litro"));
        assertEquals(Optional.of("Crema ácida 500 gr"), parecido("crema acida 500g"));
        assertEquals(Optional.of("Queso Oaxaca"), parecido("Oaxaca queso"));
    }

    @Test
    void reconoceUnaLetraCambiada() {
        assertEquals(Optional.of("Queso Oaxaca"), parecido("Queso Oxaca"));
        assertEquals(Optional.of("Yogur natural"), parecido("Yogurt natural"));
    }

    @Test
    void noMolestaConNombresDistintosNiCortos() {
        assertTrue(parecido("Leche deslactosada 1L").isEmpty());
        assertTrue(parecido("Queso panela").isEmpty());
        assertTrue(parecido("Pa").isEmpty());
        assertTrue(parecido("Pon").isEmpty(), "Con nombres cortos solo cuenta si es igual");
    }
}
