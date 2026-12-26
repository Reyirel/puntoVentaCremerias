package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.AccionBitacora;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** El filtro del Historial: toda acción que se registra se puede buscar por su tipo. */
class HistorialTiposTest {

    @Test
    void cadaFolioTieneSuTipoEnElFiltro() {
        for (AccionBitacora accion : AccionBitacora.values()) {
            assertTrue(HistorialPagina.TIPOS.containsKey(accion.prefijo()),
                    "Falta en el filtro del Historial: " + accion.prefijo() + " (" + accion.descripcion() + ")");
        }
    }
}
