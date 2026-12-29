package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.ListaExcelService;
import com.cremerias.puntoventa.service.admin.ListaExcelService.Cambio;
import com.cremerias.puntoventa.service.admin.ListaExcelService.Revision;
import com.cremerias.puntoventa.ui.componentes.ArchivoListo;
import com.cremerias.puntoventa.ui.componentes.CampoMotivo;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.DialogoTexto;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.HojaExcel;
import com.cremerias.puntoventa.util.LectorExcel;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** «Cambiar con Excel»: baja la lista, llena solo lo que cambia, súbela, revisa y guarda. */
final class DialogoListaExcel {

    private static final int CAMBIOS_A_LA_VISTA = 8;
    /** Lo que el lector acepta por archivo, con todo y títulos. */
    private static final int MAX_FILAS = 10_000;
    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private final AdminContexto a;
    private final Runnable alTerminar;
    private final Dialogo d;
    private final ComboBox<Sucursal> tienda = new ComboBox<>();
    private final VBox resultado = new VBox(10);
    private final Button guardar;
    private Revision revision;

    private DialogoListaExcel(AdminContexto a, List<Sucursal> tiendas, Sucursal preferida, Runnable alTerminar) {
        this.a = a;
        this.alTerminar = alTerminar;
        d = new Dialogo("Cambiar con Excel", "Precios, mínimos y máximos de muchos productos a la vez.",
                "mdi2m-microsoft-excel", Dialogo.Tono.ACENTO);
        d.setPrefWidth(620);
        List<Sucursal> opciones = new ArrayList<>(tiendas);
        if (tiendas.size() > 1) {
            opciones.addFirst(TODAS);
        }
        tienda.setItems(FXCollections.observableArrayList(opciones));
        tienda.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(tienda);
        tienda.setAccessibleText("Sucursal de la lista");
        tienda.setPrefWidth(270);
        tienda.setValue(opciones.stream().filter(s -> preferida != null && s.id() != null && s.id().equals(preferida.id()))
                .findFirst().orElse(opciones.getFirst()));
        Button bajar = Ui.boton("Bajar la lista", "mdi2d-download-outline");
        bajar.setOnAction(e -> bajar());
        Button elegir = Ui.boton("Elegir mi archivo", "mdi2f-folder-open-outline");
        elegir.setId("elegir-lista");
        elegir.setOnAction(e -> DialogoSubirProductos.elegirArchivo(d, this::leer));
        d.setContenido(paso("1. Baja la lista y llena solo lo que cambia: «Precio nuevo», «Mínimo nuevo» y «Máximo nuevo». "
                        + "Lo vacío no se toca.", tienda, bajar),
                paso("2. Sube tu archivo. Antes de guardar te enseño qué va a cambiar.", elegir), resultado);
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        guardar = d.agregarBoton("Guardar cambios", "mdi2c-check", this::confirmar, "accent");
        guardar.setDisable(true);
        d.setAlCancelar(d::cerrar);
    }

    static void abrir(AdminContexto a, Sucursal preferida, Runnable alTerminar) {
        Cargador.ejecutar(() -> a.admin().sucursales().tiendas(), tiendas -> {
            if (tiendas.isEmpty()) {
                a.avisos().info("Primero da de alta una sucursal.");
                return;
            }
            a.dialogos().mostrar(new DialogoListaExcel(a, tiendas, preferida, alTerminar).d);
        }, e -> a.avisos().error("No se pudieron cargar las sucursales: " + AdminContexto.mensaje(e)));
    }

    private static Node paso(String texto, Node... controles) {
        Label l = Ui.texto(texto, "celda-principal");
        l.setWrapText(true);
        return new VBox(8, l, new HBox(8, controles));
    }

    private void bajar() {
        Sucursal elegida = tienda.getValue();
        d.mostrarError(null);
        Cargador.ejecutar(() -> {
            List<Sucursal> donde = elegida.id() == null ? a.admin().sucursales().tiendas() : List.of(elegida);
            List<List<String>> filas = a.admin().listaExcel().lista(donde, a.usuario());
            if (filas.size() == 1) {
                throw new IllegalArgumentException("Todavía no se le pone ningún producto a esa sucursal.");
            }
            if (filas.size() > MAX_FILAS) {
                throw new IllegalArgumentException("Son demasiados renglones para un solo archivo. Baja una sucursal a la vez.");
            }
            Path archivo = ArchivoListo.nuevo("Precios y mínimos " + elegida.nombre(), "xlsx");
            HojaExcel.escribir(archivo, "Precios y mínimos", filas, ListaExcelService.COLUMNAS_DE_TEXTO,
                    ListaExcelService.PARA_LLENAR);
            return archivo;
        }, archivo -> ArchivoListo.mostrar(a.dialogos(), archivo, "Llena solo lo que cambia, guárdala y súbela."),
                e -> d.mostrarError(e instanceof IllegalArgumentException ? e.getMessage()
                        : "No se pudo guardar la lista. Revisa que haya espacio en la computadora."));
    }

    private void leer(Path archivo) {
        d.mostrarError(null);
        limpiar();
        Cargador.ejecutar(() -> a.admin().listaExcel().revisar(LectorExcel.leer(archivo), a.usuario()), this::pintar,
                e -> d.mostrarError(e instanceof IllegalArgumentException ? e.getMessage()
                        : "No se pudo abrir ese archivo. Si lo tienes abierto en Excel, ciérralo e intenta otra vez."));
    }

    private void limpiar() {
        revision = null;
        resultado.getChildren().clear();
        guardar.setDisable(true);
    }

    private void pintar(Revision r) {
        revision = r;
        boolean hay = !r.cambios().isEmpty();
        List<Node> nodos = new ArrayList<>();
        nodos.add(Formulario.nota(hay ? "mdi2c-check-circle-outline" : "mdi2i-information-outline",
                hay ? "Van a cambiar " + que(r.precios(), r.limites()) + " en "
                        + Texto.plural(r.tiendas(), "sucursal", "sucursales") + "."
                        : "No hay nada que cambiar en ese archivo.", hay ? "exito" : "info"));
        // Lo raro va primero: es lo que hay que mirar.
        List<Cambio> raros = r.cambios().stream().filter(c -> c.raro() != null).toList();
        if (!raros.isEmpty()) {
            nodos.add(lista("Revisa " + (raros.size() == 1 ? "este" : "estos " + raros.size()) + " antes de guardar:", raros));
        }
        if (!r.problemas().isEmpty()) {
            nodos.add(DialogoSubirProductos.problemas(r.problemas(), "por corregir, "
                    + (r.problemas().size() == 1 ? "no cambia." : "no cambian.") + (hay ? " Lo demás sí." : "")));
        }
        List<Cambio> normales = r.cambios().stream().filter(c -> c.raro() == null).toList();
        if (!normales.isEmpty()) {
            nodos.add(lista("Lo que cambia:", normales));
        }
        resultado.getChildren().setAll(nodos);
        guardar.setDisable(!hay);
    }

    private static String que(int precios, int limites) {
        String p = precios == 0 ? "" : Texto.plural(precios, "precio", "precios");
        String l = limites == 0 ? "" : "el mínimo y máximo de " + Texto.plural(limites, "producto", "productos");
        return p.isEmpty() ? l : l.isEmpty() ? p : p + " y " + l;
    }

    private static Node lista(String titulo, List<Cambio> cambios) {
        VBox caja = new VBox(4, Ui.texto(titulo, "celda-principal"));
        for (Cambio c : cambios.subList(0, Math.min(CAMBIOS_A_LA_VISTA, cambios.size()))) {
            Label l = Ui.texto(c.donde() + ": " + c.texto() + (c.raro() == null ? "" : " — " + c.raro()), "campo-ayuda");
            l.setWrapText(true);
            caja.getChildren().add(l);
        }
        if (cambios.size() > CAMBIOS_A_LA_VISTA) {
            caja.getChildren().add(Ui.texto("y " + (cambios.size() - CAMBIOS_A_LA_VISTA) + " más.", "campo-ayuda"));
        }
        return caja;
    }

    private void confirmar() {
        if (revision == null || revision.grupos().isEmpty()) {
            return;
        }
        long raros = revision.cambios().stream().filter(c -> c.raro() != null).count();
        String aviso = raros == 0 ? null
                : (raros == 1 ? "Un cambio se ve raro: es muy grande o vende" : raros + " cambios se ven raros: son muy grandes o venden")
                        + " en menos de lo que costó. Si está bien, guárdalo.";
        if (revision.precios() > 0) {
            DialogoTexto.motivo(a.dialogos(), "¿Por qué cambian los precios?", aviso, "mdi2t-tag-outline", "Motivo",
                    "Ej. subió el proveedor", aviso == null ? "Guardar" : "Guardar así", CampoMotivo.DE_PRECIO, this::guardar);
        } else if (aviso == null) {
            guardar(null);
        } else {
            DialogoConfirmacion.mostrar(a.dialogos(), "¿Guardar así?", aviso, "Guardar así", true, () -> guardar(null));
        }
    }

    private void guardar(String motivo) {
        Revision r = revision;
        d.enviar(() -> a.admin().listaExcel().guardar(r, motivo, a.usuario()), x -> {
            d.cerrar();
            a.ctx().sincronizador().revisarAhora();
            a.refrescarContadores().run();
            a.avisos().exito("Listo: cambiaste " + que(x.precios(), x.limites()) + "."
                    + (x.pedidos() == 0 ? "" : (x.pedidos() == 1 ? " Salió " : " Salieron ") + Texto.plural(x.pedidos(), "pedido nuevo", "pedidos nuevos") + ".")
                    + (r.problemas().isEmpty() ? "" : " Falta corregir " + Texto.plural(r.problemas().size(), "renglón", "renglones") + "."));
            alTerminar.run();
        });
    }
}
