package com.cremerias.puntoventa.model;

import java.time.LocalDate;

/**
 * Salario y comida de un empleado en una semana (lunes de inicio) de una sucursal.
 *
 * @param pagado lo que se le pagó si esa semana ya está pagada; nulo si falta pagarla
 */
public record Nomina(String sucursalId, String usuarioId, String usuario, LocalDate semanaInicio,
                     long salarioCentavos, long comidaCentavos, Long pagado) {

    public long total() {
        return salarioCentavos + comidaCentavos;
    }

    public boolean pagada() {
        return pagado != null;
    }
}
