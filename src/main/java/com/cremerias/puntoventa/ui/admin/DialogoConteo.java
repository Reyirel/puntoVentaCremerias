package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.admin.ConteoService;
import com.cremerias.puntoventa.service.admin.LecturaCodigo;
import com.cremerias.puntoventa.sync.EstadoCajas;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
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

    /** Lo que había al imprimir la hoja de cada lugar. Se cuenta con ella y se anota después: en medio se sigue vendiendo. */
    private record Hoja(java.time.LocalDateTime cuando, long ultimo, Map<String, BigDecimal> habia) {

        ConteoService.Momento momento() {
            return new ConteoService.Momento(cuando.atZone(java.time.ZoneId.systemDefault()).toInstant(), ultimo);
        }

        /** Lo que había al imprimirla, ya sin lo que otra caja había vendido antes y todavía no subía. */
        BigDecimal alImprimir(AdminContexto a, String lugarId, ProductoCatalogo p) {
            return p.unidad().normalizar(habia.get(p.id()).add(a.admin().conteos().llegoTarde(p.id(), lugarId, momento())));
        }
    }

    private static final Map<String, Hoja> HOJAS = new java.util.concurrent.ConcurrentHashMap<>();
    /** También se guarda en esta computadora: entre imprimir y anotar se puede cerrar el programa. */
    private static final String HOJA_GUARDADA = "conteo.hoja.";
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private static void recordar(AdminContexto a, String lugarId, Hoja hoja) {
        var nodo = JSON.createObjectNode().put("cuando", hoja.cuando().toString()).put("ultimo", hoja.ultimo());
        var habia = nodo.putObject("habia");
        hoja.habia().forEach((producto, cuanto) -> habia.put(producto, cuanto.toPlainString()));
        a.ctx().database().con(c -> {
            new com.cremerias.puntoventa.repository.ConfigLocalRepository().guardar(c, HOJA_GUARDADA + lugarId, nodo.toString());
            return null;
        });
    }

    /** La hoja que se imprimió para ese lugar; nulo si no hay o no se puede leer. */
    private static Hoja hojaDe(AdminContexto a, String lugarId) {
        try {
            String guardada = a.ctx().database().con(c -> new com.cremerias.puntoventa.repository.ConfigLocalRepository()
                    .obtener(c, HOJA_GUARDADA + lugarId)).orElse(null);
            if (guardada == null) {
                return null;
            }
            var nodo = JSON.readTree(guardada);
            Map<String, BigDecimal> habia = new java.util.concurrent.ConcurrentHashMap<>();
            nodo.path("habia").fields().forEachRemaining(x -> habia.put(x.getKey(), new BigDecimal(x.getValue().asText())));
            return new Hoja(java.time.LocalDateTime.parse(nodo.path("cuando").asText()),
                    // Las impresas antes de que se guardara este dato: no se sabe qué llegó tarde.
                    nodo.path("ultimo").asLong(Long.MAX_VALUE), habia);
        } catch (com.fasterxml.jackson.core.JsonProcessingException | RuntimeException e) {
            return null;
        }
    }

    private record Resultado(int hechos, List<String> fallas) {
    }

    /** Un producto contado. */
    private static final class Renglon {
        final ProductoCatalogo producto;
        /** Lo que había en el momento de contarlo: lo que se venda después no cambia lo que faltó o sobró. */
        BigDecimal sistema;
        /** Cuándo se escribió lo contado; nulo si todavía no. */
        ConteoService.Momento momento;
        final Label segunSistema = new Label();
        final TextField contado = new TextField();
        final Label diferencia = new Label();
        /** Por qué toca contarlo hoy; nulo si se escaneó. En blanco no se guarda. */
        final String razon;

        Renglon(ProductoCatalogo producto, BigDecimal sistema, String razon) {
            this.razon = razon;
            this.producto = producto;
            habia(sistema);
        }

        void habia(BigDecimal cuanto) {
            sistema = cuanto;
            segunSistema.setText(producto.unidad() == Unidad.KG
                    // En gramos, igual que lo que se escribe al lado.
                    ? Texto.numero(Long.parseLong(Cantidades.aCaptura(Unidad.KG, cuanto))) + " g"
                    : Cantidades.formatear(producto.unidad(), cuanto));
        }

        /** Borrado y sin escribir de nuevo: no es lo mismo que contar cero. */
        boolean enBlanco() {
            return contado.getText() == null || contado.getText().isBlank();
        }

        boolean sinContar() {
            return razon != null && enBlanco();
        }

        BigDecimal contado() {
            return Cantidades.desdeCaptura(producto.unidad(), contado.getText()).orElse(BigDecimal.ZERO);
        }

        BigDecimal diferencia() {
            return contado().subtract(sistema);
        }
    }

    /** Diez veces más o menos de lo que se esperaba: casi siempre es un error al escribir. */
    private static boolean muyDistinto(Renglon x) {
        BigDecimal menor = x.contado().min(x.sistema);
        return x.contado().signum() > 0 && x.sistema.signum() > 0
                && menor.multiply(BigDecimal.TEN).compareTo(x.contado().max(x.sistema)) < 0;
    }

    /** Se vendió o llegó algo entre imprimir la hoja y anotar lo contado: solo quien contó sabe qué fue primero. */
    private static void preguntarCuando(AdminContexto a, Hoja hoja, String lugarId, List<Renglon> movidos,
                                        Runnable seguir) {
        Dialogo d = new Dialogo("¿Cuándo los contaste?", null, "mdi2c-clock-outline", Dialogo.Tono.ADVERTENCIA);
        StringBuilder m = new StringBuilder("Desde que imprimiste la hoja, ")
                .append(hoja.cuando().toLocalDate().equals(java.time.LocalDate.now()) ? "a las " : "ayer a las ")
                .append(java.time.format.DateTimeFormatter.ofPattern("H:mm").format(hoja.cuando()))
                .append(", se vendió o llegó algo de:\n");
        movidos.stream().limit(6).forEach(x -> m.append("\n• ").append(x.producto.nombre()).append(": había ")
                .append(Cantidades.formatear(x.producto.unidad(), hoja.alImprimir(a, lugarId, x.producto))).append(", ahora ")
                .append(Cantidades.formatear(x.producto.unidad(), x.sistema)));
        if (movidos.size() > 6) {
            m.append("\n• y ").append(movidos.size() - 6).append(" más");
        }
        d.setContenido(Ui.texto(m.toString(), "dialogo-texto"));
        Button regresar = d.agregarBoton("Regresar", null, d::cerrar, "flat");
        d.agregarBoton("Hace un momento", null, () -> {
            d.cerrar();
            movidos.forEach(x -> hoja.habia().remove(x.producto.id()));
            seguir.run();
        });
        d.agregarBoton("Al imprimir la hoja", null, () -> {
            d.cerrar();
            movidos.forEach(x -> {
                x.habia(hoja.alImprimir(a, lugarId, x.producto));
                x.momento = new ConteoService.Momento(hoja.momento().cuando(), a.admin().conteos().momento().ultimo());
            });
            seguir.run();
        }, "accent");
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(regresar);
        a.dialogos().mostrar(d);
    }

    /** Una caja sin internet pudo subir, después de contar, lo que ya había vendido antes: eso no es faltante. */
    private static void ponerLoQueLlegoTarde(AdminContexto a, Sucursal lugar, Renglon x) {
        if (x.momento == null) {
            return;
        }
        BigDecimal tarde = a.admin().conteos().llegoTarde(x.producto.id(), lugar.id(), x.momento);
        if (tarde.signum() != 0) {
            x.habia(x.producto.unidad().normalizar(x.sistema.add(tarde)));
        }
        x.momento = new ConteoService.Momento(x.momento.cuando(), a.admin().conteos().momento().ultimo());
    }

    /** Si a una caja de ahí le faltan ventas por subir, lo contado saldría con faltantes que no son. */
    static void revisarCajas(AdminContexto a, Sucursal lugar, Runnable seguir, Runnable esperar) {
        Cargador.ejecutar(() -> EstadoCajas.conVentasSinSubir(a.ctx().sincronizador().estadoCajas(), lugar.id(),
                a.ctx().caja().dispositivoId()).stream().map(EstadoCajas.Caja::nombre).toList(), cajas -> {
            if (cajas.isEmpty()) {
                seguir.run();
            } else {
                avisarVentasSinSubir(a, cajas.size() == 1 ? cajas.getFirst() + " puede tener ventas que aquí todavía no se ven."
                        : String.join(", ", cajas) + " pueden tener ventas que aquí todavía no se ven.", seguir, esperar);
            }
        }, e -> {
            if (e instanceof java.io.IOException) {
                avisarVentasSinSubir(a, "Ahora no hay internet: puede haber ventas que aquí todavía no se ven.", seguir, esperar);
            } else {
                seguir.run(); // sin nube, esta computadora ya sabe todo lo que se vendió
            }
        });
    }

    private static void avisarVentasSinSubir(AdminContexto a, String que, Runnable seguir, Runnable esperar) {
        Dialogo d = new Dialogo("Espera un poco para guardar", null, "mdi2w-wifi-off", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(500);
        d.setContenido(Ui.texto(que + "\n\nSi guardas ahora, esa mercancía sale como faltante y, cuando lleguen las ventas, "
                + "se resta otra vez. Deja esta ventana abierta y guarda cuando haya internet: lo que ya escribiste no se pierde.",
                "dialogo-texto"));
        d.agregarBoton("Guardar de todos modos", null, () -> {
            d.cerrar();
            seguir.run();
        }, "flat");
        Runnable cerrar = () -> {
            d.cerrar();
            esperar.run();
        };
        d.setFocoInicial(d.agregarBoton("Mejor espero", "mdi2c-check", cerrar, "accent"));
        d.setAlCancelar(cerrar);
        a.dialogos().mostrar(d);
    }

    /** Las tiendas y, al final, el almacén: también hay que contarlo. */
    private static List<Sucursal> lugaresParaContar(AdminContexto a) {
        List<Sucursal> lugares = new java.util.ArrayList<>(a.admin().sucursales().listar().stream()
                .filter(Sucursal::activo).toList());
        a.admin().sucursales().almacen().ifPresent(lugares::add);
        return lugares;
    }

    /** La lista del día ya puesta: solo se escribe cuánto hay de cada producto. */
    static void deHoy(AdminContexto a, Runnable alGuardar) {
        record Datos(List<Sucursal> lugares, List<ProductoCatalogo> productos) {
        }
        Cargador.ejecutar(() -> new Datos(lugaresParaContar(a),
                a.admin().productos().conMercanciaOActivos()), x -> mostrar(a, x.lugares(), x.productos(), alGuardar),
                e -> a.avisos().error("No se pudo abrir el conteo: " + AdminContexto.mensaje(e)));
    }

    private static void mostrar(AdminContexto a, List<Sucursal> ubicaciones, List<ProductoCatalogo> productos,
                                Runnable alGuardar) {
        Dialogo d = new Dialogo("Qué contar hoy",
                "Unos cuantos productos al día y nunca hay que cerrar para contar todo. Escribe cuánto hay de cada uno, o escanea lo que quieras.",
                "mdi2c-clipboard-check-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(860);

        ComboBox<Sucursal> lugar = new ComboBox<>(FXCollections.observableArrayList(ubicaciones));
        lugar.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(lugar);
        lugar.setMaxWidth(Double.MAX_VALUE);
        lugar.setValue(ubicaciones.isEmpty() ? null : ubicaciones.getFirst());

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
        Label vacio = new Label("Buscando qué toca contar…");
        vacio.getStyleClass().add("campo-ayuda");

        ScrollPane scroll = new ScrollPane(grid);
        Runnable[] recalcular = new Runnable[1];
        Runnable redibujar = () -> {
            grid.getChildren().clear();
            String[] titulos = {"Producto", "Sistema", "Contado", "Falta o sobra", ""};
            for (int i = 0; i < titulos.length && !renglones.isEmpty(); i++) {
                Label t = new Label(titulos[i]);
                t.getStyleClass().add("grid-surtido-encabezado");
                t.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                grid.add(t, i, 0);
            }
            int r = 1;
            for (Renglon x : renglones.values()) {
                Label nombre = new Label(x.producto.nombre());
                nombre.getStyleClass().add("celda-principal");
                VBox quien = new VBox(nombre);
                if (x.razon != null) {
                    quien.getChildren().add(Ui.texto(x.razon, "campo-ayuda"));
                }
                x.segunSistema.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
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
                grid.addRow(r++, com.cremerias.puntoventa.ui.componentes.IconoCategoria.conIcono(x.producto.categoria(), x.producto.nombre(), quien), x.segunSistema, contado, x.diferencia, quitar);
            }
            vacio.setVisible(renglones.isEmpty());
            vacio.setManaged(renglones.isEmpty());
            scroll.setVisible(!renglones.isEmpty());
            scroll.setManaged(!renglones.isEmpty());
            // Cambiar de lugar empieza de cero: con algo contado ya no se puede, para no perderlo sin querer.
            lugar.setDisable(renglones.values().stream().anyMatch(x -> !x.sinContar()));
        };
        recalcular[0] = () -> {
            if (grid.getChildren().isEmpty() && !renglones.isEmpty()) {
                redibujar.run();
            }
            int conDiferencia = 0;
            for (Renglon x : renglones.values()) {
                if (x.sinContar()) {
                    x.diferencia.setText("");
                    continue;
                }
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
            long contados = renglones.values().stream().filter(x -> !x.sinContar()).count();
            lugar.setDisable(contados > 0);
            resumen.setText(renglones.isEmpty() ? "" : contados == 0 ? "Lo que dejes en blanco no se guarda: sigue mañana."
                    : Texto.plural(contados, "producto contado", "productos contados") + " · " + (conDiferencia == 0 ? "todo cuadra" : Texto.plural(conDiferencia, "con diferencia", "con diferencia")));
        };

        java.util.function.Consumer<Renglon> agregar = x -> {
            Campos.soloNumeros(x.contado, 0);
            x.contado.setPrefColumnCount(7);
            x.contado.setAlignment(Pos.CENTER_RIGHT);
            x.contado.setAccessibleText("Contado de " + x.producto.nombre());
            x.contado.textProperty().addListener((o, viejo, y) -> {
                d.marcarCambios();
                // Con la ventana abierta se pudo vender o recibir: se compara con lo que hay ahora, no con lo de al abrir.
                if (lugar.getValue() != null) {
                    x.habia(x.producto.unidad().normalizar(
                            a.admin().almacen().existencia(x.producto.id(), lugar.getValue().id())));
                    x.momento = a.admin().conteos().momento();
                }
                recalcular[0].run();
            });
            // Enter baja al siguiente producto, como en una hoja; desde el último regresa al escáner. Nunca guarda.
            x.contado.setOnAction(e -> {
                List<Renglon> orden = List.copyOf(renglones.values());
                int i = orden.indexOf(x);
                (i >= 0 && i < orden.size() - 1 ? orden.get(i + 1).contado : escaner).requestFocus();
            });
            renglones.put(x.producto.id(), x);
        };
        Runnable cargarDeHoy = () -> {
            Sucursal s = lugar.getValue();
            if (s == null) {
                return;
            }
            Cargador.ejecutar(() -> a.admin().conteos().deHoy(s, a.usuario()), lista -> {
                if (s != lugar.getValue() || !renglones.isEmpty()) {
                    return; // ya eligieron otro lugar o empezaron a escanear
                }
                lista.forEach(x -> agregar.accept(new Renglon(x.producto(), x.existencia(), x.razon())));
                vacio.setText("Por hoy no falta contar nada en " + s.nombre() + ". Si quieres, escanea algo más.");
                redibujar.run();
                recalcular[0].run();
                if (!lista.isEmpty()) {
                    renglones.values().iterator().next().contado.requestFocus();
                }
            }, e -> vacio.setText("No se pudo buscar qué toca contar: " + AdminContexto.mensaje(e)));
        };

        // Suma lo leído al producto (lo crea con la existencia del sistema la primera vez).
        java.util.function.BiConsumer<ProductoCatalogo, BigDecimal> sumar = (p, cantidad) -> {
            Sucursal s = lugar.getValue();
            Renglon x = renglones.get(p.id());
            if (x == null) {
                x = new Renglon(p, s == null ? BigDecimal.ZERO : a.admin().almacen().existencia(p.id(), s.id()), null);
                agregar.accept(x);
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
            LecturaCodigo.Lectura l = LecturaCodigo.interpretarAlContar(texto, productos).orElse(null);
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
            cargarDeHoy.run();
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
        cargarDeHoy.run();

        Map<String, BigDecimal> confirmados = new java.util.HashMap<>();
        Runnable[] guardarOtraVez = new Runnable[1];
        boolean[] cajasRevisadas = {false};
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
            List<Renglon> contados = renglones.values().stream().filter(x -> !x.sinContar()).toList();
            if (contados.isEmpty()) {
                d.mostrarError(renglones.isEmpty() ? "Escanea al menos un producto." : "Escribe cuánto hay de al menos un producto.");
                return;
            }
            Renglon falta = contados.stream().filter(Renglon::enBlanco).findFirst().orElse(null);
            if (falta != null) {
                d.mostrarError("Escribe cuánto contaste de " + falta.producto.nombre() + ". Si ya no hay, pon 0.");
                falta.contado.requestFocus();
                return;
            }
            contados.forEach(x -> ponerLoQueLlegoTarde(a, s, x));
            recalcular[0].run();
            Hoja hoja = HOJAS.computeIfAbsent(s.id(), id -> hojaDe(a, id));
            if (hoja != null && hoja.cuando().isAfter(java.time.LocalDateTime.now().minusHours(20))) {
                List<Renglon> movidos = contados.stream().filter(x -> hoja.habia().containsKey(x.producto.id())
                        && hoja.alImprimir(a, s.id(), x.producto).compareTo(x.sistema) != 0).toList();
                if (!movidos.isEmpty()) {
                    preguntarCuando(a, hoja, s.id(), movidos, () -> {
                        recalcular[0].run();
                        guardarOtraVez[0].run();
                    });
                    return;
                }
            }
            // «5» pensando en kilos se guardaría como 5 gramos y daría por perdido casi todo.
            Renglon raro = contados.stream().filter(x -> muyDistinto(x)
                            && !x.contado().equals(confirmados.put(x.producto.id(), x.contado())))
                    .findFirst().orElse(null);
            if (raro != null) {
                d.mostrarError(raro.producto.nombre() + ": contaste " + Cantidades.formatear(raro.producto.unidad(), raro.contado())
                        + " y el sistema dice " + Cantidades.formatear(raro.producto.unidad(), raro.sistema)
                        + "."
                        + (raro.producto.unidad() == Unidad.KG && raro.contado().signum() > 0 && !raro.contado.getText().contains(".")
                                ? " ¿Son kilos? Escríbelo con punto: " + raro.contado.getText().strip() + ".0." : "")
                        + " Si está bien, vuelve a pulsar «Guardar conteo».");
                raro.contado.requestFocus();
                return;
            }
            if (!cajasRevisadas[0] && contados.stream().anyMatch(x -> x.diferencia().signum() != 0)) {
                d.ocupado(true);
                revisarCajas(a, s, () -> {
                    d.ocupado(false);
                    cajasRevisadas[0] = true;
                    guardarOtraVez[0].run();
                }, () -> d.ocupado(false));
                return;
            }
            cajasRevisadas[0] = false; // si algo falla y se guarda otra vez, se vuelve a revisar
            String doc = documento.getText();
            String nota = AjusteService.CONTEO;
            d.enviar(() -> {
                List<String> fallas = new ArrayList<>();
                int hechos = 0;
                for (Renglon x : contados) {
                    BigDecimal dif = x.diferencia();
                    try {
                        if (dif.signum() != 0) {
                            a.ctx().ajustes().registrar(Ids.nuevo(), s, x.producto,
                                    dif.signum() > 0 ? AjusteService.Motivo.SOBRANTE : AjusteService.Motivo.FALTANTE,
                                    dif, null, doc, nota, a.usuario());
                            hechos++;
                        }
                        a.admin().conteos().anotar(s, x.producto, x.contado(), dif, a.usuario());
                    } catch (RuntimeException ex) {
                        fallas.add(x.producto.nombre() + ": " + AdminContexto.mensaje(ex));
                    }
                }
                return new Resultado(hechos, fallas);
            }, r -> {
                int hechos = r.hechos();
                List<String> fallas = r.fallas();
                Hoja usada = HOJAS.get(s.id());
                if (usada != null) {
                    contados.forEach(x -> usada.habia().remove(x.producto.id()));
                    recordar(a, s.id(), usada);
                }
                d.cerrar();
                if (fallas.isEmpty() && hechos == 0) {
                    a.avisos().exito("Conteo sin diferencias: " + Texto.plural(contados.size(), "producto cuadra", "productos cuadran") + ".");
                } else if (fallas.isEmpty()) {
                    a.avisos().exito("Conteo aplicado: " + Texto.plural(hechos, "ajuste registrado", "ajustes registrados") + ".");
                } else {
                    a.avisos().error(Texto.plural(hechos, "ajuste registrado", "ajustes registrados") + "; no se pudo: "
                            + String.join(" · ", fallas));
                }
                alGuardar.run();
            });
        };
        guardarOtraVez[0] = aplicar;
        // Para quien cuenta en la tienda: sin lo que dice el sistema, para que cuente de verdad.
        d.agregarBoton("Imprimir hoja", "mdi2p-printer-outline", () -> {
            if (renglones.isEmpty()) {
                d.mostrarError("No hay nada que contar en esta lista.");
                return;
            }
            List<List<String>> filas = new ArrayList<>();
            filas.add(List.of("Producto", "Clave", "Se cuenta en", "Cuánto hay"));
            for (Renglon x : renglones.values()) {
                filas.add(List.of(x.producto.nombre(), x.producto.clave() == null ? "" : x.producto.clave(),
                        x.producto.unidad() == Unidad.KG ? "Gramos" : "Piezas", "____________"));
            }
            String problema = com.cremerias.puntoventa.ui.componentes.ListaImpresa.imprimir("Qué contar hoy",
                    lugar.getValue().nombre() + " · Contó: ______________________", filas,
                    d.getScene().getWindow());
            if (problema == null) {
                String donde = lugar.getValue().id();
                Map<String, BigDecimal> habia = new java.util.concurrent.ConcurrentHashMap<>();
                renglones.values().forEach(x -> habia.put(x.producto.id(),
                        x.producto.unidad().normalizar(a.admin().almacen().existencia(x.producto.id(), donde))));
                HOJAS.put(donde, new Hoja(java.time.LocalDateTime.now(), a.admin().conteos().momento().ultimo(), habia));
                recordar(a, donde, HOJAS.get(donde));
            } else if (!problema.isEmpty()) {
                d.mostrarError(problema);
            }
        }, "flat");
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.separarBotones();
        d.agregarBoton("Guardar conteo", "mdi2c-check", aplicar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlEscanear(escaner);
        d.setFocoInicial(escaner);
        d.vigilarCambios(documento);
        a.dialogos().mostrar(d);
    }
}
