package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.util.EnPalabras;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Lo que quedó de un producto de temporada cuando ya terminó: la caja ya no lo vende y nadie lo vuelve a ver. Se decide
 * si se regresa al almacén, se da de baja o se vende unos días más.
 *
 * <p>Solo cuenta la mercancía que entró antes de que terminara: lo comprado para la siguiente temporada, y lo que ya se
 * regresó al almacén para guardarlo, no es un sobrante.
 */
public class SobranteTemporadaService {

    /** @param termino el último día en que se vendió */
    public record Sobrante(ProductoCatalogo producto, Sucursal lugar, BigDecimal cantidad, long costoCentavos,
                           LocalDate termino) {
    }

    private final Database database;
    private final Clock reloj;
    private final ProductoAdminService catalogo;
    private final AjusteService ajustes;
    private final ProductoRepository productos = new ProductoRepository();
    private final LoteRepository lotes = new LoteRepository();

    SobranteTemporadaService(Database database, Clock reloj, String dispositivoId, ProductoAdminService catalogo) {
        this.database = database;
        this.reloj = reloj;
        this.catalogo = catalogo;
        this.ajustes = new AjusteService(database, dispositivoId);
    }

    /** Lo que sobró en cada tienda y en el almacén, primero donde hay más dinero parado. */
    public List<Sobrante> listar(Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver lo que sobró de la temporada");
        LocalDate hoy = LocalDate.now(reloj);
        return database.con(c -> {
            List<Sobrante> lista = new ArrayList<>();
            List<Sucursal> lugares = null;
            for (ProductoCatalogo p : productos.listar(c)) {
                Temporada terminada = terminada(p, hoy);
                if (terminada == null) {
                    continue;
                }
                if (lugares == null) {
                    lugares = lugares(c);
                }
                Instant corte = terminada.fin().plusDays(1).atStartOfDay(reloj.getZone()).toInstant();
                for (Sucursal s : lugares) {
                    BigDecimal cantidad = BigDecimal.ZERO;
                    long costo = 0;
                    // Sin lo que viene en camino: eso primero se recibe.
                    for (LoteRepository.Lote l : lotes.enPiso(c, p.id(), s.id())) {
                        if (l.existencia().signum() > 0 && l.fechaIngreso().isBefore(corte)) {
                            cantidad = cantidad.add(l.existencia());
                            costo += l.valor();
                        }
                    }
                    if (cantidad.signum() > 0) {
                        lista.add(new Sobrante(p, s, cantidad, costo, terminada.fin()));
                    }
                }
            }
            lista.sort(Comparator.comparingLong(Sobrante::costoCentavos).reversed());
            return lista;
        });
    }

    /** La temporada que ya terminó, o nulo si hoy se vende, si todavía no ha empezado ninguna o si no es de temporada. */
    private static Temporada terminada(ProductoCatalogo p, LocalDate hoy) {
        Temporada t = p.temporada();
        if (p.disponibilidad() != Disponibilidad.TEMPORADA || t == null || t.vigente(hoy)) {
            return null;
        }
        if (t.vencida(hoy)) {
            return t;
        }
        return t.repite() ? t.anterior() : null; // ya se le pusieron las fechas del siguiente ciclo
    }

    /**
     * Se vuelve a vender en todas las tiendas hasta ese día, para acabárselo. Si la temporada se repite, la siguiente
     * empieza el mismo día de siempre y termina esos mismos días después.
     */
    public String venderHasta(ProductoCatalogo producto, LocalDate hasta, Usuario quien) {
        Permisos.exigirAdministrador(quien, "vender unos días más un producto de temporada");
        LocalDate hoy = LocalDate.now(reloj);
        Temporada t = terminada(producto, hoy);
        if (t == null) {
            throw new IllegalStateException("La temporada de " + producto.nombre() + " no ha terminado.");
        }
        if (hasta == null || hasta.isBefore(hoy)) {
            throw new IllegalArgumentException("Elige hasta qué día se vende: hoy o después.");
        }
        Temporada mas = new Temporada(t.desde(), hasta, t.repetirCada(), t.repetirUnidad());
        if (t.repite() && !hasta.isBefore(t.siguiente().desde())) {
            throw new IllegalArgumentException("La siguiente temporada empieza el " + EnPalabras.fecha(t.siguiente().desde())
                    + ": elige un día antes.");
        }
        return catalogo.renovarTemporada(producto, mas, quien);
    }

    /** Se tira lo que sobró en ese lugar. Cuenta como pérdida, igual que lo dañado. Se puede repetir con el mismo id. */
    public String darDeBaja(String ajusteId, Sobrante s, Usuario quien) {
        Permisos.exigirAdministrador(quien, "dar de baja mercancía");
        return ajustes.registrar(ajusteId, s.lugar(), s.producto(), AjusteService.Motivo.DANO, s.cantidad().negate(), null, null,
                "Sobró de la temporada que terminó el " + EnPalabras.fecha(s.termino()), quien);
    }

    private static List<Sucursal> lugares(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT id, codigo, nombre, direccion, telefono, activo, es_almacen FROM sucursales
                WHERE eliminado_en IS NULL AND activo = 1 AND tipo <> 'RUTA' ORDER BY nombre COLLATE NOCASE""");
             ResultSet rs = ps.executeQuery()) {
            List<Sucursal> lista = new ArrayList<>();
            while (rs.next()) {
                lista.add(new Sucursal(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getBoolean(6), rs.getBoolean(7)));
            }
            return lista;
        }
    }
}
