package com.cremerias.puntoventa.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Optional;

/**
 * Aviso de que hay una versión nueva de la caja. La persona administradora lo publica en la nube
 * (Storage, bucket público {@code apps}, archivo {@code cajas/ultima.json}) y cada caja lo lee: si es más
 * nueva que la suya, lo dice abajo junto a la versión. No instala nada solo.
 */
public final class VersionNueva {

    public static final String BUCKET = "apps";
    public static final String RUTA = "cajas/ultima.json";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Lo publicado: versión, qué trae y cuándo. */
    public record Ficha(String version, String notas, Instant publicada) {
    }

    private VersionNueva() {
    }

    /** Lo último publicado, o vacío si nunca se ha publicado o no se pudo leer. */
    public static Optional<Ficha> leer(ProyectoNube proyecto) {
        try {
            String texto = PanelNube.leerPublico(proyecto, BUCKET, RUTA);
            return texto == null ? Optional.empty() : desdeJson(texto);
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    static Optional<Ficha> desdeJson(String texto) {
        try {
            JsonNode n = JSON.readTree(texto);
            String version = n.path("version").asText("").strip();
            if (version.isEmpty()) {
                return Optional.empty();
            }
            String notas = n.path("notas").isTextual() ? n.path("notas").asText().strip() : null;
            Instant publicada = null;
            if (n.path("publicada_en").isTextual()) {
                try {
                    publicada = Instant.parse(n.path("publicada_en").asText());
                } catch (RuntimeException e) {
                    publicada = null;
                }
            }
            return Optional.of(new Ficha(version, notas == null || notas.isEmpty() ? null : notas, publicada));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public static byte[] aJson(String version, String notas) {
        var n = JSON.createObjectNode().put("version", version.strip()).put("publicada_en", Instant.now().toString());
        if (notas == null || notas.isBlank()) {
            n.putNull("notas");
        } else {
            n.put("notas", notas.strip());
        }
        try {
            return JSON.writeValueAsBytes(n);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code true} si {@code nueva} es mayor que {@code actual} (1.10.0 &gt; 1.9.3). Lo que no se entiende no cuenta. */
    public static boolean esMasNueva(String nueva, String actual) {
        int[] a = partes(nueva);
        int[] b = partes(actual);
        if (a == null || b == null) {
            return false;
        }
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }

    private static int[] partes(String v) {
        if (v == null || !v.strip().matches("\\d+(\\.\\d+){0,3}")) {
            return null;
        }
        String[] s = v.strip().split("\\.");
        int[] r = new int[s.length];
        for (int i = 0; i < s.length; i++) {
            r[i] = Integer.parseInt(s[i]);
        }
        return r;
    }
}
