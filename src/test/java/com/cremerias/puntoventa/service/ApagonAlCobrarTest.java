package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.LineaVenta;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Turno;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Maestro P23: si se va la luz al cobrar, la venta no se vuelve a cobrar; y si no se cobró, no se pierde. */
class ApagonAlCobrarTest extends EscenarioBase {

    @Test
    void laVentaCobradaYaNoSeRecuperaYLaQueFalloSi() {
        VentaEsperaService espera = new VentaEsperaService(db);
        Turno turno = caja.abrir(cajero, 0);
        Producto refresco = articulo("Refresco de cola 600 ml");
        String yo = cajero.usuario().id();
        espera.autoguardar(yo, List.of(new LineaVenta(refresco, BigDecimal.ONE)));
        espera.autoguardar(administrador.id(), List.of(new LineaVenta(refresco, BigDecimal.ONE)));

        assertThrows(IllegalStateException.class, () -> vender(turno, refresco, "99999"));
        assertTrue(espera.autoguardado(yo).isPresent(), "no se cobró: sigue en curso");

        vender(turno, refresco, "1"); // aquí se apaga: la pantalla ya no alcanza a borrar nada
        assertTrue(espera.autoguardado(yo).isEmpty(), "ya se cobró");
        assertTrue(espera.autoguardado(administrador.id()).isPresent(), "la de otra persona no se toca");
    }
}
