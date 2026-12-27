package com.cremerias.puntoventa.model;

/** Cuándo se vende. «Edición especial» ya no se ofrece (cualquiera se puede deshabilitar); queda en los que ya la tenían. */
public enum Disponibilidad {

    REGULAR("Todo el año"),
    EDICION_ESPECIAL("Edición especial"),
    TEMPORADA("De temporada");

    private final String nombre;

    Disponibilidad(String nombre) {
        this.nombre = nombre;
    }

    public String nombre() {
        return nombre;
    }

    @Override
    public String toString() {
        return nombre;
    }
}
