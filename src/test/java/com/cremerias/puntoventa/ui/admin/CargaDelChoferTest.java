package com.cremerias.puntoventa.ui.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que la sede ve de cada pedido según lo que contó el chofer (la forma la da {@code ruta_pedidos_panel}). */
class CargaDelChoferTest {

    private static RutasDatos.Pedido pedido(String extra) throws Exception {
        return RutasDatos.pedido(new ObjectMapper().readTree("{\"id\":\"1\",\"folio\":\"SUR-1\",\"sucursal\":\"Centro\","
                + "\"productos\":2" + extra + "}"));
    }

    private static final String RUTA = ",\"ruta\":\"Ruta Norte\"";

    private static String carga(String estado, String diferencias) {
        return ",\"carga\":{\"id\":\"c\",\"estado\":\"" + estado + "\",\"chofer\":\"Carlos\",\"nota\":null,\"diferencias\":["
                + diferencias + "]},\"fallo\":null";
    }

    @Test
    void sinActualizarLaNubeSeVeIgualQueAntes() throws Exception {
        assertEquals("En el almacén", pedido("").estado());
        assertEquals("En camino", pedido(RUTA).estado());
        assertEquals("Recibido", pedido(RUTA + ",\"recibido_en\":\"2026-12-27T10:00:00+00:00\"").estado());
    }

    @Test
    void elEstadoDiceQueFalta() throws Exception {
        assertEquals("Sin revisar la carga", pedido(RUTA + ",\"carga\":null,\"fallo\":null").estado());
        assertEquals("En camino", pedido(RUTA + carga("COMPLETA", "")).estado());
        assertEquals("En camino", pedido(RUTA + carga("AUTORIZADA", "")).estado());
        assertEquals("La está contando otra vez", pedido(RUTA + carga("RECHAZADA", "")).estado());
        RutasDatos.Pedido espera = pedido(RUTA + carga("POR_AUTORIZAR", "{\"nombre\":\"Queso Panela\",\"unidad\":\"PZA\","
                + "\"pedida\":3,\"cargada\":2,\"motivo\":\"Está dañado\",\"caducado\":false}"));
        assertEquals("Espera tu permiso", espera.estado());
        assertTrue(espera.esperaPermiso());
        assertEquals("Queso Panela: lleva 2 pzas de 3 pzas · Está dañado", espera.carga().distinto().getFirst().texto());
    }

    @Test
    void loRecibidoYaNoPideNada() throws Exception {
        RutasDatos.Pedido p = pedido(RUTA + carga("POR_AUTORIZAR", "") + ",\"recibido_en\":\"2026-12-27T10:00:00+00:00\"");
        assertFalse(p.esperaPermiso());
        assertEquals("Recibido", p.estado());
    }

    @Test
    void loQueNoSeEntregoSigueConElChofer() throws Exception {
        RutasDatos.Pedido p = pedido(RUTA + ",\"carga\":null,\"fallo\":{\"motivo\":\"Estaba cerrado\"}");
        assertTrue(p.loTraeDeRegreso());
        assertEquals("No se entregó", p.estado());
        assertEquals("Estaba cerrado", p.noSeEntrego());
    }

    @Test
    void loQueLlevaParaVenderLoRecibeElChoferAlContarlo() throws Exception {
        String vender = RUTA + ",\"para_vender\":true";
        RutasDatos.Pedido sin = pedido(vender + ",\"carga\":null,\"fallo\":null");
        assertEquals("Falta que la cuente", sin.estado());
        assertEquals("Para vender en el camión", sin.para());
        assertEquals("Espera tu permiso", pedido(vender + carga("POR_AUTORIZAR", "")).estado());
        String contada = vender + carga("AUTORIZADA", "") + ",\"recibido_en\":\"2026-12-27T10:00:00+00:00\"";
        assertEquals("Ya la contó", pedido(contada).estado());
        assertEquals("Contada con diferencias", pedido(contada + ",\"con_diferencia\":true").estado());
        assertEquals("Centro", pedido(RUTA).para());
    }
}
