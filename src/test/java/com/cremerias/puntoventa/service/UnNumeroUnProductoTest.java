package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.LecturaCodigo;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Un número es de un solo producto, y la venta de un cambio conserva su devolución aunque se cierre el programa. */
class UnNumeroUnProductoTest extends EscenarioBase {

    private void poner(ProductoCatalogo p, String clave, String inventario) {
        admin.productos().guardar(new ProductoAdminService.Datos(p.id(), p.nombre(), p.categoria(), p.marca(), clave, inventario,
                p.unidad(), p.sujetoMerma(), p.disponibilidad(), p.temporada(), p.presentaciones(), List.of(),
                p.gramajeGramos() == null ? new BigDecimal("1000") : p.gramajeGramos(), null, p.avisoSinVenta()), p.id(),
                administrador);
    }

    @Test
    void laClaveDeUnoNoPuedeSerElCodigoDeInventarioDeOtro() {
        ProductoCatalogo a = admin.productos().listar().getFirst();
        ProductoCatalogo z = admin.productos().listar().getLast();
        poner(a, null, "777");
        var falla = assertThrows(IllegalArgumentException.class, () -> poner(z, "777", null));
        assertTrue(falla.getMessage().contains(a.nombre()), falla.getMessage());
        poner(a, "777", "777");
    }

    @Test
    void loQueYaEstabaRepetidoSeLeeIgualQueEnLaCajaYDejaCorregirLoDemas() {
        ProductoCatalogo a = admin.productos().listar().getFirst();
        ProductoCatalogo z = admin.productos().listar().getLast();
        poner(a, null, "778");
        db.con(c -> c.createStatement().executeUpdate("UPDATE productos SET clave = '778' WHERE id = '" + z.id() + "'"));
        assertEquals(z.id(), LecturaCodigo.interpretar("778", admin.productos().listar()).orElseThrow().producto().id());
        poner(a, null, "778");
    }
}
