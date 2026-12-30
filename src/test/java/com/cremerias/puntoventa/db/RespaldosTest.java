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
    void unaBaseGrandeNoHaceEsperarAlAbrirPeroSuDanoSeAvisa() throws Exception {
        Respaldos grande = new Respaldos(db, carpeta.resolve("respaldos"), 1);
        assertTrue(grande.esGrande());
        assertFalse(respaldos.esGrande());
        int[] lugar = db.con(c -> {
            c.createStatement().execute("INSERT INTO contadores (clave, valor) VALUES ('PRUEBA', 7)");
            c.createStatement().execute("PRAGMA wal_checkpoint(TRUNCATE)");
            try (var rs = c.createStatement().executeQuery("SELECT rootpage, (SELECT page_size FROM pragma_page_size)"
                    + " FROM sqlite_master WHERE name = 'contadores'")) {
                rs.next();
                return new int[] {rs.getInt(1), rs.getInt(2)};
            }
        });
        grande.respaldarSiCorresponde();
        assertEquals(1, archivos().size());
        try (var f = new java.io.RandomAccessFile(db.archivo().toFile(), "rw")) {
            f.seek((long) (lugar[0] - 1) * lugar[1]);
            f.write(new byte[lugar[1]]);
        }
        grande.revisarAlAbrir(); // no se revisa: se abre de inmediato
        Files.setLastModifiedTime(archivos().getFirst(), FileTime.from(Instant.now().minus(Duration.ofHours(25))));
        grande.respaldarSiCorresponde();
        assertEquals(1, archivos().stream().filter(p -> p.toString().endsWith(".db")).count(), "Lo dañado no se copia");
        org.junit.jupiter.api.Assertions.assertThrows(Respaldos.DanoParcial.class, grande::revisarAlAbrir,
                "Al volver a abrir se ofrece el respaldo");
    }

    @Test
    void deUnaBaseGrandeSeGuardanMenosCopias() throws IOException {
        for (int dia = 1; dia <= 28; dia++) {
            Files.write(carpeta.resolve("respaldos/cremerias_202001%02d_080000.db".formatted(dia)), new byte[] {1});
        }
        for (Path p : archivos()) {
            Files.setLastModifiedTime(p, FileTime.from(Instant.now().minus(Duration.ofDays(30))));
        }
        new Respaldos(db, carpeta.resolve("respaldos"), 1).respaldarSiCorresponde();
        assertEquals(5, archivos().size(), "Las tres más nuevas y una de cada una de dos semanas");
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
    void unRespaldoVacioNoSeUsa() throws IOException {
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO contadores (clave, valor) VALUES ('PRUEBA', 7)"));
        Files.move(respaldos.respaldar(), carpeta.resolve("respaldos/cremerias_20261201_080000.db"));
        Files.write(carpeta.resolve("respaldos/cremerias_20261203_080000.db"), new byte[0]);
        Path base = carpeta.resolve("otra.db");
        Files.writeString(base, "dañada".repeat(500));
        assertEquals(java.time.LocalDateTime.of(2026, 12, 1, 8, 0),
                Respaldos.restaurar(base, carpeta.resolve("respaldos")).orElseThrow());
    }

    @Test
    void alArrancarSeNotaUnaPaginaDanada() throws Exception {
        Path base = db.archivo();
        Respaldos.exigirSana(base);
        int[] lugar = db.con(c -> {
            c.createStatement().execute("INSERT INTO contadores (clave, valor) VALUES ('PRUEBA', 7)");
            c.createStatement().execute("PRAGMA wal_checkpoint(TRUNCATE)");
            try (var rs = c.createStatement().executeQuery("SELECT rootpage, (SELECT page_size FROM pragma_page_size)"
                    + " FROM sqlite_master WHERE name = 'contadores'")) {
                rs.next();
                return new int[] {rs.getInt(1), rs.getInt(2)};
            }
        });
        try (var f = new java.io.RandomAccessFile(base.toFile(), "rw")) {
            f.seek((long) (lugar[0] - 1) * lugar[1]);
            f.write(new byte[lugar[1]]);
        }
        var falla = org.junit.jupiter.api.Assertions.assertThrows(Respaldos.DanoParcial.class, () -> Respaldos.exigirSana(base));
        assertTrue(Respaldos.estaDanada(falla), "Se ofrece el respaldo");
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
        var alArrancar = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> Respaldos.exigirSana(base));
        assertTrue(Respaldos.estaDanada(alArrancar) && !(alArrancar instanceof Respaldos.DanoParcial), "Ya ni abre");
        assertTrue(Respaldos.restaurar(base, carpeta.resolve("respaldos")).isPresent());
        assertEquals(Integer.valueOf(1007), new Database(base).con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT valor FROM contadores WHERE clave = 'PRUEBA'")) {
                return rs.next() ? (Integer) rs.getInt(1) : null;
            }
        }), "Los folios ya usados no se repiten");
        assertTrue(archivos().stream().anyMatch(p -> p.getFileName().toString().startsWith("danada_")));
    }

    private static int usuarios(Path base) {
        return new Database(base).con(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM contadores WHERE clave = 'PRUEBA'")) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }

    @Test
    void siNoSePuedeQuitarLaDanadaTodoQuedaComoEstaba() throws IOException {
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO contadores (clave, valor) VALUES ('PRUEBA', 7)"));
        respaldos.respaldar();
        Path guardados = carpeta.resolve("respaldos");
        Path base = carpeta.resolve("otra.db");
        Files.writeString(base, "dañada".repeat(500));
        // Un nombre ya ocupado hace fallar el último movimiento, como un archivo que tiene otro programa.
        Path wal = Files.writeString(carpeta.resolve("otra.db-wal"), "ventas sin subir");
        String hora = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").format(java.time.LocalDateTime.now());
        for (int s = 0; s < 6; s++) {
            Files.createDirectories(guardados.resolve("danada_" + java.time.LocalDateTime.parse(hora,
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")).plusSeconds(s).format(
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + "_otra.db"));
        }
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> Respaldos.restaurar(base, guardados));
        assertTrue(Files.readString(base).startsWith("dañada"), "Sigue la de antes");
        assertEquals("ventas sin subir", Files.readString(wal));
        assertTrue(Respaldos.terminarRestauracion(base, guardados).isEmpty());
        assertTrue(Files.exists(base));
    }

    @Test
    void siSeFueLaLuzAlPonerElRespaldoAlAbrirSeTermina() throws IOException {
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO contadores (clave, valor) VALUES ('PRUEBA', 7)"));
        Path copia = respaldos.respaldar();
        Path base = carpeta.resolve("otra.db");
        Files.copy(copia, carpeta.resolve("otra.db.lista_20261201_080000"));
        assertEquals(java.time.LocalDateTime.of(2026, 12, 1, 8, 0),
                Respaldos.terminarRestauracion(base, carpeta.resolve("respaldos")).orElseThrow());
        assertEquals(1, usuarios(base));
    }

    @Test
    void siFaltaLaBaseYHayRespaldosNoAbreUnaVacia() throws IOException {
        Path base = carpeta.resolve("otra.db");
        assertTrue(Respaldos.terminarRestauracion(base, carpeta.resolve("respaldos")).isEmpty(), "Caja nueva, sin respaldos");
        db.con(c -> c.createStatement().executeUpdate("INSERT INTO contadores (clave, valor) VALUES ('PRUEBA', 7)"));
        respaldos.respaldar();
        org.junit.jupiter.api.Assertions.assertThrows(Respaldos.FaltaBase.class,
                () -> Respaldos.terminarRestauracion(base, carpeta.resolve("respaldos")));
        assertTrue(Respaldos.restaurar(base, carpeta.resolve("respaldos")).isPresent());
        assertEquals(1, usuarios(base));
    }

    @Test
    void unProgramaViejoNoAbreUnaBaseMasNueva() {
        db.con(c -> c.createStatement().executeUpdate(
                "INSERT INTO schema_migraciones (version, archivo, checksum) VALUES (99, 'V99__futura.sql', 'x')"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> new Migraciones(db).aplicar());
    }

    @Test
    void guardaLosUltimosSieteYUnoPorSemanaDelMes() throws IOException {
        java.time.LocalDate hoy = java.time.LocalDate.now();
        // Uno al día durante 60 días, con la limpieza de cada día.
        for (int hace = 60; hace >= 1; hace--) {
            Path p = carpeta.resolve("respaldos/cremerias_" + hoy.minusDays(hace).format(
                    java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "_080000.db");
            Files.write(p, new byte[] {1});
            Files.setLastModifiedTime(p, FileTime.from(Instant.now().minus(Duration.ofDays(hace))));
            if (hace == 1) {
                respaldos.respaldarSiCorresponde();
            } else if (hace % 5 == 0) {
                respaldos.respaldarAntesDeActualizar();
                Files.delete(archivos().stream().filter(x -> x.getFileName().toString().contains(hoy.format(
                        java.time.format.DateTimeFormatter.BASIC_ISO_DATE))).findFirst().orElseThrow());
            }
        }
        List<java.time.LocalDate> quedan = archivos().stream().map(p -> java.time.LocalDate.parse(
                p.getFileName().toString().substring(10, 18), java.time.format.DateTimeFormatter.BASIC_ISO_DATE)).toList().reversed();
        assertEquals(11, quedan.size(), quedan.toString());
        for (int i = 0; i < 7; i++) {
            assertEquals(hoy.minusDays(i), quedan.get(i), "Los de esta semana están todos");
        }
        assertEquals(4, quedan.subList(7, 11).stream().map(d -> d.with(java.time.temporal.TemporalAdjusters
                .previousOrSame(java.time.DayOfWeek.MONDAY))).distinct().count(), "Uno por semana: " + quedan);
        assertTrue(quedan.getLast().isBefore(hoy.minusDays(20)), "Alcanza para casi un mes: " + quedan);
    }

    @Test
    void siNoSePuedeRespaldarSeSabe() throws IOException {
        assertTrue(respaldos.ultimo().isEmpty());
        // En lugar de la carpeta hay un archivo: no se puede escribir ahí.
        Files.delete(carpeta.resolve("respaldos"));
        Files.writeString(carpeta.resolve("respaldos"), "x");
        respaldos.respaldarSiCorresponde();
        assertTrue(respaldos.ultimo().isEmpty());
        assertFalse(respaldos.causa().isBlank());
        Files.delete(carpeta.resolve("respaldos"));
        Files.createDirectories(carpeta.resolve("respaldos"));
        respaldos.respaldarSiCorresponde();
        assertTrue(respaldos.ultimo().isPresent());
        assertEquals(1, archivos().size(), "Sin copias a medias");
    }

    private static long folio(Path base, String clave) {
        return new Database(base).enTransaccion(c ->
                new com.cremerias.puntoventa.repository.ContadorRepository().siguiente(c, clave));
    }

    @Test
    void niLosFoliosQueSeEstrenaronDespuesDelRespaldoSeRepiten() throws IOException {
        Path base = db.archivo();
        Path guardados = carpeta.resolve("respaldos");
        assertEquals(1, folio(base, "venta:caja"), "Una caja nueva empieza en 1");
        respaldos.respaldar();
        java.util.Set<String> usados = new java.util.HashSet<>(List.of("venta:caja 1"));
        // El mismo respaldo se pone tres veces y entre una y otra se sigue trabajando.
        for (int vez = 0; vez < 4; vez++) {
            for (String clave : List.of("venta:caja", "folio:ABO:caja", "venta:caja", "folio:ABO:caja")) {
                String f = clave + " " + folio(base, clave);
                assertTrue(usados.add(f), "Se repitió el folio " + f);
            }
            for (String fin : List.of("-wal", "-shm")) {
                Files.deleteIfExists(base.resolveSibling(base.getFileName() + fin));
            }
            Files.writeString(base, "esto ya no es una base de datos".repeat(200));
            assertTrue(Respaldos.restaurar(base, guardados).isPresent());
            // La fecha del nombre es por segundo: se separan para no esperar.
            for (Path p : archivos()) {
                if (p.getFileName().toString().matches("danada_2\\d{7}_.*")) {
                    Files.move(p, p.resolveSibling("danada_1999010" + vez + "_080000_" + base.getFileName()));
                }
            }
        }
    }
}
