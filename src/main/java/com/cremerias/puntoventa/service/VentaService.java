package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Escala;
import com.cremerias.puntoventa.model.Escalas;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.PrecioCaja;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Tarifa;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.model.VentaResumen;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.ContadorRepository;
import com.cremerias.puntoventa.repository.InventarioRepository;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.repository.PreciosRepository;
import com.cremerias.puntoventa.repository.TurnoRepository;
import com.cremerias.puntoventa.repository.VentaEsperaRepository;
import com.cremerias.puntoventa.repository.VentaRepository;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Registra y cancela ventas. Todo se guarda de forma atómica en la base local.
 * Cada renglón se surte de los lotes más antiguos primero y se cobra al precio de cada lote; si la
 * cantidad del producto llega a una escala de mayoreo, se aplica su precio (el mismo cálculo que el
 * carrito de la caja). Un derivado con merma (p. ej. queso rebanado) descuenta además su merma del
 * producto original. No se vende más de lo que hay en la sucursal.
 */
public class VentaService {

    private static final Logger log = LoggerFactory.getLogger(VentaService.class);

    /** Lo que se va a cobrar: presentación y cantidad de cada renglón. */
    public record Renglon(Producto producto, BigDecimal cantidad) {
    }

    /**
     * Producto del que se pide más de lo que hay en la sucursal (cantidades en unidad base).
     *
     * @param alcanza lo más que se puede vender, ya escrito como lo ve el cajero; {@code null} si es todo lo que hay
     */
    public record Faltante(String productoId, String nombre, Unidad unidadBase, BigDecimal existencia,
                           BigDecimal pedida, String alcanza) {

        public String mensaje() {
            return existencia.signum() <= 0
                    ? nombre + " ya no tiene existencia"
                    : alcanza != null ? "De " + nombre + " solo " + alcanza // un número basta: el que sí se puede vender
                    : "De " + nombre + " solo hay " + cantidad(existencia) + " y se piden " + cantidad(pedida);
        }

        private String cantidad(BigDecimal base) {
            return unidadBase.formatear(base) + (unidadBase == Unidad.PZA ? " pzas" : "");
        }
    }

    /** La venta pide más de lo que hay de uno o más productos. */
    public static class ExistenciaInsuficienteException extends IllegalStateException {

        private final List<Faltante> faltantes;

        public ExistenciaInsuficienteException(List<Faltante> faltantes) {
            super("No hay existencia suficiente:\n" + String.join("\n",
                    faltantes.stream().map(f -> "• " + f.mensaje() + ".").toList()));
            this.faltantes = List.copyOf(faltantes);
        }

        public List<Faltante> faltantes() {
            return faltantes;
        }
    }

    private final Database database;
    private final String dispositivoId;
    private final VentaRepository ventas = new VentaRepository();
    private final VentaEsperaRepository enCurso = new VentaEsperaRepository();
    private final TurnoRepository turnos = new TurnoRepository();
    private final InventarioRepository inventario = new InventarioRepository();
    private final LoteRepository lotes = new LoteRepository();
    private final ContadorRepository contadores = new ContadorRepository();
    private final PreciosRepository preciosRepo = new PreciosRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final ReabastecimientoAutomatico reabastecimiento = new ReabastecimientoAutomatico();

    public VentaService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    /** Cambio a entregar al cliente, o lanza excepción si los pagos no alcanzan. */
    public static long calcularCambio(long total, List<Pago> pagos) {
        long recibido = 0;
        long efectivo = 0;
        for (Pago pago : pagos) {
            if (pago.recibidoCentavos() < 0) {
                throw new IllegalArgumentException("Los montos no pueden ser negativos.");
            }
            recibido += pago.recibidoCentavos();
            if (pago.metodo() == MetodoPago.EFECTIVO) {
                efectivo += pago.recibidoCentavos();
            }
        }
        if (recibido < total) {
            throw new IllegalArgumentException("Faltan " + Dinero.formatear(total - recibido) + " por cubrir.");
        }
        long cambio = recibido - total;
        if (cambio > efectivo) {
            throw new IllegalArgumentException("Con tarjeta o transferencia no se puede cobrar más del total.");
        }
        return cambio;
    }

    /**
     * Productos de los que la venta pide más de lo que hay; vacío si alcanza todo. Suma las
     * presentaciones de un mismo producto (una caja de 12 y 3 piezas piden 15 piezas) y la merma de
     * los derivados.
     *
     * @param existenciaDe existencia en la sucursal, en unidad base, del producto de una presentación
     */
    public static List<Faltante> faltantes(List<Renglon> renglones, Function<Producto, BigDecimal> existenciaDe) {
        Map<String, BigDecimal> pedida = new LinkedHashMap<>();
        Map<String, Producto> presentacion = new HashMap<>();
        for (Renglon r : renglones) {
            Producto p = r.producto();
            pedida.merge(p.productoId(), p.base(r.cantidad()).add(p.mermaBase(r.cantidad())), BigDecimal::add);
            presentacion.putIfAbsent(p.productoId(), p);
        }
        List<Faltante> faltan = new ArrayList<>();
        pedida.forEach((productoId, base) -> {
            Producto p = presentacion.get(productoId);
            BigDecimal hay = existenciaDe.apply(p).max(BigDecimal.ZERO);
            if (base.compareTo(hay) > 0) {
                // Lo que llevan las otras presentaciones ya está apartado: se dice cuánto cabe de esta.
                BigDecimal otras = renglones.stream()
                        .filter(r -> r.producto().productoId().equals(productoId) && !r.producto().id().equals(p.id()))
                        .map(r -> consumo(r.producto(), r.cantidad())).reduce(BigDecimal.ZERO, BigDecimal::add);
                faltan.add(new Faltante(productoId, p.nombre(), p.unidadBase(), hay, base,
                        alcanza(p, hay, hay.subtract(otras).max(BigDecimal.ZERO))));
            }
        });
        return faltan;
    }

    /** Con merma o en cajas, lo que hay no es lo que se puede vender: se dice cuánto sí. */
    private static String alcanza(Producto p, BigDecimal hay, BigDecimal libre) {
        BigDecimal maximo = queAlcanza(p, libre);
        if (hay.signum() <= 0 || maximo.multiply(p.factor()).compareTo(hay) == 0) {
            return null;
        }
        if (maximo.signum() <= 0) {
            return "no alcanza para esta presentación";
        }
        return "alcanza para " + p.unidad().formatear(maximo) + (p.mermaPct().signum() > 0 ? ", contando su merma" : "");
    }

    /** La cantidad más grande de esta presentación que cabe, con su merma, en lo que hay. */
    private static BigDecimal queAlcanza(Producto p, BigDecimal hay) {
        int decimales = p.unidad() == Unidad.KG ? 3 : 0;
        BigDecimal paso = BigDecimal.ONE.movePointLeft(decimales);
        BigDecimal porUnidad = consumo(p, BigDecimal.ONE);
        BigDecimal cantidad = porUnidad.signum() <= 0 ? BigDecimal.ZERO
                : hay.divide(porUnidad, decimales, RoundingMode.FLOOR);
        while (cantidad.signum() > 0 && consumo(p, cantidad).compareTo(hay) > 0) {
            cantidad = cantidad.subtract(paso);
        }
        return cantidad.max(BigDecimal.ZERO);
    }

    /**
     * Cantidades que sí alcanzan con la existencia, en el mismo orden de los renglones: cada renglón
     * se baja a lo que queda del producto (0 = se quita). Lo de granel se ajusta al gramo.
     */
    public static List<BigDecimal> ajustarAExistencia(List<Renglon> renglones,
                                                      Function<Producto, BigDecimal> existenciaDe) {
        Map<String, BigDecimal> queda = new HashMap<>();
        List<BigDecimal> cantidades = new ArrayList<>();
        for (Renglon r : renglones) {
            Producto p = r.producto();
            BigDecimal hay = queda.computeIfAbsent(p.productoId(), k -> existenciaDe.apply(p).max(BigDecimal.ZERO));
            BigDecimal cantidad = r.cantidad();
            if (consumo(p, cantidad).compareTo(hay) > 0) {
                cantidad = queAlcanza(p, hay);
            }
            queda.put(p.productoId(), hay.subtract(consumo(p, cantidad)));
            cantidades.add(cantidad);
        }
        return cantidades;
    }

    /** Lo que la sede deshabilitó mientras estaba en la venta (o en espera) ya no se cobra. */
    private static void exigirQueSeVendan(Connection c, List<Renglon> renglones) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT 1 FROM presentaciones pr JOIN productos p ON p.id = pr.producto_id
                WHERE pr.id = ? AND pr.activo = 1 AND pr.eliminado_en IS NULL AND p.activo = 1 AND p.eliminado_en IS NULL""")) {
            for (Renglon r : renglones) {
                ps.setString(1, r.producto().id());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalStateException(r.producto().nombre() + " ya no se vende. Quítalo para cobrar lo demás.");
                    }
                }
            }
        }
    }

    private static BigDecimal consumo(Producto p, BigDecimal cantidad) {
        return p.base(cantidad).add(p.mermaBase(cantidad));
    }

    public Ticket registrar(List<Renglon> renglones, List<Pago> pagos, Sesion sesion, Turno turno) {
        return registrar(Ids.nuevo(), renglones, pagos, sesion, turno);
    }

    /** @param ventaId con el que se apartó la mercancía en la nube, si hizo falta */
    public Ticket registrar(String ventaId, List<Renglon> renglones, List<Pago> pagos, Sesion sesion, Turno turno) {
        if (renglones.isEmpty()) {
            throw new IllegalArgumentException("La venta no tiene productos.");
        }
        for (Renglon r : renglones) {
            if (r.cantidad().signum() <= 0) {
                throw new IllegalArgumentException("Cantidad inválida para " + r.producto().nombre());
            }
            if (!r.producto().unidad().esGranel() && r.cantidad().stripTrailingZeros().scale() > 0
                    || r.producto().unidad().normalizar(r.cantidad()).signum() <= 0) {
                throw new IllegalArgumentException(r.producto().nombre() + (r.producto().unidad().esGranel()
                        ? ": la cantidad es demasiado chica." : " se vende por pieza completa."));
            }
        }
        Usuario usuario = sesion.usuario();
        String sucursalId = turno.sucursalId();
        // Con el turno de otra tienda, la venta saldría de la mercancía y de la caja de esa tienda.
        Permisos.exigirAlcance(usuario, sucursalId, "vender");

        long total = database.enTransaccion(c -> {
            turnos.exigirAbierto(c, turno.id());
            Permisos.exigirVigente(c, usuario);
            Set<String> suspendidos = new com.cremerias.puntoventa.repository.SuspensionRepository().deSucursal(c, sucursalId);
            for (Renglon r : renglones) {
                if (suspendidos.contains(r.producto().productoId())) {
                    throw new IllegalStateException(r.producto().nombre() + ": la sede principal decidió que esta tienda ya "
                            + "no lo venda. Quítalo para cobrar lo demás.");
                }
            }
            exigirQueSeVendan(c, renglones);
            // Se vuelven a leer los lotes: el precio y la existencia salen de la base, no de la pantalla.
            Map<String, Map<String, Long>> precios = lotes.preciosDeProductos(c, sucursalId,
                    renglones.stream().map(r -> r.producto().productoId()).toList());
            Map<String, List<LoteRepository.Lote>> lotesPorProducto = new HashMap<>();
            List<Faltante> faltan = faltantes(renglones, p -> lotesPorProducto
                    .computeIfAbsent(p.productoId(), id -> consultarLotes(c, id, sucursalId)).stream()
                    .map(LoteRepository.Lote::existencia)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            if (!faltan.isEmpty()) {
                throw new ExistenciaInsuficienteException(faltan);
            }
            // Escalas de mayoreo de la base (no de la pantalla) y cantidad total de cada producto.
            Map<String, List<Escala>> escalas = new HashMap<>();
            for (Escala e : preciosRepo.escalasDeSucursal(c, sucursalId)) {
                escalas.computeIfAbsent(e.productoId(), k -> new ArrayList<>()).add(e);
            }
            Map<String, BigDecimal> totalesBase = new HashMap<>();
            for (Renglon r : renglones) {
                totalesBase.merge(r.producto().productoId(), r.producto().base(r.cantidad()), BigDecimal::add);
            }
            LocalDate hoy = LocalDate.now();
            Map<String, BigDecimal> consumido = new HashMap<>();
            List<Tarifa.Cotizacion> cotizaciones = new ArrayList<>();
            List<Escalas.Cobro> cobros = new ArrayList<>();
            BigDecimal articulos = BigDecimal.ZERO;
            Map<String, Long> totalesLista = new HashMap<>();
            for (Renglon r : renglones) {
                Producto p = r.producto();
                PreciosLote.Tramos tramos = PreciosLote.de(lotesPorProducto.computeIfAbsent(p.productoId(),
                        id -> consultarLotes(c, id, sucursalId)), precios, p.id());
                if (tramos == null) {
                    throw new IllegalStateException(p.nombre() + " no tiene precio en esta sucursal.");
                }
                Tarifa.Cotizacion cot = Tarifa.cotizar(tramos.tramos(), tramos.extra(), p.factor(), consumido,
                        p.unidad().normalizar(r.cantidad()));
                cotizaciones.add(cot);
                totalesLista.merge(p.productoId(), cot.totalCentavos(), Long::sum);
            }
            for (int i = 0; i < renglones.size(); i++) {
                Renglon r = renglones.get(i);
                Producto p = r.producto();
                List<LoteRepository.Lote> lotesProducto = lotesPorProducto.get(p.productoId());
                PreciosLote.Tramos tramos = PreciosLote.de(lotesProducto, precios, p.id());
                BigDecimal cantidad = p.unidad().normalizar(r.cantidad());
                Tarifa.Cotizacion cot = cotizaciones.get(i);
                // Precio de caja automático con los precios de la base, igual que en el carrito.
                List<PrecioCaja.Caja> cajas = cajasDe(c, p, lotesProducto, precios);
                Map<String, Long> precioPieza = new HashMap<>();
                tramos.tramos().forEach(t -> precioPieza.put(t.loteId(), t.precioCentavos()));
                precioPieza.putIfAbsent(tramos.extra().loteId(), tramos.extra().precioCentavos());
                PrecioCaja.Resultado caja = cajas.isEmpty() ? new PrecioCaja.Resultado(cot.totalCentavos(), null)
                        : PrecioCaja.aplicar(p.factor(), precioPieza, cajas, cot.partes(), cot.totalCentavos());
                List<Escala> suyas = Escalas.deArticulo(escalas.getOrDefault(p.productoId(), List.of()), p.id(),
                        sucursalId);
                List<Escala> alcanzadas = Escalas.alcanzadas(suyas, hoy, totalesBase.get(p.productoId()),
                        totalesLista.get(p.productoId()));
                Escalas.Aplicacion aplicacion = Escalas.conCajas(cot.totalCentavos(), caja, cantidad, alcanzadas,
                        Escalas.promocion(suyas, hoy));
                cobros.add(new Escalas.Cobro(p.productoId(), cajas.isEmpty() ? null : new PrecioCaja.Renglon(p.factor(),
                        precioPieza, cajas, cot.partes(), aplicacion.importe()), aplicacion, caja.detalle()));
                articulos = articulos.add(p.unidad().esGranel() ? BigDecimal.ONE : r.cantidad());
            }

            // Sueltas y paquetes que juntos completan una caja, igual que en el carrito.
            List<Escalas.Aplicacion> aplicaciones = Escalas.juntando(cobros).stream().map(Escalas.Cobro::aplicacion).toList();
            long suma = aplicaciones.stream().mapToLong(Escalas.Aplicacion::importe).sum();
            long cambio = calcularCambio(suma, pagos);
            long pagado = pagos.stream().mapToLong(Pago::recibidoCentavos).sum();
            String folio = siguienteFolio(c, sucursalId, sesion.dispositivoId());
            ventas.insertar(c, new VentaRepository.NuevaVenta(ventaId, folio, turno.id(), sucursalId,
                    sesion.dispositivoId(), usuario.id(), articulos, suma, pagado, cambio));

            Set<String> productos = new LinkedHashSet<>();
            for (int i = 0; i < renglones.size(); i++) {
                Producto p = renglones.get(i).producto();
                BigDecimal cantidad = p.unidad().normalizar(renglones.get(i).cantidad());
                Tarifa.Cotizacion cot = cotizaciones.get(i);
                Escalas.Aplicacion aplicacion = aplicaciones.get(i);
                long precioUnitario = BigDecimal.valueOf(aplicacion.importe())
                        .divide(cantidad, 0, RoundingMode.HALF_UP).longValue();
                long precioLista = BigDecimal.valueOf(aplicacion.importeLista())
                        .divide(cantidad, 0, RoundingMode.HALF_UP).longValue();
                ventas.insertarDetalle(c, ventaId, i + 1, p.productoId(), p.id(), p.nombre(), p.unidad(), cantidad,
                        cantidad.multiply(p.factor()).setScale(3, RoundingMode.HALF_UP), precioUnitario,
                        aplicacion.importe(), precioLista, PreciosRepository.nivelGuardado(aplicacion.nivel()),
                        aplicacion.escala() == null ? null : aplicacion.escala().id());
                for (Tarifa.Parte parte : cot.partes()) {
                    inventario.registrar(c, p.productoId(), sucursalId, parte.loteId(), "VENTA",
                            parte.cantidadBase().negate(), ventaId, usuario.id(), null);
                }
                productos.add(p.productoId());
            }
            // Merma de los derivados (rebanar, empacar): sale del producto original, de los lotes más antiguos.
            for (Renglon r : renglones) {
                Producto p = r.producto();
                BigDecimal merma = p.mermaBase(r.cantidad());
                if (merma.signum() > 0) {
                    registrarMermaDeDerivado(c, p, merma, lotesPorProducto.get(p.productoId()), consumido, sucursalId,
                            ventaId, folio, usuario, sesion.dispositivoId());
                }
            }

            long cambioPendiente = cambio;
            for (Pago pago : pagos) {
                if (pago.recibidoCentavos() == 0) {
                    continue;
                }
                long monto = pago.recibidoCentavos();
                if (pago.metodo() == MetodoPago.EFECTIVO && cambioPendiente > 0) {
                    long descuento = Math.min(cambioPendiente, monto);
                    monto -= descuento;
                    cambioPendiente -= descuento;
                }
                ventas.insertarPago(c, ventaId, pago.metodo(), monto, pago.recibidoCentavos(), pago.referencia());
            }

            for (String productoId : productos) {
                reabastecimiento.revisar(c, sucursalId, productoId, usuario, sesion.dispositivoId());
            }
            // Junto con la venta: si se va la luz justo aquí, o quedó cobrada o sigue en curso, nunca las dos.
            enCurso.eliminarAutoguardado(c, usuario.id());
            return suma;
        });
        log.info("Venta registrada {} por {}", ventaId, Dinero.formatear(total));
        return ticket(ventaId);
    }

    private void perderLoCancelado(Connection c, List<VentaRepository.SalidaLote> salidas, String sucursalId,
                                   String folioVenta, Usuario usuario) throws SQLException {
        String mermaId = Ids.nuevo();
        String productoId = salidas.getFirst().productoId();
        String motivo = "No se pudo volver a vender al cancelar " + folioVenta;
        BigDecimal cantidad = BigDecimal.ZERO;
        long costo = 0;
        for (VentaRepository.SalidaLote s : salidas) {
            cantidad = cantidad.add(s.cantidad());
            costo += Dinero.importe(lotes.costoUnitario(c, s.loteId()), s.cantidad());
            inventario.registrar(c, productoId, sucursalId, s.loteId(), "MERMA", s.cantidad().negate(), mermaId,
                    usuario.id(), motivo);
        }
        insertarMerma(c, mermaId, productoId, sucursalId, cantidad, costo, motivo, usuario, dispositivoId);
    }

    private void insertarMerma(Connection c, String mermaId, String productoId, String sucursalId, BigDecimal cantidad,
                               long costo, String motivo, Usuario usuario, String dispositivo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO mermas (id, folio, producto_id, sucursal_id, cantidad, costo_centavos, motivo, usuario_id, fecha)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, mermaId);
            ps.setString(2, bitacora.siguienteFolio(c, AccionBitacora.MERMA.prefijo(), dispositivo));
            ps.setString(3, productoId);
            ps.setString(4, sucursalId);
            ps.setBigDecimal(5, cantidad);
            ps.setLong(6, costo);
            ps.setString(7, motivo);
            ps.setString(8, usuario.id());
            ps.setString(9, Tiempo.ahora());
            ps.executeUpdate();
        }
    }

    /**
     * Registra la merma de un derivado vendido: sale de los lotes más antiguos del producto original
     * (después de lo vendido) y queda en mermas con su costo, como cualquier otra merma.
     */
    private void registrarMermaDeDerivado(Connection c, Producto p, BigDecimal merma, List<LoteRepository.Lote> lotesPeps,
                                          Map<String, BigDecimal> consumido, String sucursalId, String ventaId,
                                          String folioVenta, Usuario usuario, String dispositivo) throws SQLException {
        String mermaId = Ids.nuevo();
        BigDecimal restante = merma;
        long costo = 0;
        List<Tarifa.Parte> partes = new ArrayList<>();
        for (LoteRepository.Lote lote : lotesPeps) {
            if (restante.signum() <= 0) {
                break;
            }
            BigDecimal disponible = lote.existencia().subtract(consumido.getOrDefault(lote.id(), BigDecimal.ZERO));
            if (disponible.signum() <= 0) {
                continue;
            }
            BigDecimal toma = disponible.min(restante);
            long importe = lote.costoDe(toma, consumido.getOrDefault(lote.id(), BigDecimal.ZERO));
            partes.add(new Tarifa.Parte(lote.id(), toma, importe));
            costo += importe;
            consumido.merge(lote.id(), toma, BigDecimal::add);
            restante = restante.subtract(toma);
        }
        if (restante.signum() > 0) {
            throw new ExistenciaInsuficienteException(List.of(new Faltante(p.productoId(), p.nombre(), p.unidadBase(),
                    BigDecimal.ZERO, merma, null)));
        }
        String motivo = "Merma de " + p.nombre() + " (" + Cantidades.formatear(p.unidadBase(), merma)
                + ") al vender en " + folioVenta;
        insertarMerma(c, mermaId, p.productoId(), sucursalId, merma, costo, motivo, usuario, dispositivo);
        for (Tarifa.Parte parte : partes) {
            inventario.registrar(c, p.productoId(), sucursalId, parte.loteId(), "MERMA", parte.cantidadBase().negate(),
                    mermaId, usuario.id(), "Venta " + folioVenta + " (" + ventaId + ")");
        }
    }

    /**
     * Para el precio de caja automático: las presentaciones mayores del mismo producto y sus precios
     * por lote se leen de la base, no de la pantalla.
     */
    private static List<PrecioCaja.Caja> cajasDe(Connection c, Producto p, List<LoteRepository.Lote> lotesProducto,
                                                 Map<String, Map<String, Long>> precios) {
        if (p.unidad().esGranel() || p.mermaPct().signum() > 0) {
            return List.of();
        }
        List<PrecioCaja.Caja> cajas = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT pr.id, pr.nombre, pr.factor FROM presentaciones pr JOIN productos p ON p.id = pr.producto_id
                WHERE pr.producto_id = ? AND pr.id <> ? AND pr.tipo = 'UNIDAD' AND pr.activo = 1 AND pr.eliminado_en IS NULL
                  AND pr.factor > ? AND 0 = """ + com.cremerias.puntoventa.repository.ProductoRepository.MERMA_PCT)) {
            ps.setString(1, p.productoId());
            ps.setString(2, p.id());
            ps.setDouble(3, p.factor().doubleValue());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    // Igual que en el catálogo: si la caja se dio de alta después, en lo que ya había vale el precio más reciente.
                    PreciosLote.Tramos tramos = PreciosLote.de(lotesProducto, precios, rs.getString("id"));
                    if (tramos != null) {
                        Map<String, Long> porLote = new HashMap<>();
                        tramos.tramos().forEach(t -> porLote.put(t.loteId(), t.precioCentavos()));
                        porLote.putIfAbsent(tramos.extra().loteId(), tramos.extra().precioCentavos());
                        cajas.add(new PrecioCaja.Caja(rs.getString("id"), rs.getString("nombre"),
                                BigDecimal.valueOf(rs.getDouble("factor")).setScale(3, RoundingMode.HALF_UP), porLote));
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return cajas;
    }

    private List<LoteRepository.Lote> consultarLotes(Connection c, String productoId, String sucursalId) {
        try {
            return lotes.paraVender(c, productoId, sucursalId);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public Ticket ticket(String ventaId) {
        return database.con(c -> ventas.ticket(c, ventaId))
                .orElseThrow(() -> new IllegalArgumentException("No existe la venta " + ventaId));
    }

    public List<VentaResumen> delTurno(String turnoId) {
        return database.con(c -> ventas.delTurno(c, turnoId));
    }

    /** Una venta en la consulta de ventas (todas las cajas, por periodo). */
    public record Registro(String id, String folio, java.time.Instant fecha, String sucursal, String cajero,
                           BigDecimal articulos, long totalCentavos, String metodos, boolean cancelada,
                           String motivoCancelacion, long devueltoCentavos, Long costoCentavos) {

        /** Lo que se ganó con la venta; nulo si no se puede saber (cancelada, sin costo o quien ve no es la sede). */
        public Long gananciaCentavos() {
            return cancelada || costoCentavos == null ? null : netoCentavos() - costoCentavos;
        }

        /** Se cobró menos de lo que costó. */
        public boolean conPerdida() {
            return gananciaCentavos() != null && gananciaCentavos() < 0;
        }

        /** Lo que de verdad quedó de la venta. */
        public long netoCentavos() {
            return cancelada ? 0 : totalCentavos - devueltoCentavos;
        }

        public String estado() {
            return cancelada ? "Cancelada" : devueltoCentavos <= 0 ? "Completada"
                    : devueltoCentavos >= totalCentavos ? "Devuelta" : "Con devolución";
        }
    }

    /**
     * Lo que se devolvió a clientes en esas fechas, aunque la venta haya sido de antes: así lo vendido de un día ya
     * pasado no cambia después, y es lo mismo que dicen los indicadores y el corte.
     */
    public long devueltoEn(String sucursalId, LocalDate desde, LocalDate hasta, Usuario quien) {
        if (sucursalId == null) {
            Permisos.exigirAdministrador(quien, "ver las ventas de todas las sucursales");
        } else {
            Permisos.exigirAlcance(quien, sucursalId, "ver las ventas");
        }
        java.time.ZoneId zona = java.time.ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COALESCE(SUM(reembolso_centavos), 0) FROM devoluciones_venta
                    WHERE fecha >= ?1 AND fecha < ?2 AND (?3 IS NULL OR sucursal_id = ?3)""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    /**
     * Lo ganado en esas fechas, con cada devolución restada el día en que se hizo: así la ganancia de un día ya pasado
     * no cambia después y va con lo vendido. Se redondea por sucursal, como en «Indicadores»: juntando todas y
     * redondeando una sola vez, el total no daba igual por un centavo. No cuenta las ventas con algún producto sin costo.
     */
    public long gananciaEn(String sucursalId, LocalDate desde, LocalDate hasta, Usuario quien) {
        Permisos.exigirAdministrador(quien, "ver la ganancia");
        java.time.ZoneId zona = java.time.ZoneId.systemDefault();
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    WITH vendidas AS (
                        SELECT id, sucursal_id, total_centavos FROM ventas
                        WHERE estado = 'COMPLETADA' AND fecha >= ?1 AND fecha < ?2 AND (?3 IS NULL OR sucursal_id = ?3)
                    ), devueltas AS (
                        SELECT d.id, d.venta_id, d.sucursal_id, d.reembolso_centavos FROM devoluciones_venta d
                        JOIN ventas v ON v.id = d.venta_id AND v.estado = 'COMPLETADA'
                        WHERE d.fecha >= ?1 AND d.fecha < ?2 AND (?3 IS NULL OR d.sucursal_id = ?3)
                    ), costos AS (
                        SELECT t.id, SUM(-m.cantidad * l.costo_exacto) AS costo
                        FROM (SELECT id FROM vendidas UNION SELECT venta_id FROM devueltas) t
                        JOIN movimientos_inventario m ON m.referencia_id = t.id AND m.tipo = 'VENTA'
                        JOIN v_lotes l ON l.id = m.lote_id
                        GROUP BY t.id HAVING MIN(l.costo_unitario_centavos) > 0
                    )
                    SELECT COALESCE(SUM(ganado), 0) FROM (
                        SELECT ROUND(SUM(centavos)) AS ganado FROM (
                            SELECT v.sucursal_id, v.total_centavos - k.costo AS centavos
                            FROM vendidas v JOIN costos k ON k.id = v.id
                            UNION ALL
                            SELECT d.sucursal_id, COALESCE((
                                       SELECT SUM(m.cantidad * l.costo_exacto)
                                       FROM movimientos_inventario m JOIN v_lotes l ON l.id = m.lote_id
                                       WHERE m.referencia_id = d.id AND m.tipo = 'DEVOLUCION_CLIENTE'), 0) - d.reembolso_centavos
                            FROM devueltas d JOIN costos k ON k.id = d.venta_id)
                        GROUP BY sucursal_id)""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    /**
     * Ventas de un periodo para consultarlas y ver su ticket. Sin sucursal, las de todas (solo el
     * administrador); con sucursal, las de esa (quien tiene alcance sobre ella).
     */
    public List<Registro> listar(String sucursalId, LocalDate desde, LocalDate hasta, Usuario quien) {
        if (sucursalId == null) {
            Permisos.exigirAdministrador(quien, "ver las ventas de todas las sucursales");
        } else {
            Permisos.exigirAlcance(quien, sucursalId, "ver las ventas");
        }
        java.time.ZoneId zona = java.time.ZoneId.systemDefault();
        boolean conCosto = quien.rol() == com.cremerias.puntoventa.model.Rol.ADMINISTRADOR;
        return database.con(c -> {
            Map<String, Long> costos = conCosto ? costoPorVenta(c,
                    Tiempo.formatear(desde.atStartOfDay(zona).toInstant()),
                    Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant())) : Map.of();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT v.id, v.folio, v.fecha, COALESCE(s.nombre, '—'), COALESCE(u.nombre_completo, '—'),
                           v.articulos, v.total_centavos, v.estado, v.motivo_cancelacion,
                           (SELECT GROUP_CONCAT(metodo, ',') FROM venta_pagos p WHERE p.venta_id = v.id),
                           COALESCE((SELECT SUM(d.reembolso_centavos) FROM devoluciones_venta d
                                     WHERE d.venta_id = v.id), 0)
                    FROM ventas v
                    LEFT JOIN sucursales s ON s.id = v.sucursal_id
                    LEFT JOIN usuarios u ON u.id = v.usuario_id
                    WHERE v.fecha >= ? AND v.fecha < ? AND (? IS NULL OR v.sucursal_id = ?)
                    ORDER BY v.fecha DESC""")) {
                ps.setString(1, Tiempo.formatear(desde.atStartOfDay(zona).toInstant()));
                ps.setString(2, Tiempo.formatear(hasta.plusDays(1).atStartOfDay(zona).toInstant()));
                ps.setString(3, sucursalId);
                ps.setString(4, sucursalId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Registro> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new Registro(rs.getString(1), rs.getString(2), Tiempo.leer(rs.getString(3)),
                                rs.getString(4), rs.getString(5), BigDecimal.valueOf(rs.getDouble(6)),
                                rs.getLong(7), metodos(rs.getString(10)), "CANCELADA".equals(rs.getString(8)),
                                rs.getString(9), rs.getLong(11), costos.get(rs.getString(1))));
                    }
                    return lista;
                }
            }
        });
    }

    /**
     * Lo que costó la mercancía de cada venta del periodo, según la entrada de la que salió, menos lo que regresó en
     * buen estado. No trae las ventas con algún producto sin costo: su ganancia saldría inflada.
     */
    private static Map<String, Long> costoPorVenta(Connection c, String desde, String hasta) throws SQLException {
        Map<String, Long> costos = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT x.venta_id, ROUND(SUM(x.costo)), MIN(x.con_costo) FROM (
                    SELECT v.id AS venta_id, -m.cantidad * l.costo_exacto AS costo,
                           l.costo_unitario_centavos > 0 AS con_costo
                    FROM ventas v
                    JOIN movimientos_inventario m ON m.referencia_id = v.id AND m.tipo = 'VENTA'
                    JOIN v_lotes l ON l.id = m.lote_id
                    WHERE v.fecha >= ?1 AND v.fecha < ?2
                    UNION ALL
                    SELECT v.id, -m.cantidad * l.costo_exacto, 1
                    FROM ventas v
                    JOIN devoluciones_venta d ON d.venta_id = v.id
                    JOIN movimientos_inventario m ON m.referencia_id = d.id AND m.tipo = 'DEVOLUCION_CLIENTE'
                    JOIN v_lotes l ON l.id = m.lote_id
                    WHERE v.fecha >= ?1 AND v.fecha < ?2
                ) x GROUP BY x.venta_id""")) {
            ps.setString(1, desde);
            ps.setString(2, hasta);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (rs.getInt(3) == 1) {
                        costos.put(rs.getString(1), rs.getLong(2));
                    }
                }
            }
        }
        return costos;
    }

    private static String metodos(String lista) {
        if (lista == null || lista.isBlank()) {
            return "";
        }
        LinkedHashSet<String> nombres = new LinkedHashSet<>();
        for (String m : lista.split(",")) {
            try {
                nombres.add(MetodoPago.valueOf(m.strip()).nombre());
            } catch (IllegalArgumentException desconocido) {
                nombres.add(m.strip());
            }
        }
        return String.join(" + ", nombres);
    }

    /**
     * Cancela una venta del turno abierto y regresa los productos a los mismos lotes. El motivo es
     * obligatorio y autoriza un supervisor de la sucursal o el administrador (también se revisa aquí,
     * no solo en la pantalla).
     */
    public void cancelar(String ventaId, Turno turno, Usuario usuario, Usuario autorizador, String motivo) {
        cancelar(ventaId, turno, usuario, autorizador, motivo, java.util.Set.of());
    }

    /** Qué salió del inventario con esta venta, para preguntar qué regresa bien al cancelarla. */
    public List<VentaRepository.ProductoVendido> productosDeVenta(String ventaId) {
        return database.con(c -> ventas.productosDeVenta(c, ventaId));
    }

    /**
     * Cancela la venta y regresa sus productos al inventario.
     *
     * @param perdidos productos (id) que ya no se pueden volver a vender: regresan y salen como merma, al costo
     */
    public void cancelar(String ventaId, Turno turno, Usuario usuario, Usuario autorizador, String motivo,
                         java.util.Set<String> perdidos) {
        String motivoLimpio = Permisos.exigirTexto(motivo, "Escribe el motivo de la cancelación.");
        Permisos.exigirAutorizador(autorizador, turno.sucursalId(), "cancelar una venta");
        database.enTransaccion(c -> {
            Permisos.exigirVigente(c, usuario);
            Permisos.exigirAutorizadorVigente(c, autorizador);
            VentaRepository.DatosCancelacion datos = ventas.datosCancelacion(c, ventaId)
                    .orElseThrow(() -> new IllegalArgumentException("No existe la venta."));
            if (datos.cancelada()) {
                throw new IllegalStateException("La venta ya estaba cancelada.");
            }
            if (!datos.turnoId().equals(turno.id())) {
                throw new IllegalStateException("Solo se pueden cancelar ventas del turno actual.");
            }
            turnos.exigirAbierto(c, turno.id());
            if (ventas.tieneDevoluciones(c, ventaId)) {
                throw new IllegalStateException("La venta ya tiene devoluciones: no se puede cancelar completa.");
            }
            Turno actual = turnos.abiertoPorId(c, turno.id()).orElse(turno);
            long habia = turnos.resumen(c, actual).efectivoEsperado();
            ventas.marcarCancelada(c, ventaId, usuario.id(), autorizador.id(), motivoLimpio);
            long queda = turnos.resumen(c, actual).efectivoEsperado();
            if (queda < 0 && queda < habia) {
                throw new IllegalStateException("No hay tanto efectivo en la caja para regresarlo: ya se retiró.");
            }
            List<VentaRepository.SalidaLote> salidas = ventas.salidasDeVenta(c, ventaId);
            for (VentaRepository.SalidaLote s : salidas) {
                inventario.registrar(c, s.productoId(), datos.sucursalId(), s.loteId(), "CANCELACION_VENTA",
                        s.cantidad(), ventaId, usuario.id(), motivoLimpio);
            }
            String folioVenta = ventas.ticket(c, ventaId).map(Ticket::folio).orElse(ventaId);
            List<String> noRegreso = perdidos.isEmpty() ? List.of() : ventas.productosDeVenta(c, ventaId).stream()
                    .filter(p -> perdidos.contains(p.productoId()))
                    .map(p -> p.nombre() + " " + Cantidades.formatear(p.unidad(), p.cantidad())).toList();
            for (String productoId : perdidos) {
                List<VentaRepository.SalidaLote> suyas = salidas.stream().filter(s -> s.productoId().equals(productoId)).toList();
                if (suyas.isEmpty()) {
                    throw new IllegalArgumentException("Ese producto no es de esta venta.");
                }
                perderLoCancelado(c, suyas, datos.sucursalId(), folioVenta, usuario);
            }
            bitacora.registrar(c, AccionBitacora.VENTA_CANCELADA, usuario, dispositivoId, "ventas", ventaId,
                    "Venta " + folioVenta + " cancelada (autorizó " + autorizador.nombreCompleto() + "): " + motivoLimpio
                            + (noRegreso.isEmpty() ? "" : " · no regresó: " + String.join(", ", noRegreso)));
            return null;
        });
        log.info("Venta {} cancelada por {} (autorizó {})", ventaId, usuario.usuario(), autorizador.usuario());
    }

    /** Folio único aunque haya varias terminales sin conexión: SUCURSAL-TERMINAL-consecutivo. */
    private String siguienteFolio(Connection c, String sucursalId, String dispositivo) throws SQLException {
        long consecutivo = contadores.siguiente(c, "venta:" + dispositivo);
        String sucursal = "CAJA";
        try (PreparedStatement ps = c.prepareStatement("SELECT codigo FROM sucursales WHERE id = ?")) {
            ps.setString(1, sucursalId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    sucursal = rs.getString(1);
                }
            }
        }
        String terminal = dispositivo.replace("-", "").substring(0, 4).toUpperCase(Locale.ROOT);
        return "%s-%s-%06d".formatted(sucursal, terminal, consecutivo);
    }
}
