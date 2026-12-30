package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.IndicadoresRepository;
import com.cremerias.puntoventa.service.admin.ComisionService;
import com.cremerias.puntoventa.service.admin.CreditoService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Las fallas graves que encontró la prueba completa del sistema: cada una se repite aquí para que no regrese. */
class ArreglosGravesTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private void ejecutar(String sql) {
        Candados.sin(db, c -> c.createStatement().executeUpdate(sql));
    }

    private Sucursal norte() {
        admin.sucursales().guardar(null, "NTE", "Cremería Norte", null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> "NTE".equals(s.codigo())).findFirst().orElseThrow();
    }

    private void surtir(Sucursal a, ProductoCatalogo p, String cantidad) {
        SurtidoService.Detalle s = admin.surtidos().registrar(a, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(p, new BigDecimal(cantidad),
                        p.presentaciones().stream().collect(Collectors.toMap(x -> x.id(), x -> 5000L)))), null, administrador, null);
        recibir(s.resumen().id());
    }

    private void recibir(String surtidoId) {
        admin.recepciones().recibir(Ids.nuevo(), surtidoId, admin.recepciones().porRecibir(surtidoId).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
    }

    private void devolver(Sucursal de, ProductoCatalogo p, String cantidad) {
        admin.devolucionesSucursal().registrar(Ids.nuevo(), de, List.of(new DevolucionSucursalService.Linea(p,
                new BigDecimal(cantidad), EstadoProducto.VENDIBLE)), "No se vendió", true, administrador);
    }

    // ---------------------------------------------------------------- usuario cambiado con la sesión abierta

    @Test
    void quienDeshabilitaronYaNoVendeNiMueveDinero() {
        Turno turno = caja.abrir(cajero, 50000);
        Ticket antes = vender(turno, articulo(LECHE), "1");
        assertTrue(auth.sigueVigente(cajero));
        ejecutar("UPDATE usuarios SET activo = 0 WHERE usuario = 'cajero'");

        assertFalse(auth.sigueVigente(cajero));
        assertThrows(IllegalStateException.class, () -> vender(turno, articulo(LECHE), "1"));
        assertThrows(IllegalStateException.class, () -> caja.registrarMovimiento(turno, CajaService.TipoMovimiento.ENTRADA,
                100, "Cambio", cajero.usuario(), null));
        assertThrows(IllegalStateException.class,
                () -> ventas.cancelar(antes.ventaId(), turno, cajero.usuario(), supervisor, "Error"));
        // Su corte sí se puede hacer: el dinero de la caja tiene que cuadrar.
        assertDoesNotThrow(() -> caja.cerrar(turno, 50000, null, administrador));
        assertThrows(IllegalStateException.class, () -> caja.abrir(cajero, 0));
    }

    @Test
    void quienDejoDeSerAdministradorNoCreaNiCambiaUsuarios() {
        admin.usuarios().crear("Otro Admin", "otro", "clave1234".toCharArray(), Rol.ADMINISTRADOR, almacen.id(), administrador);
        Usuario otro = entrar("otro", "clave1234").usuario();
        ejecutar("UPDATE usuarios SET rol = 'CAJERO' WHERE usuario = 'otro'");

        assertThrows(IllegalStateException.class, () -> admin.usuarios().crear("X", "equis", "clave1234".toCharArray(),
                Rol.ADMINISTRADOR, almacen.id(), otro));
        assertThrows(IllegalStateException.class,
                () -> admin.usuarios().cambiarPassword(cajero.usuario(), "clave1234".toCharArray(), otro));
        assertThrows(IllegalStateException.class, () -> admin.usuarios().cambiarActivo(cajero.usuario(), false, otro));
        assertThrows(IllegalStateException.class, () -> admin.usuarios().editar(cajero.usuario(), "X", "cajero",
                Rol.CAJERO, matriz.id(), otro));
    }

    // ---------------------------------------------------------------- turno de otra tienda

    @Test
    void nadieVendeEnElTurnoDeOtraTienda() {
        Sucursal norte = norte();
        Turno turno = caja.abrir(cajero, 50000);
        ejecutar("UPDATE usuarios SET sucursal_id = '" + norte.id() + "' WHERE usuario = 'supervisor'");
        Sesion deNorte = entrar("supervisor", "super123");
        BigDecimal hay = existencia(catalogoAdmin(LECHE).id(), matriz.id());

        List<VentaService.Renglon> renglones = List.of(new VentaService.Renglon(articulo(LECHE), BigDecimal.ONE));
        assertThrows(IllegalStateException.class, () -> ventas.registrar(renglones, List.of(
                new com.cremerias.puntoventa.model.Pago(com.cremerias.puntoventa.model.MetodoPago.EFECTIVO, 100000, null)),
                deNorte, turno));
        assertThrows(IllegalStateException.class, () -> caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO,
                40000, "Retiro", deNorte.usuario(), deNorte.usuario()));
        assertEquals(0, hay.compareTo(existencia(catalogoAdmin(LECHE).id(), matriz.id())));
        assertEquals(50000, caja.resumen(turno).efectivoEsperado());
        // El administrador trabaja en todas.
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, 100, "Retiro", administrador, null);
    }

    // ---------------------------------------------------------------- saldo a favor

    @Test
    void loQueDevuelveYaPagadoLeQuedaAFavorYSeDescuentaDelProximoSurtido() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        surtir(norte, leche, "10");
        long debia = admin.credito().saldo(norte.id());
        assertTrue(debia > 0);
        admin.credito().abonar(norte, debia, null, administrador);
        devolver(norte, leche, "10");
        assertEquals(-debia, admin.credito().saldo(norte.id()), "antes se perdía");
        assertEquals(Dinero.formatear(debia) + " a favor", Dinero.saldo(-debia));
        assertThrows(IllegalArgumentException.class, () -> admin.credito().abonar(norte, 1, null, administrador));

        surtir(norte, leche, "10");
        assertEquals(0, admin.credito().saldo(norte.id()));
        assertTrue(admin.credito().notasPendientes(norte.id(), LocalDate.now()).isEmpty());
    }

    @Test
    void siMandaDeMasLoQueSobraLeQuedaAFavor() {
        surtir(matriz, catalogoAdmin(LECHE), "2");
        long debia = admin.credito().saldo(matriz.id());
        Turno turno = caja.abrir(cajero, debia + 5000);
        caja.registrarMovimiento(turno, CajaService.TipoMovimiento.RETIRO, debia + 5000,
                com.cremerias.puntoventa.model.PagoAlmacen.CONCEPTO, supervisor, null);
        var pago = admin.credito().porConfirmar(List.of(matriz), administrador).getFirst();
        CreditoService.Abono abono = admin.credito().confirmar(pago, administrador);
        assertEquals(-5000, abono.saldoNuevo());
        assertEquals(-5000, admin.credito().saldo(matriz.id()));
        assertTrue(admin.credito().porConfirmar(List.of(matriz), administrador).isEmpty());
    }

    // ---------------------------------------------------------------- de tienda a tienda sin pasar la deuda

    @Test
    void regresarLoQueNoSeLeCobroNoBorraSuDeuda() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        ProductoCatalogo otro = admin.productos().listar().stream()
                .filter(p -> p.unidad() == Unidad.PZA && !p.id().equals(leche.id())
                        && existencia(p.id(), almacen.id()).compareTo(new BigDecimal("3")) >= 0).findFirst().orElseThrow();
        surtir(norte, otro, "3");
        long debe = admin.credito().saldo(norte.id());
        assertTrue(debe > 0);
        String envio = Ids.nuevo();
        admin.traslados().enviar(envio, matriz, norte, List.of(new TrasladoService.Linea(leche, new BigDecimal("5"))), false,
                administrador);
        recibir(envio);
        assertEquals(debe, admin.credito().saldo(norte.id()));
        devolver(norte, leche, "5");
        assertEquals(debe, admin.credito().saldo(norte.id()));
    }

    // ---------------------------------------------------------------- gramaje

    @Test
    void corregirElGramajeNoCambiaLosKilosNiLosBonosDeAntes() {
        ProductoCatalogo p = catalogoAdmin(LECHE);
        gramaje(p, "125");
        Turno turno = caja.abrir(cajero, 0);
        BigDecimal antes = kilos();
        vender(turno, articulo(LECHE), "4");
        mismo("500", kilos().subtract(antes));
        admin.comisiones().guardar(new ComisionService.Regla(null, null, "Meta", ComisionService.Tipo.META_CANTIDAD,
                ComisionService.Medida.GRAMOS, p.id(), p.nombre(), Unidad.PZA, new BigDecimal("700"), 0, 5000,
                ComisionService.Periodo.DIARIO, null, null, null, null, true), administrador);
        assertEquals(0, bono());

        gramaje(catalogoAdmin(LECHE), "200");
        mismo("500", kilos().subtract(antes));
        assertEquals(0, bono(), "no llegó a la meta con el gramaje que tenía al venderse");
        vender(turno, articulo(LECHE), "1");
        mismo("700", kilos().subtract(antes));
        assertEquals(5000, bono());
    }

    private void gramaje(ProductoCatalogo p, String gramos) {
        admin.productos().guardar(new ProductoAdminService.Datos(p.id(), p.nombre(), "Lácteos", null, null, null, p.unidad(),
                false, Disponibilidad.REGULAR, null, p.presentaciones(), List.of(), new BigDecimal(gramos), null, null),
                administrador);
    }

    private BigDecimal kilos() {
        return db.con(c -> new IndicadoresRepository().kilosVendidosGramos(c, matriz.id(),
                Instant.now().minusSeconds(86400), Instant.now().plusSeconds(86400)));
    }

    private long bono() {
        return admin.comisiones().calcular(LocalDate.now(), LocalDate.now()).stream()
                .filter(g -> g.regla().tipo() == ComisionService.Tipo.META_CANTIDAD)
                .mapToLong(ComisionService.Ganada::comisionCentavos).sum();
    }
}
