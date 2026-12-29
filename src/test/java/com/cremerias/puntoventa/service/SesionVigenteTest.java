package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.service.CajaService.TipoMovimiento;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.service.admin.AlertaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Maestro 3.2: los permisos se validan también en los servicios. Quien se dio de baja ya no guarda nada, aunque siga dentro. */
class SesionVigenteTest extends EscenarioBase {

    /** Lo que sí se puede sin seguir activo, y por qué. */
    private static final Set<String> SIN_REVISAR = Set.of(
            "DevolucionService.ligarCambio"); // la venta y la devolución ya se guardaron; esto solo las une

    private void ponerActivo(String id, boolean activo) {
        db.con(c -> {
            try (var ps = c.prepareStatement("UPDATE usuarios SET activo = ? WHERE id = ?")) {
                ps.setBoolean(1, activo);
                ps.setString(2, id);
                return ps.executeUpdate();
            }
        });
    }

    private long movimientos() {
        return db.con(c -> {
            try (var st = c.createStatement(); var rs = st.executeQuery("SELECT (SELECT COUNT(*) FROM bitacora)"
                    + " + (SELECT COUNT(*) FROM movimientos_caja)")) {
                rs.next();
                return rs.getLong(1);
            }
        });
    }

    private static void rechaza(String pedazo, Executable accion) {
        String mensaje = assertThrows(IllegalStateException.class, accion).getMessage();
        assertTrue(mensaje.contains(pedazo), mensaje);
    }

    @Test
    void elAdministradorDadoDeBajaYaNoCambiaNadaAunqueSigaDentro() {
        var leche = catalogoAdmin("Leche entera 1 L");
        ponerActivo(administrador.id(), false);
        long antes = movimientos();
        rechaza("ya no está activo", () -> admin.productos().cambiarActivo(leche, false, administrador));
        rechaza("ya no está activo", () -> admin.alertas().guardarApagados(Set.of(AlertaService.Aviso.SIN_VENTA), administrador));
        rechaza("ya no está activo", () -> admin.alertas().guardarDiasSinVenta(matriz, 9, administrador));
        rechaza("ya no está activo", () -> admin.sucursales().cambiarActivo(matriz, false, administrador));
        rechaza("ya no está activo", () -> admin.caducidades().pedirSiempre(administrador, leche.id(), true));
        assertEquals(antes, movimientos());
        assertTrue(catalogoAdmin("Leche entera 1 L").activo());

        ponerActivo(administrador.id(), true);
        admin.alertas().guardarDiasSinVenta(matriz, 9, administrador);
        assertEquals(9, admin.alertas().diasSinVenta(matriz.id()));
    }

    @Test
    void deBajaTampocoCambiaPreciosNiCategorias() {
        var leche = catalogoAdmin("Leche entera 1 L");
        var precio = java.util.Map.of(leche.presentaciones().getFirst().id(), 9_900L);
        String categoria = leche.categoria();
        ponerActivo(administrador.id(), false);
        long antes = movimientos();
        rechaza("ya no está activo", () -> admin.precioEnTienda().cambiar(leche, List.of(matriz), precio, "Subió", administrador));
        rechaza("ya no está activo", () -> admin.productos().ponerCategoria(List.of(leche), "Otra", administrador));
        assertEquals(antes, movimientos());
        assertEquals(categoria, catalogoAdmin("Leche entera 1 L").categoria());
        ponerActivo(administrador.id(), true);
        assertEquals(1, admin.precioEnTienda().cambiar(leche, List.of(matriz), precio, "Subió", administrador).size());
    }

    @Test
    void deBajaCierraSuTurnoPeroNoElDeOtraPersona() {
        Turno turno = caja.abrir(cajero, 50_000);
        ponerActivo(administrador.id(), false);
        rechaza("ya no está activo", () -> caja.cerrar(turno, 50_000, null, administrador));
        ponerActivo(cajero.usuario().id(), false);
        caja.cerrar(turno, 50_000, null, cajero.usuario()); // es entregar su dinero
        assertTrue(caja.abiertoPorId(turno.id()).isEmpty());
    }

    @Test
    void quienYaNoEstaActivoTampocoAutoriza() {
        Turno turno = caja.abrir(cajero, 50_000);
        ponerActivo(supervisor.id(), false);
        rechaza("Quien autorizó", () -> caja.registrarMovimiento(turno, TipoMovimiento.RETIRO, 1_000, "Hielo",
                cajero.usuario(), supervisor));
        assertEquals(50_000, caja.resumen(turno).efectivoEsperado());
    }

    @Test
    void todoLoQueGuardaRevisaSiLaPersonaSigueActiva() throws Exception {
        Pattern metodo = Pattern.compile("\\n    (?:public|private|static|protected|[A-Z<])[^\\n;={]*?(\\w+)\\([^{;]*?\\)[^{;]*\\{\\n(?!    \\})(.*?)\\n    \\}\\n",
                Pattern.DOTALL);
        List<String> olvidados = new ArrayList<>();
        int revisados = 0;
        try (var archivos = Files.walk(Path.of("src/main/java/com/cremerias/puntoventa/service"))) {
            for (Path p : archivos.filter(x -> x.toString().endsWith("Service.java")).toList()) {
                String clase = p.getFileName().toString().replace(".java", "");
                var m = metodo.matcher(Files.readString(p).replace("\r\n", "\n"));
                while (m.find()) {
                    String firma = m.group().substring(0, m.group().indexOf('{'));
                    if (!m.group(2).contains("database.enTransaccion") || !firma.contains("Usuario ") && !firma.contains("Sesion ")
                            || clase.equals("AuthService")) {
                        continue;
                    }
                    revisados++;
                    if (!m.group(2).contains("exigirVigente(") && !SIN_REVISAR.contains(clase + "." + m.group(1))) {
                        olvidados.add(clase + "." + m.group(1));
                    }
                }
            }
        }
        assertTrue(revisados > 70, "revisados: " + revisados);
        assertEquals(List.of(), olvidados, "Falta Permisos.exigirVigente(c, quien) al guardar");
    }
}
