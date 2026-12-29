package com.cremerias.puntoventa.ui;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tema visual: AtlantaFX Primer como base y, encima, la hoja de la aplicación con los tokens de
 * color del modo claro u oscuro. Los tokens se cambian como hoja completa (no solo con una clase
 * en la raíz) para que también las ventanas emergentes (listas, menús, calendarios) los usen.
 */
public final class Temas {

    private static final String CSS = "/com/cremerias/puntoventa/css/";
    private static final String CLASE_OSCURO = "oscuro";

    private Temas() {
    }

    public static void aplicar(Scene escena, boolean oscuro) {
        Application.setUserAgentStylesheet(oscuro
                ? new PrimerDark().getUserAgentStylesheet()
                : new PrimerLight().getUserAgentStylesheet());
        escena.getStylesheets().setAll(List.of(
                recurso(oscuro ? "tema-oscuro.css" : "tema-claro.css"),
                recurso("app.css")));
        Parent raiz = escena.getRoot();
        raiz.getStyleClass().remove(CLASE_OSCURO);
        if (oscuro) {
            raiz.getStyleClass().add(CLASE_OSCURO);
        }
    }

    private static final Map<String, String> EN_MEMORIA = new ConcurrentHashMap<>();

    /**
     * Abierta desde el código, el editor borra y copia los estilos mientras la caja está abierta; JavaFX los vuelve a
     * leer y las ventanas nuevas salían sin fondo. Por eso ahí se guardan en memoria. Instalada, van dentro del programa.
     */
    private static String recurso(String nombre) {
        return EN_MEMORIA.computeIfAbsent(nombre, n -> {
            URL url = Temas.class.getResource(CSS + n);
            if (!"file".equals(url.getProtocol())) {
                return url.toExternalForm();
            }
            try (InputStream in = url.openStream()) {
                return "data:text/css;charset=utf-8;base64," + Base64.getEncoder().encodeToString(in.readAllBytes());
            } catch (IOException e) {
                return url.toExternalForm();
            }
        });
    }
}
