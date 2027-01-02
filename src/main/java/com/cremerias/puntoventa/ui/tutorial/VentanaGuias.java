package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.ArchivoListo;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.tutorial.GuiasTareas.Tarea;
import com.cremerias.puntoventa.ui.tutorial.VideosGuia.Video;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import atlantafx.base.controls.CustomTextField;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** «¿Qué quieres hacer?»: las guías y los videos que le tocan a cada puesto, con buscador. Se elige uno y empieza. */
final class VentanaGuias {

    private static final double ALTO_FILA = 58;
    private static final String VISTA = "✓ Visto";

    private VentanaGuias() {
    }

    /** Busca en el nombre, para qué sirve y todo lo que explican sus pasos; primero las que lo dicen en el nombre. */
    static List<Tarea> buscar(List<Tarea> tareas, String texto) {
        String q = Texto.normalizar(texto);
        if (q.isEmpty()) {
            return tareas;
        }
        return tareas.stream().filter(t -> Texto.contiene(q, datos(t)))
                .sorted(java.util.Comparator.comparingInt(t -> Texto.contiene(q, t.titulo()) ? 0
                        : Texto.contiene(q, t.paraQue()) ? 1 : 2))
                .toList();
    }

    private static String[] datos(Tarea t) {
        java.util.ArrayList<String> d = new java.util.ArrayList<>(List.of(t.titulo(), t.paraQue(), t.ojo(), t.ejemplo()));
        t.pasos().forEach(p -> {
            d.add(p.titulo());
            d.add(p.texto());
        });
        return d.toArray(String[]::new);
    }

    /** Un renglón de la lista, sea guía o video. */
    private record Opcion(String icono, String nombre, String paraQue, String estado, Runnable abrir) {
    }

    /**
     * @param vista  si esta persona ya vio esa guía o video, por su clave
     * @param videos si abre en los videos
     */
    static void mostrar(Dialogos dialogos, Rol rol, Predicate<String> vista, Consumer<Tarea> abrir, Consumer<Video> ver,
                        boolean videos) {
        List<Tarea> tareas = GuiasTareas.para(rol);
        Dialogo d = new Dialogo("¿Qué quieres hacer?", "Elige: te lleva a la pantalla y te señala cada botón, o míralo en video.",
                "mdi2s-school-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(600);

        CustomTextField buscar = new CustomTextField();
        buscar.setPromptText("Ej. precio, corte, no llegó completo…");
        buscar.setAccessibleText("Buscar una guía");
        buscar.setLeft(new FontIcon("mdi2m-magnify"));
        buscar.getStyleClass().add("ir-a-buscar");

        Segmentado<Boolean> modo = new Segmentado<Boolean>()
                .opcion(false, "Paso a paso", "mdi2c-cursor-default-click-outline")
                .opcion(true, "Videos", "mdi2p-play-circle-outline");
        modo.setValor(videos);
        HBox arriba = new HBox(10, modo, buscar);
        arriba.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(buscar, Priority.ALWAYS);

        Supplier<List<Opcion>> opciones = () -> modo.getValor()
                ? VideosGuia.buscar(VideosGuia.para(rol), buscar.getText()).stream().map(v -> new Opcion(
                        "mdi2p-play-circle-outline", v.titulo(), v.paraQue(),
                        vista.test(v.clave()) ? VISTA : v.duracion(), () -> ver.accept(v))).toList()
                : buscar(tareas, buscar.getText()).stream().map(t -> new Opcion(t.icono(), t.titulo(), t.paraQue(),
                        vista.test("tarea." + t.id()) ? VISTA : Texto.plural(t.pasos().size(), "paso", "pasos"),
                        () -> abrir.accept(t))).toList();
        ObservableList<Opcion> visibles = FXCollections.observableArrayList(opciones.get());
        ListView<Opcion> lista = new ListView<>(visibles);
        lista.getStyleClass().add("ir-a-lista");
        lista.setFixedCellSize(ALTO_FILA);
        // Se encoge en pantallas chicas: así solo la lista se recorre, no toda la ventana.
        d.ajustarAlto(lista, 110, ALTO_FILA * 3, ALTO_FILA * 6 + 4);
        lista.setCellFactory(l -> new Celda());
        lista.setPlaceholder(new Label("No hay nada con esa palabra. Prueba con otra."));
        lista.getSelectionModel().selectFirst();

        Runnable elegir = () -> {
            Opcion t = lista.getSelectionModel().getSelectedItem();
            if (t != null) {
                d.cerrar();
                t.abrir().run();
            }
        };
        Runnable llenar = () -> {
            visibles.setAll(opciones.get());
            lista.getSelectionModel().selectFirst();
            lista.scrollTo(0);
        };
        buscar.textProperty().addListener((o, a, texto) -> llenar.run());
        modo.valorProperty().addListener((o, a, v) -> {
            llenar.run();
            buscar.requestFocus();
        });
        // Las flechas mueven la selección sin salir del buscador.
        buscar.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            int i = lista.getSelectionModel().getSelectedIndex();
            if (e.getCode() == KeyCode.DOWN && i < visibles.size() - 1) {
                lista.getSelectionModel().select(i + 1);
                lista.scrollTo(Math.max(0, i - 3));
            } else if (e.getCode() == KeyCode.UP && i > 0) {
                lista.getSelectionModel().select(i - 1);
                lista.scrollTo(Math.max(0, i - 2));
            } else if (e.getCode() == KeyCode.ENTER) {
                elegir.run();
            } else {
                return;
            }
            e.consume();
        });
        lista.setOnMouseClicked(e -> {
            // Solo si el clic fue en una guía, no en la barra para recorrer la lista.
            for (javafx.scene.Node n = e.getPickResult().getIntersectedNode(); n != null && n != lista; n = n.getParent()) {
                if (n instanceof ListCell<?> c && !c.isEmpty()) {
                    elegir.run();
                    return;
                }
            }
        });
        lista.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                elegir.run();
            }
        });

        d.setContenido(new VBox(10, arriba, lista));
        d.agregarBoton("Guardar las guías en PDF", "mdi2f-file-pdf-box", () -> {
            com.cremerias.puntoventa.ui.componentes.Cargador.ejecutar(() -> {
                java.nio.file.Path archivo = ArchivoListo.nuevo(GuiaImpresa.titulo(rol), "pdf");
                GuiaImpresa.pdf(archivo, rol, tareas);
                return archivo;
            }, archivo -> ArchivoListo.mostrar(dialogos, archivo, GuiaImpresa.titulo(rol),
                    ventana -> GuiaImpresa.imprimir(rol, tareas, ventana)),
                    e -> d.mostrarError("No se pudieron guardar las guías. Revisa que haya espacio en la computadora."));
        }, "flat");
        d.agregarBoton("Cerrar", null, d::cerrar);
        d.setAlConfirmar(elegir);
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(buscar);
        dialogos.mostrar(d);
    }

    private static final class Celda extends ListCell<Opcion> {

        private final FontIcon icono = new FontIcon();
        private final Label nombre = new Label();
        private final Label paraQue = new Label();
        private final Label estado = new Label();
        private final HBox fila;

        Celda() {
            icono.getStyleClass().add("ir-a-icono");
            nombre.getStyleClass().add("ir-a-nombre");
            paraQue.getStyleClass().add("ir-a-grupo");
            estado.getStyleClass().add("guia-estado");
            estado.setMinWidth(Region.USE_PREF_SIZE);
            VBox textos = new VBox(1, nombre, paraQue);
            textos.setAlignment(Pos.CENTER_LEFT);
            textos.setMinWidth(0);
            HBox.setHgrow(textos, Priority.ALWAYS);
            fila = new HBox(12, icono, textos, estado);
            fila.setAlignment(Pos.CENTER_LEFT);
            // Al ancho de la lista: un texto largo se recorta en lugar de sacar una barra horizontal.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(Opcion t, boolean vacio) {
            super.updateItem(t, vacio);
            setText(null);
            if (vacio || t == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            boolean yaVista = VISTA.equals(t.estado());
            icono.setIconLiteral(t.icono());
            nombre.setText(t.nombre());
            paraQue.setText(t.paraQue());
            estado.setText(t.estado());
            estado.getStyleClass().remove("vista");
            if (yaVista) {
                estado.getStyleClass().add("vista");
            }
            setGraphic(fila);
            setAccessibleText(t.nombre() + ". " + t.paraQue() + (yaVista ? " Ya lo viste." : ""));
        }
    }
}
