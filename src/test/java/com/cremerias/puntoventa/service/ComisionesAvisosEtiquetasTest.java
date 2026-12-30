package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.AlertaService.Aviso;
import com.cremerias.puntoventa.service.admin.CaducidadService;
import com.cremerias.puntoventa.service.admin.ComisionService.Extras;
import com.cremerias.puntoventa.service.admin.ComisionService.Ganada;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Reparto;
import com.cremerias.puntoventa.service.admin.ComisionService.Tipo;
import com.cremerias.puntoventa.ui.componentes.EtiquetaPrecio;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Comisiones en equipo, por presentación, con tope o que no se juntan; avisos que se apagan y etiquetas con caducidad. */
class ComisionesAvisosEtiquetasTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private static final String CAJA = "Leche entera 1 L · Caja 12 pzas";
    private final LocalDate hoy = LocalDate.now();
    private LocalDate dia = hoy;

    /** Lo de hoy todavía va corriendo y no se puede pagar. */
    private void quePaseUnDia() {
        dia = hoy.minusDays(1);
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET fecha = '" + dia + "T18:00:00.000Z'"));
    }

    private Regla porPieza(String id, String nombre, String cada, long comision, String usuarioId, Extras extras) {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.comisiones().guardar(new Regla(id, null, nombre, Tipo.POR_CANTIDAD, Medida.UNIDADES, leche.id(), null, leche.unidad(),
                new BigDecimal(cada), 0, comision, Periodo.DIARIO, usuarioId, null, null, null, true).con(extras), administrador);
        return regla(nombre);
    }

    private Regla regla(String nombre) {
        return admin.comisiones().reglas().stream().filter(r -> r.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    private List<Ganada> ganadas(String... nombres) {
        return admin.comisiones().calcular(dia, dia).stream().filter(g -> List.of(nombres).contains(g.nombre())).toList();
    }

    private static Extras equipo(Reparto reparto) {
        return new Extras(null, null, reparto, 0, false);
    }

    /** El cajero vende 6 y el supervisor 4, en la misma tienda. */
    private void vendenLosDos() {
        var turno = caja.abrir(cajero, 0);
        vender(turno, articulo(LECHE), "6");
        String otra = vender(turno, articulo(LECHE), "4").ventaId();
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET usuario_id = '" + supervisor.id() + "' WHERE id = '" + otra + "'"));
    }

    private Map<String, Long> porQuien(String nombre) {
        return ganadas(nombre).stream().collect(Collectors.toMap(Ganada::usuarioId, Ganada::comisionCentavos));
    }

    @Test
    void enEquipoSeSumaLoDeTodosYSeReparteSinPerderCentavos() {
        vendenLosDos();
        porPieza(null, "Sola", "10", 1001, null, null);
        assertTrue(ganadas("Sola").isEmpty(), "ninguno llega solo a 10");
        porPieza(null, "Iguales", "10", 1001, null, equipo(Reparto.IGUAL));
        Map<String, Long> partes = porQuien("Iguales");
        assertEquals(Set.of(cajero.usuario().id(), supervisor.id()), partes.keySet());
        assertEquals(1001, partes.values().stream().mapToLong(Long::longValue).sum());
        assertEquals(Set.of(500L, 501L), Set.copyOf(partes.values()));
        admin.comisiones().eliminar(regla("Iguales"), administrador);
        porPieza(null, "Segun", "10", 1000, null, equipo(Reparto.SEGUN_VENTA));
        assertEquals(Map.of(cajero.usuario().id(), 600L, supervisor.id(), 400L), porQuien("Segun"));
        // De dónde salió enseña las ventas de toda la tienda.
        assertEquals(2, admin.comisiones().deDonde(ganadas("Segun").getFirst(), administrador).ventas().size());
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.comisiones().guardar(new Regla(null, null, "Meta junta", Tipo.META_CANTIDAD, Medida.UNIDADES, leche.id(), null, leche.unidad(),
                new BigDecimal("20"), 0, 1000, Periodo.DIARIO, null, null, null, null, true).con(equipo(Reparto.IGUAL)), administrador);
        var avance = admin.comisiones().avances(administrador).stream().filter(x -> x.regla().nombre().equals("Meta junta")).toList();
        assertTrue(avance.stream().allMatch(x -> x.usuario().startsWith("Todos en ")));
        assertTrue(avance.stream().anyMatch(x -> x.usuario().equals("Todos en " + matriz.nombre()) && x.parte() == 0.5));
    }

    @Test
    void pagadaEnEquipoYLuegoCanceladaDescuentaACadaQuien() {
        vendenLosDos();
        quePaseUnDia();
        porPieza(null, "Equipo", "10", 1000, null, equipo(Reparto.IGUAL));
        admin.comisiones().pagar(ganadas("Equipo"), administrador);
        assertTrue(ganadas("Equipo").stream().allMatch(g -> g.diferencia() == 0));
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET estado = 'CANCELADA'"));
        assertEquals(-1000, ganadas("Equipo").stream().mapToLong(Ganada::diferencia).sum());
    }

    @Test
    void enEquipoNoSeEligeAUnaSolaPersona() {
        assertThrows(IllegalArgumentException.class,
                () -> porPieza(null, "Mala", "10", 1000, cajero.usuario().id(), equipo(Reparto.IGUAL)));
    }

    @Test
    void elTopeEsPorPersonaYPeriodo() {
        vendenLosDos();
        porPieza(null, "Tope", "1", 100, null, new Extras(null, null, null, 450, false));
        assertEquals(Map.of(cajero.usuario().id(), 450L, supervisor.id(), 400L), porQuien("Tope"));
    }

    @Test
    void porPresentacionSoloCuentaLasCajasYDescuentaLoCancelado() {
        var turno = caja.abrir(cajero, 0);
        vender(turno, articulo(LECHE), "12");
        Producto caja12 = articulo(CAJA);
        vender(turno, caja12, "2");
        porPieza(null, "Cajas", "1", 2000, null, new Extras(caja12.id(), null, null, 0, false));
        assertEquals(4000, ganadas("Cajas").getFirst().comisionCentavos());
        assertTrue(ganadas("Cajas").getFirst().logrado().startsWith("2 ×"), ganadas("Cajas").getFirst().logrado());
        assertEquals(1, admin.comisiones().deDonde(ganadas("Cajas").getFirst(), administrador).ventas().size(), "la venta suelta no cuenta");
        assertTrue(regla("Cajas").descripcion().contains("×"));
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET estado = 'CANCELADA'"));
        assertTrue(ganadas("Cajas").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> admin.comisiones().guardar(new Regla(null, null, "Mal", Tipo.META_TOTAL,
                Medida.UNIDADES, null, null, null, null, 1000, 100, Periodo.DIARIO, null, null, null, null, true)
                .con(new Extras(caja12.id(), null, null, 0, false)), administrador));
    }

    @Test
    void deLasQueNoSeJuntanSoloSePagaLaMejor() {
        vender(caja.abrir(cajero, 0), articulo(LECHE), "10");
        quePaseUnDia();
        Extras sola = new Extras(null, null, null, 0, true);
        Regla chica = porPieza(null, "Chica", "10", 1000, null, sola);
        porPieza(null, "Normal", "5", 100, null, null);
        assertEquals(1000, ganadas("Chica").getFirst().comisionCentavos());
        admin.comisiones().pagar(ganadas("Chica"), administrador);
        // Después se crea una mejor: solo falta la diferencia, y a la ya pagada no se le descuenta nada.
        porPieza(null, "Grande", "2", 500, null, sola);
        var todas = ganadas("Chica", "Grande");
        assertEquals(2500, todas.stream().filter(g -> !g.pagada() || g.nombre().equals("Chica")).mapToLong(Ganada::comisionCentavos).sum());
        assertEquals(0, todas.stream().mapToLong(Ganada::diferencia).sum());
        assertEquals(200, ganadas("Normal").getFirst().comisionCentavos(), "la que sí se junta se paga aparte");
        // Pagar las dos deja exactamente lo de la mejor.
        admin.comisiones().pagar(ganadas("Grande"), administrador);
        assertEquals(2500, ganadas("Chica", "Grande").stream().mapToLong(Ganada::comisionCentavos).sum());
        assertEquals(0, ganadas("Chica", "Grande").stream().mapToLong(Ganada::diferencia).sum());
        assertEquals(chica.extras(), regla("Chica").extras());
        // Si se cancela la venta, entonces sí se avisa lo que se pagó de más, una sola vez.
        Candados.sin(db, c -> c.createStatement().executeUpdate("UPDATE ventas SET estado = 'CANCELADA'"));
        assertEquals(-2500, ganadas("Chica", "Grande").stream().mapToLong(Ganada::diferencia).sum());
    }

    @Test
    void lasCondicionesSeGuardanYSeQuitan() {
        Extras e = new Extras(null, null, Reparto.IGUAL, 5000, true);
        Regla r = porPieza(null, "Completa", "3", 100, null, e);
        assertEquals(e, r.extras());
        assertEquals(1, numero("SELECT COUNT(*) FROM sync_outbox WHERE tabla = 'condiciones_comision'"));
        porPieza(r.id(), "Completa", "3", 100, null, e);
        assertEquals(1, numero("SELECT COUNT(*) FROM sync_outbox WHERE tabla = 'condiciones_comision'"), "sin cambios no se manda nada");
        porPieza(r.id(), "Completa", "3", 100, null, null);
        assertEquals(Extras.NINGUNO, regla("Completa").extras());
    }

    @Test
    void losAvisosSeApaganYSeMandanALaNube() {
        assertTrue(admin.alertas().apagados().isEmpty());
        admin.alertas().guardarApagados(EnumSet.of(Aviso.SIN_VENTA, Aviso.SIN_CODIGO), administrador);
        assertEquals(EnumSet.of(Aviso.SIN_CODIGO, Aviso.SIN_VENTA), admin.alertas().apagados());
        assertEquals(1, numero("SELECT COUNT(*) FROM sync_outbox WHERE tabla = 'configuracion_general' AND registro_id = 'avisos.apagados'"));
        assertThrows(RuntimeException.class, () -> admin.alertas().guardarApagados(Set.of(), supervisor));
        db.con(c -> c.createStatement().executeUpdate("UPDATE configuracion_general SET valor = 'UNO_NUEVO,SIN_COSTO' WHERE clave = 'avisos.apagados'"));
        assertEquals(EnumSet.of(Aviso.SIN_COSTO), admin.alertas().apagados(), "lo que no conoce no estorba");
        admin.alertas().guardarApagados(Set.of(), administrador);
        assertTrue(admin.alertas().apagados().isEmpty());
    }

    @Test
    void unaComputadoraRecienConectadaTambienApagaAvisos() {
        // Se queda con la configuración de la nube, que puede no traer este renglón.
        db.con(c -> c.createStatement().executeUpdate("DELETE FROM configuracion_general WHERE clave = 'avisos.apagados'"));
        admin.alertas().guardarApagados(Set.of(Aviso.SIN_VENTA), administrador);
        assertEquals(Set.of(Aviso.SIN_VENTA), admin.alertas().apagados());
        assertEquals(1, numero("SELECT COUNT(*) FROM sync_outbox WHERE tabla = 'configuracion_general' AND registro_id = 'avisos.apagados'"));
    }

    @Test
    void unaEtiquetaPorCadaEntradaConSuFecha() {
        Producto leche = articulo(LECHE);
        Map<String, CaducidadService.Entrada> entradas = admin.caducidades().listar(administrador).stream()
                .filter(e -> e.lugarId().equals(matriz.id())).collect(Collectors.toMap(CaducidadService.Entrada::loteId, Function.identity()));
        var antes = EtiquetaPrecio.conCaducidad(List.of(leche), entradas);
        assertEquals(leche.tramos().size(), antes.size());
        assertNull(antes.getFirst().caduca());
        String lote = leche.tramos().getFirst().loteId();
        LocalDate fecha = hoy.plusDays(20);
        var e = entradas.get(lote);
        entradas.put(lote, new CaducidadService.Entrada(lote, e.folio(), e.productoId(), e.producto(), e.unidad(), e.lugarId(), e.lugar(),
                e.cantidad(), e.costoCentavos(), e.ingreso(), fecha));
        var una = EtiquetaPrecio.conCaducidad(List.of(leche), entradas).getFirst();
        assertEquals(fecha, una.caduca());
        assertEquals(e.folio(), una.lote());
        assertEquals(leche.tramos().getFirst().precioCentavos(), una.precioCentavos());
        // Sin existencia sale la sencilla.
        assertEquals(List.of(EtiquetaPrecio.Etiqueta.sencilla(leche)), EtiquetaPrecio.conCaducidad(List.of(leche), Map.of()));
    }
}
