package com.cremerias.puntoventa.util;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/** Achica una foto del teléfono (varios MB) a un JPEG de unos 100 KB en base64, derecha aunque se haya tomado de lado. */
public final class FotoLigera {

    private static final int LADO = 1000;
    private static final int MAX_BASE64 = 500_000;

    private FotoLigera() {
    }

    public static String desde(Path archivo) {
        try {
            byte[] datos = Files.readAllBytes(archivo);
            BufferedImage imagen = leer(datos);
            if (imagen == null) {
                throw new IllegalArgumentException("Esa foto no se puede abrir. Usa una en JPG o PNG.");
            }
            return comprimir(imagen, orientacion(datos));
        } catch (IOException e) {
            throw new IllegalArgumentException("No se pudo abrir esa foto. Prueba con otra en JPG o PNG.", e);
        }
    }

    /** Una foto enorme se lee saltando puntos: completa podía acabarse la memoria, y al final queda de 1000. */
    private static BufferedImage leer(byte[] datos) throws IOException {
        try (var flujo = ImageIO.createImageInputStream(new ByteArrayInputStream(datos))) {
            var lectores = ImageIO.getImageReaders(flujo);
            if (!lectores.hasNext()) {
                return null;
            }
            var lector = lectores.next();
            try {
                lector.setInput(flujo, true, true);
                var p = lector.getDefaultReadParam();
                int cada = Math.max(1, Math.max(lector.getWidth(0), lector.getHeight(0)) / (LADO * 3));
                p.setSourceSubsampling(cada, cada, 0, 0);
                return lector.read(0, p);
            } finally {
                lector.dispose();
            }
        }
    }

    public static String desde(BufferedImage imagen) {
        try {
            return comprimir(imagen, 1);
        } catch (IOException e) {
            throw new IllegalArgumentException("No se pudo usar esa foto.", e);
        }
    }

    private static String comprimir(BufferedImage original, int orientacion) throws IOException {
        for (double lado = LADO; ; lado *= 0.7) {
            String texto = Base64.getEncoder().encodeToString(jpeg(achicar(original, orientacion, lado)));
            if (texto.length() <= MAX_BASE64 || lado < 300) {
                return texto;
            }
        }
    }

    private static BufferedImage achicar(BufferedImage o, int orientacion, double lado) {
        int w = o.getWidth();
        int h = o.getHeight();
        double escala = Math.min(1, lado / Math.max(w, h));
        boolean acostada = orientacion == 6 || orientacion == 8;
        int ancho = Math.max(1, (int) Math.round((acostada ? h : w) * escala));
        int alto = Math.max(1, (int) Math.round((acostada ? w : h) * escala));
        BufferedImage r = new BufferedImage(ancho, alto, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = r.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, ancho, alto);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        AffineTransform t = new AffineTransform();
        t.scale(escala, escala);
        switch (orientacion) {
            case 3 -> {
                t.translate(w, h);
                t.rotate(Math.PI);
            }
            case 6 -> {
                t.translate(h, 0);
                t.rotate(Math.PI / 2);
            }
            case 8 -> {
                t.translate(0, w);
                t.rotate(-Math.PI / 2);
            }
            default -> {
            }
        }
        g.drawImage(o, t, null);
        g.dispose();
        return r;
    }

    private static byte[] jpeg(BufferedImage imagen) throws IOException {
        ImageWriter escritor = ImageIO.getImageWritersByFormatName("jpg").next();
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (var flujo = ImageIO.createImageOutputStream(salida)) {
            escritor.setOutput(flujo);
            ImageWriteParam p = escritor.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.6f);
            escritor.write(null, new IIOImage(imagen, null, null), p);
        } finally {
            escritor.dispose();
        }
        return salida.toByteArray();
    }

    /** El giro que el teléfono anota en la foto (EXIF); 1 si no dice nada. */
    static int orientacion(byte[] d) {
        try {
            if ((d[0] & 0xFF) != 0xFF || (d[1] & 0xFF) != 0xD8) {
                return 1;
            }
            int i = 2;
            while (i + 4 < d.length && (d[i] & 0xFF) == 0xFF && (d[i + 1] & 0xFF) != 0xDA) {
                int largo = numero(d, i + 2, 2, false);
                if ((d[i + 1] & 0xFF) == 0xE1 && d[i + 4] == 'E' && d[i + 5] == 'x' && d[i + 6] == 'i' && d[i + 7] == 'f') {
                    int base = i + 10;
                    boolean intel = d[base] == 'I';
                    int tabla = base + numero(d, base + 4, 4, intel);
                    int cuantos = numero(d, tabla, 2, intel);
                    for (int k = 0; k < cuantos; k++) {
                        int campo = tabla + 2 + 12 * k;
                        if (numero(d, campo, 2, intel) == 0x0112) {
                            return numero(d, campo + 8, 2, intel);
                        }
                    }
                    return 1;
                }
                i += 2 + largo;
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            return 1; // datos incompletos: se usa como viene
        }
        return 1;
    }

    private static int numero(byte[] d, int desde, int bytes, boolean intel) {
        int n = 0;
        for (int k = 0; k < bytes; k++) {
            n = n << 8 | d[desde + (intel ? bytes - 1 - k : k)] & 0xFF;
        }
        return n;
    }
}
