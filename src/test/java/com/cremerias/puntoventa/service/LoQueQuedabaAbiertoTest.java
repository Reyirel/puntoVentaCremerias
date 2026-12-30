package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.admin.ComisionService.Extras;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Reparto;
import com.cremerias.puntoventa.service.admin.ComisionService.Tipo;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo último que quedaba abierto de la tercera ronda de probadores. */
class LoQueQuedabaAbiertoTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private static final LocalDate LUNES = LocalDate.of(2026, 3, 2);

    // ---- Contraseñas ----

    private void alta(String usuario, String clave, Rol rol) {
        admin.usuarios().crear("Persona " + usuario, usuario, clave.toCharArray(), rol,
                rol == Rol.ADMINISTRADOR ? almacen.id() : matriz.id(), administrador);
    }

    @Test
    void lasContrasenasFacilesNoSeAceptan() {
        for (String facil : List.of("12345678", "87654321", "11111111", "abcdefgh", "Marisol8", "queso78", "corta")) {
            assertThrows(IllegalArgumentException.class, () -> alta("marisol8", facil, Rol.CAJERO), facil);
        }
        assertDoesNotThrow(() -> alta("marisol8", "queso789", Rol.CAJERO));
        assertThrows(IllegalArgumentException.class, () -> alta("jefa", "queso78", Rol.ADMINISTRADOR), "todas piden 8");
        assertDoesNotThrow(() -> alta("jefa", "queso789", Rol.ADMINISTRADOR));
        assertThrows(IllegalArgumentException.class,
                () -> admin.usuarios().cambiarPassword(administrador, "queso78".toCharArray(), administrador));
    }

    @Test
    void unaContrasenaLarguisimaNoTrabaNada() {
        String larga = "ñandú".repeat(20);
        var error = assertThrows(IllegalArgumentException.class, () -> alta("largo", larga, Rol.CAJERO));
        assertTrue(error.getMessage().contains("larga"));
        assertFalse(auth.iniciarSesion("cajero", larga.toCharArray(), ModoConexion.OFFLINE) instanceof ResultadoLogin.Exitoso);
        PasswordHasher hasher = new PasswordHasher(4);
        assertTrue(hasher.verificar("a".repeat(72).toCharArray(), hasher.hash("a".repeat(72).toCharArray())));
    }

    @Test
    void loEscritoEnUnUsuarioQueNoExisteNoSeGuarda() {
        auth.iniciarSesion("MiClaveSecreta9", "cajero".toCharArray(), ModoConexion.OFFLINE);
        assertEquals(1, numero("SELECT COUNT(*) FROM bitacora_accesos WHERE motivo = 'USUARIO_NO_EXISTE'"));
        assertEquals(0, numero("SELECT COUNT(*) FROM bitacora_accesos WHERE usuario_texto LIKE '%Secreta%'"));
    }

    // ---- Mercancía ----

    private static Map<String, Long> precios(ProductoCatalogo p) {
        return p.presentaciones().stream().collect(Collectors.toMap(Presentacion::id, x -> 50000L));
    }

    private Sucursal norte() {
        admin.sucursales().guardar(null, "NTE", "Norte", null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> "NTE".equals(s.codigo())).findFirst().orElseThrow();
    }

    private void surtir(Sucursal tienda, ProductoCatalogo p, String cantidad, Long cobro) {
        String id = admin.surtidos().registrar(tienda, SurtidoService.FormaPago.CREDITO, List.of(new SurtidoService.Linea(p,
                new BigDecimal(cantidad), precios(p), cobro, cobro == null ? null : "Acuerdo")), null, administrador, null).resumen().id();
        admin.recepciones().recibir(Ids.nuevo(), id, admin.recepciones().porRecibir(id).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
    }

    private void regresar(Sucursal tienda, ProductoCatalogo p, String cantidad) {
        admin.devolucionesSucursal().registrar(Ids.nuevo(), tienda, List.of(new DevolucionSucursalService.Linea(p,
                new BigDecimal(cantidad), DevolucionService.EstadoProducto.VENDIBLE)), "No se vendió", true, administrador);
    }

    @Test
    void loQueLaTiendaPreparoYRegresaSeDescuentaComoSeLeCobro() {
        Sucursal norte = norte();
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        surtir(norte, queso, "10", 20000L); // más caro que su costo
        long debe = admin.credito().saldo(norte.id());
        assertTrue(debe > 0);
        new TransformacionService(db, dispositivo).registrar(Ids.nuevo(), norte, queso, new BigDecimal("10"), leche,
                new BigDecimal("40"), new BigDecimal("0.25"), precios(leche), null, administrador);
        regresar(norte, leche, "10");
        assertEquals(debe - debe / 4, admin.credito().saldo(norte.id()), 1);
        regresar(norte, leche, "30");
        assertEquals(0, admin.credito().saldo(norte.id()), 1);
    }

    @Test
    void lasPiezasNoSePartenAlMandarNiAlRegresar() {
        Sucursal norte = norte();
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        assertThrows(IllegalArgumentException.class, () -> surtir(norte, leche, "2.5", null));
        surtir(norte, leche, "3", null);
        assertThrows(IllegalArgumentException.class, () -> regresar(norte, leche, "1.5"));
        mismo("3", existencia(leche.id(), norte.id()));
        surtir(norte, catalogoAdmin("Queso Oaxaca"), "2.5", null); // por kilo sí
    }

    // ---- Dinero ----

    @Test
    void laMismaSemanaNoSeCapturaEnDosTiendas() {
        Sucursal norte = norte();
        String quien = cajero.usuario().id();
        admin.nomina().guardar(administrador, matriz.id(), quien, LUNES, 200000, 0);
        var error = assertThrows(IllegalStateException.class,
                () -> admin.nomina().guardar(administrador, norte.id(), quien, LUNES, 200000, 0));
        assertTrue(error.getMessage().contains(matriz.nombre()));
        admin.nomina().guardar(administrador, matriz.id(), quien, LUNES, 210000, 0); // corregirla donde está sí
        admin.nomina().guardar(administrador, norte.id(), quien, LUNES.plusWeeks(1), 200000, 0);
        admin.nomina().guardar(administrador, matriz.id(), quien, LUNES, 0, 0);
        admin.nomina().guardar(administrador, norte.id(), quien, LUNES, 200000, 0);
    }

    @Test
    void deQueVentasSalioNoCuentaLaTiendaQueNoLlegoALaMeta() {
        Sucursal norte = norte();
        var turno = caja.abrir(cajero, 0);
        vender(turno, articulo(LECHE), "10");
        String otra = vender(turno, articulo(LECHE), "4").ventaId();
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET sucursal_id = '" + norte.id() + "' WHERE id = '" + otra + "'"));
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.comisiones().guardar(new Regla(null, null, "Equipo", Tipo.META_CANTIDAD, Medida.UNIDADES, leche.id(), null, leche.unidad(),
                new BigDecimal("8"), 0, 1000, Periodo.DIARIO, null, null, null, null, true)
                .con(new Extras(null, null, Reparto.IGUAL, 0, false)), administrador);
        var ganada = admin.comisiones().calcular(LocalDate.now(), LocalDate.now()).stream()
                .filter(g -> g.nombre().equals("Equipo")).findFirst().orElseThrow();
        var salio = admin.comisiones().deDonde(ganada, administrador);
        assertEquals(1, salio.ventas().size());
        assertTrue(ganada.logrado().contains(salio.suma()), ganada.logrado() + " / " + salio.suma());
    }

    @Test
    void elTicketNoPoneUnaMultiplicacionQueNoDa() {
        String t = TicketTexto.venta(new Ticket("v", "F-1", Instant.now(), "Centro", "Ana", List.of(
                new Ticket.Renglon("Gelatina", Unidad.PZA, new BigDecimal("12"), 1033, 12400, null, true),
                new Ticket.Renglon("Crema", Unidad.PZA, new BigDecimal("7"), 1033, 7233, null),
                new Ticket.Renglon("Leche", Unidad.PZA, new BigDecimal("2"), 2000, 4000, null)),
                23633, List.of(), 0, new BigDecimal("21"), false));
        assertTrue(t.contains("12 a precio de caja"), t);
        assertTrue(t.contains("7 a $10.33 en promedio"), t);
        assertTrue(t.contains("2 x $20.00"), t);
        assertFalse(t.contains("x $10.33"), t);
        assertTrue(t.lines().allMatch(l -> l.length() <= 42), t);
    }
}
