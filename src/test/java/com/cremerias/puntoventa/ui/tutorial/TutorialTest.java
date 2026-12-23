package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.service.PreferenciasService;
import javafx.animation.Animation;
import javafx.application.Platform;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TutorialTest {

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

    @Test
    void cadaRolTieneSuRecorridoDeBienvenidaACierre() {
        Set<String> primeros = new HashSet<>();
        for (Rol rol : Rol.values()) {
            List<PasosTutorial.Paso> pasos = PasosTutorial.para(rol);
            assertTrue(pasos.size() >= 6, rol + " tiene muy pocos pasos");
            assertTrue(pasos.getFirst().titulo().startsWith("Bienvenido"));
            assertTrue(pasos.getLast().texto().contains("Ver tutorial"), "el último paso dice dónde repetirlo");
            for (PasosTutorial.Paso paso : pasos) {
                assertFalse(paso.titulo().isBlank());
                assertFalse(paso.texto().isBlank());
                assertNotNull(paso.ilustracion());
            }
            primeros.add(pasos.getFirst().texto());
        }
        assertEquals(Rol.values().length, primeros.size(), "la bienvenida cambia según el rol");
    }

    @Test
    void elCajeroAprendeLosAtajosYElAdministradorLasRutas() {
        assertTrue(PasosTutorial.para(Rol.CAJERO).stream().anyMatch(p -> p.texto().contains("F12")));
        assertTrue(PasosTutorial.para(Rol.ADMINISTRADOR).stream().anyMatch(p -> p.titulo().contains("Rutas")));
        assertTrue(PasosTutorial.para(Rol.SUPERVISOR).stream().anyMatch(p -> p.titulo().contains("almacén")));
    }

    @Test
    void todasLasIlustracionesSeArmanYSeAnimanSinErrores() throws Exception {
        Assumptions.assumeTrue(hayPantalla, "Este equipo no tiene pantalla para JavaFX");
        CompletableFuture<Integer> resultado = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                int total = 0;
                for (Rol rol : Rol.values()) {
                    for (PasosTutorial.Paso paso : PasosTutorial.para(rol)) {
                        Ilustraciones.Escena escena = paso.ilustracion().get();
                        assertEquals(Ilustraciones.ANCHO, escena.lienzo().getPrefWidth());
                        assertFalse(escena.lienzo().getChildren().isEmpty(), paso.titulo());
                        Animation animacion = escena.animacion();
                        animacion.playFromStart();
                        animacion.jumpTo(animacion.getTotalDuration().isIndefinite()
                                ? javafx.util.Duration.seconds(2) : animacion.getTotalDuration().divide(2));
                        animacion.stop();
                        total++;
                    }
                }
                resultado.complete(total);
            } catch (Throwable e) {
                resultado.completeExceptionally(e);
            }
        });
        assertTrue(resultado.get(30, TimeUnit.SECONDS) > 0);
    }

    @Test
    void cadaPersonaVeElTutorialUnaVezEnCadaCaja(@TempDir Path carpeta) {
        Database database = new Database(carpeta.resolve("prueba.db"));
        new Migraciones(database).aplicar();
        PreferenciasService preferencias = new PreferenciasService(database);

        assertFalse(preferencias.tutorialVisto("ana"));
        preferencias.guardarTutorialVisto("ana");
        assertTrue(preferencias.tutorialVisto("ana"));
        assertFalse(preferencias.tutorialVisto("beto"), "otra persona todavía no lo ha visto");
    }
}
