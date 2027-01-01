package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.MedidaEnNombre;
import com.cremerias.puntoventa.util.MermaGramos;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Las presentaciones de un producto en su formulario: cada forma de venderlo, cuánto trae y su código de
 * barras. Solo salen las columnas que hacen falta: con una sola presentación no hay cuál elegir como
 * principal ni cuál quitar, y la merma solo sale si el producto está «Sujeto a merma».
 */
final class PresentacionesProducto {

    private static final String GRANEL = "A granel";
    private static final String PIEZA = "Por pieza";

    /** Renglón editable de una presentación. */
    private static final class Fila {
        String id;
        final TextField nombre = new TextField();
        final ComboBox<String> tipo = new ComboBox<>();
        final TextField contenido = new TextField();
        final UnidadCaptura unidad = new UnidadCaptura(contenido, null);
        final TextField codigo = new TextField();
        /** Gramos que se pierden de lo que trae (a granel, de cada kilo). */
        final TextField merma = new TextField();
        final Label unidadMerma = new Label();
        /** Como estaba guardada y como se mostró: si nadie la cambia, se guarda idéntica. */
        BigDecimal mermaGuardada = BigDecimal.ZERO;
        String mermaMostrada = "";
        BigDecimal contenidoGuardado;
        final RadioButton principal = new RadioButton();
        final CheckBox activa = new CheckBox();
        final Button quitar = new Button(null, new FontIcon("mdi2t-trash-can-outline"));
        /** Lo último que se puso solo en «¿Cuánto trae?»; lo que se escribe a mano se respeta. */
        String automatico;
        /** La que nace con el producto («Pieza» o «Kilo»); de esa ya se sabe cuánto trae. */
        boolean basica;

        boolean granel() {
            return GRANEL.equals(tipo.getValue());
        }
    }

    private static final BigDecimal GRAMOS_POR_KILO = BigDecimal.valueOf(1000);

    private final Runnable alCambiar;
    private final Supplier<BigDecimal> pesoPieza;
    private final ToggleGroup principales = new ToggleGroup();
    private final List<Fila> filas = new ArrayList<>();
    private final List<String> eliminadas = new ArrayList<>();
    private final GridPane grid = new GridPane(10, 8);
    private final Label ayuda = Ui.texto("", "campo-ayuda");
    private final Button agregar = Ui.boton("", "mdi2p-plus", "small");
    private final BooleanProperty conMerma = new SimpleBooleanProperty();
    private final VBox nodo;
    private Unidad unidad;

    /**
     * @param pesoPieza gramos de una pieza (null si aún no se escribe): con él se calcula la merma de lo que va por pieza
     * @param alCambiar al agregar o quitar una presentación
     */
    PresentacionesProducto(Unidad unidad, Supplier<BigDecimal> pesoPieza, Runnable alCambiar) {
        this.unidad = unidad;
        this.pesoPieza = pesoPieza;
        this.alCambiar = alCambiar;
        grid.getStyleClass().add("grid-presentaciones");
        agregar.setOnAction(e -> {
            nueva();
            dibujar();
            alCambiar.run();
            filas.getLast().nombre.requestFocus();
        });
        conMerma.addListener((o, x, y) -> dibujar());
        nodo = Formulario.seccionSeparada("Presentaciones", null, ayuda, grid, agregar);
    }

    VBox nodo() {
        return nodo;
    }

    /** Si alguna pierde algo al prepararse (ej. queso rallado): muestra en cada una cuántos gramos. */
    BooleanProperty conMermaProperty() {
        return conMerma;
    }

    /** Producto nuevo: nace con «Pieza» o «Kilo», que es como se vende la mayoría. */
    void empezar(String codigoBarras) {
        Fila f = nueva();
        f.principal.setSelected(true);
        ponerBasica(f);
        if (codigoBarras != null) {
            f.codigo.setText(codigoBarras.strip());
        }
        dibujar();
    }

    /** @param copia las toma para otro producto: sin códigos de barras (son únicos) y solo las que se usan */
    void cargar(List<Presentacion> presentaciones, boolean copia) {
        for (Presentacion p : presentaciones) {
            if (copia && !p.activo()) {
                continue;
            }
            Fila f = nueva();
            f.id = copia ? null : p.id();
            f.nombre.setText(p.nombre());
            f.tipo.setValue(p.granel() ? GRANEL : PIEZA);
            f.contenido.setText(Cantidades.aCaptura(unidad, p.factor()));
            if (!copia) {
                f.automatico = null; // ya se vende así: cambiarle el nombre no cambia lo que trae
            }
            f.codigo.setText(copia || p.codigoBarras() == null ? "" : p.codigoBarras());
            f.mermaGuardada = p.mermaPct();
            f.contenidoGuardado = gramosQueTrae(f);
            BigDecimal pierde = MermaGramos.aGramos(p.mermaPct(), f.contenidoGuardado);
            f.mermaMostrada = pierde.signum() == 0 ? "" : pierde.toPlainString();
            f.merma.setText(f.mermaMostrada);
            f.principal.setSelected(p.principal());
            f.activa.setSelected(p.activo());
        }
        if (filas.isEmpty()) {
            empezar(null);
            return;
        }
        asegurarPrincipal();
        conMerma.set(presentaciones.stream().anyMatch(p -> p.mermaPct().signum() > 0));
        dibujar();
    }

    void setUnidad(Unidad nueva) {
        String antes = unidad == Unidad.KG ? "Kilo" : "Pieza";
        unidad = nueva;
        for (Fila f : filas) {
            configurar(f);
            // La que se puso sola cambia con la unidad; si no, quedaría una «Pieza» de 1 g (al pasar a
            // kilo) o un «Kilo» de 1000 piezas (al pasar a pieza).
            if (antes.equals(f.nombre.getText().strip())) {
                ponerBasica(f);
            } else {
                tomarDelNombre(f);
            }
        }
        dibujar();
    }

    /** Como quedaron escritas; el servicio revisa que estén completas. */
    List<Presentacion> valor(String productoId) {
        return filas.stream().map(f -> new Presentacion(f.id, productoId, f.nombre.getText(), f.granel(),
                f.granel() ? BigDecimal.ONE : Cantidades.desdeCaptura(unidad, f.contenido.getText()).orElse(null),
                f.codigo.getText(), f.principal.isSelected(), f.activa.isSelected(),
                conMerma.get() ? merma(f) : BigDecimal.ZERO)).toList();
    }

    /** Las que ya existían y se quitaron. */
    List<String> eliminadas() {
        return List.copyOf(eliminadas);
    }

    /**
     * Un código leído con el cursor en un número: es el de la presentación donde está el cursor o, si solo a una le
     * falta, el de esa.
     *
     * @return si se anotó
     */
    boolean leer(String codigo) {
        List<Fila> sinCodigo = filas.stream().filter(f -> f.codigo.getText().isBlank()).toList();
        Fila f = sinCodigo.stream().filter(x -> x.contenido.isFocused() || x.merma.isFocused()).findFirst()
                .orElse(sinCodigo.size() == 1 ? sinCodigo.getFirst() : null);
        if (f == null || filas.stream().anyMatch(x -> codigo.equals(x.codigo.getText().strip()))) {
            return false;
        }
        f.codigo.setText(codigo);
        f.codigo.requestFocus();
        f.codigo.end();
        return true;
    }

    // ------------------------------------------------------------------ renglones

    private Fila nueva() {
        Fila f = new Fila();
        f.principal.setToggleGroup(principales);
        f.principal.setAccessibleText("Presentación principal");
        f.nombre.setAccessibleText("Nombre de la presentación");
        f.nombre.setPrefColumnCount(12);
        f.contenido.setPrefColumnCount(6);
        f.contenido.setAlignment(Pos.CENTER_RIGHT);
        f.contenido.setAccessibleText("Cuánto trae la presentación");
        Campos.soloNumeros(f.contenido, 0);
        f.codigo.setPromptText("Opcional");
        f.codigo.setAccessibleText("Código de barras de la presentación");
        f.codigo.setPrefColumnCount(13);
        f.merma.setPromptText("0");
        f.merma.setPrefColumnCount(4);
        f.merma.setAlignment(Pos.CENTER_RIGHT);
        f.merma.setAccessibleText("Merma al preparar, en gramos");
        Campos.soloNumeros(f.merma, 1);
        f.merma.textProperty().addListener((o, x, y) -> {
            if (f.merma.isFocused()) {
                alCambiar.run();
            }
        });
        f.unidadMerma.getStyleClass().add("unidad-campo");
        f.unidadMerma.setMinWidth(Region.USE_PREF_SIZE);
        f.tipo.setPrefWidth(140);
        f.tipo.setMinWidth(140);
        f.tipo.setAccessibleText("Cómo se vende la presentación");
        f.activa.setSelected(true);
        f.activa.setAccessibleText("Presentación activa");
        f.quitar.getStyleClass().addAll("flat", "boton-icono", "danger");
        f.quitar.setAccessibleText("Quitar presentación");
        f.quitar.setTooltip(new Tooltip("Quitar presentación"));
        f.quitar.setOnAction(e -> {
            filas.remove(f);
            if (f.id != null) {
                eliminadas.add(f.id);
            }
            f.principal.setToggleGroup(null);
            asegurarPrincipal();
            dibujar();
            alCambiar.run();
        });
        f.tipo.valueProperty().addListener((o, x, t) -> {
            f.contenido.setDisable(f.granel());
            f.unidadMerma.setText(f.granel() ? "g por kilo" : "g");
            if (f.granel()) {
                f.contenido.setText("1000");
            }
        });
        f.nombre.textProperty().addListener((o, x, y) -> tomarDelNombre(f));
        configurar(f);
        filas.add(f);
        return f;
    }

    /** «Caja 12 pzas» trae 12 y «Barra de 400 g», 400: no se escribe dos veces. */
    private void tomarDelNombre(Fila f) {
        String actual = f.contenido.getText();
        if (f.granel() || !(actual == null || actual.isBlank() || actual.equals(f.automatico))) {
            return;
        }
        f.automatico = (unidad == Unidad.KG ? MedidaEnNombre.gramos(f.nombre.getText())
                : MedidaEnNombre.piezas(f.nombre.getText())).filter(n -> n.stripTrailingZeros().scale() <= 0)
                .map(BigDecimal::toPlainString).orElse(f.basica && unidad == Unidad.PZA ? "1" : "");
        f.contenido.setText(f.automatico);
    }

    /** Las opciones de venta según la unidad del producto: a granel solo se vende lo que va por kilo. */
    private void configurar(Fila f) {
        f.unidad.setUnidad(unidad);
        f.nombre.setPromptText(unidad == Unidad.KG ? "Ej. Barra de 400 g" : "Ej. Caja 12 pzas");
        String elegido = f.tipo.getValue();
        f.tipo.getItems().setAll(unidad == Unidad.KG ? List.of(GRANEL, PIEZA) : List.of(PIEZA));
        f.tipo.setValue(unidad == Unidad.KG && elegido != null ? elegido : PIEZA);
    }

    private void ponerBasica(Fila f) {
        boolean kilo = unidad == Unidad.KG;
        f.basica = true;
        f.automatico = kilo ? "" : "1";
        f.nombre.setText(kilo ? "Kilo" : "Pieza");
        f.tipo.setValue(kilo ? GRANEL : PIEZA);
        f.contenido.setText(kilo ? "1000" : "1");
    }

    private void asegurarPrincipal() {
        if (!filas.isEmpty() && filas.stream().noneMatch(f -> f.principal.isSelected())) {
            filas.getFirst().principal.setSelected(true);
        }
    }

    /** Pone el cursor donde se escribe cuánto se pierde: está arriba y no se veía dónde llenarlo. */
    void irAMerma() {
        filas.getFirst().merma.requestFocus();
    }

    /** Alguna presentación ya dice cuánto se pierde. */
    boolean diceMerma() {
        return filas.stream().anyMatch(f -> merma(f).signum() > 0);
    }

    private void dibujar() {
        boolean varias = filas.size() > 1;
        boolean kilo = unidad == Unidad.KG;
        boolean conActiva = varias || filas.stream().anyMatch(f -> !f.activa.isSelected());
        ayuda.setText(kilo ? "A granel se pesa en la caja. Si también lo vendes en piezas de peso fijo, agrégalas y di "
                + "cuántos gramos trae cada una."
                : "Cada forma de venderlo, con su código de barras. Si también lo vendes por caja o paquete, agrégalo y "
                + "di cuántas piezas trae.");
        agregar.setText(kilo ? "Agregar presentación (barra, bolsa…)" : "Agregar presentación (caja, paquete…)");
        grid.getChildren().clear();
        List<String> titulos = new ArrayList<>();
        if (varias) {
            titulos.add("Principal");
        }
        titulos.add("Nombre");
        if (kilo) {
            titulos.add("Se vende");
        }
        titulos.add("¿Cuánto trae?");
        if (conMerma.get()) {
            titulos.add("¿Cuánto se pierde?");
        }
        titulos.add("Código de barras");
        if (conActiva) {
            titulos.add("Activa");
        }
        for (int i = 0; i < titulos.size(); i++) {
            Label l = new Label(titulos.get(i));
            l.getStyleClass().add("grid-surtido-encabezado");
            l.setMinWidth(Region.USE_PREF_SIZE);
            if ("Principal".equals(titulos.get(i))) {
                l.setTooltip(new Tooltip("La que se propone primero al comprar y al surtir, y la que da el precio en las listas"));
            }
            grid.add(l, i, 0);
        }
        int r = 1;
        for (Fila f : filas) {
            List<Node> celdas = new ArrayList<>();
            if (varias) {
                celdas.add(f.principal);
            }
            celdas.add(f.nombre);
            if (kilo) {
                celdas.add(f.tipo);
            }
            celdas.add(Formulario.conUnidad(f.contenido, f.unidad));
            if (conMerma.get()) {
                HBox pierde = new HBox(8, f.merma, f.unidadMerma);
                pierde.setAlignment(Pos.CENTER_LEFT);
                celdas.add(pierde);
            }
            celdas.add(f.codigo);
            if (conActiva) {
                celdas.add(f.activa);
            }
            if (varias) {
                celdas.add(f.quitar);
            }
            grid.addRow(r++, celdas.toArray(Node[]::new));
            GridPane.setHgrow(f.nombre, Priority.ALWAYS);
            GridPane.setHgrow(f.codigo, Priority.ALWAYS);
        }
    }

    /** Gramos que trae la presentación; a granel, los de un kilo. Null si todavía no se sabe. */
    private BigDecimal gramosQueTrae(Fila f) {
        if (f.granel()) {
            return GRAMOS_POR_KILO;
        }
        BigDecimal cadaUnidad = unidad == Unidad.KG ? GRAMOS_POR_KILO : pesoPieza.get();
        return cadaUnidad == null ? null : Cantidades.desdeCaptura(unidad, f.contenido.getText())
                .map(cadaUnidad::multiply).orElse(null);
    }

    /** La merma escrita en gramos, como se guarda (el servicio revisa que no sea más de lo que trae). */
    private BigDecimal merma(Fila f) {
        BigDecimal contenido = gramosQueTrae(f);
        boolean igual = f.merma.getText() != null && f.merma.getText().strip().equals(f.mermaMostrada)
                && (contenido == null ? f.contenidoGuardado == null
                : f.contenidoGuardado != null && contenido.compareTo(f.contenidoGuardado) == 0);
        return igual ? f.mermaGuardada : MermaGramos.aPorcentaje(numero(f.merma.getText()), contenido);
    }

    /** Número capturado; vacío o inválido = 0. */
    private static BigDecimal numero(String texto) {
        if (texto == null || texto.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(texto.strip());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
