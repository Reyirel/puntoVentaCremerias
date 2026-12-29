package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.*;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.admin.ComisionService.*;
import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.util.HoraConfiable;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Quinta ronda: faltantes que aparecen, la hora corregida y lo ya pagado o anotado. */
class LogicaQuintaRondaTest extends EscenarioLibre {
    // dos surtidos de 10 a $10
    ProductoCatalogo dosSurtidos() {
        ProductoCatalogo p = nuevo("Dulce", Unidad.PZA);
        comprar(p, n("100"), 500, null);
        surtir(matriz, p, "10", 1000); surtir(matriz, p, "10", 1000);
        assertEquals(20000, admin.credito().saldo(matriz.id()));
        return p;
    }
    @Test void a_faltoYLuegoAparecio() {
        ProductoCatalogo p = dosSurtidos();
        ajustar(matriz, p, n("-3")); ajustar(matriz, p, n("3"));
        devolver(matriz, p, n("20"), EstadoProducto.VENDIBLE);
        assertEquals(0, admin.credito().saldo(matriz.id()), "regresó los 20 que se le cobraron");
    }
    @Test void b_sobroYLuegoFalto() {
        ProductoCatalogo p = dosSurtidos();
        ajustar(matriz, p, n("5")); ajustar(matriz, p, n("-5"));
        devolver(matriz, p, n("20"), EstadoProducto.VENDIBLE);
        assertEquals(0, admin.credito().saldo(matriz.id()));
    }
    @Test void c_faltoConUnaSolaEntrada() {
        ProductoCatalogo p = nuevo("Dulce", Unidad.PZA);
        comprar(p, n("100"), 500, null); surtir(matriz, p, "20", 1000);
        ajustar(matriz, p, n("-3")); ajustar(matriz, p, n("3"));
        devolver(matriz, p, n("20"), EstadoProducto.VENDIBLE);
        assertEquals(0, admin.credito().saldo(matriz.id()));
    }
    @Test void d_faltoSeVendioAparecio() { // el faltante vació la primera entrada
        ProductoCatalogo p = dosSurtidos();
        ajustar(matriz, p, n("-10")); 
        com.cremerias.puntoventa.model.Turno t = caja.abrir(cajero, 0);
        vender(t, articulo("Dulce"), "4");
        ajustar(matriz, p, n("10"));
        devolver(matriz, p, n("16"), EstadoProducto.VENDIBLE);
        assertEquals(4000, admin.credito().saldo(matriz.id()), "solo vendió 4 de $10");
    }

    // ---------- hora
    Clock reloj(Instant[] aqui) { return new Clock() {
        public ZoneId getZone() { return ZoneId.systemDefault(); } public Clock withZone(ZoneId z) { return this; } public Instant instant() { return aqui[0]; } }; }

    @Test void h1_bloqueoConHoraAdelantada() {
        Instant real = Instant.now();
        Instant[] aqui = {real.plus(Duration.ofDays(1))};
        HoraConfiable hora = new HoraConfiable();
        AuthService a = new AuthService(db, new PasswordHasher(4), hora.corregido(reloj(aqui)), dispositivo);
        for (int i = 0; i < 5; i++) a.iniciarSesion("cajero", "mala".toCharArray(), ModoConexion.OFFLINE);
        hora.confirmar(real, aqui[0]);
        aqui[0] = aqui[0].plus(Duration.ofMinutes(6)); // pasaron 6 minutos: el bloqueo dura 5
        hora.confirmar(real.plus(Duration.ofMinutes(6)), aqui[0]);
        var r = a.iniciarSesion("cajero", "cajero123".toCharArray(), ModoConexion.OFFLINE);
        assertTrue(r instanceof ResultadoLogin.Exitoso, String.valueOf(r));
    }
    void horario(LocalTime e, LocalTime s) {
        List<HorarioDia> l = new ArrayList<>();
        for (DayOfWeek d : DayOfWeek.values()) l.add(new HorarioDia(d, true, e, s, null, null));
        auth.accesos().guardarHorario(cajero.usuario(), l, administrador);
        sql("DELETE FROM sesiones");
    }
    static Instant alas(int h, int m) { return LocalDate.now().atTime(h, m).atZone(ZoneId.systemDefault()).toInstant(); }
    @Test void h2_llegadaTardeFalsaPorHoraAdelantada() {
        horario(LocalTime.of(9, 0), LocalTime.of(18, 0));
        Instant[] aqui = {alas(12, 0)}; Instant real = alas(8, 55);
        HoraConfiable hora = new HoraConfiable();
        AuthService a = new AuthService(db, new PasswordHasher(4), hora.corregido(reloj(aqui)), dispositivo);
        var r1 = a.iniciarSesion("cajero", "cajero123".toCharArray(), ModoConexion.OFFLINE);
        assertTrue(r1 instanceof ResultadoLogin.Rechazado);
        hora.confirmar(real, aqui[0]);
        var r2 = a.iniciarSesion("cajero", "cajero123".toCharArray(), ModoConexion.OFFLINE);
        assertTrue(r2 instanceof ResultadoLogin.Exitoso, "son las 8:55: " + r2);
    }
    @Test void h3_entradaDespuesDeLaSalida() {
        horario(LocalTime.of(7, 0), LocalTime.of(23, 0));
        sql("UPDATE horarios SET entrada='07:00'");
        auth.accesos().guardarHorario(List.of(cajero.usuario()), new ArrayList<>(auth.accesos().horario(cajero.usuario().id()).values()), 60, administrador);
        Instant[] aqui = {alas(7, 30).plus(Duration.ofMinutes(20))}; Instant real = alas(7, 0);
        HoraConfiable hora = new HoraConfiable();
        AuthService a = new AuthService(db, new PasswordHasher(4), hora.corregido(reloj(aqui)), dispositivo);
        Sesion s = ((ResultadoLogin.Exitoso) a.iniciarSesion("cajero", "cajero123".toCharArray(), ModoConexion.OFFLINE)).sesion();
        hora.confirmar(real, aqui[0]);
        aqui[0] = aqui[0].plus(Duration.ofMinutes(10)); 
        hora.confirmar(real.plus(Duration.ofMinutes(10)), aqui[0]);
        a.cerrarSesion(s, "CIERRE_USUARIO");
        assertEquals(0, numero("SELECT COUNT(*) FROM sesiones WHERE fin < inicio"));
    }

    // ---------- comisión pagada y editada
    @Test void i_deQueVentasSalioDespuesDeCambiarElProducto() {
        com.cremerias.puntoventa.model.Turno t = caja.abrir(cajero, 0);
        vender(t, articulo("Refresco de cola 600 ml"), "10"); vender(t, articulo("Leche entera 1 L"), "3");
        LocalDate dia = hoy.minusDays(1);
        sql("UPDATE ventas SET fecha='" + dia + "T18:00:00.000Z'");
        ProductoCatalogo r = catalogoAdmin("Refresco de cola 600 ml"), l = catalogoAdmin("Leche entera 1 L");
        guarda(null, r); Regla regla = admin.comisiones().reglas().getFirst();
        admin.comisiones().pagar(admin.comisiones().calcular(dia, dia), administrador);
        Ganada antes = admin.comisiones().calcular(dia, dia).getFirst();
        String de = admin.comisiones().deDonde(antes, administrador).suma();
        try { guarda(regla.id(), l); } catch (IllegalStateException e) { return; }
        Ganada g = admin.comisiones().calcular(dia, dia).stream().filter(Ganada::pagada).findFirst().orElseThrow();
        assertEquals(de, admin.comisiones().deDonde(g, administrador).suma(), g.condicion());
    }
    void guarda(String id, ProductoCatalogo p) {
        admin.comisiones().guardar(new Regla(id, null, "Premio", Tipo.POR_CANTIDAD, Medida.UNIDADES, p.id(), null, p.unidad(),
                n("2"), 0, 500, Periodo.DIARIO, null, null, null, null, true), administrador);
    }
    // ---------- dos del mismo importe: un solo abono a mano por dos pagos
    @Test void j_abonoQueJuntaDosPagos() {
        ProductoCatalogo p = dosSurtidos();
        com.cremerias.puntoventa.model.Turno t = caja.abrir(cajero, 100000);
        for (int i = 0; i < 2; i++) caja.registrarMovimiento(t, CajaService.TipoMovimiento.RETIRO, 5000, PagoAlmacen.CONCEPTO, administrador, null);
        admin.credito().abonar(matriz, 10000, "los dos", administrador);
        for (var x : admin.credito().porConfirmar(List.of(matriz), administrador)) admin.credito().descartar(x, administrador);
        admin.credito().quitarAbono(consultar("SELECT id FROM movimientos_credito WHERE nota='los dos'"), "Error", administrador);
        assertEquals(2, admin.credito().porConfirmar(List.of(matriz), administrador).size());
    }
}
