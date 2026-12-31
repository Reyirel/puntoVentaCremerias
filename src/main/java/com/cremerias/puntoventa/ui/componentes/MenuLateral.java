package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.css.PseudoClass;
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
 * Navegación lateral. Lo de todos los días está siempre a la vista bajo títulos cortos; lo demás se guarda en una
 * opción que se abre («Más opciones»). La pantalla abierta lleva una marca que se desliza de una opción a otra, además
 * del texto en negrita (no solo color). Se puede compactar a solo íconos para dejar más espacio a las tablas.
 */
public class MenuLateral extends VBox {

    private record Opcion(String clave, String texto, String grupo, String icono, ToggleButton boton, Label nombre,
                          Label detalle, Label contador, Tooltip ayuda, javafx.scene.shape.Circle punto, int[] pendientes) {
        /** «Cortes de caja» no cabe bajo el dibujo: queda «Cortes». */
        String corto() {
            return texto.contains(" ") ? texto.substring(0, texto.indexOf(' ')) : texto;
        }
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
    /** La marca se acomoda junto con las opciones: así nunca se queda atrás cuando algo se abre o cambia de tamaño. */
    private final VBox opciones = new VBox() {
        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            // Lo guardado se acomoda ya: si no, la opción recién destapada aún no tiene su lugar y la marca no salía.
            guardados.values().forEach(g -> g.cuerpo.layout());
            colocarMarca();
        }
    };
    private final Region marcaElegida = new Region();
    private final TranslateTransition deslizar = new TranslateTransition(Diseno.MOVIMIENTO, marcaElegida);
    private Opcion elegida;
    private boolean cambioDeOpcion;
    private final Map<String, Opcion> porClave = new LinkedHashMap<>();
    private final List<Label> titulos = new ArrayList<>();
    private final Map<String, String> palabras = new LinkedHashMap<>();
    private final List<Destino> atajos = new ArrayList<>();
    private java.util.function.Supplier<List<Destino>> registros = List::of;
    /** Lo que se guarda en una opción que se abre, en orden. */
    private final Map<String, Guardado> guardados = new LinkedHashMap<>();
    private java.util.function.BiConsumer<String, Boolean> alPlegar = (g, p) -> { };
    private static final double ALTO_HOLGADO = 860;
    private static final PseudoClass HOLGADO = PseudoClass.getPseudoClass("holgado");

    private static final class Guardado {
        final String titulo;
        final Button encabezado = new Button();
        final Label nombre;
        final FontIcon flecha = new FontIcon("mdi2c-chevron-right");
        final Label contador = new Label();
        final Tooltip ayuda = new Tooltip();
        final VBox cuerpo = new VBox();
        final List<String> claves = new ArrayList<>();
        boolean plegado = true;
        Timeline movimiento;

        Guardado(String titulo) {
            this.titulo = titulo;
            this.nombre = new Label(titulo);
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
        marcaElegida.getStyleClass().add("nav-marca-elegida");
        marcaElegida.setManaged(false);
        marcaElegida.setMouseTransparent(true);
        marcaElegida.setVisible(false);
        deslizar.setToY(0);
        deslizar.setInterpolator(javafx.animation.Interpolator.SPLINE(.2, .7, .3, 1));
        opciones.getChildren().add(marcaElegida);
        heightProperty().addListener((o, a, alto) -> pseudoClassStateChanged(HOLGADO, alto.doubleValue() >= ALTO_HOLGADO));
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

    /** Título corto de lo que sigue (Almacén, Productos…). No se pliega: lo de todos los días siempre está a la vista. */
    public void grupo(String titulo) {
        grupoEnCurso = titulo;
        Label l = new Label(titulo);
        l.getStyleClass().add("nav-titulo");
        l.setMaxWidth(Double.MAX_VALUE);
        titulos.add(l);
        opciones.getChildren().add(l);
        aplicarCompacto();
    }

    /**
     * Una opción que guarda las que siguen y se abre con un clic: lo que no es de todos los días. Empieza cerrada;
     * cerrada, muestra la suma de sus pendientes para que nada quede escondido.
     */
    public void grupoGuardado(String titulo, String icono) {
        grupoEnCurso = titulo;
        Guardado g = new Guardado(titulo);
        g.nombre.getStyleClass().add("nav-texto");
        g.nombre.setMinWidth(0);
        g.nombre.managedProperty().bind(g.nombre.visibleProperty());
        g.contador.getStyleClass().add("nav-contador");
        g.contador.managedProperty().bind(g.contador.visibleProperty());
        g.flecha.getStyleClass().add("nav-flecha");
        Region espacio = new Region();
        HBox.setHgrow(espacio, Priority.ALWAYS);
        espacio.managedProperty().bind(g.nombre.visibleProperty());
        StackPane flecha = new StackPane(g.flecha);
        flecha.visibleProperty().bind(g.nombre.visibleProperty());
        flecha.managedProperty().bind(flecha.visibleProperty());
        StackPane dibujo = new StackPane(new FontIcon(icono));
        dibujo.getStyleClass().add("nav-icono");
        HBox fila = new HBox(dibujo, g.nombre, espacio, g.contador, flecha);
        fila.getStyleClass().add("nav-fila");
        Button b = g.encabezado;
        b.setGraphic(fila);
        b.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        b.getStyleClass().setAll("nav-opcion", "nav-grupo");
        b.setMaxWidth(Double.MAX_VALUE);
        fila.prefWidthProperty().bind(b.widthProperty());
        b.setOnAction(e -> plegar(titulo, !g.plegado, true));
        g.ayuda.setWrapText(true);
        g.ayuda.setMaxWidth(320);
        b.setTooltip(g.ayuda);
        // Mientras se abre no se asoma nada fuera de su lugar.
        javafx.scene.shape.Rectangle recorte = new javafx.scene.shape.Rectangle();
        recorte.widthProperty().bind(g.cuerpo.widthProperty());
        recorte.heightProperty().bind(g.cuerpo.heightProperty());
        g.cuerpo.setClip(recorte);
        g.cuerpo.setMinHeight(0);
        VBox.setMargin(b, new javafx.geometry.Insets(11, 0, 0, 0)); // el aire de la raya que lo aparta
        guardados.put(titulo, g);
        opciones.getChildren().addAll(b, g.cuerpo);
        aplicarCompacto();
    }

    /** Los títulos de lo que se abre y se cierra, en orden. */
    public List<String> grupos() {
        return List.copyOf(guardados.keySet());
    }

    /** Lo que se hace al abrir o cerrar un grupo a mano (guardarlo para la próxima vez). */
    public void setAlPlegar(java.util.function.BiConsumer<String, Boolean> accion) {
        this.alPlegar = accion;
    }

    /** Cierra o abre un grupo; {@code aMano} lo mueve suave y avisa a {@link #setAlPlegar} para recordarlo. */
    public void plegar(String titulo, boolean plegado, boolean aMano) {
        Guardado g = guardados.get(titulo);
        if (g == null) {
            return;
        }
        double antes = g.cuerpo.getHeight();
        g.plegado = plegado;
        aplicarGuardado(g);
        if (!aMano) {
            return;
        }
        alPlegar.accept(titulo, plegado);
        if (!plegado) {
            abrirSuave(g, antes);
        }
    }

    /** Las opciones bajan a su lugar; al cerrar se quitan de una vez, que es lo que se espera de un clic. */
    private void abrirSuave(Guardado g, double desde) {
        Runnable terminar = () -> {
            g.cuerpo.setPrefHeight(Region.USE_COMPUTED_SIZE);
            // En una ventana baja lo que se abrió queda abajo: se baja solo hasta donde se vea.
            javafx.application.Platform.runLater(() -> traerALaVista(porClave.get(g.claves.getLast()).boton()));
        };
        if (Diseno.movimientoReducido() || getScene() == null) {
            terminar.run();
            return;
        }
        g.cuerpo.applyCss();
        double hasta = g.cuerpo.prefHeight(-1);
        g.cuerpo.setPrefHeight(desde);
        g.movimiento = new Timeline(new KeyFrame(Diseno.MOVIMIENTO, new KeyValue(g.cuerpo.prefHeightProperty(), hasta,
                javafx.animation.Interpolator.SPLINE(.2, .7, .3, 1))));
        g.movimiento.setOnFinished(e -> terminar.run());
        g.movimiento.play();
    }

    private void aplicarGuardado(Guardado g) {
        if (g.movimiento != null) {
            g.movimiento.stop();
            g.movimiento = null;
            g.cuerpo.setPrefHeight(Region.USE_COMPUTED_SIZE);
        }
        int pendientes = 0;
        for (String clave : g.claves) {
            Opcion o = porClave.get(clave);
            // La pantalla abierta siempre se ve, aunque su grupo esté cerrado.
            boolean ver = !g.plegado || o == elegida;
            o.boton().setVisible(ver);
            o.boton().setManaged(ver);
            pendientes += o.pendientes()[0];
        }
        g.flecha.setIconLiteral(g.plegado ? "mdi2c-chevron-right" : "mdi2c-chevron-down");
        g.encabezado.setAccessibleText(g.titulo + (g.plegado ? ", plegado" : ", abierto"));
        // Cerrado dice qué hay adentro: así se encuentra algo sin tener que abrirlo.
        g.ayuda.setText(g.plegado ? "Muestra: " + g.claves.stream().map(clave -> porClave.get(clave).texto())
                .collect(java.util.stream.Collectors.joining(", ")) : "Guarda lo que no es de todos los días");
        g.contador.setText(cuantos(pendientes));
        g.contador.setVisible(g.plegado && pendientes > 0 && !compacto.get());
    }

    private static String cuantos(int n) {
        return n > 99 ? "99+" : String.valueOf(n);
    }

    /** Pone la marca detrás de la opción abierta; si se acaba de cambiar, llega deslizándose desde la anterior. */
    private void colocarMarca() {
        if (elegida == null || !elegida.boton().isVisible()) {
            marcaElegida.setVisible(false);
            return;
        }
        ToggleButton b = elegida.boton();
        double y = b.getLayoutY() + (b.getParent() == opciones ? 0 : b.getParent().getLayoutY());
        double antes = marcaElegida.getLayoutY() + marcaElegida.getTranslateY();
        boolean seVeia = marcaElegida.isVisible();
        marcaElegida.resizeRelocate(b.getLayoutX() + (b.getParent() == opciones ? 0 : b.getParent().getLayoutX()), y,
                b.getWidth(), b.getHeight());
        marcaElegida.setVisible(true);
        if (cambioDeOpcion) {
            cambioDeOpcion = false;
            deslizar.stop();
            marcaElegida.setTranslateY(0);
            if (seVeia && antes != y && !Diseno.movimientoReducido()) {
                marcaElegida.setTranslateY(antes - y);
                deslizar.setFromY(antes - y);
                deslizar.playFromStart();
            }
        }
    }

    /** Opción del menú; la clave también es su id ({@code #nav-clave}) para pruebas y accesos. */
    public ToggleButton opcion(String clave, String texto, String icono, Runnable accion) {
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
        conPunto.getStyleClass().add("nav-icono");
        conPunto.setMaxHeight(Region.USE_PREF_SIZE); // si no, el punto quedaba entre dos opciones
        StackPane.setAlignment(punto, Pos.TOP_RIGHT);
        punto.setTranslateX(3);
        punto.setTranslateY(-3);
        HBox fila = new HBox(conPunto, textos, contador);
        fila.getStyleClass().add("nav-fila");

        ToggleButton boton = new ToggleButton(null, fila);
        boton.setId("nav-" + clave);
        boton.getStyleClass().setAll("nav-opcion");
        boton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        boton.setMaxWidth(Double.MAX_VALUE);
        boton.setToggleGroup(grupo);
        boton.setAccessibleText(texto);
        fila.prefWidthProperty().bind(boton.widthProperty());
        Tooltip ayuda = new Tooltip(QueHace.pantalla(clave, texto));
        ayuda.setWrapText(true);
        ayuda.setMaxWidth(320);
        boton.setOnAction(e -> accion.run());
        porClave.put(clave, new Opcion(clave, texto, grupoEnCurso, icono, boton, nombre, detalle, contador, ayuda, punto,
                new int[1]));
        Guardado g = guardados.get(grupoEnCurso);
        if (g != null) {
            g.claves.add(clave);
            g.cuerpo.getChildren().add(boton);
        } else {
            opciones.getChildren().add(boton);
        }
        boton.selectedProperty().addListener((obs, antes, ahora) -> {
            if (ahora) {
                elegida = porClave.get(clave);
                cambioDeOpcion = true;
                opciones.requestLayout();
            }
            Guardado suyo = guardados.get(porClave.get(clave).grupo());
            if (suyo != null) {
                aplicarGuardado(suyo);
            }
        });
        aplicarCompacto();
        return boton;
    }

    /** Marca la opción como activa y actualiza la ruta de la barra superior. */
    public void seleccionar(String clave) {
        Opcion o = porClave.get(clave);
        if (o == null) {
            return;
        }
        o.boton().setSelected(true);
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
        double arriba = opciones.sceneToLocal(boton.localToScene(0, 0)).getY();
        double abajo = arriba + boton.getHeight() + 8;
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
        o.pendientes()[0] = n;
        o.contador().setText(cuantos(n));
        o.contador().setVisible(n > 0 && !compacto.get());
        o.punto().setVisible(n > 0 && compacto.get());
        String accesible = o.texto() + (n > 0 ? ", " + n + " pendientes" : "");
        o.boton().setAccessibleText(accesible);
        String ayuda = QueHace.pantalla(clave, o.texto());
        o.ayuda().setText(n > 0 ? ayuda.replaceFirst("(?s)^[^\\n]*", "$0 (" + n + ")") : ayuda);
        Guardado g = guardados.get(o.grupo());
        if (g != null && g.movimiento == null) {
            aplicarGuardado(g);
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
                        o.pendientes()[0] > 0 ? o.contador().getText() : "",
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
            boolean hay = o.pendientes()[0] > 0;
            o.contador().setVisible(hay && !c);
            o.punto().setVisible(hay && c);
            o.boton().setTooltip(o.ayuda());
            o.detalle().setVisible(!c && !o.detalle().getText().isBlank());
            altoSegunDetalle(o);
            // Con pocas opciones hay lugar para el nombre bajo el dibujo: el menú se angosta justo con la letra más
            // grande, y quien la necesita se quedaba adivinando qué es cada dibujo.
            boolean nombreAbajo = c && getStyleClass().contains("pocas");
            o.boton().setText(nombreAbajo ? o.corto() : null);
            o.boton().setContentDisplay(nombreAbajo ? ContentDisplay.TOP : ContentDisplay.GRAPHIC_ONLY);
        }
        // Con solo íconos, el título queda como una raya que separa.
        titulos.forEach(l -> l.setContentDisplay(c ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.TEXT_ONLY));
        guardados.values().forEach(g -> {
            g.nombre.setVisible(!c);
            aplicarGuardado(g);
        });
        alternar.setGraphic(new FontIcon("mdi2d-dock-left"));
        alternar.setAccessibleText("Contraer menú");
        alternar.setTooltip(new Tooltip("Dejar solo los íconos del menú"));
    }
}
