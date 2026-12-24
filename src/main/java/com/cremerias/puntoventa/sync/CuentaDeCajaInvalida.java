package com.cremerias.puntoventa.sync;

/**
 * Supabase ya no acepta la cuenta con la que esta caja se sincroniza (se borró o cambió su
 * contraseña, por ejemplo al limpiar la base de la nube). La caja se vuelve a conectar sola la
 * próxima vez que alguien entra.
 */
public class CuentaDeCajaInvalida extends ErrorNube {

    public CuentaDeCajaInvalida(int estado, String mensaje) {
        super(estado, mensaje);
    }
}
