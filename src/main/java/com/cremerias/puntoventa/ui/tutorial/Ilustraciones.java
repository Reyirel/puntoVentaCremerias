package com.cremerias.puntoventa.ui.tutorial;

import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PathTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.Line;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;

/**
 * Ilustraciones animadas del tutorial, dibujadas con figuras e íconos (sin imágenes): toman los
 * colores del tema claro u oscuro desde la hoja de estilos (clases {@code tut-*}).
 *
 * <p>Cada figura se coloca en su estado final y la animación la lleva hasta ahí desde el inicio de
 * cada vuelta. Así, con "Reducir animaciones" basta con no reproducirla: se ve la escena completa
 * y quieta.
 */
public final class Ilustraciones {

    public static final double ANCHO = 560;
    public static final double ALTO = 210;

    private static final PseudoClass ACTIVA = PseudoClass.getPseudoClass("activa");

    /** Lienzo con sus figuras y la animación que se repite mientras el paso está a la vista. */
    public record Escena(Pane lienzo, Animation animacion) {
    }

    private Ilustraciones() {
    }

    // ------------------------------------------------------------------ escenas

    /** El negocio de un vistazo: tiendas, almacén y rutas alrededor de la cremería. */
    public static Escena bienvenida() {
        Pane p = lienzo();
        StackPane centro = ficha("mdi2c-cheese", 104, "tut-acento");
        ubicar(centro, ANCHO / 2 - 52, 46);
        StackPane tienda = ficha("mdi2s-storefront-outline", 60, "tut-suave");
        ubicar(tienda, 92, 26);
        StackPane almacen = ficha("mdi2w-warehouse", 60, "tut-suave");
        ubicar(almacen, 96, 122);
        StackPane camion = ficha("mdi2t-truck-delivery-outline", 60, "tut-suave");
        ubicar(camion, 404, 26);
        StackPane nube = ficha("mdi2c-cloud-outline", 60, "tut-suave");
        ubicar(nube, 400, 122);
        p.getChildren().addAll(linea(152, 56, 228, 88), linea(156, 152, 228, 120), linea(404, 56, 332, 88),
                linea(400, 152, 332, 120), centro, tienda, almacen, camion, nube);

        ScaleTransition latido = new ScaleTransition(Duration.millis(900), centro);
        latido.setFromX(1);
        latido.setFromY(1);
        latido.setToX(1.07);
        latido.setToY(1.07);
        latido.setAutoReverse(true);
        latido.setCycleCount(Animation.INDEFINITE);

        Timeline aparecen = new Timeline();
        aparecer(aparecen, tienda, 0.2, 0, 12);
        aparecer(aparecen, almacen, 0.5, 0, 12);
        aparecer(aparecen, camion, 0.8, 0, 12);
        aparecer(aparecen, nube, 1.1, 0, 12);
        return new Escena(p, new ParallelTransition(latido, aparecen));
    }

    /** Sin internet la caja guarda todo; al volver la conexión sube sola a la nube. */
    public static Escena sinInternet() {
        Pane p = lienzo();
        StackPane caja = ficha("mdi2m-monitor-dashboard", 84, "tut-acento");
        ubicar(caja, 60, 44);
        StackPane nube = ficha("mdi2c-cloud-outline", 84, "tut-suave");
        ubicar(nube, 416, 44);
        FontIcon senal = icono("mdi2w-wifi", 30, "tut-icono-exito");
        StackPane senalCaja = new StackPane(senal);
        ubicar(senalCaja, ANCHO / 2 - 20, 30);
        senalCaja.setPrefSize(40, 40);

        Label textoCaja = texto("Se guarda en la caja", "tut-nota");
        ubicarCentro(textoCaja, 102, 148, 180);
        Label textoNube = texto("Se sincroniza sola", "tut-nota");
        ubicarCentro(textoNube, 458, 148, 180);
        p.getChildren().addAll(caja, nube, senalCaja, textoCaja, textoNube);

        List<Circle> paquetes = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Circle c = new Circle(6);
            c.getStyleClass().add("tut-paquete");
            c.setCenterX(160 + i * 64);
            c.setCenterY(86);
            paquetes.add(c);
            p.getChildren().add(c);
        }

        Timeline t = new Timeline();
        // 0–2 s: sin internet, la caja sigue trabajando; 2–4.4 s: vuelve la señal y todo sube.
        t.getKeyFrames().add(new KeyFrame(Duration.ZERO, e -> {
            senal.setIconLiteral("mdi2w-wifi-off");
            reemplazarClase(senal, "tut-icono-exito", "tut-icono-peligro");
            textoNube.setText("Esperando conexión…");
        }));
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(2), e -> {
            senal.setIconLiteral("mdi2w-wifi");
            reemplazarClase(senal, "tut-icono-peligro", "tut-icono-exito");
            textoNube.setText("Se sincroniza sola");
        }));
        for (int i = 0; i < paquetes.size(); i++) {
            Circle c = paquetes.get(i);
            double inicio = 2.1 + i * 0.25;
            double distancia = 416 - c.getCenterX();
            t.getKeyFrames().addAll(
                    new KeyFrame(Duration.ZERO, new KeyValue(c.translateXProperty(), -(c.getCenterX() - 150)),
                            new KeyValue(c.opacityProperty(), 1)),
                    new KeyFrame(Duration.seconds(inicio), new KeyValue(c.translateXProperty(), -(c.getCenterX() - 150)),
                            new KeyValue(c.opacityProperty(), 1)),
                    new KeyFrame(Duration.seconds(inicio + 1.2), new KeyValue(c.translateXProperty(), distancia,
                            Interpolator.EASE_IN), new KeyValue(c.opacityProperty(), 0)));
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(4.6)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Se escanea el código y el producto entra a la venta; el total se actualiza solo. */
    public static Escena escanear() {
        Pane p = lienzo();
        StackPane lector = ficha("mdi2b-barcode", 104, "tut-acento");
        ubicar(lector, 44, 50);
        Rectangle laser = new Rectangle(70, 3);
        laser.getStyleClass().add("tut-laser");
        laser.setX(61);
        laser.setY(74);
        p.getChildren().addAll(lector, laser);

        String[][] productos = {{"Queso Oaxaca 0.500 kg", "$95.00"}, {"Crema 1 L", "$48.00"}, {"Jamón 0.250 kg", "$42.50"}};
        String[] totales = {"$95.00", "$143.00", "$185.50"};
        VBox venta = panel(310);
        List<Node> filas = new ArrayList<>();
        for (String[] prod : productos) {
            Node fila = fila(prod[0], prod[1]);
            filas.add(fila);
            venta.getChildren().add(fila);
        }
        Label total = texto("Total  $185.50", "tut-total");
        HBox pie = new HBox(espacio(), total);
        pie.getStyleClass().add("tut-pie-panel");
        venta.getChildren().add(pie);
        ubicar(venta, 206, 26);
        p.getChildren().add(venta);

        TranslateTransition barrido = new TranslateTransition(Duration.millis(700), laser);
        barrido.setFromY(0);
        barrido.setToY(52);
        barrido.setAutoReverse(true);
        barrido.setCycleCount(Animation.INDEFINITE);

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> total.setText("Total  $0.00")));
        for (int i = 0; i < filas.size(); i++) {
            double s = 0.6 + i * 1.1;
            aparecer(t, filas.get(i), s, 18, 0);
            String valor = totales[i];
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(s + 0.2), e -> total.setText("Total  " + valor)));
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(5)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, new ParallelTransition(barrido, t));
    }

    /** Las teclas de función de la caja, una por una, con lo que hace cada una. */
    public static Escena atajos() {
        String[][] teclas = {
                {"F1", "Buscar un producto"}, {"F2", "Cambiar la cantidad"}, {"F3", "Poner la venta en espera"},
                {"F4", "Recuperar una venta en espera"}, {"F5", "Ver las ventas del turno"},
                {"F6", "Meter o sacar efectivo"}, {"F7", "Devolución de un ticket"},
                {"F8", "Quitar la venta en curso"}, {"F9", "Corte de caja"}, {"F12", "Cobrar"}};
        Pane p = lienzo();
        HBox fila = new HBox(8);
        fila.setAlignment(Pos.CENTER);
        fila.setPrefWidth(ANCHO);
        List<Label> etiquetas = new ArrayList<>();
        for (String[] tecla : teclas) {
            Label l = new Label(tecla[0]);
            l.getStyleClass().add("tut-tecla");
            etiquetas.add(l);
            fila.getChildren().add(l);
        }
        ubicar(fila, 0, 58);
        Label descripcion = texto("", "tut-leyenda");
        descripcion.setPrefWidth(ANCHO);
        descripcion.setAlignment(Pos.CENTER);
        ubicar(descripcion, 0, 126);
        p.getChildren().addAll(fila, descripcion);

        // Estado quieto: la tecla más usada.
        int ultima = teclas.length - 1;
        etiquetas.get(ultima).pseudoClassStateChanged(ACTIVA, true);
        descripcion.setText(teclas[ultima][0] + " · " + teclas[ultima][1]);

        Timeline t = new Timeline();
        for (int i = 0; i < teclas.length; i++) {
            int indice = i;
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(i * 1.1), e -> {
                for (int j = 0; j < etiquetas.size(); j++) {
                    etiquetas.get(j).pseudoClassStateChanged(ACTIVA, j == indice);
                }
                descripcion.setText(teclas[indice][0] + " · " + teclas[indice][1]);
            }));
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(teclas.length * 1.1)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Se elige cómo paga el cliente y sale el ticket. */
    public static Escena cobro() {
        Pane p = lienzo();
        StackPane impresora = ficha("mdi2p-printer-outline", 84, "tut-suave");
        ubicar(impresora, 70, 104);
        VBox ticket = new VBox(5);
        ticket.getStyleClass().add("tut-ticket");
        ticket.setPrefSize(76, 96);
        for (int i = 0; i < 5; i++) {
            Rectangle r = new Rectangle(i == 4 ? 30 : 52, 4);
            r.getStyleClass().add("tut-renglon");
            ticket.getChildren().add(r);
        }
        ubicar(ticket, 74, 14);
        p.getChildren().addAll(ticket, impresora);

        String[][] metodos = {{"mdi2c-cash", "Efectivo"}, {"mdi2c-credit-card-outline", "Tarjeta"},
                {"mdi2b-bank-transfer", "Transferencia"}};
        VBox opciones = new VBox(10);
        List<HBox> chips = new ArrayList<>();
        for (String[] m : metodos) {
            HBox chip = new HBox(10, icono(m[0], 20, "tut-icono"), texto(m[1], "tut-chip-texto"));
            chip.setAlignment(Pos.CENTER_LEFT);
            chip.getStyleClass().add("tut-chip");
            chip.setPrefWidth(220);
            chips.add(chip);
            opciones.getChildren().add(chip);
        }
        Label cambio = texto("Cambio: $14.50", "tut-total");
        opciones.getChildren().add(cambio);
        ubicar(opciones, 270, 30);
        p.getChildren().add(opciones);
        chips.getFirst().pseudoClassStateChanged(ACTIVA, true);

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> cambio.setOpacity(0)));
        for (int i = 0; i < chips.size(); i++) {
            int indice = i;
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(0.2 + i * 0.7), e -> marcarSolo(chips, indice)));
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(2.4), e -> marcarSolo(chips, 0)));
        aparecer(t, cambio, 2.6, 0, 8);
        t.getKeyFrames().addAll(
                new KeyFrame(Duration.ZERO, new KeyValue(ticket.translateYProperty(), 92), new KeyValue(ticket.opacityProperty(), 0)),
                new KeyFrame(Duration.seconds(2.9), new KeyValue(ticket.translateYProperty(), 92), new KeyValue(ticket.opacityProperty(), 0)),
                new KeyFrame(Duration.seconds(3.0), new KeyValue(ticket.opacityProperty(), 1)),
                new KeyFrame(Duration.seconds(4.2), new KeyValue(ticket.translateYProperty(), 0, Interpolator.EASE_OUT)),
                new KeyFrame(Duration.seconds(5.6)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Al cerrar el turno se cuenta el efectivo del cajón. */
    public static Escena corte() {
        Pane p = lienzo();
        StackPane calculadora = ficha("mdi2c-calculator-variant-outline", 96, "tut-acento");
        ubicar(calculadora, 54, 54);
        p.getChildren().add(calculadora);

        List<Node> monedas = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Rectangle moneda = new Rectangle(64, 14);
            moneda.setArcWidth(14);
            moneda.setArcHeight(14);
            moneda.getStyleClass().add("tut-moneda");
            moneda.setX(206);
            moneda.setY(164 - i * 17);
            monedas.add(moneda);
            p.getChildren().add(moneda);
        }

        VBox resumen = panel(230);
        resumen.getChildren().addAll(fila("Billetes", "$2,300.00"), fila("Monedas", "$150.00"));
        HBox cuadra = new HBox(8, icono("mdi2c-check-circle-outline", 20, "tut-icono-exito"), texto("Contado: $2,450.00", "tut-exito"));
        cuadra.setAlignment(Pos.CENTER_LEFT);
        cuadra.getStyleClass().add("tut-pie-panel");
        resumen.getChildren().add(cuadra);
        ubicar(resumen, 300, 44);
        p.getChildren().add(resumen);

        Timeline t = new Timeline();
        for (int i = 0; i < monedas.size(); i++) {
            Node m = monedas.get(i);
            double s = 0.2 + i * 0.35;
            t.getKeyFrames().addAll(
                    new KeyFrame(Duration.ZERO, new KeyValue(m.translateYProperty(), -150), new KeyValue(m.opacityProperty(), 0)),
                    new KeyFrame(Duration.seconds(s), new KeyValue(m.translateYProperty(), -150), new KeyValue(m.opacityProperty(), 0)),
                    new KeyFrame(Duration.seconds(s + 0.4), new KeyValue(m.translateYProperty(), 0, Interpolator.EASE_IN),
                            new KeyValue(m.opacityProperty(), 1)));
        }
        aparecer(t, cuadra, 2.4, 0, 8);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(4.6)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** El cajero pide permiso y el supervisor autoriza con su contraseña. */
    public static Escena autorizacion(String pedido) {
        Pane p = lienzo();
        StackPane cajero = ficha("mdi2a-account-outline", 76, "tut-suave");
        ubicar(cajero, 52, 64);
        StackPane supervisor = ficha("mdi2a-account-tie-outline", 76, "tut-suave");
        ubicar(supervisor, 432, 64);
        FontIcon candado = icono("mdi2l-lock-outline", 46, "tut-icono-acento");
        StackPane centro = new StackPane(candado);
        centro.getStyleClass().add("tut-circulo-borde");
        centro.setPrefSize(92, 92);
        ubicar(centro, ANCHO / 2 - 46, 56);

        Label burbuja = texto(pedido, "tut-burbuja");
        ubicar(burbuja, 30, 22);
        HBox pin = new HBox(8);
        pin.setAlignment(Pos.CENTER);
        List<Node> puntos = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Circle c = new Circle(6);
            c.getStyleClass().add("tut-pin");
            puntos.add(c);
            pin.getChildren().add(c);
        }
        ubicar(pin, 432, 154);
        pin.setPrefWidth(76);
        Label resultado = texto("Autorizado", "tut-exito");
        resultado.setPrefWidth(ANCHO);
        resultado.setAlignment(Pos.CENTER);
        ubicar(resultado, 0, 166);
        p.getChildren().addAll(cajero, supervisor, centro, burbuja, pin, resultado);
        candado.setIconLiteral("mdi2l-lock-open-check-outline");

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> {
            candado.setIconLiteral("mdi2l-lock-outline");
            reemplazarClase(candado, "tut-icono-exito", "tut-icono-acento");
        }));
        aparecer(t, burbuja, 0.3, 0, 10);
        for (int i = 0; i < puntos.size(); i++) {
            aparecer(t, puntos.get(i), 1.4 + i * 0.3, 0, 0);
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(2.9), e -> {
            candado.setIconLiteral("mdi2l-lock-open-check-outline");
            reemplazarClase(candado, "tut-icono-acento", "tut-icono-exito");
        }));
        aparecer(t, resultado, 3.0, 0, 8);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(5)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** El almacén surte a las sucursales y a las rutas: el camión lleva la mercancía. */
    public static Escena surtido() {
        Pane p = lienzo();
        StackPane almacen = ficha("mdi2w-warehouse", 92, "tut-acento");
        ubicar(almacen, 36, 58);
        StackPane tienda = ficha("mdi2s-storefront-outline", 66, "tut-suave");
        ubicar(tienda, 452, 20);
        StackPane ruta = ficha("mdi2m-map-marker-path", 66, "tut-suave");
        ubicar(ruta, 452, 124);
        Label etiquetaTienda = texto("Sucursal", "tut-nota");
        ubicarCentro(etiquetaTienda, 485, 88, 120);
        Label etiquetaRuta = texto("Ruta", "tut-nota");
        ubicarCentro(etiquetaRuta, 485, 192, 120);
        p.getChildren().addAll(linea(128, 104, 452, 53), linea(128, 104, 452, 157), almacen, tienda, ruta,
                etiquetaTienda, etiquetaRuta);

        StackPane camion = ficha("mdi2t-truck-delivery-outline", 48, "tut-camion");
        ubicar(camion, 266, 54);
        p.getChildren().add(camion);

        // Recorrido: almacén → sucursal → almacén → ruta.
        double ox = 266;
        double oy = 54;
        Timeline t = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(camion.translateXProperty(), 130 - ox),
                        new KeyValue(camion.translateYProperty(), 80 - oy)),
                new KeyFrame(Duration.seconds(1.6), new KeyValue(camion.translateXProperty(), 396 - ox, Interpolator.EASE_BOTH),
                        new KeyValue(camion.translateYProperty(), 30 - oy, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.seconds(2.1), new KeyValue(camion.translateXProperty(), 396 - ox),
                        new KeyValue(camion.translateYProperty(), 30 - oy)),
                new KeyFrame(Duration.seconds(2.2), new KeyValue(camion.translateXProperty(), 130 - ox),
                        new KeyValue(camion.translateYProperty(), 80 - oy)),
                new KeyFrame(Duration.seconds(3.8), new KeyValue(camion.translateXProperty(), 396 - ox, Interpolator.EASE_BOTH),
                        new KeyValue(camion.translateYProperty(), 134 - oy, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.seconds(4.6), new KeyValue(camion.translateXProperty(), 396 - ox),
                        new KeyValue(camion.translateYProperty(), 134 - oy)));
        t.getKeyFrames().addAll(
                new KeyFrame(Duration.seconds(1.5), new KeyValue(camion.opacityProperty(), 1)),
                new KeyFrame(Duration.seconds(2.1), new KeyValue(camion.opacityProperty(), 0)),
                new KeyFrame(Duration.seconds(2.2), new KeyValue(camion.opacityProperty(), 1)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** El QR del pedido: el almacén lo muestra al surtir y el chofer lo escanea con su teléfono. */
    public static Escena qrPedido() {
        Pane p = lienzo();
        StackPane almacen = ficha("mdi2w-warehouse", 80, "tut-acento");
        ubicar(almacen, 30, 64);
        Label etiquetaAlmacen = texto("Almacén", "tut-nota");
        ubicarCentro(etiquetaAlmacen, 70, 150, 120);

        VBox ticket = new VBox(6, texto("Surtido SUR-0001", "tut-fila-texto"),
                icono("mdi2q-qrcode", 76, "tut-icono-acento"), texto("Centro · 3 productos", "tut-nota"));
        ticket.setAlignment(Pos.CENTER);
        ticket.getStyleClass().add("tut-ticket");
        ticket.setPrefWidth(160);
        ubicar(ticket, 196, 22);

        StackPane telefono = ficha("mdi2c-cellphone", 80, "tut-suave");
        ubicar(telefono, 446, 40);
        Rectangle laser = new Rectangle(70, 3);
        laser.getStyleClass().add("tut-laser");
        laser.setX(201 + 45);
        laser.setY(64);
        HBox listo = new HBox(6, icono("mdi2c-check-circle-outline", 18, "tut-icono-exito"), texto("3 productos", "tut-exito"));
        listo.setAlignment(Pos.CENTER);
        listo.setPrefWidth(140);
        ubicar(listo, 416, 132);
        Label etiquetaChofer = texto("Teléfono del chofer", "tut-nota");
        ubicarCentro(etiquetaChofer, 486, 164, 160);
        p.getChildren().addAll(linea(112, 104, 196, 104), linea(356, 80, 446, 80), almacen, etiquetaAlmacen,
                ticket, telefono, laser, listo, etiquetaChofer);

        Timeline t = new Timeline();
        aparecer(t, ticket, 0.3, -24, 0);
        t.getKeyFrames().addAll(
                new KeyFrame(Duration.ZERO, new KeyValue(laser.opacityProperty(), 0), new KeyValue(laser.translateYProperty(), 0)),
                new KeyFrame(Duration.seconds(1.2), new KeyValue(laser.opacityProperty(), 0), new KeyValue(laser.translateYProperty(), 0)),
                new KeyFrame(Duration.seconds(1.3), new KeyValue(laser.opacityProperty(), 1)),
                new KeyFrame(Duration.seconds(2.4), new KeyValue(laser.translateYProperty(), 76, Interpolator.EASE_BOTH),
                        new KeyValue(laser.opacityProperty(), 1)),
                new KeyFrame(Duration.seconds(2.5), new KeyValue(laser.opacityProperty(), 0)));
        aparecer(t, listo, 2.6, 0, 10);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(5)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Recepción con escáner: se compara con lo enviado y lo dañado se avisa a la central. */
    public static Escena recepcionEscaner() {
        Pane p = lienzo();
        StackPane lector = ficha("mdi2b-barcode-scan", 84, "tut-acento");
        ubicar(lector, 30, 56);
        p.getChildren().add(lector);

        String[][] filas = {{"Leche 1 L", "12"}, {"Crema 1 L", "10"}, {"Queso Oaxaca", "4"}};
        int[] llegaron = {12, 10, 3};
        VBox panel = panel(330);
        HBox encabezado = new HBox(texto("Producto", "tut-nota"), espacio(), texto("Llegó / Enviado", "tut-nota"));
        panel.getChildren().add(encabezado);
        List<Label> cuentas = new ArrayList<>();
        List<Node> marcas = new ArrayList<>();
        for (int i = 0; i < filas.length; i++) {
            Label cuenta = texto(llegaron[i] + " / " + filas[i][1], "tut-fila-valor");
            boolean danado = llegaron[i] < Integer.parseInt(filas[i][1]);
            FontIcon marca = icono(danado ? "mdi2a-alert-octagon-outline" : "mdi2c-check-circle-outline", 18,
                    danado ? "tut-icono-peligro" : "tut-icono-exito");
            HBox f = new HBox(8, texto(filas[i][0], "tut-fila-texto"), espacio(), cuenta, marca);
            f.setAlignment(Pos.CENTER_LEFT);
            panel.getChildren().add(f);
            cuentas.add(cuenta);
            marcas.add(marca);
        }
        HBox aviso = new HBox(6, icono("mdi2b-bell-ring-outline", 16, "tut-icono-aviso"),
                texto("1 llegó dañado · se avisa al administrador", "tut-nota"));
        aviso.setAlignment(Pos.CENTER_LEFT);
        aviso.getStyleClass().add("tut-pie-panel");
        panel.getChildren().add(aviso);
        ubicar(panel, 190, 18);
        p.getChildren().add(panel);

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> {
            for (int i = 0; i < cuentas.size(); i++) {
                cuentas.get(i).setText("0 / " + filas[i][1]);
            }
        }));
        for (int i = 0; i < filas.length; i++) {
            int fila = i;
            double s = 0.5 + i * 1.2;
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(s),
                    e -> cuentas.get(fila).setText(llegaron[fila] / 2 + " / " + filas[fila][1])));
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(s + 0.5),
                    e -> cuentas.get(fila).setText(llegaron[fila] + " / " + filas[fila][1])));
            aparecer(t, marcas.get(i), s + 0.6, 0, 0);
        }
        aparecer(t, aviso, 4.2, 0, 8);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(6.5)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /**
     * Precio de caja automático: se escanean leches sueltas una por una; al llegar a 12 se juntan en
     * una caja y el total baja al precio de caja.
     */
    public static Escena precioCaja() {
        Pane p = lienzo();
        // 12 botellas en 3 filas de 4, dentro de un marco que al final se vuelve «caja».
        Region marco = new Region();
        marco.getStyleClass().add("tut-caja-marco");
        marco.setPrefSize(196, 150);
        ubicar(marco, 24, 30);
        p.getChildren().add(marco);
        List<Node> botellas = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            FontIcon b = icono("mdi2b-bottle-tonic-outline", 30, "tut-icono-acento");
            StackPane celda = new StackPane(b);
            celda.setPrefSize(40, 40);
            ubicar(celda, 36 + (i % 4) * 44, 42 + (i / 4) * 44);
            botellas.add(celda);
            p.getChildren().add(celda);
        }
        Label etiquetaCaja = texto("= 1 Caja 12", "tut-leyenda");
        ubicarCentro(etiquetaCaja, 122, 184, 196);
        p.getChildren().add(etiquetaCaja);

        VBox panel = panel(290);
        Label piezas = texto("12 pzas", "tut-fila-valor");
        HBox renglon = new HBox(8, texto("Leche 1 L", "tut-fila-texto"), espacio(), piezas);
        renglon.setAlignment(Pos.CENTER_LEFT);
        Label porPieza = texto("12 × $28.00 = $336.00", "tut-nota");
        HBox chip = new HBox(6, icono("mdi2t-tag-outline", 15, "tut-icono-exito"), texto("Precio de caja", "tut-exito"));
        chip.setAlignment(Pos.CENTER_LEFT);
        Label total = texto("Total  $320.00", "tut-total");
        HBox pie = new HBox(espacio(), total);
        pie.getStyleClass().add("tut-pie-panel");
        Label ahorro = texto("Se ahorra $16.00 sin cambiar de código", "tut-nota");
        panel.getChildren().addAll(renglon, porPieza, chip, pie, ahorro);
        ubicar(panel, 252, 26);
        p.getChildren().add(panel);

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> {
            piezas.setText("0 pzas");
            total.setText("Total  $0.00");
        }));
        for (int i = 0; i < 12; i++) {
            int n = i + 1;
            double s = 0.3 + i * 0.28;
            aparecer(t, botellas.get(i), s, 0, -10);
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(s + 0.1), e -> {
                piezas.setText(n + (n == 1 ? " pza" : " pzas"));
                total.setText("Total  $" + (n * 28) + ".00");
            }));
        }
        double junta = 0.3 + 12 * 0.28 + 0.4;
        aparecer(t, marco, junta, 0, 0);
        aparecer(t, etiquetaCaja, junta + 0.2, 0, 8);
        aparecer(t, porPieza, junta + 0.3, 0, 0);
        aparecer(t, chip, junta + 0.6, 0, 6);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(junta + 0.7), e -> total.setText("Total  $320.00")));
        aparecer(t, ahorro, junta + 1.0, 0, 6);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(junta + 3.6)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /**
     * Verificar la carga: la orden de la sucursal llega llena y se escanea lo que sube al camión;
     * cada renglón pasa de «faltan» a «completo» y lo que no cuadra se ve antes de surtir.
     */
    public static Escena verificarCarga() {
        Pane p = lienzo();
        StackPane lector = ficha("mdi2b-barcode-scan", 72, "tut-acento");
        ubicar(lector, 30, 34);
        StackPane camion = ficha("mdi2t-truck-check-outline", 60, "tut-suave");
        ubicar(camion, 36, 124);
        p.getChildren().addAll(lector, camion);

        String[] nombres = {"Leche 1 L", "Crema 1 L", "Queso Oaxaca"};
        int[] pedido = {12, 6, 4};
        int[] cargado = {12, 6, 3};
        VBox panel = panel(360);
        panel.getChildren().add(new HBox(texto("Pedido de Sucursal Centro", "tut-nota"), espacio(),
                texto("Cargado", "tut-nota")));
        List<Label> estados = new ArrayList<>();
        List<FontIcon> marcas = new ArrayList<>();
        for (int i = 0; i < nombres.length; i++) {
            boolean completo = cargado[i] == pedido[i];
            Label estado = texto(completo ? "✓ Completo" : "Faltan " + (pedido[i] - cargado[i]),
                    completo ? "tut-exito" : "tut-peligro");
            FontIcon marca = icono(completo ? "mdi2c-check-circle-outline" : "mdi2a-alert-circle-outline", 17,
                    completo ? "tut-icono-exito" : "tut-icono-peligro");
            HBox f = new HBox(8, texto(nombres[i], "tut-fila-texto"), espacio(), estado, marca);
            f.setAlignment(Pos.CENTER_LEFT);
            panel.getChildren().add(f);
            estados.add(estado);
            marcas.add(marca);
        }
        HBox aviso = new HBox(6, icono("mdi2c-clipboard-check-outline", 16, "tut-icono-aviso"),
                texto("2 de 3 completos · revisa antes de surtir", "tut-nota"));
        aviso.setAlignment(Pos.CENTER_LEFT);
        aviso.getStyleClass().add("tut-pie-panel");
        panel.getChildren().add(aviso);
        ubicar(panel, 168, 22);
        p.getChildren().add(panel);

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> {
            for (int i = 0; i < estados.size(); i++) {
                estados.get(i).setText("Faltan " + pedido[i]);
                reemplazarClase(estados.get(i), "tut-exito", "tut-peligro");
            }
        }));
        for (int i = 0; i < nombres.length; i++) {
            int fila = i;
            double s = 0.6 + i * 1.3;
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(s),
                    e -> estados.get(fila).setText("Faltan " + (pedido[fila] - cargado[fila] / 2))));
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(s + 0.6), e -> {
                boolean completo = cargado[fila] == pedido[fila];
                estados.get(fila).setText(completo ? "✓ Completo" : "Faltan " + (pedido[fila] - cargado[fila]));
                if (completo) {
                    reemplazarClase(estados.get(fila), "tut-peligro", "tut-exito");
                }
            }));
            aparecer(t, marcas.get(i), s + 0.6, 0, 0);
        }
        aparecer(t, aviso, 4.8, 0, 8);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(7.2)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /**
     * Estado de las cajas: cada computadora avisa a la nube, cada una recibe su estado y la que hay
     * que revisar sube al principio de la lista.
     */
    public static Escena estadoCajas() {
        Pane p = lienzo();
        StackPane nube = ficha("mdi2c-cloud-outline", 84, "tut-acento");
        ubicar(nube, 30, 50);
        Label etiquetaNube = texto("La nube", "tut-nota");
        ubicarCentro(etiquetaNube, 72, 140, 120);
        p.getChildren().addAll(nube, etiquetaNube);

        // {nombre, estado, ícono, clase del ícono}; en el orden final (lo que hay que revisar primero).
        String[][] cajas = {
                {"Mercado · Caja 1", "Desconectada", "mdi2a-alert-octagon-outline", "tut-icono-peligro"},
                {"Norte · Caja 1", "Sin actualizar", "mdi2a-alert-outline", "tut-icono-aviso"},
                {"Centro · Caja 1", "En línea", "mdi2c-check-circle-outline", "tut-icono-exito"},
                {"Centro · Caja 2", "En línea", "mdi2c-check-circle-outline", "tut-icono-exito"}};
        // Lugar de cada caja antes de ordenar (así llegan los avisos).
        int[] lugarInicial = {2, 3, 0, 1};
        double alto = 27;
        double ancho = 330;
        VBox panel = panel(ancho);
        panel.setSpacing(4);
        panel.getChildren().add(new HBox(texto("Caja", "tut-nota"), espacio(), texto("Conexión", "tut-nota")));
        Pane lista = new Pane();
        lista.setPrefSize(ancho - 32, alto * cajas.length);
        lista.setMinSize(ancho - 32, alto * cajas.length);
        panel.getChildren().add(lista);
        ubicar(panel, 190, 10);
        p.getChildren().add(panel);

        Timeline t = new Timeline();
        double avisos = 0.4;
        for (int i = 0; i < cajas.length; i++) {
            Label estado = texto(cajas[i][1], "tut-fila-valor");
            FontIcon marca = icono(cajas[i][2], 18, cajas[i][3]);
            HBox fila = new HBox(8, icono("mdi2m-monitor", 16, "tut-icono-suave"), texto(cajas[i][0], "tut-fila-texto"),
                    espacio(), estado, marca);
            fila.setAlignment(Pos.CENTER_LEFT);
            fila.setPrefWidth(ancho - 32);
            fila.relocate(0, i * alto);
            lista.getChildren().add(fila);
            double desde = (lugarInicial[i] - i) * alto;
            double s = avisos + lugarInicial[i] * 0.55;
            aparecer(t, estado, s, 0, 0);
            aparecer(t, marca, s, 0, 0);
            t.getKeyFrames().addAll(
                    new KeyFrame(Duration.ZERO, new KeyValue(fila.translateYProperty(), desde)),
                    new KeyFrame(Duration.seconds(3.2), new KeyValue(fila.translateYProperty(), desde)),
                    new KeyFrame(Duration.seconds(3.9), new KeyValue(fila.translateYProperty(), 0, Interpolator.EASE_BOTH)));
            // La nube "recibe" el aviso de las cajas que sí se conectan.
            if (i != 0) {
                t.getKeyFrames().addAll(
                        new KeyFrame(Duration.seconds(s - 0.15), new KeyValue(nube.scaleXProperty(), 1),
                                new KeyValue(nube.scaleYProperty(), 1)),
                        new KeyFrame(Duration.seconds(s), new KeyValue(nube.scaleXProperty(), 1.1),
                                new KeyValue(nube.scaleYProperty(), 1.1)),
                        new KeyFrame(Duration.seconds(s + 0.2), new KeyValue(nube.scaleXProperty(), 1),
                                new KeyValue(nube.scaleYProperty(), 1)));
            }
        }
        HBox pie = new HBox(6, icono("mdi2s-sort-variant", 16, "tut-icono-acento"),
                texto("Lo que hay que revisar sale primero", "tut-nota"));
        pie.setAlignment(Pos.CENTER_LEFT);
        pie.getStyleClass().add("tut-pie-panel");
        panel.getChildren().add(pie);
        aparecer(t, pie, 4.0, 0, 8);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(6.5)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Asignar productos: qué vende la sucursal, con cuánto debe tener de cada uno. */
    public static Escena asignar() {
        Pane p = lienzo();
        StackPane tienda = ficha("mdi2s-storefront-outline", 84, "tut-acento");
        ubicar(tienda, 40, 44);
        Label etiquetaTienda = texto("Sucursal Centro", "tut-nota");
        ubicarCentro(etiquetaTienda, 82, 136, 140);
        p.getChildren().addAll(tienda, etiquetaTienda);

        String[][] productos = {{"Queso Oaxaca", "5 kg", "20 kg"}, {"Crema 1 L", "6", "24"}, {"Leche 1 L", "12", "48"}};
        VBox panel = panel(350);
        panel.getChildren().add(renglonAsignar(null, texto("Producto", "tut-nota"), texto("Mínimo", "tut-nota"),
                texto("Máximo", "tut-nota")));
        List<Node> marcas = new ArrayList<>();
        List<Label> numeros = new ArrayList<>();
        for (String[] prod : productos) {
            FontIcon marca = icono("mdi2c-checkbox-marked-outline", 18, "tut-icono-acento");
            Label minimo = texto(prod[1], "tut-fila-valor");
            Label maximo = texto(prod[2], "tut-fila-valor");
            panel.getChildren().add(renglonAsignar(marca, texto(prod[0], "tut-fila-texto"), minimo, maximo));
            marcas.add(marca);
            numeros.add(minimo);
            numeros.add(maximo);
        }
        HBox pie = new HBox(6, icono("mdi2c-clipboard-list-outline", 16, "tut-icono-acento"),
                texto("Al llegar al mínimo, se pide solo", "tut-nota"));
        pie.setAlignment(Pos.CENTER_LEFT);
        pie.getStyleClass().add("tut-pie-panel");
        panel.getChildren().add(pie);
        ubicar(panel, 180, 20);
        p.getChildren().add(panel);

        Timeline t = new Timeline();
        for (int i = 0; i < marcas.size(); i++) {
            double s = 0.4 + i * 0.9;
            aparecer(t, marcas.get(i), s, 0, 0);
            aparecer(t, numeros.get(2 * i), s + 0.25, 0, 6);
            aparecer(t, numeros.get(2 * i + 1), s + 0.45, 0, 6);
        }
        aparecer(t, pie, 3.4, 0, 8);
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(5.8)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Un renglón de {@link #asignar()}: casilla, producto, mínimo y máximo, alineados en columnas. */
    private static HBox renglonAsignar(Node marca, Label nombre, Label minimo, Label maximo) {
        StackPane casilla = new StackPane();
        casilla.setMinWidth(20);
        casilla.setPrefWidth(20);
        if (marca != null) {
            casilla.getChildren().add(marca);
        }
        for (Label numero : List.of(minimo, maximo)) {
            numero.setMinWidth(66);
            numero.setPrefWidth(66);
            numero.setAlignment(Pos.CENTER_RIGHT);
        }
        HBox renglon = new HBox(8, casilla, nombre, espacio(), minimo, maximo);
        renglon.setAlignment(Pos.CENTER_LEFT);
        return renglon;
    }

    /** Lotes: lo que entró primero es lo primero que sale (PEPS). */
    public static Escena peps() {
        Pane p = lienzo();
        String[] fechas = {"2 oct", "5 oct", "9 oct", "12 oct", "15 oct"};
        double paso = 92;
        double x0 = 76;
        List<Node> lotes = new ArrayList<>();
        for (int i = 0; i < fechas.length; i++) {
            VBox lote = new VBox(4, icono("mdi2p-package-variant-closed", 34, "tut-icono-acento"), texto(fechas[i], "tut-nota"));
            lote.setAlignment(Pos.CENTER);
            lote.getStyleClass().add("tut-lote");
            lote.setPrefSize(78, 82);
            ubicar(lote, x0 + i * paso, 54);
            lotes.add(lote);
            p.getChildren().add(lote);
        }
        Node nuevo = lotes.getLast();
        nuevo.setOpacity(0);
        HBox sale = new HBox(6, icono("mdi2a-arrow-left", 18, "tut-icono-acento"), texto("Sale primero", "tut-leyenda-chica"));
        sale.setAlignment(Pos.CENTER_LEFT);
        ubicar(sale, 64, 152);
        Label entra = texto("Entra al final", "tut-leyenda-chica");
        ubicar(entra, 400, 152);
        p.getChildren().addAll(sale, entra);

        Node primero = lotes.getFirst();
        Timeline t = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(primero.translateXProperty(), 0), new KeyValue(primero.opacityProperty(), 1),
                        new KeyValue(nuevo.opacityProperty(), 0)),
                new KeyFrame(Duration.seconds(1.0), new KeyValue(primero.translateXProperty(), 0), new KeyValue(primero.opacityProperty(), 1)),
                new KeyFrame(Duration.seconds(1.6), new KeyValue(primero.translateXProperty(), -70, Interpolator.EASE_IN),
                        new KeyValue(primero.opacityProperty(), 0)));
        for (int i = 1; i < lotes.size(); i++) {
            Node lote = lotes.get(i);
            t.getKeyFrames().addAll(
                    new KeyFrame(Duration.ZERO, new KeyValue(lote.translateXProperty(), 0)),
                    new KeyFrame(Duration.seconds(1.7), new KeyValue(lote.translateXProperty(), 0)),
                    new KeyFrame(Duration.seconds(2.3), new KeyValue(lote.translateXProperty(), -paso, Interpolator.EASE_BOTH)));
        }
        t.getKeyFrames().addAll(
                new KeyFrame(Duration.seconds(2.2), new KeyValue(nuevo.opacityProperty(), 0)),
                new KeyFrame(Duration.seconds(2.6), new KeyValue(nuevo.opacityProperty(), 1)),
                new KeyFrame(Duration.seconds(4.0)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Barras de ventas que crecen hacia la meta. */
    public static Escena indicadores() {
        Pane p = lienzo();
        double base = 178;
        double[] altos = {62, 88, 74, 112, 96, 132, 120};
        String[] dias = {"L", "M", "M", "J", "V", "S", "D"};
        Line meta = new Line(70, base - 110, 490, base - 110);
        meta.getStyleClass().add("tut-meta");
        Label textoMeta = texto("Meta", "tut-leyenda-chica");
        ubicar(textoMeta, 496, base - 120);
        p.getChildren().addAll(meta, textoMeta);

        Timeline t = new Timeline();
        for (int i = 0; i < altos.length; i++) {
            Rectangle barra = new Rectangle(38, altos[i]);
            barra.setArcWidth(8);
            barra.setArcHeight(8);
            barra.getStyleClass().add(altos[i] >= 110 ? "tut-barra-meta" : "tut-barra");
            barra.setX(84 + i * 58);
            barra.yProperty().bind(Bindings.subtract(base, barra.heightProperty()));
            Label dia = texto(dias[i], "tut-leyenda-chica");
            dia.setPrefWidth(38);
            dia.setAlignment(Pos.CENTER);
            ubicar(dia, 84 + i * 58, base + 6);
            p.getChildren().addAll(barra, dia);
            double s = 0.1 + i * 0.18;
            t.getKeyFrames().addAll(
                    new KeyFrame(Duration.ZERO, new KeyValue(barra.heightProperty(), 0)),
                    new KeyFrame(Duration.seconds(s), new KeyValue(barra.heightProperty(), 0)),
                    new KeyFrame(Duration.seconds(s + 0.7), new KeyValue(barra.heightProperty(), altos[i], Interpolator.EASE_OUT)));
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(4.2)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** El camión recorre su ruta; antes de salir se revisa el vehículo. */
    public static Escena ruta() {
        Pane p = lienzo();
        Path camino = new Path(new MoveTo(250, 172), new CubicCurveTo(320, 40, 390, 200, 520, 60));
        camino.getStyleClass().add("tut-camino");
        p.getChildren().add(camino);
        // Puntos de la curva en t = 0, 0.4, 0.7 y 1.
        double[][] paradas = {{250, 172}, {338, 116}, {418, 121}, {520, 60}};
        for (double[] parada : paradas) {
            Circle c = new Circle(parada[0], parada[1], 7);
            c.getStyleClass().add("tut-parada");
            p.getChildren().add(c);
        }

        VBox chequeo = panel(170);
        String[] puntos = {"Llantas", "Frenos", "Luces", "Refrigeración"};
        List<Node> filas = new ArrayList<>();
        for (String punto : puntos) {
            HBox f = new HBox(8, icono("mdi2c-check-circle", 18, "tut-icono-exito"), texto(punto, "tut-fila-texto"));
            f.setAlignment(Pos.CENTER_LEFT);
            filas.add(f);
            chequeo.getChildren().add(f);
        }
        ubicar(chequeo, 18, 22);
        StackPane camion = ficha("mdi2t-truck-outline", 44, "tut-camion");
        ubicar(camion, 250 - 22, 172 - 22);
        p.getChildren().addAll(chequeo, camion);

        Timeline revisar = new Timeline();
        for (int i = 0; i < filas.size(); i++) {
            aparecer(revisar, filas.get(i), 0.2 + i * 0.45, 10, 0);
        }
        revisar.getKeyFrames().add(new KeyFrame(Duration.seconds(2.2)));

        PathTransition recorrido = new PathTransition(Duration.seconds(3.6), camino, camion);
        recorrido.setInterpolator(Interpolator.EASE_BOTH);
        recorrido.setDelay(Duration.seconds(2.2));

        Timeline pausa = new Timeline(new KeyFrame(Duration.seconds(6.6)));
        ParallelTransition todo = new ParallelTransition(revisar, recorrido, pausa);
        todo.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, todo);
    }

    /** El menú lateral del administrador, grupo por grupo. */
    public static Escena menu() {
        return menu(new String[][]{
                {"mdi2h-home-outline", "Inicio", "Lo pendiente de hoy y tus botones de siempre"},
                {"mdi2w-warehouse", "Almacén", "Compras, inventario, surtir y rutas"},
                {"mdi2p-package-variant-closed", "Productos", "Catálogo, y precios y existencias de cada sucursal"},
                {"mdi2c-cash-multiple", "Ventas y dinero", "Las ventas y los cortes de todas las cajas"},
                {"mdi2d-dots-horizontal", "Más opciones", "Ganancias, gastos, indicadores, sucursales, usuarios…"}});
    }

    /** El menú lateral del supervisor: lo de su sucursal. */
    public static Escena menuSupervisor() {
        return menu(new String[][]{
                {"mdi2c-cash-register", "Caja", "Vender y cobrar, igual que un cajero"},
                {"mdi2c-calculator-variant-outline", "Cortes de caja", "Los cortes de los turnos de tu sucursal"},
                {"mdi2t-truck-check-outline", "Recepción", "Confirmar lo que llega del almacén"},
                {"mdi2k-keyboard-return", "Devoluciones", "Lo que regresan tus clientes"}});
    }

    private static Escena menu(String[][] grupos) {
        Pane p = lienzo();
        VBox lateral = new VBox();
        lateral.getStyleClass().add("tut-menu");
        lateral.setPrefWidth(200);
        List<HBox> opciones = new ArrayList<>();
        for (String[] g : grupos) {
            HBox o = new HBox(10, icono(g[0], 18, "tut-icono-menu"), texto(g[1], "tut-menu-texto"));
            o.setAlignment(Pos.CENTER_LEFT);
            o.getStyleClass().add("tut-menu-opcion");
            opciones.add(o);
            lateral.getChildren().add(o);
        }
        // Cada opción mide unos 30 px: así queda centrado con cinco grupos o con seis.
        ubicar(lateral, 30, (ALTO - 16 - 30 * grupos.length) / 2);
        Label detalle = texto("", "tut-leyenda");
        detalle.setWrapText(true);
        detalle.setPrefWidth(280);
        ubicar(detalle, 252, 82);
        p.getChildren().addAll(lateral, detalle);
        marcarSolo(opciones, 0);
        detalle.setText(grupos[0][2]);

        Timeline t = new Timeline();
        for (int i = 0; i < grupos.length; i++) {
            int indice = i;
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(i * 1.6), e -> {
                marcarSolo(opciones, indice);
                detalle.setText(grupos[indice][2]);
            }));
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(grupos.length * 1.6)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** La campana junta los primeros pasos y lo que necesita atención. */
    public static Escena avisos() {
        Pane p = lienzo();
        StackPane campana = ficha("mdi2b-bell-outline", 96, "tut-acento");
        ubicar(campana, 56, 54);
        Label contador = texto("3", "tut-contador-aviso");
        ubicar(contador, 128, 50);
        p.getChildren().addAll(campana, contador);

        String[][] avisos = {
                {"mdi2f-flag-checkered", "Primeros pasos: qué sigue"},
                {"mdi2c-clipboard-list-outline", "Pedidos por surtir"},
                {"mdi2t-truck-alert-outline", "Surtido recibido con diferencia"}};
        VBox lista = new VBox(10);
        List<Node> filas = new ArrayList<>();
        for (String[] a : avisos) {
            HBox f = new HBox(10, icono(a[0], 18, "tut-icono-aviso"), texto(a[1], "tut-fila-texto"));
            f.setAlignment(Pos.CENTER_LEFT);
            f.getStyleClass().add("tut-chip");
            f.setPrefWidth(300);
            filas.add(f);
            lista.getChildren().add(f);
        }
        ubicar(lista, 210, 42);
        p.getChildren().add(lista);

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> contador.setText("0")));
        t.getKeyFrames().addAll(
                new KeyFrame(Duration.ZERO, new KeyValue(campana.rotateProperty(), 0)),
                new KeyFrame(Duration.seconds(0.15), new KeyValue(campana.rotateProperty(), 14)),
                new KeyFrame(Duration.seconds(0.3), new KeyValue(campana.rotateProperty(), -14)),
                new KeyFrame(Duration.seconds(0.45), new KeyValue(campana.rotateProperty(), 8)),
                new KeyFrame(Duration.seconds(0.6), new KeyValue(campana.rotateProperty(), 0)));
        for (int i = 0; i < filas.size(); i++) {
            double s = 0.7 + i * 0.7;
            aparecer(t, filas.get(i), s, 18, 0);
            String valor = String.valueOf(i + 1);
            t.getKeyFrames().add(new KeyFrame(Duration.seconds(s), e -> contador.setText(valor)));
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(4.4)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** Dónde volver a ver el tutorial: en el menú de la cuenta, arriba a la derecha. */
    public static Escena volverAVer() {
        Pane p = lienzo();
        HBox cuenta = new HBox(8, texto("AB", "tut-avatar"), texto("Tu cuenta", "tut-fila-texto"),
                icono("mdi2c-chevron-down", 16, "tut-icono"));
        cuenta.setAlignment(Pos.CENTER_LEFT);
        cuenta.getStyleClass().add("tut-chip");
        ubicar(cuenta, 310, 8);

        VBox menu = panel(230);
        menu.setSpacing(2);
        String[][] opciones = {{"mdi2w-weather-night", "Tema oscuro"}, {"mdi2m-motion-outline", "Animaciones"},
                {"mdi2s-school-outline", "Ver tutorial"}, {"mdi2l-logout", "Cerrar sesión"}};
        List<HBox> filas = new ArrayList<>();
        for (String[] o : opciones) {
            HBox f = new HBox(10, icono(o[0], 16, "tut-icono"), texto(o[1], "tut-fila-texto"));
            f.setAlignment(Pos.CENTER_LEFT);
            f.getStyleClass().add("tut-menu-opcion-claro");
            filas.add(f);
            menu.getChildren().add(f);
        }
        ubicar(menu, 310, 50);
        filas.get(2).pseudoClassStateChanged(ACTIVA, true);
        FontIcon cursor = icono("mdi2c-cursor-default", 28, "tut-cursor");
        StackPane puntero = new StackPane(cursor);
        ubicar(puntero, 470, 136);
        p.getChildren().addAll(cuenta, menu, puntero);

        Timeline t = new Timeline(new KeyFrame(Duration.ZERO, e -> filas.get(2).pseudoClassStateChanged(ACTIVA, false)));
        aparecer(t, menu, 0.9, 0, -8);
        t.getKeyFrames().addAll(
                new KeyFrame(Duration.ZERO, new KeyValue(puntero.translateXProperty(), -260), new KeyValue(puntero.translateYProperty(), 40)),
                new KeyFrame(Duration.seconds(0.2), new KeyValue(puntero.translateXProperty(), -260), new KeyValue(puntero.translateYProperty(), 40)),
                new KeyFrame(Duration.seconds(0.8), new KeyValue(puntero.translateXProperty(), -20, Interpolator.EASE_BOTH),
                        new KeyValue(puntero.translateYProperty(), -98, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.seconds(1.4), new KeyValue(puntero.translateXProperty(), -20),
                        new KeyValue(puntero.translateYProperty(), -98)),
                new KeyFrame(Duration.seconds(2.2), new KeyValue(puntero.translateXProperty(), 0, Interpolator.EASE_BOTH),
                        new KeyValue(puntero.translateYProperty(), 0, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.seconds(2.3), e -> filas.get(2).pseudoClassStateChanged(ACTIVA, true)),
                new KeyFrame(Duration.seconds(4.4)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    /** El trabajo de una pantalla, etapa por etapa: se van encendiendo en orden, unidas por su línea. */
    public static Escena etapas(List<GuiasPantallas.Etapa> etapas) {
        Pane p = lienzo();
        int n = etapas.size();
        double paso = (ANCHO - 24) / n;
        double lado = n > 4 ? 62 : 74;
        double centroY = 82;
        Timeline t = new Timeline();
        double cada = 0.9;
        for (int i = 0; i < n; i++) {
            double cx = 12 + paso * (i + 0.5);
            if (i > 0) {
                Line l = linea(cx - paso + lado / 2 + 4, centroY, cx - lado / 2 - 4, centroY);
                aparecer(t, l, 0.2 + i * cada - 0.3, 0, 0);
                p.getChildren().add(l);
            }
            StackPane ficha = ficha(etapas.get(i).icono(), lado, i == n - 1 ? "tut-camion" : "tut-acento");
            ubicar(ficha, cx - lado / 2, centroY - lado / 2);
            Label numero = texto(String.valueOf(i + 1), "guia-etapa-numero");
            ubicar(numero, cx + lado / 2 - 18, centroY - lado / 2 - 4);
            Label nombre = texto(etapas.get(i).texto(), "guia-etapa-texto");
            nombre.setWrapText(true);
            nombre.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
            nombre.setAlignment(Pos.TOP_CENTER);
            nombre.setPrefSize(paso - 10, 72);
            ubicar(nombre, cx - (paso - 10) / 2, centroY + lado / 2 + 12);
            aparecer(t, ficha, 0.2 + i * cada, 0, 14);
            aparecer(t, numero, 0.35 + i * cada, 0, 0);
            aparecer(t, nombre, 0.35 + i * cada, 0, 8);
            p.getChildren().addAll(ficha, nombre, numero);
        }
        t.getKeyFrames().add(new KeyFrame(Duration.seconds(0.2 + n * cada + 4)));
        t.setCycleCount(Animation.INDEFINITE);
        return new Escena(p, t);
    }

    // ------------------------------------------------------------------ piezas

    static Pane lienzo() {
        Pane p = new Pane();
        p.getStyleClass().add("tut-lienzo");
        p.setPrefSize(ANCHO, ALTO);
        p.setMinSize(ANCHO, ALTO);
        p.setMaxSize(ANCHO, ALTO);
        Rectangle recorte = new Rectangle(ANCHO, ALTO);
        recorte.setArcWidth(20);
        recorte.setArcHeight(20);
        p.setClip(recorte);
        return p;
    }

    /** Círculo con un ícono al centro. */
    static StackPane ficha(String icono, double tamano, String clase) {
        Circle fondo = new Circle(tamano / 2);
        fondo.getStyleClass().addAll("tut-circulo", clase);
        StackPane s = new StackPane(fondo, icono(icono, (int) Math.round(tamano * 0.48), "tut-icono-" + clase.substring(4)));
        s.setPrefSize(tamano, tamano);
        s.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        s.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        return s;
    }

    static FontIcon icono(String literal, int tamano, String clase) {
        FontIcon i = new FontIcon(literal);
        i.setIconSize(tamano);
        // En línea: la hoja de estilos general fija el tamaño de todos los íconos y le ganaría a setIconSize.
        // Se agrega al estilo que ya trae (ahí Ikonli guarda la fuente de los íconos).
        i.setStyle(i.getStyle() + ";-fx-icon-size: " + tamano + "px;");
        i.getStyleClass().add(clase);
        return i;
    }

    static Label texto(String texto, String clase) {
        Label l = new Label(texto);
        l.getStyleClass().add(clase);
        return l;
    }

    private static VBox panel(double ancho) {
        VBox v = new VBox(8);
        v.getStyleClass().add("tut-panel");
        v.setPrefWidth(ancho);
        return v;
    }

    private static HBox fila(String nombre, String valor) {
        HBox f = new HBox(texto(nombre, "tut-fila-texto"), espacio(), texto(valor, "tut-fila-valor"));
        f.setAlignment(Pos.CENTER_LEFT);
        return f;
    }

    private static Region espacio() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private static Line linea(double x1, double y1, double x2, double y2) {
        Line l = new Line(x1, y1, x2, y2);
        l.getStyleClass().add("tut-enlace");
        return l;
    }

    private static void ubicar(Node n, double x, double y) {
        n.relocate(x, y);
    }

    private static void ubicarCentro(Label l, double centroX, double y, double ancho) {
        l.setPrefWidth(ancho);
        l.setAlignment(Pos.CENTER);
        l.relocate(centroX - ancho / 2, y);
    }

    private static void marcarSolo(List<? extends Node> nodos, int indice) {
        for (int i = 0; i < nodos.size(); i++) {
            nodos.get(i).pseudoClassStateChanged(ACTIVA, i == indice);
        }
    }

    private static void reemplazarClase(Node n, String quitar, String poner) {
        n.getStyleClass().remove(quitar);
        if (!n.getStyleClass().contains(poner)) {
            n.getStyleClass().add(poner);
        }
    }

    /**
     * En cada vuelta el nodo empieza oculto (y desplazado {@code dx, dy}) y aparece en el segundo
     * {@code s}; fuera de la animación queda visible en su lugar.
     */
    private static void aparecer(Timeline t, Node n, double s, double dx, double dy) {
        t.getKeyFrames().addAll(
                new KeyFrame(Duration.ZERO, new KeyValue(n.opacityProperty(), 0),
                        new KeyValue(n.translateXProperty(), dx), new KeyValue(n.translateYProperty(), dy)),
                new KeyFrame(Duration.seconds(s), new KeyValue(n.opacityProperty(), 0),
                        new KeyValue(n.translateXProperty(), dx), new KeyValue(n.translateYProperty(), dy)),
                new KeyFrame(Duration.seconds(s + 0.35), new KeyValue(n.opacityProperty(), 1),
                        new KeyValue(n.translateXProperty(), 0, Interpolator.EASE_OUT),
                        new KeyValue(n.translateYProperty(), 0, Interpolator.EASE_OUT)));
    }
}
