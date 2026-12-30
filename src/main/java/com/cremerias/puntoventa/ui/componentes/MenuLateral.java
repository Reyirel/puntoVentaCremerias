package com.cremerias.puntoventa.ui.componentes;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Navegación lateral grafito, agrupada por tipo de trabajo. La opción activa se distingue por
 * fondo, una barra cobriza a la izquierda y texto en negrita (no solo por color). Se puede compactar
 * a solo íconos para dejar más espacio a las tablas.
 */
public class MenuLateral extends VBox {

    private record Opcion(String clave, String texto, String grupo, String icono, ToggleButton boton, Label nombre,
                          Label detalle, Label contador, Tooltip ayuda, javafx.scene.shape.Circle punto) {
    }

    /**
     * Sección a la que se puede saltar con «Ir a…» (Ctrl+K).
     *
     * @param palabras otras formas de llamar a lo que hay ahí, separadas con comas («roles, contraseñas»)
     */
    public record Destino(String clave, String texto, String grupo, String icono, String pendientes, String palabras,
                          Runnable ir) {
    }

    private final ToggleGroup grupo = new ToggleGroup();
    private final VBox opciones = new VBox();
    private final Map<String, Opcion> porClave = new LinkedHashMap<>();
    private final Map<Label, String> titulosGrupo = new LinkedHashMap<>();
    private final Map<String, String> palabras = new LinkedHashMap<>();
    private final List<Destino> atajos = new ArrayList<>();
    private java.util.function.Supplier<List<Destino>> registros = List::of;
    /** Los grupos que se pliegan, en orden: su encabezado, sus opciones y si está plegado. */
    private final Map<String, Grupo> grupos = new LinkedHashMap<>();
    private java.util.function.BiConsumer<String, Boolean> alPlegar = (g, p) -> { };

    private static final class Grupo {
        final String titulo;
        final Button encabezado;
        final FontIcon flecha = new FontIcon("mdi2c-chevron-down");
        final Label contador = new Label();
        final List<String> claves = new ArrayList<>();
        boolean plegado;

        Grupo(String titulo, Button encabezado) {
            this.titulo = titulo;
            this.encabezado = encabezado;
        }
    }
    private final ReadOnlyStringWrapper grupoActual = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper paginaActual = new ReadOnlyStringWrapper("");
    private final ScrollPane desplazable = new ScrollPane();
    private final BooleanProperty compacto = new SimpleBooleanProperty(false);
    private final VBox textosMarca;
    private final Button alternar = new Button();
    private final Button irA = new Button();
    private Runnable alBuscar;
    private final StackPane logo;
    private String grupoEnCurso = "";
    private static final Tooltip AYUDA_LOGO = new Tooltip("Mostrar los nombres del menú");

    public MenuLateral(String lugar) {
        getStyleClass().add("nav-lateral");

        logo = new StackPane(new FontIcon("mdi2c-cheese"));
        logo.getStyleClass().add("marca-icono");
        // Con el menú compacto, el logo lo vuelve a expandir.
        logo.setOnMouseClicked(e -> compacto.set(false));
        Label nombre = new Label("Cremería");
        nombre.getStyleClass().add("marca-nombre");
        Label sitio = new Label(lugar);
        sitio.getStyleClass().add("marca-lugar");
        textosMarca = new VBox(0, nombre, sitio);
        textosMarca.setAlignment(Pos.CENTER_LEFT);
        textosMarca.managedProperty().bind(textosMarca.visibleProperty());
        Region espacioMarca = new Region();
        HBox.setHgrow(espacioMarca, Priority.ALWAYS);
        espacioMarca.managedProperty().bind(textosMarca.visibleProperty());
        HBox marca = new HBox(10, logo, textosMarca, espacioMarca, alternar);
        marca.getStyleClass().add("nav-marca");

        opciones.getStyleClass().add("nav-contenido");
        desplazable.setContent(opciones);
        desplazable.getStyleClass().add("nav-scroll");
        desplazable.setFitToWidth(true);
        desplazable.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(desplazable, Priority.ALWAYS);

        alternar.getStyleClass().addAll("flat", "boton-icono", "nav-alternar");
        alternar.setOnAction(e -> compacto.set(!compacto.get()));
        alternar.managedProperty().bind(alternar.visibleProperty());

        // «Ir a…»: a la vista para que se sepa que existe el atajo Ctrl+K.
        Label textoIrA = new Label("Ir a…");
        textoIrA.getStyleClass().add("nav-ir-a-texto");
        textoIrA.managedProperty().bind(textoIrA.visibleProperty());
        Label teclaIrA = new Label("Ctrl K");
        teclaIrA.getStyleClass().addAll("kbd", "nav-ir-a-tecla");
        teclaIrA.managedProperty().bind(teclaIrA.visibleProperty());
        Region espacioIrA = new Region();
        HBox.setHgrow(espacioIrA, Priority.ALWAYS);
        espacioIrA.managedProperty().bind(textoIrA.visibleProperty());
        HBox contenidoIrA = new HBox(9, new FontIcon("mdi2m-magnify"), textoIrA, espacioIrA, teclaIrA);
        contenidoIrA.setAlignment(Pos.CENTER_LEFT);
        irA.setGraphic(contenidoIrA);
        irA.getStyleClass().add("nav-ir-a");
        irA.setMaxWidth(Double.MAX_VALUE);
        irA.setFocusTraversable(false);
        irA.setAccessibleText("Ir a una sección (Ctrl+K)");
        irA.setTooltip(new Tooltip("Ir a una sección escribiendo su nombre (Ctrl+K)"));
        irA.setOnAction(e -> {
            if (alBuscar != null) {
                alBuscar.run();
            }
        });
        irA.managedProperty().bind(irA.visibleProperty());
        irA.setVisible(false);
        contenidoIrA.prefWidthProperty().bind(irA.widthProperty().subtract(24));
        compacto.addListener((o, a, b) -> {
            textoIrA.setVisible(!b);
            teclaIrA.setVisible(!b);
        });

        VBox.setMargin(irA, new javafx.geometry.Insets(6, 10, 4, 10));
        getChildren().addAll(marca, irA, desplazable);

        grupo.selectedToggleProperty().addListener((o, antes, ahora) -> {
            if (ahora == null && antes != null) {
                antes.setSelected(true);
            }
        });
        compacto.addListener((o, a, b) -> aplicarCompacto());
        aplicarCompacto();
    }

    /** Título de un grupo de opciones (Almacén, Finanzas...); abierto, salvo que la persona lo pliegue. */
    public void grupo(String titulo) {
        grupo(titulo, false);
    }

    /**
     * Título de un grupo que se pliega con un clic; {@code plegadoAlInicio} es como empieza en una caja
     * donde nadie lo ha tocado (lo de configuración, que casi no se usa). Plegado, muestra la suma de
     * sus pendientes para que nada quede escondido.
     */
    public void grupo(String titulo, boolean plegadoAlInicio) {
        grupoEnCurso = titulo;
        Label l = new Label(titulo);
        l.getStyleClass().add("nav-grupo-texto");
        l.setMinWidth(0);
        titulosGrupo.put(l, titulo);
        Region espacio = new Region();
        HBox.setHgrow(espacio, Priority.ALWAYS);
        Button encabezado = new Button();
        Grupo g = new Grupo(titulo, encabezado);
        g.contador.getStyleClass().add("nav-contador");
        g.contador.managedProperty().bind(g.contador.visibleProperty());
        g.contador.setVisible(false);
        g.flecha.getStyleClass().add("nav-grupo-flecha");
        HBox fila = new HBox(6, l, espacio, g.contador, g.flecha);
        fila.setAlignment(Pos.CENTER_LEFT);
        encabezado.setGraphic(fila);
        encabezado.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        encabezado.getStyleClass().setAll("nav-grupo");
        encabezado.setMaxWidth(Double.MAX_VALUE);
        fila.prefWidthProperty().bind(encabezado.widthProperty().subtract(20));
        encabezado.setOnAction(e -> plegar(titulo, !g.plegado, true));
        g.plegado = plegadoAlInicio;
        grupos.put(titulo, g);
        opciones.getChildren().add(encabezado);
    }

    /** Los títulos de los grupos que se pliegan, en orden. */
    public List<String> grupos() {
        return List.copyOf(grupos.keySet());
    }

    /** Lo que se hace al plegar o abrir un grupo a mano (guardarlo para la próxima vez). */
    public void setAlPlegar(java.util.function.BiConsumer<String, Boolean> accion) {
        this.alPlegar = accion;
    }

    /** Pliega o abre un grupo; {@code aMano} avisa a {@link #setAlPlegar} para recordarlo. */
    public void plegar(String titulo, boolean plegado, boolean aMano) {
        Grupo g = grupos.get(titulo);
        if (g == null) {
            return;
        }
        g.plegado = plegado;
        aplicarGrupo(g);
        if (aMano) {
            alPlegar.accept(titulo, plegado);
        }
    }

    private void aplicarGrupo(Grupo g) {
        boolean c = compacto.get();
        boolean ocultas = g.plegado && !c;
        for (String clave : g.claves) {
            Opcion o = porClave.get(clave);
            // La pantalla abierta siempre se ve, aunque su grupo esté plegado.
            boolean ver = !ocultas || o.boton().isSelected();
            o.boton().setVisible(ver);
            o.boton().setManaged(ver);
        }
        g.flecha.setIconLiteral(g.plegado ? "mdi2c-chevron-right" : "mdi2c-chevron-down");
        g.encabezado.setAccessibleText(g.titulo + (g.plegado ? ", plegado" : ", abierto"));
        // Plegado dice qué hay adentro: así se encuentra algo sin tener que abrirlo.
        Tooltip ayudaGrupo = new Tooltip(g.plegado ? "Muestra: " + g.claves.stream()
                .map(clave -> porClave.get(clave).texto()).collect(java.util.stream.Collectors.joining(", "))
                : "Pliega «" + g.titulo + "»");
        ayudaGrupo.setWrapText(true);
        ayudaGrupo.setMaxWidth(320);
        g.encabezado.setTooltip(ayudaGrupo);
        int pendientes = 0;
        for (String clave : g.claves) {
            String t = porClave.get(clave).contador().getText();
            if (t != null && t.matches("\\d+")) {
                pendientes += Integer.parseInt(t);
            } else if (t != null && t.endsWith("+")) {
                pendientes += 100;
            }
        }
        g.contador.setText(pendientes > 99 ? "99+" : String.valueOf(pendientes));
        g.contador.setVisible(ocultas && pendientes > 0);
        g.flecha.setVisible(!c);
    }

    /** Opción del menú; la clave también es su id ({@code #nav-clave}) para pruebas y accesos. */
    public ToggleButton opcion(String clave, String texto, String icono, Runnable accion) {
        Region indicador = new Region();
        indicador.getStyleClass().add("nav-indicador");
        FontIcon ico = new FontIcon(icono);
        Label nombre = new Label(texto);
        nombre.getStyleClass().add("nav-texto");
        nombre.setMinWidth(0);
        Label detalle = new Label();
        detalle.getStyleClass().add("nav-detalle");
        detalle.managedProperty().bind(detalle.visibleProperty());
        detalle.setVisible(false);
        VBox textos = new VBox(0, nombre, detalle);
        textos.setAlignment(Pos.CENTER_LEFT);
        textos.setMinWidth(0);
        textos.managedProperty().bind(textos.visibleProperty());
        HBox.setHgrow(textos, Priority.ALWAYS);
        Label contador = new Label();
        contador.getStyleClass().add("nav-contador");
        contador.managedProperty().bind(contador.visibleProperty());
        contador.setVisible(false);
        contador.setMinWidth(Region.USE_PREF_SIZE);
        // Con el menú compacto el número no cabe: un punto sobre el ícono avisa que hay pendientes.
        javafx.scene.shape.Circle punto = new javafx.scene.shape.Circle(4);
        punto.getStyleClass().add("nav-punto");
        punto.setVisible(false);
        StackPane conPunto = new StackPane(ico, punto);
        conPunto.setMaxHeight(Region.USE_PREF_SIZE); // si no, el punto quedaba entre dos opciones
        StackPane.setAlignment(punto, Pos.TOP_RIGHT);
        punto.setTranslateX(4);
        punto.setTranslateY(-3);
        HBox fila = new HBox(9, indicador, conPunto, textos, contador);
        fila.setAlignment(Pos.CENTER_LEFT);

        ToggleButton boton = new ToggleButton(null, fila);
        boton.setId("nav-" + clave);
        boton.getStyleClass().setAll("nav-opcion");
        boton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        boton.setMaxWidth(Double.MAX_VALUE);
        boton.setToggleGroup(grupo);
        boton.setAccessibleText(texto);
        fila.prefWidthProperty().bind(boton.widthProperty().subtract(8));
        Tooltip ayuda = new Tooltip(QueHace.pantalla(clave, texto));
        ayuda.setWrapText(true);
        ayuda.setMaxWidth(320);
        boton.setOnAction(e -> accion.run());
        opciones.getChildren().add(boton);
        porClave.put(clave, new Opcion(clave, texto, grupoEnCurso, icono, boton, nombre, detalle, contador, ayuda, punto));
        Grupo g = grupos.get(grupoEnCurso);
        if (g != null) {
            g.claves.add(clave);
        }
        boton.selectedProperty().addListener((obs, antes, ahora) -> {
            Grupo suyo = grupos.get(porClave.get(clave).grupo());
            if (suyo != null) {
                aplicarGrupo(suyo);
            }
        });
        aplicarCompacto();
        return boton;
    }

    /** Ícono de la pantalla abierta: el encabezado de la página lo muestra en su cuadro naranja. */
    private static final javafx.beans.property.StringProperty ICONO_ACTUAL =
            new javafx.beans.property.SimpleStringProperty();

    public static javafx.beans.property.ReadOnlyStringProperty iconoActualProperty() {
        return ICONO_ACTUAL;
    }

    /** Marca la opción como activa y actualiza la ruta de la barra superior. */
    public void seleccionar(String clave) {
        Opcion o = porClave.get(clave);
        if (o == null) {
            return;
        }
        o.boton().setSelected(true);
        ICONO_ACTUAL.set(o.icono());
        grupoActual.set(o.grupo());
        paginaActual.set(o.texto());
        // Su grupo se acaba de abrir: se espera a que las opciones tomen su lugar.
        javafx.application.Platform.runLater(() -> traerALaVista(o.boton()));
    }

    /** La opción abierta siempre se ve, aunque el menú sea más alto que la ventana. */
    private void traerALaVista(ToggleButton boton) {
        opciones.applyCss();
        opciones.layout();
        double alto = desplazable.getViewportBounds().getHeight();
        double sobra = opciones.getHeight() - alto;
        if (sobra <= 1 || !boton.isVisible()) {
            return;
        }
        double desde = desplazable.getVvalue() * sobra;
        double arriba = boton.getBoundsInParent().getMinY();
        double abajo = boton.getBoundsInParent().getMaxY() + 8;
        if (arriba < desde) {
            desplazable.setVvalue(arriba / sobra);
        } else if (abajo > desde + alto) {
            desplazable.setVvalue(Math.min(1, (abajo - alto) / sobra));
        }
    }

    /** Otras palabras con las que «Ir a…» encuentra esta sección, separadas con comas; en el menú no se ven. */
    public void setPalabras(String clave, String otrasPalabras) {
        palabras.put(clave, otrasPalabras);
    }

    /** Algo que se hace dentro de una sección y a lo que «Ir a…» lleva directo («Nuevo usuario»); en el menú no se ve. */
    public void atajo(String clave, String texto, Runnable accion) {
        atajo(clave, texto, "", accion);
    }

    public void atajo(String clave, String texto, String otrasPalabras, Runnable accion) {
        Opcion o = porClave.get(clave);
        atajos.add(new Destino(clave, texto, o.texto(), o.icono(), "", otrasPalabras, accion));
    }

    /** Número de pendientes junto a la opción (0 lo oculta). */
    public void setContador(String clave, int n) {
        Opcion o = porClave.get(clave);
        if (o == null) {
            return;
        }
        o.contador().setText(n > 99 ? "99+" : String.valueOf(n));
        o.contador().setVisible(n > 0 && !compacto.get());
        o.punto().setVisible(n > 0 && compacto.get());
        String accesible = o.texto() + (n > 0 ? ", " + n + " pendientes" : "");
        o.boton().setAccessibleText(accesible);
        String ayuda = QueHace.pantalla(clave, o.texto());
        o.ayuda().setText(n > 0 ? ayuda.replaceFirst("(?s)^[^\\n]*", "$0 (" + n + ")") : ayuda);
        Grupo g = grupos.get(o.grupo());
        if (g != null) {
            aplicarGrupo(g);
        }
    }

    /** Segunda línea de una opción ("2 en su mínimo"); {@code alerta} la resalta. */
    public void setDetalle(String clave, String texto, boolean alerta) {
        Opcion o = porClave.get(clave);
        if (o == null) {
            return;
        }
        o.detalle().setText(texto == null ? "" : texto);
        o.detalle().setVisible(texto != null && !texto.isBlank() && !compacto.get());
        o.detalle().getStyleClass().remove("nav-alerta");
        if (alerta) {
            o.detalle().getStyleClass().add("nav-alerta");
        }
        altoSegunDetalle(o);
    }

    /** Con segunda línea la opción es más alta (por clase CSS: la hoja de estilos manda sobre el código). */
    private void altoSegunDetalle(Opcion o) {
        boolean dosLineas = o.detalle().isVisible();
        o.boton().getStyleClass().remove("con-detalle");
        if (dosLineas) {
            o.boton().getStyleClass().add("con-detalle");
        }
    }

    /** Las secciones del menú, en orden, con sus pendientes (ir() equivale a hacer clic) y, al final, los atajos. */
    public List<Destino> destinos() {
        return Stream.concat(porClave.values().stream()
                .map(o -> new Destino(o.clave(), o.texto(), o.grupo(), o.icono(),
                        o.contador().isVisible() || o.punto().isVisible() ? o.contador().getText() : "",
                        palabras.getOrDefault(o.clave(), ""), o.boton()::fire)), atajos.stream())
                .toList();
    }

    /**
     * Lo que «Ir a…» encuentra además de las secciones: productos, personas, sucursales… Se pide en segundo
     * plano cada vez que se abre, así siempre está al día.
     */
    public void setRegistros(java.util.function.Supplier<List<Destino>> registros) {
        this.registros = registros;
    }

    public java.util.function.Supplier<List<Destino>> registros() {
        return registros;
    }

    /** Muestra el botón «Ir a…» (y lo que hace al pulsarlo). */
    public void setAlBuscar(Runnable accion) {
        this.alBuscar = accion;
        irA.setVisible(accion != null);
    }

    public ReadOnlyStringProperty grupoActualProperty() {
        return grupoActual.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty paginaActualProperty() {
        return paginaActual.getReadOnlyProperty();
    }

    public BooleanProperty compactoProperty() {
        return compacto;
    }

    private void aplicarCompacto() {
        boolean c = compacto.get();
        getStyleClass().remove("compacta");
        if (c) {
            getStyleClass().add("compacta");
        }
        textosMarca.setVisible(!c);
        alternar.setVisible(!c);
        logo.setCursor(c ? javafx.scene.Cursor.HAND : javafx.scene.Cursor.DEFAULT);
        if (c) {
            Tooltip.install(logo, AYUDA_LOGO);
        } else {
            Tooltip.uninstall(logo, AYUDA_LOGO);
        }
        for (Opcion o : porClave.values()) {
            o.nombre().getParent().setVisible(!c);
            boolean hay = !o.contador().getText().isBlank() && !"0".equals(o.contador().getText());
            o.contador().setVisible(hay && !c);
            o.punto().setVisible(hay && c);
            o.contador().getStyleClass().remove("neutro");
            o.boton().setTooltip(o.ayuda());
            o.detalle().setVisible(!c && !o.detalle().getText().isBlank());
            altoSegunDetalle(o);
        }
        titulosGrupo.forEach((l, t) -> l.setText(c ? "" : t));
        grupos.values().forEach(this::aplicarGrupo);
        alternar.setGraphic(new FontIcon("mdi2d-dock-left"));
        alternar.setAccessibleText("Contraer menú");
        alternar.setTooltip(new Tooltip("Dejar solo los íconos del menú"));
    }
}
