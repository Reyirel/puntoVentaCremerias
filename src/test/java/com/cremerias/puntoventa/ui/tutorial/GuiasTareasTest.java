package com.cremerias.puntoventa.ui.tutorial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.tutorial.GuiasTareas.Paso;
import com.cremerias.puntoventa.ui.tutorial.GuiasTareas.Tarea;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.application.Platform;
import javafx.scene.Node;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.kordamp.ikonli.javafx.FontIcon;

class GuiasTareasTest {

    private static String codigoDeLasPantallas() throws Exception {
        StringBuilder s = new StringBuilder();
        for (Path raiz : List.of(Path.of("src/main/java"), Path.of("src/main/resources"))) {
            try (var archivos = Files.walk(raiz)) {
                for (Path p : archivos.filter(x -> x.toString().endsWith(".java") || x.toString().endsWith(".fxml")).toList()) {
                    String ruta = p.toString().replace('\\', '/');
                    if (!ruta.contains("/tutorial/") && !ruta.endsWith("Novedades.java")) {
                        s.append(Files.readString(p).replaceAll("\"\\s*\\+\\s*\"", ""));
                    }
                }
            }
        }
        return s.toString();
    }

    /** Una guía que nombra un botón que no existe es peor que no tener guía. */
    @Test
    void loQueNombranYSenalanExiste() throws Exception {
        String codigo = codigoDeLasPantallas();
        // Lo que se arma con un número o vive en la hoja de Excel, y los nombres de otras guías.
        Set<String> aparte = new HashSet<>(List.of("6 kg", "de ahora", "vienen 24 pzas"));
        GuiasTareas.todas().forEach(t -> aparte.add(t.titulo()));
        List<String> faltan = new ArrayList<>();
        for (Tarea t : GuiasTareas.todas()) {
            StringBuilder todo = new StringBuilder(t.paraQue() + " " + t.ojo() + " " + t.ejemplo());
            for (Paso p : t.pasos()) {
                todo.append(' ').append(p.titulo()).append(' ').append(p.texto());
                String senal = p.senal() == null ? null : p.senal().replaceAll("\\|.*", "");
                if (senal != null && !senal.startsWith("@") && !senal.startsWith("#accion-")
                        && !codigo.contains(senal.startsWith("#") || senal.startsWith(".") ? senal.substring(1) : senal)) {
                    faltan.add(t.id() + " señala " + senal);
                }
                if (senal != null && senal.startsWith("#accion-") && !codigo.contains('"' + senal.substring(8) + '"')) {
                    faltan.add(t.id() + " señala " + senal);
                }
            }
            Matcher m = Pattern.compile("«([^»]+)»").matcher(todo);
            while (m.find()) {
                String nombre = m.group(1).replace("…", "").strip();
                if (!aparte.contains(nombre) && !codigo.contains(nombre)) {
                    faltan.add(t.id() + ": «" + nombre + "»");
                }
            }
        }
        assertEquals(List.of(), faltan);
    }

    @Test
    void cadaRutaExisteEnElPuestoQueLaVe() throws Exception {
        String admin = Files.readString(Path.of("src/main/java/com/cremerias/puntoventa/ui/admin/AdminController.java"));
        String supervisor = Files.readString(
                Path.of("src/main/java/com/cremerias/puntoventa/ui/supervisor/SupervisorController.java"));
        for (Tarea t : GuiasTareas.todas()) {
            for (Paso p : t.pasos()) {
                if (p.ruta() == null) {
                    continue;
                }
                String clave = p.ruta().replaceAll("#.*", "");
                if (t.roles().contains(Rol.ADMINISTRADOR)) {
                    assertTrue(Pattern.compile("(opcion\\(|junto\\(\"[a-z-]+\", )\"" + clave + "\"").matcher(admin).find(),
                            t.id() + " → " + clave);
                }
                if (t.roles().contains(Rol.SUPERVISOR)) {
                    assertTrue(supervisor.contains("case \"" + clave + "\" ->"), t.id() + " → " + clave);
                }
                if (t.roles().contains(Rol.CAJERO)) {
                    assertEquals("caja", clave, t.id());
                }
            }
        }
    }

    @Test
    void sonCortasYCompletas() {
        Set<String> ids = new HashSet<>();
        for (Tarea t : GuiasTareas.todas()) {
            assertTrue(ids.add(t.id()), "repetida: " + t.id());
            assertTrue(t.titulo().length() <= 45, t.titulo());
            assertTrue(t.paraQue().length() <= 70, t.id() + ": no cabe en su renglón");
            assertTrue(t.pasos().size() >= 2 && t.pasos().size() <= 6, t.id());
            assertTrue(t.ojo().length() > 15 && t.ojo().length() <= 200, t.id() + ": ojo " + t.ojo().length());
            assertTrue(t.ejemplo().length() > 15 && t.ejemplo().length() <= 200, t.id() + ": ejemplo " + t.ejemplo().length());
            for (Paso p : t.pasos()) {
                assertTrue(p.texto().length() > 15 && p.texto().length() <= 200, t.id() + " → " + p.titulo() + " " + p.texto().length());
            }
        }
    }

    /** Las reglas del negocio: la tienda no pide mercancía, no corrige existencias ni ve lo del administrador. */
    @Test
    void cadaPuestoVeSoloLoSuyo() {
        assertEquals(List.of("cobrar", "cancelar", "efectivo", "corte", "sin-internet", "no-sale"),
                GuiasTareas.para(Rol.CAJERO).stream().map(Tarea::id).toList());
        List<String> supervisor = GuiasTareas.para(Rol.SUPERVISOR).stream().map(Tarea::id).toList();
        assertTrue(supervisor.containsAll(List.of("recibir", "pagar-almacen", "queda")));
        assertFalse(supervisor.contains("contar") || supervisor.contains("surtir") || supervisor.contains("ganancia"));
    }

    @Test
    void elBuscadorEncuentraConPalabrasDeTodosLosDias() {
        List<Tarea> admin = GuiasTareas.para(Rol.ADMINISTRADOR);
        assertEquals("precio", VentanaGuias.buscar(admin, "PRECIO").getFirst().id());
        assertEquals("promocion", VentanaGuias.buscar(admin, "promocion").getFirst().id());
        assertTrue(VentanaGuias.buscar(admin, "merma").stream().anyMatch(t -> t.id().equals("producto")));
        assertEquals(admin, VentanaGuias.buscar(admin, "  "));
        assertEquals(List.of(), VentanaGuias.buscar(admin, "xyzxyz"));
    }

    @Test
    void seArmanVanASuPantallaYSeImprimen() throws Exception {
        boolean hayPantalla = true;
        try {
            Platform.setImplicitExit(false);
            Platform.startup(() -> { });
        } catch (IllegalStateException yaIniciado) {
            // ya estaba
        } catch (RuntimeException | UnsatisfiedLinkError sin) {
            hayPantalla = false;
        }
        Assumptions.assumeTrue(hayPantalla, "Este equipo no tiene pantalla para JavaFX");
        CompletableFuture<Void> listo = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                for (Rol rol : Rol.values()) {
                    for (Tarea t : GuiasTareas.para(rol)) {
                        new FontIcon(t.icono());
                        List<String> visitadas = new ArrayList<>();
                        var pasos = RecorridosTareas.de(t, rol, visitadas::add);
                        assertEquals(t.pasos().size() + 2, pasos.size());
                        if (pasos.getFirst().escena() != null) {
                            pasos.getFirst().escena().get();
                        }
                        pasos.stream().filter(p -> p.alEntrar() != null).forEach(p -> p.alEntrar().run());
                        // Va una vez a cada pantalla: dos pasos seguidos en la misma no la recargan.
                        assertEquals(t.pasos().stream().map(Paso::ruta).filter(r -> r != null).toList(), visitadas, t.id());
                    }
                    List<javafx.scene.Group> hojas = GuiaImpresa.paginas(rol, GuiasTareas.para(rol), 522, 702);
                    assertTrue(hojas.size() >= 1 && hojas.size() <= 14, rol + ": " + hojas.size());
                    for (Node h : hojas) {
                        assertTrue(h.getBoundsInLocal().getMaxY() <= 703, "abajo: " + h.getBoundsInLocal());
                        assertTrue(h.getBoundsInLocal().getMaxX() <= 523, "a un lado: " + h.getBoundsInLocal());
                    }
                }
                listo.complete(null);
            } catch (Throwable e) {
                listo.completeExceptionally(e);
            }
        });
        listo.get(30, TimeUnit.SECONDS);
    }
}
