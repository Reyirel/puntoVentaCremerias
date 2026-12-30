package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.ComisionService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.util.CodigoBarras;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Comisiones con devoluciones, códigos que cambian de presentación, temporadas y claves de báscula. */
class SegundaRondaTest extends EscenarioBase {

    private ProductoCatalogo producto(String nombre) {
        return admin.productos().listar().stream().filter(p -> p.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    private ProductoAdminService.Datos datos(ProductoCatalogo p, String clave, Disponibilidad disponibilidad,
                                             Temporada temporada, List<Presentacion> presentaciones, List<String> fuera) {
        return new ProductoAdminService.Datos(p.id(), p.nombre(), p.categoria(), p.marca(), clave,
                p.codigoInventario(), p.unidad(), p.sujetoMerma(), disponibilidad, temporada, presentaciones, fuera,
                p.gramajeGramos(), p.mermaGramos(), null);
    }

    private static Presentacion conCodigo(Presentacion p, String codigo) {
        return new Presentacion(p.id(), p.productoId(), p.nombre(), p.granel(), p.factor(), codigo, p.principal(),
                p.activo(), p.mermaPct());
    }

    @Test
    void loDevueltoNoGanaComision() {
        admin.comisiones().guardar(new ComisionService.Regla(null, null, "Refrescos", ComisionService.Tipo.POR_CANTIDAD,
                ComisionService.Medida.UNIDADES, producto("Refresco de cola 600 ml").id(), null, null, BigDecimal.ONE, 0,
                100, ComisionService.Periodo.DIARIO, null, null, null, null, true), administrador);
        Turno turno = caja.abrir(cajero, 0);
        Producto refresco = articulo("Refresco de cola 600 ml");
        Ticket t = vender(turno, refresco, "5");
        LocalDate hoy = LocalDate.now();
        assertEquals(500, admin.comisiones().calcular(hoy.minusDays(1), hoy.plusDays(1)).getFirst().comisionCentavos());

        DevolucionService devoluciones = new DevolucionService(db, dispositivo);
        String renglon = devoluciones.buscarVentas(t.folio(), matriz.id()).getFirst().renglones().getFirst().ventaDetalleId();
        devoluciones.registrar(Ids.nuevo(), t.ventaId(), List.of(new DevolucionService.LineaDevolucion(renglon,
                        new BigDecimal("2"), DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "No lo quiso", turno, cajero.usuario(), supervisor);
        assertEquals(300, admin.comisiones().calcular(hoy.minusDays(1), hoy.plusDays(1)).getFirst().comisionCentavos());
    }

    @Test
    void unaSemanaPartidaSePagaCompletaYUnaSolaVez() throws Exception {
        admin.comisiones().guardar(new ComisionService.Regla(null, null, "Semana", ComisionService.Tipo.POR_CANTIDAD,
                ComisionService.Medida.UNIDADES, producto("Refresco de cola 600 ml").id(), null, null,
                new BigDecimal("4"), 0, 1000, ComisionService.Periodo.SEMANAL, null, null, null, null, true), administrador);
        Turno turno = caja.abrir(cajero, 0);
        Producto refresco = articulo("Refresco de cola 600 ml");
        // Semana del lunes 27 de abril al domingo 3 de mayo de 2026: 2 en abril y 2 en mayo.
        for (String fecha : List.of("2026-04-29T18:00:00.000Z", "2026-05-02T18:00:00.000Z")) {
            Ticket t = vender(turno, refresco, "2");
            Candados.sin(db, c -> {
                try (var ps = c.prepareStatement("UPDATE ventas SET fecha = ? WHERE id = ?")) {
                    ps.setString(1, fecha);
                    ps.setString(2, t.ventaId());
                    ps.executeUpdate();
                }
                return null;
            });
        }
        assertTrue(admin.comisiones().calcular(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30)).isEmpty());
        var mayo = admin.comisiones().calcular(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 31));
        assertEquals(1, mayo.size());
        assertEquals(1000, mayo.getFirst().comisionCentavos());
    }

    @Test
    void unCodigoPuedePasarDeUnaPresentacionAOtraYNoSeIntercambianDeGolpe() {
        ProductoCatalogo p = producto("Refresco de cola 600 ml");
        Presentacion pieza = conCodigo(p.principal(), "1111");
        Presentacion caja = new Presentacion(null, p.id(), "Caja prueba", false, new BigDecimal("12"), "2222", false, true);
        admin.productos().guardar(datos(p, p.clave(), Disponibilidad.REGULAR, null, List.of(pieza, caja), List.of()), administrador);
        ProductoCatalogo con = producto(p.nombre());
        Presentacion a = con.presentaciones().stream().filter(x -> "1111".equals(x.codigoBarras())).findFirst().orElseThrow();
        Presentacion b = con.presentaciones().stream().filter(x -> "2222".equals(x.codigoBarras())).findFirst().orElseThrow();

        assertThrows(IllegalArgumentException.class, () -> admin.productos().guardar(datos(con, con.clave(),
                Disponibilidad.REGULAR, null, List.of(conCodigo(a, "2222"), conCodigo(b, "1111")), List.of()), administrador));
        admin.productos().guardar(datos(con, con.clave(), Disponibilidad.REGULAR, null,
                List.of(conCodigo(a, "2222"), conCodigo(b, null)), List.of()), administrador);
        ProductoCatalogo despues = producto(p.nombre());
        assertEquals("2222", despues.principal().codigoBarras());
        assertNull(despues.presentaciones().stream().filter(x -> x.id().equals(b.id())).findFirst().orElseThrow().codigoBarras());

        // Borrar una presentación y capturarla de nuevo con el mismo código, en la misma ventana.
        admin.productos().guardar(datos(despues, despues.clave(), Disponibilidad.REGULAR, null,
                List.of(conCodigo(a, null), conCodigo(b, "3333")), List.of()), administrador);
        admin.productos().guardar(datos(despues, despues.clave(), Disponibilidad.REGULAR, null, List.of(conCodigo(a, null),
                new Presentacion(null, p.id(), "Caja nueva", false, new BigDecimal("12"), "3333", false, true)),
                List.of(b.id())), administrador);
        assertTrue(producto(p.nombre()).presentaciones().stream().anyMatch(x -> "3333".equals(x.codigoBarras())));
    }

    @Test
    void deTemporadaVencidaARegularVuelveAVenderse() {
        ProductoCatalogo p = producto("Refresco de cola 600 ml");
        admin.productos().guardar(datos(p, p.clave(), Disponibilidad.TEMPORADA,
                new Temporada(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 2, 1), null, null), p.presentaciones(),
                List.of()), administrador);
        assertFalse(producto(p.nombre()).activo());
        admin.productos().guardar(datos(p, p.clave(), Disponibilidad.REGULAR, null, p.presentaciones(), List.of()), administrador);
        assertTrue(producto(p.nombre()).activo());
    }

    @Test
    void laTemporadaQueSeRepiteConservaSusDiasYSuUltimoDia() {
        Temporada t = new Temporada(LocalDate.of(2026, 1, 20), LocalDate.of(2026, 1, 31), 1, Temporada.Unidad.MESES);
        assertEquals(LocalDate.of(2026, 3, 31), t.siguienteVigente(LocalDate.of(2026, 3, 5)).fin());
        assertEquals(LocalDate.of(2026, 3, 31), t.siguienteVigente(LocalDate.of(2026, 3, 31)).fin(), "su último día cuenta");
    }

    @Test
    void laBasculaEncuentraLaClaveAunqueSeGuardeConCeros() {
        ProductoCatalogo queso = admin.productos().listar().stream().filter(p -> p.unidad() == Unidad.KG
                && p.nombre().equals("Queso Oaxaca")).findFirst().orElseThrow();
        admin.productos().guardar(datos(queso, "00987", Disponibilidad.REGULAR, null, queso.presentaciones(), List.of()),
                administrador);
        catalogo.recargar();
        var lectura = catalogo.resolverCodigo(CodigoBarras.completarEan13("200098701250")).orElseThrow();
        assertEquals(queso.id(), lectura.producto().productoId());
        assertEquals(0, new BigDecimal("1.250").compareTo(lectura.cantidad()));
    }

    @Test
    void avisaSiUnPrecioQuedaAbajoDelCosto() {
        ProductoCatalogo p = producto("Refresco de cola 600 ml");
        String id = p.principal().id();
        long costo = 1500;
        long pieza = com.cremerias.puntoventa.util.Dinero.importe(costo, p.principal().factor());
        assertEquals(1, com.cremerias.puntoventa.service.admin.SurtidoService
                .bajoCosto(p, java.util.Map.of(id, pieza - 1), costo).size());
        assertTrue(com.cremerias.puntoventa.service.admin.SurtidoService
                .bajoCosto(p, java.util.Map.of(id, pieza), costo).isEmpty());
        assertTrue(com.cremerias.puntoventa.service.admin.SurtidoService
                .bajoCosto(p, java.util.Map.of(id, 1L), 0).isEmpty(), "sin costo no se sabe");
    }

    @Test
    void lasVentasMuestranLoDevuelto() {
        Turno turno = caja.abrir(cajero, 0);
        Ticket t = vender(turno, articulo("Refresco de cola 600 ml"), "2");
        LocalDate hoy = LocalDate.now();
        java.util.function.Supplier<VentaService.Registro> venta = () -> new VentaService(db, dispositivo)
                .listar(matriz.id(), hoy.minusDays(1), hoy.plusDays(1), administrador).getFirst();
        assertEquals("Completada", venta.get().estado());
        DevolucionService devoluciones = new DevolucionService(db, dispositivo);
        for (String estado : List.of("Con devolución", "Devuelta")) {
            String renglon = devoluciones.buscarVentas(t.folio(), matriz.id()).getFirst().renglones().getFirst().ventaDetalleId();
            devoluciones.registrar(Ids.nuevo(), t.ventaId(), List.of(new DevolucionService.LineaDevolucion(renglon,
                            BigDecimal.ONE, DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                    DevolucionService.Metodo.EFECTIVO, "No lo quiso", turno, cajero.usuario(), supervisor);
            assertEquals(estado, venta.get().estado());
        }
        assertEquals(0, venta.get().netoCentavos());
    }

    @Test
    void indicadoresYProductosDescuentanLoDevuelto() {
        Turno turno = caja.abrir(cajero, 0);
        Producto refresco = articulo("Refresco de cola 600 ml");
        Ticket t = vender(turno, refresco, "5");
        LocalDate hoy = LocalDate.now();
        IndicadoresService indicadores = new IndicadoresService(db, dispositivo, admin.gastos(), admin.nomina(),
                admin.credito());
        BigDecimal antes = indicadores.calcularKilos(administrador, matriz.id(), hoy.minusDays(1), hoy).kilosVendidosGramos();
        assertTrue(antes.signum() > 0);

        DevolucionService devoluciones = new DevolucionService(db, dispositivo);
        String renglon = devoluciones.buscarVentas(t.folio(), matriz.id()).getFirst().renglones().getFirst().ventaDetalleId();
        devoluciones.registrar(Ids.nuevo(), t.ventaId(), List.of(new DevolucionService.LineaDevolucion(renglon,
                        new BigDecimal("2"), DevolucionService.EstadoProducto.VENDIBLE)), DevolucionService.Tipo.DEVOLUCION,
                DevolucionService.Metodo.EFECTIVO, "No lo quiso", turno, cajero.usuario(), supervisor);

        var kilos = indicadores.calcularKilos(administrador, matriz.id(), hoy.minusDays(1), hoy);
        mismo(antes.multiply(new BigDecimal("0.6")).toPlainString(), kilos.kilosVendidosGramos());
        mismo(kilos.kilosVendidosGramos().toPlainString(), kilos.porMarca().stream()
                .map(com.cremerias.puntoventa.repository.IndicadoresRepository.MarcaKilos::gramos)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        var fila = new InventarioSucursalService(db).listarDetallado(administrador, matriz, hoy.minusDays(1), hoy)
                .stream().filter(f -> f.fila().producto().nombre().equals("Refresco de cola 600 ml")).findFirst().orElseThrow();
        mismo("3", fila.cantidadVendida());
        assertEquals(t.totalCentavos() * 3 / 5, fila.importeVendidoCentavos());
    }

    @Test
    void loRecienResurtidoNoSaleComoSinVenderse() {
        ProductoCatalogo p = producto("Refresco de cola 600 ml");
        Turno turno = caja.abrir(cajero, 0);
        vender(turno, articulo(p.nombre()), existencia(p.id(), matriz.id()).stripTrailingZeros().toPlainString());
        mismo("0", existencia(p.id(), matriz.id()));
        java.time.Instant ahora = java.time.Instant.now();
        ejecutar("UPDATE ventas SET fecha = '" + ahora.minus(java.time.Duration.ofDays(50)) + "'");
        ejecutar("UPDATE lotes SET fecha_ingreso = '" + ahora.minus(java.time.Duration.ofDays(60)) + "'");
        ejecutar("INSERT INTO lotes (id, producto_id, sucursal_id, origen, cantidad_inicial, fecha_ingreso, creado_en) VALUES "
                + "('nuevo', '" + p.id() + "', '" + matriz.id() + "', 'SURTIDO', 5, '" + ahora + "', '" + ahora + "')");
        ejecutar("INSERT INTO movimientos_inventario (id, producto_id, sucursal_id, lote_id, tipo, cantidad, fecha) VALUES "
                + "('m-nuevo', '" + p.id() + "', '" + matriz.id() + "', 'nuevo', 'SURTIDO_ENTRADA', 5, '" + ahora + "')");
        SinVentaService sinVenta = new SinVentaService(db, java.time.Clock.systemDefaultZone());
        java.util.function.BooleanSupplier sale = () -> sinVenta.pendientes(com.cremerias.puntoventa.model.Rol.ADMINISTRADOR,
                matriz.id()).stream().anyMatch(x -> x.productoId().equals(p.id()));
        assertFalse(sale.getAsBoolean(), "llegó hoy: todavía no hay de qué avisar");
        ejecutar("UPDATE lotes SET fecha_ingreso = '" + ahora.minus(java.time.Duration.ofDays(35)) + "' WHERE id = 'nuevo'");
        assertTrue(sale.getAsBoolean(), "35 días en la tienda sin venderse sí se avisa");
    }

    private void ejecutar(String sql) {
        Candados.sin(db, c -> {
            try (var st = c.createStatement()) {
                return st.executeUpdate(sql);
            }
        });
    }
}
