# QR del pedido en la caja del almacén

Al surtir una sucursal o una ruta, la caja muestra un **código QR con el pedido**. Con ese mismo QR se hacen dos cosas:

1. **El chofer lo escanea con su teléfono** (app de los camiones: *Empezar el día → Escanear el QR de mi pedido*, o *Más → Ver pedido de la central*) y ve qué le van a cargar, para revisarlo al recibir.
2. **Se puede meter el pedido en otra caja** escaneándolo con un lector 2D en *Nuevo surtido* (por ejemplo, si el pedido se armó en una computadora y se surte en otra). No hay que cambiar nada para eso: la caja ya entiende cada renglón.

## Formato (no cambiarlo: el teléfono lo lee así)

Texto con un renglón por producto, cada uno terminado en Enter (`\r\n`):

```
#Surtido S-0042 · Ruta Norte
3*7501000000048
1*7501000000055
2.500*MAN
```

- La primera línea, si empieza con `#`, es el título (folio y ruta). El teléfono lo muestra. Al escanearlo en *Nuevo surtido* esa línea sale como "código no encontrado" y no agrega nada.
- `cantidad*código` es el mismo formato que ya usa `LecturaCodigo` (`3*código` suma tres).
  - **código** = código de barras de la presentación principal; si no tiene, la clave del producto o su código de inventario.
  - **cantidad** = cuántas de la presentación principal. Lo que va a granel lleva los kilos con 3 decimales (en la caja se pide pesar de todos modos).

## Cambios en la caja

### 1. Dependencia (pom.xml)

```xml
<dependency>
    <groupId>com.google.zxing</groupId>
    <artifactId>core</artifactId>
    <version>3.5.3</version>
</dependency>
```

Si el proyecto usa `module-info.java`, agregar `requires com.google.zxing;`.

### 2. Archivo nuevo: `ui/componentes/DialogoQrPedido.java`

```java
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
```

Revisar al compilar: los nombres de `Dialogo`, `setContenido`, `agregarBoton` y el ícono `mdi2q-qrcode` se tomaron de `DialogoTicket`; si alguno cambió en tu versión, ajústalo.

### 3. En `DialogoSurtido.java`, al terminar de surtir

Hoy, al registrar el surtido, se muestra el ticket con `alCerrar = null`. Cambiarlo para que, al cerrar el ticket, aparezca el QR **en todos los surtidos**: a una ruta (es la carga para vender) y a una sucursal (es un pedido que lleva el camión; el chofer escanea este QR y el pedido queda a su nombre en la app).

**La primera línea del QR debe traer el folio tal cual** (`#Surtido <folio> · <destino>`): con ese folio la app encuentra el pedido.

```java
Runnable mostrarQr = () -> DialogoQrPedido.mostrar(a.dialogos(),
        "Surtido " + detalle.resumen().folio() + " · " + detalle.resumen().sucursal(), datos, null);
DialogoTicket.mostrar(a.dialogos(), a.avisos(), "Surtido " + detalle.resumen().folio(),
        detalle.resumen().sucursal() + " · " + Dinero.formatear(detalle.resumen().costoCentavos()),
        TicketTexto.lineasSurtido(detalle), mostrarQr);
```

Recomendado: un botón **"QR del pedido"** en el detalle de un surtido ya registrado (*Surtidos*). Los pedidos a sucursales se preparan antes de que llegue el chofer, y así se le puede volver a enseñar el QR.

## Cómo probarlo

1. Surtir una ruta con 3 productos (uno por pieza, uno en caja y uno a granel).
2. Al cerrar el ticket debe salir el QR.
3. En el teléfono, con la app de los camiones: *Más → Ver pedido de la central* → escanear. Deben salir los 3 productos con su cantidad y el folio arriba.
4. Surtir una **sucursal** (con recepción). En el teléfono, *Empezar el día → Tu carga → Escanear pedidos* → escanear su QR: debe decir «Recibiste el pedido de …» y salir en la pestaña *Entregas*.
5. En la caja de esa sucursal, *Recibir surtido → Verificar con escáner*, y escanear los códigos que enseña el teléfono en *Entregas → Entregar*. Debe quedar todo completo.
6. En otra caja, *Nuevo surtido* → escanear el QR con un lector 2D. Deben entrar los 3 productos (el de granel pide el peso). El lector tiene que mandar Enter en cada salto de línea.
