package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.OrdenRepository.Orden;
import com.cremerias.puntoventa.service.admin.ComisionService.Ganada;
import com.cremerias.puntoventa.service.admin.ComisionService.Medida;
import com.cremerias.puntoventa.service.admin.ComisionService.Periodo;
import com.cremerias.puntoventa.service.admin.ComisionService.Regla;
import com.cremerias.puntoventa.service.admin.ComisionService.Tipo;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.ReportesService;
import com.cremerias.puntoventa.service.admin.ResumenDiaService;
import com.cremerias.puntoventa.service.admin.SubirProductosService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.LectorExcel;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cuarta ronda: pagos dobles, ganancias mal repartidas y mercancía que se pedía, contaba o caducaba de más. */
class DineroYMercanciaTest extends EscenarioBase {

    private static final String LECHE = "Leche entera 1 L";
    private final LocalDate hoy = LocalDate.now();

    private static BigDecimal n(String x) {
        return new BigDecimal(x);
    }

    private void sql(String sql) {
        db.enTransaccion(c -> c.createStatement().executeUpdate(sql));
    }

    private Sucursal tienda(String codigo) {
        admin.sucursales().guardar(null, codigo, "Tienda " + codigo, null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> codigo.equals(s.codigo())).findFirst().orElseThrow();
    }

    private ProductoCatalogo nuevo(String nombre, Unidad unidad) {
        String id = Ids.nuevo();
        boolean kilo = unidad == Unidad.KG;
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Prueba", null, null, null, unidad, false,
                Disponibilidad.REGULAR, null, List.of(new Presentacion(null, null, kilo ? "Kilo" : "Pieza", kilo, BigDecimal.ONE,
                null, true, true)), List.of(), n("1000"), null, null), id, administrador);
        return catalogoAdmin(nombre);
    }

    private CompraService.Proveedor proveedor() {
        if (admin.compras().proveedores().isEmpty()) {
            admin.compras().guardarProveedor(null, "Lácteos del Valle", null, null, null, null, administrador);
        }
        return admin.compras().proveedores().getFirst();
    }

    private CompraService.Detalle comprar(ProductoCatalogo p, String cantidad, long costo, LocalDate caduca) {
        return admin.compras().registrar(Ids.nuevo(), proveedor(), null, hoy, List.of(new CompraService.Linea(p, null, n(cantidad),
                BigDecimal.ZERO, costo, caduca, null)), null, administrador);
    }

    private static Map<String, Long> precios(ProductoCatalogo p, long precio) {
        return p.presentaciones().stream().collect(Collectors.toMap(Presentacion::id, x -> precio));
    }

    private void surtir(Sucursal s, ProductoCatalogo p, String cantidad, Long cobro, List<String> ordenes, List<String> dejar) {
        String id = admin.surtidos().registrarConOrdenes(s, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(p, n(cantidad), precios(p, 50000), cobro, cobro == null ? null : "Acuerdo")), null,
                null, administrador, ordenes, 0, dejar, List.of(), null).resumen().id();
        admin.recepciones().recibir(Ids.nuevo(), id, admin.recepciones().porRecibir(id).lineas().stream()
                .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
    }

    private void ajustar(Sucursal s, ProductoCatalogo p, String cuanto) {
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), s, p, n(cuanto).signum() > 0 ? AjusteService.Motivo.SOBRANTE
                : AjusteService.Motivo.FALTANTE, n(cuanto), null, null, null, administrador);
    }

    private String convertir(Sucursal s, ProductoCatalogo de, String cuanto, ProductoCatalogo a, String salen, String cadaUno) {
        String id = Ids.nuevo();
        var servicio = new TransformacionService(db, dispositivo);
        String folio = servicio.registrar(id, s, de, n(cuanto), a, n(salen), n(cadaUno), precios(a, 50000), null, administrador);
        assertEquals(folio, servicio.registrar(id, s, de, n(cuanto), a, n(salen), n(cadaUno), precios(a, 50000), null, administrador),
                "guardar dos veces no convierte dos veces");
        return folio;
    }

    /** «fecha:cantidad» de lo que queda, en el orden en que sale. */
    private String quedan(ProductoCatalogo p, Sucursal s) {
        return consultar("SELECT group_concat(x, ' ') FROM (SELECT COALESCE(k.caduca_el, 'sin') || ':' || printf('%g', e.existencia) x"
                + " FROM lotes l JOIN v_existencias_lote e ON e.lote_id = l.id LEFT JOIN caducidades_lote k ON k.id = l.id"
                + " WHERE l.producto_id = '" + p.id() + "' AND l.sucursal_id = '" + s.id() + "' AND e.existencia <> 0"
                + " ORDER BY l.fecha_ingreso)");
    }

    // ------------------------------------------------------------------ dinero

    @Test
    void laMismaSemanaNoSePagaEnDosTiendasAunqueSeRegrese() {
        Sucursal norte = tienda("NTE");
        String quien = cajero.usuario().id();
        LocalDate lunes = hoy.minusWeeks(1).with(DayOfWeek.MONDAY);
        var nomina = admin.nomina();
        nomina.guardar(administrador, matriz.id(), quien, lunes, 200000, 0);
        nomina.guardar(administrador, matriz.id(), quien, lunes, 0, 0);
        nomina.guardar(administrador, norte.id(), quien, lunes, 200000, 0);
        String m = assertThrows(IllegalStateException.class,
                () -> nomina.guardar(administrador, matriz.id(), quien, lunes, 200000, 0)).getMessage();
        assertTrue(m.contains(cajero.usuario().nombreCompleto()) && m.contains(norte.nombre()), m);
        nomina.guardar(administrador, norte.id(), quien, lunes, 210000, 0);
        assertEquals(210000, numero("SELECT SUM(salario_centavos) FROM nomina_semanal WHERE usuario_id = '" + quien + "'"));
    }

    private Regla comision(String id, String nombre, long premio, boolean activa) {
        ProductoCatalogo leche = catalogoAdmin(LECHE);
        admin.comisiones().guardar(new Regla(id, null, nombre, Tipo.POR_CANTIDAD, Medida.UNIDADES, leche.id(), null, leche.unidad(),
                n("10"), 0, premio, Periodo.SEMANAL, null, null, null, null, activa), administrador);
        return admin.comisiones().reglas().stream().filter(r -> r.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    private void venderDiezLeches() {
        Turno turno = caja.abrir(cajero, 0);
        vender(turno, articulo(LECHE), "10");
    }

    @Test
    void apagarUnaComisionPagadaYCrearOtraIgualNoLaPagaDosVeces() throws Exception {
        venderDiezLeches();
        LocalDate lunes = hoy.minusWeeks(1).with(DayOfWeek.MONDAY);
        LocalDate domingo = lunes.plusDays(6);
        sql("UPDATE ventas SET fecha = '" + lunes.plusDays(1) + "T18:00:00.000Z'");
        Regla vieja = comision(null, "Vieja", 5000, true);
        admin.comisiones().pagar(admin.comisiones().calcular(lunes, domingo), administrador);
        comision(vieja.id(), "Vieja", 5000, false);
        Thread.sleep(5);
        comision(null, "Nueva", 6000, true);
        assertEquals(0, falta(lunes, domingo), "es como haberla editado: esa semana ya está pagada");
        Thread.sleep(5);
        admin.comisiones().eliminar(vieja, administrador);
        assertEquals(0, falta(lunes, domingo), "borrar la que ya estaba apagada no cambia nada");
    }

    private long falta(LocalDate desde, LocalDate hasta) {
        return admin.comisiones().calcular(desde, hasta).stream().filter(g -> !g.pagada()).mapToLong(Ganada::comisionCentavos).sum();
    }

    @Test
    void borrarUnaComisionAvisaTambienLoDeEstaSemana() {
        venderDiezLeches();
        assertEquals(5000, admin.comisiones().sePerderia(comision(null, "Leche", 5000, true)));
    }

    private ReportesService.Reparto reparto(Sucursal s) {
        return admin.reportes().quienGana(administrador, YearMonth.now()).stream().filter(r -> r.sucursal().id().equals(s.id()))
                .findFirst().orElseThrow();
    }

    @Test
    void loConvertidoTambienLeDejaSuGananciaAlAlmacen() {
        ProductoCatalogo barra = nuevo("Barra", Unidad.KG);
        ProductoCatalogo medio = nuevo("Medio kilo", Unidad.PZA);
        ProductoCatalogo cuarto = nuevo("Cuarto", Unidad.PZA);
        comprar(barra, "20", 10000, null);
        // Al almacén le costó $100 el kilo y lo cobra a $150: gana $50 por kilo.
        surtir(matriz, barra, "10", 15000L, List.of(), List.of());
        assertEquals(0, reparto(matriz).almacen());
        convertir(matriz, barra, "6", medio, "12", "0.5");
        convertir(matriz, medio, "4", cuarto, "8", "0.5");
        Turno turno = caja.abrir(cajero, 0);
        vender(turno, articulo("Barra"), "2");
        assertEquals(10000, reparto(matriz).almacen(), "2 kilos tal cual");
        vender(turno, articulo("Medio kilo"), "4");
        assertEquals(20000, reparto(matriz).almacen(), "y otros 2 kilos en medios");
        vender(turno, articulo("Cuarto"), "8");
        assertEquals(30000, reparto(matriz).almacen(), "y 2 más convertidos dos veces");
    }

    @Test
    void lasVentasDeLosCamionesSeDicenAparte() {
        sql("INSERT INTO sucursales (id, codigo, nombre, tipo, creado_en, actualizado_en) VALUES ('ruta1', 'R1', 'Camión 1', 'RUTA', 'x', 'x')");
        String fecha = com.cremerias.puntoventa.util.Tiempo.ahora();
        sql("INSERT INTO ruta_ventas (id, folio, sucursal_id, fecha, total_centavos, estado) VALUES ('a', 'A', 'ruta1', '" + fecha
                + "', 12345, 'COMPLETADA'), ('b', 'B', 'ruta1', '" + fecha + "', 99900, 'CANCELADA'), ('c', 'C', 'ruta1', '"
                + hoy.minusDays(3) + "T18:00:00.000Z', 100, 'COMPLETADA')");
        var servicio = new ResumenDiaService(db);
        assertEquals(new ResumenDiaService.Camiones(12345, 1), servicio.camiones(hoy, hoy));
        assertEquals(new ResumenDiaService.Camiones(12445, 2), servicio.camiones(hoy.minusDays(5), hoy));
        String texto = ResumenDiaService.texto(hoy, servicio.tiendas(hoy), false, servicio.camiones(hoy, hoy));
        assertTrue(texto.contains("Total: *$0.00*") && texto.contains("*Camiones* (aparte del total): $123.45 en 1 venta"), texto);
        assertFalse(ResumenDiaService.texto(hoy, List.of(), false, new ResumenDiaService.Camiones(0, 0)).contains("Camiones"));
    }

    // ------------------------------------------------------------------ mercancía

    @Test
    void loQueSeConvierteConservaCadaFecha() {
        ProductoCatalogo barra = nuevo("Barra", Unidad.KG);
        ProductoCatalogo paquete = nuevo("Paquete", Unidad.PZA);
        LocalDate pronto = hoy.plusDays(1);
        LocalDate lejos = hoy.plusDays(30);
        comprar(barra, "1.1", 10001, pronto);
        comprar(barra, "8.9", 9999, lejos);
        comprar(barra, "2", 12000, null);
        long antes = numero("SELECT ROUND(SUM(e.existencia * l.costo_exacto)) FROM v_existencias_lote e JOIN v_lotes l ON l.id = e.lote_id"
                + " WHERE l.producto_id = '" + barra.id() + "'");
        convertir(almacen, barra, "12", paquete, "40", "0.25"); // sobran 2 kilos de merma
        // 1.1 de 12 kilos son 3.67 paquetes: el que lleva de las dos fechas se queda con la próxima.
        assertEquals(pronto + ":4 " + lejos + ":30 sin:6", quedan(paquete, almacen));
        mismo("0", existencia(barra.id(), almacen.id()));
        assertEquals(antes, numero("SELECT SUM(costo_origen_centavos) FROM transformaciones"), "todo el costo pasa a lo nuevo");
        assertEquals("12.0 40.0 2.0", consultar("SELECT ROUND(SUM(cantidad_origen), 3) || ' ' || SUM(cantidad_destino) || ' ' ||"
                + " ROUND(SUM(merma_origen), 3) FROM transformaciones"));
        assertEquals(0, numero("SELECT COUNT(*) FROM transformaciones t WHERE ABS(t.cantidad_origen + (SELECT SUM(m.cantidad)"
                + " FROM movimientos_inventario m WHERE m.referencia_id = t.id AND m.tipo = 'TRANSFORMACION_SALIDA')) > 0.0001"));
        assertEquals(3, numero("SELECT COUNT(DISTINCT folio) FROM transformaciones"));
    }

    @Test
    void convertirCajasEnPiezasNoParteNingunaCaja() {
        ProductoCatalogo caja = nuevo("Caja", Unidad.PZA);
        ProductoCatalogo pieza = nuevo("Pieza", Unidad.PZA);
        comprar(caja, "1", 24000, hoy.plusDays(2));
        comprar(caja, "2", 24000, hoy.plusDays(9));
        convertir(almacen, caja, "3", pieza, "72", "0.041666");
        assertEquals(hoy.plusDays(2) + ":24 " + hoy.plusDays(9) + ":48", quedan(pieza, almacen));
        assertEquals(0, numero("SELECT COUNT(*) FROM movimientos_inventario WHERE producto_id = '" + caja.id()
                + "' AND cantidad <> CAST(cantidad AS INTEGER)"));
    }

    private List<Orden> pedidos(ProductoCatalogo p) {
        return admin.ordenes().pendientes().stream().filter(o -> o.productoId().equals(p.id())).toList();
    }

    @Test
    void elRestoYaCumplidoNoVuelvePorVenderUnaPieza() {
        Sucursal norte = tienda("NTE");
        ProductoCatalogo p = nuevo("Dulce", Unidad.PZA);
        comprar(p, "100", 1000, null);
        admin.limites().guardar(norte, List.of(new LimitesService.Cambio(p, n("10"), n("30"))), administrador);
        surtir(norte, p, "20", null, List.of(pedidos(p).getFirst().id()), List.of(p.id()));
        ajustar(norte, p, "-1");
        mismo("11", pedidos(p).getFirst().cantidadSugerida());
        surtir(norte, p, "11", null, List.of(), List.of()); // se le manda sin tomar el pedido
        assertTrue(pedidos(p).isEmpty(), "ya está llena");
        ajustar(norte, p, "-1");
        assertTrue(pedidos(p).isEmpty(), "con 29 de 30 no hace falta");
        assertEquals(admin.ordenes().pendientes().size(), admin.ordenes().contarPendientes());
        ajustar(norte, p, "-19");
        mismo("20", pedidos(p).getFirst().cantidadSugerida());
    }

    @Test
    void alProveedorSeRegresaPrimeroLoCaducado() {
        ProductoCatalogo p = nuevo("Crema de prueba", Unidad.PZA);
        comprar(p, "10", 1000, hoy.plusDays(20));
        var segunda = comprar(p, "5", 1000, hoy.plusDays(9));
        admin.caducidades().poner(administrador, segunda.lineas().getFirst().loteId(), hoy.minusDays(1));
        admin.compras().devolverAProveedor(Ids.nuevo(), proveedor(), null, List.of(new CompraService.LineaDevolucion(p, null, n("6"))),
                "Caducado", null, null, administrador);
        assertEquals(hoy.plusDays(20) + ":9", quedan(p, almacen));
    }

    @Test
    void elCostoPorKiloEsElMismoConUnGramoQueConUnKilo() {
        ProductoCatalogo p = nuevo("Queso caro", Unidad.KG);
        comprar(p, "10", 7540, null);
        for (String cuanto : List.of("0.001", "0.005", "0.333", "1", "10")) {
            assertEquals(7540, admin.surtidos().costear(p, n(cuanto)).costoUnitarioCentavos(), cuanto + " kg");
        }
        assertEquals(0, admin.surtidos().costear(p, BigDecimal.ZERO).costoUnitarioCentavos());
    }

    @Test
    void unaTemporadaQueYaPasoNoSeGuardaYLaQueSeRepiteTomaLaSiguiente() {
        sql("UPDATE productos SET disponibilidad = 'TEMPORADA', activo = 0, temporada_desde = '" + hoy.minusDays(60)
                + "', temporada_fin = '" + hoy.minusDays(40) + "' WHERE nombre = '" + LECHE + "'");
        ProductoCatalogo p = catalogoAdmin(LECHE);
        var servicio = admin.productos();
        assertThrows(IllegalArgumentException.class, () -> servicio.renovarTemporada(p,
                new Temporada(hoy.minusDays(20), hoy.minusDays(10), null, null), administrador));
        servicio.renovarTemporada(p, new Temporada(hoy.minusDays(20), hoy.minusDays(10), 1, Temporada.Unidad.ANIOS), administrador);
        assertEquals(hoy.minusDays(20).plusYears(1), catalogoAdmin(LECHE).temporada().desde());
        assertFalse(catalogoAdmin(LECHE).activo());
        servicio.renovarTemporada(p, new Temporada(hoy.minusDays(2), hoy, null, null), administrador);
        assertTrue(catalogoAdmin(LECHE).activo(), "hoy todavía es su último día");
    }

    // ------------------------------------------------------------------ Excel

    @Test
    void unaFormulaConErrorNoSeLeeComoVacia() throws Exception {
        Path archivo = carpeta.resolve("malo.xlsx");
        String hoja = "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData><row r=\"1\">"
                + "<c r=\"A1\" t=\"e\"><f>1/0</f><v>#DIV/0!</v></c><c r=\"B1\" t=\"b\"><v>1</v></c><c r=\"C1\"><v>25.5</v></c>"
                + "</row></sheetData></worksheet>";
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archivo))) {
            for (var parte : Map.of("xl/workbook.xml", "<workbook/>", "xl/_rels/workbook.xml.rels", "<Relationships/>",
                    "xl/worksheets/sheet1.xml", hoja).entrySet()) {
                zip.putNextEntry(new ZipEntry(parte.getKey()));
                zip.write(parte.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        assertEquals(List.of("#DIV/0!", "VERDADERO", "25.5"), LectorExcel.leer(archivo).getFirst());
        for (String malo : List.of("#DIV/0!", "#N/A", "#REF!", "#¡VALOR!", "#¿NOMBRE?", "#NAME?")) {
            assertTrue(LectorExcel.esError(malo), malo);
        }
        for (String bueno : List.of("#1", "# 2 grande", "Queso #3", "", "#OFERTA")) {
            assertFalse(LectorExcel.esError(bueno), bueno);
        }
    }

    @Test
    void elPrecioOLaMarcaConErrorSeDicenEnSuRenglon() {
        List<List<String>> lista = new ArrayList<>(admin.listaExcel().lista(List.of(matriz), administrador).stream()
                .map(f -> (List<String>) new ArrayList<>(f)).toList());
        int fila = 0;
        while (!lista.get(fila).contains(LECHE)) {
            fila++;
        }
        lista.get(fila).set(5, "#DIV/0!");
        var r = admin.listaExcel().revisar(lista, administrador);
        assertTrue(r.problemas().stream().anyMatch(p -> p.motivo().contains("fórmula con error")), r.problemas().toString());

        List<List<String>> nuevos = List.of(List.of("Nombre", "Categoría", "Marca", "Se vende por", "Peso en gramos"),
                List.of("Queso fresco nuevo", "Quesos", "#N/A", "Kilo", "1000"), List.of("Crema nueva", "Cremas", "Lala", "Pieza", "450"));
        var subir = admin.subirProductos().revisar(nuevos);
        assertEquals(1, subir.nuevos().size());
        assertEquals(List.of(2), subir.problemas().stream().map(SubirProductosService.Problema::fila).toList());
    }
}
