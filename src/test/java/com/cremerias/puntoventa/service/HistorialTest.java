package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.repository.HistorialRepository.Grupo;
import com.cremerias.puntoventa.repository.HistorialRepository.Suceso;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** El Historial junta todo lo que pasó, no solo lo que lleva folio de la oficina. */
class HistorialTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private final LocalDate hoy = LocalDate.now();

    private List<Suceso> todo(String texto, Grupo grupo, String sucursalId) {
        return admin.bitacora().todo(hoy.minusDays(1), hoy, texto, grupo, sucursalId, 2000);
    }

    private static List<String> titulos(List<Suceso> lista) {
        return lista.stream().map(Suceso::titulo).toList();
    }

    @Test
    void salenLasVentasConSusProductosYQuienAbrioLaCaja() {
        Turno turno = caja.abrir(cajero, 50_000);
        Ticket t = vender(turno, articulo(LECHE), "2");
        List<Suceso> ventasYCaja = todo("", Grupo.VENTAS, null);
        assertTrue(titulos(ventasYCaja).containsAll(List.of("Venta", "Caja abierta")));
        Suceso venta = ventasYCaja.stream().filter(s -> t.folio().equals(s.folio())).findFirst().orElseThrow();
        assertEquals(cajero.usuario().nombreCompleto(), venta.usuario());
        assertEquals(matriz.nombre(), venta.lugar());
        assertTrue(venta.detalle().contains("efectivo"), venta.detalle());
        var llevaba = admin.bitacora().detalle(venta).llevaba();
        assertEquals(1, llevaba.size());
        mismo("2", llevaba.getFirst().cantidad());
        assertEquals(t.totalCentavos(), llevaba.getFirst().importe());
        assertEquals(1, todo(t.folio(), null, null).size());
        assertEquals(List.of("Venta"), titulos(todo("leche entera", Grupo.VENTAS, null)), "también se busca por producto");
        assertTrue(todo("", Grupo.VENTAS, almacen.id()).isEmpty(), "el filtro de sucursal también vale para las ventas");
        assertFalse(titulos(todo("", Grupo.PRODUCTOS, null)).contains("Venta"));
    }

    @Test
    void salenLasEntradasLasSalidasYQuienNoPudoEntrar() {
        auth.iniciarSesion("cajero", "equivocada".toCharArray(), com.cremerias.puntoventa.model.ModoConexion.OFFLINE);
        auth.cerrarSesion(cajero, "CIERRE_USUARIO");
        List<Suceso> personas = todo("", Grupo.PERSONAS, null);
        assertTrue(titulos(personas).containsAll(List.of("Entró al sistema", "Salió del sistema", "No pudo entrar")));
        Suceso no = personas.stream().filter(s -> s.titulo().equals("No pudo entrar")).findFirst().orElseThrow();
        assertEquals("Contraseña equivocada", no.detalle());
        assertTrue(no.malo());
    }

    @Test
    void cambiarLaCaducidadYLaClaveDeFacturaTambienQueda() {
        String leche = catalogoAdmin(LECHE).id();
        String lote = admin.caducidades().listar(administrador).stream().filter(e -> e.productoId().equals(leche)).findFirst()
                .orElseThrow().loteId();
        admin.caducidades().poner(administrador, lote, hoy.plusDays(20));
        admin.caducidades().poner(administrador, lote, hoy.plusDays(20)); // lo mismo no se anota dos veces
        admin.caducidades().poner(administrador, lote, hoy.plusDays(25));
        admin.clavesSat().guardar(administrador, leche, "50131702");
        List<String> detalles = todo(LECHE, Grupo.PRODUCTOS, null).stream().map(Suceso::detalle).toList();
        assertEquals(2, detalles.stream().filter(d -> d.contains("caduca el")).count());
        assertEquals(1, detalles.stream().filter(d -> d.contains("(antes ") && d.contains("caduca el")).count());
        assertEquals(1, detalles.stream().filter(d -> d.contains("clave del SAT 50131702")).count());
    }

    @Test
    void loQueAnotoUnaCajaMasNuevaNoSeEsconde() {
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO bitacora (id, folio, fecha, accion, entidad, descripcion)"
                + " VALUES ('x', 'ZZZ-1-000001', '" + com.cremerias.puntoventa.util.Tiempo.ahora() + "', 'COSA_NUEVA', 'x', 'algo')"));
        Suceso s = todo("ZZZ", null, null).getFirst();
        assertEquals("Cosa nueva", s.titulo());
        assertEquals(Grupo.CONFIGURACION, s.grupo());
        assertEquals(1, todo("ZZZ", Grupo.CONFIGURACION, null).size());
    }
}
