package com.cremerias.puntoventa.ui.tutorial;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.tutorial.VideosGuia.Video;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class VideosGuiaTest {

    private static final Path CARPETA = Path.of("src/main/resources/com/cremerias/puntoventa/videos");

    private static List<String> numeros(Rol rol) {
        return VideosGuia.para(rol).stream().map(Video::numero).toList();
    }

    @Test
    void cadaPuestoVeSoloLoSuyo() {
        assertEquals(List.of("06", "07", "17", "18", "08", "20"), numeros(Rol.CAJERO));
        assertEquals(List.of("05", "06", "07", "17", "18", "08", "20", "19"), numeros(Rol.SUPERVISOR));
        assertEquals(27, numeros(Rol.ADMINISTRADOR).size());
    }

    /** Ni un video en la lista sin su archivo, ni un archivo que nadie puede ver ocupando lugar. */
    @Test
    void losArchivosSonLosDeLaListaYDuranLoQueDice() throws Exception {
        try (var archivos = Files.list(CARPETA)) {
            assertEquals(VideosGuia.para(Rol.ADMINISTRADOR).stream().map(v -> v.numero() + ".mp4").collect(Collectors.toSet()),
                    archivos.map(p -> p.getFileName().toString()).collect(Collectors.toSet()));
        }
        for (Video v : VideosGuia.para(Rol.ADMINISTRADOR)) {
            byte[] b = Files.readAllBytes(CARPETA.resolve(v.numero() + ".mp4"));
            // «mvhd» trae cuántas marcas hay por segundo y cuántas dura.
            int i = new String(b, 0, Math.min(b.length, 400), StandardCharsets.ISO_8859_1).indexOf("mvhd");
            assertTrue(i > 0, v.numero() + " no empieza con sus datos");
            ByteBuffer datos = ByteBuffer.wrap(b, i + 16, 8);
            double marcas = datos.getInt();
            assertEquals(datos.getInt() / marcas, v.segundos(), 1, v.titulo());
        }
    }

    @Test
    void seCopiaUnaVezYSeCambiaSiVieneOtro() throws Exception {
        Video corto = VideosGuia.para(Rol.ADMINISTRADOR).getLast();
        Path archivo = VideosGuia.archivo(corto);
        byte[] bueno = Files.readAllBytes(CARPETA.resolve(corto.numero() + ".mp4"));
        assertArrayEquals(bueno, Files.readAllBytes(archivo));
        var hora = Files.getLastModifiedTime(archivo);
        assertEquals(hora, Files.getLastModifiedTime(VideosGuia.archivo(corto)));
        Files.writeString(archivo, "se cortó a la mitad");
        assertArrayEquals(bueno, Files.readAllBytes(VideosGuia.archivo(corto)));
        try (var quedan = Files.list(archivo.getParent())) {
            assertTrue(quedan.noneMatch(p -> p.toString().endsWith(".tmp")));
        }
    }

    @Test
    void seBuscanYSiguenEnOrden() {
        List<Video> todos = VideosGuia.para(Rol.ADMINISTRADOR);
        assertEquals("13", VideosGuia.buscar(todos, "nomina").getFirst().numero());
        assertEquals(todos, VideosGuia.buscar(todos, " "));
        assertEquals("07", VideosGuia.siguiente(VideosGuia.para(Rol.CAJERO).getFirst(), Rol.CAJERO).numero());
        assertNull(VideosGuia.siguiente(todos.getLast(), Rol.ADMINISTRADOR));
        assertEquals("1:04", VideosGuia.tiempo(64.2));
    }
}
