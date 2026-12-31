package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.SubirProductosService;
import com.cremerias.puntoventa.service.admin.SubirProductosService.Problema;
import com.cremerias.puntoventa.service.admin.SubirProductosService.Revision;
import com.cremerias.puntoventa.ui.componentes.ArchivoListo;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.HojaExcel;
import com.cremerias.puntoventa.util.LectorExcel;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** «Subir desde Excel»: baja la plantilla, elige el archivo lleno, revisa qué se va a crear y listo. */
final class DialogoSubirProductos {

    private final AdminContexto a;
    private final Runnable alTerminar;
    private final Dialogo d;
    private final VBox resultado = new VBox(10);
    private final Button crear;
    private Revision revision;
    private CheckBox enTodas;

    private DialogoSubirProductos(AdminContexto a, Runnable alTerminar) {
        this.a = a;
        this.alTerminar = alTerminar;
        d = new Dialogo("Subir productos desde Excel", "Para dar de alta muchos de una vez.",
                "mdi2m-microsoft-excel", Dialogo.Tono.ACENTO);
        d.setPrefWidth(600);
        Button plantilla = Ui.boton("Bajar la plantilla", "mdi2d-download-outline");
        plantilla.setOnAction(e -> bajarPlantilla());
        Button elegir = Ui.boton("Elegir mi archivo", "mdi2f-folder-open-outline");
        elegir.setId("elegir-excel");
        elegir.setOnAction(e -> elegirArchivo(d, this::leer));
        d.setContenido(paso("1. Llena la plantilla: un producto por renglón.", plantilla),
                paso("2. Sube tu archivo. Antes de crear algo te enseño qué encontré.", elegir), resultado);
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        crear = d.agregarBoton("Crear productos", "mdi2c-check", this::crear, "accent");
        crear.setDisable(true);
        d.setAlCancelar(d::cerrar);
    }

    static void abrir(AdminContexto a, Runnable alTerminar) {
        a.dialogos().mostrar(new DialogoSubirProductos(a, alTerminar).d);
    }

    private static Node paso(String texto, Button boton) {
        Label l = Ui.texto(texto, "celda-principal");
        l.setWrapText(true);
        return new VBox(8, l, new HBox(boton));
    }

    private void bajarPlantilla() {
        Cargador.ejecutar(() -> {
            Path archivo = ArchivoListo.nuevo("Plantilla de productos", "xlsx");
            HojaExcel.escribir(archivo, "Productos", SubirProductosService.plantilla(), SubirProductosService.COLUMNAS_DE_TEXTO);
            return archivo;
        }, archivo -> ArchivoListo.mostrar(a.dialogos(), archivo, "Plantilla de productos. Llénala, guárdala y súbela."),
                e -> d.mostrarError("No se pudo guardar la plantilla. Revisa que haya espacio en la computadora."));
    }

    /** Abre donde quedó lo que se bajó. No llama a nadie si se cancela. */
    static void elegirArchivo(Dialogo d, java.util.function.Consumer<Path> alElegir) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Elige tu archivo de Excel");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel", "*.xlsx"));
        try {
            fc.setInitialDirectory(ArchivoListo.nuevo("x", "xlsx").getParent().toFile()); // donde quedó la plantilla
        } catch (java.io.IOException e) {
            fc.setInitialDirectory(new File(System.getProperty("user.home")));
        }
        File archivo = fc.showOpenDialog(d.getScene().getWindow());
        if (archivo != null) {
            alElegir.accept(archivo.toPath());
        }
    }

    private void leer(Path archivo) {
        d.mostrarError(null);
        Cargador.ejecutar(() -> a.admin().subirProductos().revisar(LectorExcel.leer(archivo)), this::pintar, e -> {
            resultado.getChildren().clear();
            crear.setText("Crear productos");
            crear.setDisable(true);
            d.mostrarError(e instanceof IllegalArgumentException ? e.getMessage()
                    : "No se pudo abrir ese archivo. Si lo tienes abierto en Excel, ciérralo e intenta otra vez.");
        });
    }

    private void pintar(Revision r) {
        revision = r;
        int n = r.nuevos().size();
        List<Node> nodos = new ArrayList<>();
        nodos.add(Formulario.nota(n > 0 ? "mdi2c-check-circle-outline" : "mdi2i-information-outline",
                (n > 0 ? (n == 1 ? "Se va a crear " : "Se van a crear ") + Texto.plural(n, "producto", "productos") + "." : "No hay productos nuevos en ese archivo.")
                        + (r.yaEstaban().isEmpty() ? "" : " " + Texto.plural(r.yaEstaban().size(), "ya existe", "ya existen")
                        + " y no se " + (r.yaEstaban().size() == 1 ? "toca." : "tocan.")), n > 0 ? "exito" : "info"));
        if (!r.problemas().isEmpty()) {
            nodos.add(problemas(r.problemas(), "por corregir. " + (n > 0
                    ? "Los demás sí se crean; corrige estos y sube otra vez el archivo." : "Corrígelos y sube otra vez el archivo.")));
        }
        if (n > 0) {
            enTodas = new CheckBox("Se venden en todas las sucursales");
            enTodas.setSelected(true);
            nodos.add(enTodas);
        }
        resultado.getChildren().setAll(nodos);
        crear.setText(n == 0 ? "Crear productos" : "Crear " + Texto.plural(n, "producto", "productos"));
        crear.setDisable(n == 0);
    }

    static Node problemas(List<Problema> lista, String que) {
        return conBarra(Texto.plural(lista.size(), "renglón", "renglones") + " " + que, lista.stream()
                .map(p -> "Fila " + p.fila() + " · " + p.producto() + ": " + p.motivo()).toList());
    }

    /** Todos, en un cuadro con barra: quien corrige su archivo los necesita completos. */
    static Node conBarra(String titulo, List<String> renglones) {
        VBox caja = new VBox(6);
        for (String r : renglones) {
            Label l = Ui.texto(r, "campo-ayuda");
            l.setWrapText(true);
            l.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
            caja.getChildren().add(l);
        }
        VBox todo = new VBox(6, Formulario.nota("mdi2a-alert-outline", titulo, "aviso"));
        if (renglones.size() <= 5) {
            todo.getChildren().add(caja);
        } else {
            javafx.scene.control.ScrollPane barra = new javafx.scene.control.ScrollPane(caja);
            barra.setFitToWidth(true);
            barra.setPrefViewportHeight(180);
            barra.setMinHeight(180);
            todo.getChildren().add(barra);
        }
        return todo;
    }

    private void crear() {
        if (revision == null || revision.nuevos().isEmpty()) {
            return;
        }
        boolean todas = enTodas.isSelected();
        d.enviar(() -> {
            List<Sucursal> donde = todas ? a.admin().sucursales().tiendas() : List.of();
            return a.admin().subirProductos().crear(revision.nuevos(), donde, a.usuario());
        }, r -> {
            alTerminar.run();
            a.refrescarContadores().run();
            a.avisos().exito(Texto.plural(r.creados(), "producto creado", "productos creados")
                    + (todas ? " en todas las sucursales." : ". Falta decir en qué sucursales se venden.")
                    + " Si ya los tienes, di cuánto hay en «Lo que ya tenía»; si no, regístralos en una compra.");
            if (r.problemas().isEmpty()) {
                d.cerrar();
                return;
            }
            crear.setDisable(true);
            resultado.getChildren().setAll(problemas(r.problemas(), "no se pudieron crear. Corrígelos y sube otra vez el archivo."));
        });
    }
}
