package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CifrasTest {

    @Test
    void elNumeroIntermedioSeEscribeIgualQueElFinal() {
        assertEquals("$1,250.50", Cifras.partes("$98,765.40").con(1250.5));
        assertEquals("-$12.00", Cifras.partes("-$1,300.00").con(12));
        assertEquals("7", Cifras.partes("1,204").con(7));
        assertEquals("12.5%", Cifras.partes("80.1%").con(12.5));
        assertEquals("3.250 kg", Cifras.partes("18.400 kg").con(3.25));
    }

    @Test
    void loQueQuedaAbajoDeCeroSeReconoce() {
        assertEquals(-1300, Cifras.partes("-$1,300.00").conSigno());
        assertEquals(1300, Cifras.partes("$1,300.00").conSigno());
    }

    @Test
    void loQueNoEsUnTotalNoSeMueve() {
        for (String t : new String[]{"—", "Sin meta", "10:30", "3 de 5", "29 dic", "007", "C-000123", "10 a 11 h", "", null}) {
            assertNull(Cifras.partes(t), t);
        }
    }
}
