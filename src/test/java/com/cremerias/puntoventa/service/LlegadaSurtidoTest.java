package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.DeMas;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.Decision;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.Encargados;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService.Estado;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService.LineaRecibida;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que llega de más o no venía, las fotos y quién preparó y llevó un surtido. */
class LlegadaSurtidoTest extends EscenarioBase {

    private LlegadaSurtidoService llegadas;
    private ProductoCatalogo queso;

    @BeforeEach
    void datos() {
        llegadas = admin.llegadas();
        queso = catalogoAdmin("Queso Oaxaca");
    }

    private String surtir(SurtidoService.FormaPago forma, Encargados quienes) {
        return admin.surtidos().registrarConOrdenes(matriz, forma, List.of(new SurtidoService.Linea(queso, new BigDecimal("10"),
                Map.of(queso.principal().id(), 21000L))), null, quienes, administrador, List.of()).resumen().id();
    }

    private void recibir(String surtido, List<DeMas> deMas, List<String> fotos) {
        var linea = admin.recepciones().porRecibir(surtido).lineas().getFirst();
        admin.recepciones().recibir(Ids.nuevo(), surtido, List.of(new LineaRecibida(linea.surtidoDetalleId(), linea.enviada())),
                null, deMas, fotos, supervisor);
    }

    @Test
    void loDeMasNoEntraALaTiendaHastaQueLaSedeDecideQueSeQueda() {
        String surtido = surtir(SurtidoService.FormaPago.CREDITO, null);
        recibir(surtido, List.of(new DeMas(queso.id(), new BigDecimal("2"))), List.of());
        BigDecimal tienda = existencia(queso.id(), matriz.id());
        BigDecimal bodega = existencia(queso.id(), almacen.id());
        long debe = admin.credito().saldo(matriz.id());
        assertEquals(Estado.CON_DIFERENCIA, admin.recepciones().estado(surtido));
        assertEquals(1, llegadas.porAclarar(administrador));
        var x = llegadas.sobrantes(true, administrador).getFirst();
        assertFalse(x.noVenia());

        llegadas.aclarar(x, matriz, queso, Decision.SE_QUEDA, null, administrador);

        mismo(tienda.add(new BigDecimal("2")).toPlainString(), existencia(queso.id(), matriz.id()));
        mismo(bodega.subtract(new BigDecimal("2")).toPlainString(), existencia(queso.id(), almacen.id()));
        assertTrue(admin.credito().saldo(matriz.id()) > debe, "el original fue a crédito: también se le carga");
        assertEquals(Estado.ACLARADO, admin.recepciones().estado(surtido));
        assertEquals(0, llegadas.porAclarar(administrador));
        assertTrue(admin.recepciones().pendientes(matriz.id(), supervisor).isEmpty(), "no se vuelve a recibir");
        assertThrows(IllegalStateException.class, () -> llegadas.aclarar(x, matriz, queso, Decision.REGRESA, null, administrador));
    }

    @Test
    void siRegresaNoSeMueveNada() {
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        String surtido = surtir(SurtidoService.FormaPago.EFECTIVO, null);
        recibir(surtido, List.of(new DeMas(leche.id(), new BigDecimal("3")), new DeMas(leche.id(), BigDecimal.ONE)), List.of());
        BigDecimal tienda = existencia(leche.id(), matriz.id());
        BigDecimal bodega = existencia(leche.id(), almacen.id());
        var x = llegadas.sobrantes(true, administrador).getFirst();
        assertTrue(x.noVenia());
        mismo("4", x.cantidad());

        llegadas.aclarar(x, matriz, leche, Decision.REGRESA, "Se cargó por error", administrador);

        mismo(tienda.toPlainString(), existencia(leche.id(), matriz.id()));
        mismo(bodega.toPlainString(), existencia(leche.id(), almacen.id()));
        assertEquals(0, llegadas.porAclarar(administrador));
    }

    @Test
    void siElAlmacenNoTieneTantoNoSeQuedaNada() {
        String surtido = surtir(SurtidoService.FormaPago.EFECTIVO, null);
        BigDecimal todo = existencia(queso.id(), almacen.id());
        recibir(surtido, List.of(new DeMas(queso.id(), todo.add(BigDecimal.ONE))), List.of());
        BigDecimal tienda = existencia(queso.id(), matriz.id());
        var x = llegadas.sobrantes(true, administrador).getFirst();

        assertThrows(IllegalStateException.class, () -> llegadas.aclarar(x, matriz, queso, Decision.SE_QUEDA, null, administrador));

        mismo(tienda.toPlainString(), existencia(queso.id(), matriz.id()));
        assertEquals(1, llegadas.porAclarar(administrador));
    }

    @Test
    void seSabeQuienLoPreparoYQuienLoLlevoYSeCorrige() {
        String surtido = surtir(SurtidoService.FormaPago.EFECTIVO, new Encargados(" Rosa ", ""));
        assertEquals(new Encargados("Rosa", null), llegadas.encargados(surtido));
        llegadas.guardarEncargados(surtido, new Encargados("Rosa", "Toño"), administrador);
        assertEquals("Toño", admin.surtidos().detalle(surtido).encargados().llevo());
        assertTrue(llegadas.nombres().containsAll(List.of("Rosa", "Toño")));
        assertNull(llegadas.encargados(surtir(SurtidoService.FormaPago.EFECTIVO, null)).preparo());
    }

    @Test
    void lasFotosTienenLimiteYSoloLasVeYDecideLaSede() {
        String surtido = surtir(SurtidoService.FormaPago.EFECTIVO, null);
        assertThrows(IllegalArgumentException.class, () -> recibir(surtido, List.of(), List.of("a", "b", "c", "d")));
        assertEquals(Estado.ENVIADO, admin.recepciones().estado(surtido), "si algo falla no se recibe a medias");
        recibir(surtido, List.of(new DeMas(queso.id(), BigDecimal.ONE)), List.of("a", "b"));
        assertEquals(2, llegadas.fotos(surtido, administrador).size());
        var x = llegadas.sobrantes(true, administrador).getFirst();
        assertThrows(IllegalStateException.class, () -> llegadas.fotos(surtido, supervisor));
        assertThrows(IllegalStateException.class, () -> llegadas.sobrantes(true, supervisor));
        assertThrows(IllegalStateException.class, () -> llegadas.aclarar(x, matriz, queso, Decision.REGRESA, null, supervisor));
        assertThrows(IllegalStateException.class, () -> llegadas.guardarEncargados(surtido, new Encargados("X", null), supervisor));
    }
}
