package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * La historia de un producto en un lugar (almacén o sucursal): todo lo que entró y salió, del más
 * reciente al más antiguo, con cuánto había antes y después. Las ventas de un mismo día van juntas
 * en un solo renglón para que la historia se pueda leer.
 */
public class HistoriaProductoService {

    /** Un renglón de la historia. {@code veces} es cuántos movimientos junta (las ventas de un día). */
    public record Evento(String tipo, Instant fecha, BigDecimal cantidad, int veces, String quien, String notas,
                         BigDecimal antes, BigDecimal despues) {

        public boolean entra() {
            return cantidad.signum() > 0;
        }
    }

    private final Database database;

    public HistoriaProductoService(Database database) {
        this.database = database;
    }

    /** Los últimos {@code limite} renglones, del más reciente al más antiguo. */
    public List<Evento> historia(String productoId, String lugarId, int limite) {
        List<Evento> todos = database.con(c -> {
            List<Evento> lista = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    WITH m AS (
                        SELECT mi.tipo, mi.fecha, mi.cantidad, mi.notas, mi.id,
                               u.nombre_completo AS quien,
                               CASE WHEN mi.tipo = 'VENTA' THEN 'V' || date(mi.fecha, 'localtime') ELSE mi.id END AS grupo
                        FROM movimientos_inventario mi
                        LEFT JOIN usuarios u ON u.id = mi.usuario_id
                        WHERE mi.producto_id = ? AND mi.sucursal_id = ?
                    )
                    SELECT MIN(tipo) AS tipo, MAX(fecha) AS fecha, SUM(cantidad) AS cantidad, COUNT(*) AS veces,
                           CASE WHEN COUNT(DISTINCT quien) = 1 THEN MAX(quien) END AS quien,
                           CASE WHEN COUNT(*) = 1 THEN MAX(notas) END AS notas
                    FROM m
                    GROUP BY grupo
                    ORDER BY MAX(fecha), MIN(id)""")) {
                ps.setString(1, productoId);
                ps.setString(2, lugarId);
                try (ResultSet rs = ps.executeQuery()) {
                    BigDecimal saldo = BigDecimal.ZERO;
                    while (rs.next()) {
                        BigDecimal cantidad = BigDecimal.valueOf(rs.getDouble("cantidad")).stripTrailingZeros();
                        BigDecimal despues = saldo.add(cantidad);
                        lista.add(new Evento(rs.getString("tipo"), Instant.parse(rs.getString("fecha")), cantidad,
                                rs.getInt("veces"), rs.getString("quien"), rs.getString("notas"), saldo, despues));
                        saldo = despues;
                    }
                }
            }
            return lista;
        });
        Collections.reverse(todos);
        return todos.size() > limite ? List.copyOf(todos.subList(0, limite)) : todos;
    }

    /** Cómo se dice cada movimiento, para quien no conoce el sistema. */
    public static String titulo(Evento e) {
        boolean varias = e.veces() > 1;
        return switch (e.tipo()) {
            case "COMPRA", "ENTRADA" -> "Llegó de una compra";
            case "VENTA" -> varias ? "Se vendió en " + e.veces() + " tickets" : "Se vendió";
            case "CANCELACION_VENTA" -> "Regresó por una venta cancelada";
            case "AJUSTE" -> e.entra() ? "Ajuste: había de más" : "Ajuste: faltaba";
            case "MERMA" -> "Se echó a perder (merma)";
            case "SURTIDO_SALIDA" -> "Salió en un surtido";
            case "SURTIDO_ENTRADA" -> "Llegó en un surtido";
            case "DIFERENCIA_SURTIDO" -> "Diferencia al recibir un surtido";
            case "CANCELACION_SURTIDO" -> "Regresó por un surtido cancelado";
            case "DEVOLUCION_CLIENTE" -> "Lo devolvió un cliente";
            case "DEVOLUCION_SUCURSAL_SALIDA" -> "Se devolvió al almacén";
            case "DEVOLUCION_SUCURSAL_ENTRADA" -> "Llegó devuelto de una sucursal";
            case "DEVOLUCION_PROVEEDOR" -> "Se devolvió al proveedor";
            case "TRANSFORMACION_SALIDA" -> "Se usó para preparar otro producto";
            case "TRANSFORMACION_ENTRADA" -> "Se preparó a partir de otro producto";
            default -> e.entra() ? "Entrada" : "Salida";
        };
    }
}
