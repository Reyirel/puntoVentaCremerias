package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.PuestaEnMarchaService;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Texto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Qué sigue después de cada paso: un aviso corto con el botón que lleva a hacerlo. Es el mismo orden de
 * {@link PrimerosPasos}: sucursal, personal, productos, decir dónde se venden, comprar y surtir.
 */
final class SiguientePaso {

    private SiguientePaso() {
    }

    static void trasSucursal(AdminContexto a, Sucursal s) {
        a.avisos().conAccion("Listo. Siguiente paso: da de alta a quien supervisa " + s.nombre() + ": recibe la mercancía y autoriza en la caja.", "Nuevo usuario",
                () -> a.irA().accept("usuarios#nuevo:" + s.id()));
    }

    /**
     * Después de dar de alta a alguien: la sucursal que siga sin personal o, si no falta ninguna, los productos.
     *
     * @param rutina lo que se sugiere cuando el negocio ya está en marcha
     */
    static void trasUsuario(AdminContexto a, Runnable rutina) {
        Cargador.ejecutar(() -> a.admin().puestaEnMarcha().revisar(), estado -> {
            if (!estado.sinPersonal().isEmpty()) {
                trasSucursal(a, estado.sinPersonal().getFirst());
            } else if (!estado.productos()) {
                a.avisos().conAccion("Listo. Siguiente paso: da de alta los productos que vendes.", "Nuevo producto",
                        () -> a.irA().accept("productos#nuevo"));
            } else if (estado.compra() && !estado.sinSurtir().isEmpty()) {
                Sucursal s = estado.sinSurtir().getFirst();
                a.avisos().conAccion("Listo. Siguiente paso: mándale su mercancía a " + s.nombre() + ".", "Surtir ahora",
                        () -> DialogoSurtido.paraSucursal(a, s, () -> { }));
            } else {
                rutina.run();
            }
        }, e -> rutina.run());
    }

    /** Después de crear uno solo se pregunta directo ({@link DialogoDondeSeVende#recienCreado}). */
    static void trasVariosProductos(AdminContexto a, int cuantos, Runnable alTerminar) {
        a.avisos().conAccion("Listo. Siguiente paso: di en qué sucursales se " + (cuantos == 1 ? "vende el producto que agregaste."
                : "venden los " + cuantos + " productos que agregaste."), "Agregar productos a una tienda",
                () -> DialogoAsignar.mostrar(a, null, alTerminar));
    }

    /** @param hayEnAlmacen ya hay algo de lo asignado en el almacén, así que se puede surtir de una vez */
    static void trasAsignar(AdminContexto a, Sucursal s, boolean hayEnAlmacen, Runnable alTerminar) {
        if (hayEnAlmacen) {
            a.avisos().conAccion("Listo. Siguiente paso: súrtele a " + s.nombre() + " lo que ya tienes en el almacén.",
                    "Surtir ahora", () -> DialogoSurtido.paraSucursal(a, s, alTerminar));
        } else {
            a.avisos().conAccion("Listo. Siguiente paso: registra la compra de estos productos. Así entran al almacén y ya "
                    + "los puedes surtir.", "Nueva compra", () -> DialogoCompra.abrir(a, alTerminar));
        }
    }

    static void trasDecirDondeSeVende(AdminContexto a, ProductoCatalogo p, List<Sucursal> nuevas, BigDecimal enAlmacen,
                                      int ordenes, Runnable alTerminar) {
        if (nuevas.isEmpty() && ordenes == 0) {
            return; // solo se cambió un mínimo o un máximo: no sigue nada
        }
        if (enAlmacen.signum() <= 0) {
            a.avisos().conAccion("Listo. Siguiente paso: registra la compra de " + p.nombre() + ". Así entra al almacén con su "
                    + "costo y ya lo puedes surtir.", "Nueva compra", () -> DialogoCompra.abrir(a, p, alTerminar));
        } else if (ordenes > 0) {
            a.avisos().conAccion("Listo. Siguiente paso: surte " + (ordenes == 1 ? "el pedido que se hizo."
                    : "los " + ordenes + " pedidos que se hicieron."), "Ver pedidos",
                    () -> a.irA().accept("ordenes"));
        } else if (nuevas.size() == 1) {
            trasAsignar(a, nuevas.getFirst(), true, alTerminar);
        } else {
            a.avisos().conAccion("Listo. Siguiente paso: súrtelo a cada sucursal.", "Ir a Surtir",
                    () -> a.irA().accept("surtidos"));
        }
    }

    /** Con su primera mercancía la sucursal ya puede vender: se dice, o se sigue con la que falta. */
    static void trasPrimerSurtido(AdminContexto a, Sucursal s, Runnable alTerminar) {
        Cargador.ejecutar(() -> a.admin().puestaEnMarcha().revisar(), e -> {
            if (!e.sinSurtir().isEmpty()) {
                Sucursal otra = e.sinSurtir().getFirst();
                a.avisos().conAccion("Ya le mandaste a " + s.nombre() + ". Sigue " + otra.nombre() + ".", "Surtir ahora",
                        () -> DialogoSurtido.paraSucursal(a, otra, alTerminar));
            } else {
                a.avisos().exito("La mercancía va en camino a " + s.nombre()
                        + ". Cuando quien supervisa la reciba en «Recepción», ya se puede vender.");
            }
        }, e -> { });
    }

    /** Lo que hay que saber de una compra recién registrada para decir qué sigue. */
    private record Comprado(long ordenes, List<ProductoCatalogo> sinSucursal, PuestaEnMarchaService.Estado estado) {
    }

    /**
     * Lo comprado casi siempre es para surtirlo: se dice qué falta para poder hacerlo (el margen, que sale una
     * sola vez, o en qué sucursal se vende) o qué sucursal lo espera.
     */
    static void trasCompra(AdminContexto a, java.util.Map<String, BigDecimal> comprado) {
        Set<String> productos = comprado.keySet();
        Cargador.ejecutar(() -> {
            long ordenes = a.admin().ordenes().pendientes().stream()
                    .filter(o -> productos.contains(o.productoId())).count();
            Set<String> sinSucursal = a.admin().limites().sinSucursal();
            sinSucursal.retainAll(productos);
            return new Comprado(ordenes, sinSucursal.isEmpty() ? List.of() : a.admin().productos().listar().stream()
                    .filter(p -> sinSucursal.contains(p.id())).toList(), a.admin().puestaEnMarcha().revisar());
        }, c -> {
            if (!c.estado().precios()) {
                a.avisos().conAccion("Listo. Siguiente paso: pon cuánto le ganas. Es una sola vez y de ahí sale el precio de venta.",
                        "Poner ganancia", () -> DialogoMargen.mostrar(a, () -> trasCompra(a, comprado)));
                return;
            }
            if (c.ordenes() > 0) {
                a.avisos().conAccion("Listo. Siguiente paso: " + Texto.plural(c.ordenes(), "pedido esperaba",
                        "pedidos esperaban") + " esta mercancía. Ya se " + (c.ordenes() == 1 ? "puede" : "pueden")
                        + " surtir.", "Ver pedidos", () -> a.irA().accept("ordenes"));
                return;
            }
            Runnable verSurtidos = () -> a.irA().accept("surtidos");
            Sucursal primera = c.estado().sinSurtir().isEmpty() ? null : c.estado().sinSurtir().getFirst();
            if (c.sinSucursal().size() == 1) {
                ProductoCatalogo p = c.sinSucursal().getFirst();
                a.avisos().conAccion("Listo. Siguiente paso: di en qué sucursales se vende " + p.nombre() + ".",
                        "Elegir sucursales", () -> DialogoDondeSeVende.mostrar(a, p, verSurtidos));
            } else if (!c.sinSucursal().isEmpty()) {
                a.avisos().conAccion("Listo. Siguiente paso: di en qué sucursales se venden los " + c.sinSucursal().size()
                        + " productos nuevos.", "Agregar productos a una tienda", () -> DialogoAsignar.mostrar(a, primera, verSurtidos));
            } else if (primera != null && c.estado().sinProductos().stream().anyMatch(s -> s.id().equals(primera.id()))) {
                a.avisos().conAccion("Listo. Siguiente paso: di qué productos va a vender " + primera.nombre() + ".",
                        "Agregar productos a una tienda", () -> DialogoAsignar.mostrar(a, primera, verSurtidos));
            } else if (primera != null) {
                a.avisos().conAccion("Listo. Siguiente paso: súrtele a " + primera.nombre() + ", que todavía no tiene mercancía.",
                        "Surtir ahora", () -> DialogoSurtido.paraSucursal(a, primera, verSurtidos));
            } else {
                // Rutina: lo comprado casi siempre se reparte; se ofrece ya puesto, sin buscarlo otra vez.
                a.avisos().conAccion("Listo, ya quedó la compra. ¿Ya lo vas a repartir? El surtido se abre con lo que compraste.",
                        "Surtir lo comprado", () -> DialogoSurtido.loComprado(a, comprado, verSurtidos));
            }
        }, e -> {
            // Es solo una sugerencia: la compra ya quedó registrada.
        });
    }
}
