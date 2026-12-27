package com.cremerias.puntoventa.ui.tutorial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.application.Platform;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.kordamp.ikonli.javafx.FontIcon;

class GuiasPantallasTest {

    private static final Path UI = Path.of("src/main/java/com/cremerias/puntoventa/ui");
    private static boolean hayPantalla;

    @BeforeAll
    static void iniciarJavaFx() {
        try {
            Platform.setImplicitExit(false);
            Platform.startup(() -> {
            });
            hayPantalla = true;
        } catch (IllegalStateException yaIniciado) {
            hayPantalla = true;
        } catch (RuntimeException | UnsatisfiedLinkError sinPantalla) {
            hayPantalla = false;
        }
    }

    /** Las claves del menú, leídas del código para que una pantalla nueva no se quede sin guía. */
    private static List<String> clavesDelMenu(String archivo, String patron, String prefijo) throws IOException {
        String codigo = Files.readString(UI.resolve(archivo));
        Matcher m = Pattern.compile(patron).matcher(codigo);
        List<String> claves = new ArrayList<>();
        while (m.find()) {
            claves.add(prefijo + m.group(1));
        }
        return claves;
    }

    @Test
    void cadaPantallaDelMenuTieneSuGuia() throws IOException {
        List<String> admin = clavesDelMenu("admin/AdminController.java", "\\b(?:opcion\\(|junto\\(\"[a-z-]+\", )\"([a-z-]+)\"", "");
        List<String> supervisor = clavesDelMenu("supervisor/SupervisorController.java",
                "menu\\.opcion\\(\"([a-z-]+)\"", "sup.");
        assertTrue(admin.size() >= 20, "se leyeron las opciones del administrador: " + admin);
        assertEquals(6, supervisor.size(), "se leyeron las opciones del supervisor: " + supervisor);
        List<String> todas = new ArrayList<>(admin);
        todas.addAll(supervisor);
        todas.add("caja");
        for (String clave : todas) {
            assertNotNull(GuiasPantallas.de(clave), "falta la guía de la pantalla «" + clave + "»");
        }
    }

    /** Si se le cambia el nombre a un botón, el tutorial que lo nombra debe cambiar también. */
    @Test
    void losBotonesQueNombranLosTutorialesExisten() throws IOException {
        StringBuilder pantallas = new StringBuilder();
        for (Path raiz : List.of(Path.of("src/main/java"), Path.of("src/main/resources"))) {
            try (var archivos = Files.walk(raiz)) {
                for (Path p : archivos.filter(x -> x.toString().endsWith(".java") || x.toString().endsWith(".fxml")).toList()) {
                    String ruta = p.toString().replace('\\', '/');
                    if (!ruta.contains("/tutorial/") && !ruta.endsWith("Novedades.java")) {
                        pantallas.append(Files.readString(p).replaceAll("\"\\s*\\+\\s*\"", ""));
                    }
                }
            }
        }
        // Se arman con un número: «Descontar 1 falta», «Usar +25 % como meta».
        List<String> conNumero = List.of("Descontar falta", "Usar +25 % como meta");
        List<String> faltan = new ArrayList<>();
        for (String clave : GuiasPantallas.claves()) {
            for (GuiasPantallas.Punto punto : GuiasPantallas.de(clave).puntos()) {
                Matcher m = Pattern.compile("«([^»]+)»").matcher(punto.titulo() + " " + punto.texto());
                while (m.find()) {
                    String nombre = m.group(1).replace("…", "").strip();
                    if (!conNumero.contains(nombre) && pantallas.indexOf(nombre) < 0) {
                        faltan.add(clave + ": «" + nombre + "»");
                    }
                }
            }
        }
        assertEquals(List.of(), faltan, "los tutoriales nombran algo que ya no está en las pantallas");
    }

    /** Un punto con destino escrito a mano debe seguir existiendo en su guía. */
    @Test
    void cadaDestinoDelRecorridoTieneSuPunto() {
        assertEquals(List.of(), RecorridosGuiados.destinosSinPunto());
    }

    @Test
    void cadaGuiaExplicaParaQueSirveElFlujoYCadaParte() {
        for (String clave : GuiasPantallas.claves()) {
            GuiasPantallas.Guia guia = GuiasPantallas.de(clave);
            assertFalse(guia.pantalla().isBlank(), clave);
            assertTrue(guia.paraQue().length() > 30, clave + ": falta decir para qué sirve");
            assertTrue(guia.flujo().size() >= 2, clave + ": el flujo necesita al menos dos etapas");
            assertTrue(guia.flujo().size() <= 5, clave + ": más de 5 etapas no caben en una fila");
            assertTrue(guia.puntos().size() >= 2, clave + ": muy pocos pasos");
            for (GuiasPantallas.Punto punto : guia.puntos()) {
                assertFalse(punto.titulo().isBlank(), clave);
                assertTrue(punto.texto().length() > 15, clave + " → " + punto.titulo());
                assertTrue(punto.texto().length() <= 240, clave + " → " + punto.titulo() + ": texto muy largo");
            }
        }
    }

    @Test
    void losIconosExistenYLasGuiasSeArmanSinErrores() throws Exception {
        Assumptions.assumeTrue(hayPantalla, "Este equipo no tiene pantalla para JavaFX");
        CompletableFuture<Integer> resultado = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                int iconos = 0;
                for (String clave : GuiasPantallas.claves()) {
                    GuiasPantallas.Guia guia = GuiasPantallas.de(clave);
                    for (GuiasPantallas.Etapa etapa : guia.flujo()) {
                        new FontIcon(etapa.icono());
                        iconos++;
                    }
                    for (GuiasPantallas.Punto punto : guia.puntos()) {
                        new FontIcon(punto.icono());
                        iconos++;
                    }
                }
                for (String clave : GuiasPantallas.claves()) {
                    List<RecorridoGuiado.Paso> pasos = RecorridosGuiados.de(clave);
                    assertTrue(pasos.size() >= 4, clave);
                    // Todas empiezan con su dibujo animado.
                    Ilustraciones.Escena escena = pasos.getFirst().escena().get();
                    assertEquals(Ilustraciones.ANCHO, escena.lienzo().getPrefWidth(), clave);
                    escena.animacion().playFromStart();
                    escena.animacion().stop();
                }
                resultado.complete(iconos);
            } catch (Throwable t) {
                resultado.completeExceptionally(t);
            }
        });
        assertTrue(resultado.get(30, TimeUnit.SECONDS) > 100);
    }
}
