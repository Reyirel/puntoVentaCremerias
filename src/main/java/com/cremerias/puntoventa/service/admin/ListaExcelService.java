package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.InventarioSucursalService;
import com.cremerias.puntoventa.service.InventarioSucursalService.Fila;
import com.cremerias.puntoventa.service.InventarioSucursalService.FilaDetallada;
import com.cremerias.puntoventa.service.InventarioSucursalService.Precio;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.service.admin.SubirProductosService.Problema;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.cremerias.puntoventa.service.admin.SubirProductosService.dato;
import static com.cremerias.puntoventa.service.admin.SubirProductosService.llave;

/**
 * Cambia precios, mínimos y máximos de muchos productos con una hoja de Excel. La lista se baja con lo que hay hoy y
 * tres columnas vacías: lo que se deja vacío no se toca, así que un archivo viejo nunca regresa datos anteriores.
 */
public class ListaExcelService {

    public static final List<String> TITULOS = List.of("Tienda", "Producto", "Presentación", "Costo", "Precio de ahora",
            "Precio nuevo", "Se cuenta en", "Mínimo de ahora", "Mínimo nuevo", "Máximo de ahora", "Máximo nuevo");
    /** Nombres: «100» o «1.50» no deben volverse números. */
    public static final Set<Integer> COLUMNAS_DE_TEXTO = Set.of(0, 1, 2);
    public static final Set<Integer> PARA_LLENAR = Set.of(5, 8, 10);
    /** Un cambio así casi siempre es un cero de más o un punto que faltó. */
    private static final int VECES_RARO = 5;

    /** @param raro por qué conviene mirarlo antes de guardar, o {@code null} */
    public record Cambio(String donde, String texto, String raro) {
    }

    /** @param precios lo que se va a guardar, ya revisado; los límites llevan lo que había para no pisar a otra persona */
    public record Revision(List<Cambio> cambios, List<Problema> problemas, int precios, int limites, int tiendas,
                           List<Grupo> grupos) {
    }

    /** Lo de un producto en una tienda. */
    public record Grupo(int fila, Sucursal sucursal, ProductoCatalogo producto, Map<String, Long> precios,
                        Map<String, Long> preciosAntes, LimitesService.Cambio limite) {
    }

    public record Resultado(int precios, int limites, int pedidos) {
    }

    private final Database database;
    private final SucursalService sucursales;
    private final PrecioEnTiendaService precios;
    private final LimitesService limites;
    private final InventarioSucursalService inventario;

    ListaExcelService(Database database, SucursalService sucursales, PrecioEnTiendaService precios,
                      LimitesService limites) {
        this.database = database;
        this.sucursales = sucursales;
        this.precios = precios;
        this.limites = limites;
        this.inventario = new InventarioSucursalService(database);
    }

    /** Un renglón por presentación. El mínimo y el máximo son del producto: van solo en su primer renglón. */
    public List<List<String>> lista(List<Sucursal> tiendas, Usuario quien) {
        Permisos.exigirAdministrador(quien, "bajar la lista de precios");
        List<List<String>> filas = new ArrayList<>();
        filas.add(TITULOS);
        LocalDate hoy = LocalDate.now();
        for (Sucursal s : tiendas) {
            for (FilaDetallada d : inventario.listarDetallado(quien, s, hoy, hoy)) {
                Fila f = d.fila();
                if (!seCambia(f)) {
                    continue;
                }
                Unidad unidad = f.producto().unidad();
                boolean primera = true;
                List<Precio> suyos = f.precios();
                for (int i = 0; i < Math.max(1, suyos.size()); i++) {
                    Precio p = i < suyos.size() ? suyos.get(i) : null;
                    filas.add(List.of(s.nombre(), f.producto().nombre(),
                            p != null ? p.presentacion().nombreClaro()
                                    : f.producto().principal() == null ? "" : f.producto().principal().nombreClaro(),
                            p == null || d.costoPromedioCentavos() <= 0 ? ""
                                    : pesos(Dinero.importe(d.costoPromedioCentavos(), p.presentacion().factor())),
                            p == null ? "" : pesos(p.precioCentavos()), "",
                            primera ? unidad == Unidad.KG ? "kilos" : "piezas" : "",
                            primera ? Cantidades.aCapturaKilos(unidad, f.minimo()) : "", "",
                            primera ? Cantidades.aCapturaKilos(unidad, f.maximo()) : "", ""));
                    primera = false;
                }
            }
        }
        return filas;
    }

    private static boolean enGramos(String unidad) {
        return llave(unidad).startsWith("gramo");
    }

    private static boolean seCambia(Fila f) {
        return f.producto().activo() && !f.suspendido();
    }

    /** Lee las filas sin guardar nada: qué cambiaría y qué hay que corregir. */
    public Revision revisar(List<List<String>> filas, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cambiar precios, mínimos y máximos");
        Map<String, Integer> donde = new HashMap<>();
        int inicio = 0;
        while (inicio < filas.size() && !(donde.containsKey("producto") && donde.containsKey("tienda"))) {
            donde.clear();
            List<String> fila = filas.get(inicio++);
            for (int i = 0; i < fila.size(); i++) {
                donde.putIfAbsent(llave(fila.get(i)), i);
            }
        }
        if (!donde.containsKey("producto") || !donde.containsKey("tienda")
                || !donde.containsKey("precio nuevo") && !donde.containsKey("minimo nuevo") && !donde.containsKey("maximo nuevo")) {
            throw new IllegalArgumentException("Ese archivo no es la lista de precios y mínimos. Bájala primero, llénala y súbela.");
        }
        // Las listas bajadas antes traían los mínimos en gramos: se leen como lo que son.
        boolean listaEnGramos = filas.stream().skip(inicio).anyMatch(f -> enGramos(dato(f, donde, "se cuenta en")));
        Map<String, Tienda> tiendas = new HashMap<>();
        Map<String, Borrador> borradores = new LinkedHashMap<>();
        List<Problema> problemas = new ArrayList<>();
        for (int i = inicio; i < filas.size(); i++) {
            List<String> f = filas.get(i);
            String precio = dato(f, donde, "precio nuevo");
            String minimo = dato(f, donde, "minimo nuevo");
            String maximo = dato(f, donde, "maximo nuevo");
            if (precio.isEmpty() && minimo.isEmpty() && maximo.isEmpty()) {
                continue;
            }
            String nombre = dato(f, donde, "producto");
            try {
                Tienda tienda = tiendas.computeIfAbsent(llave(dato(f, donde, "tienda")), this::tienda);
                Fila actual = tienda.producto(nombre);
                Borrador b = borradores.computeIfAbsent(tienda.sucursal.id() + "/" + actual.producto().id(),
                        k -> new Borrador(tienda.sucursal, actual));
                String unidad = dato(f, donde, "se cuenta en");
                b.leer(i + 1, precio, minimo, maximo, f, donde, unidad.isEmpty() ? !listaEnGramos : !enGramos(unidad));
            } catch (IllegalArgumentException e) {
                problemas.add(new Problema(i + 1, nombre.isEmpty() ? "Sin nombre" : nombre, e.getMessage()));
            }
        }
        List<Cambio> cambios = new ArrayList<>();
        List<Grupo> grupos = new ArrayList<>();
        for (Borrador b : borradores.values()) {
            try {
                Grupo g = b.grupo();
                if (g != null) {
                    grupos.add(g);
                    describir(g, cambios);
                }
            } catch (IllegalArgumentException e) {
                problemas.add(new Problema(b.fila, b.actual.producto().nombre(), e.getMessage()));
            }
        }
        problemas.sort(java.util.Comparator.comparingInt(Problema::fila));
        return new Revision(List.copyOf(cambios), List.copyOf(problemas),
                grupos.stream().mapToInt(g -> g.precios().size()).sum(),
                (int) grupos.stream().filter(g -> g.limite() != null).count(),
                (int) grupos.stream().map(g -> g.sucursal().id()).distinct().count(), List.copyOf(grupos));
    }

    /**
     * Guarda todo o nada. Si algo cambió desde que se revisó, no toca nada y lo dice.
     *
     * @param motivo por qué cambian los precios; no hace falta si solo cambian mínimos y máximos
     */
    public Resultado guardar(Revision r, String motivo, Usuario quien) {
        Permisos.exigirAdministrador(quien, "cambiar precios, mínimos y máximos");
        if (r.grupos().isEmpty()) {
            throw new IllegalArgumentException("No hay cambios que guardar.");
        }
        if (r.precios() > 0) {
            PrecioEnTiendaService.exigirMotivo(motivo);
        }
        return database.enTransaccionInmediata(c -> {
            Permisos.exigirVigente(c, quien);
            Map<String, Map<String, Long>> ahora = new HashMap<>();
            Map<Sucursal, List<LimitesService.Cambio>> porTienda = new LinkedHashMap<>();
            for (Grupo g : r.grupos()) {
                if (!g.precios().isEmpty()) {
                    // Nadie más escribe mientras dura la transacción: lo que se lee aquí es lo último.
                    Map<String, Long> deLaTienda = ahora.computeIfAbsent(g.sucursal().id(), this::preciosDeHoy);
                    for (Map.Entry<String, Long> antes : g.preciosAntes().entrySet()) {
                        if (!antes.getValue().equals(deLaTienda.get(antes.getKey()))) {
                            throw new IllegalStateException("Otra persona acaba de cambiar el precio de " + g.producto().nombre()
                                    + " en " + g.sucursal().nombre() + ". No se guardó nada: elige tu archivo otra vez.");
                        }
                    }
                    precios.cambiar(c, g.producto(), g.sucursal(), g.precios(), motivo, quien);
                }
                if (g.limite() != null) {
                    porTienda.computeIfAbsent(g.sucursal(), k -> new ArrayList<>()).add(g.limite());
                }
            }
            int pedidos = 0;
            for (Map.Entry<Sucursal, List<LimitesService.Cambio>> e : porTienda.entrySet()) {
                pedidos += limites.guardar(c, e.getKey(), e.getValue(), quien).ordenesGeneradas();
            }
            return new Resultado(r.precios(), r.limites(), pedidos);
        });
    }

    private Map<String, Long> preciosDeHoy(String sucursalId) {
        Map<String, Long> hoy = new HashMap<>();
        for (Fila f : inventario.listar(sucursalId)) {
            f.precios().forEach(p -> hoy.put(p.presentacion().id(), p.precioCentavos()));
        }
        return hoy;
    }

    private void describir(Grupo g, List<Cambio> cambios) {
        String donde = g.producto().nombre() + " · " + g.sucursal().nombre();
        long costo = g.precios().isEmpty() ? 0 : precios.costoMayor(g.producto().id(), List.of(g.sucursal()));
        g.producto().presentaciones().stream().filter(p -> g.precios().containsKey(p.id())).forEach(p -> {
            long antes = g.preciosAntes().get(p.id());
            long nuevo = g.precios().get(p.id());
            long suCosto = Dinero.importe(costo, p.factor());
            String raro = nuevo < suCosto ? "cuesta " + Dinero.formatear(suCosto) + ", perderías dinero"
                    : raro(BigDecimal.valueOf(antes), BigDecimal.valueOf(nuevo)) ? "es un cambio muy grande" : null;
            cambios.add(new Cambio(donde, p.nombreClaro() + " de " + Dinero.formatear(antes) + " a " + Dinero.formatear(nuevo), raro));
        });
        LimitesService.Cambio l = g.limite();
        if (l != null) {
            Unidad u = g.producto().unidad();
            List<String> partes = new ArrayList<>();
            if (l.minimo().compareTo(l.antes().minimo()) != 0) {
                partes.add("mínimo de " + Cantidades.formatear(u, l.antes().minimo()) + " a " + Cantidades.formatear(u, l.minimo()));
            }
            if (l.maximo().compareTo(l.antes().maximo()) != 0) {
                partes.add("máximo de " + Cantidades.formatear(u, l.antes().maximo()) + " a " + Cantidades.formatear(u, l.maximo()));
            }
            boolean raro = raro(l.antes().maximo(), l.maximo()) || raro(l.antes().minimo(), l.minimo());
            boolean muchosKilos = u == Unidad.KG && (muchos(l.antes().minimo(), l.minimo()) || muchos(l.antes().maximo(), l.maximo()));
            cambios.add(new Cambio(donde, String.join(", ", partes), muchosKilos ? "son muchos kilos: revisa que no fueran gramos"
                    : raro ? "es un cambio muy grande" : null));
        }
    }

    private static boolean muchos(BigDecimal antes, BigDecimal nuevo) {
        return nuevo.compareTo(antes) > 0 && nuevo.compareTo(Cantidades.MUCHOS_KILOS) >= 0;
    }

    /** Desde o hacia cero no es raro: así se empieza o se deja de pedir. */
    private static boolean raro(BigDecimal antes, BigDecimal nuevo) {
        BigDecimal veces = BigDecimal.valueOf(VECES_RARO);
        return antes.signum() > 0 && nuevo.signum() > 0
                && (nuevo.compareTo(antes.multiply(veces)) >= 0 || antes.compareTo(nuevo.multiply(veces)) >= 0);
    }

    private Tienda tienda(String llave) {
        if (llave.isEmpty()) {
            throw new IllegalArgumentException("Falta decir en qué tienda.");
        }
        List<Sucursal> suyas = sucursales.tiendas().stream().filter(s -> llave(s.nombre()).equals(llave)).toList();
        if (suyas.isEmpty()) {
            throw new IllegalArgumentException("No hay ninguna tienda activa con ese nombre. Déjalo como venía en la lista.");
        }
        if (suyas.size() > 1) {
            throw new IllegalArgumentException("Hay dos tiendas con ese nombre. Cámbiale el nombre a una en «Sucursales».");
        }
        Map<String, List<Fila>> productos = new HashMap<>();
        inventario.listar(suyas.getFirst().id()).stream().filter(ListaExcelService::seCambia)
                .forEach(f -> productos.computeIfAbsent(llave(f.producto().nombre()), k -> new ArrayList<>()).add(f));
        return new Tienda(suyas.getFirst(), productos);
    }

    private record Tienda(Sucursal sucursal, Map<String, List<Fila>> productos) {

        Fila producto(String nombre) {
            List<Fila> suyos = productos.getOrDefault(llave(nombre), List.of());
            if (suyos.size() > 1) {
                throw new IllegalArgumentException("Hay dos productos con ese nombre: cámbialo en la pantalla.");
            }
            if (suyos.isEmpty()) {
                throw new IllegalArgumentException(sucursal.nombre() + " no vende un producto con ese nombre.");
            }
            return suyos.getFirst();
        }
    }

    /** Lo que se va juntando de un producto en una tienda: sus presentaciones vienen en renglones distintos. */
    private static final class Borrador {
        final Sucursal sucursal;
        final Fila actual;
        final Map<String, Long> precios = new LinkedHashMap<>();
        final Map<String, Long> preciosAntes = new HashMap<>();
        BigDecimal minimo;
        BigDecimal maximo;
        int fila;

        Borrador(Sucursal sucursal, Fila actual) {
            this.sucursal = sucursal;
            this.actual = actual;
        }

        void leer(int numero, String precio, String min, String max, List<String> f, Map<String, Integer> donde,
                  boolean enKilos) {
            Unidad unidad = actual.producto().unidad();
            // Primero se lee todo el renglón: si algo está mal, no se queda a medias.
            Long centavos = null;
            Precio suyo = null;
            if (!precio.isEmpty()) {
                suyo = precio(dato(f, donde, "presentacion"));
                centavos = centavos(precio);
                if (centavos != suyo.precioCentavos()) { // si ya vale eso, es el mismo archivo subido otra vez
                    sinMovimiento(dato(f, donde, "precio de ahora"), BigDecimal.valueOf(suyo.precioCentavos(), 2),
                            "El precio", Dinero.formatear(suyo.precioCentavos()));
                }
                Long otro = precios.get(suyo.presentacion().id());
                if (otro != null && !otro.equals(centavos)) {
                    throw new IllegalArgumentException("Está dos veces en el archivo con precios distintos.");
                }
            }
            BigDecimal nuevoMinimo = min.isEmpty() ? null : cantidad(unidad, min, "El mínimo", enKilos);
            BigDecimal nuevoMaximo = max.isEmpty() ? null : cantidad(unidad, max, "El máximo", enKilos);
            boolean mueve = nuevoMinimo != null && nuevoMinimo.compareTo(actual.minimo()) != 0
                    || nuevoMaximo != null && nuevoMaximo.compareTo(actual.maximo()) != 0;
            if (mueve) {
                sinMovimiento(dato(f, donde, "minimo de ahora"), escrito(unidad, actual.minimo(), enKilos),
                        "El mínimo", Cantidades.formatear(unidad, actual.minimo()));
                sinMovimiento(dato(f, donde, "maximo de ahora"), escrito(unidad, actual.maximo(), enKilos),
                        "El máximo", Cantidades.formatear(unidad, actual.maximo()));
                if (minimo != null && nuevoMinimo != null && minimo.compareTo(nuevoMinimo) != 0
                        || maximo != null && nuevoMaximo != null && maximo.compareTo(nuevoMaximo) != 0) {
                    throw new IllegalArgumentException("Está dos veces en el archivo con mínimos o máximos distintos.");
                }
                fila = numero;
            }
            if (fila == 0) {
                fila = numero;
            }
            if (centavos != null && centavos != suyo.precioCentavos()) {
                precios.put(suyo.presentacion().id(), centavos);
                preciosAntes.put(suyo.presentacion().id(), suyo.precioCentavos());
            }
            minimo = nuevoMinimo == null ? minimo : nuevoMinimo;
            maximo = nuevoMaximo == null ? maximo : nuevoMaximo;
        }

        private static BigDecimal escrito(Unidad unidad, BigDecimal cantidad, boolean enKilos) {
            return new BigDecimal(enKilos ? Cantidades.aCapturaKilos(unidad, cantidad) : Cantidades.aCaptura(unidad, cantidad));
        }

        private Precio precio(String presentacion) {
            if (actual.precios().isEmpty()) {
                throw new IllegalArgumentException("Todavía no le ha llegado a " + sucursal.nombre()
                        + ": su precio se pone al surtirlo.");
            }
            List<Precio> suyos = actual.precios().stream().filter(p -> presentacion.isEmpty() ? actual.precios().size() == 1
                    : llave(p.presentacion().nombreClaro()).equals(llave(presentacion))
                    || llave(p.presentacion().nombre()).equals(llave(presentacion))).toList();
            if (suyos.size() != 1) {
                throw new IllegalArgumentException(presentacion.isEmpty() ? "Falta decir qué presentación."
                        : "No encontré la presentación «" + presentacion + "». Déjala como venía en la lista.");
            }
            return suyos.getFirst();
        }

        /** @return {@code null} si al final todo quedó igual */
        Grupo grupo() {
            BigDecimal min = minimo == null ? actual.minimo() : minimo;
            BigDecimal max = maximo == null ? actual.maximo() : maximo;
            boolean cambia = min.compareTo(actual.minimo()) != 0 || max.compareTo(actual.maximo()) != 0;
            if (cambia && max.compareTo(min) < 0) {
                Unidad u = actual.producto().unidad();
                throw new IllegalArgumentException("El máximo (" + Cantidades.formatear(u, max)
                        + ") no puede ser menor que el mínimo (" + Cantidades.formatear(u, min) + ").");
            }
            if (!cambia && precios.isEmpty()) {
                return null;
            }
            return new Grupo(fila, sucursal, actual.producto(), Map.copyOf(precios), Map.copyOf(preciosAntes),
                    !cambia ? null : new LimitesService.Cambio(actual.producto(), min, max,
                            new LimitesService.Antes(actual.minimo(), actual.maximo())));
        }
    }

    /** Si lo de «ahora» ya no es lo de ahora, alguien lo cambió después de bajar el archivo. */
    private static void sinMovimiento(String enElArchivo, BigDecimal hoy, String que, String hoyTexto) {
        if (!enElArchivo.isEmpty() && numero(enElArchivo, que + " de ahora").setScale(3, RoundingMode.HALF_UP).compareTo(hoy) != 0) {
            throw new IllegalArgumentException(que + " cambió después de que bajaste el archivo: ahora es " + hoyTexto
                    + ". Baja la lista otra vez.");
        }
    }

    private static long centavos(String texto) {
        return centavos(texto, "El precio");
    }

    static long centavos(String texto, String que) {
        BigDecimal n = numero(texto, que).setScale(2, RoundingMode.HALF_UP);
        if (n.signum() <= 0) {
            throw new IllegalArgumentException(que + " debe ser mayor a cero.");
        }
        if (n.compareTo(new BigDecimal("1000000")) >= 0) {
            throw new IllegalArgumentException(que + " es demasiado alto: " + texto + ".");
        }
        return n.movePointRight(2).longValueExact();
    }

    /**
     * Piezas o gramos completos, o kilos: lo partido se devuelve para corregirlo, no se redondea sin avisar. Las fórmulas de Excel
     * dejan colas como 2.9999999999999996, que sí son 3.
     *
     * @param sonKilos lo que significa un número solo en lo que va por kilo; si dice «g» o «kg», manda lo escrito
     */
    static BigDecimal cantidad(Unidad unidad, String texto, String que, boolean sonKilos) {
        String limpio = texto.toLowerCase(Locale.ROOT).strip();
        boolean diceKilos = limpio.matches(".*(kg|kgs|kilo|kilos)");
        boolean diceGramos = !diceKilos && limpio.matches(".*(gramos?|grs?|g)");
        boolean enKilos = unidad == Unidad.KG && (diceKilos || sonKilos && !diceGramos);
        String solo = limpio.replaceAll(unidad == Unidad.KG ? "\\s*(kgs?|kilos?|gramos?|grs?|g)$" : "\\s*(piezas?|pzas?|pz)$", "");
        BigDecimal n = numero(solo, que);
        if (n.signum() < 0) {
            throw new IllegalArgumentException(que + " no puede ser negativo.");
        }
        if (n.compareTo(new BigDecimal("100000000")) >= 0) {
            throw new IllegalArgumentException(que + " es demasiado grande: " + texto + ".");
        }
        if (!enKilos) {
            BigDecimal completo = n.setScale(0, RoundingMode.HALF_UP);
            if (n.setScale(6, RoundingMode.HALF_UP).compareTo(completo) != 0) {
                throw new IllegalArgumentException(que + (unidad == Unidad.KG
                        ? " va en gramos completos: «" + texto + "». Si son kilos, escribe «" + solo + " kg»."
                        : " va en piezas completas: «" + texto + "»."));
            }
            n = completo;
        }
        if (unidad != Unidad.KG) {
            return n;
        }
        return (enKilos ? n : n.movePointLeft(3)).setScale(3, RoundingMode.HALF_UP);
    }

    private static BigDecimal numero(String texto, String que) {
        if (com.cremerias.puntoventa.util.LectorExcel.esError(texto.strip())) {
            throw new IllegalArgumentException(que + " trae una fórmula con error («" + texto.strip() + "»). Escribe el número.");
        }
        String limpio = texto.replace("$", "").replace(" ", "").strip();
        // «1,030» son mil treinta; «25,50» es veinticinco cincuenta.
        String sinMiles = limpio.matches("-?\\d{1,3}(,\\d{3})+(\\.\\d+)?") ? limpio.replace(",", "") : limpio.replace(',', '.');
        if (!sinMiles.matches("-?\\d{1,15}(\\.\\d{1,30})?")) {
            throw new IllegalArgumentException(que + " va solo con números: «" + texto + "».");
        }
        return new BigDecimal(sinMiles);
    }

    static String pesos(long centavos) {
        return BigDecimal.valueOf(centavos, 2).toPlainString();
    }
}
