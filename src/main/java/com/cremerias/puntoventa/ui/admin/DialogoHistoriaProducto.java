package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.HistoriaProductoService;
import com.cremerias.puntoventa.service.admin.HistoriaProductoService.Evento;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.util.Cantidades;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * «Su historia»: todo lo que pasó con un producto en un lugar, como línea de tiempo. Cada renglón dice
 * qué pasó en palabras normales, cuándo y quién, cuánto entró o salió, y cuánto había antes → después.
 */
final class DialogoHistoriaProducto {

    private static final int LIMITE = 200;
    private static final Locale MX = Locale.forLanguageTag("es-MX");
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("EEE d 'de' MMM", MX);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", MX);

    private DialogoHistoriaProducto() {
    }

    static void mostrar(AdminContexto a, ProductoCatalogo p) {
        Dialogo d = new Dialogo("Historia de " + p.nombre(),
                "Todo lo que entró y salió, del más reciente al más antiguo", "mdi2h-history", Dialogo.Tono.ACENTO);
        d.setPrefWidth(640);

        ComboBox<Sucursal> lugar = new ComboBox<>();
        lugar.getItems().setAll(a.admin().sucursales().ubicaciones());
        lugar.setConverter(new StringConverter<>() {
            @Override
            public String toString(Sucursal s) {
                return s == null ? "" : s.nombre();
            }

            @Override
            public Sucursal fromString(String s) {
                return null;
            }
        });
        lugar.setAccessibleText("Dónde ver la historia");
        Label dondeTexto = new Label("Ver en:");
        dondeTexto.getStyleClass().add("texto-secundario");
        HBox donde = new HBox(8, dondeTexto, lugar);
        donde.setAlignment(Pos.CENTER_LEFT);

        VBox lista = new VBox(0);
        lista.getStyleClass().add("historia-lista");
        ScrollPane scroll = new ScrollPane(lista);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(420);
        scroll.getStyleClass().add("historia-scroll");

        Cargador carga = new Cargador(); // al cambiar de lugar se olvida lo que venía de camino
        Runnable cargar = () -> {
            Sucursal s = lugar.getValue();
            if (s == null) {
                return;
            }
            lista.getChildren().setAll(new Label("Cargando…"));
            carga.cargar(() -> a.admin().historia().historia(p.id(), s.id(), LIMITE),
                    eventos -> pintar(lista, p, eventos),
                    e -> lista.getChildren().setAll(Ui.texto("No se pudo cargar: " + AdminContexto.mensaje(e),
                            "texto-error")));
        };
        lugar.valueProperty().addListener((o, x, y) -> cargar.run());
        if (!lugar.getItems().isEmpty()) {
            lugar.setValue(lugar.getItems().get(0));
        }

        d.setContenido(donde, scroll);
        d.agregarBoton("Cerrar", null, d::cerrar);
        d.setAlConfirmar(d::cerrar);
        a.dialogos().mostrar(d);
    }

    private static void pintar(VBox lista, ProductoCatalogo p, List<Evento> eventos) {
        lista.getChildren().clear();
        if (eventos.isEmpty()) {
            Label vacio = new Label("Aquí todavía no ha pasado nada con este producto.");
            vacio.getStyleClass().add("texto-secundario");
            vacio.setWrapText(true);
            lista.getChildren().add(vacio);
            return;
        }
        String diaAnterior = null;
        LocalDate hoy = LocalDate.now();
        for (Evento e : eventos) {
            LocalDate dia = e.fecha().atZone(ZoneId.systemDefault()).toLocalDate();
            String textoDia = dia.equals(hoy) ? "Hoy" : dia.equals(hoy.minusDays(1)) ? "Ayer" : DIA.format(dia);
            if (!textoDia.equals(diaAnterior)) {
                Label encabezado = new Label(textoDia);
                encabezado.getStyleClass().add("historia-dia");
                lista.getChildren().add(encabezado);
                diaAnterior = textoDia;
            }
            lista.getChildren().add(renglon(p, e));
        }
        if (eventos.size() == LIMITE) {
            Label mas = new Label("Se muestran los últimos " + LIMITE + " movimientos.");
            mas.getStyleClass().add("texto-secundario");
            lista.getChildren().add(mas);
        }
    }

    private static HBox renglon(ProductoCatalogo p, Evento e) {
        FontIcon icono = new FontIcon(e.entra() ? "mdi2a-arrow-down-bold" : "mdi2a-arrow-up-bold");
        StackPane punto = new StackPane(icono);
        punto.getStyleClass().addAll("historia-punto", e.entra() ? "entra" : "sale");

        Label titulo = new Label(HistoriaProductoService.titulo(e));
        titulo.getStyleClass().add("historia-titulo");
        StringBuilder sub = new StringBuilder(e.veces() > 1 ? "En el día"
                : HORA.format(e.fecha().atZone(ZoneId.systemDefault())));
        if (e.quien() != null) {
            sub.append(" · ").append(e.quien());
        }
        if (e.notas() != null && !e.notas().isBlank()
                && !e.notas().equals(com.cremerias.puntoventa.service.AjusteService.DESHECHO)
                && !e.notas().equals(com.cremerias.puntoventa.service.AjusteService.MERMA_DESHECHA)) { // ya lo dice el título
            sub.append(" · ").append(e.notas().strip());
        }
        Label detalle = new Label(sub.toString());
        detalle.getStyleClass().add("texto-secundario");
        detalle.setWrapText(true);
        VBox centro = new VBox(2, titulo, detalle);
        HBox.setHgrow(centro, Priority.ALWAYS);

        Label cantidad = new Label((e.entra() ? "+" : "−") + Cantidades.formatear(p.unidad(), e.cantidad().abs()));
        cantidad.getStyleClass().addAll("historia-cantidad", e.entra() ? "entra" : "sale");
        Label saldo = new Label(Cantidades.formatear(p.unidad(), e.antes()) + " → "
                + Cantidades.formatear(p.unidad(), e.despues()));
        saldo.getStyleClass().add("texto-secundario");
        VBox derecha = new VBox(2, cantidad, saldo);
        derecha.setAlignment(Pos.CENTER_RIGHT);

        HBox fila = new HBox(12, punto, centro, derecha);
        fila.setAlignment(Pos.CENTER_LEFT);
        fila.getStyleClass().add("historia-renglon");
        fila.setAccessibleText(titulo.getText() + ", " + cantidad.getText() + ", queda " + Cantidades.formatear(
                p.unidad(), e.despues()));
        return fila;
    }
}
