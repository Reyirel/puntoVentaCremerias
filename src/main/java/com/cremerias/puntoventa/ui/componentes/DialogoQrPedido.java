package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** QR del pedido: lo escanea el chofer con su teléfono, o un lector 2D en Nuevo surtido. */
public final class DialogoQrPedido {

    private DialogoQrPedido() {
    }

    /** Texto del QR. Regresa también los productos que no tienen ni código de barras ni clave. */
    public static String texto(String titulo, List<SurtidoService.Linea> lineas, List<String> sinCodigo) {
        StringBuilder sb = new StringBuilder();
        if (titulo != null && !titulo.isBlank()) {
            sb.append('#').append(titulo.strip()).append("\r\n");
        }
        for (SurtidoService.Linea l : lineas) {
            ProductoCatalogo p = l.producto();
            Presentacion pr = p.principal();
            String codigo = pr != null && pr.codigoBarras() != null && !pr.codigoBarras().isBlank() ? pr.codigoBarras().strip()
                    : p.clave() != null && !p.clave().isBlank() ? p.clave().strip()
                    : p.codigoInventario() != null && !p.codigoInventario().isBlank() ? p.codigoInventario().strip() : null;
            if (codigo == null) {
                sinCodigo.add(p.nombre());
                continue;
            }
            BigDecimal cantidad = l.cantidad();
            if (pr != null && !pr.granel() && pr.factor() != null && pr.factor().signum() > 0) {
                cantidad = cantidad.divide(pr.factor(), 3, RoundingMode.HALF_UP);
            }
            sb.append(cantidad.stripTrailingZeros().toPlainString()).append('*').append(codigo).append("\r\n");
        }
        return sb.toString();
    }

    public static void mostrar(Dialogos dialogos, String titulo, List<SurtidoService.Linea> lineas, Runnable alCerrar) {
        List<String> sinCodigo = new ArrayList<>();
        String texto = texto(titulo, lineas, sinCodigo);
        Dialogo d = new Dialogo("QR del pedido", titulo, "mdi2q-qrcode", Dialogo.Tono.INFO);
        d.setPrefWidth(460);
        ImageView qr = new ImageView(imagen(texto, 360));
        Label ayuda = new Label("El chofer lo escanea con la app del camión para ver su carga.");
        ayuda.setWrapText(true);
        if (sinCodigo.isEmpty()) {
            d.setContenido(qr, ayuda);
        } else {
            Label aviso = new Label("Sin código de barras ni clave (no van en el QR): " + String.join(", ", sinCodigo));
            aviso.setWrapText(true);
            d.setContenido(qr, ayuda, aviso);
        }
        Runnable cerrar = () -> {
            d.cerrar();
            if (alCerrar != null) {
                alCerrar.run();
            }
        };
        var listo = d.agregarBoton("Listo", null, cerrar, "accent");
        d.setAlCancelar(cerrar);
        d.setAlConfirmar(cerrar);
        d.setFocoInicial(listo);
        dialogos.mostrar(d);
    }

    private static WritableImage imagen(String texto, int lado) {
        try {
            BitMatrix m = new QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, lado, lado,
                    Map.of(EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name(),
                           EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                           EncodeHintType.MARGIN, 2));
            WritableImage img = new WritableImage(m.getWidth(), m.getHeight());
            PixelWriter pw = img.getPixelWriter();
            for (int y = 0; y < m.getHeight(); y++) {
                for (int x = 0; x < m.getWidth(); x++) {
                    pw.setColor(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            return img;
        } catch (WriterException e) {
            throw new IllegalStateException("No se pudo generar el QR", e);
        }
    }
}
