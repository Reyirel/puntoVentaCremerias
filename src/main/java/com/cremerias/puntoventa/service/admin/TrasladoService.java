package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.Ids;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Mandar mercancía de una tienda a otra sin que pase por el almacén. En los libros son los dos documentos de siempre
 * (la tienda la devuelve y se surte a la otra), hechos juntos o ninguno: así la segunda tienda confirma lo que le llegó
 * como en cualquier surtido y el costo que traía la mercancía se conserva.
 */
public class TrasladoService {

    public record Linea(ProductoCatalogo producto, BigDecimal cantidad) {
    }

    /** Con esto se reconoce después que un surtido vino de otra tienda y no del almacén. */
    static final String LO_MANDA = "Lo manda ";
    static final String SE_MANDO = "Se mandó a ";

    private final Database database;
    private final DevolucionSucursalService devoluciones;
    private final SurtidoService surtidos;
    private final OrdenRepository ordenes = new OrdenRepository();

    public TrasladoService(Database database, DevolucionSucursalService devoluciones, SurtidoService surtidos) {
        this.database = database;
        this.devoluciones = devoluciones;
        this.surtidos = surtidos;
    }

    /**
     * A cuánto lo va a vender la tienda que recibe: a lo que ya lo vende; si nunca lo ha tenido, a lo que lo vendía la
     * que manda.
     */
    public Map<String, Long> precios(Sucursal origen, Sucursal destino, ProductoCatalogo producto) {
        Map<String, Long> deOrigen = surtidos.preciosSugeridos(origen.id(), producto.id());
        Map<String, Long> deDestino = surtidos.preciosSugeridos(destino.id(), producto.id());
        Map<String, Long> precios = new HashMap<>();
        for (Presentacion p : producto.presentaciones()) {
            Long precio = deDestino.getOrDefault(p.id(), deOrigen.get(p.id()));
            if (p.activo() && precio != null) {
                precios.put(p.id(), precio);
            }
        }
        return precios;
    }

    /**
     * Registra el envío (idempotente por {@code id}). Devuelve el folio con que la otra tienda lo recibe.
     *
     * @param pasarDeuda se le descuenta a la que manda y se le carga a la que recibe
     */
    public String enviar(String id, Sucursal origen, Sucursal destino, List<Linea> lineas, boolean pasarDeuda, Usuario quien) {
        Permisos.exigirAdministrador(quien, "mandar mercancía de una tienda a otra");
        if (origen == null || origen.esAlmacen() || destino == null || destino.esAlmacen()) {
            throw new IllegalArgumentException("Elige de qué tienda sale y a cuál llega.");
        }
        if (origen.id().equals(destino.id())) {
            throw new IllegalArgumentException("Elige dos tiendas distintas.");
        }
        // Un producto en dos renglones es uno solo: así se sabe de qué entrada sale.
        Map<String, Linea> juntas = new LinkedHashMap<>();
        for (Linea l : lineas) {
            if (l.cantidad() == null || l.cantidad().signum() <= 0) {
                throw new IllegalArgumentException("Escribe cuánto se manda de " + l.producto().nombre() + ".");
            }
            juntas.merge(l.producto().id(), l, (a, b) -> new Linea(a.producto(), a.cantidad().add(b.cantidad())));
        }
        List<DevolucionSucursalService.Linea> salen = new ArrayList<>();
        List<SurtidoService.Linea> entran = new ArrayList<>();
        for (Linea l : juntas.values()) {
            BigDecimal cantidad = l.producto().unidad().normalizar(l.cantidad());
            salen.add(new DevolucionSucursalService.Linea(l.producto(), cantidad, EstadoProducto.VENDIBLE));
            entran.add(new SurtidoService.Linea(l.producto(), cantidad, precios(origen, destino, l.producto())));
        }
        SurtidoService.validar(destino, entran);
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            Optional<String> ya = CompraService.folioDe(c, "surtidos", id);
            if (ya.isPresent()) {
                return ya.get();
            }
            String salida = Ids.nuevo();
            // A la que recibe se le carga lo mismo que se le había cobrado a la que manda: no se pierde ni un peso.
            Map<String, Long> importes = new HashMap<>();
            devoluciones.registrar(c, salida, origen, salen, SE_MANDO + destino.nombre(), pasarDeuda, quien, importes);
            Map<String, List<String>> lotes = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT producto_id, lote_destino_id FROM devolucion_sucursal_detalle WHERE devolucion_id = ?")) {
                ps.setString(1, salida);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        lotes.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(rs.getString(2));
                    }
                }
            }
            surtidos.registrar(c, id, destino, pasarDeuda ? SurtidoService.FormaPago.CREDITO : SurtidoService.FormaPago.EFECTIVO,
                    entran, LO_MANDA + origen.nombre(), quien, ordenes.pendientesDe(c, destino.id(), juntas.keySet()), lotes,
                    pasarDeuda ? importes : Map.of(), pasarDeuda);
            return CompraService.folioDe(c, "surtidos", id).orElseThrow();
        });
    }
}
