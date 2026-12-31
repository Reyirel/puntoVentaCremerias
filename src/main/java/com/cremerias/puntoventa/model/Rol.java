package com.cremerias.puntoventa.model;

public enum Rol {

    ADMINISTRADOR("Administrador", "mdi2s-shield-crown-outline"),
    SUPERVISOR("Supervisor", "mdi2a-account-tie-outline"),
    CAJERO("Cajero", "mdi2c-cash-register");

    private final String nombre;
    private final String icono;

    Rol(String nombre, String icono) {
        this.nombre = nombre;
        this.icono = icono;
    }

    public String nombre() {
        return nombre;
    }

    /** Literal de icono de Ikonli (Material Design 2). */
    public String icono() {
        return icono;
    }
}
