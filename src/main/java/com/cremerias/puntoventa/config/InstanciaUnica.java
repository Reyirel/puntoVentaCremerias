package com.cremerias.puntoventa.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evita que la caja se abra dos veces en la misma computadora.
 *
 * <p>Dos ventanas sobre la misma base pueden cobrar con el mismo turno o pisarse al subir a la nube.
 * La primera aparta un archivo ({@code caja.lock} en la carpeta de datos) y escucha en un puerto
 * local; si alguien vuelve a abrir el programa, el segundo le avisa a la primera que se ponga al frente
 * y se cierra solo, sin abrir nada más.
 */
public final class InstanciaUnica {

    private static final Logger log = LoggerFactory.getLogger(InstanciaUnica.class);
    private static final String MENSAJE = "mostrar";

    private static FileChannel canal;
    private static FileLock candado;
    private static ServerSocket servidor;
    private static Path puertoArchivo;

    private InstanciaUnica() {
    }

    /**
     * Intenta quedarse con la caja.
     *
     * @param alPedirMostrar se llama (en un hilo aparte) cuando alguien intenta abrir la caja otra vez
     * @return {@code true} si esta es la única; {@code false} si ya había una abierta (y ya se le avisó)
     */
    public static synchronized boolean apartar(Path carpeta, Runnable alPedirMostrar) {
        Path archivo = carpeta.resolve("caja.lock");
        puertoArchivo = carpeta.resolve("caja.puerto");
        try {
            Files.createDirectories(carpeta);
            canal = FileChannel.open(archivo, StandardOpenOption.CREATE, StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            candado = canal.tryLock();
        } catch (IOException | RuntimeException e) {
            // Si no se puede ni crear el archivo, no estorbar: mejor abrir que dejar la caja sin entrar.
            log.warn("No se pudo revisar si la caja ya estaba abierta", e);
            return true;
        }
        if (candado == null) {
            avisarALaOtra(puertoArchivo);
            cerrarCanal();
            return false;
        }
        escuchar(alPedirMostrar);
        return true;
    }

    /** Suelta el candado al cerrar la caja. */
    public static synchronized void soltar() {
        try {
            if (servidor != null) {
                servidor.close();
            }
        } catch (IOException ignorado) {
            // ya estaba cerrado
        }
        try {
            if (candado != null && candado.isValid()) {
                candado.release();
            }
        } catch (IOException ignorado) {
            // se libera solo al terminar el proceso
        }
        cerrarCanal();
        servidor = null;
        candado = null;
    }

    private static void escuchar(Runnable alPedirMostrar) {
        try {
            servidor = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
            // En un archivo aparte: en Windows el archivo con candado no se puede leer desde otro programa.
            Files.writeString(puertoArchivo, Integer.toString(servidor.getLocalPort()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("No se pudo preparar el aviso de 'ya está abierta'", e);
            return;
        }
        Thread hilo = new Thread(() -> {
            while (servidor != null && !servidor.isClosed()) {
                try (Socket s = servidor.accept(); InputStream in = s.getInputStream()) {
                    byte[] b = in.readNBytes(MENSAJE.length());
                    if (MENSAJE.equals(new String(b, StandardCharsets.UTF_8)) && alPedirMostrar != null) {
                        alPedirMostrar.run();
                    }
                } catch (IOException e) {
                    // servidor cerrado al salir, o un intento que no era nuestro
                }
            }
        }, "instancia-unica");
        hilo.setDaemon(true);
        hilo.start();
    }

    private static void avisarALaOtra(Path archivo) {
        try {
            String texto = Files.readString(archivo, StandardCharsets.UTF_8).trim();
            int puerto = Integer.parseInt(texto);
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), puerto);
                    OutputStream out = s.getOutputStream()) {
                out.write(MENSAJE.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            log.info("La caja ya está abierta, pero no se pudo traer al frente", e);
        }
    }

    private static void cerrarCanal() {
        try {
            if (canal != null) {
                canal.close();
            }
        } catch (IOException ignorado) {
            // nada que hacer
        }
        canal = null;
    }
}
