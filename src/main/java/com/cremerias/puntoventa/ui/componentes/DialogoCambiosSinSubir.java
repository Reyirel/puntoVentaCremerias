package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.repository.SyncOutboxRepository.ConProblema;
import com.cremerias.puntoventa.sync.Sincronizador;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Los cambios que la nube no aceptó, en palabras: qué es, desde cuándo y qué respondió.
 *
 * <p>Antes solo se veía «Hay cambios sin subir» y el detalle quedaba en el archivo de registro, que nadie
 * abre. Aquí se agrupan por lo que pasó (diez ventas con el mismo problema son un solo renglón) y se pueden
 * volver a intentar. Nada se pierde: siguen guardados en esta caja.
 */
public final class DialogoCambiosSinSubir {

    private static final DateTimeFormatter FECHA =
            DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.forLanguageTag("es-MX"));

    /** Cómo se dice cada tabla para quien atiende. */
    private static final Map<String, String[]> NOMBRES = Map.ofEntries(
            Map.entry("sesiones", new String[] {"entrada al sistema", "entradas al sistema"}),
            Map.entry("bitacora_accesos", new String[] {"registro de quién entró", "registros de quién entró"}),
            Map.entry("bitacora", new String[] {"renglón del historial", "renglones del historial"}),
            Map.entry("bloqueos_acceso", new String[] {"bloqueo de entrada", "bloqueos de entrada"}),
            Map.entry("metas_sucursal", new String[] {"meta de una sucursal", "metas de sucursales"}),
            Map.entry("dispositivo", new String[] {"dato de esta caja", "datos de esta caja"}),
            Map.entry("ventas", new String[] {"venta", "ventas"}),
            Map.entry("venta_detalle", new String[] {"producto de una venta", "productos de ventas"}),
            Map.entry("venta_pagos", new String[] {"pago de una venta", "pagos de ventas"}),
            Map.entry("turnos_caja", new String[] {"turno de caja", "turnos de caja"}),
            Map.entry("movimientos_caja", new String[] {"entrada o salida de efectivo", "entradas o salidas de efectivo"}),
            Map.entry("movimientos_inventario", new String[] {"movimiento de inventario", "movimientos de inventario"}),
            Map.entry("productos", new String[] {"producto", "productos"}),
            Map.entry("presentaciones", new String[] {"presentación de un producto", "presentaciones de productos"}),
            Map.entry("reglas_precio", new String[] {"ganancia de un producto", "ganancias de productos"}),
            Map.entry("escalas_precio", new String[] {"precio por cantidad", "precios por cantidad"}),
            Map.entry("lotes", new String[] {"entrada al almacén", "entradas al almacén"}),
            Map.entry("lote_precios", new String[] {"precio de una entrada", "precios de entradas"}),
            Map.entry("categorias", new String[] {"categoría", "categorías"}),
            Map.entry("mermas", new String[] {"merma", "mermas"}),
            Map.entry("movimientos_credito", new String[] {"movimiento de crédito", "movimientos de crédito"}),
            Map.entry("recepciones_surtido", new String[] {"recepción de surtido", "recepciones de surtido"}),
            Map.entry("recepcion_surtido_detalle", new String[] {"producto recibido", "productos recibidos"}),
            Map.entry("surtido_encargados", new String[] {"nota de quién llevó un surtido", "notas de quién llevó un surtido"}),
            Map.entry("sobrantes_surtido", new String[] {"producto que llegó de más", "productos que llegaron de más"}),
            Map.entry("fotos_surtido", new String[] {"foto de un surtido", "fotos de surtidos"}),
            Map.entry("caducidades_lote", new String[] {"fecha de caducidad", "fechas de caducidad"}),
            Map.entry("productos_con_caducidad", new String[] {"producto que pide caducidad", "productos que piden caducidad"}),
            Map.entry("suspensiones_sucursal", new String[] {"producto que una tienda dejó de vender", "productos que una tienda dejó de vender"}),
            Map.entry("tolerancias_horario", new String[] {"tolerancia de horario", "tolerancias de horario"}),
            Map.entry("dias_especiales", new String[] {"día especial de un empleado", "días especiales de empleados"}),
            Map.entry("rechazos_acceso", new String[] {"acceso que no se autorizó", "accesos que no se autorizaron"}),
            Map.entry("claves_sat", new String[] {"clave del SAT", "claves del SAT"}),
            Map.entry("componentes_paquete", new String[] {"producto de un paquete", "productos de paquetes"}),
            Map.entry("paquetes_armados", new String[] {"paquete armado", "paquetes armados"}),
            Map.entry("limites_sucursal", new String[] {"mínimo y máximo", "mínimos y máximos"}),
            Map.entry("ordenes_reabastecimiento", new String[] {"pedido de una sucursal", "pedidos de sucursales"}),
            Map.entry("reglas_comision", new String[] {"comisión", "comisiones"}),
            Map.entry("condiciones_comision", new String[] {"condición de una comisión", "condiciones de comisiones"}),
            Map.entry("vigencias_comision", new String[] {"fecha de una comisión", "fechas de comisiones"}),
            Map.entry("comisiones_ganancia", new String[] {"comisión por ganancia", "comisiones por ganancia"}),
            Map.entry("devoluciones_venta", new String[] {"devolución de un cliente", "devoluciones de clientes"}),
            Map.entry("devoluciones_proveedor", new String[] {"devolución a un proveedor", "devoluciones a proveedores"}),
            Map.entry("devoluciones_sucursal", new String[] {"devolución de una sucursal", "devoluciones de sucursales"}),
            Map.entry("horarios", new String[] {"horario", "horarios"}),
            Map.entry("compras", new String[] {"compra", "compras"}),
            Map.entry("compra_detalle", new String[] {"producto de una compra", "productos de compras"}),
            Map.entry("surtidos", new String[] {"surtido", "surtidos"}),
            Map.entry("surtido_detalle", new String[] {"producto de un surtido", "productos de surtidos"}),
            Map.entry("cargas_combustible", new String[] {"carga de gasolina", "cargas de gasolina"}),
            Map.entry("gastos", new String[] {"gasto", "gastos"}),
            Map.entry("usuarios", new String[] {"usuario", "usuarios"}),
            Map.entry("sucursales", new String[] {"sucursal", "sucursales"}),
            Map.entry("proveedores", new String[] {"proveedor", "proveedores"}),
            Map.entry("ajustes_inventario", new String[] {"ajuste de inventario", "ajustes de inventario"}),
            Map.entry("pagos_personal", new String[] {"pago a un empleado", "pagos a empleados"}),
            Map.entry("nomina_semanal", new String[] {"nómina", "nóminas"}));

    private DialogoCambiosSinSubir() {
    }

    public static void mostrar(Dialogos dialogos, Sincronizador sincronizador) {
        List<ConProblema> cambios;
        try {
            cambios = sincronizador.cambiosConProblema();
        } catch (RuntimeException e) {
            cambios = List.of();
        }
        if (cambios.isEmpty()) {
            Dialogo listo = new Dialogo("Todo está subido", "Ya no queda ningún cambio con problema en esta caja.",
                    "mdi2c-cloud-check-outline", Dialogo.Tono.ACENTO);
            listo.setPrefWidth(460);
            listo.agregarBoton("Cerrar", null, listo::cerrar);
            dialogos.mostrar(listo);
            return;
        }
        Dialogo d = new Dialogo("Cambios que no se pudieron subir",
                "Siguen guardados en esta caja: no se pierde nada y puedes seguir vendiendo.",
                "mdi2c-cloud-alert", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(620);

        VBox lista = new VBox(8);
        for (Grupo g : agrupar(cambios).values()) {
            lista.getChildren().add(renglon(g));
        }
        ScrollPane desplazable = new ScrollPane(lista);
        desplazable.setFitToWidth(true);
        desplazable.setPrefViewportHeight(Math.min(380, 96 * Math.max(1, lista.getChildren().size())));
        desplazable.getStyleClass().add("edge-to-edge");

        Label queHacer = new Label("Muchos se arreglan solos: cierra el sistema, ábrelo y espera unos segundos antes de "
                + "entrar. Si siguen aquí, manda una foto de esta ventana al administrador.");
        queHacer.setWrapText(true);
        queHacer.getStyleClass().add("texto-secundario");
        queHacer.setPadding(new Insets(6, 0, 0, 0));

        d.setContenido(desplazable, queHacer);
        d.agregarBoton("Cerrar", null, d::cerrar);
        d.agregarBoton("Volver a intentar", "mdi2r-refresh", () -> {
            sincronizador.reintentarConProblema();
            d.cerrar();
        }, "accent");
        dialogos.mostrar(d);
    }

    private record Grupo(String tabla, String error, int cuantos, String desde, int intentos) {
    }

    /** Un renglón por cada combinación de «qué» y «qué respondió la nube». */
    static Map<String, Grupo> agrupar(List<ConProblema> cambios) {
        Map<String, Grupo> grupos = new LinkedHashMap<>();
        for (ConProblema c : cambios) {
            String error = Errores.deNubeTexto(c.error());
            String clave = c.tabla() + "|" + error;
            Grupo antes = grupos.get(clave);
            grupos.put(clave, antes == null
                    ? new Grupo(c.tabla(), error, 1, c.creadoEn(), c.intentos())
                    : new Grupo(c.tabla(), error, antes.cuantos() + 1, antes.desde(),
                            Math.max(antes.intentos(), c.intentos())));
        }
        return grupos;
    }

    /** «3 ventas», «1 producto»… para quien atiende. */
    public static String que(String tabla, int cuantos) {
        String[] n = NOMBRES.getOrDefault(tabla, new String[] {"cambio (" + tabla + ")", "cambios (" + tabla + ")"});
        return cuantos + " " + (cuantos == 1 ? n[0] : n[1]);
    }

    private static Region renglon(Grupo g) {
        FontIcon icono = new FontIcon("mdi2a-alert-circle-outline");
        icono.getStyleClass().add("icono-advertencia");
        Label titulo = new Label(primeraMayuscula(que(g.tabla(), g.cuantos())));
        titulo.getStyleClass().add("texto-fuerte");
        Label motivo = new Label(g.error());
        motivo.setWrapText(true);
        Label cuando = new Label("Desde " + fecha(g.desde()) + " · se intentó " + g.intentos()
                + (g.intentos() == 1 ? " vez" : " veces"));
        cuando.getStyleClass().add("texto-secundario");
        VBox textos = new VBox(2, titulo, motivo, cuando);
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox fila = new HBox(10, icono, textos);
        fila.getStyleClass().add("renglon-problema");
        fila.setPadding(new Insets(8, 10, 8, 10));
        return fila;
    }

    private static String fecha(String iso) {
        if (iso == null || iso.isBlank()) {
            return "hace un rato";
        }
        try {
            return OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(FECHA);
        } catch (RuntimeException e) {
            try {
                return LocalDateTime.parse(iso.replace(' ', 'T')).format(FECHA);
            } catch (RuntimeException e2) {
                return iso;
            }
        }
    }

    private static String primeraMayuscula(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
