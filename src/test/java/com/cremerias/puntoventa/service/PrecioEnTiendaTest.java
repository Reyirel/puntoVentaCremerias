package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Turno;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cambiar el precio de lo que ya está en la tienda. */
class PrecioEnTiendaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private String donde(ProductoCatalogo p) {
        return " FROM lote_precios x JOIN lotes l ON l.id = x.lote_id WHERE l.sucursal_id = '" + matriz.id()
                + "' AND x.presentacion_id = '" + p.principal().id() + "'";
    }

    @Test
    void laCajaCobraElPrecioNuevoYLoVendidoNoCambia() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        Turno turno = caja.abrir(cajero, 0);
        long antes = vender(turno, articulo(LECHE), "1").totalCentavos();
        long nuevo = antes + 350;
        db.con(c -> c.createStatement().execute("UPDATE sync_outbox SET enviado_en = '2026-01-01T00:00:00.000Z'"));

        assertEquals(List.of(matriz), admin.precioEnTienda().cambiar(leche, List.of(matriz),
                Map.of(leche.principal().id(), nuevo), "Subió el costo", administrador));

        assertEquals(nuevo, vender(turno, articulo(LECHE), "1").totalCentavos());
        assertEquals(antes, numero("SELECT MIN(total_centavos) FROM ventas"));
        assertEquals(numero("SELECT COUNT(*)" + donde(leche) + " AND x.cambiado_en IS NOT NULL"),
                numero("SELECT COUNT(*) FROM sync_outbox WHERE tabla = 'lote_precios' AND enviado_en IS NULL"));
        assertTrue(consultar("SELECT descripcion FROM bitacora WHERE accion = 'PRECIO_EN_TIENDA'").contains("Motivo: Subió el costo"));
        // Lo siguiente que se surta propone el precio nuevo.
        assertEquals(nuevo, admin.surtidos().preciosSugeridos(matriz.id(), leche.id()).get(leche.principal().id()));
        // Repetirlo no cambia nada.
        assertTrue(admin.precioEnTienda().cambiar(leche, List.of(matriz), Map.of(leche.principal().id(), nuevo), "Subió el costo",
                administrador).isEmpty());
    }

    @Test
    void conElRelojAtrasadoElCambioNuevoQuedaDespuesDelAnterior() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        db.con(c -> c.createStatement().execute("UPDATE lote_precios SET cambiado_en = '2099-01-01T00:00:00.000Z'"));
        admin.precioEnTienda().cambiar(leche, List.of(matriz), Map.of(leche.principal().id(), 9900L), "Subió el costo", administrador);
        assertEquals("2099-01-01T00:00:00.001Z", consultar("SELECT MAX(x.cambiado_en)" + donde(leche)));
    }

    @Test
    void soloElAdministradorYNuncaEnCero() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        String id = leche.principal().id();
        assertThrows(RuntimeException.class, () -> admin.precioEnTienda().cambiar(leche, List.of(matriz), Map.of(id, 100L), "Subió el costo",
                supervisor));
        assertThrows(IllegalArgumentException.class, () -> admin.precioEnTienda().cambiar(leche, List.of(matriz),
                Map.of(id, 0L), "Subió el costo", administrador));
        assertThrows(IllegalArgumentException.class, () -> admin.precioEnTienda().cambiar(leche, List.of(matriz),
                Map.of(id, 100L), " ", administrador));
        assertEquals(0, numero("SELECT COUNT(*) FROM lote_precios WHERE cambiado_en IS NOT NULL"));
        assertTrue(admin.precioEnTienda().costoMayor(leche.id(), List.of(matriz)) > 0);
    }
}
