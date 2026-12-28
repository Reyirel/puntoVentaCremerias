package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.service.admin.AvisoRespaldosService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvisoRespaldosTest {

    @TempDir
    Path carpeta;

    private Database db;
    private String caja;
    private final Instant hoy = Instant.now();

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("caja.db"));
        new Migraciones(db).aplicar();
        caja = db.enTransaccion(c -> new DispositivoRepository().obtenerOCrear(c, null));
    }

    private AvisoRespaldosService a(Duration despues) {
        return new AvisoRespaldosService(db, Clock.fixed(hoy.plus(despues), ZoneOffset.UTC), caja);
    }

    private int anotados() {
        return db.con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM bitacora WHERE entidad = 'respaldos'")) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }

    @Test
    void avisaAlTercerDiaUnaVezAlDiaYSeQuitaSolo() {
        Optional<Instant> ultimo = Optional.of(hoy);
        a(Duration.ofHours(71)).revisar(ultimo, "x");
        assertEquals(0, anotados(), "Dos días sin respaldo todavía no es noticia");

        a(Duration.ofHours(72)).revisar(ultimo, "Su disco está casi lleno.");
        a(Duration.ofHours(73)).revisar(ultimo, "Su disco está casi lleno.");
        assertEquals(1, anotados(), "Revisa cada hora, pero lo anota una vez al día");
        var lista = a(Duration.ofHours(73)).pendientes();
        assertEquals(1, lista.size());
        assertEquals("Lleva 3 días sin respaldo. Su disco está casi lleno.", lista.getFirst().detalle());
        assertEquals(DispositivoRepository.nombreCaja(caja), lista.getFirst().caja());

        a(Duration.ofHours(97)).revisar(ultimo, "x");
        assertEquals(2, anotados());
        assertEquals(1, a(Duration.ofHours(97)).pendientes().size(), "Es la misma caja");

        a(Duration.ofHours(98)).revisar(Optional.of(hoy.plus(Duration.ofHours(98))), "x");
        assertTrue(a(Duration.ofHours(98)).pendientes().isEmpty());
        a(Duration.ofHours(99)).revisar(Optional.of(hoy.plus(Duration.ofHours(98))), "x");
        assertEquals(3, anotados(), "Que ya respaldó se anota una sola vez");
    }

    @Test
    void laQueNuncaHaPodidoTambienAvisaYLaRetiradaNoSeQueda() {
        a(Duration.ofDays(1)).revisar(Optional.empty(), "x");
        assertEquals(0, anotados(), "Recién instalada");
        a(Duration.ofDays(4)).revisar(Optional.empty(), "x");
        assertEquals(1, a(Duration.ofDays(4)).pendientes().size());
        assertTrue(a(Duration.ofDays(12)).pendientes().isEmpty(), "Ya no se usa esa computadora");
    }
}
