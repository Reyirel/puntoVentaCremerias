package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.QueComprarService;
import com.cremerias.puntoventa.service.admin.QueComprarService.Sugerencia;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.EnPalabras;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * «Qué pedir»: lo que se va a acabar, junto por proveedor y con la cantidad ya sugerida. Un botón copia el
 * pedido como mensaje, para pegarlo en WhatsApp.
 */
final class DialogoQuePedir {

    /** Lo que se pide de un producto: se quita con la palomita y la cantidad se puede cambiar. */
    private record Renglon(Sugerencia sugerencia, CheckBox va, TextField cantidad) {
    }

    private DialogoQuePedir() {
    }

    static void abrir(AdminContexto a) {
        Dialogo d = new Dialogo("Qué pedir", "Lo que se va a acabar, según lo que se vende y lo que queda.",
                "mdi2c-clipboard-list-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(760);
        Segmentado<Integer> dias = new Segmentado<Integer>()
                .opcion(7, "1 semana").opcion(14, "2 semanas").opcion(30, "1 mes");
        Label para = new Label("Que alcance para");
        HBox arriba = new HBox(10, para, dias);
        arriba.setAlignment(Pos.CENTER_LEFT);
        VBox lista = new VBox(18);
        // Sin alto fijo: la ventana mide lo que haya por pedir y, si es mucho, se desplaza completa.
        d.setContenido(arriba, lista);
        Cargador carga = new Cargador();
        Runnable cargar = () -> {
            lista.getChildren().setAll(EstadoVacio.cargando("Revisando qué se va a acabar…"));
            carga.cargar(() -> new QueComprarService(a.ctx().database()).sugerencias(dias.getValor()),
                    s -> pintar(a, lista, s),
                    e -> lista.getChildren().setAll(EstadoVacio.error("No se pudo revisar.", AdminContexto.mensaje(e), null)));
        };
        dias.valorProperty().addListener((o, x, y) -> cargar.run());
        Button listo = d.agregarBoton("Listo", null, d::cerrar);
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(listo);
        a.dialogos().mostrar(d);
        cargar.run();
    }

    private static void pintar(AdminContexto a, VBox lista, List<Sugerencia> sugerencias) {
        lista.getChildren().clear();
        if (sugerencias.isEmpty()) {
            EstadoVacio nada = new EstadoVacio("mdi2c-check-circle-outline", "No hace falta pedir nada.",
                    "Lo que hay alcanza para ese tiempo.");
            nada.setMaxWidth(Double.MAX_VALUE);
            nada.setAlignment(javafx.geometry.Pos.CENTER);
            lista.getChildren().add(nada);
            return;
        }
        Map<String, List<Sugerencia>> grupos = new LinkedHashMap<>();
        sugerencias.stream().filter(s -> s.proveedor() != null)
                .forEach(s -> grupos.computeIfAbsent(s.proveedorId(), k -> new ArrayList<>()).add(s));
        List<Sugerencia> sin = sugerencias.stream().filter(s -> s.proveedor() == null).toList();
        if (!sin.isEmpty()) {
            grupos.put("", sin);
        }
        grupos.values().forEach(g -> lista.getChildren().add(grupo(a, g, grupos.size() == 1)));
    }

    private static VBox grupo(AdminContexto a, List<Sugerencia> sugerencias, boolean unico) {
        String proveedor = sugerencias.getFirst().proveedor();
        Label titulo = new Label(proveedor == null ? "Todavía sin proveedor" : proveedor);
        titulo.getStyleClass().add("panel-titulo");
        Region espacio = Ui.espacio();
        HBox.setHgrow(espacio, Priority.ALWAYS);
        List<Renglon> renglones = new ArrayList<>();
        // Un solo botón fuerte por ventana: con varios proveedores, ninguno grita más que otro.
        Button copiar = unico ? Ui.principal("Copiar pedido", "mdi2c-content-copy")
                : Ui.secundario("Copiar pedido", "mdi2c-content-copy");
        copiar.setAccessibleText("Copiar el pedido para " + titulo.getText());
        copiar.setOnAction(e -> {
            String mensaje = mensaje(renglones);
            if (mensaje == null) {
                a.avisos().advertencia("Palomea al menos un producto y escribe cuánto pedir.");
                return;
            }
            alPortapapeles(mensaje);
            a.avisos().exito("Pedido copiado: pégalo en WhatsApp.");
        });
        HBox encabezado = new HBox(10, titulo, espacio, copiar);
        encabezado.setAlignment(Pos.CENTER_LEFT);
        VBox v = new VBox(8, encabezado);
        for (Sugerencia s : sugerencias) {
            Renglon r = new Renglon(s, new CheckBox(), new TextField(s.pedir().toPlainString()));
            renglones.add(r);
            v.getChildren().add(fila(r));
        }
        return v;
    }

    private static HBox fila(Renglon r) {
        Sugerencia s = r.sugerencia();
        r.va().setSelected(true);
        r.va().setAccessibleText("Pedir " + s.producto().nombre());
        Label nombre = new Label(s.producto().nombre());
        nombre.getStyleClass().add("celda-principal");
        Label queda = new Label(s.queda().signum() == 0 ? "Se acabó"
                : "Quedan " + Cantidades.formatear(s.producto().unidad(), s.queda()) + " · "
                + (s.dias() == 0 ? "se acaba hoy" : "alcanza para " + EnPalabras.plural(s.dias(), "día", "días")));
        queda.getStyleClass().add(s.dias() <= 2 ? "texto-error" : "texto-secundario");
        VBox textos = new VBox(1, nombre, queda);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        r.cantidad().setPrefWidth(76);
        r.cantidad().setMinWidth(76);
        r.cantidad().setAlignment(Pos.CENTER_RIGHT);
        com.cremerias.puntoventa.ui.componentes.Campos.soloNumeros(r.cantidad(), 3);
        r.cantidad().setAccessibleText("Cuánto pedir de " + s.producto().nombre());
        r.cantidad().disableProperty().bind(r.va().selectedProperty().not());
        Label unidad = new Label(unidad(s));
        unidad.setPrefWidth(120);
        unidad.setMinWidth(120);
        HBox h = new HBox(10, r.va(), textos, r.cantidad(), unidad);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    private static String unidad(Sugerencia s) {
        boolean suelto = s.presentacion() == null || s.presentacion().granel()
                || s.presentacion().factor().compareTo(BigDecimal.ONE) == 0;
        return !suelto ? s.presentacion().nombre() : s.producto().unidad() == Unidad.KG ? "kg" : "piezas";
    }

    /** El pedido como mensaje; null si no quedó nada palomeado. */
    private static String mensaje(List<Renglon> renglones) {
        Map<Sugerencia, BigDecimal> pedido = new LinkedHashMap<>();
        for (Renglon r : renglones) {
            BigDecimal cuanto = numero(r.cantidad().getText());
            if (r.va().isSelected() && cuanto != null) {
                pedido.put(r.sugerencia(), cuanto);
            }
        }
        return pedido.isEmpty() ? null : QueComprarService.mensaje(pedido);
    }

    private static BigDecimal numero(String texto) {
        try {
            BigDecimal n = new BigDecimal(texto.strip().replace(',', '.'));
            return n.signum() > 0 ? n : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static void alPortapapeles(String texto) {
        ClipboardContent c = new ClipboardContent();
        c.putString(texto);
        Clipboard.getSystemClipboard().setContent(c);
    }
}
