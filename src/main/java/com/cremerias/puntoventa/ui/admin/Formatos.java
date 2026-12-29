package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Cantidades;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Textos y formatos que comparten las páginas del panel. */
final class Formatos {

    static final Locale ES = Locale.forLanguageTag("es-MX");
    static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    static final DateTimeFormatter FECHA_CORTA = DateTimeFormatter.ofPattern("d MMM yyyy", ES);
    static final DateTimeFormatter FECHA_HORA_CORTA = DateTimeFormatter.ofPattern("d MMM, HH:mm", ES);
    static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private Formatos() {
    }

    static String fechaHora(Instant instante) {
        return instante == null ? "—" : FECHA_HORA.format(instante.atZone(ZoneId.systemDefault()));
    }

    static String fechaCorta(Instant instante) {
        return instante == null ? "—" : FECHA_CORTA.format(instante.atZone(ZoneId.systemDefault()));
    }

    /** "25 nov 2026 – 25 dic 2026"; si es un solo día, su fecha una sola vez. */
    static String periodo(LocalDate desde, LocalDate hasta) {
        if (desde == null || hasta == null) {
            return "";
        }
        return desde.equals(hasta) ? FECHA_CORTA.format(desde) : FECHA_CORTA.format(desde) + " – " + FECHA_CORTA.format(hasta);
    }

    /** "Hoy, 14:05" / "12 oct, 09:30". */
    static String cuando(Instant instante) {
        if (instante == null) {
            return "—";
        }
        var local = instante.atZone(ZoneId.systemDefault());
        if (local.toLocalDate().equals(LocalDate.now())) {
            return "Hoy, " + DateTimeFormatter.ofPattern("HH:mm").format(local);
        }
        return FECHA_HORA_CORTA.format(local);
    }

    static String seVende(Unidad unidad) {
        return unidad == Unidad.KG ? "Por kilo" : "Por pieza";
    }

    static String porUnidad(Unidad unidad) {
        return unidad == Unidad.KG ? " / kg" : " / pza";
    }

    /**
     * Una presentación con lo que trae: «Caja (12 pzas)», «Medio kilo (500 g)», «A granel (por kilo)». Si su
     * nombre ya lo dice («Caja 12 pzas», «Bola 1 kg») no se repite.
     */
    static String presentacion(Presentacion p, Unidad unidad) {
        String nombre = p.nombre();
        if (p.granel()) {
            return p.nombreClaro();
        }
        String trae = Cantidades.formatear(unidad, p.factor());
        boolean unaPieza = unidad == Unidad.PZA && p.factor().compareTo(BigDecimal.ONE) == 0;
        String numero = trae.substring(0, trae.indexOf(' '));
        boolean yaLoDice = Pattern.compile("(^|[^\\d.,])" + Pattern.quote(numero) + "([^\\d.,]|$)").matcher(nombre).find();
        return unaPieza || yaLoDice ? nombre : nombre + " (" + trae + ")";
    }

    /** "Clave 401 · Inv. INV-Q01 · Quesos". */
    static String codigos(ProductoCatalogo p, boolean conCategoria) {
        return Stream.of(p.clave() == null || p.clave().isBlank() ? null : "Clave " + p.clave(),
                        p.codigoInventario() == null || p.codigoInventario().isBlank() ? null : "Inv. " + p.codigoInventario(),
                        conCategoria ? p.categoria() : null)
                .filter(v -> v != null && !v.isBlank())
                .collect(Collectors.joining(" · "));
    }

    /** Sucursal con su código para distinguir nombres repetidos: «Cremería Bernal (S24)». Si el nombre ya lo dice, no se repite. */
    static String sucursal(Sucursal s) {
        if (s == null) {
            return "—";
        }
        if (s.codigo() == null || s.codigo().isBlank()) {
            return s.nombre();
        }
        String nombre = com.cremerias.puntoventa.ui.componentes.Texto.normalizar(s.nombre()).replaceAll("[^a-z0-9ñ]", "");
        String codigo = com.cremerias.puntoventa.ui.componentes.Texto.normalizar(s.codigo()).replaceAll("[^a-z0-9ñ]", "");
        return codigo.length() > 2 && nombre.endsWith(codigo) ? s.nombre() : s.nombre() + " (" + s.codigo() + ")";
    }

    /** Movimiento de inventario en palabras. */
    static String movimiento(String tipo) {
        return switch (tipo) {
            case "ENTRADA" -> "Entrada";
            case "VENTA" -> "Venta";
            case "CANCELACION_VENTA" -> "Venta cancelada";
            case "AJUSTE" -> "Ajuste";
            case "MERMA" -> "Merma";
            case "SURTIDO_SALIDA" -> "Surtido a sucursal";
            case "SURTIDO_ENTRADA" -> "Llegó por surtido";
            case "COMPRA" -> "Compra a proveedor";
            case "DEVOLUCION_CLIENTE" -> "Devolución de cliente";
            case "DEVOLUCION_SUCURSAL_SALIDA" -> "Devuelto al almacén";
            case "DEVOLUCION_SUCURSAL_ENTRADA" -> "Regresó de sucursal";
            case "DEVOLUCION_PROVEEDOR" -> "Devuelto al proveedor";
            case "TRANSFORMACION_SALIDA" -> "Se convirtió en otro producto";
            case "TRANSFORMACION_ENTRADA" -> "Salió de otro producto";
            case "DIFERENCIA_SURTIDO" -> "No llegó del surtido";
            case "CANCELACION_SURTIDO" -> "Surtido cancelado";
            default -> tipo;
        };
    }

    /**
     * Origen de un lote en palabras. Los lotes de compras, transformaciones, devoluciones de
     * sucursal y aclaraciones entran como «ENTRADA»; su folio dice de qué documento vienen.
     */
    static String origenLote(String origen, String folio) {
        if ("ENTRADA".equals(origen) && folio != null) {
            String prefijo = folio.contains("-") ? folio.substring(0, folio.indexOf('-')) : folio;
            switch (prefijo) {
                case "CMP" -> {
                    return "Compra";
                }
                case "TRA" -> {
                    return "Producto convertido";
                }
                case "DVS" -> {
                    return "Devolución de sucursal";
                }
                case "ACL" -> {
                    return "Regresó por diferencia de surtido";
                }
                default -> {
                }
            }
        }
        return origenLote(origen);
    }

    /** Origen de un lote en palabras. */
    static String origenLote(String origen) {
        return switch (origen) {
            case "ENTRADA" -> "Entrada al almacén";
            case "SURTIDO" -> "Surtido";
            case "INICIAL" -> "Inventario inicial";
            default -> "Migración";
        };
    }

    /** Separa "1,250 g" en número y unidad para mostrarlos con distinto peso. */
    static String[] cantidadPartida(Unidad unidad, java.math.BigDecimal cantidad) {
        String texto = Cantidades.formatear(unidad, cantidad);
        int espacio = texto.lastIndexOf(' ');
        return espacio < 0 ? new String[]{texto, ""} : new String[]{texto.substring(0, espacio), texto.substring(espacio + 1)};
    }

    /** «26/12/2026 15:30», para saber de cuándo es lo impreso. */
    static String fechaHoy() {
        return java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
    }
}
