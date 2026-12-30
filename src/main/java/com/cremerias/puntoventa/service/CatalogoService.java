package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Escala;
import com.cremerias.puntoventa.model.Escalas;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.PreciosRepository;
import com.cremerias.puntoventa.util.Busqueda;
import com.cremerias.puntoventa.util.CodigoBarras;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Catálogo de la caja en memoria para que la búsqueda sea instantánea (sin importar
 * mayúsculas ni acentos). Cada artículo es una presentación con su precio por lote en esta
 * sucursal; solo se muestran las presentaciones que tienen precio. La sucursal es la de quien
 * entra a la caja (su turno y sus ventas son de esa sucursal). Se recarga al entrar a la caja y
 * después de cada venta para reflejar existencias, surtidos y cambios de lote.
 */
public class CatalogoService {

    /** Producto encontrado por código; {@code cantidad} viene de la etiqueta de báscula si aplica. */
    public record Escaneo(Producto producto, BigDecimal cantidad) {
    }

    /** Cuántos artículos se ordenan por lo vendido; los demás van por nombre. */
    private static final int PARA_ORDENAR = 300;

    private record Indexado(Producto producto, String nombreNormalizado) {
    }

    private final Database database;
    private volatile String sucursalId;
    private final LoteRepository lotes = new LoteRepository();
    private final PreciosRepository preciosRepo = new PreciosRepository();

    private volatile List<Indexado> indice = List.of();
    private volatile Map<String, Producto> porCodigo = Map.of();
    private volatile Map<String, Producto> porClave = Map.of();
    private volatile Map<String, Producto> porCodigoInventario = Map.of();
    private volatile Map<String, Producto> porId = Map.of();
    /** Qué tan vendido es cada artículo aquí (0 = el que más): desempata la búsqueda. */
    private volatile Map<String, Integer> lugarEnVentas = Map.of();
    private volatile java.util.Set<String> suspendidos = java.util.Set.of();
    private volatile Map<String, LoteRepository.Detenido> detenidos = Map.of();
    /** Sube cada vez que cambia lo que hay en memoria. */
    private volatile long version;

    public CatalogoService(Database database, String sucursalId) {
        this.database = database;
        this.sucursalId = sucursalId;
    }

    public String sucursalId() {
        return sucursalId;
    }

    /** Cambia a la sucursal de quien entra a la caja y carga su catálogo. */
    public void cargarSucursal(String sucursalId) {
        this.sucursalId = sucursalId;
        lugarEnVentas = Map.of();
        recargar();
    }

    /** Por qué no alcanza un producto que sí está en la tienda o viene en camino; vacío si de verdad se acabó. */
    public String porQueNoSeVende(String productoId) {
        if (suspendidos.contains(productoId)) {
            return " La sede principal decidió que esta tienda ya no lo venda.";
        }
        LoteRepository.Detenido d = detenidos.get(productoId);
        if (d == null) {
            return "";
        }
        return d.enCamino() ? " Ya viene en un surtido: pídele a quien supervisa que lo reciba y se podrá vender."
                : " Lo que queda ya caducó: no se puede vender.";
    }

    /** Es justo el código de barras de algo que se vende aquí, por corto que sea. */
    public boolean esCodigoDeBarras(String texto) {
        return texto != null && porCodigo.containsKey(texto.strip());
    }

    /** Vuelve a leer todo lo que vende la tienda. */
    public void recargar() {
        String sucursal = sucursalId;
        Lectura todo = leer(sucursal, null);
        synchronized (this) {
            poner(todo.productos(), todo);
        }
    }

    /**
     * Lo mismo, solo de esos productos. Al cobrar basta con los de la venta: con cientos de productos, releer toda la
     * tienda dos veces por venta se sentía.
     */
    public void recargar(java.util.Collection<String> productoIds) {
        java.util.Set<String> cuales = java.util.Set.copyOf(productoIds);
        if (sucursalId == null || cuales.isEmpty()) {
            return;
        }
        Lectura nuevos = leer(sucursalId, cuales);
        synchronized (this) {
            Map<String, List<Producto>> porProducto = new HashMap<>();
            nuevos.productos().forEach(p -> porProducto.computeIfAbsent(p.productoId(), k -> new ArrayList<>()).add(p));
            List<Producto> lista = new ArrayList<>(indice.size());
            for (Indexado item : indice) {
                Producto p = item.producto();
                if (!cuales.contains(p.productoId())) {
                    lista.add(p);
                } else if (porProducto.containsKey(p.productoId())) {
                    lista.addAll(porProducto.remove(p.productoId())); // todas sus presentaciones, en su mismo lugar
                }
            }
            if (porProducto.isEmpty()) {
                Map<String, LoteRepository.Detenido> parados = new HashMap<>(detenidos);
                parados.keySet().removeAll(cuales);
                parados.putAll(nuevos.detenidos());
                poner(lista, new Lectura(lista, parados, nuevos.suspendidos()));
                return;
            }
        }
        recargar(); // alguno apenas empieza a venderse aquí: falta su lugar en la lista
    }

    /**
     * El repaso de toda la tienda, para otro hilo. Si mientras leía se vendió algo, lo leído ya es viejo y no se pone:
     * esa otra venta hace su propio repaso.
     */
    public void repasar() {
        long antes = version;
        String sucursal = sucursalId;
        Lectura todo = leer(sucursal, null);
        synchronized (this) {
            if (version == antes && java.util.Objects.equals(sucursal, sucursalId)) {
                poner(todo.productos(), todo);
            }
        }
    }

    private record Lectura(List<Producto> productos, Map<String, LoteRepository.Detenido> detenidos,
                           java.util.Set<String> suspendidos) {
    }

    private Lectura leer(String sucursal, java.util.Set<String> solo) {
        return sucursal == null ? new Lectura(List.of(), Map.of(), java.util.Set.of())
                : database.con(c -> cargar(c, sucursal, solo));
    }

    private void poner(List<Producto> lista, Lectura leido) {
        version++;
        detenidos = Map.copyOf(leido.detenidos());
        suspendidos = leido.suspendidos();
        List<Indexado> nuevoIndice = new ArrayList<>(lista.size());
        Map<String, Producto> codigos = new HashMap<>();
        Map<String, Producto> claves = new HashMap<>();
        Map<String, Producto> codigosInventario = new HashMap<>();
        Map<String, Producto> ids = new HashMap<>();
        for (Producto p : lista) {
            nuevoIndice.add(new Indexado(p, normalizar(p.nombre())));
            if (p.codigoBarras() != null) {
                codigos.put(p.codigoBarras(), p);
            }
            // La clave/PLU apunta a la presentación a granel (o la primera) del producto.
            if (p.clave() != null) {
                claves.merge(p.clave().toLowerCase(Locale.ROOT), p,
                        (actual, nuevo) -> actual.unidad() == Unidad.KG ? actual : nuevo.unidad() == Unidad.KG ? nuevo : actual);
            }
            if (p.codigoInventario() != null) {
                codigosInventario.merge(p.codigoInventario().toLowerCase(Locale.ROOT), p,
                        (actual, nuevo) -> actual.unidad() == Unidad.KG ? actual : nuevo.unidad() == Unidad.KG ? nuevo : actual);
            }
            ids.put(p.id(), p);
        }
        indice = List.copyOf(nuevoIndice);
        porCodigo = Map.copyOf(codigos);
        porClave = Map.copyOf(claves);
        porCodigoInventario = Map.copyOf(codigosInventario);
        porId = Map.copyOf(ids);
    }

    /** @param solo esos productos, o nulo para todos */
    private Lectura cargar(Connection c, String sucursalId, java.util.Set<String> solo) throws SQLException {
        Map<String, List<LoteRepository.Lote>> lotesPorProducto = new HashMap<>();
        Map<String, LoteRepository.Detenido> parados = new HashMap<>();
        if (solo == null) {
            for (LoteRepository.Lote lote : lotes.paraVenderEnSucursal(c, sucursalId)) {
                lotesPorProducto.computeIfAbsent(lote.productoId(), k -> new ArrayList<>()).add(lote);
            }
            parados.putAll(lotes.detenidos(c, sucursalId));
        } else {
            for (String id : solo) {
                lotesPorProducto.put(id, lotes.paraVender(c, id, sucursalId));
                parados.putAll(lotes.detenidos(c, sucursalId, id));
            }
        }
        Map<String, Map<String, Long>> precios = solo == null ? lotes.preciosDeSucursal(c, sucursalId)
                : lotes.preciosDeProductos(c, sucursalId, solo);
        Map<String, BigDecimal> existencias = new HashMap<>();
        // La misma cuenta que hace la venta: sin lo que viene en camino ni lo caducado.
        lotesPorProducto.forEach((productoId, suyos) -> existencias.put(productoId, suyos.stream()
                .map(LoteRepository.Lote::existencia).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(3, RoundingMode.HALF_UP)));
        // Lo que esta tienda dejó de vender sigue en la búsqueda, sin nada para vender: así la caja dice por qué.
        java.util.Set<String> yaNoVende = java.util.Set.copyOf(new com.cremerias.puntoventa.repository.SuspensionRepository()
                .deSucursal(c, sucursalId));
        yaNoVende.forEach(existencias::remove);
        // Escalas de mayoreo que pueden aplicar en la sucursal, por producto.
        Map<String, List<Escala>> escalasPorProducto = new HashMap<>();
        for (Escala e : preciosRepo.escalasDeSucursal(c, sucursalId)) {
            escalasPorProducto.computeIfAbsent(e.productoId(), k -> new ArrayList<>()).add(e);
        }
        Map<String, BigDecimal> minimos = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT producto_id, minimo FROM limites_sucursal WHERE sucursal_id = ?")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    minimos.put(rs.getString(1), BigDecimal.valueOf(rs.getDouble(2)).setScale(3, RoundingMode.HALF_UP));
                }
            }
        }

        List<Producto> lista = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT pr.id, pr.producto_id, pr.nombre AS presentacion, pr.tipo, pr.factor, pr.codigo_barras,
                       pr.es_principal, """ + com.cremerias.puntoventa.repository.ProductoRepository.MERMA_PCT + """
                        AS merma_pct, p.nombre, p.clave, p.codigo_inventario, p.unidad,
                       c.nombre AS categoria
                FROM presentaciones pr
                JOIN productos p ON p.id = pr.producto_id
                LEFT JOIN categorias c ON c.id = p.categoria_id
                WHERE pr.activo = 1 AND pr.eliminado_en IS NULL AND p.activo = 1 AND p.eliminado_en IS NULL
                """ + (solo == null ? "" : "AND pr.producto_id IN (" + String.join(",", java.util.Collections.nCopies(solo.size(), "?")) + ")")
                + " ORDER BY p.nombre COLLATE NOCASE, pr.es_principal DESC, pr.nombre")) {
            int n = 1;
            for (String id : solo == null ? java.util.Set.<String>of() : solo) {
                ps.setString(n++, id);
            }
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                String productoId = rs.getString("producto_id");
                PreciosLote.Tramos tramos = PreciosLote.de(lotesPorProducto.getOrDefault(productoId, List.of()),
                        precios, rs.getString("id"));
                if (tramos == null) {
                    continue; // Sin precio en esta sucursal: aún no se ha surtido.
                }
                boolean principal = rs.getBoolean("es_principal");
                String nombre = rs.getString("nombre") + (principal ? "" : " · " + rs.getString("presentacion"));
                lista.add(new Producto(
                        rs.getString("id"), productoId, rs.getString("codigo_barras"), rs.getString("clave"),
                        rs.getString("codigo_inventario"), nombre, rs.getString("categoria"),
                        "GRANEL".equals(rs.getString("tipo")) ? Unidad.KG : Unidad.PZA,
                        Unidad.valueOf(rs.getString("unidad")),
                        BigDecimal.valueOf(rs.getDouble("factor")).setScale(3, RoundingMode.HALF_UP),
                        tramos.precioActual(),
                        existencias.getOrDefault(productoId, BigDecimal.ZERO.setScale(3)),
                        minimos.getOrDefault(productoId, BigDecimal.ZERO),
                        tramos.tramos(), tramos.extra(),
                        Escalas.deArticulo(escalasPorProducto.getOrDefault(productoId, List.of()), rs.getString("id"),
                                sucursalId),
                        BigDecimal.valueOf(rs.getDouble("merma_pct"))));
            }
        }
        return new Lectura(conCajas(lista), parados, yaNoVende);
    }

    /**
     * A cada presentación por pieza le agrega las presentaciones mayores del mismo producto (caja,
     * paquete) con su precio por lote, para el precio de caja automático en la venta.
     */
    static List<Producto> conCajas(List<Producto> lista) {
        Map<String, List<Producto>> porProducto = new HashMap<>();
        for (Producto p : lista) {
            if (p.unidad() == Unidad.PZA && p.mermaPct().signum() == 0) {
                porProducto.computeIfAbsent(p.productoId(), k -> new ArrayList<>()).add(p);
            }
        }
        List<Producto> resultado = new ArrayList<>(lista.size());
        for (Producto p : lista) {
            List<com.cremerias.puntoventa.model.PrecioCaja.Caja> cajas = new ArrayList<>();
            if (p.unidad() == Unidad.PZA && p.mermaPct().signum() == 0) {
                for (Producto mayor : porProducto.getOrDefault(p.productoId(), List.of())) {
                    if (mayor.factor().compareTo(p.factor()) > 0) {
                        Map<String, Long> precios = new HashMap<>();
                        mayor.tramos().forEach(t -> precios.put(t.loteId(), t.precioCentavos()));
                        if (mayor.tramoExtra() != null) {
                            precios.putIfAbsent(mayor.tramoExtra().loteId(), mayor.tramoExtra().precioCentavos());
                        }
                        int punto = mayor.nombre().lastIndexOf(" · ");
                        String nombre = punto < 0 ? mayor.nombre() : mayor.nombre().substring(punto + 3);
                        cajas.add(new com.cremerias.puntoventa.model.PrecioCaja.Caja(mayor.id(), nombre, mayor.factor(), precios));
                    }
                }
            }
            resultado.add(cajas.isEmpty() ? p : p.conCajas(cajas));
        }
        return resultado;
    }

    /**
     * Lo que más se vende en esta sucursal (en cuántas ventas aparece) en los últimos {@code dias}:
     * acceso rápido en la caja para lo que no lleva código de barras (bolillo, granel...).
     */
    public List<Producto> masVendidos(int dias, int limite) {
        String id = sucursalId;
        if (id == null) {
            return List.of();
        }
        String desde = com.cremerias.puntoventa.util.Tiempo.formatear(
                com.cremerias.puntoventa.util.Tiempo.leer(com.cremerias.puntoventa.util.Tiempo.ahora())
                        .minus(java.time.Duration.ofDays(dias)));
        List<String> ids = database.con(c -> {
            List<String> lista = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.presentacion_id FROM venta_detalle d JOIN ventas v ON v.id = d.venta_id
                    WHERE v.sucursal_id = ? AND v.estado = 'COMPLETADA' AND v.fecha >= ? AND d.presentacion_id IS NOT NULL
                    GROUP BY d.presentacion_id ORDER BY COUNT(DISTINCT d.venta_id) DESC, MAX(v.fecha) DESC
                    LIMIT ?""")) {
                ps.setString(1, id);
                ps.setString(2, desde);
                ps.setInt(3, Math.max(PARA_ORDENAR, limite * 2));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        lista.add(rs.getString(1));
                    }
                }
            }
            return lista;
        });
        Map<String, Integer> lugares = new HashMap<>();
        ids.forEach(i -> lugares.put(i, lugares.size()));
        lugarEnVentas = Map.copyOf(lugares);
        // Cada artículo de la caja es una presentación. Solo lo que hoy está en el catálogo de la sucursal.
        return ids.stream().map(porId::get).filter(p -> p != null && !suspendidos.contains(p.productoId())).limit(limite).toList();
    }

    public Optional<Producto> porId(String id) {
        return Optional.ofNullable(porId.get(id));
    }

    /** Código de barras exacto, clave/PLU exacta, código de inventario exacto o etiqueta de báscula. */
    public Optional<Escaneo> resolverCodigo(String texto) {
        String codigo = texto.strip();
        if (codigo.isEmpty()) {
            return Optional.empty();
        }
        Producto producto = porCodigo.get(codigo);
        if (producto == null) {
            producto = porClave.get(codigo.toLowerCase(Locale.ROOT));
        }
        if (producto == null) {
            producto = porCodigoInventario.get(codigo.toLowerCase(Locale.ROOT));
        }
        if (producto != null) {
            return Optional.of(new Escaneo(producto, null));
        }
        return CodigoBarras.leerEtiquetaBascula(codigo).flatMap(etiqueta -> {
            Producto pesado = porClave.get(etiqueta.plu());
            // La báscula manda «00123»; la clave pudo guardarse así, con ceros.
            for (int largo = etiqueta.plu().length() + 1; pesado == null && largo <= 5; largo++) {
                pesado = porClave.get("0".repeat(largo - etiqueta.plu().length()) + etiqueta.plu());
            }
            return pesado == null || pesado.unidad() != Unidad.KG
                    ? Optional.empty()
                    : Optional.of(new Escaneo(pesado, etiqueta.kilos()));
        });
    }

    /**
     * Si el código pertenece a un producto activo que esta sucursal no puede vender (aún no se le
     * surte o no tiene precio), devuelve su nombre para explicarlo en lugar de decir que no existe.
     */
    public Optional<String> productoSinPrecioAqui(String texto) {
        String codigo = texto == null ? "" : texto.strip();
        if (codigo.isEmpty()) {
            return Optional.empty();
        }
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT p.nombre FROM presentaciones pr JOIN productos p ON p.id = pr.producto_id
                    WHERE pr.activo = 1 AND pr.eliminado_en IS NULL AND p.activo = 1 AND p.eliminado_en IS NULL
                      AND (pr.codigo_barras = ? OR lower(p.clave) = lower(?) OR lower(p.codigo_inventario) = lower(?))
                    LIMIT 1""")) {
                ps.setString(1, codigo);
                ps.setString(2, codigo);
                ps.setString(3, codigo);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getString(1)) : Optional.<String>empty();
                }
            }
        });
    }

    /** Todo lo que tiene precio en la sucursal, por nombre. */
    public List<Producto> todos() {
        return indice.stream().map(Indexado::producto).toList();
    }

    /** Búsqueda por nombre (todas las palabras deben aparecer) o por inicio de clave/código. */
    public List<Producto> buscar(String texto, int limite) {
        Busqueda busqueda = Busqueda.de(texto);
        if (busqueda.vacia()) {
            return List.of();
        }
        String consulta = busqueda.frase();
        // «250» busca el de 250 g, no el de 1250: un número cuenta si así empieza, no si lo trae en medio.
        boolean soloNumeros = consulta.chars().allMatch(Character::isDigit);
        java.util.regex.Pattern numero = java.util.regex.Pattern.compile("(?<!\\d)" + java.util.regex.Pattern.quote(consulta));
        record Resultado(Producto producto, int puntaje) {
        }
        List<Resultado> resultados = new ArrayList<>();
        for (Indexado item : indice) {
            Producto p = item.producto();
            int puntaje = soloNumeros && !numero.matcher(item.nombreNormalizado()).find() ? -1
                    : puntaje(item.nombreNormalizado(), busqueda);
            if (puntaje < 0 && p.clave() != null && p.clave().toLowerCase(Locale.ROOT).startsWith(consulta)) {
                puntaje = 0;
            }
            if (puntaje < 0 && p.codigoInventario() != null
                    && p.codigoInventario().toLowerCase(Locale.ROOT).startsWith(consulta)) {
                puntaje = 0;
            }
            if (puntaje < 0 && p.codigoBarras() != null && p.codigoBarras().startsWith(consulta)) {
                puntaje = 3;
            }
            if (puntaje >= 0) {
                resultados.add(new Resultado(p, puntaje));
            }
        }
        Map<String, Integer> vendidos = lugarEnVentas;
        return resultados.stream()
                .sorted(Comparator.comparingInt(Resultado::puntaje)
                        .thenComparingInt(r -> vendidos.getOrDefault(r.producto().id(), Integer.MAX_VALUE))
                        .thenComparing(r -> r.producto().nombre(), String.CASE_INSENSITIVE_ORDER))
                .limit(limite)
                .map(Resultado::producto)
                .toList();
    }

    /** Los que se escriben o suenan casi igual, para cuando no se encontró nada («oxaca», «chiguagua», «jamon serano»). */
    public List<Producto> parecidos(String texto, int limite) {
        Map<String, Integer> vendidos = lugarEnVentas;
        return indice.stream().map(Indexado::producto)
                .filter(p -> com.cremerias.puntoventa.util.SuenaIgual.responde(texto, p.nombre()))
                .sorted(Comparator.<Producto>comparingInt(p -> vendidos.getOrDefault(p.id(), Integer.MAX_VALUE))
                        .thenComparing(Producto::nombre, String.CASE_INSENSITIVE_ORDER))
                .limit(limite).toList();
    }

    private static int puntaje(String nombre, Busqueda busqueda) {
        if (!busqueda.enNormalizado(nombre)) {
            return -1;
        }
        if (nombre.startsWith(busqueda.frase())) {
            return 0;
        }
        return (" " + nombre).contains(" " + busqueda.frase().split(" ")[0]) ? 1 : 2;
    }

    private static String normalizar(String texto) {
        return Busqueda.normalizar(texto).replaceAll("\\s+", " ");
    }
}
