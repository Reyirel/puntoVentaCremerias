package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Ids;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Da de alta muchos productos desde una hoja de Excel. Solo crea: lo que ya existe (por nombre, código o clave) se
 * salta y no se toca, así que subir dos veces el mismo archivo no repite ni cambia nada.
 */
public class SubirProductosService {

    /** Los títulos de la plantilla, en su orden. */
    public static final List<String> TITULOS = List.of("Nombre", "Se vende por", "Peso en gramos", "Merma en gramos",
            "Categoría", "Marca", "Código de barras", "Clave corta");
    /** Columnas que Excel debe guardar como texto para no quitarles los ceros de adelante. */
    public static final Set<Integer> COLUMNAS_DE_TEXTO = Set.of(6, 7);
    private static final String EJEMPLO = "ejemplo:";

    /** La plantilla con dos ejemplos, que al subirla no cuentan. */
    public static List<List<String>> plantilla() {
        return List.of(TITULOS,
                List.of("Ejemplo: Queso Oaxaca", "Kilo", "1000", "20", "Quesos", "La Vaquita", "", "101"),
                List.of("Ejemplo: Leche entera 1 L", "Pieza", "1030", "", "Lácteos", "Lala", "0075010203040", ""));
    }

    /** @param fila la que se ve en Excel */
    public record Nuevo(int fila, ProductoAdminService.Datos datos) {
    }

    public record Problema(int fila, String producto, String motivo) {
    }

    public record Revision(List<Nuevo> nuevos, List<String> yaEstaban, List<Problema> problemas) {
    }

    public record Resultado(int creados, List<Problema> problemas) {
    }

    private final ProductoAdminService productos;
    private final LimitesService limites;

    public SubirProductosService(ProductoAdminService productos, LimitesService limites) {
        this.productos = productos;
        this.limites = limites;
    }

    /** Lee las filas sin guardar nada: qué se crearía, qué ya está y qué hay que corregir. */
    public Revision revisar(List<List<String>> filas) {
        Map<String, Integer> donde = new HashMap<>();
        int inicio = 0;
        while (inicio < filas.size() && !donde.containsKey("nombre")) {
            donde.clear();
            List<String> fila = filas.get(inicio++);
            for (int i = 0; i < fila.size(); i++) {
                donde.putIfAbsent(llave(fila.get(i)), i);
            }
        }
        if (!donde.containsKey("nombre")) {
            throw new IllegalArgumentException("No encontré la columna «Nombre». Solo leo la primera hoja del archivo. Usa la plantilla: "
                    + "tiene los títulos que van.");
        }
        Map<String, String> usados = new HashMap<>(); // nombre, código o clave → producto que ya lo tiene
        for (ProductoCatalogo p : productos.listar()) {
            usados.put("n" + llave(p.nombre()), p.nombre());
            if (p.clave() != null) {
                usados.put("#" + p.clave().strip(), p.nombre());
            }
            if (p.codigoInventario() != null) {
                usados.put("#" + p.codigoInventario().strip(), p.nombre());
            }
            for (Presentacion pr : p.presentaciones()) {
                if (pr.codigoBarras() != null) {
                    usados.put("#" + pr.codigoBarras().strip(), p.nombre());
                }
            }
        }
        List<Nuevo> nuevos = new ArrayList<>();
        List<String> yaEstaban = new ArrayList<>();
        List<Problema> problemas = new ArrayList<>();
        Set<String> enElArchivo = new HashSet<>();
        for (int i = inicio; i < filas.size(); i++) {
            List<String> f = filas.get(i);
            if (f.stream().allMatch(String::isBlank)) {
                continue;
            }
            String nombre = dato(f, donde, "nombre");
            if (nombre.toLowerCase(Locale.ROOT).startsWith(EJEMPLO)) {
                continue;
            }
            if (nombre.isEmpty()) {
                problemas.add(new Problema(i + 1, "Sin nombre", "Falta el nombre."));
                continue;
            }
            if (usados.containsKey("n" + llave(nombre))) {
                yaEstaban.add(nombre);
                continue;
            }
            try {
                for (String columna : donde.keySet()) {
                    if (com.cremerias.puntoventa.util.LectorExcel.esError(dato(f, donde, columna))) {
                        throw new IllegalArgumentException("Una celda trae una fórmula con error («" + dato(f, donde, columna)
                                + "»). Escribe ahí el dato.");
                    }
                }
                String codigo = dato(f, donde, "codigo de barras").replace(" ", "");
                String clave = dato(f, donde, "clave corta");
                repetido(usados, "#" + codigo, codigo, "El código ");
                repetido(usados, "#" + clave, clave, "La clave ");
                if (!enElArchivo.add("n" + llave(nombre)) || !codigo.isEmpty() && !enElArchivo.add("#" + codigo)
                        || !clave.isEmpty() && !clave.equals(codigo) && !enElArchivo.add("#" + clave)) {
                    throw new IllegalArgumentException("Está repetido en este archivo (nombre, código o clave).");
                }
                ProductoAdminService.Datos datos = datos(f, donde, nombre, codigo, clave);
                ProductoAdminService.validar(datos);
                nuevos.add(new Nuevo(i + 1, datos));
            } catch (IllegalArgumentException e) {
                problemas.add(new Problema(i + 1, nombre, e.getMessage()));
            }
        }
        return new Revision(nuevos, yaEstaban, problemas);
    }

    /**
     * Crea los productos revisados y los deja en venta en esas sucursales, sin mínimo ni máximo. Si uno falla, los
     * demás sí quedan: se corrige y se sube otra vez el mismo archivo.
     */
    public Resultado crear(List<Nuevo> nuevos, List<Sucursal> sucursales, Usuario quien) {
        Permisos.exigirAdministrador(quien, "dar de alta productos");
        List<Problema> problemas = new ArrayList<>();
        Map<String, Nuevo> creados = new HashMap<>();
        for (Nuevo n : nuevos) {
            String id = Ids.nuevo();
            try {
                productos.guardar(n.datos(), id, quien);
                creados.put(id, n);
            } catch (IllegalArgumentException e) {
                problemas.add(new Problema(n.fila(), n.datos().nombre(), e.getMessage()));
            }
        }
        if (!sucursales.isEmpty() && !creados.isEmpty()) {
            List<LimitesService.Cambio> cambios = productos.listar().stream().filter(p -> creados.containsKey(p.id()))
                    .map(p -> new LimitesService.Cambio(p, BigDecimal.ZERO, BigDecimal.ZERO)).toList();
            for (Sucursal s : sucursales) {
                limites.guardar(s, cambios, quien);
            }
        }
        return new Resultado(creados.size(), problemas);
    }

    private static ProductoAdminService.Datos datos(List<String> f, Map<String, Integer> donde, String nombre,
                                                    String codigo, String clave) {
        Unidad unidad = switch (llave(dato(f, donde, "se vende por"))) {
            case "kilo", "kilos", "kg", "granel", "a granel", "peso" -> Unidad.KG;
            case "pieza", "piezas", "pza", "pzas", "pz" -> Unidad.PZA;
            case "" -> throw new IllegalArgumentException("Di si se vende por pieza o por kilo.");
            default -> throw new IllegalArgumentException("En «Se vende por» escribe Pieza o Kilo.");
        };
        BigDecimal peso = gramos(dato(f, donde, "peso en gramos"), "El peso");
        BigDecimal merma = gramos(dato(f, donde, "merma en gramos"), "La merma");
        boolean conMerma = merma != null && merma.signum() > 0;
        boolean kilo = unidad == Unidad.KG;
        Presentacion principal = new Presentacion(null, null, kilo ? "Kilo" : "Pieza", kilo, BigDecimal.ONE,
                codigo.isEmpty() ? null : codigo, true, true);
        return new ProductoAdminService.Datos(null, nombre, dato(f, donde, "categoria"), dato(f, donde, "marca"),
                clave.isEmpty() ? null : clave, null, unidad, conMerma, Disponibilidad.REGULAR, null, List.of(principal),
                List.of(), peso == null && kilo ? new BigDecimal("1000") : peso, conMerma ? merma : null, null);
    }

    private static BigDecimal gramos(String texto, String que) {
        String limpio = texto.toLowerCase(Locale.ROOT).replace("gramos", "").replaceAll("grs?$|g$", "").strip();
        if (limpio.isEmpty()) {
            return null;
        }
        // «1,030» son mil treinta gramos, no uno.
        String sinMiles = limpio.matches("\\d{1,3}(,\\d{3})+(\\.\\d+)?") ? limpio.replace(",", "") : limpio.replace(',', '.');
        try {
            BigDecimal n = new BigDecimal(sinMiles);
            if (n.signum() < 0) {
                throw new IllegalArgumentException(que + " no puede ser negativo.");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(que + " va en gramos, solo con números: «" + texto + "».");
        }
    }

    private static void repetido(Map<String, String> usados, String llave, String valor, String que) {
        if (!valor.isEmpty() && usados.containsKey(llave)) {
            throw new IllegalArgumentException(que + valor + " ya lo tiene " + usados.get(llave) + ".");
        }
    }

    static String dato(List<String> fila, Map<String, Integer> donde, String columna) {
        Integer i = donde.get(columna);
        return i == null || i >= fila.size() ? "" : fila.get(i).strip();
    }

    /** Sin mayúsculas, acentos ni espacios de más: «Código de  Barras» y «codigo de barras» son lo mismo. */
    static String llave(String t) {
        return Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ").strip();
    }
}
