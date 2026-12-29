package com.cremerias.puntoventa.ui.componentes;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Lo que lee el lector en la etiqueta es exactamente el código guardado del producto. */
class EtiquetaCodigoTest {

    private static String leer(BitMatrix m) throws Exception {
        int ancho = (m.getWidth() + 40) * 3;
        int alto = 60;
        int[] puntos = new int[ancho * alto];
        for (int y = 0; y < alto; y++) {
            for (int x = 0; x < ancho; x++) {
                int modulo = x / 3 - 20;
                puntos[y * ancho + x] = modulo >= 0 && modulo < m.getWidth() && m.get(modulo, 0) ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(ancho, alto, puntos)))).getText();
    }

    @Test
    void seLeeLoMismoQueEstaGuardado() throws Exception {
        // De 13 bueno, de 12 (antes salía con uno más), de 13 con el último equivocado, corto y con letras.
        for (String codigo : List.of("7501055363278", "012345678905", "7501055363270", "20015", "QOAX-01")) {
            assertEquals(codigo, leer(EtiquetaPrecio.rayas(codigo)));
        }
        assertNull(EtiquetaPrecio.rayas("ñandú"));
    }
}
