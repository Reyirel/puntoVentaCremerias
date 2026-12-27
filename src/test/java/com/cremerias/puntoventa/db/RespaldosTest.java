package com.cremerias.puntoventa.db;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RespaldosTest {

    @TempDir
    Path carpeta;

    private Database db;
    private Respaldos respaldos;

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("caja.db"));
        new Migraciones(db).aplicar();
        respaldos = new Respaldos(db, carpeta.resolve("respaldos"));
        carpeta.resolve("respaldos").toFile().mkdirs();
    }

    private List<Path> archivos() throws IOException {
        try (Stream<Path> s = Files.list(carpeta.resolve("respaldos"))) {
            return s.sorted().toList();
        }
    }

    @Test
    void haceUnoAlDiaAunqueElProgramaSigaAbierto() throws IOException {
        // Resto de una copia que se quedó a medias: no estorba ni cuenta como respaldo.
        Files.writeString(carpeta.resolve("respaldos/respaldo_en_curso.tmp"), "a medias");
        respaldos.respaldarSiCorresponde();
        assertEquals(1, archivos().size());
        respaldos.respaldarSiCorresponde();
        assertEquals(1, archivos().size(), "El de hoy ya está");

        Path viejo = archivos().getFirst();
        Path ayer = viejo.resolveSibling("cremerias_20200101_080000.db");
        Files.move(viejo, ayer);
        Files.setLastModifiedTime(ayer, FileTime.from(Instant.now().minus(Duration.ofHours(25))));
        respaldos.respaldarSiCorresponde();
        assertEquals(2, archivos().size());
        boolean seAbre = new Database(archivos().getLast()).con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM schema_migraciones")) {
                return rs.next() && rs.getInt(1) > 0;
            }
        });
        assertTrue(seAbre, "La copia se puede abrir");
    }

    @Test
    void sabeCuandoLaBaseSeVaAActualizar() {
        assertFalse(new Migraciones(db).hayPorAplicar(), "Ya está al día");
        Database vieja = new Database(carpeta.resolve("vieja.db"));
        assertFalse(new Migraciones(vieja).hayPorAplicar(), "Una base nueva no tiene nada que cuidar");
        new Migraciones(vieja).aplicarHasta(20);
        assertTrue(new Migraciones(vieja).hayPorAplicar());
    }

    @Test
    void unRespaldoConFechaDelFuturoNoBorraLosBuenos() throws IOException {
        Path futuro = carpeta.resolve("respaldos/cremerias_20991226_090000.db");
        Files.write(futuro, new byte[] {1});
        Files.setLastModifiedTime(futuro, FileTime.from(Instant.now().plus(Duration.ofDays(365))));
        respaldos.respaldarSiCorresponde();
        assertEquals(2, archivos().size(), "Hace el de hoy aunque haya uno «más nuevo»");
        respaldos.respaldarSiCorresponde();
        assertEquals(2, archivos().size());
    }

    @Test
    void siLaBaseSeDanaSePoneElUltimoRespaldoYLaDanadaSeGuarda() throws IOException {
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO contadores (clave, valor) VALUES ('PRUEBA', 7)"));
        respaldos.respaldar();
        Path base = carpeta.resolve("otra.db");
        Files.writeString(base, "esto ya no es una base de datos".repeat(200));
        Exception falla = org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
                () -> new Database(base).con(c -> c.createStatement().executeQuery("SELECT COUNT(*) FROM contadores").next()));
        assertTrue(Respaldos.estaDanada(falla));
        assertTrue(Respaldos.restaurar(base, carpeta.resolve("respaldos")).isPresent());
        assertEquals(Integer.valueOf(1007), new Database(base).con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT valor FROM contadores WHERE clave = 'PRUEBA'")) {
                return rs.next() ? (Integer) rs.getInt(1) : null;
            }
        }), "Los folios ya usados no se repiten");
        assertTrue(archivos().stream().anyMatch(p -> p.getFileName().toString().startsWith("danada_")));
    }
}
