package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.repository.HistorialRepository.Grupo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Las pestañas del Historial: toda acción que se registra está en una. */
class HistorialTiposTest {

    @Test
    void cadaFolioTieneSuPestana() {
        for (AccionBitacora accion : AccionBitacora.values()) {
            assertTrue(Grupo.conocido(accion.prefijo()),
                    "Falta en las pestañas del Historial: " + accion.prefijo() + " (" + accion.descripcion() + ")");
        }
    }

    @Test
    void diceSoloLoQueCambio() {
        assertEquals(List.of("gramaje 350 g", "gramaje 400 g"),
                HistorialPagina.queCambio("Crema · Regular · gramaje 350 g", "Crema · Regular · gramaje 400 g"));
        assertEquals(List.of("No lo decía", "merma 45 g"), HistorialPagina.queCambio("Crema · Regular", "Crema · Regular · merma 45 g"));
        assertEquals(List.of(), HistorialPagina.queCambio("Crema · Regular", "Crema · Regular"));
        assertEquals(List.of(), HistorialPagina.queCambio(null, "Crema · Regular"));
        assertEquals(List.of(), HistorialPagina.queCambio("Crema: caduca el 01/01/2027", "Crema · Regular"));
    }
}
