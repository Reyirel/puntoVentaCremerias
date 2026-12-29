package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.*;
import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.service.admin.*;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Muchas operaciones al azar (con semilla fija): en cada paso cuadran existencia, saldo, efectivo y costo. */
class MercanciaAlAzarTest extends EscenarioLibre {
    Random z; Map<String, BigDecimal> debeHaber = new HashMap<>(); Map<String, Integer> hechas = new TreeMap<>(), rechazos = new TreeMap<>();
    long cargos, abonos, efectivo; double peor = 0;
    void mueve(ProductoCatalogo p, Sucursal s, BigDecimal q) { debeHaber.merge(p.id() + "@" + s.id(), q, BigDecimal::add); }
    BigDecimal cant(ProductoCatalogo p, int max) { return p.unidad() == Unidad.PZA ? BigDecimal.valueOf(1 + z.nextInt(max)) : BigDecimal.valueOf(1 + z.nextInt(max * 1000), 3); }

    @ParameterizedTest @ValueSource(ints = {1, 2, 3, 4}) void largo(int semilla) {
        z = new Random(semilla);
        ProductoCatalogo barra = nuevo("Barra", Unidad.KG), medio = nuevo("Medio", Unidad.PZA), dulce = nuevo("Dulce", Unidad.PZA), rallado = nuevo("Rallado", Unidad.KG);
        List<ProductoCatalogo> ps = List.of(barra, medio, dulce, rallado);
        com.cremerias.puntoventa.model.Turno t = caja.abrir(cajero, 0);
        DevolucionService dev = new DevolucionService(db, dispositivo);
        List<String> camino = new ArrayList<>(); Map<String, Object[]> env = new HashMap<>(); List<Ticket> tickets = new ArrayList<>();
        for (int paso = 0; paso < 260; paso++) {
            int op = z.nextInt(100); ProductoCatalogo p = ps.get(z.nextInt(4)); Sucursal lugar = z.nextBoolean() ? matriz : almacen;
            String que = op < 16 ? "compra" : op < 32 ? "manda" : op < 46 ? "recibe" : op < 64 ? "vende" : op < 71 ? "devuelve cliente" : op < 78 ? "conteo"
                    : op < 87 ? "convierte" : op < 92 ? "devuelve almacen" : op < 95 ? "cancela" : op < 97 ? "aclara" : op < 98 ? "proveedor" : "paga";
            try {
                switch (que) {
                    case "compra" -> { BigDecimal q = cant(p, 20); comprar(p, q, 100 + z.nextInt(20000), z.nextInt(3) == 0 ? null : hoy.plusDays(1 + z.nextInt(5))); mueve(p, almacen, q); }
                    case "manda" -> { BigDecimal q = cant(p, 12); String id = mandar(matriz, p, q, z.nextBoolean() ? null : 200L + z.nextInt(30000), 100 + z.nextInt(50000)); mueve(p, almacen, q.negate()); camino.add(id); env.put(id, new Object[]{p, q}); }
                    case "recibe", "cancela" -> { if (camino.isEmpty()) continue; String id = camino.get(z.nextInt(camino.size())); Object[] e = env.get(id); BigDecimal q = (BigDecimal) e[1];
                        if (que.equals("cancela")) { admin.recepciones().cancelar(Ids.nuevo(), id, "x", administrador); mueve((ProductoCatalogo) e[0], almacen, q); }
                        else { BigDecimal falta = z.nextInt(3) == 0 ? cant((ProductoCatalogo) e[0], 5).min(q) : BigDecimal.ZERO; recibir(id, falta); mueve((ProductoCatalogo) e[0], matriz, q.subtract(falta)); }
                        camino.remove(id); }
                    case "vende" -> { BigDecimal q = cant(p, 6); ProductoCatalogo p2 = ps.get(z.nextInt(4)); List<VentaService.Renglon> r = new ArrayList<>(List.of(new VentaService.Renglon(articulo(p.nombre()), q)));
                        BigDecimal q2 = cant(p2, 3); if (p2 != p) r.add(new VentaService.Renglon(articulo(p2.nombre()), q2));
                        Ticket k = vender(t, r); tickets.add(k); efectivo += k.totalCentavos(); mueve(p, matriz, q.negate()); if (p2 != p) mueve(p2, matriz, q2.negate()); }
                    case "devuelve cliente" -> { if (tickets.isEmpty()) continue; Ticket k = tickets.get(z.nextInt(tickets.size())); if (dev.venta(k.ventaId()).cancelada()) continue;
                        if (z.nextInt(4) == 0) { var vd = dev.venta(k.ventaId()); ventas.cancelar(k.ventaId(), t, cajero.usuario(), supervisor, "x"); efectivo -= k.totalCentavos();
                            for (var r : vd.renglones()) mueve(ps.stream().filter(x -> x.id().equals(r.productoId())).findFirst().orElseThrow(), matriz, r.disponible()); }
                        else { var r = dev.venta(k.ventaId()).renglones().getFirst(); BigDecimal max = r.disponible(); if (max.signum() <= 0) continue;
                            ProductoCatalogo x = ps.stream().filter(y -> y.id().equals(r.productoId())).findFirst().orElseThrow(); BigDecimal q = cant(x, 4).min(max); boolean bueno = z.nextInt(3) > 0;
                            var res = dev.registrar(Ids.nuevo(), k.ventaId(), List.of(new DevolucionService.LineaDevolucion(r.ventaDetalleId(), q, bueno ? EstadoProducto.VENDIBLE : EstadoProducto.DANADO)), DevolucionService.Tipo.DEVOLUCION, DevolucionService.Metodo.EFECTIVO, "x", t, cajero.usuario(), supervisor);
                            efectivo -= numero("SELECT reembolso_centavos FROM devoluciones_venta WHERE id='" + res.id() + "'"); if (bueno) mueve(x, matriz, q); } }
                    case "conteo" -> { BigDecimal q = cant(p, 3); if (z.nextBoolean()) q = q.negate(); ajustar(lugar, p, q); mueve(p, lugar, q); }
                    case "convierte" -> { if (z.nextBoolean()) { BigDecimal q = BigDecimal.valueOf(500 + z.nextInt(8000), 3); BigDecimal s = q.multiply(n("2")).setScale(0, RoundingMode.DOWN); if (z.nextInt(3) == 0) s = s.subtract(BigDecimal.ONE); if (s.signum() <= 0) continue;
                            convertir(lugar, barra, q, medio, s, n("0.5")); mueve(barra, lugar, q.negate()); mueve(medio, lugar, s); }
                        else { BigDecimal q = BigDecimal.valueOf(1 + z.nextInt(9)); BigDecimal s = q.multiply(n("0.49")); convertir(lugar, medio, q, rallado, s, n("2")); mueve(medio, lugar, q.negate()); mueve(rallado, lugar, s); } }
                    case "devuelve almacen" -> { BigDecimal q = cant(p, 6); EstadoProducto e = z.nextInt(3) == 0 ? EstadoProducto.DANADO : EstadoProducto.VENDIBLE; devolver(matriz, p, q, e); mueve(p, matriz, q.negate()); if (e == EstadoProducto.VENDIBLE) mueve(p, almacen, q); }
                    case "aclara" -> { var d = admin.recepciones().diferencias(true, administrador); if (d.isEmpty()) continue; var x = d.getFirst(); var de = z.nextBoolean() ? RecepcionSurtidoService.Decision.PERDIDA : RecepcionSurtidoService.Decision.REINGRESO_ALMACEN;
                        admin.recepciones().aclarar(Ids.nuevo(), x, de, z.nextBoolean(), "x", administrador); if (de == RecepcionSurtidoService.Decision.REINGRESO_ALMACEN) mueve(ps.stream().filter(y -> y.nombre().equals(x.producto()) || x.producto().startsWith(y.nombre())).findFirst().orElseThrow(), almacen, x.cantidad()); }
                    case "proveedor" -> { BigDecimal q = cant(p, 4); admin.compras().devolverAProveedor(Ids.nuevo(), proveedor(), null, List.of(new CompraService.LineaDevolucion(p, null, q)), "x", null, null, administrador); mueve(p, almacen, q.negate()); }
                    default -> { long s = admin.credito().saldo(matriz.id()); if (s <= 1) continue; admin.credito().abonar(matriz, 1 + z.nextInt((int) Math.min(s, 1000000)), null, administrador); }
                }
                hechas.merge(que, 1, Integer::sum);
            } catch (IllegalStateException | IllegalArgumentException | NoSuchElementException e) { rechazos.merge(que + ": " + String.valueOf(e.getMessage()).replaceAll("[0-9.,]+", "#"), 1, Integer::sum); }
            revisar(semilla + "/" + paso + " " + que, ps, t);
        }
        System.out.println("AZAR " + semilla + " hechas " + hechas + "\n rechazos " + rechazos + "\n peor costo " + peor);
    }
    void revisar(String d, List<ProductoCatalogo> ps, com.cremerias.puntoventa.model.Turno t) {
        for (ProductoCatalogo p : ps) for (Sucursal s : List.of(matriz, almacen)) {
            String q = consultar("SELECT ROUND(COALESCE(SUM(m.cantidad),0),3) FROM movimientos_inventario m JOIN lotes l ON l.id=m.lote_id WHERE m.producto_id='" + p.id() + "' AND m.sucursal_id='" + s.id() + "' AND NOT (" + com.cremerias.puntoventa.repository.LoteRepository.EN_CAMINO + ")");
            assertEquals(0, debeHaber.getOrDefault(p.id() + "@" + s.id(), BigDecimal.ZERO).setScale(3, RoundingMode.HALF_UP).compareTo(new BigDecimal(q).setScale(3, RoundingMode.HALF_UP)), d + " " + p.nombre() + " " + s.nombre() + " " + debeHaber.get(p.id() + "@" + s.id()) + " vs " + q);
        }
        assertEquals(0, numero("SELECT COUNT(*) FROM v_existencias_lote WHERE existencia < -0.0005"), d + " negativo");
        assertEquals(0, numero("SELECT COUNT(*) FROM v_existencias_lote e WHERE ABS(e.existencia-(SELECT SUM(cantidad) FROM movimientos_inventario m WHERE m.lote_id=e.lote_id))>0.0005"), d + " vista");
        long saldo = numero("SELECT COALESCE(SUM(CASE tipo WHEN 'CARGO' THEN monto_centavos ELSE -monto_centavos END),0) FROM movimientos_credito WHERE sucursal_id='" + matriz.id() + "'");
        assertEquals(saldo, admin.credito().saldo(matriz.id()), d);
        assertEquals(Math.max(0, saldo), admin.credito().notasPendientes(matriz.id(), hoy).stream().mapToLong(CreditoService.NotaPendiente::pendienteCentavos).sum(), d + " notas");
        assertEquals(0, numero("SELECT COUNT(*) FROM ventas v WHERE total_centavos <> (SELECT SUM(monto_centavos) FROM venta_pagos WHERE venta_id=v.id) OR total_centavos <> (SELECT SUM(importe_centavos) FROM venta_detalle WHERE venta_id=v.id)"), d + " pagos");
        assertEquals(efectivo, caja.resumen(t).efectivoEsperado(), d + " efectivo");
        // lo que se mueve de lugar o se convierte conserva su costo
        String x = consultar("SELECT referencia_id || ' ' || tipo || ' ' || ABS(ROUND(v,3)) || ' ' || n FROM (SELECT m.referencia_id, MIN(m.tipo) tipo, COUNT(*) n, SUM(m.cantidad*l.costo_exacto) v FROM movimientos_inventario m JOIN v_lotes l ON l.id=m.lote_id WHERE m.tipo IN ('SURTIDO_SALIDA','SURTIDO_ENTRADA','TRANSFORMACION_SALIDA','TRANSFORMACION_ENTRADA','CANCELACION_SURTIDO') GROUP BY m.referencia_id) ORDER BY ABS(v)/n DESC LIMIT 1");
        if (x != null) { String[] a = x.split(" "); peor = Math.max(peor, Double.parseDouble(a[2])); assertTrue(Double.parseDouble(a[2]) <= Integer.parseInt(a[3]), d + " costo " + x); }
        // ninguna conversión alarga ni acorta de más: lo nuevo nunca caduca después que lo que lleva
        assertEquals(0, numero("SELECT COUNT(*) FROM transformaciones t JOIN movimientos_inventario m ON m.referencia_id=t.id AND m.tipo='TRANSFORMACION_SALIDA' JOIN caducidades_lote o ON o.id=m.lote_id LEFT JOIN caducidades_lote k ON k.id=t.lote_destino_id WHERE o.caduca_el IS NOT NULL AND (k.caduca_el IS NULL OR k.caduca_el > o.caduca_el)"), d + " caducidad");
        assertEquals(0, numero("SELECT COUNT(*) FROM transformaciones t WHERE ABS(t.cantidad_origen+(SELECT SUM(cantidad) FROM movimientos_inventario m WHERE m.referencia_id=t.id AND m.tipo='TRANSFORMACION_SALIDA'))>0.0005 OR cantidad_destino<=0 OR merma_origen < -0.0005"), d + " conv");
    }
}
