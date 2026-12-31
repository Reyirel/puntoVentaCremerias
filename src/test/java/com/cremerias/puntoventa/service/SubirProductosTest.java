package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.admin.Administracion;
import com.cremerias.puntoventa.service.admin.SubirProductosService;
import com.cremerias.puntoventa.util.HojaExcel;
import com.cremerias.puntoventa.util.LectorExcel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Subir productos desde Excel: ida y vuelta por un archivo de verdad. */
class SubirProductosTest {

    @TempDir
    Path carpeta;

    @Test
    void creaLosNuevosDiceQueCorregirYNoRepiteNada() throws Exception {
        Database db = new Database(carpeta.resolve("excel.db"));
        new Migraciones(db).aplicar();
        PasswordHasher hasher = new PasswordHasher(4);
        String matriz = new DatosIniciales(db, hasher).sembrarSiVacia();
        String caja = db.con(c -> new DispositivoRepository().obtenerOCrear(c, matriz));
        Administracion admin = new Administracion(db, hasher, Clock.systemDefaultZone(), caja);
        Usuario jefe = admin.usuarios().listar().stream().map(f -> f.usuario())
                .filter(u -> u.usuario().equals("admin")).findFirst().orElseThrow();

        List<List<String>> filas = new ArrayList<>(SubirProductosService.plantilla());
        filas.add(List.of("Queso fresco", "kilo", "", "15", "Quesos", "", "", "00123"));
        filas.add(List.of("Crema 450 ml", "Pieza", "1,030", "", "Cremas", "Alpura", "0075010203", ""));
        filas.add(List.of("Sin peso", "Pieza", "", "", "", "", "", ""));
        filas.add(List.of("Mal vendido", "Litro", "5", "", "", "", "", ""));
        filas.add(List.of("queso  FRESCO", "Kilo", "", "", "", "", "", ""));
        filas.add(List.of("Otra con ese código", "Pieza", "10", "", "", "", "0075010203", ""));
        Path archivo = carpeta.resolve("p.xlsx");
        HojaExcel.escribir(archivo, "Productos", filas, SubirProductosService.COLUMNAS_DE_TEXTO);

        var servicio = admin.subirProductos();
        var r = servicio.revisar(LectorExcel.leer(archivo));
        assertEquals(List.of(4, 5), r.nuevos().stream().map(SubirProductosService.Nuevo::fila).toList());
        assertEquals(List.of(6, 7, 8, 9), r.problemas().stream().map(SubirProductosService.Problema::fila).toList());
        assertTrue(r.yaEstaban().isEmpty());

        var tiendas = admin.sucursales().tiendas();
        assertEquals(2, servicio.crear(r.nuevos(), tiendas, jefe).creados());
        var queso = admin.productos().listar().stream().filter(p -> p.nombre().equals("Queso fresco")).findFirst().orElseThrow();
        assertEquals(Unidad.KG, queso.unidad());
        assertEquals("00123", queso.clave());
        assertTrue(queso.sujetoMerma());
        var crema = admin.productos().listar().stream().filter(p -> p.nombre().equals("Crema 450 ml")).findFirst().orElseThrow();
        assertEquals("0075010203", crema.principal().codigoBarras());
        assertEquals(1030, crema.gramajeGramos().intValue());
        assertTrue(admin.limites().enSucursales(crema.id()).stream().allMatch(s -> s.asignado()));

        // El mismo archivo otra vez: nada nuevo.
        var otra = servicio.revisar(LectorExcel.leer(archivo));
        assertTrue(otra.nuevos().isEmpty());
        assertEquals(3, otra.yaEstaban().size());
    }

    @Test
    void unNombreLarguisimoOUnCodigoQueNoSeImprimeNoPasan() {
        Database db = new Database(carpeta.resolve("raros.db"));
        new Migraciones(db).aplicar();
        PasswordHasher hasher = new PasswordHasher(4);
        String matriz = new DatosIniciales(db, hasher).sembrarSiVacia();
        Administracion admin = new Administracion(db, hasher, Clock.systemDefaultZone(),
                db.con(c -> new DispositivoRepository().obtenerOCrear(c, matriz)));
        List<List<String>> filas = new ArrayList<>(SubirProductosService.plantilla());
        int van = filas.size();
        filas.add(List.of("Q".repeat(300), "Pieza", "10", "", "", "", "", ""));
        filas.add(List.of("Con eñe", "Pieza", "10", "", "", "", "ABC-ñ12", ""));
        filas.add(List.of("Con letras", "Pieza", "10", "", "", "", "ABC-12", ""));
        var r = admin.subirProductos().revisar(filas);
        assertEquals(List.of(van + 1, van + 2), r.problemas().stream().map(SubirProductosService.Problema::fila).toList());
        assertEquals(List.of(van + 3), r.nuevos().stream().map(SubirProductosService.Nuevo::fila).toList());
    }

    @Test
    void unArchivoQueNoEsDeExcelSeDiceClaro() throws Exception {
        Path malo = Files.writeString(carpeta.resolve("x.xlsx"), "hola");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> LectorExcel.leer(malo)).getMessage().contains("Excel"));
    }
}
