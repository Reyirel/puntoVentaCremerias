package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.App;
import com.cremerias.puntoventa.sync.PanelNube;
import com.cremerias.puntoventa.sync.ProyectoNube;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoQrPedido;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;

/**
 * La app de los choferes (Android) para descargar, igual que en el panel web: la versión vigente con
 * su código QR para instalarla en el teléfono del camión, y el botón para publicar una versión nueva.
 * Vive en Storage de Supabase, bucket público {@code apps}: {@code choferes/ultima.json} y el APK.
 */
public class DescargaChoferesPagina extends Pagina {

    private static final String BUCKET = "apps";
    private static final String CARPETA = "choferes";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Cargador carga = new Cargador();
    private final VBox tarjeta = new VBox(Diseno.ESPACIO_M);

    public DescargaChoferesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "App del teléfono";
    }

    @Override
    protected Node construir() {
        Button publicar = Ui.principal("Publicar versión nueva", "mdi2c-cloud-upload-outline");
        publicar.setOnAction(e -> publicar());
        Button actualizar = Ui.secundario("Actualizar", "mdi2r-refresh");
        actualizar.setOnAction(e -> cargar());
        VBox pagina = Ui.pagina("App del teléfono",
                "La app del teléfono del camión: escanea el código con el teléfono para instalarla.", actualizar, publicar);
        tarjeta.getStyleClass().add("panel");
        tarjeta.setPadding(new javafx.geometry.Insets(20));
        VBox pasos = Ui.panel("Cómo se instala en el teléfono", null, null,
                paso("1", "Abre la cámara del teléfono del camión y escanea el código. Se descarga la app."),
                paso("2", "Abre el archivo descargado. Si el teléfono lo pide, permite «instalar apps de este origen»."),
                paso("3", "Entra con el correo y la contraseña de la ruta: se ponen en Rutas y camiones › Rutas, con el "
                        + "celular de su renglón."),
                paso("4", "El chofer escribe su usuario y su PIN (salen al darlo de alta en Choferes)."));
        pagina.getChildren().addAll(tarjeta, pasos);
        return Ui.desplazable(pagina);
    }

    private static HBox paso(String numero, String texto) {
        Label n = new Label(numero);
        n.getStyleClass().add("paso-numero");
        Label t = new Label(texto);
        t.setWrapText(true);
        HBox.setHgrow(t, Priority.ALWAYS);
        HBox fila = new HBox(10, n, t);
        fila.setAlignment(Pos.CENTER_LEFT);
        return fila;
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        Optional<ProyectoNube> proyecto = a.ctx().proyectoNube();
        if (proyecto.isEmpty()) {
            tarjeta.getChildren().setAll(Ui.texto("Esta computadora no está conectada a la nube: la app se publica en la nube.",
                    "campo-ayuda"));
            return;
        }
        tarjeta.getChildren().setAll(Ui.texto("Consultando la versión vigente…", "campo-ayuda"));
        carga.cargar(() -> PanelNube.leerPublico(proyecto.get(), BUCKET, CARPETA + "/ultima.json"),
                texto -> pintar(proyecto.get(), texto),
                e -> tarjeta.getChildren().setAll(Ui.texto(ConexionNube.explicar(e), "campo-ayuda")));
    }

    private void pintar(ProyectoNube proyecto, String texto) {
        if (texto == null) {
            Label vacio = new Label("Todavía no se ha publicado ninguna versión de la app.");
            vacio.getStyleClass().add("panel-titulo");
            tarjeta.getChildren().setAll(vacio, Ui.texto("Pulsa «Publicar versión nueva» y elige el archivo .apk de la app "
                    + "de los choferes.", "campo-ayuda"));
            return;
        }
        JsonNode ficha;
        try {
            ficha = JSON.readTree(texto);
        } catch (Exception e) {
            tarjeta.getChildren().setAll(Ui.texto("La ficha de la versión vigente está dañada. Publica la versión otra vez.",
                    "campo-ayuda"));
            return;
        }
        String version = NubeJson.texto(ficha, "version");
        String archivo = NubeJson.texto(ficha, "archivo");
        String notas = NubeJson.texto(ficha, "notas");
        Instant publicada = NubeJson.instante(ficha, "publicada_en");
        long tamano = NubeJson.centavos(ficha, "tamano_bytes");
        String url = PanelNube.urlPublica(proyecto, BUCKET, CARPETA + "/" + archivo);

        ImageView qr = new ImageView(DialogoQrPedido.imagen(url, 220));
        Label titulo = new Label("Versión " + version);
        titulo.getStyleClass().add("panel-titulo");
        Label datos = new Label((publicada == null ? "" : "Publicada el "
                + Formatos.FECHA_HORA_CORTA.format(publicada.atZone(ZoneId.systemDefault())) + " · ")
                + (tamano > 0 ? String.format(Locale.ROOT, "%.1f MB", tamano / 1_000_000.0) : ""));
        datos.getStyleClass().add("campo-ayuda");
        VBox textos = new VBox(8, titulo, datos);
        if (notas != null && !notas.isBlank()) {
            Label n = new Label("Qué trae: " + notas);
            n.setWrapText(true);
            textos.getChildren().add(n);
        }
        TextField enlace = new TextField(url);
        enlace.setEditable(false);
        Button copiar = Ui.secundario("Copiar enlace", "mdi2c-content-copy");
        copiar.setOnAction(e -> {
            ClipboardContent c = new ClipboardContent();
            c.putString(url);
            Clipboard.getSystemClipboard().setContent(c);
            a.avisos().exito("Enlace copiado: mándalo al chofer por WhatsApp.");
        });
        Button descargar = Ui.secundario("Descargar aquí", "mdi2d-download");
        descargar.setOnAction(e -> App.abrirEnlace(url));
        HBox.setHgrow(enlace, Priority.ALWAYS);
        textos.getChildren().addAll(new HBox(8, enlace, copiar, descargar),
                Ui.texto("Escanea el código con la cámara del teléfono del camión para descargar la app.", "campo-ayuda"));
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox fila = new HBox(24, qr, textos);
        fila.setAlignment(Pos.CENTER_LEFT);
        tarjeta.getChildren().setAll(fila);
    }

    /** Sube el APK y lo deja como la versión vigente (solo administrador). */
    private void publicar() {
        Dialogo d = new Dialogo("Publicar versión nueva", "App de los choferes (Android)", "mdi2c-cloud-upload-outline",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        File[] elegido = {null};
        Label archivo = new Label("Ningún archivo elegido");
        archivo.getStyleClass().add("campo-ayuda");
        Button elegir = Ui.secundario("Elegir el .apk", "mdi2f-file-upload-outline");
        elegir.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Archivo de la app de los choferes");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("App de Android (*.apk)", "*.apk"));
            File f = fc.showOpenDialog(elegir.getScene().getWindow());
            if (f != null) {
                elegido[0] = f;
                archivo.setText(f.getName() + String.format(Locale.ROOT, " · %.1f MB", f.length() / 1_000_000.0));
                d.limpiarError();
            }
        });
        TextField version = new TextField();
        version.setPromptText("Ej. 1.4.0");
        TextArea notas = new TextArea();
        notas.setPromptText("Ej. Chequeo del vehículo al salir y PIN por persona.");
        notas.setPrefRowCount(2);
        notas.setWrapText(true);
        Formulario.Campo campoVersion = Formulario.campo("Versión", version)
                .ayuda("Números separados por puntos. Debe ser mayor a la vigente para que los teléfonos la tomen.");
        HBox filaArchivo = new HBox(10, elegir, archivo);
        filaArchivo.setAlignment(Pos.CENTER_LEFT);
        d.setContenido(Formulario.campo("Archivo", filaArchivo), campoVersion, Formulario.opcional("Qué trae", notas));
        Runnable subir = () -> {
            String v = version.getText().strip();
            if (elegido[0] == null) {
                d.mostrarError("Elige el archivo .apk de la app.");
                return;
            }
            if (!v.matches("\\d+(\\.\\d+){0,3}")) {
                campoVersion.setError("Por ejemplo 1.4.0");
                return;
            }
            if (elegido[0].length() > 100_000_000L) {
                d.mostrarError("El archivo pasa de 100 MB: la nube no lo acepta.");
                return;
            }
            File f = elegido[0];
            String nombre = "cremeria-ruta-" + v + ".apk";
            ConexionNube.guardar(a, d, s -> {
                s.subir(BUCKET, CARPETA + "/" + nombre, Files.readAllBytes(f.toPath()), "application/vnd.android.package-archive");
                ObjectNode ficha = JSON.createObjectNode().put("version", v).put("archivo", nombre)
                        .put("publicada_en", Instant.now().toString()).put("tamano_bytes", f.length());
                if (notas.getText().isBlank()) {
                    ficha.putNull("notas");
                } else {
                    ficha.put("notas", notas.getText().strip());
                }
                s.subir(BUCKET, CARPETA + "/ultima.json", JSON.writeValueAsBytes(ficha), "application/json");
                return true;
            }, x -> {
                d.cerrar();
                a.avisos().exito("Versión " + v + " publicada: ya se puede descargar.");
                cargar();
            });
        };
        version.textProperty().addListener((o, x, y) -> campoVersion.setError(null));
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Publicar", "mdi2c-cloud-upload-outline", subir, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(subir);
        d.setFocoInicial(elegir);
        d.vigilarCambios(d.cuerpo());
        a.dialogos().mostrar(d);
    }
}
