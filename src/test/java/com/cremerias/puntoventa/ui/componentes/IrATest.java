package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** «Ir a…» encuentra las pantallas con las palabras de la gente, no solo con el nombre del menú. */
class IrATest {

    private static final Pattern OPCION = Pattern.compile(
            "\\bopcion\\(\"([a-z-]+)\", \"([^\"]+)\", \"[^\"]+\", \\w+::new,\\s*\"([^\"]+)\"\\)");

    private static final Pattern JUNTO = Pattern.compile(
            "\\bjunto\\(\"[a-z-]+\", \"([a-z-]+)\", \"([^\"]+)\", \\w+::new,\\s*\"([^\"]+)\"");
    private static final Pattern ATAJO = Pattern.compile("\\batajo\\(\"([^\"]+)\", \"([a-z#-]+)\"\\)");

    /** Las opciones y los atajos reales del menú del administrador, leídos de su código. */
    private static List<MenuLateral.Destino> menuDelAdministrador() throws IOException {
        String codigo = Files.readString(Path.of(
                "src/main/java/com/cremerias/puntoventa/ui/admin/AdminController.java"));
        List<MenuLateral.Destino> destinos = new ArrayList<>();
        Matcher m = OPCION.matcher(codigo);
        while (m.find()) {
            destinos.add(new MenuLateral.Destino(m.group(1), m.group(2), "", "", "", m.group(3), () -> { }));
        }
        // Las pantallas que son pestañas de una opción también se encuentran.
        Matcher j = JUNTO.matcher(codigo);
        while (j.find()) {
            destinos.add(new MenuLateral.Destino(j.group(1), j.group(2), "", "", "", j.group(3), () -> { }));
        }
        assertTrue(destinos.size() >= 20, "se leyeron las opciones del menú: " + destinos.size());
        Matcher atajo = ATAJO.matcher(codigo);
        while (atajo.find()) {
            destinos.add(new MenuLateral.Destino(atajo.group(2), atajo.group(1), "", "", "", "", () -> { }));
        }
        return destinos;
    }

    private static String primera(List<MenuLateral.Destino> menu, String texto) {
        List<IrA.Resultado> r = IrA.buscar(menu, texto);
        return r.isEmpty() ? "(nada)" : r.getFirst().destino().clave();
    }

    @Test
    void lasPalabrasDeLaGenteLlevanALaPantallaCorrecta() throws IOException {
        List<MenuLateral.Destino> menu = menuDelAdministrador();
        assertEquals("usuarios", primera(menu, "rol"));
        assertEquals("usuarios", primera(menu, "contraseña"));
        assertEquals("productos-sucursal", primera(menu, "existencias"));
        assertEquals("precios", primera(menu, "ganancia"));
        assertEquals("ajustes", primera(menu, "merma"));
        assertEquals("sucursales", primera(menu, "tienda"));
        assertEquals("indicadores", primera(menu, "metas"));
    }

    @Test
    void loQueSeQuiereHacerSeAbreDirecto() throws IOException {
        List<MenuLateral.Destino> menu = menuDelAdministrador();
        assertEquals("productos-sucursal#asignar", primera(menu, "que vende"));
        assertEquals("productos-sucursal#limites", primera(menu, "maximos"));
        assertEquals("compras#proveedores", primera(menu, "proveedor"));
        assertEquals("usuarios#nuevo", primera(menu, "nuevo usuario"));
        assertEquals(List.of("sucursales#nueva", "usuarios#nuevo", "productos#nuevo", "compras#nueva", "surtidos#nuevo"),
                IrA.buscar(menu, "nuev").stream().map(r -> r.destino().clave()).filter(c -> c.contains("#")).toList());
    }

    @Test
    void elNombreDelMenuVaPrimeroYSeDicePorQueSaleLoDemas() throws IOException {
        List<IrA.Resultado> r = IrA.buscar(menuDelAdministrador(), "surt");
        assertEquals("surtidos", r.getFirst().destino().clave());
        assertNull(r.getFirst().palabra(), "se encontró por su nombre");
        assertTrue(r.stream().anyMatch(x -> x.destino().clave().equals("ordenes") && "por surtir".equals(x.palabra())),
                "las órdenes salen por «por surtir»: " + r);
    }

    @Test
    void sinTextoSalenTodasYConUnaPalabraDesconocidaNinguna() throws IOException {
        List<MenuLateral.Destino> menu = menuDelAdministrador();
        assertEquals(menu.size(), IrA.buscar(menu, "  ").size());
        assertEquals(List.of(), IrA.buscar(menu, "zapatería"));
    }

    @Test
    void tambienEncuentraProductosYPersonasYDicePorQueDato() throws IOException {
        List<MenuLateral.Destino> menu = menuDelAdministrador();
        List<MenuLateral.Destino> registros = List.of(
                registro("productos#ver:1", "Queso Oaxaca", "Marca Lala,Código 7501055300075"),
                registro("usuarios#ver:2", "Ana Quezada", "Usuario aquezada"));
        List<IrA.Resultado> porNombre = IrA.buscar(menu, registros, "oaxaca queso");
        assertEquals("productos#ver:1", porNombre.getLast().destino().clave());
        assertNull(porNombre.getLast().palabra());
        assertEquals("Código 7501055300075", IrA.buscar(menu, registros, "7501055").getLast().palabra());
        assertEquals("usuarios#ver:2", IrA.buscar(menu, registros, "quezada").getLast().destino().clave());
        assertEquals(IrA.buscar(menu, "q").size(), IrA.buscar(menu, registros, "q").size(), "con una letra, solo secciones");
        assertEquals("productos", IrA.buscar(menu, registros, "produ").getFirst().destino().clave());
    }

    private static MenuLateral.Destino registro(String clave, String nombre, String datos) {
        return new MenuLateral.Destino(clave, nombre, "", "", "", datos, () -> { });
    }
}
