package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.ResumenTurno;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Dinero;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Genera el texto de los tickets (40 columnas, apto para impresora térmica de 80 mm). */
public final class TicketTexto {

    public static final int ANCHO = 40;
    /** Las que caben en un renglón con letra grande: ocupan lo mismo que las {@link #ANCHO} normales. */
    public static final int ANCHO_GRANDE = 30;
    static final String SEPARADOR = "-".repeat(ANCHO);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String NEGOCIO = "CREMERÍA";

    /** Qué tanto resalta una línea, en papel y en pantalla: normal, en negritas o en negritas y más grande. */
    public enum Enfasis { NORMAL, DESTACADO, GRANDE }

    /** Una línea del ticket ya formateada, con su énfasis para la impresión. */
    public record Linea(String texto, Enfasis enfasis) {
    }

    private TicketTexto() {
    }

    public static String venta(Ticket t) {
        return construirVenta(t, false).texto();
    }

    public static List<Linea> lineasVenta(Ticket t) {
        return construirVenta(t, false).lineas();
    }

    /** Otra copia de un ticket que ya se entregó: lo dice, para que no pase por una segunda compra. */
    public static List<Linea> lineasCopia(Ticket t) {
        return construirVenta(t, true).lineas();
    }

    private static Renglones construirVenta(Ticket t, boolean copia) {
        Renglones out = new Renglones();
        out.centrar(NEGOCIO, Enfasis.GRANDE);
        out.centrar(t.sucursal(), Enfasis.DESTACADO);
        out.separador();
        out.agregar("Folio:  " + t.folio());
        out.agregar("Fecha:  " + fecha(t.fecha()));
        out.dato("Cajero: ", t.cajero());
        if (t.cancelada()) {
            out.separador();
            out.centrar("*** VENTA CANCELADA ***", Enfasis.DESTACADO);
        }
        if (copia) {
            out.separador();
            out.centrar("REIMPRESIÓN", Enfasis.DESTACADO);
        }
        out.separador();
        for (Ticket.Renglon r : t.renglones()) {
            for (String linea : ajustar(r.descripcion(), ANCHO)) {
                out.agregar(linea, Enfasis.DESTACADO);
            }
            out.ambos("  " + detalle(r), Dinero.formatear(r.importeCentavos()));
        }
        out.separador();
        out.ambos("TOTAL", Dinero.formatear(t.totalCentavos()), Enfasis.GRANDE);
        for (Ticket.PagoTicket p : t.pagos()) {
            out.ambos(p.metodo().nombre(), Dinero.formatear(p.recibidoCentavos()));
            if (p.referencia() != null && !p.referencia().isBlank()) {
                out.dato("  Ref: ", p.referencia());
            }
        }
        if (t.cambioCentavos() > 0) {
            out.ambos("Cambio", Dinero.formatear(t.cambioCentavos()));
        }
        out.separador();
        out.agregar("Artículos: " + t.articulos().stripTrailingZeros().toPlainString());
        out.agregar("");
        out.centrar("¡Gracias por su compra!", Enfasis.DESTACADO);
        return out;
    }

    /**
     * «2 x $10.00». Si salió a más de un precio, multiplicar no da lo cobrado: se dice «en promedio». Con mayoreo o
     * promoción es un solo precio redondeado, y además no cabría en el renglón.
     */
    private static String detalle(Ticket.Renglon r) {
        String cantidad = r.unidad().formatear(r.cantidad());
        long multiplicado = r.cantidad().multiply(java.math.BigDecimal.valueOf(r.precioCentavos()))
                .setScale(0, java.math.RoundingMode.HALF_UP).longValue();
        boolean cuadra = Math.abs(multiplicado - r.importeCentavos()) <= 1;
        if (!cuadra && r.precioCaja()) {
            return cantidad + " a precio de caja";
        }
        return cantidad + (cuadra ? " x " : " a ") + Dinero.formatear(r.precioCentavos())
                + (r.unidad() == Unidad.KG ? "/kg" : "") + (cuadra || r.nivel() != null ? "" : " en promedio")
                + (r.nivel() == null ? "" : " " + r.nivel().nombre().toLowerCase())
                + (r.precioCaja() ? " precio de caja" : "");
    }

    /** El de un corte ya guardado: lo esperado y la diferencia son los de ese momento, aunque después llegaran más ventas. */
    public static List<Linea> lineasCorte(com.cremerias.puntoventa.model.CorteRealizado corte, ResumenTurno r, String sucursal,
                                          boolean ciego) {
        return construirCorte(r, corte.efectivoContado(), sucursal, corte.cerradoEn(), corte.notas(), corte.cerradoPor(), ciego,
                r.efectivoEsperado() - corte.efectivoEsperado()).lineas();
    }

    /** @param ciego el de una sucursal: lo contado, sin decir cuánto se vendió ni si falta o sobra */
    public static List<Linea> lineasCorte(ResumenTurno r, long contado, String sucursal, Instant cierre, String notas,
                                          String realizadoPor, boolean ciego) {
        return construirCorte(r, contado, sucursal, cierre, notas, realizadoPor, ciego, 0).lineas();
    }

    private static void importesDelCorte(Renglones out, ResumenTurno r, long contado, long despues) {
        if (r.turno().fondoInicialCentavos() > 0) {
            out.ambos("Fondo inicial", Dinero.formatear(r.turno().fondoInicialCentavos()));
        }
        out.ambos("Ventas en efectivo", Dinero.formatear(r.ventasEfectivo()));
        out.ambos("+ Entradas", Dinero.formatear(r.entradas()));
        out.ambos("- Retiros", Dinero.formatear(r.retiros()));
        if (r.reembolsosEfectivo() > 0) {
            out.ambos("- Devoluciones en efectivo", Dinero.formatear(r.reembolsosEfectivo()));
        }
        if (despues != 0) {
            out.ambos("Llegó después del corte", Dinero.formatear(-despues));
        }
        out.ambos("= Efectivo esperado", Dinero.formatear(r.efectivoEsperado() - despues), Enfasis.DESTACADO);
        out.ambos("Efectivo contado", Dinero.formatear(contado));
        long diferencia = contado - (r.efectivoEsperado() - despues);
        out.ambos(diferencia < 0 ? "FALTANTE" : diferencia > 0 ? "SOBRANTE" : "Diferencia",
                Dinero.formatear(diferencia), Enfasis.DESTACADO);
        out.separador();
        out.ambos("Ventas con tarjeta", Dinero.formatear(r.ventasTarjeta()));
        out.ambos("Ventas por transferencia", Dinero.formatear(r.ventasTransferencia()));
        out.ambos("TOTAL VENDIDO", Dinero.formatear(r.totalVentas()), Enfasis.DESTACADO);
        out.ambos("Número de ventas", String.valueOf(r.numeroVentas()));
        out.ambos("Canceladas (" + r.numeroCanceladas() + ")", Dinero.formatear(r.totalCancelado()));
        if (r.numeroDevoluciones() > 0) {
            out.ambos("Devoluciones (" + r.numeroDevoluciones() + ")", Dinero.formatear(r.totalDevuelto()));
            out.ambos("VENTA NETA", Dinero.formatear(r.ventaNeta()), Enfasis.DESTACADO);
        }
    }

    private static Renglones construirCorte(ResumenTurno r, long contado, String sucursal, Instant cierre,
                                            String notas, String realizadoPor, boolean ciego, long despues) {
        Renglones out = new Renglones();
        out.centrar(NEGOCIO, Enfasis.GRANDE);
        out.centrar(sucursal, Enfasis.DESTACADO);
        out.centrar("CORTE DE CAJA", Enfasis.DESTACADO);
        out.separador();
        out.dato("Caja:     ", r.turno().dispositivoNombre());
        out.dato("Cajero:   ", r.turno().usuarioNombre());
        if (realizadoPor != null && !realizadoPor.isBlank() && !realizadoPor.equals(r.turno().usuarioNombre())) {
            out.dato("Corte:    ", realizadoPor);
        }
        out.agregar("Apertura: " + fecha(r.turno().abiertoEn()));
        out.agregar("Cierre:   " + fecha(cierre));
        out.separador();
        if (ciego) {
            out.ambos("EFECTIVO CONTADO", Dinero.formatear(contado), Enfasis.DESTACADO);
            out.ambos("Número de ventas", String.valueOf(r.numeroVentas()));
            out.ambos("Canceladas", String.valueOf(r.numeroCanceladas()));
            out.ambos("Devoluciones", String.valueOf(r.numeroDevoluciones()));
        } else {
            importesDelCorte(out, r, contado, despues);
        }
        if (notas != null && !notas.isBlank()) {
            out.separador();
            out.agregar("Notas:");
            for (String linea : ajustar(notas, ANCHO)) {
                out.agregar(linea);
            }
        }
        out.agregar("");
        out.agregar("");
        out.centrar("______________________");
        out.centrar("Firma del cajero");
        return out;
    }

    public static String surtido(com.cremerias.puntoventa.service.admin.SurtidoService.Detalle d) {
        return construirSurtido(d).texto();
    }

    public static List<Linea> lineasSurtido(com.cremerias.puntoventa.service.admin.SurtidoService.Detalle d) {
        return construirSurtido(d).lineas();
    }

    private static Renglones construirSurtido(com.cremerias.puntoventa.service.admin.SurtidoService.Detalle d) {
        var r = d.resumen();
        Renglones out = new Renglones();
        out.centrar(NEGOCIO, Enfasis.GRANDE);
        out.centrar("ALMACÉN CENTRAL", Enfasis.DESTACADO);
        out.centrar("SURTIDO A SUCURSAL", Enfasis.DESTACADO);
        out.separador();
        out.agregar("Folio:    " + r.folio());
        out.agregar("Fecha:    " + fecha(r.fecha()));
        out.dato("Destino:  ", r.sucursal());
        out.agregar("Pago:     " + r.formaPago().nombre());
        out.dato("Surtió:   ", r.usuario());
        if (d.encargados().preparo() != null) {
            out.dato("Preparó:  ", d.encargados().preparo());
        }
        if (d.encargados().llevo() != null) {
            out.dato("Lo lleva: ", d.encargados().llevo());
        }
        if (r.pedidos() != null) {
            out.dato("Pedido:   ", r.pedidos());
        }
        out.separador();
        for (var l : d.lineas()) {
            for (String linea : ajustar(l.producto(), ANCHO)) {
                out.agregar(linea, Enfasis.DESTACADO);
            }
            out.ambos("  " + com.cremerias.puntoventa.util.Cantidades.formatear(l.unidad(), l.cantidad()),
                    Dinero.formatear(l.internoCentavos()));
            for (var precio : l.precios().entrySet()) {
                out.agregar("    Precio " + precio.getKey() + ": " + Dinero.formatear(precio.getValue()));
            }
        }
        out.separador();
        // Esta hoja llega a la tienda con la mercancía: dice lo que se le cobra, nunca lo que costó comprarla.
        out.ambos("TOTAL ENVIADO", Dinero.formatear(r.internoCentavos()), Enfasis.DESTACADO);
        out.ambos("Valor a precio de venta", Dinero.formatear(r.ventaCentavos()));
        if (r.formaPago() == com.cremerias.puntoventa.service.admin.SurtidoService.FormaPago.CREDITO) {
            out.ambos("Se cobra al recibirlo", Dinero.formatear(r.internoCentavos()), Enfasis.DESTACADO);
            out.ambos("Saldo de hoy", Dinero.saldo(d.saldoCredito()));
        } else {
            out.ambos("Se paga al recibirlo", Dinero.formatear(r.internoCentavos()), Enfasis.DESTACADO);
        }
        if (d.notas() != null) {
            out.separador();
            for (String linea : ajustar("Notas: " + d.notas(), ANCHO)) {
                out.agregar(linea);
            }
        }
        out.agregar("");
        out.agregar("");
        out.centrar("____________      ____________");
        out.centrar("  Entregó            Recibió  ");
        return out;
    }

    public static List<Linea> lineasAbono(com.cremerias.puntoventa.service.admin.CreditoService.Abono a) {
        return construirAbono(a).lineas();
    }

    private static Renglones construirAbono(com.cremerias.puntoventa.service.admin.CreditoService.Abono a) {
        Renglones out = new Renglones();
        out.centrar(NEGOCIO, Enfasis.GRANDE);
        out.centrar("ALMACÉN CENTRAL", Enfasis.DESTACADO);
        out.centrar("ABONO A CRÉDITO", Enfasis.DESTACADO);
        out.separador();
        out.agregar("Folio:    " + a.folio());
        out.agregar("Fecha:    " + fecha(a.fecha()));
        out.dato("Sucursal: ", a.sucursal().nombre());
        out.dato("Recibió:  ", a.usuario());
        out.separador();
        out.ambos("Saldo anterior", Dinero.saldo(a.saldoAnterior()));
        out.ambos("ABONO", Dinero.formatear(a.montoCentavos()), Enfasis.GRANDE);
        out.ambos("Saldo nuevo", Dinero.saldo(a.saldoNuevo()), Enfasis.DESTACADO);
        if (a.nota() != null && !a.nota().isBlank()) {
            out.separador();
            for (String linea : ajustar("Nota: " + a.nota(), ANCHO)) {
                out.agregar(linea);
            }
        }
        out.agregar("");
        out.agregar("");
        out.centrar("______________________");
        out.centrar("Firma");
        return out;
    }

    /** Lo que se queda la tienda cuando manda dinero de su caja al almacén. */
    public static List<Linea> lineasPagoAlmacen(String folio, Instant fecha, String sucursal, String entrega,
                                                String autoriza, long montoCentavos) {
        Renglones out = new Renglones();
        out.centrar(NEGOCIO, Enfasis.GRANDE);
        out.centrar("PAGO AL ALMACÉN", Enfasis.DESTACADO);
        out.separador();
        out.agregar("Folio:    " + folio);
        out.agregar("Fecha:    " + fecha(fecha));
        for (String dato : new String[]{"Sucursal: " + sucursal, "Entrega:  " + entrega,
                autoriza == null ? "" : "Autorizó: " + autoriza}) {
            if (!dato.isEmpty()) {
                ajustar(dato, ANCHO).forEach(out::agregar);
            }
        }
        out.separador();
        out.ambos("ENTREGADO", Dinero.formatear(montoCentavos), Enfasis.GRANDE);
        out.separador();
        ajustar("La deuda baja cuando la sede confirme que lo recibió.", ANCHO).forEach(out::agregar);
        out.agregar("");
        out.agregar("");
        out.centrar("______________________");
        out.centrar("Quien entrega");
        out.agregar("");
        out.agregar("");
        out.centrar("______________________");
        out.centrar("Quien recibe");
        return out.lineas();
    }

    /** Comprobante de una devolución de cliente (lo firma quien recibe el reembolso). */
    public static List<Linea> lineasDevolucion(com.cremerias.puntoventa.service.DevolucionService.Resultado d,
                                               String sucursal) {
        Renglones out = new Renglones();
        out.centrar(NEGOCIO, Enfasis.GRANDE);
        if (sucursal != null) {
            out.centrar(sucursal, Enfasis.DESTACADO);
        }
        out.centrar(d.tipo() == com.cremerias.puntoventa.service.DevolucionService.Tipo.CAMBIO
                ? "CAMBIO DE MERCANCÍA" : "DEVOLUCIÓN", Enfasis.DESTACADO);
        out.separador();
        out.agregar("Folio:    " + d.folio());
        out.agregar("Ticket:   " + d.ventaFolio());
        out.agregar("Fecha:    " + fecha(d.fecha()));
        out.dato("Atendió:  ", d.usuario());
        if (d.autorizo() != null && !d.autorizo().equals(d.usuario())) {
            out.dato("Autorizó: ", d.autorizo());
        }
        out.separador();
        for (com.cremerias.puntoventa.service.DevolucionService.Resultado.Renglon r : d.renglones()) {
            for (String linea : ajustar(r.descripcion(), ANCHO)) {
                out.agregar(linea, Enfasis.DESTACADO);
            }
            out.ambos("  " + r.unidad().formatear(r.cantidad()) + " · " + r.estado().corto().toLowerCase(),
                    Dinero.formatear(r.importeCentavos()));
        }
        out.separador();
        out.ambos("REEMBOLSO", Dinero.formatear(d.reembolsoCentavos()), Enfasis.GRANDE);
        out.agregar("Forma: " + d.metodo().nombre());
        for (String linea : ajustar("Motivo: " + d.motivo(), ANCHO)) {
            out.agregar(linea);
        }
        out.agregar("");
        out.agregar("");
        out.centrar("______________________");
        out.centrar("Firma del cliente");
        return out.lineas();
    }

    private static String fecha(Instant instante) {
        return FECHA.format(instante.atZone(ZoneId.systemDefault()));
    }

    static List<String> ajustar(String texto, int ancho) {
        List<String> lineas = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        for (String palabra : texto.split("\\s+")) {
            if (!actual.isEmpty() && actual.length() + 1 + palabra.length() > ancho) {
                lineas.add(actual.toString());
                actual.setLength(0);
            }
            if (!actual.isEmpty()) {
                actual.append(' ');
            }
            actual.append(palabra);
        }
        if (!actual.isEmpty()) {
            lineas.add(actual.toString());
        }
        return lineas;
    }

    /** Acumula las líneas de un ticket: sirve tanto para mostrarlo en pantalla (texto plano,
     *  uniendo las líneas) como para imprimirlo resaltando lo importante en vez de parejo. */
    private static final class Renglones {
        private final List<Linea> lineas = new ArrayList<>();

        void agregar(String texto) {
            agregar(texto, Enfasis.NORMAL);
        }

        void agregar(String texto, Enfasis enfasis) {
            lineas.add(new Linea(texto, enfasis));
        }

        /** Un nombre largo sigue en el renglón de abajo, alineado: un solo renglón de más encogía todo el ticket. */
        void dato(String etiqueta, String valor) {
            int libre = ANCHO - etiqueta.length();
            String antes = etiqueta;
            for (String linea : ajustar(valor == null ? "" : valor, libre)) {
                for (int i = 0; i < linea.length(); i += libre) {
                    agregar(antes + linea.substring(i, Math.min(linea.length(), i + libre)));
                    antes = " ".repeat(etiqueta.length());
                }
            }
            if (antes.equals(etiqueta)) {
                agregar(etiqueta.stripTrailing());
            }
        }

        void separador() {
            agregar(SEPARADOR);
        }

        void centrar(String texto) {
            centrar(texto, Enfasis.NORMAL);
        }

        void centrar(String texto, Enfasis enfasis) {
            int espacios = Math.max(0, (ancho(enfasis) - texto.length()) / 2);
            agregar(" ".repeat(espacios) + texto, enfasis);
        }

        void ambos(String izquierda, String derecha) {
            ambos(izquierda, derecha, Enfasis.NORMAL);
        }

        void ambos(String izquierda, String derecha, Enfasis enfasis) {
            int ancho = ancho(enfasis);
            int espacios = ancho - izquierda.length() - derecha.length();
            if (espacios < 1) {
                agregar(izquierda, enfasis);
                agregar(" ".repeat(Math.max(0, ancho - derecha.length())) + derecha, enfasis);
            } else {
                agregar(izquierda + " ".repeat(espacios) + derecha, enfasis);
            }
        }

        private static int ancho(Enfasis enfasis) {
            return enfasis == Enfasis.GRANDE ? ANCHO_GRANDE : ANCHO;
        }

        List<Linea> lineas() {
            return lineas;
        }

        String texto() {
            return lineas.stream().map(Linea::texto).collect(Collectors.joining("\n")) + "\n";
        }
    }
}
