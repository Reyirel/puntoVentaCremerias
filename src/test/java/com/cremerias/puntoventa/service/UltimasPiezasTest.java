package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Solo se revisa con la otra caja cuando de verdad pudo vender lo mismo. */
class UltimasPiezasTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";

    private List<UltimasPiezas.Escaso> revisar(Producto p, BigDecimal cantidad) {
        return new UltimasPiezas(db, dispositivo).revisar(List.of(new VentaService.Renglon(p, cantidad)), matriz.id());
    }

    private void otraCaja(int diasSinUsarse, String estado) {
        String otra = Ids.nuevo();
        db.enTransaccion(c -> {
            c.createStatement().executeUpdate("INSERT INTO dispositivo (id, nombre, sucursal_id, creado_en) VALUES ('" + otra
                    + "', 'Caja 2', '" + matriz.id() + "', '" + Tiempo.ahora() + "')");
            return c.createStatement().executeUpdate("INSERT INTO turnos_caja (id, sucursal_id, dispositivo_id, usuario_id,"
                    + " abierto_en, fondo_inicial_centavos, estado) VALUES ('" + Ids.nuevo() + "', '" + matriz.id() + "', '" + otra
                    + "', '" + supervisor.id() + "', '" + Tiempo.formatear(java.time.Instant.now()
                    .minus(java.time.Duration.ofDays(diasSinUsarse))) + "', 0, '" + estado + "')");
        });
    }

    private void todoSubido() {
        db.con(c -> c.createStatement().executeUpdate("UPDATE sync_outbox SET enviado_en = '" + Tiempo.ahora() + "'"));
    }

    @Test
    void conUnaSolaCajaNuncaSeRevisa() {
        Producto p = articulo(LECHE);
        assertTrue(revisar(p, existencia(p.productoId(), matriz.id())).isEmpty());
        otraCaja(30, "CERRADO");
        assertTrue(revisar(p, existencia(p.productoId(), matriz.id())).isEmpty(), "una caja que ya no se usa no cuenta");
    }

    @Test
    void conDosCajasSeRevisaSoloSiQuedaPoco() {
        otraCaja(0, "ABIERTO");
        todoSubido();
        Producto p = articulo(LECHE);
        BigDecimal hay = existencia(p.productoId(), matriz.id());
        assertTrue(revisar(p, BigDecimal.ONE).isEmpty(), "con bastante no se detiene a nadie");
        var escaso = revisar(p, hay).getFirst();
        assertEquals(0, hay.compareTo(escaso.pide()));
        assertEquals(0, escaso.porSubir().signum());
    }

    @Test
    void sinInternetCadaCajaVendeSuParteSinPreguntar() {
        otraCaja(0, "ABIERTO");
        todoSubido();
        Producto p = articulo(LECHE);
        BigDecimal mitad = existencia(p.productoId(), matriz.id()).divide(new BigDecimal(2), 0, java.math.RoundingMode.FLOOR);
        assertTrue(mitad.compareTo(new BigDecimal(6)) > 0, "la prueba necesita mercancía");
        assertTrue(revisar(p, mitad).isEmpty());
        vender(caja.abrir(cajero, 0), p, mitad.toPlainString());
        var escaso = revisar(p, BigDecimal.ONE).getFirst();
        assertEquals(0, mitad.negate().compareTo(escaso.porSubir()), "dice lo que la nube todavía no sabe");
    }
}
