package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService;
import com.cremerias.puntoventa.util.FotoLigera;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.javafx.FontIcon;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Callable;

/** Fotos de un surtido: agregarlas al recibir y verlas en la sede. */
public final class FotosSurtido {

    private FotosSurtido() {
    }

    static Image imagen(String base64) {
        return new Image(new ByteArrayInputStream(Base64.getDecoder().decode(base64)));
    }

    /** Botones para agregar fotos y sus miniaturas; lo agregado queda en {@code fotos}. */
    public static VBox agregar(Dialogo d, List<String> fotos) {
        HBox miniaturas = new HBox(8);
        miniaturas.setAlignment(Pos.CENTER_LEFT);
        Button elegir = new Button("Agregar foto", new FontIcon("mdi2c-camera-plus-outline"));
        elegir.getStyleClass().add("small");
        Button pegar = new Button("Pegar foto", new FontIcon("mdi2c-content-paste"));
        pegar.getStyleClass().add("small");
        pegar.setTooltip(new javafx.scene.control.Tooltip("Pega la foto que copiaste, por ejemplo de WhatsApp"));
        Runnable[] dibujar = new Runnable[1];
        dibujar[0] = () -> {
            miniaturas.getChildren().clear();
            for (int i = 0; i < fotos.size(); i++) {
                String foto = fotos.get(i);
                ImageView vista = new ImageView(imagen(foto));
                vista.setPreserveRatio(true);
                vista.setFitHeight(64);
                vista.setFitWidth(96);
                Button quitar = new Button(null, new FontIcon("mdi2c-close"));
                quitar.getStyleClass().addAll("flat", "small", "boton-icono");
                quitar.setAccessibleText("Quitar la foto " + (i + 1));
                quitar.setOnAction(e -> {
                    fotos.remove(foto);
                    dibujar[0].run();
                });
                HBox una = new HBox(2, vista, quitar);
                una.setAlignment(Pos.TOP_LEFT);
                miniaturas.getChildren().add(una);
            }
            boolean lleno = fotos.size() >= LlegadaSurtidoService.MAX_FOTOS;
            elegir.setDisable(lleno);
            pegar.setDisable(lleno);
            elegir.setText(lleno ? "Ya son " + LlegadaSurtidoService.MAX_FOTOS + " fotos, el máximo" : "Agregar foto");
        };
        java.util.function.Consumer<Callable<String>> preparar = tarea -> {
            elegir.setDisable(true);
            pegar.setDisable(true);
            // Sin esto, confirmar enseguida guardaba el surtido sin la foto que aún se estaba preparando.
            d.ocupado(true);
            Cargador.ejecutar(tarea::call, foto -> {
                d.ocupado(false);
                if (fotos.size() < LlegadaSurtidoService.MAX_FOTOS) {
                    fotos.add(foto);
                }
                d.limpiarError();
                d.marcarCambios();
                dibujar[0].run();
            }, e -> {
                d.ocupado(false);
                d.mostrarError(Errores.mensaje(e));
                dibujar[0].run();
            });
        };
        elegir.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Elige la foto de lo que llegó");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Fotos", "*.jpg", "*.jpeg", "*.png", "*.JPG", "*.JPEG", "*.PNG"));
            File descargas = new File(System.getProperty("user.home"), "Downloads");
            if (descargas.isDirectory()) {
                fc.setInitialDirectory(descargas);
            }
            File archivo = fc.showOpenDialog(d.getScene().getWindow());
            if (archivo != null) {
                preparar.accept(() -> FotoLigera.desde(archivo.toPath()));
            }
        });
        pegar.setOnAction(e -> {
            Clipboard copiado = Clipboard.getSystemClipboard();
            Image imagen = copiado.getImage();
            if (imagen != null) {
                BufferedImage datos = datos(imagen);
                preparar.accept(() -> FotoLigera.desde(datos));
            } else if (copiado.hasFiles() && !copiado.getFiles().isEmpty()) {
                File archivo = copiado.getFiles().getFirst();
                preparar.accept(() -> FotoLigera.desde(archivo.toPath()));
            } else {
                d.mostrarError("No hay ninguna foto copiada. Cópiala primero y vuelve a pulsar «Pegar foto».");
            }
        });
        HBox botones = new HBox(8, elegir, pegar);
        dibujar[0].run();
        return new VBox(8, botones, miniaturas);
    }

    private static BufferedImage datos(Image imagen) {
        int ancho = (int) imagen.getWidth();
        int alto = (int) imagen.getHeight();
        int[] puntos = new int[ancho * alto];
        imagen.getPixelReader().getPixels(0, 0, ancho, alto, javafx.scene.image.PixelFormat.getIntArgbInstance(), puntos, 0, ancho);
        BufferedImage r = new BufferedImage(ancho, alto, BufferedImage.TYPE_INT_ARGB);
        r.setRGB(0, 0, ancho, alto, puntos, 0, ancho);
        return r;
    }

    /** Botón que las busca en esta computadora y, si no están, en la nube. */
    public static Button botonVer(AppContext ctx, Dialogos dialogos, Usuario quien, String surtidoId, String folio) {
        Button ver = new Button("Ver fotos", new FontIcon("mdi2i-image-multiple-outline"));
        ver.getStyleClass().add("small");
        ver.setOnAction(e -> ver(ctx, dialogos, quien, surtidoId, folio));
        return ver;
    }

    private static void ver(AppContext ctx, Dialogos dialogos, Usuario quien, String surtidoId, String folio) {
        Dialogo d = new Dialogo("Fotos del surtido " + folio, "Las que tomó la tienda al recibirlo.",
                "mdi2i-image-multiple-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(760);
        VBox contenido = new VBox(12, new Label("Buscando fotos…"));
        contenido.setAlignment(Pos.CENTER);
        d.setContenido(contenido);
        d.agregarBoton("Cerrar", null, d::cerrar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(d::cerrar);
        dialogos.mostrar(d);
        Cargador.ejecutar(() -> {
            List<String> aqui = ctx.admin().llegadas().fotos(surtidoId, quien);
            List<Image> imagenes = new ArrayList<>();
            for (String f : aqui.isEmpty() ? ctx.sincronizador().fotosSurtido(surtidoId) : aqui) {
                imagenes.add(imagen(f));
            }
            return imagenes;
        }, imagenes -> {
            contenido.getChildren().clear();
            if (imagenes.isEmpty()) {
                contenido.getChildren().add(new EstadoVacio("mdi2i-image-off-outline", "No hay fotos de este surtido.",
                        "La tienda puede agregarlas al recibir. Si acaba de hacerlo, espera a que suban.").compacto());
            }
            for (Image i : imagenes) {
                ImageView vista = new ImageView(i);
                vista.setPreserveRatio(true);
                vista.setFitWidth(Math.min(680, i.getWidth()));
                contenido.getChildren().add(vista);
            }
        }, e -> contenido.getChildren().setAll(new EstadoVacio("mdi2w-wifi-off", "No se pudieron traer las fotos.",
                "Están en la computadora de la tienda. Revisa tu internet y vuelve a intentarlo.").compacto()));
    }
}
