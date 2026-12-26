package com.cremerias.puntoventa.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstanciaUnicaTest {

    @TempDir
    Path carpeta;

    @AfterEach
    void soltar() {
        InstanciaUnica.soltar();
    }

    @Test
    void laPrimeraSeQuedaConLaCajaYUnSegundoIntentoLaTraeAlFrente() throws Exception {
        CountDownLatch mostrada = new CountDownLatch(1);
        assertTrue(InstanciaUnica.apartar(carpeta, mostrada::countDown));
        assertTrue(Files.exists(carpeta.resolve("caja.lock")));

        // Lo que hace el segundo programa al ver la caja apartada.
        int puerto = Integer.parseInt(Files.readString(carpeta.resolve("caja.puerto")).trim());
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), puerto); OutputStream out = s.getOutputStream()) {
            out.write("mostrar".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(mostrada.await(5, TimeUnit.SECONDS), "La caja abierta debió ponerse al frente");
    }

    @Test
    void alCerrarSeSueltaYSePuedeVolverAAbrir() {
        assertTrue(InstanciaUnica.apartar(carpeta, () -> { }));
        InstanciaUnica.soltar();
        assertTrue(InstanciaUnica.apartar(carpeta, () -> { }));
    }
}
