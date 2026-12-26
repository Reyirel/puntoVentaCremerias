package com.cremerias.puntoventa.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** El aviso de versión nueva compara bien las versiones y lee lo que publica la persona administradora. */
class VersionNuevaTest {

    @Test
    void comparaComoNumerosNoComoTexto() {
        assertTrue(VersionNueva.esMasNueva("1.10.0", "1.9.3"));
        assertTrue(VersionNueva.esMasNueva("1.0.1", "1.0"));
        assertFalse(VersionNueva.esMasNueva("1.0.0", "1.0"));
        assertFalse(VersionNueva.esMasNueva("1.2.0", "1.2.0"));
        assertFalse(VersionNueva.esMasNueva("1.1.9", "1.2.0"));
        assertFalse(VersionNueva.esMasNueva("nueva", "1.0.0"));
        assertFalse(VersionNueva.esMasNueva("2.0.0", null));
    }

    @Test
    void loPublicadoSeLeeIgual() {
        String json = new String(VersionNueva.aJson(" 1.3.0 ", " Marcar varios "), StandardCharsets.UTF_8);
        var ficha = VersionNueva.desdeJson(json).orElseThrow();
        assertEquals("1.3.0", ficha.version());
        assertEquals("Marcar varios", ficha.notas());
        assertTrue(ficha.publicada() != null);

        var sinNotas = VersionNueva.desdeJson(new String(VersionNueva.aJson("1.3.0", "  "), StandardCharsets.UTF_8))
                .orElseThrow();
        assertNull(sinNotas.notas());
        assertTrue(VersionNueva.desdeJson("{}").isEmpty());
        assertTrue(VersionNueva.desdeJson("no es json").isEmpty());
    }
}
