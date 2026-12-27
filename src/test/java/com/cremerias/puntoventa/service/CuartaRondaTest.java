package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Errores que salieron al probar un día completo de trabajo: cada uno tiene aquí su prueba para que no regrese. */
class CuartaRondaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private static final String REFRESCO = "Refresco de cola 600 ml";

    @AfterEach
    void regresarElReloj() {
        Tiempo.usarReloj(null);
    }

    private VentaService.Renglon renglon(String articulo, String cantidad) {
        return new VentaService.Renglon(articulo(articulo), new BigDecimal(cantidad));
    }

    private void devolver(Ticket t, Turno turno, int... renglones) {
        DevolucionService devoluciones = new DevolucionService(db, dispositivo);
        var venta = devoluciones.venta(t.ventaId());
        List<DevolucionService.LineaDevolucion> lineas = new ArrayList<>();
        for (int i : renglones) {
            var r = venta.renglones().get(i);
            lineas.add(new DevolucionService.LineaDevolucion(r.ventaDetalleId(), r.cantidadVendida(),
                    DevolucionService.EstadoProducto.VENDIBLE));
        }
        devoluciones.registrar(Ids.nuevo(), t.ventaId(), lineas, DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "Venía mal", turno, cajero.usuario(), supervisor);
    }

    private String surtir(String producto, String cantidad, long precioBase) {
        ProductoCatalogo p = catalogoAdmin(producto);
        var linea = new SurtidoService.Linea(p, new BigDecimal(cantidad), p.presentaciones().stream().collect(Collectors.toMap(
                Presentacion::id, x -> x.factor().multiply(BigDecimal.valueOf(precioBase)).longValue())));
        return admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO, List.of(linea), null, administrador, null)
                .resumen().id();
    }

    private void recibir(String surtidoId) {
        var lineas = admin.recepciones().porRecibir(surtidoId).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList();
        admin.recepciones().recibir(Ids.nuevo(), surtidoId, lineas, null, supervisor);
    }

    @Test
    void seDevuelveElMismoProductoVendidoEnDosRenglones() {
        Turno turno = caja.abrir(cajero, 0);
        String id = catalogoAdmin(LECHE).id();
        BigDecimal antes = existencia(id, matriz.id());
        Ticket juntos = vender(turno, List.of(renglon(LECHE + " · Caja 12 pzas", "1"), renglon(LECHE, "3")));
        devolver(juntos, turno, 0, 1);
        assertEquals(0, antes.compareTo(existencia(id, matriz.id())));
        Ticket separados = vender(turno, List.of(renglon(LECHE, "3"), renglon(LECHE + " · Caja 12 pzas", "1")));
        devolver(separados, turno, 0);
        devolver(separados, turno, 1);
        assertEquals(0, antes.compareTo(existencia(id, matriz.id())));
    }

    @Test
    void noSeCancelaSiYaNoHayEfectivoParaRegresarlo() {
        Turno turno = caja.abrir(cajero, 0);
        Ticket t = vender(turno, articulo(LECHE), "10");
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, t.totalCentavos(), "Retiro", cajero.usuario(), supervisor);
        assertThrows(RuntimeException.class,
                () -> ventas.cancelar(t.ventaId(), turno, cajero.usuario(), supervisor, "Se cobró dos veces"));
        assertEquals("COMPLETADA", consultar("SELECT estado FROM ventas WHERE id = '" + t.ventaId() + "'"));
    }

    @Test
    void unaPiezaNoSeVendeEnDecimales() {
        Turno turno = caja.abrir(cajero, 0);
        assertThrows(RuntimeException.class, () -> vender(turno, articulo(LECHE), "1.5"));
    }

    @Test
    void laPresentacionNuevaSeVendeTambienConLaMercanciaDeAntes() {
        ProductoCatalogo p = catalogoAdmin(REFRESCO);
        List<Presentacion> pr = new ArrayList<>(p.presentaciones());
        pr.add(new Presentacion(null, null, "Caja 12", false, new BigDecimal("12"), "7509990001234", false, true));
        admin.productos().guardar(new ProductoAdminService.Datos(p.id(), p.nombre(), "Abarrotes", null, p.clave(), p.codigoInventario(),
                p.unidad(), false, Disponibilidad.REGULAR, null, pr, List.of(), new BigDecimal("1000"), BigDecimal.ZERO, null), administrador);
        recibir(surtir(REFRESCO, "12", 2000));
        Turno turno = caja.abrir(cajero, 0);
        // Hay 12 piezas nuevas con precio de caja; las otras 24 salen de lo que ya estaba y no pueden irse gratis.
        Ticket t = vender(turno, articulo(REFRESCO + " · Caja 12"), "3");
        assertEquals(3 * 24000, t.totalCentavos());
    }

    @Test
    void loQueVieneEnCaminoNoSeVendeNiSeRegresa() {
        ProductoCatalogo p = catalogoAdmin(REFRESCO);
        BigDecimal piso = existencia(p.id(), matriz.id());
        surtir(REFRESCO, "10", 2000);
        assertEquals(0, piso.compareTo(db.con(c -> LoteRepository.sumar(new LoteRepository().enPiso(c, p.id(), matriz.id())))));
        assertEquals(0, piso.add(BigDecimal.TEN).compareTo(existencia(p.id(), matriz.id())));
        Turno turno = caja.abrir(cajero, 0);
        assertThrows(RuntimeException.class, () -> ventas.registrar(
                List.of(new VentaService.Renglon(articulo(REFRESCO), piso.add(BigDecimal.ONE))),
                List.of(new Pago(MetodoPago.EFECTIVO, 10_000_000, null)), cajero, turno));
    }

    @Test
    void loCaducadoNoSeMandaALasTiendas() {
        ProductoCatalogo p = catalogoAdmin(REFRESCO);
        for (String lote : lotesDelAlmacen(p.id())) {
            admin.caducidades().poner(administrador, lote, LocalDate.now().minusDays(1));
        }
        assertThrows(RuntimeException.class, () -> surtir(REFRESCO, "1", 2000));
    }

    private List<String> lotesDelAlmacen(String productoId) {
        return List.of(consultar("SELECT GROUP_CONCAT(id) FROM lotes WHERE producto_id = '" + productoId
                + "' AND sucursal_id = '" + almacen.id() + "'").split(","));
    }

    @Test
    void elPermisoDeUnDiaNoSirveParaOtro() {
        ZoneId zona = ZoneId.systemDefault();
        Instant[] ahora = {null};
        Clock reloj = new Clock() {
            @Override
            public ZoneId getZone() {
                return zona;
            }

            @Override
            public Clock withZone(ZoneId z) {
                return this;
            }

            @Override
            public Instant instant() {
                return ahora[0];
            }
        };
        LocalDateTime domingo = LocalDate.of(2026, 11, 1).atTime(11, 0);
        ahora[0] = domingo.atZone(zona).toInstant();
        Tiempo.usarReloj(reloj);
        db.con(c -> c.createStatement().executeUpdate("DELETE FROM sesiones"));
        AuthService conReloj = new AuthService(db, new PasswordHasher(4), reloj, dispositivo);
        List<HorarioDia> semana = new ArrayList<>();
        for (DayOfWeek d : DayOfWeek.values()) {
            semana.add(new HorarioDia(d, d != DayOfWeek.SUNDAY, LocalTime.of(9, 0), LocalTime.of(18, 0), null, null));
        }
        AccesoService accesos = conReloj.accesos();
        accesos.guardarHorario(cajero.usuario(), semana, administrador);
        assertInstanceOf(ResultadoLogin.Rechazado.class, entra(conReloj));
        accesos.autorizar(accesos.pendientes().getFirst().id(), administrador);
        ahora[0] = domingo.plusDays(24).withHour(20).atZone(zona).toInstant();
        assertInstanceOf(ResultadoLogin.Rechazado.class, entra(conReloj), "El permiso del domingo ya no vale");
        accesos.autorizar(accesos.pendientes().getFirst().id(), administrador);
        assertInstanceOf(ResultadoLogin.Exitoso.class, entra(conReloj), "El de hoy sí");
    }

    private ResultadoLogin entra(AuthService servicio) {
        return servicio.iniciarSesion("cajero", "cajero123".toCharArray(), ModoConexion.OFFLINE);
    }
}
