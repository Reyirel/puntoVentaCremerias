package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.util.Busqueda;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * La misma marca o categoría escrita de dos formas («LALA» y «Lala», «Queso» y «Quesos»): parte las listas y los
 * reportes en dos. Solo cuentan las diferencias de mayúsculas, acentos, espacios, signos y plural: dos marcas de
 * verdad distintas no se proponen.
 */
public record EscritosDosFormas(boolean esMarca, List<Forma> formas) {

    public record Forma(String texto, List<ProductoCatalogo> productos) {
    }

    /** La que más productos usan. */
    public Forma principal() {
        return formas.getFirst();
    }

    /** Los productos que cambian si se deja escrito de la forma {@code texto}. */
    public List<ProductoCatalogo> cambian(String texto) {
        return formas.stream().filter(f -> !f.texto().equals(texto)).flatMap(f -> f.productos().stream()).toList();
    }

    public static List<EscritosDosFormas> buscar(List<ProductoCatalogo> productos) {
        List<EscritosDosFormas> lista = new ArrayList<>(de(true, productos, ProductoCatalogo::marca));
        lista.addAll(de(false, productos, ProductoCatalogo::categoria));
        return lista;
    }

    private static List<EscritosDosFormas> de(boolean marca, List<ProductoCatalogo> productos,
                                             Function<ProductoCatalogo, String> dato) {
        Map<String, Map<String, List<ProductoCatalogo>>> grupos = new LinkedHashMap<>();
        for (ProductoCatalogo p : productos) {
            String texto = dato.apply(p);
            if (texto != null && !texto.isBlank()) {
                grupos.computeIfAbsent(raiz(texto), k -> new LinkedHashMap<>())
                        .computeIfAbsent(texto, k -> new ArrayList<>()).add(p);
            }
        }
        return grupos.values().stream().filter(g -> g.size() > 1)
                .map(g -> new EscritosDosFormas(marca, g.entrySet().stream().map(e -> new Forma(e.getKey(), e.getValue()))
                        .sorted((x, y) -> Integer.compare(y.productos().size(), x.productos().size())).toList())).toList();
    }

    static String raiz(String texto) {
        return java.util.Arrays.stream(Busqueda.normalizar(texto).split("[^a-z0-9]+"))
                .map(p -> p.length() > 4 && p.endsWith("s") ? p.substring(0, p.length() - 1) : p)
                .collect(Collectors.joining());
    }
}
