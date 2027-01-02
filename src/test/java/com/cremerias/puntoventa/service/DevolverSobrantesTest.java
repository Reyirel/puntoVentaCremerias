package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.service.admin.TrasladoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Lo que apareció de más en un conteo nunca se cobró: devolverlo no baja la deuda de la tienda. */
class DevolverSobrantesTest extends EscenarioBase {

    private Sucursal norte;
    private ProductoCatalogo leche;
    /** Lo que se le cobró por las 10 piezas que se le mandaron. */
    private long cobrado;

    @BeforeEach
    void mandarDiezPiezas() {
        norte = tienda("NTE", "Norte");
        leche = catalogoAdmin("Leche entera 1 L");
        String id = admin.surtidos().registrar(norte, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(leche, new BigDecimal("10"), precios(leche))), null, administrador, null)
                .resumen().id();
        recibir(id);
        cobrado = debe(norte);
        assertEquals(0, cobrado % 10, "para que las cuentas salgan exactas");
    }

    private Sucursal tienda(String codigo, String nombre) {
        admin.sucursales().guardar(null, codigo, nombre, null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> codigo.equals(s.codigo())).findFirst().orElseThrow();
    }

    private void recibir(String surtidoId) {
        admin.recepciones().recibir(Ids.nuevo(), surtidoId, admin.recepciones().porRecibir(surtidoId).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
    }

    private static Map<String, Long> precios(ProductoCatalogo p) {
        return p.presentaciones().stream().collect(Collectors.toMap(Presentacion::id, x -> 50000L));
    }

    private long debe(Sucursal s) {
        return admin.credito().saldo(s.id());
    }

    private void contar(String diferencia) {
        BigDecimal d = new BigDecimal(diferencia);
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), norte, leche,
                d.signum() > 0 ? AjusteService.Motivo.SOBRANTE : AjusteService.Motivo.FALTANTE, d, null, null, "Conteo", administrador);
    }

    private void regresar(ProductoCatalogo p, String cantidad) {
        admin.devolucionesSucursal().registrar(Ids.nuevo(), norte, List.of(new DevolucionSucursalService.Linea(p,
                new BigDecimal(cantidad), DevolucionService.EstadoProducto.VENDIBLE)), "No se vendió", true, administrador);
    }

    @Test
    void regresarTodoConLoQueSobroDejaLaDeudaEnCero() {
        contar("5");
        regresar(leche, "15");
        assertEquals(0, debe(norte));
    }

    @Test
    void enPartesDaLoMismo() {
        contar("5");
        regresar(leche, "4");
        assertEquals(cobrado, debe(norte), "primero regresa lo que apareció de más");
        regresar(leche, "4");
        assertEquals(cobrado * 7 / 10, debe(norte));
        regresar(leche, "7");
        assertEquals(0, debe(norte));
    }

    @Test
    void loQueApareceDespuesDeRegresarloTodoTampocoSeDescuenta() {
        regresar(leche, "8");
        contar("5");
        regresar(leche, "7");
        assertEquals(0, debe(norte));
    }

    @Test
    void unSobranteQueCompensaUnFaltanteSiSeHabiaCobrado() {
        contar("-5");
        contar("5");
        regresar(leche, "10");
        assertEquals(0, debe(norte));
    }

    @Test
    void loPreparadoConLoQueSobroTampocoSeDescuentaDeMas() {
        contar("5");
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        new TransformacionService(db, dispositivo).registrar(Ids.nuevo(), norte, leche, new BigDecimal("9"), queso,
                new BigDecimal("3"), new BigDecimal("3"), precios(queso), null, administrador);
        regresar(queso, "3");
        assertEquals(cobrado * 6 / 10, debe(norte), "de las 9 que usó, 5 habían aparecido de más");
        regresar(leche, "6");
        assertEquals(0, debe(norte));
    }

    @Test
    void siSeCancelaLoQueMandabaAOtraTiendaQuedaComoAntes() {
        contar("5");
        Sucursal sur = tienda("SUR", "Sur");
        String envio = Ids.nuevo();
        admin.traslados().enviar(envio, norte, sur, List.of(new TrasladoService.Linea(leche, new BigDecimal("8"))), true, administrador);
        assertEquals(cobrado * 7 / 10, debe(norte));
        admin.recepciones().cancelar(Ids.nuevo(), envio, "Ya no", administrador);
        assertEquals(cobrado, debe(norte));
        regresar(leche, "15");
        assertEquals(0, debe(norte));
    }

    @Test
    void aLaOtraTiendaSeLeCargaLoMismoQueSeDescuenta() {
        contar("5");
        Sucursal sur = tienda("SUR", "Sur");
        String envio = Ids.nuevo();
        admin.traslados().enviar(envio, norte, sur, List.of(new TrasladoService.Linea(leche, new BigDecimal("8"))), true, administrador);
        recibir(envio);
        assertEquals(cobrado, debe(norte) + debe(sur));
        assertEquals(cobrado * 3 / 10, debe(sur));
    }

    @Test
    void siSeDeshaceLoPreparadoQuedaComoAntes() {
        contar("5");
        ProductoCatalogo queso = catalogoAdmin("Queso Oaxaca");
        var conversiones = new TransformacionService(db, dispositivo);
        conversiones.registrar(Ids.nuevo(), norte, leche, new BigDecimal("9"), queso, new BigDecimal("3"), new BigDecimal("3"),
                precios(queso), null, administrador);
        conversiones.deshacer(conversiones.listar(norte.id(), java.time.LocalDate.now(), java.time.LocalDate.now(), administrador)
                .getFirst(), administrador);
        regresar(leche, "4");
        assertEquals(cobrado, debe(norte), "primero regresa lo que apareció de más, igual que si no se hubiera convertido");
        regresar(leche, "11");
        assertEquals(0, debe(norte));
    }
}
