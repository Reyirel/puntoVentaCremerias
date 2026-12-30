package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.*;
import com.cremerias.puntoventa.service.admin.*;
import com.cremerias.puntoventa.util.Ids;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** Atajos para armar compras, surtidos, ajustes y devoluciones con productos nuevos. */
abstract class EscenarioLibre extends EscenarioBase {
    final LocalDate hoy = LocalDate.now();
    static BigDecimal n(String x) { return new BigDecimal(x); }
    void sql(String s) { Candados.sin(db, c -> c.createStatement().executeUpdate(s)); }
    Sucursal tienda(String codigo) {
        admin.sucursales().guardar(null, codigo, "Tienda " + codigo, null, null, administrador);
        return admin.sucursales().listar().stream().filter(s -> codigo.equals(s.codigo())).findFirst().orElseThrow();
    }
    ProductoCatalogo nuevo(String nombre, Unidad unidad) {
        boolean kilo = unidad == Unidad.KG;
        admin.productos().guardar(new ProductoAdminService.Datos(null, nombre, "Prueba", null, null, null, unidad, false,
                Disponibilidad.REGULAR, null, List.of(new Presentacion(null, null, kilo ? "Kilo" : "Pieza", kilo, BigDecimal.ONE,
                null, true, true)), List.of(), n("1000"), null, null), Ids.nuevo(), administrador);
        return catalogoAdmin(nombre);
    }
    CompraService.Proveedor proveedor() {
        if (admin.compras().proveedores().isEmpty()) admin.compras().guardarProveedor(null, "Lácteos", null, null, null, null, administrador);
        return admin.compras().proveedores().getFirst();
    }
    void comprar(ProductoCatalogo p, BigDecimal cantidad, long costo, LocalDate caduca) {
        admin.compras().registrar(Ids.nuevo(), proveedor(), null, hoy, List.of(new CompraService.Linea(p, null, cantidad,
                BigDecimal.ZERO, costo, caduca, null)), null, administrador);
        pausa();
    }
    static void pausa() { try { Thread.sleep(3); } catch (InterruptedException e) { } }
    static Map<String, Long> precios(ProductoCatalogo p, long precio) {
        return p.presentaciones().stream().collect(Collectors.toMap(Presentacion::id, x -> precio));
    }
    String mandar(Sucursal s, ProductoCatalogo p, BigDecimal cantidad, Long cobro, long precio) {
        String id = admin.surtidos().registrarConOrdenes(s, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(p, cantidad, precios(p, precio), cobro, cobro == null ? null : "Acuerdo")), null,
                null, administrador, List.of(), 0, List.of(), List.of(), null).resumen().id();
        pausa(); return id;
    }
    void recibir(String id, BigDecimal falta) {
        BigDecimal[] f = {falta};
        admin.recepciones().recibir(Ids.nuevo(), id, admin.recepciones().porRecibir(id).lineas().stream().map(l -> {
            BigDecimal q = f[0].min(l.enviada()); f[0] = f[0].subtract(q);
            return new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada().subtract(q));
        }).toList(), null, administrador);
    }
    void surtir(Sucursal s, ProductoCatalogo p, String cantidad, long cobro) { recibir(mandar(s, p, n(cantidad), cobro, 50000), BigDecimal.ZERO); }
    void ajustar(Sucursal s, ProductoCatalogo p, BigDecimal cuanto) {
        new AjusteService(db, dispositivo).registrar(Ids.nuevo(), s, p, cuanto.signum() > 0 ? AjusteService.Motivo.SOBRANTE
                : AjusteService.Motivo.FALTANTE, cuanto, null, null, null, administrador);
        pausa();
    }
    void devolver(Sucursal s, ProductoCatalogo p, BigDecimal cuanto, DevolucionService.EstadoProducto e) {
        admin.devolucionesSucursal().registrar(Ids.nuevo(), s, List.of(new DevolucionSucursalService.Linea(p, cuanto, e)), "Prueba", true, administrador);
        pausa();
    }
    void convertir(Sucursal s, ProductoCatalogo de, BigDecimal cuanto, ProductoCatalogo a, BigDecimal salen, BigDecimal cadaUno) {
        new TransformacionService(db, dispositivo).registrar(Ids.nuevo(), s, de, cuanto, a, salen, cadaUno, precios(a, 50000), null, administrador);
        pausa();
    }
}
