package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueHaceTest {

    @Test
    void reconoceElNombreAunqueLleveConteoOPuntos() {
        assertEquals(QueHace.de("Surtir"), QueHace.de("Surtir…"));
        assertEquals(QueHace.de("Guías"), QueHace.de("Guías (3)"));
        assertNull(QueHace.de("Guardar"));
        assertNull(QueHace.de(null));
    }

    @Test
    void elMenuDiceParaQueSirveCadaPantalla() {
        assertEquals("Comparar\nAquí ves si cada tienda vende más o menos que antes, en dinero y en kilos.",
                QueHace.pantalla("comparar", "Comparar"));
        assertEquals("Otra", QueHace.pantalla("no-existe", "Otra"));
    }

    @Test
    void cadaMensajeEsDeAlgoQueSiExisteYEsCorto() throws IOException {
        String codigo;
        try (var archivos = Files.walk(Path.of("src/main/java/com/cremerias/puntoventa/ui"))) {
            codigo = archivos.filter(p -> p.toString().endsWith(".java") && !p.endsWith("QueHace.java")
                    && !p.toString().contains("tutorial")).map(QueHaceTest::leer).collect(Collectors.joining());
        }
        QueHace.botones().forEach((nombre, hace) -> {
            assertTrue(codigo.contains("\"" + nombre), "Ya no hay nada que se llame «" + nombre + "»");
            assertTrue(hace.length() <= 90, nombre + ": " + hace.length());
        });
    }

    private static String leer(Path p) {
        try {
            return Files.readString(p);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
