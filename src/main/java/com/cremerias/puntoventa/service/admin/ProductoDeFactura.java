package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Busqueda;
import com.cremerias.puntoventa.util.FacturaXml.Concepto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Qué producto del catálogo es cada renglón de la factura de un proveedor. Solo se da por bueno lo que no deja
 * duda (su código de barras o el mismo nombre): equivocarse aquí metería mercancía y costos al producto que no es.
 *
 * @param presentacion en la que viene, o null si es la unidad del producto
 * @param cantidad     null si no es seguro que la factura cuente en esa presentación: se escribe a mano
 */
public record ProductoDeFactura(ProductoCatalogo producto, Presentacion presentacion, BigDecimal cantidad,
                                Long costoCentavos, Long importeCentavos) {

    /** El que tiene ese código de barras o, si no, el único con las mismas palabras en su nombre. */
    public static Optional<ProductoDeFactura> encontrar(Concepto c, List<ProductoCatalogo> productos) {
        if (c.codigo() != null) {
            for (ProductoCatalogo p : productos) {
                for (Presentacion pr : activas(p)) {
                    if (c.codigo().equalsIgnoreCase(pr.codigoBarras())) {
                        // Hay quien factura la caja con el código de la pieza: 5 cajas no son 5 piezas.
                        if (suelta(pr) && enCajas(c)) {
                            return Optional.of(de(c, p));
                        }
                        return Optional.of(con(c, p, activas(p).size() > 1 || !suelta(pr) ? pr : null));
                    }
                }
            }
        }
        if (c.descripcion() == null) {
            return Optional.empty();
        }
        List<ProductoCatalogo> iguales = productos.stream().filter(p -> mismoNombre(p.nombre(), c.descripcion())).toList();
        return iguales.size() == 1 ? Optional.of(de(c, iguales.getFirst())) : Optional.empty();
    }

    /** El renglón con el producto que se eligió, en la presentación que diga su unidad (pieza, kilo o caja). */
    public static ProductoDeFactura de(Concepto c, ProductoCatalogo p) {
        List<Presentacion> activas = activas(p);
        String u = c.unidad() == null ? "" : Busqueda.normalizar(c.unidad());
        boolean kilo = u.equals("kgm") || u.startsWith("kg") || u.startsWith("kilo");
        boolean pieza = u.equals("h87") || u.equals("ea") || u.startsWith("pz") || u.startsWith("pieza");
        if (activas.size() <= 1) {
            // Solo se vende empacado (paquete de 400 g, caja de 12): lo facturado son paquetes, no kilos ni piezas sueltas.
            if (!activas.isEmpty() && !suelta(activas.getFirst())
                    && (p.unidad() == Unidad.KG ? pieza : !pieza && !kilo)) {
                return con(c, p, activas.getFirst());
            }
            boolean coincide = p.unidad() == Unidad.KG ? kilo : pieza;
            return coincide ? con(c, p, null) : new ProductoDeFactura(p, null, null, null, null);
        }
        List<Presentacion> posibles = activas.stream().filter(pr -> kilo ? pr.granel()
                : pieza ? !pr.granel() && pr.factor().compareTo(BigDecimal.ONE) == 0
                : !pr.granel() && pr.factor().compareTo(BigDecimal.ONE) > 0).toList();
        if (posibles.size() == 1) {
            return con(c, p, posibles.getFirst());
        }
        return new ProductoDeFactura(p, activas.contains(p.principal()) ? p.principal() : activas.getFirst(), null, null, null);
    }

    private static ProductoDeFactura con(Concepto c, ProductoCatalogo p, Presentacion pr) {
        boolean porPeso = p.unidad() == Unidad.KG && (pr == null || pr.granel());
        BigDecimal cantidad = c.cantidad();
        boolean sirve = cantidad != null && cantidad.signum() > 0
                && cantidad.stripTrailingZeros().scale() <= (porPeso ? 3 : 0);
        return new ProductoDeFactura(p, pr, sirve ? cantidad : null, sirve ? c.costoCentavos() : null,
                sirve ? c.importeCentavos() : null);
    }

    /** Se cuenta en la misma unidad que las existencias: a granel, o de una en una. */
    private static boolean suelta(Presentacion pr) {
        return pr.granel() || pr.factor().compareTo(BigDecimal.ONE) == 0;
    }

    private static boolean enCajas(Concepto c) {
        String u = c.unidad() == null ? "" : Busqueda.normalizar(c.unidad());
        return u.equals("xbx") || u.equals("xct") || u.equals("xpk") || u.equals("cj") || u.startsWith("caja")
                || u.startsWith("paq");
    }

    private static boolean mismoNombre(String uno, String otro) {
        return Busqueda.de(uno).en(otro) && Busqueda.de(otro).en(uno);
    }

    private static List<Presentacion> activas(ProductoCatalogo p) {
        return p.presentaciones().stream().filter(Presentacion::activo).toList();
    }

    /** Con qué se recuerda qué producto es, para no volver a preguntarlo con la siguiente factura. */
    public static String huella(String rfc, Concepto c) {
        return ((rfc == null ? "" : rfc) + "|" + Busqueda.normalizar(c.codigo() != null ? c.codigo() : c.descripcion()))
                .toLowerCase(Locale.ROOT);
    }
}
