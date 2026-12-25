package com.cremerias.puntoventa.sync;

import java.io.IOException;

/**
 * La nube con la sesión de una persona administradora: además de consultar y llamar funciones,
 * sube archivos y firma enlaces de Storage. La implementa {@link PanelNube} (y una falsa en las pruebas).
 */
public interface NubeAdmin extends Nube {

    /** Usuario de la caja con el que se abrió la sesión. */
    String usuario();

    /** Sube (o reemplaza) un archivo en Storage. */
    void subir(String bucket, String ruta, byte[] datos, String tipo) throws IOException, ErrorNube;

    /** URL firmada (1 h) de un archivo privado. */
    String urlFirmada(String bucket, String ruta) throws IOException, ErrorNube;
}
