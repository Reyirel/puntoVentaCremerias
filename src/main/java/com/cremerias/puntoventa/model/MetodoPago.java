package com.cremerias.puntoventa.model;

public enum MetodoPago {

    EFECTIVO("Efectivo"),
    TARJETA("Tarjeta"),
    TRANSFERENCIA("Transferencia");

    private final String nombre;

    MetodoPago(String nombre) {
        this.nombre = nombre;
    }

    public String nombre() {
        return nombre;
    }
}
