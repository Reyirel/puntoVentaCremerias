package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.*;
import com.cremerias.puntoventa.service.DevolucionService.EstadoProducto;
import com.cremerias.puntoventa.service.DevolucionService.Metodo;
import com.cremerias.puntoventa.service.admin.ResumenDiaService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Un día al azar (con semilla fija) en una tienda con dos cajas: ventas con el pago repartido, retiros, devoluciones por
 * cada forma de pago, cancelaciones y cambios de turno. La cuenta se lleva aparte, a mano, y al final el corte, el
 * resumen del día, los indicadores y la lista de ventas tienen que decir lo mismo.
 */
class DineroAlAzarTest extends EscenarioLibre {

    /** Lo que debería decir el corte de un turno, contado aquí y no por el sistema. */
    private static final class Cuenta {
        long fondo;
        long efectivo;
        long tarjeta;
        long transferencia;
        long entradas;
        long retiros;
        long devueltoEfectivo;
        long devuelto;
        int ventas;
        int canceladas;

        long enCajon() {
            return fondo + efectivo + entradas - retiros - devueltoEfectivo;
        }

        long vendido() {
            return efectivo + tarjeta + transferencia;
        }
    }

    private record Hecha(Ticket ticket, Turno turno, long efectivo, long tarjeta, long transferencia) {
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void elCorteLosReportesYElCajonDicenLoMismo(int semilla) {
        Random z = new Random(semilla);
        List<ProductoCatalogo> productos = List.of(nuevo("Queso", Unidad.KG), nuevo("Leche", Unidad.PZA), nuevo("Crema", Unidad.KG));
        for (ProductoCatalogo p : productos) {
            for (int i = 0; i < 3; i++) {
                comprar(p, n("400"), 100000 + z.nextInt(900000), null);
                recibir(mandar(matriz, p, n("130"), null, 1000 + z.nextInt(30000)), BigDecimal.ZERO);
            }
        }
        String segunda = Ids.nuevo();
        sql("INSERT INTO dispositivo (id, nombre, sucursal_id, creado_en) VALUES ('" + segunda + "', 'Caja 2', '"
                + matriz.id() + "', '" + com.cremerias.puntoventa.util.Tiempo.ahora() + "')");
        List<CajaService> cajas = List.of(caja, new CajaService(db, segunda));
        List<VentaService> venden = List.of(ventas, new VentaService(db, segunda));
        List<DevolucionService> devuelven = List.of(new DevolucionService(db, dispositivo), new DevolucionService(db, segunda));
        Sesion otro = new Sesion(cajero.id(), cajero.usuario(), segunda, cajero.inicio(), cajero.modo());
        List<Sesion> sesiones = List.of(cajero, otro);

        Map<String, Cuenta> cuentas = new LinkedHashMap<>();
        Turno[] turnos = new Turno[2];
        for (int i = 0; i < 2; i++) {
            turnos[i] = abrir(cajas.get(i), sesiones.get(i), z, cuentas);
        }
        List<Hecha> hechas = new ArrayList<>();
        Map<String, Integer> rechazos = new TreeMap<>();
        for (int paso = 0; paso < 220; paso++) {
            int i = z.nextInt(2);
            Turno t = turnos[i];
            Cuenta k = cuentas.get(t.id());
            int op = z.nextInt(100);
            try {
                if (op < 58) {
                    List<VentaService.Renglon> renglones = new ArrayList<>();
                    for (ProductoCatalogo p : productos) {
                        if (z.nextInt(3) > 0) {
                            renglones.add(new VentaService.Renglon(articulo(p.nombre()), p.unidad() == Unidad.PZA
                                    ? BigDecimal.valueOf(1 + z.nextInt(6)) : BigDecimal.valueOf(1 + z.nextInt(2500), 3)));
                        }
                    }
                    if (renglones.isEmpty()) {
                        continue;
                    }
                    long total = renglones.stream().mapToLong(r -> total(r)).sum();
                    long tarjeta = z.nextInt(3) == 0 ? z.nextLong(total + 1) : 0;
                    long transferencia = z.nextInt(3) == 0 ? z.nextLong(total - tarjeta + 1) : 0;
                    long efectivo = total - tarjeta - transferencia;
                    List<Pago> pagos = new ArrayList<>();
                    if (tarjeta > 0) {
                        pagos.add(new Pago(MetodoPago.TARJETA, tarjeta, "1"));
                    }
                    if (transferencia > 0) {
                        pagos.add(new Pago(MetodoPago.TRANSFERENCIA, transferencia, "2"));
                    }
                    if (efectivo > 0) {
                        pagos.add(new Pago(MetodoPago.EFECTIVO, efectivo + z.nextInt(20000), null));
                    }
                    Ticket ticket = venden.get(i).registrar(renglones, pagos, sesiones.get(i), t);
                    assertEquals(total, ticket.totalCentavos());
                    k.efectivo += efectivo;
                    k.tarjeta += tarjeta;
                    k.transferencia += transferencia;
                    k.ventas++;
                    hechas.add(new Hecha(ticket, t, efectivo, tarjeta, transferencia));
                } else if (op < 78 && !hechas.isEmpty()) {
                    // La devolución se puede hacer en la otra caja: sale de ese cajón y cuenta en ese turno.
                    Hecha h = hechas.get(z.nextInt(hechas.size()));
                    var venta = devuelven.get(i).venta(h.ticket().ventaId());
                    List<DevolucionService.LineaDevolucion> lineas = new ArrayList<>();
                    for (var r : venta.renglones()) {
                        BigDecimal queda = r.disponible();
                        if (queda.signum() > 0 && z.nextBoolean()) {
                            BigDecimal cuanto = z.nextBoolean() ? queda : r.unidad() == Unidad.PZA
                                    ? BigDecimal.valueOf(1 + z.nextInt(queda.intValueExact()))
                                    : BigDecimal.valueOf(1 + z.nextInt(queda.movePointRight(3).intValueExact()), 3);
                            lineas.add(new DevolucionService.LineaDevolucion(r.ventaDetalleId(), cuanto,
                                    z.nextInt(3) > 0 ? EstadoProducto.VENDIBLE : EstadoProducto.DANADO));
                        }
                    }
                    if (lineas.isEmpty()) {
                        continue;
                    }
                    Metodo metodo = Metodo.values()[z.nextInt(Metodo.values().length)];
                    long regresado = devuelven.get(i).registrar(Ids.nuevo(), venta.ventaId(), lineas,
                            DevolucionService.Tipo.DEVOLUCION, metodo, "x", t, cajero.usuario(), supervisor).reembolsoCentavos();
                    k.devuelto += regresado;
                    k.devueltoEfectivo += metodo == Metodo.EFECTIVO ? regresado : 0;
                } else if (op < 86 && !hechas.isEmpty()) {
                    Hecha h = hechas.get(z.nextInt(hechas.size()));
                    venden.get(i).cancelar(h.ticket().ventaId(), t, cajero.usuario(), supervisor, "x");
                    k.efectivo -= h.efectivo();
                    k.tarjeta -= h.tarjeta();
                    k.transferencia -= h.transferencia();
                    k.ventas--;
                    k.canceladas++;
                } else if (op < 95) {
                    boolean retiro = z.nextInt(3) > 0;
                    long monto = 1 + z.nextInt(150000);
                    cajas.get(i).registrarMovimiento(t, retiro ? CajaService.TipoMovimiento.RETIRO
                            : CajaService.TipoMovimiento.ENTRADA, monto, "x", cajero.usuario(), supervisor);
                    if (retiro) {
                        k.retiros += monto;
                    } else {
                        k.entradas += monto;
                    }
                } else if (op >= 98) {
                    cajas.get(i).cerrar(t, Math.max(0, k.enCajon() + z.nextInt(2001) - 1000), null, cajero.usuario());
                    turnos[i] = abrir(cajas.get(i), sesiones.get(i), z, cuentas);
                }
            } catch (IllegalStateException | IllegalArgumentException e) {
                rechazos.merge(String.valueOf(e.getMessage()).replaceAll("[0-9.,$]+", "#"), 1, Integer::sum);
            }
            for (int j = 0; j < 2; j++) {
                igual(semilla + "/" + paso, cuentas.get(turnos[j].id()), cajas.get(j).resumen(turnos[j]));
            }
        }
        alFinal(semilla, cuentas);
        nadieRecibeMasDeLoQuePago();
        System.out.println("DINERO " + semilla + " ventas " + hechas.size() + " rechazos " + rechazos);
    }

    private static Turno abrir(CajaService caja, Sesion sesion, Random z, Map<String, Cuenta> cuentas) {
        Cuenta k = new Cuenta();
        k.fondo = z.nextInt(100000);
        Turno t = caja.abrir(sesion, k.fondo);
        cuentas.put(t.id(), k);
        return t;
    }

    /** El total del renglón como lo enseña la pantalla. */
    private static long total(VentaService.Renglon r) {
        Carrito carrito = new Carrito();
        carrito.agregar(r.producto(), r.cantidad());
        return carrito.total();
    }

    private static void igual(String donde, Cuenta k, ResumenTurno r) {
        assertEquals(k.enCajon(), r.efectivoEsperado(), donde + " cajón");
        assertTrue(r.efectivoEsperado() >= 0, donde + " cajón en negativo");
        assertEquals(k.vendido(), r.totalVentas(), donde + " vendido");
        assertEquals(k.efectivo, r.ventasEfectivo(), donde + " efectivo");
        assertEquals(k.tarjeta, r.ventasTarjeta(), donde + " tarjeta");
        assertEquals(k.transferencia, r.ventasTransferencia(), donde + " transferencia");
        assertEquals(k.entradas, r.entradas(), donde + " entradas");
        assertEquals(k.retiros, r.retiros(), donde + " retiros");
        assertEquals(k.devuelto, r.totalDevuelto(), donde + " devuelto");
        assertEquals(k.ventas, r.numeroVentas(), donde + " tickets");
        assertEquals(k.canceladas, r.numeroCanceladas(), donde + " canceladas");
    }

    private void alFinal(int semilla, Map<String, Cuenta> cuentas) {
        LocalDate dia = LocalDate.now();
        assertEquals(hoy, dia, "La prueba cruzó la medianoche: repetir.");
        long neto = cuentas.values().stream().mapToLong(k -> k.vendido() - k.devuelto).sum();
        int tickets = cuentas.values().stream().mapToInt(k -> k.ventas).sum();

        var tienda = new ResumenDiaService(db).tiendas(dia).stream().filter(x -> x.nombre().equals(matriz.nombre())).findFirst().orElseThrow();
        assertEquals(neto, tienda.ventas(), semilla + " resumen del día");
        assertEquals(tickets, tienda.tickets());

        var indicadores = new IndicadoresService(db, dispositivo, admin.gastos(), admin.nomina(), admin.credito());
        var r = indicadores.calcular(administrador, matriz.id(), dia, dia);
        assertEquals(neto, r.ventaNeta(), semilla + " indicadores");
        assertEquals(neto, indicadores.ventaPorDia(administrador, matriz.id(), dia.minusDays(3), dia).stream()
                .mapToLong(IndicadoresService.VentaDia::totalCentavos).sum(), semilla + " venta por día");

        var lista = ventas.listar(matriz.id(), dia, dia, administrador);
        assertEquals(neto, lista.stream().mapToLong(VentaService.Registro::netoCentavos).sum(), semilla + " lista de ventas");
        long ganado = ventas.gananciaEn(matriz.id(), dia, dia, administrador);
        assertEquals(r.utilidadBruta(), ganado, 2, semilla + " ganancia en indicadores y en ventas");
        assertEquals(ganado, lista.stream().filter(v -> v.gananciaCentavos() != null)
                .mapToLong(VentaService.Registro::gananciaCentavos).sum(), lista.size(), semilla + " ganancia sumada");

        var persona = new ResumenDiaService(db).persona(cajero.usuario().id(), dia, dia);
        assertEquals(neto, persona.ventas(), semilla + " lo que vendió la persona");
        for (var corte : caja.cortesDelDia(matriz.id(), dia)) {
            Cuenta k = cuentas.get(corte.turno().id());
            assertEquals(k.enCajon(), corte.efectivoEsperado(), semilla + " corte guardado");
            assertEquals(k.vendido() - k.devuelto, corte.totalVendido(), semilla + " vendido en el corte");
        }
    }

    private void nadieRecibeMasDeLoQuePago() {
        assertEquals(0, numero("SELECT COUNT(*) FROM ventas v WHERE (SELECT COALESCE(SUM(reembolso_centavos), 0)"
                + " FROM devoluciones_venta WHERE venta_id = v.id) > v.total_centavos"));
        assertEquals(0, numero("""
                SELECT COUNT(*) FROM (SELECT venta_id, metodo_reembolso m, SUM(reembolso_centavos) r FROM devoluciones_venta
                    WHERE metodo_reembolso IN ('TARJETA', 'TRANSFERENCIA') GROUP BY 1, 2) d
                WHERE d.r > (SELECT COALESCE(SUM(monto_centavos), 0) FROM venta_pagos p WHERE p.venta_id = d.venta_id AND p.metodo = d.m)"""));
        assertEquals(0, numero("SELECT COUNT(*) FROM venta_detalle d WHERE (SELECT COALESCE(SUM(x.cantidad), 0)"
                + " FROM devolucion_venta_detalle x WHERE x.venta_detalle_id = d.id) > d.cantidad + 0.0005"));
        assertEquals(0, numero("SELECT COUNT(*) FROM v_existencias_lote WHERE existencia < -0.0005"));
    }
}
