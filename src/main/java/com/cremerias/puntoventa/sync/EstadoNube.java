package com.cremerias.puntoventa.sync;

/** Cómo está la caja respecto a Supabase. */
public enum EstadoNube {
    /** No hay {@code supabase.properties}: la caja trabaja solo con su base local. */
    SOLO_LOCAL,
    /** Sin internet: todo se guarda en la caja y se sube al volver la conexión. */
    SIN_CONEXION,
    SINCRONIZANDO,
    AL_DIA,
    /** Hay internet, pero la nube ya no acepta la cuenta de esta caja: hay que conectarla de nuevo. */
    POR_CONECTAR,
    /** Supabase falló o rechazó algo (permisos, datos): ver el detalle. */
    ERROR
}
