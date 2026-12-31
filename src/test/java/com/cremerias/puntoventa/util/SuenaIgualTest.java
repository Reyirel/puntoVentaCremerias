package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SuenaIgualTest {

    @Test
    void reconoceErroresDeDedoYComoSuena() {
        String[][] casos = {{"queso oxaca", "Queso Oaxaca"}, {"chiguagua", "Queso chihuahua"}, {"chiwawa", "Queso chihuahua"},
                {"machego", "Queso manchego"}, {"keso panela", "Queso panela"}, {"salchisa", "Salchicha de pavo a granel"},
                {"jamon serano", "Jamón serrano"}, {"requezon", "Requesón"},
                {"lehce", "Leche entera 1 L"}, {"qeuso panela", "Queso panela"}};
        for (String[] c : casos) {
            assertTrue(SuenaIgual.responde(c[0], c[1]), c[0]);
        }
    }

    @Test
    void noOfreceCualquierCosa() {
        assertFalse(SuenaIgual.responde("bolillo", "Queso Oaxaca"));
        assertFalse(SuenaIgual.responde("queso oxaca", "Queso panela"));
        assertFalse(SuenaIgual.responde("7501234", "Leche entera 1 L"));
        assertFalse(SuenaIgual.responde("leshe 2", "Leche entera 1 L"));
        assertFalse(SuenaIgual.responde("", "Leche entera 1 L"));
    }
}
