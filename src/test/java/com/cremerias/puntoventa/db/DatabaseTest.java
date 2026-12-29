package com.cremerias.puntoventa.db;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reutilizar conexiones para leer no puede enseñar datos viejos ni dejar la base ocupada. */
class DatabaseTest {

    @TempDir
    Path carpeta;
    private Database db;

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("prueba.db"));
        db.enTransaccion(c -> c.createStatement().executeUpdate("CREATE TABLE t (n INTEGER)"));
    }

    private int cuantos() {
        return db.con(c -> {
            try (var ps = c.prepareStatement("SELECT COUNT(*) FROM t"); var rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }

    private void agregar() {
        db.enTransaccion(c -> {
            try (var st = c.createStatement()) {
                return st.executeUpdate("INSERT INTO t VALUES (1)");
            }
        });
    }

    @Test
    void sinPedirloCadaLecturaCierraLaSuya() throws Exception {
        Connection una = db.con(c -> c);
        assertTrue(una.isClosed());
    }

    @Test
    void reutilizaYSiempreVeLoUltimoQueSeGuardo() {
        db.reusarLecturas();
        assertSame(db.<Connection>con(c -> c), db.<Connection>con(c -> c));
        for (int i = 0; i < 20; i++) {
            assertEquals(i, cuantos());
            agregar();
        }
        assertEquals(20, cuantos());
        db.soltar();
    }

    @Test
    void laQueFallaOQuedaAMediasNoSeReutiliza() throws Exception {
        db.reusarLecturas();
        Connection buena = db.con(c -> c);
        assertThrows(IllegalStateException.class, () -> db.con(c -> {
            throw new IllegalStateException("falla");
        }));
        assertTrue(buena.isClosed());
        Connection aMedias = db.con(c -> {
            c.setAutoCommit(false);
            return c;
        });
        assertTrue(aMedias.isClosed());
        assertNotSame(aMedias, db.<Connection>con(c -> c));
        agregar();
        assertEquals(1, cuantos());
        db.soltar();
    }

    @Test
    void variasPantallasALaVezMientrasSeVende() {
        db.reusarLecturas();
        IntStream.range(0, 200).parallel().forEach(i -> {
            if (i % 4 == 0) {
                agregar();
            } else {
                cuantos();
            }
        });
        assertEquals(50, cuantos());
        db.soltar();
    }

    @Test
    void alSoltarNoDejaArchivosOcupados() throws Exception {
        db.reusarLecturas();
        Connection guardada = db.con(c -> c);
        assertFalse(guardada.isClosed());
        db.soltar();
        assertTrue(guardada.isClosed());
        agregar();
        assertEquals(1, cuantos());
        Files.delete(carpeta.resolve("prueba.db"));
    }
}
