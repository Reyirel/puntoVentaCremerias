package com.cremerias.puntoventa.model;

import javafx.beans.property.ReadOnlyLongProperty;
import javafx.beans.property.ReadOnlyLongWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.math.BigDecimal;
import java.util.List;

/** La venta en curso: renglones, total y número de artículos. */
public class Carrito {

    private final ObservableList<LineaVenta> lineas = FXCollections.observableArrayList(
            linea -> new javafx.beans.Observable[]{linea.cantidadProperty()});
    private final ReadOnlyLongWrapper total = new ReadOnlyLongWrapper(0);
    private final ReadOnlyObjectWrapper<BigDecimal> articulos = new ReadOnlyObjectWrapper<>(BigDecimal.ZERO);

    public Carrito() {
        lineas.addListener((javafx.collections.ListChangeListener<LineaVenta>) c -> recalcular());
    }

    public ObservableList<LineaVenta> lineas() {
        return lineas;
    }

    public ReadOnlyLongProperty totalProperty() {
        return total.getReadOnlyProperty();
    }

    public long total() {
        return total.get();
    }

    /** Piezas + 1 por cada renglón a granel. */
    public ReadOnlyObjectProperty<BigDecimal> articulosProperty() {
        return articulos.getReadOnlyProperty();
    }

    public boolean vacio() {
        return lineas.isEmpty();
    }

    /**
     * Agrega un producto. Si ya estaba y se vende por pieza se suma la cantidad al mismo renglón;
     * los productos a granel siempre van en renglón nuevo (cada pesada es distinta).
     */
    public LineaVenta agregar(Producto producto, BigDecimal cantidad) {
        if (!producto.unidad().esGranel()) {
            for (LineaVenta linea : lineas) {
                if (linea.producto().id().equals(producto.id())) {
                    linea.setCantidad(linea.getCantidad().add(cantidad));
                    return linea;
                }
            }
        }
        LineaVenta nueva = new LineaVenta(producto, cantidad);
        lineas.add(nueva);
        return nueva;
    }

    public void cambiarCantidad(LineaVenta linea, BigDecimal cantidad) {
        if (cantidad.signum() <= 0) {
            lineas.remove(linea);
        } else {
            linea.setCantidad(cantidad);
        }
    }

    public void quitar(LineaVenta linea) {
        lineas.remove(linea);
    }

    public void vaciar() {
        lineas.clear();
    }

    public void reemplazar(List<LineaVenta> nuevas) {
        lineas.setAll(nuevas);
    }

    /** Cuánto se cobra a cada precio, o null si todo va al mismo. */
    private static String porPrecio(Producto p, Tarifa.Cotizacion cot) {
        java.util.Map<Long, BigDecimal> partes = new java.util.LinkedHashMap<>();
        for (Tarifa.Parte parte : cot.partes()) {
            partes.merge(p.precioDe(parte.loteId()), parte.cantidadBase(), BigDecimal::add);
        }
        if (partes.size() < 2) {
            return null;
        }
        java.util.List<String> textos = new java.util.ArrayList<>();
        for (var e : partes.entrySet()) {
            BigDecimal cuantos = e.getValue().divide(p.factor(), 3, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
            if (!p.unidad().esGranel() && cuantos.scale() > 0) {
                return null; // una caja que se completa entre dos entradas no se parte en pedazos para explicarla
            }
            textos.add(p.cuantos(cuantos) + " a " + com.cremerias.puntoventa.util.Dinero.formatear(e.getKey()));
        }
        return String.join(textos.size() == 2 ? " y " : ", ", textos);
    }

    /**
     * Recalcula importes: los renglones consumen los lotes en orden, como se guardará la venta, y
     * el nivel de mayoreo se decide con la cantidad total de cada producto en la venta (en unidades
     * base: una caja de 12 cuenta 12 piezas) o con lo que suma a precio normal. Es el mismo cálculo que hace {@code VentaService}.
     */
    private void recalcular() {
        long suma = 0;
        BigDecimal piezas = BigDecimal.ZERO;
        java.util.Map<String, BigDecimal> totalesBase = new java.util.HashMap<>();
        for (LineaVenta linea : lineas) {
            totalesBase.merge(linea.producto().productoId(), linea.producto().base(linea.getCantidad()), BigDecimal::add);
        }
        java.time.LocalDate hoy = java.time.LocalDate.now();
        java.util.Map<String, BigDecimal> consumido = new java.util.HashMap<>();
        List<Tarifa.Cotizacion> cotizaciones = new java.util.ArrayList<>();
        List<Escalas.Cobro> cobros = new java.util.ArrayList<>();
        java.util.Map<String, Long> totalesLista = new java.util.HashMap<>();
        for (LineaVenta linea : lineas) {
            Tarifa.Cotizacion cot = linea.producto().cotizar(consumido, linea.getCantidad());
            cotizaciones.add(cot);
            totalesLista.merge(linea.producto().productoId(), cot.totalCentavos(), Long::sum);
        }
        for (int i = 0; i < lineas.size(); i++) {
            LineaVenta linea = lineas.get(i);
            Producto p = linea.producto();
            Tarifa.Cotizacion cot = cotizaciones.get(i);
            long lista = cot.totalCentavos();
            // Piezas sueltas que juntan una caja se cobran a precio de caja (si conviene).
            PrecioCaja.Resultado caja = PrecioCaja.aplicar(p, cot.partes(), lista);
            List<Escala> alcanzadas = Escalas.alcanzadas(p.escalas(), hoy, totalesBase.get(p.productoId()),
                    totalesLista.get(p.productoId()));
            Escalas.Aplicacion aplicacion = Escalas.conCajas(lista, caja, linea.getCantidad(), alcanzadas,
                    Escalas.promocion(p.escalas(), hoy));
            cobros.add(new Escalas.Cobro(p.productoId(), PrecioCaja.paraJuntar(p, cot.partes(), aplicacion.importe()),
                    aplicacion, caja.detalle()));
        }
        cobros = Escalas.juntando(cobros);
        for (int i = 0; i < cobros.size(); i++) {
            LineaVenta linea = lineas.get(i);
            Producto p = linea.producto();
            linea.aplicar(cobros.get(i).aplicacion(), cobros.get(i).detalle(), porPrecio(p, cotizaciones.get(i)));
            suma += linea.getImporte();
            piezas = piezas.add(p.unidad().esGranel() ? BigDecimal.ONE : linea.getCantidad());
        }
        total.set(suma);
        articulos.set(piezas);
    }
}
