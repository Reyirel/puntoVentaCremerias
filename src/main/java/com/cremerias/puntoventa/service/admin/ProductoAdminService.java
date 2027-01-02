package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.AvisoSinVenta;
import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.util.Cambios;
import com.cremerias.puntoventa.util.EnPalabras;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Masa;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Catálogo de productos del almacén: alta, edición, habilitación y borrado (lógico). */
public class ProductoAdminService {

    /**
     * Datos capturados en el formulario. {@code id} nulo = producto nuevo.
     * Gramaje en gramos, por unidad base (por pieza, o por kilo en productos por kilo). La merma va en cada
     * presentación; {@code mermaGramos} es la misma para todas, si no se escribió en ellas.
     * {@code avisoSinVenta} es opcional (nulo = sin aviso propio).
     */
    public record Datos(String id, String nombre, String categoria, String marca, String clave,
                        String codigoInventario, Unidad unidad, boolean sujetoMerma, Disponibilidad disponibilidad,
                        Temporada temporada, List<Presentacion> presentaciones, List<String> presentacionesEliminadas,
                        BigDecimal gramajeGramos, BigDecimal mermaGramos, AvisoSinVenta avisoSinVenta) {
    }

    private final Database database;
    private final Clock reloj;
    private final String dispositivoId;
    private final ProductoRepository productos = new ProductoRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public ProductoAdminService(Database database, Clock reloj, String dispositivoId) {
        this.database = database;
        this.reloj = reloj;
        this.dispositivoId = dispositivoId;
    }

    public List<ProductoCatalogo> listar() {
        return database.con(productos::listar);
    }

    /** Los que se pueden contar, ajustar o regresar: los activos y los deshabilitados que todavía tienen mercancía en algún lado. */
    public List<ProductoCatalogo> conMercanciaOActivos() {
        return database.con(c -> {
            Set<String> hay = new HashSet<>();
            try (java.sql.PreparedStatement ps = c.prepareStatement("SELECT DISTINCT producto_id FROM v_existencias WHERE existencia > 0.0005");
                 java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    hay.add(rs.getString(1));
                }
            }
            return productos.listar(c).stream().filter(p -> p.activo() || hay.contains(p.id())).toList();
        });
    }

    public List<ProductoRepository.Categoria> categorias() {
        return database.con(productos::categorias);
    }

    /** Guarda el producto con sus presentaciones. Devuelve el folio. */
    public String guardar(Datos d, Usuario quien) {
        return guardar(d, Ids.nuevo(), quien);
    }

    /**
     * Igual que {@link #guardar(Datos, Usuario)}, pero el id del producto nuevo lo pone quien llama: así
     * puede seguir con él (asignarlo a sus sucursales) sin tener que buscarlo.
     */
    public String guardar(Datos capturado, String idSiEsNuevo, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar productos");
        validar(capturado);
        Datos d = conMermaEnPresentaciones(capturado);
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            String clave = d.clave() == null || d.clave().isBlank() ? null : d.clave().strip();
            var claveUsada = productos.usoDeClave(c, clave, d.id() == null ? "" : d.id());
            if (claveUsada.isPresent()) {
                throw new IllegalArgumentException("La clave " + clave + " ya la usa " + claveUsada.get() + ".");
            }
            String codigoInventario = d.codigoInventario() == null || d.codigoInventario().isBlank()
                    ? null : d.codigoInventario().strip();
            var codigoInventarioUsado = productos.usoDeCodigoInventario(c, codigoInventario, d.id() == null ? "" : d.id());
            if (codigoInventarioUsado.isPresent()) {
                throw new IllegalArgumentException("El código de inventario " + codigoInventario + " ya lo usa "
                        + codigoInventarioUsado.get() + ".");
            }
            // Solo lo que se está cambiando: un choque de antes no debe impedir corregir, por ejemplo, el precio.
            java.util.Set<String> yaEranSuyos = d.id() == null ? java.util.Set.of() : productos.numerosDe(c, d.id());
            for (String numero : java.util.stream.Stream.concat(java.util.stream.Stream.of(clave, codigoInventario),
                    d.presentaciones().stream().map(Presentacion::codigoBarras)).filter(n -> n != null && !n.isBlank())
                    .map(String::strip).filter(n -> !yaEranSuyos.contains(n)).toList()) {
                var usado = productos.usoDeNumero(c, numero, d.id() == null ? "" : d.id());
                if (usado.isPresent()) {
                    throw new IllegalArgumentException("El número " + numero + " ya es de " + usado.get()
                            + ". Usa otro: con el mismo, se cobraría uno y se surtiría el otro.");
                }
            }
            ProductoCatalogo antes = d.id() == null ? null : productos.porId(c, d.id()).orElse(null);
            if (d.id() != null) {
                // Sus códigos se sueltan primero: así uno puede pasar de una presentación a otra del mismo producto.
                pasarCodigos(c, d);
            }
            for (Presentacion p : d.presentaciones()) {
                var codigoUsado = productos.usoDeCodigo(c, p.codigoBarras(), p.id() == null ? "" : p.id());
                if (codigoUsado.isPresent()) {
                    throw new IllegalArgumentException("El código " + p.codigoBarras() + " ya lo usa "
                            + codigoUsado.get() + ".");
                }
            }
            String categoriaId = d.categoria() == null || d.categoria().isBlank() ? null
                    : productos.categoria(c, d.categoria());
            String marca = d.marca() == null || d.marca().isBlank() ? null : d.marca().strip();
            boolean nuevo = d.id() == null;
            String id = nuevo ? idSiEsNuevo : d.id();
            BigDecimal gramaje = d.gramajeGramos();
            LocalDate empezaba = nuevo ? null : empiezaTemporada(c, id);
            if (nuevo) {
                productos.insertar(c, id, d.nombre().strip(), categoriaId, marca, clave, codigoInventario, d.unidad(),
                        d.sujetoMerma(), d.disponibilidad(), gramaje, BigDecimal.ZERO);
            } else {
                productos.actualizar(c, id, d.nombre().strip(), categoriaId, marca, clave, codigoInventario,
                        d.sujetoMerma(), d.disponibilidad(), gramaje, BigDecimal.ZERO);
            }
            productos.guardarAviso(c, id, d.avisoSinVenta());
            Temporada temporada = d.disponibilidad() == Disponibilidad.TEMPORADA ? d.temporada() : null;
            productos.guardarTemporada(c, id, temporada);
            if (temporada != null) {
                // Lo que alguien deshabilitó a mano se queda así aunque se le cambie otra cosa.
                productos.cambiarActivo(c, id, temporada.vigente(LocalDate.now(reloj))
                        && !loApagoAlguien(c, id, temporada.desde()));
            } else if (empezaba != null && !loApagoAlguien(c, id, empezaba)) {
                // Dejó de ser de temporada: ya se vende siempre. Al editar uno deshabilitado a mano, se queda así.
                productos.cambiarActivo(c, id, true);
            }
            for (String eliminada : d.presentacionesEliminadas()) {
                productos.eliminarPresentacion(c, eliminada);
            }
            for (Presentacion p : d.presentaciones()) {
                Presentacion normal = new Presentacion(p.id() == null ? Ids.nuevo() : p.id(), id, p.nombre().strip(),
                        p.granel(), p.factor(), p.codigoBarras(), p.principal(), p.activo(), p.mermaPct());
                if (p.id() == null) {
                    productos.insertarPresentacion(c, normal);
                } else {
                    exigirQueTraigaLoMismo(c, normal, d.unidad());
                    productos.actualizarPresentacion(c, normal);
                }
            }
            if (antes != null) {
                return bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", id,
                        d.nombre().strip() + ": " + queCambio(antes, productos.porId(c, id).orElse(antes)));
            }
            return bitacora.registrar(c, nuevo ? AccionBitacora.PRODUCTO_CREADO : AccionBitacora.PRODUCTO_EDITADO,
                    quien, dispositivoId, "productos", id, d.nombre().strip() + " · "
                            + EnPalabras.plural(d.presentaciones().size(), "presentación", "presentaciones")
                            + " · " + d.disponibilidad().nombre()
                            + (d.unidad() == Unidad.KG && gramaje.compareTo(Masa.KG.aGramos(BigDecimal.ONE)) == 0 ? ""
                            : " · pesa " + Masa.formatear(gramaje) + (d.unidad() == Unidad.KG ? " por kilo" : ""))
                            + (d.sujetoMerma() ? " · sujeto a merma" : "")
                            + (d.avisoSinVenta() == null ? "" : " · aviso si no se vende en "
                            + d.avisoSinVenta().describir() + " (" + d.avisoSinVenta().destinatarios() + ")"));
        });
    }

    /**
     * Lo que trae una presentación ya no cambia cuando una tienda la recibió con precio: la caja de 20 se vendería a lo
     * que costaba la de 10. Se agrega otra y así también queda claro cuál se vendió antes.
     */
    private static void exigirQueTraigaLoMismo(java.sql.Connection c, Presentacion p, Unidad unidad)
            throws java.sql.SQLException {
        try (java.sql.PreparedStatement ps = c.prepareStatement("""
                SELECT factor FROM presentaciones
                WHERE id = ?1 AND EXISTS (SELECT 1 FROM lote_precios WHERE presentacion_id = ?1)""")) {
            ps.setString(1, p.id());
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return;
                }
                BigDecimal traia = BigDecimal.valueOf(rs.getDouble(1)).setScale(3, java.math.RoundingMode.HALF_UP);
                if (traia.compareTo(p.factor().setScale(3, java.math.RoundingMode.HALF_UP)) != 0) {
                    throw new IllegalArgumentException("«" + p.nombre() + "» ya tiene precio en una tienda con "
                            + com.cremerias.puntoventa.util.Cantidades.formatear(unidad, traia) + ". Déjala así, quítale "
                            + "«Activa» y agrega otra con lo que trae ahora y su código de barras.");
                }
            }
        }
    }

    /** Suelta los códigos que cambian de lugar. Dos que se intercambian no: la nube los rechazaría una y otra vez. */
    private void pasarCodigos(java.sql.Connection c, Datos d) throws java.sql.SQLException {
        java.util.Map<String, String> antes = productos.codigos(c, d.id());
        java.util.Map<String, String> despues = new java.util.HashMap<>();
        for (Presentacion p : d.presentaciones()) {
            if (p.id() != null && p.codigoBarras() != null && !p.codigoBarras().isBlank()) {
                despues.put(p.id(), p.codigoBarras().strip());
            }
        }
        java.util.Map<String, String> duenio = new java.util.HashMap<>();
        antes.forEach((id, codigo) -> duenio.put(codigo, id));
        for (String id : despues.keySet()) {
            String otro = duenio.get(despues.get(id));
            for (int pasos = 0; otro != null && !otro.equals(id) && pasos < antes.size(); pasos++) {
                otro = despues.get(otro) == null ? null : duenio.get(despues.get(otro));
            }
            if (id.equals(otro) && !despues.get(id).equals(antes.get(id))) {
                throw new IllegalArgumentException("Para intercambiar dos códigos, quita primero uno, guarda y "
                        + "después ponlo donde va.");
            }
        }
        Set<String> tocadas = new HashSet<>(d.presentacionesEliminadas());
        d.presentaciones().stream().map(Presentacion::id).forEach(tocadas::add);
        for (var e : antes.entrySet()) {
            if (tocadas.contains(e.getKey()) && !e.getValue().equals(despues.get(e.getKey()))) {
                productos.soltarCodigo(c, e.getKey());
            }
        }
    }

    public String cambiarActivo(ProductoCatalogo producto, boolean activo, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "habilitar o deshabilitar productos");
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            productos.cambiarActivo(c, producto.id(), activo);
            return bitacora.registrar(c, activo ? AccionBitacora.PRODUCTO_HABILITADO : AccionBitacora.PRODUCTO_DESHABILITADO,
                    quien, dispositivoId, "productos", producto.id(), producto.nombre());
        });
    }

    /**
     * Lo que tenían los productos antes de un cambio de varios, para poder deshacerlo. {@code puesto} es lo que se les
     * puso: si ya no lo tienen, alguien más lo cambió después y deshacer no lo pisa.
     */
    public record Antes(String id, String nombre, String valor, String puesto) {
    }

    /**
     * Pone la misma categoría a varios productos de un jalón (la crea si no existe). Devuelve lo que tenían
     * antes para «Deshacer».
     */
    public List<Antes> ponerCategoria(List<ProductoCatalogo> lista, String categoria, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar productos");
        if (categoria == null || categoria.isBlank()) {
            throw new IllegalArgumentException("Escribe o elige la categoría.");
        }
        String nombre = categoria.strip();
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            String catId = productos.categoria(c, nombre);
            List<Antes> antes = new java.util.ArrayList<>();
            for (ProductoCatalogo p : lista) {
                antes.add(new Antes(p.id(), p.nombre(), p.categoria(), catId));
                actualizar(c, "UPDATE productos SET categoria_id = ?, actualizado_en = ? WHERE id = ?", catId, p.id());
                bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", p.id(),
                        p.nombre() + " · categoría " + nombre);
            }
            return antes;
        });
    }

    /**
     * Regresa a cada producto la categoría que tenía (deshacer de {@link #ponerCategoria}). Devuelve cuántos se quedaron
     * como están porque alguien los cambió después.
     */
    public int regresarCategorias(List<Antes> antes, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar productos");
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            int cambiadosDespues = 0;
            for (Antes x : antes) {
                if (!sigueIgual(c, "SELECT 1 FROM productos WHERE id = ? AND categoria_id IS ?", x)) {
                    cambiadosDespues++;
                    continue;
                }
                String catId = x.valor() == null || x.valor().isBlank() ? null : productos.categoria(c, x.valor());
                actualizar(c, "UPDATE productos SET categoria_id = ?, actualizado_en = ? WHERE id = ?", catId, x.id());
                bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", x.id(),
                        x.nombre() + " · se regresó su categoría");
            }
            return cambiadosDespues;
        });
    }

    private static boolean sigueIgual(java.sql.Connection c, String sql, Antes x) throws java.sql.SQLException {
        try (java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, x.id());
            ps.setString(2, x.puesto());
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Pone la misma marca a varios productos; vacío la quita. Devuelve lo que tenían antes. */
    public List<Antes> ponerMarca(List<ProductoCatalogo> lista, String marca, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar productos");
        String nueva = marca == null || marca.isBlank() ? null : marca.strip();
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            List<Antes> antes = new java.util.ArrayList<>();
            for (ProductoCatalogo p : lista) {
                antes.add(new Antes(p.id(), p.nombre(), p.marca(), nueva));
                actualizar(c, "UPDATE productos SET marca = ?, actualizado_en = ? WHERE id = ?", nueva, p.id());
                bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", p.id(),
                        p.nombre() + (nueva == null ? " · sin marca" : " · marca " + nueva));
            }
            return antes;
        });
    }

    /** Como {@link #regresarCategorias}, con la marca. */
    public int regresarMarcas(List<Antes> antes, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar productos");
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            int cambiadosDespues = 0;
            for (Antes x : antes) {
                if (!sigueIgual(c, "SELECT 1 FROM productos WHERE id = ? AND marca IS ?", x)) {
                    cambiadosDespues++;
                    continue;
                }
                actualizar(c, "UPDATE productos SET marca = ?, actualizado_en = ? WHERE id = ?", x.valor(), x.id());
                bitacora.registrar(c, AccionBitacora.PRODUCTO_EDITADO, quien, dispositivoId, "productos", x.id(),
                        x.nombre() + " · se regresó su marca");
            }
            return cambiadosDespues;
        });
    }

    /**
     * Habilita o deshabilita varios. Los que ya estaban así no cuentan. Devuelve los ids que sí cambiaron.
     */
    public List<String> cambiarActivo(List<ProductoCatalogo> lista, boolean activo, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "habilitar o deshabilitar productos");
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            List<String> cambiados = new java.util.ArrayList<>();
            for (ProductoCatalogo p : lista) {
                if (p.activo() == activo) {
                    continue;
                }
                productos.cambiarActivo(c, p.id(), activo);
                bitacora.registrar(c, activo ? AccionBitacora.PRODUCTO_HABILITADO : AccionBitacora.PRODUCTO_DESHABILITADO,
                        quien, dispositivoId, "productos", p.id(), p.nombre());
                cambiados.add(p.id());
            }
            return cambiados;
        });
    }

    public void regresarActivo(List<String> ids, boolean activoAntes, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "habilitar o deshabilitar productos");
        database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            for (String id : ids) {
                productos.cambiarActivo(c, id, activoAntes);
                bitacora.registrar(c, activoAntes ? AccionBitacora.PRODUCTO_HABILITADO
                        : AccionBitacora.PRODUCTO_DESHABILITADO, quien, dispositivoId, "productos", id, "Se deshizo el cambio");
            }
            return null;
        });
    }

    private static void actualizar(java.sql.Connection c, String sql, String valor, String id)
            throws java.sql.SQLException {
        try (java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, valor);
            ps.setString(2, com.cremerias.puntoventa.util.Tiempo.ahora());
            ps.setString(3, id);
            ps.executeUpdate();
        }
    }

    /** Habilita de nuevo un producto de temporada ya vencido, con su nueva ventana de fechas. */
    public String renovarTemporada(ProductoCatalogo producto, Temporada escrita, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "cambiar temporadas");
        if (producto.disponibilidad() != Disponibilidad.TEMPORADA) {
            throw new IllegalArgumentException("Solo los productos de temporada tienen ventana de fechas.");
        }
        validarTemporada(escrita);
        LocalDate hoy = LocalDate.now(reloj);
        if (escrita.vencida(hoy) && !escrita.repite()) {
            throw new IllegalArgumentException("Esa temporada ya terminó. Elige una que todavía no pase.");
        }
        Temporada nueva = escrita.repite() ? escrita.siguienteVigente(hoy) : escrita;
        boolean activo = nueva.vigente(hoy);
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            productos.guardarTemporada(c, producto.id(), nueva);
            productos.cambiarActivo(c, producto.id(), activo);
            return bitacora.registrar(c, AccionBitacora.PRODUCTO_HABILITADO, quien, dispositivoId, "productos",
                    producto.id(), producto.nombre() + " · nueva temporada del " + EnPalabras.fecha(nueva.desde())
                            + " al " + EnPalabras.fecha(nueva.fin())
                            + (activo ? "" : " (empieza después)")
                            + (nueva.repite() ? " (se repite " + nueva.describirRepeticion() + ")" : ""));
        });
    }

    /**
     * Revisa los productos de temporada: deshabilita los que ya vencieron y, si se repiten,
     * calcula su siguiente ciclo (reactivándolos de una vez si ya empezó). También reactiva los
     * que ya vencidos y repetidos cayeron dentro de su ventana. No borra nada.
     *
     * @return cuántos productos cambiaron de estado
     */
    public int revisarTemporadas() {
        LocalDate hoy = LocalDate.now(reloj);
        return database.enTransaccion(c -> {
            int cambios = 0;
            for (ProductoCatalogo p : productos.listar(c)) {
                if (p.disponibilidad() != Disponibilidad.TEMPORADA || p.temporada() == null) {
                    continue;
                }
                Temporada t = p.temporada();
                boolean activo = p.activo();
                if (activo && t.vencida(hoy)) {
                    productos.cambiarActivo(c, p.id(), false);
                    bitacora.registrar(c, AccionBitacora.PRODUCTO_DESHABILITADO, null, dispositivoId, "productos",
                            p.id(), p.nombre() + " · terminó la temporada (" + EnPalabras.fecha(t.fin()) + ")");
                    activo = false;
                    cambios++;
                }
                if (t.repite() && t.vencida(hoy)) {
                    t = t.siguienteVigente(hoy);
                    productos.guardarTemporada(c, p.id(), t);
                }
                if (!activo && t.vigente(hoy) && !loApagoAlguien(c, p.id(), t.desde())) {
                    productos.cambiarActivo(c, p.id(), true);
                    bitacora.registrar(c, AccionBitacora.PRODUCTO_HABILITADO, null, dispositivoId, "productos",
                            p.id(), p.nombre() + " · empieza la temporada (" + EnPalabras.fecha(t.desde()) + ")");
                    cambios++;
                }
            }
            return cambios;
        });
    }

    /** Cuándo empieza su temporada guardada, o {@code null} si no es de temporada. */
    private static LocalDate empiezaTemporada(java.sql.Connection c, String id) throws java.sql.SQLException {
        try (java.sql.PreparedStatement ps = c.prepareStatement(
                "SELECT temporada_desde FROM productos WHERE id = ? AND disponibilidad = 'TEMPORADA'")) {
            ps.setString(1, id);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null ? LocalDate.parse(rs.getString(1)) : null;
            }
        }
    }

    /** Lo deshabilitó una persona en plena temporada: se queda así hasta que alguien lo habilite o empiece otra. */
    private static boolean loApagoAlguien(java.sql.Connection c, String productoId, LocalDate desde)
            throws java.sql.SQLException {
        try (java.sql.PreparedStatement ps = c.prepareStatement("""
                SELECT accion = 'PRODUCTO_DESHABILITADO' AND usuario_id IS NOT NULL AND fecha >= ?
                FROM bitacora WHERE entidad_id = ? AND accion IN ('PRODUCTO_DESHABILITADO', 'PRODUCTO_HABILITADO')
                ORDER BY fecha DESC, rowid DESC LIMIT 1""")) {
            ps.setString(1, com.cremerias.puntoventa.util.Tiempo.formatear(
                    desde.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()));
            ps.setString(2, productoId);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    /** Si ya entró o salió mercancía suya, no se elimina: se deshabilita y conserva su historia. */
    public boolean yaSeUso(String productoId) {
        return database.con(c -> yaSeUso(c, productoId));
    }

    private static boolean yaSeUso(java.sql.Connection c, String productoId) throws java.sql.SQLException {
        return hay(c, "SELECT 1 FROM movimientos_inventario WHERE producto_id = ? LIMIT 1", productoId);
    }

    private static boolean hay(java.sql.Connection c, String sql, String id) throws java.sql.SQLException {
        try (java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Solo para uno dado de alta por error, que nunca se compró ni se vendió. */
    public String eliminar(ProductoCatalogo producto, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "eliminar productos");
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            if (yaSeUso(c, producto.id())) {
                throw new IllegalStateException(producto.nombre() + " ya tuvo compras o ventas: mejor deshabilítalo, "
                        + "así deja de venderse y conserva su historia.");
            }
            productos.eliminar(c, producto.id());
            new com.cremerias.puntoventa.repository.OrdenRepository().cerrarDeProducto(c, producto.id(), quien.id());
            return bitacora.registrar(c, AccionBitacora.PRODUCTO_ELIMINADO, quien, dispositivoId, "productos",
                    producto.id(), producto.nombre());
        });
    }

    /** Un producto que se acababa de eliminar por error vuelve al catálogo con sus códigos y precios. */
    public String restaurar(ProductoCatalogo producto, Usuario quien) {
        com.cremerias.puntoventa.service.Permisos.exigirAdministrador(quien, "recuperar productos");
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            productos.restaurar(c, producto);
            return bitacora.registrar(c, AccionBitacora.PRODUCTO_CREADO, quien, dispositivoId, "productos", producto.id(),
                    producto.nombre() + " (recuperado: se había eliminado por error)");
        });
    }

    private static final int MAXIMO_NOMBRE = 120;

    private static void validarTemporada(Temporada t) {
        if (t == null || t.desde() == null || t.fin() == null) {
            throw new IllegalArgumentException("Elige cuándo empieza y termina la temporada.");
        }
        if (!t.fin().isAfter(t.desde())) {
            throw new IllegalArgumentException("La temporada debe terminar después de que empieza.");
        }
        if ((t.repetirCada() == null) != (t.repetirUnidad() == null)) {
            throw new IllegalArgumentException("Falta la unidad o la cantidad para repetir la temporada.");
        }
        if (t.repetirCada() != null && t.repetirCada() <= 0) {
            throw new IllegalArgumentException("La repetición debe ser mayor a cero.");
        }
    }

    private static boolean pierde(Datos d) {
        return d.presentaciones().stream().anyMatch(p -> p.mermaPct() != null && p.mermaPct().signum() > 0);
    }

    /**
     * La merma vive solo en las presentaciones, que es donde se descuenta al vender. La que se escribe para todo el
     * producto (por kilo o por pieza, como en el Excel) se reparte en ellas según lo que trae cada una.
     */
    private static Datos conMermaEnPresentaciones(Datos d) {
        BigDecimal parte = pierde(d) || !d.sujetoMerma() || d.mermaGramos() == null ? BigDecimal.ZERO
                : com.cremerias.puntoventa.util.MermaGramos.aPorcentaje(d.mermaGramos(), d.gramajeGramos());
        List<Presentacion> presentaciones = parte.signum() == 0 ? d.presentaciones() : d.presentaciones().stream()
                .map(p -> new Presentacion(p.id(), p.productoId(), p.nombre(), p.granel(), p.factor(), p.codigoBarras(),
                        p.principal(), p.activo(), parte)).toList();
        return new Datos(d.id(), d.nombre(), d.categoria(), d.marca(), d.clave(), d.codigoInventario(), d.unidad(),
                pierde(d) || parte.signum() > 0, d.disponibilidad(), d.temporada(), presentaciones,
                d.presentacionesEliminadas(), d.gramajeGramos(), null, d.avisoSinVenta());
    }

    static void validar(Datos d) {
        if (d.nombre() == null || d.nombre().isBlank()) {
            throw new IllegalArgumentException("Escribe el nombre del producto.");
        }
        if (d.nombre().strip().length() > MAXIMO_NOMBRE) {
            throw new IllegalArgumentException("El nombre es muy largo: escríbelo en " + MAXIMO_NOMBRE + " letras o menos.");
        }
        for (Presentacion p : d.presentaciones()) {
            // La etiqueta no puede dibujar las barras de otras letras y el lector nunca lo encontraría.
            if (p.codigoBarras() != null && !p.codigoBarras().matches("[\\x20-\\x7E]*")) {
                throw new IllegalArgumentException("El código de barras «" + p.codigoBarras()
                        + "» lleva letras que no se pueden imprimir. Escríbelo sin ñ ni acentos.");
            }
        }
        if (d.gramajeGramos() == null || d.gramajeGramos().signum() <= 0) {
            throw new IllegalArgumentException(d.unidad() == Unidad.KG
                    ? "Escribe cuánto pesa un kilo (normalmente 1000 g)."
                    : "Escribe cuánto pesa una pieza.");
        }
        if (d.gramajeGramos().compareTo(new BigDecimal(d.unidad() == Unidad.KG ? "10000" : "1000000")) > 0) {
            throw new IllegalArgumentException("El peso (" + Masa.formatear(d.gramajeGramos())
                    + ") es demasiado: revisa si va en gramos o en kilos.");
        }
        if (d.sujetoMerma() && !pierde(d)) {
            if (d.mermaGramos() == null || d.mermaGramos().signum() <= 0) {
                throw new IllegalArgumentException("Escribe cuántos gramos se pierden en alguna presentación, o apaga"
                        + " «Sujeto a merma».");
            }
            if (d.mermaGramos().compareTo(d.gramajeGramos()) >= 0) {
                throw new IllegalArgumentException(
                        "La merma debe ser menor que lo que pesa (" + Masa.formatear(d.gramajeGramos()) + ").");
            }
        }
        if (d.disponibilidad() == Disponibilidad.TEMPORADA) {
            validarTemporada(d.temporada());
        }
        AvisoSinVenta aviso = d.avisoSinVenta();
        if (aviso != null) {
            if (aviso.plazo() <= 0 || aviso.unidad() == null) {
                throw new IllegalArgumentException("Escribe en cuánto tiempo sin venderse se debe avisar.");
            }
            if (aviso.duracion().compareTo(AvisoSinVenta.MAXIMO) > 0) {
                throw new IllegalArgumentException("El plazo del aviso puede ser de hasta un año.");
            }
            if (!aviso.administrador() && !aviso.supervisor() && !aviso.caja()) {
                throw new IllegalArgumentException("Elige a quién avisar: administrador, supervisor o caja.");
            }
        }
        if (d.presentaciones().isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos una presentación.");
        }
        if (d.presentaciones().stream().filter(Presentacion::principal).count() != 1) {
            throw new IllegalArgumentException("Marca una sola presentación como principal.");
        }
        if (d.presentaciones().stream().anyMatch(p -> p.principal() && !p.activo())) {
            throw new IllegalArgumentException("La presentación principal está apagada: actívala o marca otra como principal.");
        }
        Set<String> nombres = new HashSet<>();
        Set<String> codigos = new HashSet<>();
        for (Presentacion p : d.presentaciones()) {
            if (p.nombre() == null || p.nombre().isBlank()) {
                throw new IllegalArgumentException("Todas las presentaciones necesitan nombre.");
            }
            if (!nombres.add(p.nombre().strip().toLowerCase())) {
                throw new IllegalArgumentException("Hay dos presentaciones llamadas \"" + p.nombre().strip() + "\".");
            }
            if (p.factor() == null || p.factor().signum() <= 0) {
                throw new IllegalArgumentException("La presentación \"" + p.nombre() + "\" necesita su contenido.");
            }
            if (p.granel() && d.unidad() != Unidad.KG) {
                throw new IllegalArgumentException("Solo los productos por kilo se pueden vender a granel.");
            }
            if (p.mermaPct() == null || p.mermaPct().signum() < 0 || p.mermaPct().compareTo(BigDecimal.valueOf(100)) >= 0) {
                throw new IllegalArgumentException("Lo que se pierde de \"" + p.nombre() + "\" debe ser menos de lo que trae.");
            }
            if (p.codigoBarras() != null && !p.codigoBarras().isBlank() && !codigos.add(p.codigoBarras().strip())) {
                throw new IllegalArgumentException("El código " + p.codigoBarras() + " está repetido.");
            }
        }
    }

    /** Para el Historial: solo lo que se movió, con cómo estaba y cómo quedó. */
    private static String queCambio(ProductoCatalogo antes, ProductoCatalogo ahora) {
        Cambios x = new Cambios()
                .dato("nombre", antes.nombre(), ahora.nombre())
                .dato("categoría", antes.categoria(), ahora.categoria())
                .dato("marca", antes.marca(), ahora.marca())
                .dato("clave", antes.clave(), ahora.clave())
                .dato("código de inventario", antes.codigoInventario(), ahora.codigoInventario())
                .dato("cuándo se vende:", cuandoSeVende(antes), cuandoSeVende(ahora))
                .dato("peso", peso(antes), peso(ahora))
                .si(!antes.sujetoMerma() && ahora.sujetoMerma(), "ahora lleva merma")
                .si(antes.sujetoMerma() && !ahora.sujetoMerma(), "ya no lleva merma")
                .dato("aviso si no se vende en", aviso(antes.avisoSinVenta()), aviso(ahora.avisoSinVenta()));
        for (Presentacion p : ahora.presentaciones()) {
            Presentacion v = antes.presentaciones().stream().filter(a -> a.id().equals(p.id())).findFirst().orElse(null);
            if (v == null) {
                x.si(true, "se agregó la presentación " + p.nombre());
                continue;
            }
            String de = antes.presentaciones().size() == 1 && ahora.presentaciones().size() == 1 ? "" : " de " + p.nombre();
            x.dato("presentación", v.nombre(), p.nombre())
                    .dato("código de barras" + de, v.codigoBarras(), p.codigoBarras())
                    .dato("contenido" + de, numero(v.factor()), numero(p.factor()))
                    .dato("merma" + de, porcentaje(v.mermaPct()), porcentaje(p.mermaPct()))
                    .si(!v.principal() && p.principal(), "la principal ahora es " + p.nombre())
                    .si(v.activo() && !p.activo(), "ya no se vende la presentación " + p.nombre())
                    .si(!v.activo() && p.activo(), "se vuelve a vender la presentación " + p.nombre());
        }
        for (Presentacion v : antes.presentaciones()) {
            x.si(ahora.presentaciones().stream().noneMatch(p -> p.id().equals(v.id())),
                    "se quitó la presentación " + v.nombre());
        }
        return x.texto();
    }

    private static String cuandoSeVende(ProductoCatalogo p) {
        Temporada t = p.temporada();
        return p.disponibilidad() != Disponibilidad.TEMPORADA || t == null ? p.disponibilidad().nombre()
                : "del " + EnPalabras.fecha(t.desde()) + " al " + EnPalabras.fecha(t.fin())
                + (t.repite() ? ", " + t.describirRepeticion() : "");
    }

    private static String peso(ProductoCatalogo p) {
        return p.gramajeGramos() == null || p.gramajeGramos().signum() == 0 ? null : Masa.formatear(p.gramajeGramos());
    }

    private static String aviso(com.cremerias.puntoventa.model.AvisoSinVenta a) {
        return a == null ? null : a.describir() + " (" + a.destinatarios() + ")";
    }

    private static String numero(BigDecimal n) {
        return n == null ? null : n.stripTrailingZeros().toPlainString();
    }

    private static String porcentaje(BigDecimal n) {
        return n == null || n.signum() == 0 ? null : numero(n) + " %";
    }
}
