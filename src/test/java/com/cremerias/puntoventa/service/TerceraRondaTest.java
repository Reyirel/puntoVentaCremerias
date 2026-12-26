package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Usuario;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cambiar gente y sucursales sin dejar cosas a medias. */
class TerceraRondaTest extends EscenarioBase {

    private Sucursal nueva(String codigo) {
        admin.sucursales().guardar(null, codigo, "Sucursal " + codigo, null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> s.codigo().equals(codigo)).findFirst().orElseThrow();
    }

    @Test
    void noSeCambiaDeSucursalConLaCajaAbierta() {
        Sucursal otra = nueva("NORTE");
        Usuario u = cajero.usuario();
        Turno turno = caja.abrir(cajero, 0);
        assertThrows(IllegalStateException.class, () -> admin.usuarios().editar(u, u.nombreCompleto(), u.usuario(),
                Rol.CAJERO, otra.id(), administrador));
        assertDoesNotThrow(() -> admin.usuarios().editar(u, "Otro nombre", u.usuario(), Rol.CAJERO, matriz.id(), administrador));
        caja.cerrar(turno, 0, null, administrador);
        assertDoesNotThrow(() -> admin.usuarios().editar(u, "Otro nombre", u.usuario(), Rol.CAJERO, otra.id(), administrador));
    }

    @Test
    void aUnaSucursalDeshabilitadaSoloEntraElAdministrador() {
        admin.sucursales().cambiarActivo(matriz, false, administrador);
        var r = assertInstanceOf(ResultadoLogin.Rechazado.class, auth.iniciarSesion("cajero", "cajero123".toCharArray(),
                com.cremerias.puntoventa.model.ModoConexion.OFFLINE));
        assertTrue(r.mensaje().contains("deshabilitada"));
        entrar("admin", "admin123");
        admin.sucursales().cambiarActivo(matriz, true, administrador);
        entrar("cajero", "cajero123");
    }

    @Test
    void alEliminarSeCierranSusPedidosYSuCodigoSigueOcupado() {
        Sucursal otra = nueva("NORTE");
        String producto = catalogoAdmin("Leche entera 1 L").id();
        for (String sucursal : new String[]{otra.id(), matriz.id()}) {
            db.enTransaccion(c -> {
                c.createStatement().execute("INSERT INTO ordenes_reabastecimiento (id, folio, sucursal_id, producto_id, "
                        + "existencia, minimo, maximo, cantidad_sugerida, creado_en) VALUES ('" + sucursal + "', 'P-" + sucursal
                        + "', '" + sucursal + "', '" + producto + "', 0, 1, 5, 5, '2026-01-01T00:00:00.000Z')");
                return null;
            });
        }
        admin.sucursales().eliminar(otra, administrador);
        assertEquals("RECHAZADA", consultar("SELECT estado FROM ordenes_reabastecimiento WHERE id = '" + otra.id() + "'"));
        assertEquals("PENDIENTE", consultar("SELECT estado FROM ordenes_reabastecimiento WHERE id = '" + matriz.id() + "'"));
        admin.productos().eliminar(catalogoAdmin("Leche entera 1 L"), administrador);
        assertEquals(0, admin.ordenes().contarPendientes());
        assertTrue(admin.sucursales().codigosUsados().contains("NORTE"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> nueva("NORTE")).getMessage().contains("se eliminó"));
    }

    @Test
    void elHorarioSePuedeQuitar() {
        Usuario u = cajero.usuario();
        // Hoy descansa y los demás días trabaja: no puede entrar.
        var hoy = java.time.LocalDate.now().getDayOfWeek();
        auth.accesos().guardarHorario(u, java.util.Arrays.stream(java.time.DayOfWeek.values()).map(dia -> dia == hoy
                ? HorarioDia.descanso(dia) : new HorarioDia(dia, true, java.time.LocalTime.of(9, 0),
                java.time.LocalTime.of(18, 0), null, null)).toList(), administrador);
        assertInstanceOf(ResultadoLogin.Rechazado.class, auth.iniciarSesion("cajero", "cajero123".toCharArray(),
                com.cremerias.puntoventa.model.ModoConexion.OFFLINE));
        auth.accesos().guardarHorario(u, java.util.Arrays.stream(java.time.DayOfWeek.values())
                .map(HorarioDia::descanso).toList(), administrador);
        entrar("cajero", "cajero123");
        assertTrue(admin.usuarios().listar().stream().noneMatch(f -> f.usuario().id().equals(u.id()) && f.tieneHorario()));
    }

    @Test
    void elIntentoEnSuDescansoSoloCuentaEseDia() {
        Usuario u = cajero.usuario();
        auth.accesos().guardarHorario(u, java.util.Arrays.stream(java.time.DayOfWeek.values()).map(dia ->
                new HorarioDia(dia, true, java.time.LocalTime.MIN, java.time.LocalTime.of(23, 59), null, null)).toList(),
                administrador);
        bloqueo("b1", u.id(), "DIA_SIN_HORARIO");
        entrar("cajero", "cajero123");
        assertEquals(0, auth.accesos().contarPendientes());
        bloqueo("b2", u.id(), "SALIDA_ANTICIPADA");
        assertInstanceOf(ResultadoLogin.Rechazado.class, auth.iniciarSesion("cajero", "cajero123".toCharArray(),
                com.cremerias.puntoventa.model.ModoConexion.OFFLINE));
    }

    private void bloqueo(String id, String usuarioId, String motivo) {
        String ayer = com.cremerias.puntoventa.util.Tiempo.formatear(java.time.Instant.now().minus(java.time.Duration.ofDays(1)));
        db.enTransaccion(c -> {
            c.createStatement().execute("INSERT INTO bloqueos_acceso (id, folio, usuario_id, motivo, fecha) VALUES ('"
                    + id + "', '" + id + "', '" + usuarioId + "', '" + motivo + "', '" + ayer + "')");
            return null;
        });
    }
}
