package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.PrecioCaja;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Tarifa;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.admin.HistoriaProductoService;
import com.cremerias.puntoventa.service.admin.UsuarioService;
import com.cremerias.puntoventa.util.FechaSql;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cuarta ronda, lo menor de la caja. */
class MenoresDeLaCajaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private void sql(String sql) {
        Candados.sin(db, c -> c.createStatement().executeUpdate(sql));
    }

    @Test
    void loDeshabilitadoMientrasEstabaEnLaVentaNoSeCobra() {
        Turno turno = caja.abrir(cajero, 0);
        Producto leche = articulo(LECHE);
        BigDecimal antes = existencia(leche.productoId(), matriz.id());
        sql("UPDATE productos SET activo = 0 WHERE id = '" + leche.productoId() + "'");
        var error = assertThrows(IllegalStateException.class, () -> vender(turno, leche, "1"));
        assertEquals(LECHE + " ya no se vende. Quítalo para cobrar lo demás.", error.getMessage());
        mismo(antes.toPlainString(), existencia(leche.productoId(), matriz.id()));
        sql("UPDATE productos SET activo = 1 WHERE id = '" + leche.productoId() + "'");
        vender(turno, leche, "1");
    }

    @Test
    void laHistoriaCuentaTicketsYNoInventaExistencias() {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        BigDecimal habia = existencia(leche.id(), matriz.id());
        String[][] movimientos = {{"VENTA", "-3", "t1", "18:00:00"}, {"VENTA", "-5", "t1", "18:00:00"},
                {"SURTIDO_ENTRADA", "10", "s1", "19:00:00"}, {"VENTA", "-5", "t2", "20:00:00"}, {"MERMA", "-1", "m1", "20:00:00"},
                {"VENTA", "-1", "t3", "20:30:00"}};
        for (String[] m : movimientos) {
            sql("INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, tipo, cantidad, referencia_id, fecha) VALUES ('"
                    + Ids.nuevo() + "', '" + leche.id() + "', '" + matriz.id() + "', '" + m[0] + "', " + m[1] + ", '" + m[2]
                    + "', '2030-01-01T" + m[3] + "Z')");
        }
        var h = new HistoriaProductoService(db).historia(leche.id(), matriz.id(), 4);
        assertEquals(List.of("MERMA", "VENTA", "SURTIDO_ENTRADA", "VENTA"), h.stream().map(HistoriaProductoService.Evento::tipo).toList());
        assertEquals("Se vendió en 2 tickets", HistoriaProductoService.titulo(h.get(1)));
        assertEquals("Se vendió", HistoriaProductoService.titulo(h.get(3)), "un ticket que tomó de dos entradas es uno");
        mismo(habia.subtract(new BigDecimal("8")).toPlainString(), h.get(3).despues());
        mismo(habia.add(new BigDecimal("2")).toPlainString(), h.get(2).despues());
        mismo(habia.subtract(new BigDecimal("5")).toPlainString(), h.getFirst().despues());
    }

    @Test
    void lasContrasenasMasConocidasNoSeAceptan() {
        UsuarioService usuarios = admin.usuarios();
        for (String clave : List.of("Admin123", "password", "1234567890")) {
            assertThrows(IllegalArgumentException.class, () -> usuarios.crear("Persona Nueva", "nueva", clave.toCharArray(),
                    Rol.ADMINISTRADOR, almacen.id(), administrador), clave);
        }
        assertThrows(IllegalArgumentException.class, () -> usuarios.crear("Persona Nueva", "nueva", "12121212".toCharArray(),
                Rol.CAJERO, matriz.id(), administrador));
        usuarios.crear("Persona Nueva", "nueva", "queso842".toCharArray(), Rol.CAJERO, matriz.id(), administrador);
    }

    @Test
    void elPrecioDeCajaDiceCuantasPiezasAunqueSeLlevePorKilos() {
        var r = PrecioCaja.aplicar(new BigDecimal("0.400"), Map.of("l", 4500L), List.of(new PrecioCaja.Caja("c", "Caja 10 barras",
                new BigDecimal("4"), Map.of("l", 40000L))), List.of(new Tarifa.Parte("l", new BigDecimal("4.8"), 0)), 54000);
        assertEquals("10 pzas a precio de Caja 10 barras", r.detalle());
        assertEquals(49000, r.importe());
    }

    @Test
    void elDiaDeLasConsultasEsElDeMexico() {
        assertEquals(LocalDate.now().toString(), consultar("SELECT " + FechaSql.hoy()));
        assertEquals("2026-12-28", consultar("SELECT " + FechaSql.dia("'2026-12-29T04:30:00Z'")));
        assertEquals("2026-12-29", consultar("SELECT " + FechaSql.dia("'2026-12-29T07:00:00Z'")));
        assertTrue(new com.cremerias.puntoventa.service.admin.QueComprarService(db).sugerencias(30) != null);
    }
}
