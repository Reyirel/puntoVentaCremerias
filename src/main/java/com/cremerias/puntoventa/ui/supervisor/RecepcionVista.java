package com.cremerias.puntoventa.ui.supervisor;

import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.ui.componentes.LecturaSuelta;
import com.cremerias.puntoventa.ui.admin.SelectorProducto;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.sync.Apartados;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.ui.admin.Ui;
import com.cremerias.puntoventa.ui.componentes.Avisos;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.Errores;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Ids;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Surtidos que el almacén envió a la sucursal del supervisor y que falta confirmar. Se captura lo
 * que llegó de cada producto; si falta algo, sale de la sucursal y el administrador lo aclara.
 */
public class RecepcionVista {

    /** Por qué no llegó completo un renglón. */
    private enum PorQue {
        NO_LLEGO("No llegó"), DANADO("Llegó dañado"), LAS_DOS("Las dos cosas");

        private final String nombre;

        PorQue(String nombre) {
            this.nombre = nombre;
        }

        @Override
        public String toString() {
            return nombre;
        }
    }

    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    private final AppContext ctx;
    private final Usuario supervisor;
    private final Dialogos dialogos;
    private final Avisos avisos;
    private final String sucursalId;
    private final Runnable alCambiar;
    private final Cargador carga = new Cargador();
    private final Node raiz;
    private final TablaDatos<RecepcionSurtidoService.PorRecibir> tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);

    public RecepcionVista(Navegador navegador, Runnable alCambiar) {
        this.ctx = navegador.contexto();
        this.supervisor = ctx.sesionActual().obtener().orElseThrow().usuario();
        this.dialogos = navegador.dialogos();
        this.avisos = navegador.avisos();
        this.sucursalId = supervisor.sucursalId();
        this.alCambiar = alCambiar;

        VBox pagina = Ui.pagina("Recepción de surtidos", sucursalId == null ? "Tu usuario no tiene una sucursal asignada."
                : "Confirma lo que llegó del almacén. Si algo faltó, llegó dañado o vino de más, anótalo: el administrador lo aclara.");
        tabla.setClave(RecepcionSurtidoService.PorRecibir::surtidoId);
        tabla.fecha("Enviado", RecepcionSurtidoService.PorRecibir::fecha, null).ancho(150);
        tabla.dosLineas("Surtido", RecepcionSurtidoService.PorRecibir::folio,
                p -> "CREDITO".equals(p.formaPago()) ? "A crédito" : "De contado").ancho(220);
        tabla.textoLargo("Productos", RecepcionVista::resumen).flexible(280);
        tabla.nodo("", p -> {
            Button recibir = Ui.boton("Recibir", "mdi2t-truck-check-outline", "accent", "small");
            recibir.setOnAction(e -> recibir(p));
            HBox h = new HBox(recibir);
            h.setAlignment(Pos.CENTER_RIGHT);
            return h;
        }).ancho(140).minimo(140);
        tabla.setAlActivar(this::recibir);
        tabla.setVacio(new EstadoVacio("mdi2t-truck-check-outline", "No hay surtidos por recibir.",
                "Cuando el almacén te envíe mercancía, confírmala aquí al llegar.").tono("exito"));
        VBox panel = Ui.panelTabla(null, tabla);
        pagina.getChildren().add(panel);
        raiz = Ui.ajustable(pagina, panel, 260);
    }

    /** Pocos productos se dicen todos; de un surtido grande, cuántos son y los primeros (completo sale al recibirlo). */
    private static String resumen(RecepcionSurtidoService.PorRecibir p) {
        // Un producto que salió de dos entradas del almacén es uno solo.
        List<String> cuales = juntas(p.lineas()).stream().map(RecepcionSurtidoService.LineaEnviada::productoId).distinct().toList();
        int total = cuales.size();
        int seDicen = total <= 3 ? total : 2;
        String primeros = String.join(" · ", cuales.stream().limit(seDicen)
                .map(id -> p.lineas().stream().filter(l -> l.productoId().equals(id)).findFirst().orElseThrow())
                .map(l -> l.producto() + " " + Cantidades.formatear(l.unidad(), enviadoDe(p, l))).toList());
        return total == seDicen ? primeros : total + " productos: " + primeros + " y " + (total - seDicen) + " más";
    }

    public Node nodo() {
        return raiz;
    }

    public void actualizar() {
        if (sucursalId == null) {
            tabla.setDatos(List.of());
            return;
        }
        tabla.cargando("Buscando surtidos por recibir…");
        carga.cargar(() -> ctx.admin().recepciones().pendientes(sucursalId, supervisor), tabla::setDatos,
                e -> tabla.error("No se pudieron cargar los surtidos.", Errores.mensaje(e), this::actualizar));
    }

    /** Suma lo escaneado llenando cada entrada hasta lo enviado; si llegó de más, se ve en la última. */
    static List<BigDecimal> repartir(List<BigDecimal> enviadas, List<BigDecimal> llevan, BigDecimal leido) {
        List<BigDecimal> quedan = new ArrayList<>(llevan);
        BigDecimal falta = leido;
        for (int i = 0; i < enviadas.size() && falta.signum() > 0; i++) {
            BigDecimal lugar = enviadas.get(i).subtract(quedan.get(i)).max(BigDecimal.ZERO);
            BigDecimal pone = i == enviadas.size() - 1 ? falta : falta.min(lugar);
            quedan.set(i, quedan.get(i).add(pone));
            falta = falta.subtract(pone);
        }
        return quedan;
    }

    /**
     * Un producto puede venir en dos renglones porque salió de dos entradas del almacén. Quien lo pesó todo junto escribe
     * el total en uno: si pasa de ese renglón y los otros siguen sin contar, se reparte solo. Lo que pase de todo lo enviado
     * queda en el último: dejarlo en uno y marcar completos los demás contaba mercancía que no llegó.
     *
     * @param enviadas lo enviado en cada renglón de ese producto
     * @return cuánto queda en cada uno, o vacío si no hay nada que repartir
     */
    static List<BigDecimal> repartirTotal(List<BigDecimal> enviadas, BigDecimal deEste, BigDecimal escrito) {
        if (enviadas.size() < 2 || escrito.compareTo(deEste) <= 0) {
            return List.of();
        }
        return repartir(enviadas, java.util.Collections.nCopies(enviadas.size(), BigDecimal.ZERO), escrito);
    }

    private static final java.util.regex.Pattern CON_CUANTOS =
            java.util.regex.Pattern.compile("(\\d{1,4}(?:[.,]\\d{1,3})?)\\s*\\*\\s*(\\D.*)");

    /** Los renglones que responden a lo escrito; primero los que faltan de contar (en ellos se busca casi siempre). */
    static List<Integer> porNombre(List<String> productos, List<String> ids, List<Boolean> sinContar, String escrito) {
        String busca = com.cremerias.puntoventa.ui.componentes.Texto.normalizar(escrito);
        if (busca.chars().noneMatch(Character::isLetter)) {
            return List.of(); // un código que no se conoce no es un nombre
        }
        List<Integer> todos = java.util.stream.IntStream.range(0, productos.size())
                .filter(i -> com.cremerias.puntoventa.ui.componentes.Texto.contiene(busca, productos.get(i))).boxed().toList();
        if (todos.isEmpty()) { // mal escrito, como en la caja: «oxaca», «lehce»
            todos = java.util.stream.IntStream.range(0, productos.size())
                    .filter(i -> com.cremerias.puntoventa.util.SuenaIgual.responde(escrito, productos.get(i))).boxed().toList();
        }
        List<Integer> faltan = todos.stream().filter(sinContar::get).toList();
        List<Integer> son = faltan.isEmpty() ? todos : faltan;
        // El mismo producto en dos entradas del almacén no es una duda: se va a la primera.
        return son.stream().map(ids::get).distinct().count() == 1 ? List.of(son.getFirst()) : son;
    }

    /** Las partes de un mismo producto, juntas: salteadas en la lista hacían contarlo dos veces. */
    static List<RecepcionSurtidoService.LineaEnviada> juntas(List<RecepcionSurtidoService.LineaEnviada> lineas) {
        java.util.Map<String, List<RecepcionSurtidoService.LineaEnviada>> porProducto = new java.util.LinkedHashMap<>();
        lineas.forEach(l -> porProducto.computeIfAbsent(l.productoId(), x -> new ArrayList<>()).add(l));
        return porProducto.values().stream().flatMap(List::stream).toList();
    }

    /** Por nombre, como viene en el ticket del surtido, sin separar las partes de un producto. */
    static List<RecepcionSurtidoService.LineaEnviada> porNombre(List<RecepcionSurtidoService.LineaEnviada> lineas) {
        java.util.Map<String, String> nombres = new java.util.HashMap<>();
        lineas.forEach(l -> nombres.putIfAbsent(l.productoId(), l.producto()));
        return juntas(lineas).stream().sorted(java.util.Comparator.comparing(
                (RecepcionSurtidoService.LineaEnviada l) -> nombres.get(l.productoId()), com.cremerias.puntoventa.ui.componentes.Texto.ORDEN)
                .thenComparing(RecepcionSurtidoService.LineaEnviada::productoId)).toList();
    }

    private void recibir(RecepcionSurtidoService.PorRecibir recibido) {
        RecepcionSurtidoService.PorRecibir p = new RecepcionSurtidoService.PorRecibir(recibido.surtidoId(), recibido.folio(),
                recibido.fecha(), recibido.sucursalId(), recibido.sucursal(), recibido.formaPago(), porNombre(recibido.lineas()));
        String trajo = ctx.admin().llegadas().encargados(p.surtidoId()).llevo();
        Dialogo d = new Dialogo("Recibir surtido " + p.folio(), "Cuenta cada producto y anota cuánto llegó bien. Si está completo, pulsa «Llegó completo» o la tecla +."
                + (trajo == null ? "" : " Lo trae " + trajo + "."), "mdi2t-truck-check-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(960);
        String recepcionId = Ids.nuevo();
        GridPane grid = new GridPane(14, 8);
        grid.getStyleClass().add("grid-surtido");
        for (double ancho : new double[]{240, 110, 160, 160, 160}) {
            ColumnConstraints col = new ColumnConstraints();
            col.setPrefWidth(ancho);
            col.setMinWidth(Region.USE_PREF_SIZE);
            grid.getColumnConstraints().add(col);
        }
        grid.getColumnConstraints().getFirst().setHgrow(Priority.ALWAYS);
        String[] titulos = {"Producto", "Enviado", "Llegó bien", "Diferencia", "¿Por qué?"};
        Label tituloPorQue = new Label();
        for (int i = 0; i < titulos.length; i++) {
            Label t = i == titulos.length - 1 ? tituloPorQue : new Label();
            t.setText(titulos[i]);
            t.getStyleClass().add("grid-surtido-encabezado");
            grid.add(t, i, 0);
        }
        TextField escaner = new TextField();
        List<TextField> campos = new ArrayList<>();
        List<Label> diferencias = new ArrayList<>();
        // Lo que no llegó en buen estado: si no llegó o llegó dañado (la central lo ve al aclarar).
        List<javafx.scene.control.ComboBox<PorQue>> motivos = new ArrayList<>();
        List<TextField> danadas = new ArrayList<>();
        // «Llegó completo» de cada renglón: está mientras el producto sigue sin contar.
        List<Button> completos = new ArrayList<>();
        boolean[] faltoContar = new boolean[1];
        // Se llegó a la cantidad buscando el producto: con Enter se regresa a buscar el siguiente que bajan del camión.
        boolean[] vieneDeBuscar = new boolean[1];
        boolean[] masPulsada = new boolean[1];
        Label resumen = new Label();
        // Lo que no venía en el surtido: producto → cuánto llegó. No entra a la existencia; decide la sede.
        java.util.Map<com.cremerias.puntoventa.model.ProductoCatalogo, BigDecimal> noVenia = new java.util.LinkedHashMap<>();
        List<String> fotos = new ArrayList<>();
        Button[] botonConfirmar = new Button[1];
        Runnable recalcular = () -> {
            int faltan = 0;
            int invalidas = 0;
            int sinContar = 0;
            int sobran = noVenia.size();
            for (int i = 0; i < p.lineas().size(); i++) {
                RecepcionSurtidoService.LineaEnviada l = p.lineas().get(i);
                String escrito = campos.get(i).getText();
                Optional<BigDecimal> llego = enKilos(l.unidad(), escrito, enviadoDe(p, l))
                        .or(() -> leer(l.unidad(), escrito));
                BigDecimal dif = llego.map(x -> l.enviada().subtract(x)).orElse(null);
                boolean invalida = llego.isEmpty();
                boolean pendiente = estaVacio(campos.get(i));
                campos.get(i).pseudoClassStateChanged(ERROR, invalida && (!pendiente || faltoContar[0]));
                completos.get(i).setVisible(pendiente);
                diferencias.get(i).setVisible(!pendiente);
                Label etiqueta = diferencias.get(i);
                var motivo = motivos.get(i);
                boolean conDiferencia = !invalida && dif.signum() > 0;
                motivo.setVisible(conDiferencia);
                boolean danado = motivo.getValue() == PorQue.DANADO;
                boolean lasDos = conDiferencia && motivo.getValue() == PorQue.LAS_DOS;
                danadas.get(i).getParent().setVisible(lasDos);
                danadas.get(i).getParent().setManaged(lasDos);
                if (!lasDos) {
                    danadas.get(i).pseudoClassStateChanged(ERROR, false);
                }
                if (pendiente) {
                    sinContar++;
                } else if (invalida) {
                    invalidas++;
                    Etiqueta.aplicar(etiqueta, "Escribe cuánto llegó", Etiqueta.Tono.PELIGRO);
                } else if (dif.signum() == 0) {
                    Etiqueta.aplicar(etiqueta, "Completo", Etiqueta.Tono.EXITO);
                } else if (dif.signum() < 0) {
                    sobran++;
                    Etiqueta.aplicar(etiqueta, "Sobran " + Cantidades.formatear(l.unidad(), dif.negate()), Etiqueta.Tono.INFO);
                } else {
                    faltan++;
                    Etiqueta.aplicar(etiqueta, danado ? "Dañado: " + Cantidades.formatear(l.unidad(), dif)
                            : (dif.compareTo(BigDecimal.ONE) == 0 ? "Falta " : "Faltan ") + Cantidades.formatear(l.unidad(), dif), danado ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.AVISO);
                }
            }
            tituloPorQue.setVisible(faltan > 0);
            if (botonConfirmar[0] != null) {
                botonConfirmar[0].setText(sinContar + invalidas > 0 || faltan + sobran == 0 ? "Confirmar lo que llegó"
                        : "Confirmar con diferencias");
            }
            resumen.setText(invalidas > 0 ? "Escribe cuánto llegó en los productos marcados. Si no llegó nada, pon 0."
                    : sinContar > 0 ? "Llevas contados " + (p.lineas().size() - sinContar) + " de " + p.lineas().size()
                    + ". Si de algo no llegó nada, pon 0."
                    : faltan + sobran == 0 ? "Ya contaste todo y llegó completo." : (faltan == 0 ? "" : faltantes(faltan)
                    + " Indica si no llegó o llegó dañado. ") + (sobran == 0 ? "" : "Aparta lo que llegó de más y no lo vendas "
                    + "todavía. ") + "La sede principal lo verá y decidirá.");
        };
        java.util.function.BooleanSupplier[] tomarLectura = new java.util.function.BooleanSupplier[1];
        java.util.function.IntConsumer juntarPesado = i -> {
            RecepcionSurtidoService.LineaEnviada l = p.lineas().get(i);
            enKilos(l.unidad(), campos.get(i).getText(), enviadoDe(p, l))
                    .ifPresent(kilos -> campos.get(i).setText(escribir(l.unidad(), kilos)));
            List<Integer> suyos = java.util.stream.IntStream.range(0, p.lineas().size())
                    .filter(k -> p.lineas().get(k).productoId().equals(l.productoId())).boxed().toList();
            if (estaVacio(campos.get(i)) || suyos.stream().anyMatch(k -> k != i && !estaVacio(campos.get(k)))) {
                return;
            }
            List<BigDecimal> quedan = leer(l.unidad(), campos.get(i).getText()).map(escrito -> repartirTotal(
                    suyos.stream().map(k -> p.lineas().get(k).enviada()).toList(), l.enviada(), escrito)).orElse(List.of());
            for (int k = 0; k < quedan.size(); k++) {
                campos.get(suyos.get(k)).setText(escribir(l.unidad(), quedan.get(k)));
            }
        };
        java.util.function.IntConsumer siguiente = i -> {
            // Antes de buscar la que falta: al repartir el total, su otra parte ya quedó contada
            juntarPesado.accept(i);
            int total = campos.size();
            Optional<TextField> falta = java.util.stream.IntStream.range(1, total).mapToObj(k -> campos.get((i + k) % total))
                    .filter(RecepcionVista::estaVacio).findFirst();
            boolean aBuscar = vieneDeBuscar[0];
            vieneDeBuscar[0] = false;
            if (aBuscar && falta.isPresent()) {
                escaner.requestFocus();
            } else {
                falta.ifPresentOrElse(TextField::requestFocus, botonConfirmar[0]::requestFocus);
            }
        };
        List<Node[]> renglones = new ArrayList<>();
        for (RecepcionSurtidoService.LineaEnviada l : p.lineas()) {
            Label nombre = new Label(l.producto());
            nombre.getStyleClass().add("celda-principal");
            nombre.setWrapText(true);
            Label enviada = new Label(Cantidades.formatear(l.unidad(), l.enviada()));
            TextField llego = new TextField();
            Campos.soloNumeros(llego, l.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? 3 : 0);
            llego.setPrefColumnCount(6);
            llego.setAlignment(Pos.CENTER_RIGHT);
            llego.getStyleClass().add("recepcion-llego");
            llego.setAccessibleText("Cantidad que llegó de " + l.producto());
            Label unidadLlego = new Label(l.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? "kg" : "pzas");
            unidadLlego.getStyleClass().add("unidad-campo");
            int renglon = campos.size();
            HBox celda = new HBox(6, llego, unidadLlego);
            celda.setAlignment(Pos.CENTER_LEFT);
            Label diferencia = Etiqueta.de("Completo", Etiqueta.Tono.EXITO);
            Button completo = Ui.boton("Llegó completo", "mdi2c-check", "small");
            completo.setAccessibleText("Llegó completo: " + l.producto());
            completo.setMinWidth(Region.USE_PREF_SIZE);
            completo.setOnAction(e -> {
                if (tomarLectura[0].getAsBoolean()) {
                    return;
                }
                // Sus otras partes son el mismo montón: contarlo una vez basta, si ninguna se ha escrito. Con otra
                // caducidad es otro montón: ese se cuenta aparte.
                List<Integer> suyos = java.util.stream.IntStream.range(0, p.lineas().size())
                        .filter(k -> p.lineas().get(k).productoId().equals(l.productoId())
                                && p.lineas().get(k).producto().equals(l.producto())).boxed().toList();
                boolean todoJunto = suyos.stream().allMatch(k -> estaVacio(campos.get(k)));
                for (int k : todoJunto ? suyos : List.of(renglon)) {
                    campos.get(k).setText(escribir(l.unidad(), p.lineas().get(k).enviada()));
                }
                // Al siguiente sin contar; el cursor queda en la cantidad, no en el botón, para no darlos por buenos de corrido.
                siguiente.accept(renglon);
            });
            completos.add(completo);
            javafx.scene.layout.StackPane estado = new javafx.scene.layout.StackPane(diferencia, completo);
            estado.setAlignment(Pos.CENTER_LEFT);
            var motivo = new javafx.scene.control.ComboBox<>(javafx.collections.FXCollections.observableArrayList(
                    PorQue.values()));
            motivo.setValue(PorQue.NO_LLEGO);
            motivo.setMaxWidth(Double.MAX_VALUE);
            motivo.setAccessibleText("Por qué no llegó completo " + l.producto());
            motivo.setVisible(false);
            motivo.valueProperty().addListener((o, a, b) -> recalcular.run());
            campos.add(llego);
            llego.focusedProperty().addListener((o, a, b) -> {
                if (!b) {
                    juntarPesado.accept(renglon);
                }
            });
            llego.textProperty().addListener((o, a, b) -> {
                d.limpiarError();
                recalcular.run();
            });
            diferencias.add(diferencia);
            motivos.add(motivo);
            TextField danada = new TextField();
            Campos.soloNumeros(danada, l.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? 3 : 0);
            danada.setPrefColumnCount(4);
            danada.getStyleClass().add("recepcion-danada");
            danada.setAlignment(Pos.CENTER_RIGHT);
            danada.setAccessibleText("Cuánto llegó dañado de " + l.producto());
            danada.textProperty().addListener((o, a, b) -> {
                danada.pseudoClassStateChanged(ERROR, false);
                d.limpiarError();
            });
            Label unidadDanada = new Label(l.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? "kg dañados" : "dañadas");
            unidadDanada.getStyleClass().add("unidad-campo");
            HBox filaDanada = new HBox(6, danada, unidadDanada);
            filaDanada.setAlignment(Pos.CENTER_LEFT);
            danadas.add(danada);
            List<RecepcionSurtidoService.LineaEnviada> partes = p.lineas().stream()
                    .filter(x -> x.productoId().equals(l.productoId())).toList();
            VBox queEs = new VBox(nombre);
            queEs.setAlignment(Pos.CENTER_LEFT);
            if (partes.size() > 1) {
                Label parte = new Label("Parte " + (partes.indexOf(l) + 1) + " de " + partes.size() + " · en total "
                        + Cantidades.formatear(l.unidad(), partes.stream()
                        .map(RecepcionSurtidoService.LineaEnviada::enviada).reduce(BigDecimal.ZERO, BigDecimal::add)));
                parte.getStyleClass().add("celda-secundaria");
                parte.setWrapText(true);
                queEs.getChildren().add(parte);
                llego.setTooltip(new javafx.scene.control.Tooltip((l.unidad() == com.cremerias.puntoventa.model.Unidad.KG
                        ? "Si lo pesaste todo junto" : "Si lo contaste todo junto") + ", escribe el total: se reparte solo"));
            }
            renglones.add(new Node[]{queEs, enviada, celda, estado, new VBox(6, motivo, filaDanada)});
        }
        int[] fila = {1};
        new com.cremerias.puntoventa.ui.componentes.PorTandas().dibujar(renglones, r -> grid.addRow(fila[0]++, r));
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        d.ajustarLista(scroll, grid, 300, 180, 520);
        scroll.getStyleClass().add("scroll-surtido");
        // Verificar con el lector: cada escaneo suma a su producto. Lo ya contado se queda.
        List<com.cremerias.puntoventa.model.ProductoCatalogo> catalogo = ctx.admin().productos().listar();
        escaner.setPromptText("Escanea o escribe el nombre de lo que vas bajando y Enter  (12*código suma doce)");
        escaner.setAccessibleText("Escanear o buscar lo que llegó");
        escaner.getStyleClass().add("recepcion-buscar");
        HBox.setHgrow(escaner, Priority.ALWAYS);
        Runnable[] dibujarNoVenia = new Runnable[1];
        java.util.function.BooleanSupplier[] agregarNoVenia = new java.util.function.BooleanSupplier[1];
        Label lectura = new Label();
        lectura.getStyleClass().add("campo-ayuda");
        lectura.setWrapText(true);
        lectura.managedProperty().bind(lectura.textProperty().isNotEmpty());
        HBox filaEscaner = new HBox(8, new org.kordamp.ikonli.javafx.FontIcon("mdi2b-barcode-scan"), escaner);
        filaEscaner.setAlignment(Pos.CENTER_LEFT);
        VBox bloqueEscaner = new VBox(6, filaEscaner, lectura);
        bloqueEscaner.getStyleClass().add("surtido-captura");
        // Un producto puede venir en varias entradas: lo leído llena la primera y lo que sobre pasa a la siguiente.
        java.util.function.BiConsumer<String, BigDecimal> sumarA = (productoId, cuanto) -> {
            List<Integer> suyos = java.util.stream.IntStream.range(0, p.lineas().size())
                    .filter(i -> p.lineas().get(i).productoId().equals(productoId)).boxed().toList();
            List<BigDecimal> enviadas = suyos.stream().map(i -> p.lineas().get(i).enviada()).toList();
            List<BigDecimal> llevan = suyos.stream().map(i -> leer(p.lineas().get(i).unidad(), campos.get(i).getText())
                    .orElse(BigDecimal.ZERO)).toList();
            List<BigDecimal> quedan = repartir(enviadas, llevan, cuanto);
            RecepcionSurtidoService.LineaEnviada l = p.lineas().get(suyos.getFirst());
            for (int k = 0; k < suyos.size(); k++) {
                if (quedan.get(k).compareTo(llevan.get(k)) != 0 || estaVacio(campos.get(suyos.get(k)))) {
                    campos.get(suyos.get(k)).setText(escribir(l.unidad(), quedan.get(k)));
                }
            }
            lectura.setText("✓ " + l.producto() + " · van "
                    + Cantidades.formatear(l.unidad(), quedan.stream().reduce(BigDecimal.ZERO, BigDecimal::add)) + " de "
                    + Cantidades.formatear(l.unidad(), enviadas.stream().reduce(BigDecimal.ZERO, BigDecimal::add)));
        };
        java.util.function.Consumer<String> sumarLeido = texto -> {
            var leida = com.cremerias.puntoventa.service.admin.LecturaCodigo.interpretar(texto, catalogo).orElse(null);
            if (leida == null) {
                // «12*crema»: también con el nombre
                java.util.regex.Matcher conCuantos = CON_CUANTOS.matcher(texto.strip());
                boolean trae = conCuantos.matches();
                String nombre = trae ? conCuantos.group(2) : texto;
                List<Integer> son = porNombre(p.lineas().stream().map(RecepcionSurtidoService.LineaEnviada::producto).toList(),
                        p.lineas().stream().map(RecepcionSurtidoService.LineaEnviada::productoId).toList(),
                        campos.stream().map(RecepcionVista::estaVacio).toList(), nombre);
                if (son.isEmpty()) {
                    lectura.setText(texto.chars().noneMatch(Character::isLetter)
                            ? "✗ No hay un producto con el código o clave «" + texto.strip() + "»."
                            : "✗ «" + texto.strip() + "» no viene en este surtido. Si sí llegó, anótalo abajo en «Llegó algo que no venía».");
                } else if (son.size() > 1) {
                    lectura.setText("Hay " + son.size() + ": " + String.join(" · ", son.stream().limit(5)
                            .map(i -> p.lineas().get(i).producto()).toList()) + (son.size() > 5 ? "…" : ".") + " Escribe un poco más.");
                    escaner.setText(texto.strip());
                    escaner.end();
                } else if (trae) {
                    sumarA.accept(p.lineas().get(son.getFirst()).productoId(),
                            new BigDecimal(conCuantos.group(1).replace(',', '.')));
                } else {
                    var l = p.lineas().get(son.getFirst());
                    BigDecimal enTotal = enviadoDe(p, l);
                    lectura.setText(l.producto() + ": mandaron " + Cantidades.formatear(l.unidad(), l.enviada())
                            + (enTotal.compareTo(l.enviada()) == 0 ? "" : " en esta parte, "
                            + Cantidades.formatear(l.unidad(), enTotal) + " en total")
                            + ". Escribe cuánto llegó y Enter, o pulsa + si está completo.");
                    vieneDeBuscar[0] = true;
                    campos.get(son.getFirst()).requestFocus();
                    campos.get(son.getFirst()).selectAll();
                }
                return;
            }
            if (leida.pidePeso()) {
                lectura.setText(leida.producto().nombre() + " es a granel: escribe abajo el peso que llegó.");
                for (int i = 0; i < p.lineas().size(); i++) {
                    if (p.lineas().get(i).productoId().equals(leida.producto().id()) && estaVacio(campos.get(i))) {
                        vieneDeBuscar[0] = true;
                        campos.get(i).requestFocus();
                        break;
                    }
                }
                return;
            }
            if (p.lineas().stream().noneMatch(l -> l.productoId().equals(leida.producto().id()))) {
                noVenia.merge(leida.producto(), leida.cantidadBase(), BigDecimal::add);
                dibujarNoVenia[0].run();
                lectura.setText("! " + leida.producto().nombre() + " no venía en este surtido: quedó anotado abajo. Apártalo.");
                return;
            }
            sumarA.accept(leida.producto().id(), leida.cantidadBase());
        };
        escaner.setOnAction(e -> {
            String texto = escaner.getText();
            if (texto != null && !texto.isBlank()) {
                escaner.clear();
                sumarLeido.accept(texto);
            }
        });
        // Un código leído con el cursor en una cantidad o en un botón se cuenta; no se queda como cantidad ni confirma.
        LecturaSuelta suelta = new LecturaSuelta();
        TextField[] dondeCayo = new TextField[1];
        String[] loQueTenia = new String[1];
        d.addEventFilter(javafx.scene.input.KeyEvent.KEY_TYPED, e -> {
            Node foco = d.getScene() == null ? null : d.getScene().getFocusOwner();
            int i = campos.indexOf(foco);
            // En el teclado de números, «+» es «Llegó completo». Dejarla apretada no da por buenos los demás.
            if ("+".equals(e.getCharacter()) && i >= 0) {
                e.consume();
                if (!masPulsada[0]) {
                    masPulsada[0] = true;
                    if (estaVacio(campos.get(i))) {
                        completos.get(i).fire();
                    } else {
                        siguiente.accept(i); // ya estaba contado
                    }
                }
                return;
            }
            if ((i >= 0 || foco instanceof javafx.scene.control.ButtonBase)
                    && suelta.tecla(e.getCharacter(), System.currentTimeMillis())) {
                dondeCayo[0] = i < 0 ? null : campos.get(i);
                loQueTenia[0] = i < 0 ? null : campos.get(i).getText();
            }
        });
        d.addEventFilter(javafx.scene.input.KeyEvent.KEY_RELEASED, e -> masPulsada[0] = false);
        tomarLectura[0] = () -> {
            String codigo = suelta.tomar(System.currentTimeMillis());
            if (codigo == null) {
                return false;
            }
            if (dondeCayo[0] != null) {
                dondeCayo[0].setText(loQueTenia[0]);
            }
            escaner.requestFocus();
            sumarLeido.accept(codigo);
            return true;
        };
        VBox bloqueNoVenia = bloqueNoVenia(d, p, catalogo, noVenia, campos, dibujarNoVenia, recalcular, agregarNoVenia);
        TextField notas = new TextField();
        notas.setPromptText("Ej. La caja de crema venía golpeada");
        resumen.setWrapText(true);
        resumen.getStyleClass().add("campo-ayuda");
        Region campoFotos = Formulario.opcional("Fotos", com.cremerias.puntoventa.ui.componentes.FotosSurtido.agregar(d, fotos));
        Region campoNotas = Formulario.opcional("Notas", notas);
        campoFotos.setMinWidth(Region.USE_PREF_SIZE);
        campoNotas.setMinWidth(180);
        HBox.setHgrow(campoNotas, Priority.ALWAYS);
        // Casi nunca se usan: cerradas dejan ese alto a la lista, que puede traer muchos productos.
        HBox fotosYNotas = new HBox(20, campoFotos, campoNotas);
        fotosYNotas.setVisible(false);
        fotosYNotas.setManaged(false);
        Button abrirNotas = new Button("Agregar fotos o notas", new org.kordamp.ikonli.javafx.FontIcon("mdi2c-camera-plus-outline"));
        abrirNotas.getStyleClass().add("small");
        abrirNotas.setMinWidth(Region.USE_PREF_SIZE);
        abrirNotas.setTooltip(new javafx.scene.control.Tooltip("Hace que la sede vea cómo llegó la mercancía"));
        abrirNotas.setOnAction(e -> {
            fotosYNotas.setVisible(true);
            fotosYNotas.setManaged(true);
            abrirNotas.setVisible(false);
            abrirNotas.setManaged(false);
            notas.requestFocus();
        });
        resumen.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(resumen, Priority.ALWAYS);
        // Los dos botones y el resumen en un renglón: el alto es para la lista.
        Node llegoOtro = bloqueNoVenia.getChildren().removeFirst();
        bloqueNoVenia.managedProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(() -> bloqueNoVenia.getChildren().stream()
                .anyMatch(Node::isVisible), bloqueNoVenia.getChildren().stream().map(Node::visibleProperty)
                .toArray(javafx.beans.Observable[]::new)));
        HBox pieLista = new HBox(12, resumen, llegoOtro, abrirNotas);
        pieLista.setAlignment(Pos.CENTER_LEFT);
        d.setContenido(bloqueEscaner, scroll, pieLista, bloqueNoVenia, fotosYNotas);
        recalcular.run();

        java.util.Set<String> muchoAceptado = new java.util.HashSet<>();
        Runnable confirmar = () -> {
            if (tomarLectura[0].getAsBoolean()) {
                return;
            }
            if (!agregarNoVenia[0].getAsBoolean()) {
                return; // ahí mismo dice qué falta
            }
            java.util.stream.IntStream.range(0, campos.size()).forEach(juntarPesado); // con Enter el cursor no sale del campo
            List<Integer> pendientes = java.util.stream.IntStream.range(0, campos.size())
                    .filter(i -> estaVacio(campos.get(i))).boxed().toList();
            if (!pendientes.isEmpty()) {
                faltoContar[0] = true;
                recalcular.run();
                d.mostrarError((pendientes.size() == 1 ? "Falta contar " + p.lineas().get(pendientes.getFirst()).producto()
                        : "Faltan por contar " + pendientes.size() + " productos") + ". Si no llegó nada, pon 0.");
                campos.get(pendientes.getFirst()).requestFocus();
                return;
            }
            List<RecepcionSurtidoService.LineaRecibida> lineas = new ArrayList<>();
            List<LlegadaSurtidoService.DeMas> deMas = new ArrayList<>();
            noVenia.forEach((producto, cantidad) -> deMas.add(new LlegadaSurtidoService.DeMas(producto.id(), cantidad)));
            for (int i = 0; i < p.lineas().size(); i++) {
                RecepcionSurtidoService.LineaEnviada l = p.lineas().get(i);
                Optional<BigDecimal> llego = leer(l.unidad(), campos.get(i).getText());
                if (llego.isEmpty()) {
                    d.mostrarError("Escribe cuánto llegó de " + l.producto() + ". Si no llegó nada, pon 0.");
                    campos.get(i).requestFocus();
                    return;
                }
                // «500» por «50»: lo que llega de más lo aclara la sede, y un dedazo la pone a buscar mercancía que no existe.
                String escrito = i + ":" + campos.get(i).getText();
                if (l.enviada().signum() > 0 && llego.get().compareTo(l.enviada().multiply(BigDecimal.valueOf(3))) >= 0
                        && muchoAceptado.add(escrito)) {
                    d.mostrarError("¿De verdad llegaron " + Cantidades.formatear(l.unidad(), llego.get()) + " de " + l.producto()
                            + "? Mandaron " + Cantidades.formatear(l.unidad(), l.enviada()) + ". Si está bien, pulsa «"
                            + botonConfirmar[0].getText() + "» otra vez.");
                    campos.get(i).requestFocus();
                    return;
                }
                if (llego.get().compareTo(l.enviada()) > 0) {
                    deMas.add(new LlegadaSurtidoService.DeMas(l.productoId(), llego.get().subtract(l.enviada())));
                }
                BigDecimal bien = llego.get().min(l.enviada());
                PorQue porQue = motivos.get(i).getValue();
                BigDecimal danada = null;
                if (porQue == PorQue.LAS_DOS && bien.compareTo(l.enviada()) < 0) {
                    BigDecimal faltan = l.enviada().subtract(bien);
                    danada = leer(l.unidad(), danadas.get(i).getText()).orElse(BigDecimal.ZERO);
                    if (danada.signum() <= 0 || danada.compareTo(faltan) >= 0) {
                        danadas.get(i).pseudoClassStateChanged(ERROR, true);
                        d.mostrarError("De " + l.producto() + " faltan " + Cantidades.formatear(l.unidad(), faltan)
                                + ". Escribe cuántas de esas llegaron dañadas; las demás quedan como que no llegaron.");
                        danadas.get(i).requestFocus();
                        return;
                    }
                }
                lineas.add(new RecepcionSurtidoService.LineaRecibida(l.surtidoDetalleId(), bien,
                        porQue == PorQue.DANADO ? RecepcionSurtidoService.Motivo.DANADO : RecepcionSurtidoService.Motivo.NO_LLEGO,
                        danada));
            }
            String texto = notas.getText();
            Runnable registrar = () -> d.enviar(() -> ctx.admin().recepciones().recibir(recepcionId, p.surtidoId(), lineas,
                    texto, deMas, List.copyOf(fotos), supervisor), folio -> {
                d.cerrar();
                long menos = 0;
                for (int i = 0; i < lineas.size(); i++) {
                    menos += lineas.get(i).recibida().compareTo(p.lineas().get(i).enviada()) < 0 ? 1 : 0;
                }
                avisos.exito((menos == 0 ? "Surtido " + p.folio() + " recibido. Ya se puede vender."
                        : "Recibido. La sede ya sabe que " + (menos == 1 ? "1 producto no llegó completo."
                        : menos + " productos no llegaron completos."))
                        + (deMas.isEmpty() ? "" : " Aparta lo que llegó de más: la sede decide."));
                ctx.catalogo().recargar();
                ctx.sincronizador().revisarAhora();
                actualizar();
                alCambiar.run();
            });
            // Varias computadoras en la sucursal: solo una puede recibir el surtido. Se aparta en la nube
            // antes de guardar; si otra ya lo tiene, se avisa y se pregunta.
            d.enviar(() -> ctx.sincronizador().apartar(Apartados.RECEPCION_SURTIDO, p.surtidoId()), apartado -> {
                switch (apartado.estado()) {
                    case DE_OTRA_CAJA -> {
                        // Si allá sí se guardó, baja en unos segundos y aquí ya no deja recibirlo.
                        ctx.sincronizador().revisarAhora();
                        DialogoConfirmacion.mostrar(dialogos, "Ya lo están haciendo en otra computadora",
                                apartado.otraCaja() + " empezó primero a recibirlo o a cancelarlo. Regresa y espera unos "
                                        + "segundos: cuando termine, se quita solo de la lista.\n\nSi lo recibes también aquí, "
                                        + "lo que falte se cuenta doble. Hazlo solo si allá no se guardó y ya no lo van a hacer, "
                                        + "por ejemplo si esa computadora se descompuso.", "Recibir de todos modos", true, registrar);
                    }
                    case SIN_COMPROBAR -> confirmarSinConexion(p, registrar);
                    default -> registrar.run();
                }
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        botonConfirmar[0] = d.agregarBoton("Confirmar lo que llegó", "mdi2c-check", confirmar, "accent");
        recalcular.run();
        d.setAlCancelar(d::cerrar);
        // Enter en el escáner suma la pieza leída; nunca confirma la recepción.
        d.setAlConfirmar(() -> {
            if (d.getScene() != null && d.getScene().getFocusOwner() == escaner) {
                escaner.getOnAction().handle(new javafx.event.ActionEvent(escaner, escaner));
                return;
            }
            if (tomarLectura[0].getAsBoolean()) {
                return;
            }
            // Enter en una cantidad pasa a la que falta; registrar siempre es con el botón, nunca a media captura.
            int i = d.getScene() == null ? -1 : campos.indexOf(d.getScene().getFocusOwner());
            if (i >= 0) {
                siguiente.accept(i);
            } else {
                botonConfirmar[0].requestFocus();
            }
        });
        d.vigilarCambios(campos.toArray(TextField[]::new));
        d.vigilarCambios(motivos.toArray(javafx.scene.Node[]::new));
        d.vigilarCambios(notas);
        d.setAlEscanear(escaner);
        d.setFocoInicial(campos.isEmpty() ? botonConfirmar[0] : campos.getFirst());
        dialogos.mostrar(d);
    }

    /** Lo que llegó y no estaba en el surtido: un botón que abre la captura y la lista de lo anotado. */
    private VBox bloqueNoVenia(Dialogo d, RecepcionSurtidoService.PorRecibir p, List<ProductoCatalogo> catalogo,
                               java.util.Map<ProductoCatalogo, BigDecimal> noVenia, List<TextField> campos, Runnable[] dibujar,
                               Runnable recalcular, java.util.function.BooleanSupplier[] agregarPendiente) {
        javafx.scene.control.ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(catalogo);
        producto.setId("no-venia-producto");
        producto.setMinWidth(160);
        producto.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(producto, Priority.ALWAYS);
        TextField cantidad = new TextField();
        cantidad.setId("no-venia-cantidad");
        cantidad.setPromptText("¿Cuánto llegó?");
        cantidad.setPrefColumnCount(9);
        cantidad.setMinWidth(Region.USE_PREF_SIZE); // con la letra grande cede el nombre, no donde se escribe
        Campos.soloNumeros(cantidad, 3);
        Label unidad = new Label();
        unidad.getStyleClass().add("unidad-campo");
        producto.valueProperty().addListener((o, x, y) -> unidad.setText(y == null ? ""
                : y.unidad() == com.cremerias.puntoventa.model.Unidad.KG ? "kg" : "pzas"));
        unidad.setMinWidth(Region.USE_PREF_SIZE);
        // Elegido el producto, lo que sigue es cuánto: se quedaba en el nombre y ahí se escribía la cantidad
        Runnable aCantidad = () -> javafx.application.Platform.runLater(() -> {
            Node foco = producto.getScene() == null ? null : producto.getScene().getFocusOwner();
            if (producto.getValue() != null && !producto.isShowing() && (foco == producto || foco == producto.getEditor())) {
                cantidad.requestFocus();
            }
        });
        producto.valueProperty().addListener((o, x, y) -> aCantidad.run());
        producto.showingProperty().addListener((o, x, abierta) -> aCantidad.run());
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        Label error = new Label();
        error.getStyleClass().add("campo-error");
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);
        HBox fila = new HBox(8, producto, cantidad, unidad, agregar);
        fila.setAlignment(Pos.CENTER_LEFT);
        VBox captura = new VBox(4, fila, error);
        captura.managedProperty().bind(captura.visibleProperty());
        captura.setVisible(false);
        Button abrir = Ui.boton("Llegó algo que no venía", "mdi2p-package-variant-closed-plus", "small");
        abrir.setMinWidth(Region.USE_PREF_SIZE);
        abrir.managedProperty().bind(abrir.visibleProperty());
        abrir.setOnAction(e -> {
            abrir.setVisible(false);
            captura.setVisible(true);
            producto.requestFocus();
        });
        VBox lista = new VBox(4);
        lista.managedProperty().bind(lista.visibleProperty());
        dibujar[0] = () -> {
            lista.getChildren().clear();
            noVenia.forEach((x, cuanto) -> {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setAccessibleText("Quitar " + x.nombre());
                quitar.setOnAction(e -> {
                    noVenia.remove(x);
                    dibujar[0].run();
                });
                lista.getChildren().add(PanelDetalle.filaLista(x.nombre(), "No venía en el surtido",
                        Cantidades.formatear(x.unidad(), cuanto), quitar));
            });
            lista.setVisible(!noVenia.isEmpty());
            if (!noVenia.isEmpty()) {
                d.marcarCambios();
            }
            recalcular.run();
        };
        agregarPendiente[0] = () -> {
            String escrito = cantidad.getText();
            if (!SelectorProducto.pendiente(producto) && (escrito == null || escrito.isBlank())) {
                return true;
            }
            ProductoCatalogo x = SelectorProducto.valor(producto);
            Optional<BigDecimal> cuanto = x == null ? Optional.empty() : leer(x.unidad(), escrito).filter(c -> c.signum() > 0);
            int renglon = -1;
            for (int i = 0; x != null && i < p.lineas().size(); i++) {
                if (p.lineas().get(i).productoId().equals(x.id())) {
                    renglon = i;
                }
            }
            String problema = x == null ? SelectorProducto.falta(producto)
                    : renglon >= 0 ? x.nombre() + " sí viene en el surtido: escribe arriba todo lo que llegó."
                    : cuanto.isEmpty() ? "Escribe cuánto llegó de " + x.nombre() + "." : null;
            error.setText(problema == null ? "" : problema);
            error.setVisible(problema != null);
            if (problema != null) {
                if (renglon >= 0) {
                    producto.getEditor().clear();
                    producto.setValue(null);
                    cantidad.clear();
                    campos.get(renglon).requestFocus();
                }
                return false;
            }
            noVenia.merge(x, cuanto.get(), BigDecimal::add);
            producto.getEditor().clear();
            producto.setValue(null);
            cantidad.clear();
            dibujar[0].run();
            producto.requestFocus();
            return true;
        };
        agregar.setOnAction(e -> agregarPendiente[0].getAsBoolean());
        cantidad.setOnAction(e -> agregarPendiente[0].getAsBoolean());
        lista.setVisible(false);
        return new VBox(8, abrir, captura, lista);
    }

    /** Sin internet no se puede saber si otra computadora ya lo recibió: se pregunta antes de seguir. */
    private void confirmarSinConexion(RecepcionSurtidoService.PorRecibir p, Runnable registrar) {
        Dialogo c = new Dialogo("¿Recibir sin internet?", "Surtido " + p.folio(), "mdi2w-wifi-off", Dialogo.Tono.ADVERTENCIA);
        c.setPrefWidth(500);
        Label texto = new Label("No hay conexión con la nube, así que no se puede comprobar si otra computadora de la "
                + "sucursal ya recibió este surtido. Si dos computadoras lo reciben, las diferencias se cuentan doble.\n\n"
                + "Continúa solo si estás seguro de que nadie más lo está recibiendo.");
        texto.setWrapText(true);
        c.setContenido(texto);
        c.agregarBoton("Cancelar", null, c::cancelar, "flat");
        var seguir = c.agregarBoton("Recibir aquí", "mdi2c-check", () -> {
            c.cerrar();
            registrar.run();
        }, "accent");
        c.setAlCancelar(c::cerrar);
        c.setFocoInicial(seguir);
        dialogos.mostrar(c);
    }

    /** Todo lo enviado de ese producto, sumando sus partes. */
    private static BigDecimal enviadoDe(RecepcionSurtidoService.PorRecibir p, RecepcionSurtidoService.LineaEnviada l) {
        return p.lineas().stream().filter(x -> x.productoId().equals(l.productoId()))
                .map(RecepcionSurtidoService.LineaEnviada::enviada).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Sin nada escrito el producto sigue sin contar; un 0 sí es una cuenta: no llegó nada. */
    private static boolean estaVacio(TextField campo) {
        return campo.getText() == null || campo.getText().isBlank();
    }

    private static String faltantes(int faltan) {
        return faltan == 1 ? "Falta 1 producto." : "Faltan " + faltan + " productos.";
    }

    /**
     * Aquí lo de granel se escribe en kilos, igual que se ve en «Enviado» (42.5 kg), y no en gramos como en
     * el resto: al recibir se compara contra lo enviado y escribir 42500 confundía.
     */
    private static String escribir(com.cremerias.puntoventa.model.Unidad unidad, BigDecimal cantidad) {
        if (unidad != com.cremerias.puntoventa.model.Unidad.KG) {
            return Cantidades.aCaptura(unidad, cantidad);
        }
        return cantidad.setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /**
     * En el resto del sistema el peso va en gramos: si de 8 kg escriben «8000», son 8 kilos y no 7992 de más. Solo cuando
     * no cabe duda: sin punto y más de veinte veces lo enviado.
     */
    static Optional<BigDecimal> enKilos(com.cremerias.puntoventa.model.Unidad unidad, String escrito, BigDecimal enviado) {
        if (unidad != com.cremerias.puntoventa.model.Unidad.KG || escrito == null || !escrito.strip().matches("\\d{3,6}")) {
            return Optional.empty();
        }
        BigDecimal n = new BigDecimal(escrito.strip());
        return n.compareTo(enviado.multiply(BigDecimal.valueOf(20))) > 0 ? Optional.of(n.movePointLeft(3)) : Optional.empty();
    }

    private static Optional<BigDecimal> leer(com.cremerias.puntoventa.model.Unidad unidad, String texto) {
        if (unidad != com.cremerias.puntoventa.model.Unidad.KG) {
            return Cantidades.desdeCaptura(unidad, texto);
        }
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        try {
            BigDecimal kilos = new BigDecimal(texto.replace(",", ".").strip());
            return kilos.signum() < 0 ? Optional.empty() : Optional.of(kilos.setScale(3, java.math.RoundingMode.HALF_UP));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
