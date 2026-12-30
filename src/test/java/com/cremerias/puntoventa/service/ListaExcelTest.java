package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.service.admin.ListaExcelService;
import com.cremerias.puntoventa.service.admin.ListaExcelService.Revision;
import com.cremerias.puntoventa.util.HojaExcel;
import com.cremerias.puntoventa.util.LectorExcel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cambiar precios, mínimos y máximos con Excel: ida y vuelta por un archivo de verdad. */
class ListaExcelTest extends EscenarioBase {

    private static final int PRECIO = 5;
    private static final int MINIMO = 8;
    private static final int MAXIMO = 10;
    private ListaExcelService servicio;
    private ProductoCatalogo leche;
    private ProductoCatalogo queso;
    private List<List<String>> lista;

    @BeforeEach
    void bajarLaLista() throws Exception {
        servicio = admin.listaExcel();
        leche = catalogoAdmin("Leche entera 1 L");
        queso = catalogoAdmin("Queso Oaxaca");
        admin.limites().guardar(matriz, List.of(cambio(leche, "5", "20"), cambio(queso, "1", "4")), administrador);
        lista = deExcel(servicio.lista(List.of(matriz), administrador));
    }

    private static LimitesService.Cambio cambio(ProductoCatalogo p, String min, String max) {
        return new LimitesService.Cambio(p, new BigDecimal(min), new BigDecimal(max));
    }

    private List<List<String>> deExcel(List<List<String>> filas) throws Exception {
        Path archivo = carpeta.resolve("lista.xlsx");
        HojaExcel.escribir(archivo, "Lista", filas, ListaExcelService.COLUMNAS_DE_TEXTO);
        List<List<String>> leidas = new ArrayList<>();
        for (List<String> f : LectorExcel.leer(archivo)) {
            List<String> completa = new ArrayList<>(f);
            while (completa.size() < ListaExcelService.TITULOS.size()) {
                completa.add("");
            }
            leidas.add(completa);
        }
        return leidas;
    }

    /** El primer renglón del producto: ahí van su presentación principal, su mínimo y su máximo. */
    private List<String> renglon(ProductoCatalogo p) {
        return lista.stream().filter(f -> f.get(1).equals(p.nombre()) && !f.get(7).isEmpty()).findFirst().orElseThrow();
    }

    private Revision revisar() throws Exception {
        return servicio.revisar(deExcel(lista), administrador);
    }

    private Map<String, Long> precios(ProductoCatalogo p) {
        Map<String, Long> m = new java.util.HashMap<>();
        fila(p).precios().forEach(x -> m.put(x.presentacion().nombreClaro(), x.precioCentavos()));
        return m;
    }

    private InventarioSucursalService.Fila fila(ProductoCatalogo p) {
        return new InventarioSucursalService(db).listar(matriz.id()).stream()
                .filter(f -> f.producto().id().equals(p.id())).findFirst().orElseThrow();
    }

    @Test
    void subirlaSinLlenarNoCambiaNada() throws Exception {
        Revision r = revisar();
        assertTrue(r.cambios().isEmpty() && r.problemas().isEmpty() && r.grupos().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> servicio.guardar(r, "Subió el costo", administrador));
    }

    @Test
    void cambiaSoloLoQueSeLleno() throws Exception {
        assertEquals("kilos", renglon(queso).get(6));
        assertEquals("1", renglon(queso).get(7));
        Map<String, Long> antes = precios(leche);
        Map<String, Long> antesQueso = precios(queso);
        String presentacion = renglon(leche).get(2);
        long nuevo = antes.get(presentacion) + 123;
        renglon(leche).set(PRECIO, BigDecimal.valueOf(nuevo, 2).toPlainString());
        renglon(queso).set(MINIMO, "1.5");
        renglon(queso).set(MAXIMO, "6000 g");

        Revision r = revisar();
        assertTrue(r.problemas().isEmpty(), () -> r.problemas().toString());
        assertEquals(1, r.precios());
        assertEquals(1, r.limites());
        assertEquals(antes, precios(leche)); // revisar no guarda
        servicio.guardar(r, "Subió el costo", administrador);

        Map<String, Long> esperado = new java.util.HashMap<>(antes);
        esperado.put(presentacion, nuevo);
        assertEquals(esperado, precios(leche));
        assertEquals(antesQueso, precios(queso));
        mismo("1.5", fila(queso).minimo());
        mismo("6", fila(queso).maximo());
        mismo("5", fila(leche).minimo());

        // El mismo archivo otra vez, por ejemplo tras corregir un renglón: lo ya guardado ni cambia ni estorba.
        Revision otra = revisar();
        assertTrue(otra.grupos().isEmpty());
        assertTrue(otra.problemas().isEmpty(), () -> otra.problemas().toString());
    }

    @Test
    void loQueOtraPersonaCambioNoSePisa() throws Exception {
        String presentacion = renglon(leche).get(2);
        long antes = precios(leche).get(presentacion);
        renglon(leche).set(PRECIO, BigDecimal.valueOf(antes + 500, 2).toPlainString());
        renglon(queso).set(MAXIMO, "9");
        Revision vista = revisar();
        assertEquals(2, vista.grupos().size());

        // Otra persona cambia el máximo del queso entre la revisión y el guardado: no queda nada a medias.
        admin.limites().guardar(matriz, List.of(cambio(queso, "2", "7")), administrador);
        assertThrows(IllegalStateException.class, () -> servicio.guardar(vista, "Subió el costo", administrador));
        assertEquals(antes, precios(leche).get(presentacion));
        mismo("7", fila(queso).maximo());

        Revision otra = revisar();
        assertEquals(1, otra.grupos().size());
        assertEquals(1, otra.problemas().size());
        assertTrue(otra.problemas().getFirst().motivo().contains("después de que bajaste"));

        String id = fila(leche).precios().stream().filter(p -> p.presentacion().nombreClaro().equals(presentacion))
                .findFirst().orElseThrow().presentacion().id();
        admin.precioEnTienda().cambiar(leche, List.of(matriz), Map.of(id, antes + 100), "Estaba mal", administrador);
        assertThrows(IllegalStateException.class, () -> servicio.guardar(otra, "Subió el costo", administrador));
        assertEquals(antes + 100, precios(leche).get(presentacion));
    }

    @Test
    void loMalEscritoSeDiceYLoDemasSigue() throws Exception {
        renglon(leche).set(PRECIO, "caro");
        renglon(queso).set(MINIMO, "9"); // arriba de su máximo de 4 kg
        lista.add(new ArrayList<>(List.of("Tienda que no existe", "Queso Oaxaca", "", "", "", "10", "", "", "", "", "")));
        lista.add(new ArrayList<>(List.of(matriz.nombre(), "Producto inventado", "", "", "", "10", "", "", "", "", "")));
        Revision r = revisar();
        assertEquals(4, r.problemas().size(), () -> r.problemas().toString());
        assertTrue(r.grupos().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> servicio.revisar(List.of(List.of("Nombre", "Precio")), administrador));
    }

    /** Maestro 12.2: los errores se dicen por fila; no se cambia lo que escribieron. */
    @Test
    void lasPiezasYLosGramosPartidosSeDicenEnVezDeRedondearse() throws Exception {
        for (String partida : List.of("10.5", "0.4", "10,5", "10.5 pzas")) {
            renglon(leche).set(MINIMO, partida);
            Revision r = revisar();
            assertTrue(r.grupos().isEmpty());
            assertEquals("El mínimo va en piezas completas: «" + partida + "».", r.problemas().getFirst().motivo());
        }
        renglon(leche).set(MINIMO, "");
        renglon(queso).set(MAXIMO, "2.5 g");
        assertEquals("El máximo va en gramos completos: «2.5 g». Si son kilos, escribe «2.5 kg».", revisar().problemas().getFirst().motivo());

        renglon(queso).set(MAXIMO, "2.5");
        renglon(leche).set(MINIMO, "9.9999999999999998"); // así deja Excel algunas fórmulas
        Revision r = revisar();
        assertEquals(List.of(), r.problemas());
        servicio.guardar(r, null, administrador);
        mismo("10", fila(leche).minimo());
        mismo("2.5", fila(queso).maximo());
    }

    @Test
    void avisaSiPierdeDineroOSiEsUnCambioMuyGrande() throws Exception {
        renglon(leche).set(PRECIO, "0.05");
        renglon(queso).set(MAXIMO, "400000");
        Revision r = revisar();
        assertEquals(2, r.cambios().size());
        r.cambios().forEach(c -> assertNotNull(c.raro(), c::toString));
        assertTrue(r.cambios().stream().anyMatch(c -> c.raro().contains("perderías")));
    }

    /** Una lista bajada antes del cambio dice «gramos»: 6000 son 6 kilos, también en un renglón que no lo dice. */
    @Test
    void laListaViejaEnGramosSeSigueLeyendo() throws Exception {
        renglon(queso).set(6, "gramos");
        renglon(queso).set(7, "1000");
        renglon(queso).set(9, "4000");
        renglon(queso).set(MAXIMO, "6000");
        Revision r = revisar();
        assertEquals(List.of(), r.problemas());
        mismo("6", r.grupos().getFirst().limite().maximo());
        assertNull(r.cambios().getFirst().raro());

        List<String> segundo = new ArrayList<>(renglon(queso));
        renglon(queso).set(MAXIMO, "");
        segundo.set(6, "");
        lista.add(segundo);
        mismo("6", revisar().grupos().getFirst().limite().maximo());
    }

    @Test
    void enKilosAvisaSiParecenGramos() throws Exception {
        renglon(queso).set(MAXIMO, "6000");
        assertTrue(revisar().cambios().getFirst().raro().contains("gramos"));
    }

    @Test
    void soloElAdministrador() {
        assertThrows(RuntimeException.class, () -> servicio.lista(List.of(matriz), supervisor));
        assertThrows(RuntimeException.class, () -> servicio.revisar(lista, supervisor));
        assertFalse(lista.isEmpty());
    }
}
