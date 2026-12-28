package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Carrito;
import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.util.Ids;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Con caja de 10 y caja de 12, lo que dice la pantalla es lo que se guarda, y es lo más barato. */
class DosCajasVentaTest extends EscenarioBase {

    @Test
    void veinteSueltasSeCobranComoDosCajasDeDiezEnPantallaYAlGuardar() {
        String nombre = "Refresco de cola 600 ml";
        ProductoCatalogo p = catalogoAdmin(nombre);
        List<Presentacion> presentaciones = new java.util.ArrayList<>(p.presentaciones().stream().filter(Presentacion::principal).toList());
        presentaciones.add(new Presentacion(null, null, "Caja 10", false, BigDecimal.TEN, "9910", false, true));
        presentaciones.add(new Presentacion(null, null, "Caja 12", false, new BigDecimal("12"), "9912", false, true));
        admin.productos().guardar(new ProductoAdminService.Datos(p.id(), nombre, null, null, null, null, Unidad.PZA, false,
                Disponibilidad.REGULAR, null, presentaciones, List.of(), new BigDecimal("50"), null, null), p.id(), administrador);
        ProductoCatalogo ya = catalogoAdmin(nombre);
        Map<String, Long> precio = Map.of("Caja 10", 10000L, "Caja 12", 11500L);
        admin.surtidos().registrar(matriz, SurtidoService.FormaPago.EFECTIVO, List.of(new SurtidoService.Linea(ya,
                new BigDecimal("30"), ya.presentaciones().stream().filter(Presentacion::activo)
                .collect(Collectors.toMap(Presentacion::id, x -> precio.getOrDefault(x.nombre(), 1200L))))), null, administrador, null);
        for (var envio : admin.recepciones().pendientes(matriz.id(), administrador)) {
            admin.recepciones().recibir(Ids.nuevo(), envio.surtidoId(), envio.lineas().stream()
                    .map(l -> new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), l.enviada())).toList(), null, administrador);
        }
        // Se acaba lo que había antes, a su precio, para que las 20 salgan de lo nuevo.
        var turno = caja.abrir(cajero, 0);
        Producto viejo = articulo(nombre);
        vender(turno, viejo, existencia(p.id(), matriz.id()).subtract(new BigDecimal("30")).toPlainString());

        Producto pieza = articulo(nombre);
        Carrito carrito = new Carrito();
        carrito.agregar(pieza, new BigDecimal("20"));
        assertEquals(20000, carrito.total());
        Ticket t = ventas.registrar(List.of(new VentaService.Renglon(pieza, new BigDecimal("20"))),
                List.of(new Pago(MetodoPago.TARJETA, 20000, "1234")), cajero, turno);
        assertEquals(20000, t.totalCentavos());
        mismo("10", existencia(p.id(), matriz.id()));
    }
}
