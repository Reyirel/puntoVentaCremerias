package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.admin.LecturaCodigo;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Ids;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Conteo físico con el lector: cada escaneo suma a lo contado; junto a cada producto se ve lo que dice
 * el sistema y la diferencia. Al aplicar se registra un sobrante o faltante por producto, solo de lo
 * que se contó (lo que no se escaneó no se toca).
 */
final class DialogoConteo {

    private DialogoConteo() {
    }

    private record Resultado(int hechos, List<String> fallas) {
    }

    /** Un producto contado. */
    private static final class Renglon {
        final ProductoCatalogo producto;
        final BigDecimal sistema;
        final TextField contado = new TextField();
        final Label diferencia = new Label();

        Renglon(ProductoCatalogo producto, BigDecimal sistema) {
            this.producto = producto;
            this.sistema = sistema;
        }

        /** Borrado y sin escribir de nuevo: no es lo mismo que contar cero. */
        boolean enBlanco() {
            return contado.getText() == null || contado.getText().isBlank();
        }

        BigDecimal contado() {
            return Cantidades.desdeCaptura(producto.unidad(), contado.getText()).orElse(BigDecimal.ZERO);
        }

        BigDecimal diferencia() {
            return contado().subtract(sistema);
        }
    }

    static void mostrar(AdminContexto a, List<Sucursal> ubicaciones, List<ProductoCatalogo> productos,
                        Sucursal ubicacionFija, Runnable alGuardar) {
        Dialogo d = new Dialogo("Conteo con escáner",
                "Escanea cada pieza: se va sumando. Al terminar se ajusta solo lo que contaste.",
                "mdi2b-barcode-scan", Dialogo.Tono.ACENTO);
        d.setPrefWidth(860);
        List<ProductoCatalogo> activos = productos.stream().filter(ProductoCatalogo::activo).toList();

        ComboBox<Sucursal> lugar = new ComboBox<>(FXCollections.observableArrayList(ubicaciones));
        lugar.setConverter(Combos.sucursal());
        lugar.setMaxWidth(Double.MAX_VALUE);
        lugar.setValue(ubicacionFija != null ? ubicacionFija : ubicaciones.isEmpty() ? null : ubicaciones.getFirst());
        lugar.setDisable(ubicacionFija != null);

        TextField escaner = new TextField();
        escaner.setPromptText("Escanea el código o escribe la clave y Enter  (12*código suma doce)");
        escaner.setAccessibleText("Escáner del conteo");
        HBox.setHgrow(escaner, Priority.ALWAYS);
        // Granel: tras escanearlo se escribe el peso contado.
        TextField peso = new TextField();
        peso.setPromptText("Peso en gramos");
        peso.setPrefColumnCount(8);
        Campos.soloNumeros(peso, 0);
        peso.setVisible(false);
        peso.setManaged(false);
        ProductoCatalogo[] pesando = {null};
        Label lectura = new Label();
        lectura.getStyleClass().add("campo-ayuda");
        Label error = new Label();
        error.getStyleClass().add("texto-error");
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);

        Map<String, Renglon> renglones = new LinkedHashMap<>();
        GridPane grid = new GridPane(14, 8);
        grid.getStyleClass().add("grid-surtido");
        Label resumen = new Label();
        resumen.getStyleClass().add("campo-ayuda");
        Label vacio = new Label("Aún no has contado nada. Escanea el primer producto.");
        vacio.getStyleClass().add("campo-ayuda");

        ScrollPane scroll = new ScrollPane(grid);
        Runnable[] recalcular = new Runnable[1];
        Runnable redibujar = () -> {
            grid.getChildren().clear();
            String[] titulos = {"Producto", "Según el sistema", "Contado", "Diferencia", ""};
            for (int i = 0; i < titulos.length && !renglones.isEmpty(); i++) {
                Label t = new Label(titulos[i]);
                t.getStyleClass().add("grid-surtido-encabezado");
                grid.add(t, i, 0);
            }
            int r = 1;
            for (Renglon x : renglones.values()) {
                Label nombre = new Label(x.producto.nombre());
                nombre.getStyleClass().add("celda-principal");
                Label sistema = new Label(Cantidades.formatear(x.producto.unidad(), x.sistema));
                HBox contado = new HBox(6, x.contado, new UnidadCaptura(x.contado, x.producto.unidad()));
                contado.setAlignment(Pos.CENTER_LEFT);
                Button quitar = new Button(null, new FontIcon("mdi2t-trash-can-outline"));
                quitar.getStyleClass().addAll("flat", "button-icon", "danger");
                quitar.setAccessibleText("Quitar " + x.producto.nombre() + " del conteo");
                quitar.setOnAction(e -> {
                    renglones.remove(x.producto.id());
                    d.marcarCambios();
                    grid.getChildren().clear();
                    Platform.runLater(() -> {
                        recalcular[0].run();
                        escaner.requestFocus();
                    });
                });
                grid.addRow(r++, com.cremerias.puntoventa.ui.componentes.IconoCategoria.conIcono(x.producto.categoria(), x.producto.nombre(), nombre), sistema, contado, x.diferencia, quitar);
            }
            vacio.setVisible(renglones.isEmpty());
            vacio.setManaged(renglones.isEmpty());
            scroll.setVisible(!renglones.isEmpty());
            scroll.setManaged(!renglones.isEmpty());
            // Cambiar de lugar empieza de cero: con algo contado ya no se puede, para no perderlo sin querer.
            lugar.setDisable(ubicacionFija != null || !renglones.isEmpty());
        };
        recalcular[0] = () -> {
            if (grid.getChildren().isEmpty() && !renglones.isEmpty()) {
                redibujar.run();
            }
            int conDiferencia = 0;
            for (Renglon x : renglones.values()) {
                if (x.enBlanco()) {
                    x.diferencia.setText("Escribe cuánto hay");
                    x.diferencia.getStyleClass().removeAll("texto-exito", "texto-error", "texto-aviso");
                    conDiferencia++;
                    continue;
                }
                BigDecimal dif = x.diferencia();
                x.diferencia.setText(dif.signum() == 0 ? "Cuadra"
                        : (dif.signum() > 0 ? "Sobran " : "Faltan ") + Cantidades.formatear(x.producto.unidad(), dif.abs()));
                x.diferencia.getStyleClass().removeAll("texto-exito", "texto-error", "texto-aviso");
                x.diferencia.getStyleClass().add(dif.signum() == 0 ? "texto-exito" : dif.signum() < 0 ? "texto-error" : "texto-aviso");
                if (dif.signum() != 0) {
                    conDiferencia++;
                }
            }
            if (renglones.isEmpty()) {
                redibujar.run();
            }
            resumen.setText(renglones.isEmpty() ? "" : Texto.plural(renglones.size(), "producto contado", "productos contados")
                    + " · " + (conDiferencia == 0 ? "todo cuadra" : Texto.plural(conDiferencia, "con diferencia", "con diferencia")));
        };

        // Suma lo leído al producto (lo crea con la existencia del sistema la primera vez).
        java.util.function.BiConsumer<ProductoCatalogo, BigDecimal> sumar = (p, cantidad) -> {
            Sucursal s = lugar.getValue();
            Renglon x = renglones.get(p.id());
            if (x == null) {
                x = new Renglon(p, s == null ? BigDecimal.ZERO : a.admin().almacen().existencia(p.id(), s.id()));
                Campos.soloNumeros(x.contado, 0);
                x.contado.setPrefColumnCount(7);
                x.contado.setAlignment(Pos.CENTER_RIGHT);
                x.contado.setAccessibleText("Contado de " + p.nombre());
                Renglon nuevo = x;
                x.contado.textProperty().addListener((o, viejo, y) -> recalcular[0].run());
                x.contado.focusedProperty().addListener((o, viejo, enfocado) -> {
                    if (enfocado) {
                        Platform.runLater(nuevo.contado::selectAll);
                    }
                });
                renglones.put(p.id(), x);
                redibujar.run();
            }
            BigDecimal total = x.contado().add(cantidad);
            x.contado.setText(Cantidades.aCaptura(p.unidad(), total));
            d.marcarCambios();
            recalcular[0].run();
            lectura.setText("✓ " + p.nombre() + " +" + Cantidades.formatear(p.unidad(), cantidad)
                    + " · van " + Cantidades.formatear(p.unidad(), total));
        };

        escaner.setOnAction(e -> {
            error.setVisible(false);
            error.setManaged(false);
            String texto = escaner.getText();
            if (texto == null || texto.isBlank()) {
                return;
            }
            if (lugar.getValue() == null) {
                error.setText("Elige primero dónde estás contando.");
                error.setVisible(true);
                error.setManaged(true);
                return;
            }
            LecturaCodigo.Lectura l = LecturaCodigo.interpretar(texto, activos).orElse(null);
            if (l == null) {
                error.setText("No hay un producto activo con el código o clave «" + texto.strip() + "».");
                error.setVisible(true);
                error.setManaged(true);
                escaner.selectAll();
                return;
            }
            escaner.clear();
            if (l.pidePeso()) {
                pesando[0] = l.producto();
                lectura.setText(l.producto().nombre() + ": escribe el peso contado y Enter.");
                peso.setVisible(true);
                peso.setManaged(true);
                peso.requestFocus();
                return;
            }
            sumar.accept(l.producto(), l.cantidadBase());
        });
        peso.setOnAction(e -> {
            BigDecimal gramos = Cantidades.desdeCaptura(Unidad.KG, peso.getText()).orElse(BigDecimal.ZERO);
            // «0» también cuenta: es que ya no queda nada.
            if (pesando[0] != null && peso.getText() != null && !peso.getText().isBlank()) {
                sumar.accept(pesando[0], gramos);
            }
            pesando[0] = null;
            peso.clear();
            peso.setVisible(false);
            peso.setManaged(false);
            escaner.requestFocus();
        });
        lugar.valueProperty().addListener((o, x, y) -> {
            // Cambiar de lugar invalida lo que dice el sistema: se empieza de nuevo.
            renglones.clear();
            recalcular[0].run();
            escaner.requestFocus();
        });

        TextField documento = new TextField();
        documento.setPromptText("Ej. Conteo semanal 12");
        HBox filaEscaner = new HBox(8, new FontIcon("mdi2b-barcode-scan"), escaner, peso);
        filaEscaner.setAlignment(Pos.CENTER_LEFT);
        VBox captura = new VBox(6, filaEscaner, lectura, error);
        captura.getStyleClass().add("surtido-captura");
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(260);
        scroll.getStyleClass().add("scroll-surtido");
        d.setContenido(Formulario.campo("Dónde cuentas", lugar), captura, vacio, scroll, resumen,
                Formulario.opcional("Nota", documento));
        redibujar.run();

        Runnable aplicar = () -> {
            // Lo que se escribió sin dar Enter también cuenta: antes se perdía sin avisar.
            if (peso.isVisible() && peso.getText() != null && !peso.getText().isBlank()) {
                peso.fireEvent(new javafx.event.ActionEvent());
            } else if (escaner.getText() != null && !escaner.getText().isBlank()) {
                escaner.fireEvent(new javafx.event.ActionEvent());
                if (error.isVisible() || peso.isVisible()) {
                    return; // ahí mismo dice qué falta
                }
            }
            Sucursal s = lugar.getValue();
            List<Renglon> conDiferencia = renglones.values().stream().filter(x -> x.diferencia().signum() != 0).toList();
            if (renglones.isEmpty()) {
                d.mostrarError("Escanea al menos un producto.");
                return;
            }
            Renglon falta = renglones.values().stream().filter(Renglon::enBlanco).findFirst().orElse(null);
            if (falta != null) {
                d.mostrarError("Escribe cuánto contaste de " + falta.producto.nombre() + ". Si ya no hay, pon 0.");
                falta.contado.requestFocus();
                return;
            }
            if (conDiferencia.isEmpty()) {
                d.cerrar();
                a.avisos().exito("Conteo sin diferencias: " + Texto.plural(renglones.size(), "producto cuadra", "productos cuadran") + ".");
                return;
            }
            String doc = documento.getText();
            String nota = "Conteo físico con escáner";
            d.enviar(() -> {
                List<String> fallas = new ArrayList<>();
                int hechos = 0;
                for (Renglon x : conDiferencia) {
                    BigDecimal dif = x.diferencia();
                    try {
                        a.ctx().ajustes().registrar(Ids.nuevo(), s, x.producto,
                                dif.signum() > 0 ? AjusteService.Motivo.SOBRANTE : AjusteService.Motivo.FALTANTE,
                                dif, null, doc, nota, a.usuario());
                        hechos++;
                    } catch (RuntimeException ex) {
                        fallas.add(x.producto.nombre() + ": " + AdminContexto.mensaje(ex));
                    }
                }
                return new Resultado(hechos, fallas);
            }, r -> {
                int hechos = r.hechos();
                List<String> fallas = r.fallas();
                d.cerrar();
                if (fallas.isEmpty()) {
                    a.avisos().exito("Conteo aplicado: " + Texto.plural(hechos, "ajuste registrado", "ajustes registrados") + ".");
                } else {
                    a.avisos().error(Texto.plural(hechos, "ajuste registrado", "ajustes registrados") + "; no se pudo: "
                            + String.join(" · ", fallas));
                }
                alGuardar.run();
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.separarBotones();
        d.agregarBoton("Guardar conteo", "mdi2c-check", aplicar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(escaner);
        d.vigilarCambios(documento);
        a.dialogos().mostrar(d);
    }
}
