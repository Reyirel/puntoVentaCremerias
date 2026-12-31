package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.util.Dinero;
import atlantafx.base.controls.CustomTextField;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Captura la cantidad de un producto. A granel se puede indicar el peso (kg)
 * o el importe que pide el cliente ("dame $50 de queso").
 */
final class DialogoCantidad {

    private DialogoCantidad() {
    }

    static void mostrar(Dialogos dialogos, Producto producto, BigDecimal actual, Consumer<BigDecimal> alAceptar) {
        boolean granel = producto.unidad() == Unidad.KG;
        String precio = Dinero.formatear(producto.precioCentavos()) + " por " + producto.seCobraPor();
        Dialogo d = new Dialogo(producto.nombre(), precio, granel ? "mdi2s-scale-balance" : "mdi2p-package-variant-closed",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(500);

        CustomTextField campo = new CustomTextField();
        campo.getStyleClass().addAll("campo-dinero", "campo-cantidad");
        Label sufijo = new Label(granel ? "kg" : producto.cuantos(BigDecimal.TWO).substring(2));
        sufijo.getStyleClass().add("campo-dinero-signo");
        campo.setRight(sufijo);
        campo.setAccessibleText(granel ? "Peso en kilos, o en gramos sin punto" : "Cantidad");
        campo.setPromptText(granel ? "0.250 o 250" : "");
        Campos.soloNumeros(campo, granel ? 3 : 0);
        if (actual != null) {
            campo.setText(producto.unidad().normalizar(actual).toPlainString());
        }

        Label vistaPrevia = new Label();
        vistaPrevia.getStyleClass().add("cantidad-vista-previa");
        Label error = new Label();
        error.getStyleClass().add("texto-error");
        error.managedProperty().bind(error.visibleProperty());
        error.setWrapText(true);
        error.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        error.setVisible(false);

        ToggleGroup modo = new ToggleGroup();
        ToggleButton porPeso = new ToggleButton("En kilos", new FontIcon("mdi2w-weight-kilogram"));
        ToggleButton porImporte = new ToggleButton("En pesos", new FontIcon("mdi2c-currency-usd"));
        porPeso.getStyleClass().addAll("left-pill", "tipo-movimiento"); // el naranja fuerte es solo de «Agregar»
        porImporte.getStyleClass().addAll("right-pill", "tipo-movimiento");
        porPeso.setToggleGroup(modo);
        porImporte.setToggleGroup(modo);
        porPeso.setSelected(true);
        porPeso.setFocusTraversable(false);
        porImporte.setFocusTraversable(false);

        HBox rapidos = new HBox(8);
        // Al agregar, el botón rápido ya dice todo: agrega de una vez. Al corregir solo llena el campo.
        Runnable[] alElegir = {() -> { }};
        Runnable llenarRapidos = () -> {
            rapidos.getChildren().clear();
            if (!granel) {
                for (int n : new int[]{1, 2, 3, 5, 10, 12}) {
                    rapidos.getChildren().add(chip(String.valueOf(n), () -> campo.setText(String.valueOf(n)), campo, alElegir));
                }
            } else if (porPeso.isSelected()) {
                String[][] pesos = {{"¼ kg", "0.250"}, {"½ kg", "0.500"}, {"¾ kg", "0.750"}, {"1 kg", "1"}, {"2 kg", "2"}};
                for (String[] p : pesos) {
                    rapidos.getChildren().add(chip(p[0], () -> campo.setText(p[1]), campo, alElegir));
                }
            } else {
                for (int pesos : new int[]{20, 50, 100, 150, 200}) {
                    rapidos.getChildren().add(chip("$" + pesos, () -> campo.setText(String.valueOf(pesos)), campo, alElegir));
                }
            }
        };

        // Cantidad resultante según el modo.
        java.util.function.Supplier<Optional<BigDecimal>> cantidad = () -> {
            String texto = campo.getText();
            if (texto == null || texto.isBlank() || texto.equals(".")) {
                return Optional.empty();
            }
            BigDecimal valor = new BigDecimal(texto);
            if (granel && porPeso.isSelected() && sonGramos(texto)) {
                valor = valor.movePointLeft(3);
            }
            if (granel && porImporte.isSelected()) {
                if (producto.precioCentavos() == 0) {
                    return Optional.empty();
                }
                valor = pesoPorImporte(producto, Dinero.aCentavos(valor));
            }
            valor = producto.unidad().normalizar(valor);
            return valor.signum() > 0 ? Optional.of(valor) : Optional.empty();
        };

        Runnable actualizar = () -> {
            error.setVisible(false);
            if (granel && porPeso.isSelected()) {
                sufijo.setText(sonGramos(campo.getText()) ? "g" : "kg");
            }
            vistaPrevia.setText(cantidad.get()
                    .map(c -> producto.cuantos(c) + enGramos(producto, c) + "  ·  "
                            + Dinero.formatear(seCobra(producto, c)))
                    .orElse(" "));
        };
        campo.textProperty().addListener((o, a, b) -> actualizar.run());
        modo.selectedToggleProperty().addListener((o, antes, ahora) -> {
            if (ahora == null) {
                antes.setSelected(true);
                return;
            }
            sufijo.setText(porPeso.isSelected() ? "kg" : "pesos");
            campo.setAccessibleText(porPeso.isSelected() ? "Peso en kilos, o en gramos sin punto" : "Importe en pesos");
            campo.setPromptText(porPeso.isSelected() ? "0.250 o 250" : "");
            Campos.soloNumeros(campo, porPeso.isSelected() ? 3 : 2);
            campo.clear();
            llenarRapidos.run();
            campo.requestFocus();
        });
        llenarRapidos.run();
        actualizar.run();

        VBox contenido = new VBox(12);
        if (granel) {
            contenido.getChildren().add(new HBox(porPeso, porImporte));
        } else {
            Button menos = boton("mdi2m-minus", "Una menos", () -> ajustar(campo, -1));
            Button mas = boton("mdi2p-plus", "Una más", () -> ajustar(campo, 1));
            HBox.setHgrow(campo, Priority.ALWAYS);
            campo.setMaxWidth(Double.MAX_VALUE);
            HBox fila = new HBox(8, menos, campo, mas);
            contenido.getChildren().addAll(fila, vistaPrevia, error, rapidos);
            d.setContenido(contenido);
        }
        if (granel) {
            contenido.getChildren().addAll(campo, vistaPrevia, error, rapidos);
            d.setContenido(contenido);
        }

        // En lo demás del sistema el peso va en gramos: «250» aquí casi siempre quiso decir 250 g.
        String[] confirmado = {null};
        Runnable aceptar = () -> {
            // Pasaron otro producto por el lector con esta ventana abierta: eran 750,123 kg de queso.
            if (pareceCodigo(campo.getText())) {
                campo.clear();
                error.setText("Eso es un código, no una cantidad. Termina con " + producto.nombre()
                        + " y luego pasa el otro producto.");
                error.setVisible(true);
                campo.requestFocus();
                return;
            }
            Optional<BigDecimal> valor = cantidad.get();
            if (valor.isEmpty()) {
                error.setText(granel ? "Escribe cuánto quiere, más de cero." : "Escribe una cantidad mayor a cero.");
                error.setVisible(true);
                campo.requestFocus();
                return;
            }
            if (granel && porPeso.isSelected() && !sonGramos(campo.getText())
                    && valor.get().compareTo(BigDecimal.valueOf(50)) >= 0
                    && !campo.getText().equals(confirmado[0])) {
                confirmado[0] = campo.getText();
                BigDecimal enKilos = producto.unidad().normalizar(valor.get().movePointLeft(3));
                String escrito = valor.get().stripTrailingZeros().toPlainString();
                campo.setText(enKilos.stripTrailingZeros().toPlainString());
                error.setText("Lo tomé como " + escrito + " gramos (" + Dinero.formatear(seCobra(producto, enKilos))
                        + "). Acepta para agregarlo. Si de verdad son " + escrito + " kilos, escríbelo otra vez.");
                error.setVisible(true);
                campo.requestFocus();
                campo.selectAll();
                return;
            }
            d.cerrar();
            alAceptar.accept(valor.get());
        };
        if (actual == null) {
            alElegir[0] = aceptar;
        }
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        d.agregarBoton(actual == null ? "Agregar" : "Cambiar", "mdi2c-check", aceptar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(aceptar);
        d.setFocoInicial(campo);
        dialogos.mostrar(d);
    }

    /** Siete cifras o más antes del punto: nadie vende eso, es el lector de códigos. */
    static boolean pareceCodigo(String texto) {
        return texto != null && texto.strip().matches("[\\d,]{7,}(\\.\\d*)?");
    }

    /**
     * «250» sin punto son 250 gramos, como en el resto del sistema: nadie se lleva cien kilos de queso del mostrador.
     * Entre 50 y 99 no se sabe, y ahí se pregunta.
     */
    static boolean sonGramos(String texto) {
        return texto != null && texto.strip().matches("[1-9]\\d{2,3}|[1-4]\\d{4}");
    }

    /** «0.250 kg = 250 g»: la báscula y la gente hablan en gramos. De un kilo en adelante no hace falta. */
    static String enGramos(Producto producto, BigDecimal cantidad) {
        return producto.unidad() == com.cremerias.puntoventa.model.Unidad.KG && cantidad.compareTo(BigDecimal.ONE) < 0
                ? " = " + cantidad.movePointRight(3).stripTrailingZeros().toPlainString() + " g" : "";
    }

    /** Lo que se va a cobrar de verdad, con su promoción o mayoreo. */
    static long seCobra(Producto producto, BigDecimal cantidad) {
        var venta = new com.cremerias.puntoventa.model.Carrito();
        venta.agregar(producto, cantidad);
        return venta.total();
    }

    /** Cuánto peso se da por ese dinero, al precio que de verdad se cobra. Nunca de más: con su billete de $50 tiene que alcanzar. */
    static BigDecimal pesoPorImporte(Producto producto, long centavos) {
        BigDecimal peso = BigDecimal.valueOf(centavos)
                .divide(BigDecimal.valueOf(producto.precioCentavos()), 3, RoundingMode.DOWN);
        for (int i = 0; i < 3 && peso.signum() > 0; i++) {
            long cobro = seCobra(producto, peso);
            if (cobro <= 0 || cobro == centavos) {
                break;
            }
            peso = peso.multiply(BigDecimal.valueOf(centavos)).divide(BigDecimal.valueOf(cobro), 3, RoundingMode.DOWN);
        }
        return peso;
    }

    private static void ajustar(CustomTextField campo, int delta) {
        int actual = campo.getText().isBlank() ? 0 : Integer.parseInt(campo.getText());
        campo.setText(String.valueOf(Math.max(1, actual + delta)));
        campo.requestFocus();
        campo.end();
    }

    private static Button boton(String icono, String nombre, Runnable accion) {
        Button b = new Button(null, new FontIcon(icono));
        b.setAccessibleText(nombre);
        b.getStyleClass().addAll("button-icon", "boton-cantidad-grande");
        b.setFocusTraversable(false);
        b.setOnAction(e -> accion.run());
        return b;
    }

    private static Button chip(String texto, Runnable accion, CustomTextField campo, Runnable[] alElegir) {
        Button b = new Button(texto);
        b.getStyleClass().add("chip-rapido");
        b.setFocusTraversable(false);
        b.setOnAction(e -> {
            accion.run();
            campo.requestFocus();
            campo.end();
            alElegir[0].run();
        });
        return b;
    }
}
