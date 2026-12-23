package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Usuario sugerido al dar de alta a un empleado: inicial del nombre + primer apellido, sin acentos. */
class SugerirUsuarioTest {

    @Test
    void tomaLaInicialYElPrimerApellidoSinAcentos() {
        assertEquals("mlopez", UsuariosPagina.sugerirUsuario("María López Ruiz"));
        assertEquals("jnunez", UsuariosPagina.sugerirUsuario("  José   Núñez "));
        assertEquals("ana", UsuariosPagina.sugerirUsuario("Ana"));
        assertEquals("", UsuariosPagina.sugerirUsuario("   "));
        assertEquals("", UsuariosPagina.sugerirUsuario(null));
    }
}
