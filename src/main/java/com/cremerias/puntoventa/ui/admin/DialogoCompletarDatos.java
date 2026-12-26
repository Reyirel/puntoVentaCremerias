package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.service.admin.CompletarDatosService.Pendiente;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Errores;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Completar lo que les falta a los productos, uno tras otro, sin abrir cada producto.
 *
 * <p>Se ve un solo producto a la vez, en grande, con un solo campo: escaneas su código (o eliges su
 * categoría), Enter, se guarda y aparece el siguiente. «Saltar» lo deja para después. Abajo se van
 * apilando los que ya quedaron, para ver el avance. Pensado para quien no usa computadora a diario:
 * nada de tablas ni de buscar el renglón.
 */
public final class DialogoCompletarDatos {

    /** Qué se completa. */
    public enum Que { CODIGO, CATEGORIA }

    private final AdminContexto a;
    private final Que que;
    private final List<Pendiente> pendientes;
    private final Runnable alTerminar;
    private final Dialogo dialogo;

    private int indice;
    private int hechos;
    private final List<String> recientes = new ArrayList<>();

    private final Label avance = new Label();
    private final ProgressBar barra = new ProgressBar(0);
    private final Label nombre = new Label();
    private final Label presentacion = new Label();
    private final TextField codigo = new TextField();
    private final ComboBox<String> categoria = new ComboBox<>();
    private final Label listos = new Label();
    private final VBox tarjeta = new VBox(6);
    private javafx.scene.control.Button terminar;
    private javafx.scene.control.Button saltar;
    private javafx.scene.control.Button guardar;

    private DialogoCompletarDatos(AdminContexto a, Que que, List<Pendiente> pendientes, Runnable alTerminar) {
        this.a = a;
        this.que = que;
        this.pendientes = pendientes;
        this.alTerminar = alTerminar;
        this.dialogo = new Dialogo(
                que == Que.CODIGO ? "Poner códigos de barras" : "Poner categorías",
                que == Que.CODIGO
                        ? "Escanea el código del producto que se ve aquí. Se guarda solo y pasa al siguiente."
                        : "Elige la categoría del producto que se ve aquí y pulsa Enter. Pasa al siguiente.",
                que == Que.CODIGO ? "mdi2b-barcode-scan" : "mdi2s-shape-outline", Dialogo.Tono.ACENTO);
        dialogo.setPrefWidth(540);
        armar();
    }

    /** Abre la captura; {@code alTerminar} se llama al cerrar (para recontar «Por hacer»). */
    public static void abrir(AdminContexto a, Que que, Runnable alTerminar) {
        List<Pendiente> lista = que == Que.CODIGO ? a.admin().completar().sinCodigo() : a.admin().completar().sinCategoria();
        if (lista.isEmpty()) {
            a.avisos().exito(que == Que.CODIGO ? "Todos los productos por pieza ya tienen código de barras."
                    : "Todos los productos ya tienen categoría.");
            return;
        }
        new DialogoCompletarDatos(a, que, lista, alTerminar).mostrar();
    }

    private void armar() {
        avance.getStyleClass().add("texto-secundario");
        barra.setMaxWidth(Double.MAX_VALUE);
        nombre.getStyleClass().add("completar-nombre");
        nombre.setWrapText(true);
        presentacion.getStyleClass().add("texto-secundario");

        codigo.setPromptText("Escanea aquí el código de barras");
        codigo.getStyleClass().add("completar-campo");
        codigo.setAccessibleText("Código de barras del producto");
        categoria.setEditable(true);
        categoria.setPromptText("Elige o escribe la categoría");
        categoria.setMaxWidth(Double.MAX_VALUE);
        categoria.getStyleClass().add("completar-campo");
        categoria.setAccessibleText("Categoría del producto");
        for (ProductoRepository.Categoria c : a.admin().productos().categorias()) {
            categoria.getItems().add(c.nombre());
        }

        Node campo = que == Que.CODIGO ? codigo : categoria;
        tarjeta.getStyleClass().add("completar-tarjeta");
        tarjeta.getChildren().addAll(nombre, presentacion, campo);

        listos.getStyleClass().add("completar-listos");
        listos.setWrapText(true);
        listos.setGraphic(new FontIcon("mdi2c-check-circle"));
        listos.setVisible(false);
        listos.managedProperty().bind(listos.visibleProperty());

        VBox arriba = new VBox(4, avance, barra);
        dialogo.setContenido(arriba, tarjeta, listos);
        dialogo.setFocoInicial(campo);
        dialogo.setAlConfirmar(this::guardar);
        terminar = dialogo.agregarBoton("Terminar", null, this::cerrar);
        saltar = dialogo.agregarBoton("Saltar este", "mdi2s-skip-next", this::saltar);
        guardar = dialogo.agregarBoton("Guardar y seguir", "mdi2c-check", this::guardar, "accent");
        dialogo.setAlCancelar(this::cerrar);
        pintar();
    }

    private void mostrar() {
        a.dialogos().mostrar(dialogo);
    }

    private void pintar() {
        if (indice >= pendientes.size()) {
            terminado();
            return;
        }
        Pendiente p = pendientes.get(indice);
        avance.setText("Producto " + (indice + 1) + " de " + pendientes.size()
                + (hechos > 0 ? " · ya van " + hechos : ""));
        barra.setProgress((double) indice / pendientes.size());
        nombre.setText(p.nombre());
        presentacion.setText(que == Que.CODIGO && p.presentacion() != null ? "Presentación: " + p.presentacion() : "");
        presentacion.setVisible(!presentacion.getText().isEmpty());
        presentacion.setManaged(presentacion.isVisible());
        codigo.clear();
        categoria.getEditor().clear();
        categoria.setValue(null);
        dialogo.limpiarError();
        Platform.runLater(() -> (que == Que.CODIGO ? codigo : categoria).requestFocus());
    }

    private void guardar() {
        if (indice >= pendientes.size()) {
            cerrar();
            return;
        }
        Pendiente p = pendientes.get(indice);
        try {
            if (que == Que.CODIGO) {
                a.admin().completar().ponerCodigo(p, codigo.getText(), a.usuario());
            } else {
                String valor = categoria.getEditor().getText();
                if ((valor == null || valor.isBlank()) && categoria.getValue() != null) {
                    valor = categoria.getValue();
                }
                a.admin().completar().ponerCategoria(p, valor, a.usuario());
                if (valor != null && !categoria.getItems().contains(valor.strip())) {
                    categoria.getItems().add(valor.strip());
                }
            }
        } catch (RuntimeException e) {
            dialogo.mostrarError(e instanceof IllegalArgumentException ? e.getMessage() : Errores.mensaje(e));
            (que == Que.CODIGO ? codigo : categoria).requestFocus();
            if (que == Que.CODIGO) {
                codigo.selectAll();
            }
            return;
        }
        hechos++;
        recientes.addFirst(p.nombre());
        if (recientes.size() > 3) {
            recientes.removeLast();
        }
        listos.setText("Ya quedó: " + String.join(", ", recientes));
        listos.setVisible(true);
        indice++;
        pintar();
    }

    private void saltar() {
        indice++;
        pintar();
    }

    private void terminado() {
        barra.setProgress(1);
        avance.setText(hechos == 0 ? "Revisaste todos" : "Listo: completaste " + hechos
                + (hechos == 1 ? " producto" : " productos"));
        nombre.setText(hechos == pendientes.size() ? "¡Todos quedaron!" : "Ya no hay más por ahora");
        presentacion.setText(hechos == pendientes.size() ? ""
                : "Los que saltaste siguen en «Por hacer» para otro momento.");
        presentacion.setVisible(!presentacion.getText().isEmpty());
        presentacion.setManaged(presentacion.isVisible());
        tarjeta.getChildren().removeAll(codigo, categoria);
        // Al terminar solo queda una salida: ya no hay qué saltar ni qué guardar.
        for (var b : new javafx.scene.control.Button[] {saltar, guardar}) {
            b.setVisible(false);
            b.setManaged(false);
        }
        terminar.setText("Listo");
        terminar.getStyleClass().add("accent");
        terminar.requestFocus();
        tarjeta.setAlignment(Pos.CENTER_LEFT);
        dialogo.setAlConfirmar(this::cerrar);
    }

    private void cerrar() {
        dialogo.cerrar();
        if (hechos > 0) {
            a.avisos().exito(hechos == 1 ? "Se completó 1 producto." : "Se completaron " + hechos + " productos.");
        }
        if (alTerminar != null) {
            alTerminar.run();
        }
    }
}
