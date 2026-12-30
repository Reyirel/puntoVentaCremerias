package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.javafx.FontIcon;

import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * La ventana que sale al terminar un archivo: ya está guardado, y desde ahí se abre, se ve en su carpeta, se
 * pasa a la USB o se guarda en otro lado. Así no hay que elegir carpeta ni nombre antes de tenerlo.
 */
public final class ArchivoListo {

    private static final DateTimeFormatter MOMENTO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss");

    private ArchivoListo() {
    }

    /** Dónde se guarda solo: «Documentos/Cremerías/Ventas 2026-12-26 11.07.30.xlsx». */
    public static Path nuevo(String nombre, String extension) throws IOException {
        Path carpeta = documentos().resolve("Cremerías");
        Files.createDirectories(carpeta);
        String limpio = nombre.replaceAll("[\\\\/:*?\"<>|]+", " ").strip();
        return carpeta.resolve(limpio + " " + LocalDateTime.now().format(MOMENTO) + "." + extension);
    }

    /** La carpeta de documentos de verdad: con OneDrive no es la de la carpeta personal. */
    private static Path documentos() {
        Path casa = Path.of(System.getProperty("user.home"));
        String oneDrive = System.getenv("OneDrive");
        return Stream.concat(oneDrive == null || oneDrive.isBlank() ? Stream.<Path>empty()
                                : Stream.of(Path.of(oneDrive, "Documentos"), Path.of(oneDrive, "Documents")),
                        Stream.of(casa.resolve("Documents"), casa.resolve("Documentos")))
                .filter(Files::isDirectory).findFirst().orElse(casa);
    }

    /** @param que qué trae («128 ventas») */
    public static void mostrar(Dialogos dialogos, Path archivo, String que) {
        mostrar(dialogos, archivo, que, null);
    }

    /** @param imprimir manda a la impresora lo mismo que trae el archivo y dice el problema, si hubo; nulo si no se imprime */
    public static void mostrar(Dialogos dialogos, Path archivo, String que, Function<Window, String> imprimir) {
        boolean pdf = archivo.toString().endsWith(".pdf");
        Dialogo d = new Dialogo("Listo, ya está guardado", que, "mdi2c-check-circle-outline", Dialogo.Tono.ACENTO).hecho();
        d.setPrefWidth(520);
        Label nombre = new Label(archivo.getFileName().toString(), new FontIcon(pdf ? "mdi2f-file-pdf-box" : "mdi2f-file-excel-outline"));
        nombre.getStyleClass().add("celda-principal");
        nombre.setWrapText(true);
        Label donde = new Label("En " + archivo.getParent());
        donde.getStyleClass().add("texto-secundario");
        donde.setWrapText(true);
        FlowPane otros = new FlowPane(8, 8);
        otros.getChildren().addAll(
                boton("Ver en su carpeta", "mdi2f-folder-open-outline", () -> ejecutar(d, ordenVer(
                        System.getProperty("os.name", ""), archivo.toString()))),
                boton("Guardar en otro lado…", "mdi2c-content-save-outline", () -> guardarComo(d, archivo)));
        // Revisar las unidades puede tardar (una memoria que despierta): fuera de la pantalla.
        Cargador.ejecutar(ArchivoListo::memorias, memorias -> memorias.forEach(m -> otros.getChildren().addFirst(
                boton("Guardar en la USB (" + m.toString().replace("\\", "") + ")", "mdi2u-usb-flash-drive-outline",
                        () -> copiar(d, archivo, m.resolve(archivo.getFileName().toString()))))), e -> { });
        d.setContenido(new VBox(4, nombre, donde), otros);
        Runnable abrir = () -> {
            if (ejecutar(d, BarraHerramientas.ordenAbrir(System.getProperty("os.name", ""), archivo.toString()))) {
                d.cerrar();
            }
        };
        d.agregarBoton("Cerrar", null, d::cerrar, "flat");
        if (imprimir != null) {
            d.agregarBoton("Imprimir", "mdi2p-printer-outline", () -> {
                String problema = imprimir.apply(d.getScene().getWindow());
                if (problema == null) {
                    d.cerrar();
                } else if (!problema.isEmpty()) {
                    d.mostrarError(problema);
                }
            });
        }
        d.agregarBoton(pdf ? "Abrir" : "Abrir en Excel", pdf ? "mdi2f-file-pdf-box" : "mdi2m-microsoft-excel", abrir, "accent");
        d.setAlConfirmar(abrir);
        d.setAlCancelar(d::cerrar);
        dialogos.mostrar(d);
    }

    private static Button boton(String texto, String icono, Runnable accion) {
        Button b = new Button(texto, new FontIcon(icono));
        b.setOnAction(e -> accion.run());
        return b;
    }

    private static void guardarComo(Dialogo d, Path archivo) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Guardar en otro lado");
        fc.setInitialFileName(archivo.getFileName().toString());
        fc.getExtensionFilters().add(archivo.toString().endsWith(".pdf")
                ? new FileChooser.ExtensionFilter("PDF", "*.pdf") : new FileChooser.ExtensionFilter("Excel", "*.xlsx"));
        File destino = fc.showSaveDialog(d.getScene().getWindow());
        if (destino != null) {
            copiar(d, archivo, destino.toPath());
        }
    }

    private static void copiar(Dialogo d, Path archivo, Path destino) {
        Node desde = d;
        Cargador.ejecutar(() -> Files.copy(archivo, destino, StandardCopyOption.REPLACE_EXISTING),
                x -> Avisos.de(desde).ifPresent(a -> a.exito("Copiado a " + destino)),
                e -> d.mostrarError("No se pudo copiar a " + destino + ". Revisa que haya espacio y que no esté abierto."));
    }

    private static boolean ejecutar(Dialogo d, List<String> orden) {
        try {
            new ProcessBuilder(orden).start();
            return true;
        } catch (IOException e) {
            d.mostrarError("No se pudo abrir desde aquí. Búscalo en la carpeta que se ve arriba.");
            return false;
        }
    }

    static List<String> ordenVer(String sistema, String ruta) {
        if (sistema.startsWith("Windows")) {
            return List.of("explorer.exe", "/select,", ruta);
        }
        return sistema.startsWith("Mac") ? List.of("open", "-R", ruta) : List.of("xdg-open", Path.of(ruta).getParent().toString());
    }

    /** Las memorias USB conectadas (en Windows). */
    private static List<Path> memorias() {
        List<Path> lista = new ArrayList<>();
        for (Path raiz : FileSystems.getDefault().getRootDirectories()) {
            try {
                FileStore unidad = Files.getFileStore(raiz);
                if (Boolean.TRUE.equals(unidad.getAttribute("volume:isRemovable")) && !unidad.isReadOnly()) {
                    lista.add(raiz);
                }
            } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
                // Un lector sin tarjeta, o no es Windows: ahí no se puede guardar.
            }
        }
        return lista;
    }
}
