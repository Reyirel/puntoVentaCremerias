package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IconoCategoriaTest {

    @Test
    void cadaCategoriaConocidaTieneSuDibujo() {
        assertEquals("mdi2c-cheese", IconoCategoria.icono("Quesos"));
        assertEquals("mdi2c-cup", IconoCategoria.icono("Cremas y lácteos"));
        assertEquals("mdi2s-sausage", IconoCategoria.icono("Carnes frías"));
        assertEquals("mdi2b-bottle-soda", IconoCategoria.icono("BEBIDAS"));
        assertEquals("mdi2p-pencil", IconoCategoria.icono("Papelería"));
    }

    @Test
    void elNombreDelProductoGanaALaCategoriaPeroElColorEsDeLaCategoria() {
        assertEquals("mdi2b-baguette", IconoCategoria.icono("Abarrotes", "Bolillo"));
        assertEquals("mdi2e-egg", IconoCategoria.icono("Abarrotes", "Huevo blanco 18 pzas"));
        assertEquals("mdi2c-chili-mild", IconoCategoria.icono("Abarrotes", "Chiles jalapeños 220 g"));
        assertEquals("mdi2s-soy-sauce", IconoCategoria.icono("Abarrotes", "Producto X"));
        // «pan» no se confunde con «Panela»: se compara el inicio de cada palabra.
        assertEquals("mdi2c-cheese", IconoCategoria.icono("Quesos", "Queso panela 400 g"));
        assertEquals("mdi2c-cheese", IconoCategoria.icono(null, "Panela"));
    }

    @Test
    void unaCategoriaDesconocidaSiempreTieneElMismoColor() {
        assertEquals("mdi2s-shape-outline", IconoCategoria.icono("Varios"));
        int tono = IconoCategoria.tono("Varios");
        assertEquals(tono, IconoCategoria.tono("varios"));
        assertTrue(tono >= 0 && tono < IconoCategoria.TONOS);
        assertEquals(IconoCategoria.tono("Quesos"), IconoCategoria.tono("Quesos frescos"));
    }
}
