package com.cremerias.puntoventa.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuentasAppTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void leeLaCuentaDelTelefonoYElPersonalDeRuta() throws Exception {
        CuentasApp.Estado e = CuentasApp.leer(json.readTree("""
                {"correo":"ruta1@cremeria.com","es_ruta":true,
                 "personal":{"rol":"CHOFER","sucursal_id":"0b6c8a3e-1111-4222-8333-444455556666","activo":true}}"""));
        assertEquals("ruta1@cremeria.com", e.correo());
        assertTrue(e.esRuta());
        assertEquals(CuentasApp.RolRuta.CHOFER, e.personal().rol());
        assertEquals("0b6c8a3e-1111-4222-8333-444455556666", e.personal().sucursalId());
        assertTrue(e.personal().activo());
    }

    @Test
    void sinCuentaNiPersonalYEnCualquierRuta() throws Exception {
        CuentasApp.Estado e = CuentasApp.leer(json.readTree("{\"correo\":null,\"es_ruta\":false,\"personal\":null}"));
        assertNull(e.correo());
        assertFalse(e.esRuta());
        assertNull(e.personal());

        CuentasApp.Estado conRuta = CuentasApp.leer(json.readTree(
                "{\"correo\":null,\"es_ruta\":false,\"personal\":{\"rol\":\"ALMACEN\",\"sucursal_id\":null,\"activo\":false}}"));
        assertNull(conRuta.personal().sucursalId());
        assertFalse(conRuta.personal().activo());
    }
}
