package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.service.admin.InventarioInicialService.Linea;
import com.cremerias.puntoventa.service.admin.InventarioInicialService.Sugerencia;
import com.cremerias.puntoventa.service.admin.SubirProductosService.Problema;
import com.cremerias.puntoventa.util.Cantidades;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.cremerias.puntoventa.service.admin.SubirProductosService.dato;
import static com.cremerias.puntoventa.service.admin.SubirProductosService.llave;

/**
 * «Lo que ya tenía» con una hoja de Excel. Aquí solo se lee y se revisa: lo que sale pasa por
 * {@link InventarioInicialService#registrar}, con las mismas reglas que lo capturado a mano. Lo que ese lugar ya tiene
 * cargado se salta, así que subir dos veces el mismo archivo no lo duplica.
 */
public class InicialExcelService {

    /** Nombres y fecha: «100» no debe volverse número ni «05/03» cambiar de día. */
    public static final Set<Integer> COLUMNAS_DE_TEXTO = Set.of(0, 1, 2, 7);
    public static final Set<Integer> PARA_LLENAR = Set.of(4, 5, 6, 7);
    private static final List<String> TITULOS = List.of("Lugar", "Producto", "Presentación", "Se cuenta en", "Cuánto hay",
            "Costó cada kilo o pieza", "Se vende a", "Cuándo caduca");
    /** Menos que esto en gramos casi siempre son kilos mal escritos. */
    private static final BigDecimal POCO = new BigDecimal("0.050");
    private static final Pattern FECHA = Pattern.compile("(\\d{1,2})[/\\-.](\\d{1,2})[/\\-.](\\d{2}|\\d{4})");

    /**
     * @param yaEstaban cuántos se saltan porque ese lugar ya los tiene
     * @param raros     lo que conviene mirar antes de guardar
     */
    public record Revision(List<Linea> lineas, int yaEstaban, List<Problema> problemas, List<String> raros) {
    }

    private final ProductoAdminService productos;
    private final InventarioInicialService inicial;
    private final CaducidadService caducidades;
    private final PreciosService precios;

    InicialExcelService(ProductoAdminService productos, InventarioInicialService inicial, CaducidadService caducidades,
                        PreciosService precios) {
        this.productos = productos;
        this.inicial = inicial;
        this.caducidades = caducidades;
        this.precios = precios;
    }

    /** Lo que falta de cargar en ese lugar, con el último costo y precio que se conocen. Cada presentación va en su renglón. */
    public List<List<String>> lista(Sucursal lugar, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cargar el inventario inicial");
        List<List<String>> filas = new ArrayList<>();
        filas.add(TITULOS);
        for (ProductoCatalogo p : productos.listar()) {
            Sugerencia s = p.activo() ? inicial.sugerencia(lugar, p.id()) : null;
            if (s == null || s.yaTiene()) {
                continue;
            }
            boolean primera = true;
            for (Presentacion x : conRenglon(lugar, p)) {
                Long precio = lugar.esAlmacen() ? null : s.precios().get(x.id());
                filas.add(List.of(lugar.nombre(), p.nombre(), x.nombreClaro(),
                        primera ? p.unidad() == Unidad.KG ? "gramos" : "piezas" : "", "",
                        primera && s.costoCentavos() > 0 ? ListaExcelService.pesos(s.costoCentavos()) : "",
                        precio == null || precio <= 0 ? "" : ListaExcelService.pesos(precio), ""));
                primera = false;
            }
        }
        return filas;
    }

    /** En el almacén no hay precio de venta: basta un renglón por producto. */
    private static List<Presentacion> conRenglon(Sucursal lugar, ProductoCatalogo p) {
        List<Presentacion> suyas = p.presentaciones().stream().filter(Presentacion::activo).toList();
        return lugar.esAlmacen() && !suyas.isEmpty() ? List.of(p.principal() == null ? suyas.getFirst() : p.principal()) : suyas;
    }

    /** Lee las filas sin guardar nada. */
    public Revision revisar(Sucursal lugar, List<List<String>> filas, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cargar el inventario inicial");
        Map<String, Integer> donde = new HashMap<>();
        int inicio = 0;
        while (inicio < filas.size() && !(donde.containsKey("producto") && donde.containsKey("cuanto hay"))) {
            donde.clear();
            List<String> fila = filas.get(inicio++);
            for (int i = 0; i < fila.size(); i++) {
                donde.putIfAbsent(llave(fila.get(i)), i);
            }
        }
        if (!donde.containsKey("producto") || !donde.containsKey("cuanto hay") || !donde.containsKey("lugar")) {
            throw new IllegalArgumentException("Ese archivo no es la lista de lo que ya tenías. Bájala primero, llénala y súbela.");
        }
        Map<String, List<ProductoCatalogo>> porNombre = new HashMap<>();
        productos.listar().stream().filter(ProductoCatalogo::activo)
                .forEach(p -> porNombre.computeIfAbsent(llave(p.nombre()), k -> new ArrayList<>()).add(p));
        Map<String, Borrador> borradores = new LinkedHashMap<>();
        List<Problema> problemas = new ArrayList<>();
        Set<String> malos = new HashSet<>();
        for (int i = inicio; i < filas.size(); i++) {
            List<String> f = filas.get(i);
            String nombre = dato(f, donde, "producto");
            if (nombre.isEmpty() && dato(f, donde, "cuanto hay").isEmpty()) {
                continue;
            }
            if (!llave(dato(f, donde, "lugar")).equals(llave(lugar.nombre()))) {
                throw new IllegalArgumentException("Esa lista es de «" + dato(f, donde, "lugar") + "» y elegiste «"
                        + lugar.nombre() + "» (fila " + (i + 1) + ").");
            }
            Borrador b = borradores.computeIfAbsent(llave(nombre), k -> new Borrador(nombre));
            try {
                b.leer(i + 1, f, donde, porNombre.getOrDefault(llave(nombre), List.of()));
            } catch (IllegalArgumentException e) {
                problemas.add(new Problema(i + 1, nombre.isEmpty() ? "Sin nombre" : nombre, e.getMessage()));
                malos.add(llave(nombre));
            }
        }
        Set<String> conFecha = caducidades.obligatorios();
        List<Linea> lineas = new ArrayList<>();
        List<String> raros = new ArrayList<>();
        int yaEstaban = 0;
        for (Map.Entry<String, Borrador> e : borradores.entrySet()) {
            Borrador b = e.getValue();
            if (malos.contains(e.getKey()) || b.cantidad == null || b.cantidad.signum() == 0) {
                continue; // sin cantidad es que no hay
            }
            if (inicial.sugerencia(lugar, b.producto.id()).yaTiene()) {
                yaEstaban++;
                continue;
            }
            if (b.costo != null && !lugar.esAlmacen()) {
                // Lo que se dejó sin precio sale con la ganancia que ya se puso.
                precios.preciosPublicosSugeridos(b.producto, b.costo, lugar.id(), LocalDate.now()).forEach(b.precios::putIfAbsent);
            }
            try {
                lineas.add(b.linea(lugar, conFecha.contains(b.producto.id()), raros));
            } catch (IllegalArgumentException x) {
                problemas.add(new Problema(b.fila, b.nombre, x.getMessage()));
            }
        }
        problemas.sort(java.util.Comparator.comparingInt(Problema::fila));
        return new Revision(List.copyOf(lineas), yaEstaban, List.copyOf(problemas), List.copyOf(raros));
    }

    /** Lo que se va juntando de un producto: sus presentaciones vienen en renglones distintos. */
    private static final class Borrador {
        final String nombre;
        final Map<String, Long> precios = new HashMap<>();
        ProductoCatalogo producto;
        BigDecimal cantidad;
        Long costo;
        LocalDate caduca;
        int fila;

        Borrador(String nombre) {
            this.nombre = nombre;
        }

        void leer(int numero, List<String> f, Map<String, Integer> donde, List<ProductoCatalogo> suyos) {
            String cuanto = dato(f, donde, "cuanto hay");
            if (suyos.size() != 1) {
                if (cuanto.isEmpty()) {
                    return;
                }
                throw new IllegalArgumentException(suyos.isEmpty() ? "No hay ningún producto activo con ese nombre. Déjalo como venía en la lista."
                        : "Hay dos productos con ese nombre: cárgalo en la pantalla.");
            }
            producto = suyos.getFirst();
            if (fila == 0 || !cuanto.isEmpty() && cantidad == null) {
                fila = numero;
            }
            String precio = dato(f, donde, "se vende a");
            if (!precio.isEmpty()) {
                juntar(precios.putIfAbsent(presentacion(dato(f, donde, "presentacion")).id(),
                        ListaExcelService.centavos(precio, "El precio")), ListaExcelService.centavos(precio, "El precio"));
            }
            String fecha = dato(f, donde, "cuando caduca");
            if (!fecha.isEmpty()) {
                LocalDate nueva = fecha(fecha);
                if (caduca != null && !caduca.equals(nueva)) {
                    throw new IllegalArgumentException("Tiene dos fechas de caducidad. Déjalo en un solo renglón, con todo lo que "
                            + "hay y la fecha más próxima.");
                }
                caduca = nueva;
            }
            if (!cuanto.isEmpty()) {
                BigDecimal nueva = ListaExcelService.cantidad(producto.unidad(), cuanto, "Cuánto hay", false);
                if (cantidad != null && cantidad.compareTo(nueva) != 0) {
                    throw new IllegalArgumentException("Tiene dos cantidades distintas: escríbela solo en su primer renglón.");
                }
                cantidad = nueva;
            }
            String pagado = dato(f, donde, "costo cada kilo o pieza");
            if (!pagado.isEmpty()) {
                long nuevo = ListaExcelService.centavos(pagado, "Lo que costó");
                juntar(costo, nuevo);
                costo = nuevo;
            }
        }

        private static void juntar(Long antes, long nuevo) {
            if (antes != null && antes != nuevo) {
                throw new IllegalArgumentException("Está dos veces en el archivo con números distintos.");
            }
        }

        private Presentacion presentacion(String texto) {
            List<Presentacion> activas = producto.presentaciones().stream().filter(Presentacion::activo).toList();
            List<Presentacion> suyas = activas.stream().filter(p -> texto.isEmpty() ? activas.size() == 1
                    : llave(p.nombreClaro()).equals(llave(texto)) || llave(p.nombre()).equals(llave(texto))).toList();
            if (suyas.size() != 1) {
                throw new IllegalArgumentException(texto.isEmpty() ? "Falta decir qué presentación."
                        : "No encontré la presentación «" + texto + "». Déjala como venía en la lista.");
            }
            return suyas.getFirst();
        }

        Linea linea(Sucursal lugar, boolean llevaFecha, List<String> raros) {
            if (costo == null) {
                throw new IllegalArgumentException("Falta cuánto costó.");
            }
            if (llevaFecha && caduca == null) {
                throw new IllegalArgumentException("Falta cuándo caduca.");
            }
            if (caduca != null && caduca.isBefore(LocalDate.now())) {
                throw new IllegalArgumentException("Esa fecha ya pasó. Revisa cuándo caduca.");
            }
            if (!lugar.esAlmacen()) {
                for (Presentacion p : producto.presentaciones()) {
                    if (p.activo() && !precios.containsKey(p.id())) {
                        throw new IllegalArgumentException("Falta a cuánto se vende: " + p.nombreClaro() + ". O pon tu ganancia en «Precios» y sale solo.");
                    }
                }
                List<String> pierde = SurtidoService.bajoCosto(producto, precios, costo);
                if (!pierde.isEmpty()) {
                    raros.add(producto.nombre() + ": así pierdes dinero (" + String.join(", ", pierde) + ")");
                }
            }
            if (producto.unidad() == Unidad.KG && cantidad.compareTo(POCO) < 0) {
                raros.add(producto.nombre() + ": son solo " + Cantidades.formatear(producto.unidad(), cantidad)
                        + ". Se escribe en gramos; si eran kilos, pon «kg»");
            }
            return new Linea(producto, cantidad, costo, lugar.esAlmacen() ? Map.of() : Map.copyOf(precios), caduca);
        }
    }

    /** «05/03/2027» es 5 de marzo. Si Excel la guardó como fecha, llega como los días desde 1900. */
    static LocalDate fecha(String texto) {
        try {
            if (texto.matches("\\d{5}(\\.\\d+)?")) {
                return LocalDate.of(1899, 12, 30).plusDays(Long.parseLong(texto.substring(0, 5)));
            }
            Matcher m = FECHA.matcher(texto);
            if (m.matches()) {
                int anio = Integer.parseInt(m.group(3));
                return LocalDate.of(anio < 100 ? 2000 + anio : anio, Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
            }
            return LocalDate.parse(texto);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("No entiendo la fecha «" + texto + "». Escríbela como día/mes/año: 05/03/2027.");
        }
    }
}
