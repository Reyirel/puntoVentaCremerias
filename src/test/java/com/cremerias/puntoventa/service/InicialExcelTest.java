package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.service.admin.InventarioInicialService;
import java.math.BigDecimal;
import java.util.Map;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.InicialExcelService;
import com.cremerias.puntoventa.util.HojaExcel;
import com.cremerias.puntoventa.util.LectorExcel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** «Lo que ya tenía» con Excel: ida y vuelta por un archivo de verdad. */
class InicialExcelTest extends EscenarioBase {

    private static final int CUANTO = 4;
    private static final int COSTO = 5;
    private static final int PRECIO = 6;
    private static final int CADUCA = 7;
    private InicialExcelService servicio;
    private Sucursal norte;
    private ProductoCatalogo leche;
    private ProductoCatalogo queso;
    private List<List<String>> lista;

    @BeforeEach
    void bajarLaLista() throws Exception {
        servicio = admin.inicialExcel();
        admin.sucursales().guardar(null, "NTE", "Norte", null, null, administrador);
        norte = admin.sucursales().tiendas().stream().filter(s -> s.nombre().equals("Norte")).findFirst().orElseThrow();
        leche = catalogoAdmin("Leche entera 1 L");
        queso = catalogoAdmin("Queso Oaxaca");
        lista = deExcel(servicio.lista(norte, administrador));
    }

    private List<List<String>> deExcel(List<List<String>> filas) throws Exception {
        Path archivo = carpeta.resolve("inicial.xlsx");
        HojaExcel.escribir(archivo, "Lista", filas, InicialExcelService.COLUMNAS_DE_TEXTO);
        List<List<String>> leidas = new ArrayList<>();
        for (List<String> f : LectorExcel.leer(archivo)) {
            List<String> completa = new ArrayList<>(f);
            while (completa.size() < 8) {
                completa.add("");
            }
            leidas.add(completa);
        }
        return leidas;
    }

    private List<List<String>> de(ProductoCatalogo p) {
        return lista.stream().filter(f -> f.get(1).equals(p.nombre())).toList();
    }

    private void llenar(ProductoCatalogo p, String cuanto, String costo, String precio) {
        de(p).getFirst().set(CUANTO, cuanto);
        de(p).getFirst().set(COSTO, costo);
        de(p).forEach(f -> f.set(PRECIO, precio));
    }

    @Test
    void seCargaLoLlenadoYSubirloOtraVezNoLoDuplica() throws Exception {
        llenar(leche, "24", "20", "900");
        llenar(queso, "2.5 kg", "100", "9000");
        String fecha = String.format("15/03/%d", LocalDate.now().getYear() + 1);
        de(queso).getFirst().set(CADUCA, fecha);
        var r = servicio.revisar(norte, deExcel(lista), administrador);
        assertEquals(List.of(), r.problemas());
        assertEquals(2, r.lineas().size()); // lo que quedó sin cantidad no cuenta
        admin.inventarioInicial().registrar(norte, r.lineas(), administrador);
        assertEquals(2, numero("SELECT COUNT(*) FROM lotes WHERE origen = 'INICIAL' AND sucursal_id = '" + norte.id() + "'"));
        assertEquals("2.5", consultar("SELECT cantidad_inicial FROM lotes WHERE origen = 'INICIAL' AND producto_id = '"
                + queso.id() + "' AND sucursal_id = '" + norte.id() + "'"));
        var otra = servicio.revisar(norte, lista, administrador);
        assertEquals(0, otra.lineas().size());
        assertEquals(2, otra.yaEstaban());
        assertTrue(servicio.lista(norte, administrador).stream().noneMatch(f -> f.get(1).equals(leche.nombre())));
    }

    @Test
    void diceQueFaltaYQueSeVeRaro() {
        llenar(leche, "24", "", "900");
        llenar(queso, "5", "100", "1");
        var r = servicio.revisar(norte, lista, administrador);
        assertEquals("Falta cuánto costó.", r.problemas().getFirst().motivo());
        assertEquals(1, r.lineas().size());
        assertEquals(2, r.raros().size()); // vende perdiendo y son solo 5 gramos
    }

    @Test
    void lasPiezasPartidasNoSeCarganRedondeadas() {
        for (String partida : List.of("10.5", "1.5", "0.4")) {
            llenar(leche, partida, "20", "900");
            var r = servicio.revisar(norte, lista, administrador);
            assertEquals("Cuánto hay va en piezas completas: «" + partida + "».", r.problemas().getFirst().motivo());
            assertEquals(0, r.lineas().size());
        }
    }

    @Test
    void laListaDeOtroLugarNoSeCarga() {
        llenar(leche, "24", "20", "900");
        assertThrows(IllegalArgumentException.class, () -> servicio.revisar(matriz, lista, administrador));
        assertThrows(RuntimeException.class, () -> servicio.lista(norte, supervisor));
        assertThrows(RuntimeException.class, () -> servicio.revisar(norte, lista, supervisor));
    }

    @Test
    void unaFechaMalEscritaSeDice() {
        llenar(leche, "24", "20", "900");
        de(leche).getFirst().set(CADUCA, "31/02/2030");
        assertTrue(servicio.revisar(norte, lista, administrador).problemas().getFirst().motivo().contains("31/02/2030"));
        de(leche).getFirst().set(CADUCA, "47500"); // así la guarda Excel
        assertEquals(LocalDate.of(2030, 1, 17), servicio.revisar(norte, lista, administrador).lineas().getFirst().caduca());
    }

    @Test
    void dosRenglonesConDistintaFechaNoSeJuntanSinDecirlo() {
        llenar(leche, "10", "20", "900");
        de(leche).getFirst().set(CADUCA, "15/03/2099");
        List<String> otro = new ArrayList<>(de(leche).getFirst());
        otro.set(CADUCA, "20/04/2099");
        lista.add(otro);
        for (String cuanto : List.of("10", "5")) {
            otro.set(CUANTO, cuanto);
            var r = servicio.revisar(norte, lista, administrador);
            assertTrue(r.problemas().getFirst().motivo().startsWith("Tiene dos fechas de caducidad"), r.problemas().toString());
            assertEquals(0, r.lineas().size());
        }
    }

    @Test
    void elPrecioVacioSaleDeLaGanancia() {
        llenar(leche, "24", "20", "");
        assertTrue(servicio.revisar(norte, lista, administrador).problemas().getFirst().motivo().startsWith("Falta a cuánto se vende"));
        admin.precios().guardarRegla(new com.cremerias.puntoventa.service.admin.PreciosService.DatosRegla(null,
                com.cremerias.puntoventa.model.ReglaPrecio.Canal.PUBLICO, com.cremerias.puntoventa.model.ReglaPrecio.Tipo.RECARGO_COSTO,
                new java.math.BigDecimal("50"), null, null, null, null, LocalDate.now(), null, null), administrador);
        var r = servicio.revisar(norte, lista, administrador);
        assertEquals(List.of(), r.problemas());
        assertEquals(3000L, r.lineas().getFirst().precios().get(leche.principal().id()));
    }

    private InventarioInicialService.Linea de(ProductoCatalogo p, String cuanto, long costo, InventarioInicialService.Cargado corrige) {
        Map<String, Long> precios = new java.util.HashMap<>();
        p.presentaciones().forEach(x -> precios.put(x.id(), 90000L));
        return new InventarioInicialService.Linea(p, new BigDecimal(cuanto), costo, precios, null, corrige);
    }

    @Test
    void loQueSeCargoMalSeCorrigeMientrasNadieLoMueva() {
        var inicial = admin.inventarioInicial();
        inicial.registrar(norte, List.of(de(leche, "24", 42000, null)), administrador);
        var malo = inicial.sugerencia(norte, leche.id()).cargado();
        assertEquals(42000, malo.costoCentavos());
        // Sin decir que se corrige, no se carga dos veces.
        assertThrows(IllegalStateException.class, () -> inicial.registrar(norte, List.of(de(leche, "20", 4200, null)), administrador));

        inicial.registrar(norte, List.of(de(leche, "20", 4200, malo)), administrador);
        mismo("20", existencia(leche.id(), norte.id()));
        var bueno = inicial.sugerencia(norte, leche.id()).cargado();
        assertEquals(4200, bueno.costoCentavos());
        assertEquals(90000L, bueno.precios().get(leche.presentaciones().getFirst().id()));
        // Otra persona con la ventana vieja abierta no lo pisa.
        assertThrows(IllegalStateException.class, () -> inicial.registrar(norte, List.of(de(leche, "9", 100, malo)), administrador));
        assertEquals(0, numero("SELECT COUNT(*) FROM ajustes_inventario WHERE sucursal_id = '" + norte.id() + "'"), "no es una pérdida");
        assertTrue(consultar("SELECT descripcion FROM bitacora ORDER BY rowid DESC LIMIT 1").contains("antes 24 pzas a $420.00"));

        // Era de otra tienda: se quita y se puede volver a cargar, las veces que haga falta.
        for (int vez = 0; vez < 2; vez++) {
            inicial.quitar(norte, leche, inicial.sugerencia(norte, leche.id()).cargado(), administrador);
            mismo("0", existencia(leche.id(), norte.id()));
            org.junit.jupiter.api.Assertions.assertFalse(inicial.sugerencia(norte, leche.id()).yaTiene());
            inicial.registrar(norte, List.of(de(leche, "7", 4200, null)), administrador);
            mismo("7", existencia(leche.id(), norte.id()));
        }

        // Ya con un movimiento, se ajusta.
        var ultimo = inicial.sugerencia(norte, leche.id()).cargado();
        new AjusteService(db, dispositivo).registrar(com.cremerias.puntoventa.util.Ids.nuevo(), norte, leche, AjusteService.Motivo.FALTANTE,
                new BigDecimal("-1"), null, null, null, administrador);
        var ya = inicial.sugerencia(norte, leche.id());
        assertTrue(ya.yaTiene() && ya.cargado() == null);
        assertThrows(IllegalStateException.class, () -> inicial.registrar(norte, List.of(de(leche, "20", 4200, ultimo)), administrador));
        assertThrows(RuntimeException.class, () -> inicial.quitar(norte, leche, ultimo, supervisor));
    }
}
