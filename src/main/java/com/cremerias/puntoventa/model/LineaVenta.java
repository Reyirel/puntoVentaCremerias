package com.cremerias.puntoventa.model;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyLongProperty;
import javafx.beans.property.ReadOnlyLongWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;

import java.math.BigDecimal;

/**
 * Un renglón del carrito de venta. El importe lo calcula el carrito con precios por lote y, si la
 * cantidad llega a una escala, con el precio de mayoreo.
 */
public class LineaVenta {

    private final Producto producto;
    private final ObjectProperty<BigDecimal> cantidad = new SimpleObjectProperty<>();
    private final ReadOnlyLongWrapper importe = new ReadOnlyLongWrapper();
    private final ReadOnlyLongWrapper importeLista = new ReadOnlyLongWrapper();
    private final ReadOnlyObjectWrapper<Escala.Nivel> nivel = new ReadOnlyObjectWrapper<>(Escala.Nivel.MENUDEO);
    /** Cómo se aplicó el precio de caja automático (p. ej. «12 pzas a precio de Caja 12»), o null. */
    private final ReadOnlyObjectWrapper<String> precioCaja = new ReadOnlyObjectWrapper<>();

    /** «1.000 kg a $100.00 y 1.000 kg a $110.00» cuando sale de entradas con precios distintos, o null. */
    private final ReadOnlyObjectWrapper<String> variosPrecios = new ReadOnlyObjectWrapper<>();

    public LineaVenta(Producto producto, BigDecimal cantidad) {
        this.producto = producto;
        this.cantidad.set(producto.unidad().normalizar(cantidad));
        this.importe.set(producto.importe(this.cantidad.get()));
        this.importeLista.set(importe.get());
    }

    public Producto producto() {
        return producto;
    }

    public BigDecimal getCantidad() {
        return cantidad.get();
    }

    public void setCantidad(BigDecimal nueva) {
        cantidad.set(producto.unidad().normalizar(nueva));
    }

    public ObjectProperty<BigDecimal> cantidadProperty() {
        return cantidad;
    }

    public long getImporte() {
        return importe.get();
    }

    public ReadOnlyLongProperty importeProperty() {
        return importe.getReadOnlyProperty();
    }

    /** Importe a precio de menudeo (lote), antes de la escala de mayoreo. */
    public long getImporteLista() {
        return importeLista.get();
    }

    public Escala.Nivel getNivel() {
        return nivel.get();
    }

    public ReadOnlyObjectProperty<Escala.Nivel> nivelProperty() {
        return nivel.getReadOnlyProperty();
    }

    /** Precio por unidad que se cobra (con mayoreo si aplica), redondeado al centavo. */
    public long precioAplicado() {
        BigDecimal c = cantidad.get();
        return c.signum() == 0 ? 0 : BigDecimal.valueOf(importe.get())
                .divide(c, 0, java.math.RoundingMode.HALF_UP).longValue();
    }

    /** Detalle del precio de caja automático, o null si se cobra a precio de pieza. */
    public String getPrecioCaja() {
        return precioCaja.get();
    }

    public ReadOnlyObjectProperty<String> precioCajaProperty() {
        return precioCaja.getReadOnlyProperty();
    }

    /** Cuánto va a cada precio si lo pedido junta entradas con precios distintos; null si todo va al mismo. */
    public String getVariosPrecios() {
        return variosPrecios.get();
    }

    public ReadOnlyObjectProperty<String> variosPreciosProperty() {
        return variosPrecios.getReadOnlyProperty();
    }

    void aplicar(Escalas.Aplicacion aplicacion) {
        aplicar(aplicacion, null);
    }

    void aplicar(Escalas.Aplicacion aplicacion, String detalleCaja) {
        aplicar(aplicacion, detalleCaja, null);
    }

    void aplicar(Escalas.Aplicacion aplicacion, String detalleCaja, String detallePrecios) {
        importeLista.set(aplicacion.importeLista());
        nivel.set(aplicacion.nivel());
        precioCaja.set(aplicacion.nivel() == Escala.Nivel.MENUDEO ? detalleCaja : null);
        // Con mayoreo, promoción o precio de caja ya no se cobra el precio de cada entrada.
        variosPrecios.set(aplicacion.nivel() == Escala.Nivel.MENUDEO && precioCaja.get() == null
                && aplicacion.importe() == aplicacion.importeLista() ? detallePrecios : null);
        importe.set(aplicacion.importe());
    }
}
