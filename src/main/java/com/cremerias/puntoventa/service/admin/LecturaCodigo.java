package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;

import com.cremerias.puntoventa.util.CodigoBarras;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lo que se leyó con el escáner (o se tecleó) al armar un surtido, por ejemplo la carga de un camión.
 *
 * <ul>
 *   <li>Código de barras de una presentación: suma esa presentación (una caja de 12 son 12 piezas).</li>
 *   <li>Clave o código de inventario del producto: suma una unidad de su presentación principal.</li>
 *   <li>{@code 3*código} suma tres, como en la caja.</li>
 *   <li>Una presentación a granel (por peso) no trae cantidad: hay que pesar.</li>
 * </ul>
 */
public final class LecturaCodigo {

    /** También «12(código»: un lector con teclado en español escribe «(» donde el código dice «*». */
    private static final Pattern MULTIPLICADOR = Pattern.compile("^(\\d{1,4}(?:[.,]\\d{1,3})?)\\s*[*(]\\s*(.*)$");

    /**
     * @param cantidadBase cuánto se suma en la unidad base del producto; nulo si hay que pesar
     */
    public record Lectura(ProductoCatalogo producto, Presentacion presentacion, BigDecimal cantidadBase) {

        public boolean pidePeso() {
            return cantidadBase == null;
        }
    }

    private LecturaCodigo() {
    }

    /** Al recibir o surtir: lo deshabilitado no se reconoce; lo de una temporada que viene, sí. */
    public static Optional<Lectura> interpretar(String texto, List<ProductoCatalogo> productos) {
        return buscar(texto, productos.stream().filter(ProductoCatalogo::sePuedeSurtir).toList());
    }

    /** Al contar: también lo deshabilitado que quedó en el estante, si ningún activo tiene ese código. */
    public static Optional<Lectura> interpretarAlContar(String texto, List<ProductoCatalogo> productos) {
        return interpretar(texto, productos).or(() -> buscar(texto, productos));
    }

    private static Optional<Lectura> buscar(String texto, List<ProductoCatalogo> productos) {
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        String codigo = texto.strip();
        BigDecimal veces = BigDecimal.ONE;
        Matcher m = MULTIPLICADOR.matcher(codigo);
        if (m.matches()) {
            veces = new BigDecimal(m.group(1).replace(',', '.'));
            codigo = m.group(2).strip();
            if (veces.signum() <= 0 || codigo.isEmpty()) {
                return Optional.empty();
            }
        }

        for (ProductoCatalogo p : productos) {
            for (Presentacion pr : p.presentaciones()) {
                if (pr.activo() && pr.codigoBarras() != null && pr.codigoBarras().strip().equals(codigo)) {
                    return lectura(p, pr, veces);
                }
            }
        }
        // Primero la clave en todos y luego el código de inventario: el mismo orden que la caja.
        for (java.util.function.Function<ProductoCatalogo, String> campo : List.<java.util.function.Function<ProductoCatalogo, String>>of(
                ProductoCatalogo::clave, ProductoCatalogo::codigoInventario)) {
            for (ProductoCatalogo p : productos) {
                if (igual(campo.apply(p), codigo)) {
                    return lectura(p, p.principal(), veces);
                }
            }
        }
        // Etiqueta de la báscula: trae la clave del producto y su peso, igual que en la caja.
        Optional<CodigoBarras.EtiquetaBascula> etiqueta = CodigoBarras.leerEtiquetaBascula(codigo);
        if (etiqueta.isPresent()) {
            for (ProductoCatalogo p : productos) {
                if (p.unidad() == Unidad.KG && p.clave() != null
                        && p.clave().strip().replaceFirst("^0+(?=.)", "").equals(etiqueta.get().plu())) {
                    return Optional.of(new Lectura(p, p.presentaciones().stream()
                            .filter(pr -> pr.activo() && pr.granel()).findFirst().orElse(null),
                            etiqueta.get().kilos().multiply(veces).setScale(3, RoundingMode.HALF_UP)));
                }
            }
        }
        return Optional.empty();
    }

    /** Vacío si no salen piezas completas («1.5*» de una leche): redondear anotaba lo que nadie dijo. */
    private static Optional<Lectura> lectura(ProductoCatalogo p, Presentacion pr, BigDecimal veces) {
        if (pr == null ? p.unidad() == Unidad.KG : pr.granel()) {
            return Optional.of(new Lectura(p, pr, null));
        }
        BigDecimal base = pr == null ? veces : veces.multiply(pr.factor());
        if (p.unidad() != Unidad.KG && base.stripTrailingZeros().scale() > 0) {
            return Optional.empty();
        }
        // Los kilos (una pieza de queso de 0.400 kg) llevan 3 decimales.
        return Optional.of(new Lectura(p, pr, base.setScale(p.unidad() == Unidad.KG ? 3 : 0, RoundingMode.HALF_UP)));
    }

    private static boolean igual(String a, String b) {
        return a != null && !a.isBlank() && a.strip().equalsIgnoreCase(b);
    }
}
