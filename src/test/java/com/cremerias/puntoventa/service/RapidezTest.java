package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.SyncOutboxRepository;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Lo que se hizo más rápido da lo mismo que antes, y la limpieza no se lleva nada que falte subir. */
class RapidezTest extends EscenarioBase {

    @Test
    void soloSeOlvidaLoQueSubioHaceMucho() {
        SyncOutboxRepository cola = new SyncOutboxRepository();
        db.con(c -> {
            try (var st = c.createStatement()) {
                st.executeUpdate("DELETE FROM sync_outbox");
                for (String enviado : new String[] {"NULL", "'" + SyncOutboxRepository.ENVIANDO + "'",
                        "'2026-01-05T10:00:00.000Z'", "'2026-01-06T10:00:00.000Z'", "'2026-03-01T10:00:00.000Z'"}) {
                    st.executeUpdate("INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en, enviado_en)"
                            + " VALUES ('ventas', " + (enviado.equals("NULL") ? "'espera'" : enviado)
                            + ", 'UPSERT', '2025-12-01T10:00:00.000Z', " + enviado + ")");
                }
            }
            return null;
        });
        String corte = "2026-02-01T00:00:00.000Z";
        assertEquals(1, (int) db.enTransaccion(c -> cola.olvidarSubidos(c, corte, 1)), "de a pocos");
        assertEquals(1, (int) db.enTransaccion(c -> cola.olvidarSubidos(c, corte, 100)));
        assertEquals(0, (int) db.enTransaccion(c -> cola.olvidarSubidos(c, corte, 100)));
        assertEquals(Set.of("espera", SyncOutboxRepository.ENVIANDO), db.con(c -> cola.registrosSinSubir(c, "ventas")));
    }

    @Test
    void loQueQuedaDeCadaEntradaEsLaSumaDeSusMovimientos() {
        Turno turno = caja.abrir(cajero, 0);
        Producto refresco = articulo("Refresco de cola 600 ml");
        vender(turno, refresco, "2");
        String tienda = cajero.usuario().sucursalId();
        Map<String, Double> suma = db.con(c -> {
            Map<String, Double> m = new HashMap<>();
            try (var st = c.createStatement(); var rs = st.executeQuery("SELECT lote_id, existencia FROM v_existencias_lote")) {
                while (rs.next()) {
                    m.put(rs.getString(1), rs.getDouble(2));
                }
            }
            return m;
        });
        List<LoteRepository.Lote> lotes = db.con(c -> new LoteRepository().deSucursal(c, tienda));
        assertFalse(lotes.isEmpty());
        for (LoteRepository.Lote l : lotes) {
            assertEquals(suma.getOrDefault(l.id(), 0.0), l.existencia().doubleValue(), 0.0001, l.folio());
        }
    }

    @Test
    void alCobrarSeLeenLosMismosPreciosQueEnElCatalogo() {
        String tienda = cajero.usuario().sucursalId();
        Producto refresco = articulo("Refresco de cola 600 ml");
        LoteRepository lotes = new LoteRepository();
        Map<String, Map<String, Long>> todos = db.con(c -> lotes.preciosDeSucursal(c, tienda));
        Map<String, Map<String, Long>> suyos = db.con(c -> lotes.preciosDeProductos(c, tienda,
                List.of(refresco.productoId(), refresco.productoId())));
        assertFalse(suyos.isEmpty());
        assertTrue(suyos.size() < todos.size(), "solo los de ese producto");
        suyos.forEach((lote, precios) -> assertEquals(todos.get(lote), precios));
    }

    @Test
    void elModoLigeroSeEnciendeSoloEnUnaComputadoraLentaHastaQueAlguienElija() {
        long gb = 1024L * 1024 * 1024;
        assertTrue(PreferenciasService.esLenta(2, 4 * gb), "dos procesadores");
        assertTrue(PreferenciasService.esLenta(4, gb), "4 GB de memoria");
        assertFalse(PreferenciasService.esLenta(4, 2 * gb));
        PreferenciasService preferencias = new PreferenciasService(db);
        preferencias.guardarMovimientoReducido(false);
        assertFalse(preferencias.movimientoReducido());
        preferencias.guardarMovimientoReducido(true);
        assertTrue(preferencias.movimientoReducido());
    }
}
