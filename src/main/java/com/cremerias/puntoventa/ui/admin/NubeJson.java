package com.cremerias.puntoventa.ui.admin;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.OffsetDateTime;

/** Lectura cómoda de lo que responde la nube (campos que pueden venir vacíos). */
final class NubeJson {

    private NubeJson() {
    }

    static String texto(JsonNode f, String campo) {
        JsonNode v = f == null ? null : f.get(campo);
        return v == null || v.isNull() ? null : v.asText();
    }

    static String texto(JsonNode f, String objeto, String campo) {
        return f == null ? null : texto(f.get(objeto), campo);
    }

    static long centavos(JsonNode f, String campo) {
        JsonNode v = f == null ? null : f.get(campo);
        return v == null || v.isNull() ? 0 : v.asLong();
    }

    static Long centavosONulo(JsonNode f, String campo) {
        JsonNode v = f == null ? null : f.get(campo);
        return v == null || v.isNull() ? null : v.asLong();
    }

    static int entero(JsonNode f, String campo) {
        JsonNode v = f == null ? null : f.get(campo);
        return v == null || v.isNull() ? 0 : v.asInt();
    }

    static Integer enteroONulo(JsonNode f, String campo) {
        JsonNode v = f == null ? null : f.get(campo);
        return v == null || v.isNull() ? null : v.asInt();
    }

    static boolean si(JsonNode f, String campo) {
        JsonNode v = f == null ? null : f.get(campo);
        return v != null && v.asBoolean(false);
    }

    static Double decimal(JsonNode f, String campo) {
        JsonNode v = f == null ? null : f.get(campo);
        return v == null || v.isNull() ? null : v.asDouble();
    }

    static Instant instante(JsonNode f, String campo) {
        String v = texto(f, campo);
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (RuntimeException e) {
            try {
                return OffsetDateTime.parse(v.replace(' ', 'T')).toInstant();
            } catch (RuntimeException otro) {
                return null;
            }
        }
    }
}
