package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.CategoriaGasto;
import com.cremerias.puntoventa.model.Gasto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.TipoGasto;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Al editar algo, el Historial dice qué cambió: cómo estaba y cómo quedó. */
class HistorialQueCambioTest extends EscenarioBase {

    private String ultimo() {
        return db.con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT descripcion FROM bitacora ORDER BY rowid DESC LIMIT 1")) {
                return rs.next() ? rs.getString(1) : "";
            }
        });
    }

    private void editar(ProductoCatalogo p, String nombre, String categoria, String marca) {
        admin.productos().guardar(new ProductoAdminService.Datos(p.id(), nombre, categoria, marca, p.clave(),
                p.codigoInventario(), p.unidad(), p.sujetoMerma(), p.disponibilidad(), p.temporada(), p.presentaciones(),
                List.of(), p.gramajeGramos(), null, p.avisoSinVenta()), administrador);
    }

    @Test
    void elProductoDiceSoloLoQueSeMovio() {
        ProductoCatalogo p = catalogoAdmin("Leche entera 1 L");
        editar(p, p.nombre(), "Refrigerados", p.marca());
        assertEquals(p.nombre() + ": categoría " + p.categoria() + " → Refrigerados", ultimo());
        editar(p, "Leche de vaca 1 L", "Refrigerados", p.marca());
        assertEquals("Leche de vaca 1 L: nombre Leche entera 1 L → Leche de vaca 1 L", ultimo());
        editar(p, "Leche de vaca 1 L", "Refrigerados", p.marca());
        assertEquals("Leche de vaca 1 L: se guardó sin cambios", ultimo());
    }

    @Test
    void sinCambioEnLaCaducidadNoSeAnotaNada() {
        String id = catalogoAdmin("Leche entera 1 L").id();
        long antes = numero("SELECT COUNT(*) FROM bitacora");
        admin.caducidades().pedirSiempre(administrador, id, false);
        assertEquals(antes, numero("SELECT COUNT(*) FROM bitacora"));
        admin.caducidades().pedirSiempre(administrador, id, true);
        assertEquals(antes + 1, numero("SELECT COUNT(*) FROM bitacora"));
    }

    @Test
    void elDineroDiceCuantoDeciaAntes() {
        LocalDate lunes = LocalDate.of(2026, 10, 5);
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 150000, 20000);
        assertFalse(ultimo().contains("→"), ultimo());
        admin.nomina().guardar(administrador, matriz.id(), cajero.usuario().id(), lunes, 170000, 20000);
        assertTrue(ultimo().endsWith("$1,900.00 (sueldo $1,500.00 → $1,700.00)"), ultimo());

        admin.gastos().guardar(new Gasto(null, null, matriz.id(), Instant.now(), CategoriaGasto.values()[0],
                TipoGasto.values()[0], "Renta", 400000, null, null, null), administrador);
        Gasto g = admin.gastos().listar(administrador, matriz.id(), java.time.YearMonth.now()).getFirst();
        admin.gastos().guardar(new Gasto(g.id(), g.folio(), g.sucursalId(), g.fecha(), g.categoria(), g.tipo(), g.concepto(),
                500000, "subió", g.usuarioId(), g.usuario()), administrador);
        assertTrue(ultimo().endsWith("(monto $4,000.00 → $5,000.00, se puso nota subió)"), ultimo());
    }

    @Test
    void elMinimoDeUnProductoDiceCualYCuanto() {
        ProductoCatalogo p = catalogoAdmin("Leche entera 1 L");
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(p, new BigDecimal("4"), new BigDecimal("9"))), administrador);
        admin.limites().guardar(matriz, List.of(new LimitesService.Cambio(p, new BigDecimal("6"), new BigDecimal("9"))), administrador);
        assertEquals(1, numero("SELECT COUNT(*) FROM bitacora WHERE descripcion = '" + matriz.nombre() + ": " + p.nombre()
                + ", mínimo 4 pzas → 6 pzas'"));
    }

    @Test
    void elProveedorYLaSucursalDicenElDatoQueCambio() {
        admin.compras().guardarProveedor(null, "Lácteos Sur", null, "111", null, null, administrador);
        var v = admin.compras().proveedores().stream().filter(x -> x.nombre().equals("Lácteos Sur")).findFirst().orElseThrow();
        admin.compras().guardarProveedor(v.id(), "Lácteos Sur", null, "222", null, null, administrador);
        assertEquals("Lácteos Sur: teléfono 111 → 222", ultimo());
        admin.sucursales().guardar(matriz.id(), matriz.codigo(), "Centro Dos", matriz.direccion(), matriz.telefono(), administrador);
        assertEquals("Centro Dos: nombre " + matriz.nombre() + " → Centro Dos", ultimo());
    }
}
