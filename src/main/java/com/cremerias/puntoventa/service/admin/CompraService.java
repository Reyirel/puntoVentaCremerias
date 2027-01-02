package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.CaducidadRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Cambios;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Compras a proveedores: un documento (proveedor, nota, fecha) con varias líneas. Cada línea crea su
 * lote en el almacén con su propio costo, todo en una sola transacción (si algo falla no queda nada a
 * medias). Las bonificaciones del proveedor (mercancía sin costo por volumen) se registran aparte de
 * lo pagado, y su costo se reparte: 10 pagadas a $100 y 2 de regalo son 12 piezas por $1,000.
 *
 * <p>También registra las devoluciones a proveedor (salen del lote de la compra o PEPS).
 */
public class CompraService {

    /** Cómo se valuó la mercancía bonificada. Las compras nuevas siempre reparten el costo. */
    public enum PoliticaBonificacion {
        /** El costo por unidad baja: importe pagado ÷ todas las unidades recibidas (un solo lote). */
        PRORRATEAR("Repartir el costo entre todo lo recibido"),
        /** Solo en compras de antes: lo bonificado entró en un lote aparte a costo cero. */
        COSTO_CERO("Lo bonificado entra a costo cero");

        private final String nombre;

        PoliticaBonificacion(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    /** Tratamiento financiero de una devolución a proveedor (se acuerda con el proveedor). */
    public enum Tratamiento {
        POR_DEFINIR("Por definir"), NOTA_CREDITO("Nota de crédito del proveedor"), REEMBOLSO("Reembolso"),
        REPOSICION("Reposición de mercancía"), SIN_COMPENSACION("Sin compensación");

        private final String nombre;

        Tratamiento(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    public record Proveedor(String id, String nombre, String rfc, String telefono, String contacto, String notas,
                            boolean activo) {
        @Override
        public String toString() {
            return nombre;
        }
    }

    /**
     * Línea de compra en unidades de la presentación comprada (cajas, piezas o kilos).
     *
     * @param presentacion        presentación comprada; {@code null} = la unidad base (pieza o kilo)
     * @param costoUnitarioCentavos lo que cobra el proveedor por cada unidad comprada
     * @param importeExacto       lo que dice la factura por todo el renglón, o null si se calcula: 37.450 kg por
     *                            $4,321.77 no salen exactos multiplicando el costo de un kilo
     */
    public record Linea(ProductoCatalogo producto, Presentacion presentacion, BigDecimal cantidadPagada,
                        BigDecimal cantidadBonificada, long costoUnitarioCentavos, LocalDate caduca, String claveSat,
                        Long importeExacto) {

        public Linea(ProductoCatalogo producto, Presentacion presentacion, BigDecimal cantidadPagada,
                     BigDecimal cantidadBonificada, long costoUnitarioCentavos, LocalDate caduca, String claveSat) {
            this(producto, presentacion, cantidadPagada, cantidadBonificada, costoUnitarioCentavos, caduca, claveSat, null);
        }

        public Linea(ProductoCatalogo producto, Presentacion presentacion, BigDecimal cantidadPagada,
                     BigDecimal cantidadBonificada, long costoUnitarioCentavos) {
            this(producto, presentacion, cantidadPagada, cantidadBonificada, costoUnitarioCentavos, null, null);
        }


        BigDecimal factor() {
            return presentacion == null ? BigDecimal.ONE : presentacion.factor();
        }

        /** Si todo fue regalado, es lo que llegó, a costo cero. */
        Linea sinPagar() {
            return cantidadPagada != null && cantidadPagada.signum() == 0 && cantidadBonificada != null
                    && cantidadBonificada.signum() > 0
                    ? new Linea(producto, presentacion, cantidadBonificada, BigDecimal.ZERO, 0, caduca, claveSat) : this;
        }

        public long importe() {
            long calculado = Dinero.importe(costoUnitarioCentavos, cantidadPagada);
            // Solo puede corregir los centavos que se comió el redondeo, no poner otro precio.
            return importeExacto != null && importeExacto >= 0 && BigDecimal.valueOf(Math.abs(importeExacto - calculado))
                    .compareTo(cantidadPagada.add(BigDecimal.ONE)) <= 0 ? importeExacto : calculado;
        }
    }

    public record Resumen(String id, String folio, Instant fecha, String proveedorId, String proveedor,
                          String documento, LocalDate fechaDocumento, long totalCentavos, int lineas, String usuario,
                          PoliticaBonificacion politica, boolean conBonificacion) {
    }

    public record DetalleLinea(String productoId, String producto, Unidad unidad, String presentacionId, String presentacion, BigDecimal factor,
                               BigDecimal cantidadPagada, BigDecimal cantidadBonificada, long costoUnitarioCentavos,
                               long importeCentavos, BigDecimal recibidaBase, long costoBaseCentavos, String loteId,
                               String loteBonificadoId) {
    }

    public record Detalle(Resumen resumen, List<DetalleLinea> lineas, String notas) {
    }

    /** Una compra para volver a capturarla bien; {@code caducidades} va por lote, solo lo que tiene fecha. */
    public record ParaCorregir(Detalle detalle, Map<String, LocalDate> caducidades) {
    }

    /** Con este motivo se marca lo que se quitó por estar mal capturado: esa compra ya no cuenta en ningún lado. */
    public static final String MAL_CAPTURADA = "Compra mal capturada: ya no cuenta";
    /** Para las consultas que leen {@code compras k}: deja fuera las que se corrigieron o se quitaron. */
    static final String VALE = " k.id NOT IN (SELECT x.compra_id FROM devoluciones_proveedor x"
            + " WHERE x.compra_id IS NOT NULL AND x.motivo = '" + MAL_CAPTURADA + "') ";

    /** Para las consultas que leen {@code devoluciones_proveedor x}: deja fuera las que se deshicieron. */
    private static final String NO_DESHECHA = " NOT EXISTS (SELECT 1 FROM movimientos_inventario q"
            + " WHERE q.referencia_id = x.id AND q.tipo = 'DEVOLUCION_PROVEEDOR' AND q.cantidad > 0) ";

    /** Línea a devolver al proveedor; {@code loteId} nulo = de los lotes de la compra o los más antiguos. */
    public record LineaDevolucion(ProductoCatalogo producto, String loteId, BigDecimal cantidad) {
    }

    public record DevolucionResumen(String id, String folio, Instant fecha, String proveedor, String compraFolio,
                                    String motivo, Tratamiento tratamiento, long costoCentavos, String usuario) {
    }

    /** Más que esto en un renglón es un código de barras escrito como cantidad, no una compra. */
    private static final BigDecimal CANTIDAD_MAXIMA = new BigDecimal("1000000");
    private static final long COSTO_MAXIMO = 100_000_000;

    private final Database database;
    private final String dispositivoId;
    private final String almacenId;
    private final LoteRepository lotes = new LoteRepository();
    private final CaducidadRepository caducidades = new CaducidadRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final com.cremerias.puntoventa.repository.ProductoRepository productos =
            new com.cremerias.puntoventa.repository.ProductoRepository();

    public CompraService(Database database, String dispositivoId, String almacenId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
        this.almacenId = almacenId;
    }

    // ================================================================== proveedores

    public List<Proveedor> proveedores() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT id, nombre, rfc, telefono, contacto, notas, activo FROM proveedores
                    WHERE eliminado_en IS NULL ORDER BY activo DESC, nombre COLLATE NOCASE""");
                 ResultSet rs = ps.executeQuery()) {
                List<Proveedor> lista = new ArrayList<>();
                while (rs.next()) {
                    lista.add(new Proveedor(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getInt(7) == 1));
                }
                return lista;
            }
        });
    }

    /** Crea (id nulo) o edita un proveedor. Devuelve el folio. */
    public String guardarProveedor(String id, String nombre, String rfc, String telefono, String contacto, String notas,
                                   Usuario quien) {
        Permisos.exigirAdministrador(quien, "administrar proveedores");
        String nom = Permisos.exigirTexto(nombre, "Escribe el nombre del proveedor.");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT 1 FROM proveedores WHERE nombre = ? COLLATE NOCASE AND eliminado_en IS NULL AND id <> ?""")) {
                ps.setString(1, nom);
                ps.setString(2, id == null ? "" : id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        throw new IllegalArgumentException("Ya hay un proveedor llamado " + nom + ".");
                    }
                }
            }
            boolean nuevo = id == null;
            String proveedorId = nuevo ? Ids.nuevo() : id;
            String[] antes = nuevo ? null : comoEstaba(c,
                    "SELECT nombre, rfc, telefono, contacto, notas FROM proveedores WHERE id = ?", id, 5);
            String ahora = Tiempo.ahora();
            String sql = nuevo
                    ? "INSERT INTO proveedores (nombre, rfc, telefono, contacto, notas, creado_en, actualizado_en, id) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
                    : "UPDATE proveedores SET nombre = ?, rfc = ?, telefono = ?, contacto = ?, notas = ?, "
                    + "actualizado_en = ? WHERE id = ?";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, nom);
                ps.setString(2, vacio(rfc));
                ps.setString(3, vacio(telefono));
                ps.setString(4, vacio(contacto));
                ps.setString(5, vacio(notas));
                ps.setString(6, ahora);
                if (nuevo) {
                    ps.setString(7, ahora);
                    ps.setString(8, proveedorId);
                } else {
                    ps.setString(7, proveedorId);
                }
                ps.executeUpdate();
            }
            return bitacora.registrar(c, nuevo ? AccionBitacora.PROVEEDOR_CREADO : AccionBitacora.PROVEEDOR_EDITADO,
                    quien, dispositivoId, "proveedores", proveedorId, antes == null ? nom : nom + ": " + new Cambios()
                            .dato("nombre", antes[0], nom).dato("RFC", antes[1], rfc).dato("teléfono", antes[2], telefono)
                            .dato("contacto", antes[3], contacto).dato("notas", antes[4], notas).texto());
        });
    }

    /** Los datos de ese registro, en el orden pedido; vacíos si no está. */
    private static String[] comoEstaba(Connection c, String consulta, String id, int cuantos) throws SQLException {
        String[] datos = new String[cuantos];
        try (PreparedStatement ps = c.prepareStatement(consulta)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    for (int i = 0; i < cuantos; i++) {
                        datos[i] = rs.getString(i + 1);
                    }
                }
            }
        }
        return datos;
    }

    public String cambiarActivoProveedor(Proveedor proveedor, boolean activo, Usuario quien) {
        Permisos.exigirAdministrador(quien, "administrar proveedores");
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE proveedores SET activo = ?, actualizado_en = ? WHERE id = ?")) {
                ps.setInt(1, activo ? 1 : 0);
                ps.setString(2, Tiempo.ahora());
                ps.setString(3, proveedor.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.PROVEEDOR_EDITADO, quien, dispositivoId, "proveedores",
                    proveedor.id(), proveedor.nombre() + (activo ? " habilitado" : " deshabilitado"));
        });
    }

    // ================================================================== compras

    /**
     * Registra la compra completa. {@code compraId} lo genera la pantalla al abrir el formulario: si se
     * manda dos veces (doble clic, reintento), la segunda devuelve la compra ya registrada sin duplicarla.
     */
    public Detalle registrar(String compraId, Proveedor proveedor, String documento, LocalDate fechaDocumento,
                             List<Linea> capturadas, String notas, Usuario quien) {
        return registrar(compraId, proveedor, documento, fechaDocumento, capturadas, notas, quien, null);
    }

    private Detalle registrar(String compraId, Proveedor proveedor, String documento, LocalDate fechaDocumento,
                              List<Linea> capturadas, String notas, Usuario quien, Instant cuando) {
        Permisos.exigirAdministrador(quien, "registrar compras");
        if (compraId == null || compraId.isBlank()) {
            throw new IllegalArgumentException("Algo falló al guardar. Cierra esta ventana y vuelve a intentarlo.");
        }
        if (proveedor == null) {
            throw new IllegalArgumentException("Elige el proveedor.");
        }
        if (capturadas == null || capturadas.isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un producto.");
        }
        if (almacenId == null) {
            throw new IllegalStateException("No hay almacén central para recibir la compra.");
        }
        List<Linea> lineas = capturadas.stream().map(Linea::sinPagar).toList();
        // Al corregir, el proveedor o el producto pudieron deshabilitarse después: esa compra sí se hizo.
        boolean corrige = cuando != null;
        for (Linea l : lineas) {
            validar(l, corrige);
        }
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            if (existe(c, "compras", compraId)) {
                return null; // Ya se registró (doble clic o reintento): no se repite.
            }
            if (!corrige && !proveedorActivo(c, proveedor.id())) {
                throw new IllegalArgumentException("El proveedor " + proveedor.nombre() + " no está activo.");
            }
            PoliticaBonificacion politica = PoliticaBonificacion.PRORRATEAR;
            String folio = bitacora.siguienteFolio(c, AccionBitacora.COMPRA.prefijo(), dispositivoId);
            long total = lineas.stream().mapToLong(Linea::importe).sum();
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO compras (id, folio, proveedor_id, sucursal_id, documento, fecha_documento,
                                         politica_bonificacion, total_centavos, notas, usuario_id, fecha)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, compraId);
                ps.setString(2, folio);
                ps.setString(3, proveedor.id());
                ps.setString(4, almacenId);
                ps.setString(5, vacio(documento));
                ps.setString(6, fechaDocumento == null ? null : fechaDocumento.toString());
                ps.setString(7, politica.name());
                ps.setLong(8, total);
                ps.setString(9, vacio(notas));
                ps.setString(10, quien.id());
                ps.setString(11, cuando == null ? Tiempo.ahora() : Tiempo.formatear(cuando));
                ps.executeUpdate();
            }
            int renglon = 1;
            long bonificadas = 0;
            for (Linea l : lineas) {
                registrarLinea(c, compraId, folio, renglon++, l, quien);
                if (l.cantidadBonificada().signum() > 0) {
                    bonificadas++;
                }
            }
            bitacora.registrar(c, AccionBitacora.COMPRA, quien, dispositivoId, "compras", compraId,
                    proveedor.nombre() + (vacio(documento) == null ? "" : " · nota " + documento.strip()) + ": "
                            + EnPalabras.plural(lineas.size(), "producto", "productos") + ", total " + Dinero.formatear(total)
                            + (bonificadas == 0 ? "" : " · " + bonificadas + " con bonificación ("
                            + politica.nombre().toLowerCase() + ")"), folio);
            return null;
        });
        return detalle(compraId);
    }

    /** Los datos de una compra mal capturada, para abrirla ya llena. Si ya no se puede corregir, dice por qué. */
    public ParaCorregir paraCorregir(String compraId) {
        return database.con(c -> {
            Detalle d = detalle(compraId);
            exigirCompleta(c, d);
            Map<String, LocalDate> fechas = new java.util.HashMap<>();
            for (DetalleLinea l : d.lineas()) {
                LocalDate caduca = caducidades.fecha(c, l.loteId());
                if (caduca != null) {
                    fechas.put(l.loteId(), caduca);
                }
            }
            return new ParaCorregir(d, fechas);
        });
    }

    /**
     * Cambia una compra mal capturada por la buena, con la misma fecha: o quedan las dos cosas, o ninguna. Solo si
     * todo sigue en el almacén. Si {@code nuevaId} ya está registrada no se repite.
     */
    public Detalle corregir(String malaId, String nuevaId, Proveedor proveedor, String documento, LocalDate fechaDocumento,
                            List<Linea> lineas, String notas, Usuario quien) {
        return database.todoJunto(() -> {
            if (!database.<Boolean>con(c -> existe(c, "compras", nuevaId))) {
                Instant cuando = detalle(malaId).resumen().fecha();
                quitar(malaId, quien);
                registrar(nuevaId, proveedor, documento, fechaDocumento, lineas, notas, quien, cuando);
            }
            return detalle(nuevaId);
        });
    }

    /** Quita una compra que no era (se capturó dos veces): su mercancía sale del almacén y deja de contar. */
    public String quitar(String compraId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "corregir compras");
        return database.todoJunto(() -> {
            Detalle d = detalle(compraId);
            database.con(c -> {
                exigirCompleta(c, d);
                return null;
            });
            Map<String, LineaDevolucion> todo = new java.util.LinkedHashMap<>();
            for (DetalleLinea l : d.lineas()) {
                ProductoCatalogo p = database.con(c -> productos.porId(c, l.productoId())).orElseThrow();
                todo.merge(p.id(), new LineaDevolucion(p, null, l.recibidaBase()),
                        (x, y) -> new LineaDevolucion(p, null, x.cantidad().add(y.cantidad())));
            }
            Resumen r = d.resumen();
            return devolverAProveedor(Ids.nuevo(), new Proveedor(r.proveedorId(), r.proveedor(), null, null, null, null, true),
                    compraId, List.copyOf(todo.values()), MAL_CAPTURADA, Tratamiento.SIN_COMPENSACION, null, quien);
        });
    }

    /** Solo se corrige lo que sigue entero en el almacén: lo que ya salió lleva su costo a otro lado. */
    private void exigirCompleta(Connection c, Detalle d) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT x.motivo FROM devoluciones_proveedor x WHERE x.compra_id = ? AND" + NO_DESHECHA)) {
            ps.setString(1, d.resumen().id());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    throw new IllegalStateException(MAL_CAPTURADA.equals(rs.getString(1)) ? "Esa compra ya se había corregido."
                            : "De esta compra ya se regresó algo al proveedor, así que ya no se puede corregir aquí. "
                            + "Si sobra o falta mercancía, arréglala en «Ajustes».");
                }
            }
        }
        for (DetalleLinea l : d.lineas()) {
            BigDecimal queda = BigDecimal.ZERO;
            for (LoteRepository.Lote lote : lotes.deProducto(c, l.productoId(), almacenId)) {
                if (lote.id().equals(l.loteId()) || lote.id().equals(l.loteBonificadoId())) {
                    queda = queda.add(lote.existencia());
                }
            }
            if (queda.compareTo(l.recibidaBase()) < 0) {
                throw new IllegalStateException("Ya salió del almacén parte de «" + l.producto() + "» de esta compra, así que ya "
                        + "no se puede corregir aquí. Si sobra o falta mercancía, arréglala en «Ajustes».");
            }
        }
    }

    private void registrarLinea(Connection c, String compraId, String folio, int renglon, Linea l,
                                Usuario quien) throws SQLException {
        caducidades.exigirFecha(c, l.producto().id(), l.producto().nombre(), l.caduca());
        Unidad unidad = l.producto().unidad();
        BigDecimal pagadaBase = unidad.normalizar(l.cantidadPagada().multiply(l.factor()));
        BigDecimal bonificadaBase = unidad.normalizar(l.cantidadBonificada().multiply(l.factor()));
        BigDecimal recibidaBase = pagadaBase.add(bonificadaBase);
        long importe = l.importe();
        long costoBase = costoPorUnidad(importe, recibidaBase);
        String loteId = lotes.insertar(c, folio, l.producto().id(), almacenId, "ENTRADA", compraId, recibidaBase, costoBase,
                quien.id());
        inventario.registrar(c, l.producto().id(), almacenId, loteId, "COMPRA", recibidaBase, compraId, quien.id(),
                "Compra " + folio);
        if (l.caduca() != null) {
            caducidades.poner(c, loteId, l.caduca(), quien.id());
        }
        ClaveSatService.deFactura(c, l.producto().id(), l.claveSat(), quien.id());
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO compra_detalle (id, compra_id, renglon, producto_id, presentacion_id, factor, cantidad_pagada,
                                            cantidad_bonificada, costo_unitario_centavos, importe_centavos,
                                            cantidad_recibida_base, costo_base_centavos, lote_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, Ids.nuevo());
            ps.setString(2, compraId);
            ps.setInt(3, renglon);
            ps.setString(4, l.producto().id());
            ps.setString(5, l.presentacion() == null ? null : l.presentacion().id());
            ps.setBigDecimal(6, l.factor());
            ps.setBigDecimal(7, l.cantidadPagada());
            ps.setBigDecimal(8, l.cantidadBonificada());
            ps.setLong(9, l.costoUnitarioCentavos());
            ps.setLong(10, importe);
            ps.setBigDecimal(11, recibidaBase);
            ps.setLong(12, costoBase);
            ps.setString(13, loteId);
            ps.executeUpdate();
        }
    }

    /** Costo por unidad base redondeado al centavo (el lote guarda centavos por pieza o por kilo). */
    static long costoPorUnidad(long importe, BigDecimal unidadesBase) {
        return BigDecimal.valueOf(importe).divide(unidadesBase, 0, RoundingMode.HALF_UP).longValueExact();
    }

    private static void validar(Linea l, boolean corrige) {
        if (l.producto() == null) {
            throw new IllegalArgumentException("Elige el producto de cada línea.");
        }
        String nombre = l.producto().nombre();
        if (!corrige && !l.producto().sePuedeSurtir()) {
            throw new IllegalArgumentException(nombre + " no está activo.");
        }
        if (l.presentacion() != null && !l.presentacion().productoId().equals(l.producto().id())) {
            throw new IllegalArgumentException("La presentación no es de " + nombre + ".");
        }
        if (l.cantidadPagada() == null || l.cantidadPagada().signum() <= 0) {
            throw new IllegalArgumentException("Escribe cuánto llegó de " + nombre + ".");
        }
        if (l.cantidadBonificada() == null || l.cantidadBonificada().signum() < 0) {
            throw new IllegalArgumentException("La cantidad bonificada de " + nombre + " no puede ser negativa.");
        }
        if (l.costoUnitarioCentavos() < 0) {
            throw new IllegalArgumentException("El costo de " + nombre + " no puede ser negativo.");
        }
        if (l.cantidadPagada().add(l.cantidadBonificada()).multiply(l.factor()).compareTo(CANTIDAD_MAXIMA) > 0) {
            throw new IllegalArgumentException("Revisa la cantidad de " + nombre + ": es demasiado grande.");
        }
        if (l.costoUnitarioCentavos() > COSTO_MAXIMO) {
            throw new IllegalArgumentException("Revisa el costo de " + nombre + ": es demasiado grande.");
        }
        if (l.producto().unidad() == Unidad.PZA) {
            BigDecimal base = l.cantidadPagada().add(l.cantidadBonificada()).multiply(l.factor());
            if (base.stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException(nombre + " se cuenta por piezas: la cantidad debe dar piezas enteras.");
            }
        }
    }

    public List<Resumen> listar(LocalDate desde, LocalDate hasta, String proveedorId) {
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT_RESUMEN + """
                     WHERE k.fecha >= ? AND k.fecha < ? AND (? IS NULL OR k.proveedor_id = ?) AND""" + VALE + """
                     ORDER BY k.fecha DESC""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, proveedorId);
                ps.setString(4, proveedorId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Resumen> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(resumen(rs));
                    }
                    return lista;
                }
            }
        });
    }

    /** Cómo va un pago hecho con dinero de la caja contra la compra de esa nota. */
    public enum EstadoPago {
        CUADRA("Cuadra con su compra"), FALTA("Pago parcial"), DE_MAS("Se pagó de más"),
        SIN_COMPRA("Sin compra registrada"), SIN_NOTA("Sin número de nota");

        private final String nombre;

        EstadoPago(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }
    }

    /**
     * Retiro de una caja para pagarle a un proveedor.
     *
     * @param compraFolio      compra con esa nota de ese proveedor; nulo si no hay
     * @param diferenciaCentavos todo lo pagado de esa nota menos lo que dice la compra
     */
    public record PagoEnCaja(String id, java.time.Instant fecha, String sucursal, String cajero, String autorizo,
                             long montoCentavos, String proveedor, String nota, String compraFolio,
                             long diferenciaCentavos, EstadoPago estado) {
    }

    /** Pagos a proveedores que salieron de las cajas en el periodo, comparados con sus compras. */
    public List<PagoEnCaja> pagosEnCaja(LocalDate desde, LocalDate hasta, Usuario quien) {
        Permisos.exigirAdministrador(quien, "revisar los pagos a proveedores");
        ZoneId zona = ZoneId.systemDefault();
        java.time.Instant inicio = desde.atStartOfDay(zona).toInstant();
        java.time.Instant fin = hasta.plusDays(1).atStartOfDay(zona).toInstant();
        return database.con(c -> {
            // Una nota puede traer varias compras (llegó en partes): se suma.
            Map<String, Long> comprado = new java.util.HashMap<>();
            Map<String, String> folios = new java.util.HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT v.nombre, k.documento,
                           -- Lo que se le regresó con nota de crédito ya no se le paga.
                           k.total_centavos - COALESCE((SELECT SUM(x.total_costo_centavos) FROM devoluciones_proveedor x
                                                        WHERE x.compra_id = k.id AND x.tratamiento = 'NOTA_CREDITO'
                                                        AND """ + NO_DESHECHA + """
                           ), 0),
                           k.folio
                    FROM compras k
                    JOIN proveedores v ON v.id = k.proveedor_id WHERE k.documento IS NOT NULL AND""" + VALE
                    + "ORDER BY k.fecha");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String clave = claveNota(rs.getString(1), rs.getString(2));
                    comprado.merge(clave, rs.getLong(3), Long::sum);
                    folios.merge(clave, rs.getString(4), (a, b) -> a + ", " + b);
                }
            }
            record Retiro(String id, java.time.Instant fecha, String sucursal, String cajero, String autorizo, long monto,
                          com.cremerias.puntoventa.model.PagoProveedor pago) {
            }
            List<Retiro> retiros = new ArrayList<>();
            Map<String, Long> pagado = new java.util.HashMap<>();
            // Sin límite de fechas: una nota se puede pagar en varios días.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT m.id, m.fecha, COALESCE(s.nombre, '—'), COALESCE(u.nombre_completo, '—'), q.nombre_completo,
                           m.monto_centavos, m.concepto
                    FROM movimientos_caja m
                    JOIN turnos_caja t ON t.id = m.turno_id
                    LEFT JOIN sucursales s ON s.id = t.sucursal_id
                    LEFT JOIN usuarios u ON u.id = m.usuario_id
                    LEFT JOIN usuarios q ON q.id = m.autorizado_por
                    WHERE m.tipo = 'RETIRO' AND m.concepto LIKE ? ORDER BY m.fecha DESC""")) {
                ps.setString(1, com.cremerias.puntoventa.model.PagoProveedor.CONCEPTO + "%");
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        var pago = com.cremerias.puntoventa.model.PagoProveedor.leer(rs.getString(7));
                        if (pago == null) {
                            continue;
                        }
                        Retiro r = new Retiro(rs.getString(1), Tiempo.leer(rs.getString(2)), rs.getString(3),
                                rs.getString(4), rs.getString(5), rs.getLong(6), pago);
                        retiros.add(r);
                        if (pago.nota() != null) {
                            pagado.merge(claveNota(pago.proveedor(), pago.nota()), r.monto(), Long::sum);
                        }
                    }
                }
            }
            List<PagoEnCaja> lista = new ArrayList<>();
            for (Retiro r : retiros) {
                if (r.fecha().isBefore(inicio) || !r.fecha().isBefore(fin)) {
                    continue;
                }
                String clave = claveNota(r.pago().proveedor(), r.pago().nota());
                Long total = r.pago().nota() == null ? null : comprado.get(clave);
                long diferencia = total == null ? 0 : pagado.get(clave) - total;
                EstadoPago estado = r.pago().nota() == null ? EstadoPago.SIN_NOTA
                        : total == null ? EstadoPago.SIN_COMPRA
                        : diferencia == 0 ? EstadoPago.CUADRA : diferencia < 0 ? EstadoPago.FALTA : EstadoPago.DE_MAS;
                lista.add(new PagoEnCaja(r.id(), r.fecha(), r.sucursal(), r.cajero(), r.autorizo(), r.monto(),
                        r.pago().proveedor(), r.pago().nota(), total == null ? null : folios.get(clave), diferencia, estado));
            }
            return lista;
        });
    }

    /** «Lala» con la nota «A-12» es lo mismo que «LALA» con «Factura a 12». */
    private static String claveNota(String proveedor, String nota) {
        return soloLetras(proveedor) + "|" + numeroDeNota(nota);
    }

    /** El puro número, sin «Factura», «Nota», «Folio»… delante: cada quien lo escribe a su modo. */
    static String numeroDeNota(String nota) {
        String limpia = nota == null ? "" : java.text.Normalizer.normalize(nota, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT)
                .replaceAll("\\b(factura|fact|fac|nota|remision|rem|ticket|folio|numero|num|no|de|compra|venta)\\b", " ");
        String numero = soloLetras(limpia);
        return numero.isEmpty() ? soloLetras(nota) : numero;
    }

    private static String soloLetras(String t) {
        return t == null ? "" : java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD)
                .replaceAll("[^A-Za-z0-9]", "").toLowerCase(java.util.Locale.ROOT);
    }

    /** A quién se le compró la última vez ese producto: casi siempre se le vuelve a comprar. */
    public Optional<String> ultimoProveedor(String productoId) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT k.proveedor_id
                    FROM compra_detalle d
                    JOIN compras k ON k.id = d.compra_id
                    WHERE d.producto_id = ? AND k.proveedor_id IS NOT NULL AND""" + VALE + """
                    ORDER BY k.fecha DESC, k.rowid DESC
                    LIMIT 1""")) {
                ps.setString(1, productoId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getString(1)) : Optional.<String>empty();
                }
            }
        });
    }

    /**
     * Costo unitario de la compra más reciente de este producto en esta presentación (nula = por la
     * unidad del producto). Sirve de propuesta al capturar una compra nueva: casi siempre se repite.
     */
    public Optional<Long> ultimoCosto(String productoId, String presentacionId) {
        return ultimoCosto(productoId, presentacionId, null);
    }

    /** @param sinContar la compra que se está corrigiendo: su costo es justo el que puede estar mal; nula si ninguna */
    public Optional<Long> ultimoCosto(String productoId, String presentacionId, String sinContar) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.costo_unitario_centavos
                    FROM compra_detalle d
                    JOIN compras k ON k.id = d.compra_id
                    WHERE d.producto_id = ? AND d.presentacion_id IS ? AND d.cantidad_pagada > 0
                      AND d.costo_unitario_centavos > 0 -- lo regalado no dice cuánto cuesta
                      AND k.id IS NOT ? AND""" + VALE + """
                    ORDER BY k.fecha DESC, k.rowid DESC
                    LIMIT 1""")) {
                ps.setString(1, productoId);
                ps.setString(2, presentacionId);
                ps.setString(3, sinContar);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getLong(1)) : Optional.<Long>empty();
                }
            }
        });
    }

    /** Lo que costó lo último que entró al almacén sin compra («Lo que ya tenía»), en la presentación que se compra. */
    public Optional<Long> costoEnAlmacen(String productoId, BigDecimal factor) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT costo_unitario_centavos FROM lotes
                    WHERE producto_id = ? AND sucursal_id = ? AND costo_unitario_centavos > 0
                    ORDER BY fecha_ingreso DESC, rowid DESC LIMIT 1""")) {
                ps.setString(1, productoId);
                ps.setString(2, almacenId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(factor.multiply(BigDecimal.valueOf(rs.getLong(1)))
                            .setScale(0, java.math.RoundingMode.HALF_UP).longValue()) : Optional.<Long>empty();
                }
            }
        });
    }

    /** Lo que se le compró la última vez a un proveedor: cada producto en la presentación en que vino. */
    public record Comprado(String productoId, String presentacionId) {
    }

    public List<Comprado> ultimaCompra(String proveedorId) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT DISTINCT d.producto_id, d.presentacion_id FROM compra_detalle d
                    WHERE d.compra_id = (SELECT k.id FROM compras k WHERE k.proveedor_id = ? AND""" + VALE + """
                                         ORDER BY k.fecha DESC, k.rowid DESC LIMIT 1)
                    ORDER BY d.renglon""")) {
                ps.setString(1, proveedorId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Comprado> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new Comprado(rs.getString(1), rs.getString(2)));
                    }
                    return lista;
                }
            }
        });
    }

    /** La compra que ya se registró con esa nota o factura del mismo proveedor, para no meterla dos veces. */
    public Optional<Resumen> conDocumento(String proveedorId, String documento) {
        if (documento == null || documento.isBlank()) {
            return Optional.empty();
        }
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT_RESUMEN + """
                     WHERE k.proveedor_id = ? AND k.documento IS NOT NULL AND""" + VALE + """
                     ORDER BY k.fecha DESC""")) {
                ps.setString(1, proveedorId);
                String numero = numeroDeNota(documento);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Resumen r = resumen(rs);
                        if (numero.equals(numeroDeNota(r.documento()))) {
                            return Optional.of(r);
                        }
                    }
                    return Optional.<Resumen>empty();
                }
            }
        });
    }

    public Detalle detalle(String compraId) {
        return database.con(c -> {
            Resumen resumen;
            String notas;
            try (PreparedStatement ps = c.prepareStatement(SELECT_RESUMEN + " WHERE k.id = ?")) {
                ps.setString(1, compraId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("No existe la compra.");
                    }
                    resumen = resumen(rs);
                    notas = rs.getString("notas");
                }
            }
            List<DetalleLinea> lineas = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT d.producto_id, p.nombre, p.unidad, d.presentacion_id, pr.nombre AS presentacion, d.factor, d.cantidad_pagada,
                           d.cantidad_bonificada, d.costo_unitario_centavos, d.importe_centavos, d.cantidad_recibida_base,
                           d.costo_base_centavos, d.lote_id, d.lote_bonificado_id
                    FROM compra_detalle d
                    JOIN productos p ON p.id = d.producto_id
                    LEFT JOIN presentaciones pr ON pr.id = d.presentacion_id
                    WHERE d.compra_id = ? ORDER BY d.renglon""")) {
                ps.setString(1, compraId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Unidad unidad = Unidad.valueOf(rs.getString("unidad"));
                        lineas.add(new DetalleLinea(rs.getString("producto_id"), rs.getString("nombre"), unidad,
                                rs.getString("presentacion_id"), rs.getString("presentacion"), decimal(rs, "factor"), decimal(rs, "cantidad_pagada"),
                                decimal(rs, "cantidad_bonificada"), rs.getLong("costo_unitario_centavos"),
                                rs.getLong("importe_centavos"), decimal(rs, "cantidad_recibida_base"),
                                rs.getLong("costo_base_centavos"), rs.getString("lote_id"),
                                rs.getString("lote_bonificado_id")));
                    }
                }
            }
            return new Detalle(resumen, lineas, notas);
        });
    }

    private static final String SELECT_RESUMEN = """
            SELECT k.id, k.folio, k.fecha, k.proveedor_id, v.nombre AS proveedor, k.documento, k.fecha_documento,
                   k.total_centavos, k.politica_bonificacion, k.notas, u.nombre_completo AS usuario,
                   (SELECT COUNT(*) FROM compra_detalle d WHERE d.compra_id = k.id) AS lineas,
                   (SELECT COUNT(*) FROM compra_detalle d WHERE d.compra_id = k.id AND d.cantidad_bonificada > 0) AS bonificadas
            FROM compras k
            JOIN proveedores v ON v.id = k.proveedor_id
            JOIN usuarios u ON u.id = k.usuario_id
            """;

    private static Resumen resumen(ResultSet rs) throws SQLException {
        String fechaDocumento = rs.getString("fecha_documento");
        return new Resumen(rs.getString("id"), rs.getString("folio"), Tiempo.leer(rs.getString("fecha")),
                rs.getString("proveedor_id"), rs.getString("proveedor"), rs.getString("documento"),
                fechaDocumento == null ? null : LocalDate.parse(fechaDocumento), rs.getLong("total_centavos"),
                rs.getInt("lineas"), rs.getString("usuario"),
                PoliticaBonificacion.valueOf(rs.getString("politica_bonificacion")), rs.getInt("bonificadas") > 0);
    }

    // ================================================================== devoluciones a proveedor

    /**
     * Devuelve mercancía del almacén al proveedor. Sale del lote indicado, si no de los lotes de la
     * compra y si no de los más antiguos; siempre primero lo que ya caducó. Idempotente por {@code devolucionId}. Devuelve el folio.
     */
    public String devolverAProveedor(String devolucionId, Proveedor proveedor, String compraId,
                                     List<LineaDevolucion> lineas, String motivo, Tratamiento tratamiento,
                                     String evidencia, Usuario quien) {
        Permisos.exigirAdministrador(quien, "devolver mercancía al proveedor");
        String motivoLimpio = Permisos.exigirTexto(motivo, "Escribe el motivo de la devolución.");
        if (proveedor == null) {
            throw new IllegalArgumentException("Elige el proveedor.");
        }
        if (lineas == null || lineas.isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un producto.");
        }
        for (LineaDevolucion l : lineas) {
            if (l.cantidad() == null || l.cantidad().signum() <= 0) {
                throw new IllegalArgumentException("La cantidad de " + l.producto().nombre() + " debe ser mayor a cero.");
            }
            Cantidades.exigirCompletas(l.producto().nombre(), l.producto().unidad(), l.cantidad());
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> yaRegistrada = folioDe(c, "devoluciones_proveedor", devolucionId);
            if (yaRegistrada.isPresent()) {
                return yaRegistrada.get();
            }
            String folio = bitacora.siguienteFolio(c, AccionBitacora.DEVOLUCION_PROVEEDOR.prefijo(), dispositivoId);
            List<Object[]> salidas = new ArrayList<>(); // {linea, lote, cantidad, costo}
            long total = 0;
            for (LineaDevolucion l : lineas) {
                for (AlmacenService.SalidaLote s : salida(c, l, compraId)) {
                    salidas.add(new Object[]{l, s});
                    total += s.costoCentavos();
                }
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO devoluciones_proveedor (id, folio, proveedor_id, compra_id, sucursal_id, motivo, tratamiento,
                                                        evidencia, total_costo_centavos, usuario_id, fecha)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setString(1, devolucionId);
                ps.setString(2, folio);
                ps.setString(3, proveedor.id());
                ps.setString(4, compraId);
                ps.setString(5, almacenId);
                ps.setString(6, motivoLimpio);
                ps.setString(7, (tratamiento == null ? Tratamiento.POR_DEFINIR : tratamiento).name());
                ps.setString(8, vacio(evidencia));
                ps.setLong(9, total);
                ps.setString(10, quien.id());
                ps.setString(11, Tiempo.ahora());
                ps.executeUpdate();
            }
            int renglon = 1;
            for (Object[] par : salidas) {
                LineaDevolucion l = (LineaDevolucion) par[0];
                AlmacenService.SalidaLote s = (AlmacenService.SalidaLote) par[1];
                inventario.registrar(c, l.producto().id(), almacenId, s.lote().id(), "DEVOLUCION_PROVEEDOR",
                        s.cantidad().negate(), devolucionId, quien.id(), motivoLimpio);
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO devolucion_proveedor_detalle (id, devolucion_id, renglon, producto_id, lote_id,
                                                                  cantidad, costo_centavos)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""")) {
                    ps.setString(1, Ids.nuevo());
                    ps.setString(2, devolucionId);
                    ps.setInt(3, renglon++);
                    ps.setString(4, l.producto().id());
                    ps.setString(5, s.lote().id());
                    ps.setBigDecimal(6, s.cantidad());
                    ps.setLong(7, s.costoCentavos());
                    ps.executeUpdate();
                }
            }
            bitacora.registrar(c, AccionBitacora.DEVOLUCION_PROVEEDOR, quien, dispositivoId, "devoluciones_proveedor",
                    devolucionId, MAL_CAPTURADA.equals(motivoLimpio) ? "Se quitó la compra " + detalleFolio(c, compraId) + " de "
                            + proveedor.nombre() + " (" + Dinero.formatear(total) + ") porque se capturó mal"
                            : "A " + proveedor.nombre() + ": "
                            + EnPalabras.plural(lineas.size(), "producto", "productos") + ", costo "
                            + Dinero.formatear(total) + " · " + (tratamiento == null ? Tratamiento.POR_DEFINIR : tratamiento)
                            .nombre().toLowerCase() + " · " + motivoLimpio, folio);
            return folio;
        });
    }

    /** Una devolución anotada por error: la mercancía vuelve a las mismas entradas del almacén. Devuelve el folio. */
    public String deshacerDevolucion(String devolucionId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "deshacer una devolución a proveedor");
        record Salio(String productoId, String producto, String loteId, BigDecimal cantidad) {
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            String folio;
            String fecha;
            String proveedor;
            try (PreparedStatement ps = c.prepareStatement("SELECT x.folio, x.fecha, x.motivo, v.nombre," + NO_DESHECHA
                    + "FROM devoluciones_proveedor x JOIN proveedores v ON v.id = x.proveedor_id WHERE x.id = ?")) {
                ps.setString(1, devolucionId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalStateException("Esa devolución ya no existe.");
                    }
                    if (MAL_CAPTURADA.equals(rs.getString(3))) {
                        throw new IllegalStateException("Esa compra se quitó por estar mal capturada: regístrala otra vez.");
                    }
                    if (!rs.getBoolean(5)) {
                        throw new IllegalStateException("Esa devolución ya se había deshecho.");
                    }
                    folio = rs.getString(1);
                    fecha = rs.getString(2);
                    proveedor = rs.getString(4);
                }
            }
            List<Salio> salio = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT m.producto_id, p.nombre, m.lote_id, -m.cantidad FROM movimientos_inventario m
                    JOIN productos p ON p.id = m.producto_id
                    WHERE m.referencia_id = ? AND m.tipo = 'DEVOLUCION_PROVEEDOR'""")) {
                ps.setString(1, devolucionId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        salio.add(new Salio(rs.getString(1), rs.getString(2), rs.getString(3),
                                BigDecimal.valueOf(rs.getDouble(4)).setScale(3, RoundingMode.HALF_UP)));
                    }
                }
            }
            for (Salio s : salio) {
                com.cremerias.puntoventa.service.AjusteService.exigirSinRevisar(c, s.productoId(), s.producto(), almacenId, fecha);
            }
            for (Salio s : salio) {
                inventario.registrar(c, s.productoId(), almacenId, s.loteId(), "DEVOLUCION_PROVEEDOR", s.cantidad(), devolucionId,
                        quien.id(), "Se deshizo la devolución " + folio);
            }
            return bitacora.registrar(c, AccionBitacora.DEVOLUCION_PROVEEDOR, quien, dispositivoId, "devoluciones_proveedor",
                    devolucionId, "Se deshizo la devolución " + folio + " a " + proveedor + ": "
                            + EnPalabras.plural(salio.stream().map(Salio::productoId).distinct().count(), "producto volvió",
                            "productos volvieron") + " al almacén");
        });
    }

    private static String detalleFolio(Connection c, String compraId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT folio FROM compras WHERE id = ?")) {
            ps.setString(1, compraId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "";
            }
        }
    }

    /** Lotes de donde sale la devolución: el elegido, los de la compra o los más antiguos del almacén. */
    private List<AlmacenService.SalidaLote> salida(Connection c, LineaDevolucion l, String compraId) throws SQLException {
        List<LoteRepository.Lote> candidatos = lotes.deProducto(c, l.producto().id(), almacenId);
        if (l.loteId() != null) {
            candidatos = candidatos.stream().filter(lote -> lote.id().equals(l.loteId())).toList();
            if (candidatos.isEmpty()) {
                throw new IllegalArgumentException("El lote elegido no es de " + l.producto().nombre() + " en el almacén.");
            }
        } else if (compraId != null) {
            Set<String> deLaCompra = new LinkedHashSet<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT lote_id, lote_bonificado_id FROM compra_detalle WHERE compra_id = ? AND producto_id = ?""")) {
                ps.setString(1, compraId);
                ps.setString(2, l.producto().id());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        deLaCompra.add(rs.getString(1));
                        if (rs.getString(2) != null) {
                            deLaCompra.add(rs.getString(2));
                        }
                    }
                }
            }
            if (deLaCompra.isEmpty()) {
                throw new IllegalArgumentException(l.producto().nombre() + " no viene en esa compra.");
            }
            candidatos = candidatos.stream().filter(lote -> deLaCompra.contains(lote.id())).toList();
        }
        List<AlmacenService.SalidaLote> salidas = new ArrayList<>();
        BigDecimal restante = l.cantidad();
        BigDecimal disponible = BigDecimal.ZERO;
        for (LoteRepository.Lote lote : com.cremerias.puntoventa.service.Peps.caducadoPrimero(c, candidatos)) {
            if (lote.existencia().signum() <= 0) {
                continue;
            }
            disponible = disponible.add(lote.existencia());
            if (restante.signum() <= 0) {
                continue;
            }
            BigDecimal toma = lote.existencia().min(restante);
            salidas.add(new AlmacenService.SalidaLote(lote, toma, lote.costoDe(toma)));
            restante = restante.subtract(toma);
        }
        if (restante.signum() > 0) {
            throw new IllegalStateException("No hay suficiente " + l.producto().nombre() + " para devolver: hay "
                    + Cantidades.formatear(l.producto().unidad(), disponible.setScale(3, RoundingMode.HALF_UP)) + ".");
        }
        return salidas;
    }

    public List<DevolucionResumen> devolucionesProveedor(LocalDate desde, LocalDate hasta) {
        ZoneId zona = ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT x.id, x.folio, x.fecha, v.nombre, k.folio, x.motivo, x.tratamiento, x.total_costo_centavos,
                           u.nombre_completo
                    FROM devoluciones_proveedor x
                    JOIN proveedores v ON v.id = x.proveedor_id
                    LEFT JOIN compras k ON k.id = x.compra_id
                    JOIN usuarios u ON u.id = x.usuario_id
                    WHERE x.fecha >= ? AND x.fecha < ? AND x.motivo <> ? AND""" + NO_DESHECHA + "ORDER BY x.fecha DESC")) {
                ps.setString(3, MAL_CAPTURADA); // corregir una compra no es regresarle nada al proveedor
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                try (ResultSet rs = ps.executeQuery()) {
                    List<DevolucionResumen> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new DevolucionResumen(rs.getString(1), rs.getString(2), Tiempo.leer(rs.getString(3)),
                                rs.getString(4), rs.getString(5), rs.getString(6), Tratamiento.valueOf(rs.getString(7)),
                                rs.getLong(8), rs.getString(9)));
                    }
                    return lista;
                }
            }
        });
    }

    // ================================================================== utilidades

    static boolean existe(Connection c, String tabla, String id) throws SQLException {
        // tabla es fija en el código, no viene de datos.
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + tabla + " WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    static Optional<String> folioDe(Connection c, String tabla, String id) throws SQLException {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Algo falló al guardar. Cierra esta ventana y vuelve a intentarlo.");
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT folio FROM " + tabla + " WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    private static boolean proveedorActivo(Connection c, String proveedorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM proveedores WHERE id = ? AND activo = 1 AND eliminado_en IS NULL")) {
            ps.setString(1, proveedorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static BigDecimal decimal(ResultSet rs, String columna) throws SQLException {
        BigDecimal valor = BigDecimal.valueOf(rs.getDouble(columna)).setScale(3, RoundingMode.HALF_UP);
        return valor;
    }

    private static String vacio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}
