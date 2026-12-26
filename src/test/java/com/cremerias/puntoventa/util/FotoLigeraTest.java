package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FotoLigeraTest {

    @TempDir
    Path carpeta;

    /** 2400 × 1200, roja a la izquierda y azul a la derecha. */
    private static byte[] foto() throws Exception {
        BufferedImage i = new BufferedImage(2400, 1200, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 2400; x++) {
            for (int y = 0; y < 1200; y++) {
                i.setRGB(x, y, (x < 1200 ? Color.RED : Color.BLUE).getRGB());
            }
        }
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        ImageIO.write(i, "jpg", s);
        return s.toByteArray();
    }

    private static byte[] conGiro(byte[] jpg, int giro) {
        byte[] exif = {(byte) 0xFF, (byte) 0xE1, 0, 34, 'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8,
                0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) giro, 0, 0, 0, 0, 0, 0};
        byte[] r = new byte[jpg.length + exif.length];
        System.arraycopy(jpg, 0, r, 0, 2);
        System.arraycopy(exif, 0, r, 2, exif.length);
        System.arraycopy(jpg, 2, r, 2 + exif.length, jpg.length - 2);
        return r;
    }

    private BufferedImage pasar(byte[] datos) throws Exception {
        Path f = Files.write(carpeta.resolve("f.jpg"), datos);
        return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(FotoLigera.desde(f))));
    }

    private static boolean rojo(BufferedImage i, int x, int y) {
        Color c = new Color(i.getRGB(x, y));
        return c.getRed() > c.getBlue();
    }

    @Test
    void laAchicaSinDeformarla() throws Exception {
        BufferedImage r = pasar(foto());
        assertEquals(1000, r.getWidth());
        assertEquals(500, r.getHeight());
        assertTrue(rojo(r, 100, 250) && !rojo(r, 900, 250));
    }

    @Test
    void laEnderezaComoLaTomoElTelefono() throws Exception {
        BufferedImage derecha = pasar(conGiro(foto(), 6)); // un cuarto a la derecha: lo de la izquierda queda arriba
        assertEquals(500, derecha.getWidth());
        assertTrue(rojo(derecha, 250, 100) && !rojo(derecha, 250, 900));
        BufferedImage izquierda = pasar(conGiro(foto(), 8));
        assertTrue(!rojo(izquierda, 250, 100) && rojo(izquierda, 250, 900));
        BufferedImage alReves = pasar(conGiro(foto(), 3));
        assertTrue(!rojo(alReves, 100, 250) && rojo(alReves, 900, 250));
    }

    @Test
    void unaFotoConMuchoDetalleTambienCabeYUnArchivoQueNoEsFotoSeRechaza() throws Exception {
        BufferedImage ruido = new BufferedImage(3000, 3000, BufferedImage.TYPE_INT_RGB);
        Random azar = new Random(1);
        for (int x = 0; x < 3000; x++) {
            for (int y = 0; y < 3000; y++) {
                ruido.setRGB(x, y, azar.nextInt());
            }
        }
        assertTrue(FotoLigera.desde(ruido).length() <= 500_000);
        Path f = Files.writeString(carpeta.resolve("x.jpg"), "no soy una foto");
        assertThrows(IllegalArgumentException.class, () -> FotoLigera.desde(f));
    }
}
