package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.SqlFunction;

/** Para armar en una prueba lo que el programa no permite (una venta de hace un mes, una tienda sin mercancía). */
public final class Candados {

    private Candados() {
    }

    public static <T> T sin(Database db, SqlFunction<T> cambio) {
        return db.enTransaccion(c -> {
            c.createStatement().execute("INSERT INTO config_local (clave, valor) VALUES ('candados.abiertos', '1')");
            T resultado = cambio.aplicar(c);
            c.createStatement().execute("DELETE FROM config_local WHERE clave = 'candados.abiertos'");
            return resultado;
        });
    }
}
