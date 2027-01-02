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
                    SELECT mi.tipo, mi.fecha, mi.cantidad, mi.notas, u.nombre_completo AS quien,
                           COALESCE(mi.referencia_id, mi.id) AS documento
                    FROM movimientos_inventario mi
                    LEFT JOIN usuarios u ON u.id = mi.usuario_id
                    WHERE mi.producto_id = ? AND mi.sucursal_id = ?
                    ORDER BY mi.fecha, mi.rowid""")) {
                ps.setString(1, productoId);
                ps.setString(2, lugarId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<Movimiento> seguidas = new ArrayList<>();
                    while (rs.next()) {
                        Movimiento m = new Movimiento(rs.getString("tipo"), Instant.parse(rs.getString("fecha")),
                                BigDecimal.valueOf(rs.getDouble("cantidad")), rs.getString("quien"), rs.getString("notas"),
                                rs.getString("documento"));
                        // La merma de cada venta va entre una y otra: no las separa. Una entrada sí.
                        if (!seguidas.isEmpty() && (!m.esVenta() && !m.tipo().equals("MERMA")
                                || !dia(m.fecha()).equals(dia(seguidas.getFirst().fecha())))) {
                            juntar(seguidas, lista);
                        }
                        if (m.esVenta() || !seguidas.isEmpty()) {
                            seguidas.add(m);
                        } else {
                            agregar(lista, List.of(m));
                        }
                    }
                    juntar(seguidas, lista);
                }
            }
            return lista;
        });
        Collections.reverse(todos);
        return todos.size() > limite ? List.copyOf(todos.subList(0, limite)) : todos;
    }

    private record Movimiento(String tipo, Instant fecha, BigDecimal cantidad, String quien, String notas, String documento) {
        boolean esVenta() {
            return tipo.equals("VENTA");
        }
    }

    private static java.time.LocalDate dia(Instant fecha) {
        return fecha.atZone(java.time.ZoneId.systemDefault()).toLocalDate();
    }

    /**
     * Las ventas del día en un renglón, mientras no entre nada en medio: juntar todas enseñaba existencias que nunca hubo.
     */
    private static void juntar(List<Movimiento> seguidas, List<Evento> lista) {
        if (seguidas.isEmpty()) {
            return;
        }
        agregar(lista, seguidas.stream().filter(Movimiento::esVenta).toList());
        seguidas.stream().filter(m -> !m.esVenta()).forEach(m -> agregar(lista, List.of(m)));
        seguidas.clear();
    }

    private static void agregar(List<Evento> lista, List<Movimiento> juntos) {
        Movimiento ultimo = juntos.getLast();
        BigDecimal antes = lista.isEmpty() ? BigDecimal.ZERO : lista.getLast().despues();
        BigDecimal cantidad = juntos.stream().map(Movimiento::cantidad).reduce(BigDecimal.ZERO, BigDecimal::add).stripTrailingZeros();
        List<String> quienes = juntos.stream().map(Movimiento::quien).filter(java.util.Objects::nonNull).distinct().toList();
        lista.add(new Evento(ultimo.tipo(), ultimo.fecha(), cantidad,
                // Un ticket puede tomar de dos entradas: cuenta una vez.
                (int) juntos.stream().map(Movimiento::documento).distinct().count(),
                quienes.size() == 1 ? quienes.getFirst() : null, juntos.size() == 1 ? ultimo.notas() : null,
                antes, antes.add(cantidad)));
    }

    /** Cómo se dice cada movimiento, para quien no conoce el sistema. */
    public static String titulo(Evento e) {
        boolean varias = e.veces() > 1;
        return switch (e.tipo()) {
            case "COMPRA" -> "Llegó de una compra";
            case "ENTRADA" -> e.entra() ? "Se cargó: ya lo tenías" : "Se quitó: se había cargado mal";
            case "VENTA" -> varias ? "Se vendió en " + e.veces() + " tickets" : "Se vendió";
            case "CANCELACION_VENTA" -> "Regresó por una venta cancelada";
            case "AJUSTE" -> com.cremerias.puntoventa.service.AjusteService.DESHECHO.equals(e.notas())
                    ? "Ajuste deshecho: se había hecho por error"
                    : com.cremerias.puntoventa.service.AjusteService.MERMA_DESHECHA.equals(e.notas())
                    ? "Merma deshecha: se había apuntado por error" : e.entra() ? "Ajuste: había de más" : "Ajuste: faltaba";
            case "MERMA" -> "Se echó a perder (merma)";
            case "SURTIDO_SALIDA" -> "Salió en un surtido";
            case "SURTIDO_ENTRADA" -> "Llegó en un surtido";
            case "DIFERENCIA_SURTIDO" -> e.entra() ? "Apareció lo que faltaba de un surtido" : "No llegó bien en un surtido";
            case "CANCELACION_SURTIDO" -> "Regresó por un surtido cancelado";
            case "DEVOLUCION_CLIENTE" -> "Lo devolvió un cliente";
            case "DEVOLUCION_SUCURSAL_SALIDA" -> e.entra() ? "Volvió: la devolución se había hecho por error" : "Se devolvió al almacén";
            case "DEVOLUCION_SUCURSAL_ENTRADA" -> e.entra() ? "Llegó devuelto de una sucursal"
                    : "Salió: la devolución se había hecho por error";
            case "DEVOLUCION_PROVEEDOR" -> e.entra() ? "Volvió: la devolución se había hecho por error" : "Se devolvió al proveedor";
            case "TRANSFORMACION_SALIDA" -> e.entra() ? "Regresó: se deshizo lo que se preparó" : "Se usó para preparar otro producto";
            case "TRANSFORMACION_ENTRADA" -> !e.entra() ? "Se deshizo: se había preparado por error" : "Se preparó a partir de otro producto";
            default -> e.entra() ? "Entrada" : "Salida";
        };
    }
}
