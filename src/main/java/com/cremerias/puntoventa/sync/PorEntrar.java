package com.cremerias.puntoventa.sync;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Lo que bajó de la nube y no ha podido entrar a esta computadora (por ejemplo, le falta otro dato). Se reintenta solo en
 * cada bajada; si lleva más de un día ya no es un retraso normal y alguien lo tiene que saber.
 */
public final class PorEntrar {

    static final Duration NORMAL = Duration.ofDays(1);

    /** @param desde el más antiguo de esos */
    public record Atorado(String tabla, int cuantos, Instant desde) {
    }

    private PorEntrar() {
    }

    /** Un surtido recibido en dos computadoras no sale aquí: tiene su propio aviso, que dice qué hacer. */
    public static List<Atorado> deMasDeUnDia(Database database, Instant ahora) {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT b.tabla, COUNT(*), MIN(b.desde) FROM bajada_en_espera b
                    WHERE b.desde < ?
                      AND NOT (b.tabla = 'recepciones_surtido' AND EXISTS (
                               SELECT 1 FROM recepciones_surtido r
                               WHERE r.surtido_id = json_extract(b.fila, '$.surtido_id') AND r.id <> b.registro_id))
                      AND NOT (b.tabla = 'recepcion_surtido_detalle' AND EXISTS (
                               SELECT 1 FROM bajada_en_espera p WHERE p.tabla = 'recepciones_surtido'
                                 AND p.registro_id = json_extract(b.fila, '$.recepcion_id')))
                    GROUP BY b.tabla ORDER BY MIN(b.desde)""")) {
                ps.setString(1, Tiempo.formatear(ahora.minus(NORMAL)));
                try (ResultSet rs = ps.executeQuery()) {
                    List<Atorado> lista = new ArrayList<>();
                    while (rs.next()) {
                        lista.add(new Atorado(rs.getString(1), rs.getInt(2), Tiempo.leer(rs.getString(3))));
                    }
                    return lista;
                }
            }
        });
    }
}
