package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.ToggleSwitch;
import com.cremerias.puntoventa.model.AvisoSinVenta;
import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.ProductoRepository;
import com.cremerias.puntoventa.service.admin.ProductoAdminService;
import com.cremerias.puntoventa.ui.componentes.CampoMasa;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Masa;
import com.cremerias.puntoventa.util.MedidaEnNombre;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.util.List;

/** Alta y edición de un producto con sus presentaciones. */
final class DialogoProducto {

    private static final BigDecimal UN_KILO = new BigDecimal("1000");

    private DialogoProducto() {
    }

    /**
     * Con qué empieza un alta.
     *
     * @param modelo         producto del que se copian los datos, o null
     * @param nombre         lo que se había escrito al buscarlo, o null
     * @param codigo         código de barras de la presentación principal, o null
     * @param categoria      al dar de alta varios seguidos se conserva la del anterior
     * @param preguntarDonde al terminar se pregunta en qué sucursales se vende; no, si se abrió a la mitad
     *                       de otra captura, que es con lo que se sigue
     * @param varios         ofrece «Crear y agregar otro»; no, si solo hace falta uno (el que faltaba en una compra)
     * @param seguidos       cuántos van con «Crear y agregar otro»
     */
    private record Alta(ProductoCatalogo modelo, String nombre, String codigo, String categoria, boolean preguntarDonde,
                        boolean varios, int seguidos) {
    }

    /** Edita el producto o, con null, da de alta uno nuevo. */
    static void mostrar(AdminContexto a, ProductoCatalogo p, Runnable alGuardar) {
        mostrar(a, p, alGuardar, new Alta(null, null, null, null, true, true, 0));
    }

    /**
     * Producto nuevo copiado de otro (otro sabor o tamaño de lo mismo): trae categoría, marca, unidad,
     * gramaje, merma, avisos y presentaciones; sin claves ni códigos de barras, que son únicos.
     */
    static void duplicar(AdminContexto a, ProductoCatalogo modelo, Runnable alGuardar) {
        mostrar(a, null, alGuardar, new Alta(modelo, null, null, null, true, true, 0));
    }

    /**
     * Alta del producto que faltaba en una compra: al terminar se regresa a ella. {@code escrito} es lo que se
     * buscó sin encontrarlo: si es un código de barras va en su presentación y, si no, es su nombre.
     */
    static void nuevoSinSalir(AdminContexto a, String escrito, Runnable alGuardar) {
        boolean esCodigo = ProductosPagina.esCodigoDeBarras(escrito);
        mostrar(a, null, alGuardar, new Alta(null, esCodigo ? null : escrito, esCodigo ? escrito.strip() : null, null,
                false, false, 0));
    }

    /** Alta de uno o varios productos desde «Poner mínimos y máximos»: al terminar se regresa a ella. */
    static void nuevosSinSalir(AdminContexto a, Runnable alGuardar) {
        mostrar(a, null, alGuardar, new Alta(null, null, null, null, false, true, 0));
    }

    /** Alta de un producto que se escaneó y no existe: el código ya va en su presentación. */
    static void nuevoConCodigo(AdminContexto a, String codigoBarras, Runnable alGuardar) {
        mostrar(a, null, alGuardar, new Alta(null, null, codigoBarras, null, true, true, 0));
    }

    private static void mostrar(AdminContexto a, ProductoCatalogo p, Runnable alGuardar, Alta alta) {
        boolean nuevo = p == null;
        ProductoCatalogo modelo = alta.modelo();
        // De dónde se llenan los campos: el producto que se edita o, en un alta, el que se copia.
        ProductoCatalogo base = nuevo ? modelo : p;
        boolean conBase = base != null;
        Dialogo d = new Dialogo(nuevo ? (modelo != null ? "Nuevo producto (copia de " + modelo.nombre() + ")"
                        : "Nuevo producto") : "Editar producto",
                nuevo ? "Qué es y cómo se vende. El precio no va aquí: sale solo de la ganancia que pusiste, al surtirlo."
                        : p.nombre(),
                "mdi2p-package-variant-closed", Dialogo.Tono.ACENTO);
        d.setPrefWidth(960);

        boolean conNombre = !conBase && alta.nombre() != null && !alta.nombre().isBlank();
        TextField nombre = new TextField(conBase ? base.nombre() : conNombre ? Texto.capitalizar(alta.nombre().strip()) : "");
        nombre.setPromptText("Ej. Queso Oaxaca");
        Formulario.Campo campoNombre = Formulario.campo("Nombre", nombre);
        ComboBox<String> categoria = new ComboBox<>(FXCollections.observableArrayList(
                a.admin().productos().categorias().stream().map(ProductoRepository.Categoria::nombre).toList()));
        categoria.setEditable(true);
        categoria.setPromptText("Elige o escribe una nueva");
        com.cremerias.puntoventa.ui.componentes.IconoCategoria.enLista(categoria, null);
        if (conBase && base.categoria() != null) {
            categoria.setValue(base.categoria());
        } else if (nuevo && alta.categoria() != null && !alta.categoria().isBlank()) {
            categoria.setValue(alta.categoria());
        }
        TextField marca = new TextField(!conBase || base.marca() == null ? "" : base.marca());
        marca.setPromptText("Ej. Lala");
        TextField clave = new TextField(nuevo || p.clave() == null ? "" : p.clave());
        clave.setPromptText("Opcional · la de la báscula");
        TextField codigoInventario = new TextField(nuevo || p.codigoInventario() == null ? "" : p.codigoInventario());
        codigoInventario.setPromptText("Opcional · control interno");
        TextField claveSat = new TextField(!conBase ? "" : a.admin().clavesSat().de(base.id()).orElse(""));
        claveSat.setPromptText("Opcional · 8 números");
        Campos.soloNumeros(claveSat, 0);
        Formulario.Campo campoSat = Formulario.campo("Clave del SAT", claveSat)
                .ayuda("Para facturar. Se llena sola al leer la factura del proveedor.");
        campoSat.setMaxWidth(300);
        claveSat.textProperty().addListener((o, x, y) -> campoSat.setError(null));
        Segmentado<Unidad> unidad = new Segmentado<Unidad>()
                .opcion(Unidad.PZA, "Por pieza", "mdi2p-package-variant-closed")
                .opcion(Unidad.KG, "Por kilo", "mdi2s-scale");
        unidad.setValor(conBase ? base.unidad() : Unidad.PZA);
        unidad.setDisable(!nuevo); // cambiarla alteraría las existencias ya registradas
        Formulario.Campo campoUnidad = Formulario.campo("¿Cómo se vende?", unidad);
        if (!nuevo) {
            campoUnidad.ayuda("No se puede cambiar: alteraría las existencias registradas.");
        }
        ComboBox<Disponibilidad> disponibilidad = new ComboBox<>(FXCollections.observableArrayList(
                Disponibilidad.REGULAR, Disponibilidad.TEMPORADA));
        if (conBase && base.disponibilidad() == Disponibilidad.EDICION_ESPECIAL) {
            disponibilidad.getItems().add(Disponibilidad.EDICION_ESPECIAL);
        }
        disponibilidad.setValue(conBase ? base.disponibilidad() : Disponibilidad.REGULAR);
        ToggleSwitch merma = new ToggleSwitch("Sujeto a merma: pierde peso al limpiarlo o cortarlo (ej. jamón, queso)");
        merma.setSelected(conBase && base.sujetoMerma());

        // Gramaje (obligatorio) y lo que pierde de peso, si está sujeto a merma
        CampoMasa gramaje = new CampoMasa();
        CampoMasa cantidadMerma = new CampoMasa();
        if (conBase) {
            gramaje.setGramos(base.gramajeGramos() == null && base.unidad() == Unidad.KG ? UN_KILO : base.gramajeGramos());
            if (base.sujetoMerma() && base.mermaGramos().signum() > 0) {
                cantidadMerma.setGramos(base.mermaGramos());
            }
        }
        Formulario.Campo campoGramaje = Formulario.campo("Gramaje", gramaje);
        Formulario.Campo campoMerma = Formulario.campo("¿Cuánto pierde?", cantidadMerma);
        campoMerma.setMaxWidth(300);
        campoMerma.visibleProperty().bind(merma.selectedProperty());
        campoMerma.managedProperty().bind(campoMerma.visibleProperty());
        // El peso que ya dice el nombre («Yogurt 900 g») no se vuelve a escribir; lo corregido a mano se respeta.
        BigDecimal[] delNombre = {nuevo && conBase ? MedidaEnNombre.gramos(base.nombre()).orElse(null) : null};
        Runnable actualizarGramaje = () -> {
            boolean porKilo = unidad.getValor() == Unidad.KG;
            String cadaUno = porKilo ? "kilo" : "pieza";
            BigDecimal g = gramaje.gramos().orElse(null);
            campoGramaje.setError(null);
            campoGramaje.ayuda(porKilo ? "Un kilo pesa 1000 g: así déjalo."
                    : g != null && delNombre[0] != null && g.compareTo(delNombre[0]) == 0
                    ? "Lo dice el nombre; cámbialo si pesa otra cosa." : "Viene en la etiqueta, por ejemplo 400 g. Si pones el peso en el nombre, se llena solo.");
            BigDecimal m = cantidadMerma.gramos().orElse(BigDecimal.ZERO);
            campoMerma.ayuda("De cada " + cadaUno + (g == null || m.signum() <= 0 ? "." : " quedan "
                    + Masa.formatear(g.subtract(m).max(BigDecimal.ZERO)) + " (gramaje neto)."));
        };
        for (var control : List.of(gramaje.campo().textProperty(), cantidadMerma.campo().textProperty())) {
            control.addListener((o, x, y) -> actualizarGramaje.run());
        }
        gramaje.selectorUnidad().valueProperty().addListener((o, x, y) -> actualizarGramaje.run());
        cantidadMerma.selectorUnidad().valueProperty().addListener((o, x, y) -> actualizarGramaje.run());

        // Aviso opcional si el producto no se vende en cierto tiempo (para ofertarlo)
        AvisoSinVenta avisoActual = conBase ? base.avisoSinVenta() : null;
        ToggleSwitch avisar = new ToggleSwitch("Avisar si no se vende en cierto tiempo (para ofertarlo)");
        avisar.setSelected(avisoActual != null);
        TextField plazo = new TextField(avisoActual == null ? "" : String.valueOf(avisoActual.plazo()));
        Campos.soloNumeros(plazo, 0);
        plazo.setAlignment(Pos.CENTER_RIGHT);
        plazo.setPromptText("Ej. 30");
        plazo.setPrefColumnCount(5);
        ComboBox<AvisoSinVenta.Unidad> unidadPlazo = new ComboBox<>(
                FXCollections.observableArrayList(AvisoSinVenta.Unidad.values()));
        unidadPlazo.setValue(avisoActual == null ? AvisoSinVenta.Unidad.DIAS : avisoActual.unidad());
        unidadPlazo.setPrefWidth(130);
        CheckBox avisarAdmin = new CheckBox("Administrador");
        CheckBox avisarSupervisor = new CheckBox("Supervisor");
        CheckBox avisarCaja = new CheckBox("Caja");
        avisarAdmin.setSelected(avisoActual != null && avisoActual.administrador());
        avisarSupervisor.setSelected(avisoActual == null || avisoActual.supervisor());
        avisarCaja.setSelected(avisoActual == null || avisoActual.caja());
        HBox campoPlazo = new HBox(8, plazo, unidadPlazo);
        campoPlazo.setAlignment(Pos.CENTER_LEFT);
        HBox destinatarios = new HBox(18, avisarAdmin, avisarSupervisor, avisarCaja);
        destinatarios.setAlignment(Pos.CENTER_LEFT);
        destinatarios.setMinHeight(36);
        VBox bloquePlazo = new VBox(10, Formulario.fila(Formulario.campo("Sin venderse en", campoPlazo),
                Formulario.campo("Avisar a", destinatarios)),
                Ui.texto("Cada sucursal lo mide con sus propias ventas, desde la última vez que se vendió ahí. "
                        + "El aviso se quita solo en cuanto se vende.", "campo-ayuda"));
        bloquePlazo.visibleProperty().bind(avisar.selectedProperty());
        bloquePlazo.managedProperty().bind(bloquePlazo.visibleProperty());
        Label sinAvisoPropio = Ui.texto("Sin aviso propio: se usa el plazo en días de la sucursal y solo lo ve el "
                + "administrador (en Avisos).", "campo-ayuda");
        sinAvisoPropio.visibleProperty().bind(avisar.selectedProperty().not());
        sinAvisoPropio.managedProperty().bind(sinAvisoPropio.visibleProperty());
        VBox seccionAviso = Formulario.seccionSeparada("Aviso si no se vende", null, avisar, bloquePlazo, sinAvisoPropio);

        // Temporada: ventana de fechas en que se vende y, opcional, cada cuánto se repite
        Temporada temporadaActual = conBase ? base.temporada() : null;
        DatePicker desdeTemporada = new DatePicker();
        DatePicker hastaTemporada = new DatePicker();
        desdeTemporada.setPromptText("Empieza");
        hastaTemporada.setPromptText("Termina");
        ToggleSwitch repetirTemporada = new ToggleSwitch("Se repite automáticamente");
        TextField plazoTemporada = new TextField();
        Campos.soloNumeros(plazoTemporada, 0);
        plazoTemporada.setAlignment(Pos.CENTER_RIGHT);
        plazoTemporada.setPromptText("Ej. 1");
        plazoTemporada.setPrefColumnCount(5);
        ComboBox<Temporada.Unidad> unidadTemporada = new ComboBox<>(
                FXCollections.observableArrayList(Temporada.Unidad.values()));
        unidadTemporada.setValue(Temporada.Unidad.ANIOS);
        unidadTemporada.setPrefWidth(130);
        if (temporadaActual != null) {
            desdeTemporada.setValue(temporadaActual.desde());
            hastaTemporada.setValue(temporadaActual.fin());
            if (temporadaActual.repite()) {
                repetirTemporada.setSelected(true);
                plazoTemporada.setText(String.valueOf(temporadaActual.repetirCada()));
                unidadTemporada.setValue(temporadaActual.repetirUnidad());
            }
        }
        HBox campoRepetirTemporada = new HBox(8, plazoTemporada, unidadTemporada);
        campoRepetirTemporada.setAlignment(Pos.CENTER_LEFT);
        Formulario.Campo campoRepetir = Formulario.campo("Cada", campoRepetirTemporada);
        campoRepetir.visibleProperty().bind(repetirTemporada.selectedProperty());
        campoRepetir.managedProperty().bind(campoRepetir.visibleProperty());
        VBox seccionTemporada = Formulario.seccionSeparada("Temporada",
                "Al terminar la temporada el producto se deshabilita solo (sin borrarse). Si se repite, el sistema "
                        + "lo vuelve a habilitar en el siguiente ciclo; si no, tú eliges cuándo y con qué fechas.",
                Formulario.fila(Formulario.campo("Desde", desdeTemporada), Formulario.campo("Hasta", hastaTemporada)),
                repetirTemporada, campoRepetir);
        seccionTemporada.visibleProperty().bind(Bindings.equal(disponibilidad.valueProperty(), Disponibilidad.TEMPORADA));
        seccionTemporada.managedProperty().bind(seccionTemporada.visibleProperty());

        PresentacionesProducto presentaciones = new PresentacionesProducto(unidad.getValor(),
                () -> gramaje.gramos().orElse(null), d::marcarCambios);
        if (conBase) {
            presentaciones.cargar(base.presentaciones(), nuevo);
        } else {
            presentaciones.empezar(alta.codigo());
        }
        Runnable pesoDelNombre = () -> {
            BigDecimal g = gramaje.gramos().orElse(null);
            boolean automatico = g == null || (delNombre[0] != null && g.compareTo(delNombre[0]) == 0);
            if (unidad.getValor() == Unidad.PZA && automatico) {
                delNombre[0] = MedidaEnNombre.gramos(nombre.getText()).orElse(null);
                gramaje.setGramos(delNombre[0]);
                actualizarGramaje.run();
            }
        };
        ToggleSwitch preparado = new ToggleSwitch("Se prepara al venderse y algo se pierde (ej. queso rallado)");
        preparado.setSelected(presentaciones.conMermaProperty().get());
        presentaciones.conMermaProperty().bind(preparado.selectedProperty());
        Label ayudaPreparado = Ui.texto("Escribe arriba, en cada presentación, cuántos gramos se pierden: al venderla se "
                + "descuenta además del inventario y queda registrado como merma.", "campo-ayuda");
        ayudaPreparado.visibleProperty().bind(preparado.selectedProperty());
        ayudaPreparado.managedProperty().bind(ayudaPreparado.visibleProperty());
        VBox seccionMerma = Formulario.seccionSeparada("Merma", null, merma, campoMerma, preparado, ayudaPreparado);

        GridPane generales = new GridPane(12, 14);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints tercio = new ColumnConstraints();
            tercio.setPercentWidth(100.0 / 3);
            generales.getColumnConstraints().add(tercio);
        }
        generales.addRow(0, campoNombre, Formulario.campo("Categoría", categoria), Formulario.opcional("Marca", marca));
        generales.addRow(1, campoUnidad);
        // Por pieza hay que decir cuánto pesa. Un kilo siempre pesa lo mismo: ahí el gramaje va en «Más opciones».
        Runnable ubicarGramaje = () -> {
            boolean porKilo = unidad.getValor() == Unidad.KG;
            generales.getChildren().remove(campoGramaje);
            seccionMerma.getChildren().remove(campoGramaje);
            campoGramaje.etiqueta().setText(porKilo ? "Peso de un kilo" : "¿Cuánto pesa una pieza?");
            campoGramaje.setMaxWidth(porKilo ? 300 : Double.MAX_VALUE);
            if (porKilo) {
                seccionMerma.getChildren().add(campoGramaje);
            } else {
                generales.add(campoGramaje, 1, 1);
            }
        };
        unidad.valorProperty().addListener((o, x, u) -> {
            presentaciones.setUnidad(u);
            gramaje.setGramos(u == Unidad.KG ? UN_KILO : null);
            ubicarGramaje.run();
            pesoDelNombre.run();
            actualizarGramaje.run();
        });
        nombre.textProperty().addListener((o, x, y) -> pesoDelNombre.run());
        ubicarGramaje.run();
        pesoDelNombre.run();
        actualizarGramaje.run();
        // Lo demás casi nunca hace falta: queda guardado en «Más opciones» y sale abierto solo si ya tiene algo.
        VBox masOpciones = new VBox(14,
                Formulario.seccionSeparada("Claves y temporada", null,
                        Formulario.fila(Formulario.campo("Clave corta", clave),
                                Formulario.campo("Código de inventario", codigoInventario),
                                Formulario.campo("¿Cuándo se vende?", disponibilidad)), campoSat),
                seccionTemporada, seccionMerma, seccionAviso);
        boolean kiloDistinto = unidad.getValor() == Unidad.KG && gramaje.gramos().map(g -> g.compareTo(UN_KILO) != 0).orElse(false);
        boolean abiertas = !clave.getText().isBlank() || !codigoInventario.getText().isBlank() || merma.isSelected()
                || preparado.isSelected() || avisoActual != null || disponibilidad.getValue() != Disponibilidad.REGULAR
                || kiloDistinto;
        masOpciones.setVisible(abiertas);
        masOpciones.setManaged(abiertas);
        Button verMas = Ui.boton("", abiertas ? "mdi2c-chevron-up" : "mdi2c-chevron-down", "flat");
        Runnable textoVerMas = () -> verMas.setText(masOpciones.isVisible()
                ? "Ocultar más opciones"
                : "Más opciones: clave, código de inventario, temporada, merma y avisos");
        textoVerMas.run();
        verMas.setOnAction(x -> {
            boolean ver = !masOpciones.isVisible();
            masOpciones.setVisible(ver);
            masOpciones.setManaged(ver);
            verMas.setGraphic(new FontIcon(ver ? "mdi2c-chevron-up" : "mdi2c-chevron-down"));
            textoVerMas.run();
        });
        d.setContenido(generales, presentaciones.nodo(), verMas, masOpciones);
        nombre.textProperty().addListener((o, x, y) -> campoNombre.setError(null));
        if (nuevo) {
            avisarSiSeRepite(a, nombre, campoNombre);
        }

        java.util.function.Consumer<Boolean> guardarYSeguir = otro -> {
            if (nombre.getText() == null || nombre.getText().isBlank()) {
                campoNombre.setError("Escribe el nombre del producto.");
                nombre.requestFocus();
                return;
            }
            boolean porKilo = unidad.getValor() == Unidad.KG;
            if (!porKilo && gramaje.gramos().filter(g -> g.signum() > 0).isEmpty()) {
                campoGramaje.setError("Escribe cuánto pesa una pieza.");
                gramaje.campo().requestFocus();
                return;
            }
            try {
                com.cremerias.puntoventa.service.admin.ClaveSatService.validar(claveSat.getText());
            } catch (IllegalArgumentException e) {
                if (!masOpciones.isVisible()) {
                    verMas.fire();
                }
                campoSat.setError(e.getMessage());
                claveSat.requestFocus();
                return;
            }
            AvisoSinVenta aviso = avisar.isSelected() ? new AvisoSinVenta(entero(plazo.getText()),
                    unidadPlazo.getValue(), avisarAdmin.isSelected(), avisarSupervisor.isSelected(),
                    avisarCaja.isSelected()) : null;
            Temporada temporada = disponibilidad.getValue() == Disponibilidad.TEMPORADA
                    ? new Temporada(desdeTemporada.getValue(), hastaTemporada.getValue(),
                            repetirTemporada.isSelected() ? entero(plazoTemporada.getText()) : null,
                            repetirTemporada.isSelected() ? unidadTemporada.getValue() : null)
                    : null;
            var datos = new ProductoAdminService.Datos(nuevo ? null : p.id(), nombre.getText(),
                    categoria.getEditor().getText(), marca.getText(), clave.getText(), codigoInventario.getText(),
                    unidad.getValor(), merma.isSelected(), disponibilidad.getValue(), temporada,
                    presentaciones.valor(nuevo ? null : p.id()), presentaciones.eliminadas(),
                    gramaje.gramos().orElse(porKilo ? UN_KILO : null), merma.isSelected() ? cantidadMerma.gramos().orElse(null) : null, aviso);
            String categoriaElegida = categoria.getEditor().getText();
            String id = nuevo ? Ids.nuevo() : p.id();
            a.guardar(d, (nuevo ? "Producto creado: " : "Producto actualizado: ") + nombre.getText().strip(),
                    () -> {
                        String folio = a.admin().productos().guardar(datos, id, a.usuario());
                        a.admin().clavesSat().guardar(a.usuario(), id, claveSat.getText());
                        return folio;
                    }, () -> {
                        alGuardar.run();
                        if (!nuevo) {
                            avisarSiCambioLoQueTrae(a, p, datos.presentaciones());
                        }
                        int seguidos = alta.seguidos() + 1;
                        if (otro) {
                            // Alta de varios productos seguidos: formulario limpio con la misma categoría.
                            mostrar(a, null, alGuardar, new Alta(null, null, null, categoriaElegida, alta.preguntarDonde(), true, seguidos));
                        } else if (nuevo && alta.preguntarDonde()) {
                            if (seguidos == 1) {
                                DialogoDondeSeVende.recienCreado(a, id, alGuardar);
                            } else {
                                SiguientePaso.trasVariosProductos(a, seguidos, alGuardar);
                            }
                        }
                    });
        };
        Runnable guardar = () -> guardarYSeguir.accept(false);
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        if (nuevo && alta.varios()) {
            d.agregarBoton("Crear y agregar otro", "mdi2p-plus", () -> guardarYSeguir.accept(true), "");
        }
        d.agregarBoton(nuevo ? "Crear producto" : "Guardar cambios", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(() -> {
            d.cerrar();
            if (nuevo && alta.preguntarDonde() && alta.seguidos() > 0) {
                SiguientePaso.trasVariosProductos(a, alta.seguidos(), alGuardar); // ya no hubo otro que agregar
            }
        });
        d.setFocoInicial(conNombre ? categoria : nombre);
        if (nuevo && modelo != null) {
            // En una copia lo primero es cambiar el nombre: queda seleccionado para escribir encima.
            nombre.focusedProperty().addListener(new javafx.beans.value.ChangeListener<>() {
                @Override
                public void changed(javafx.beans.value.ObservableValue<? extends Boolean> o, Boolean x, Boolean enfocado) {
                    if (enfocado) {
                        nombre.focusedProperty().removeListener(this);
                        javafx.application.Platform.runLater(nombre::selectAll);
                    }
                }
            });
        }
        d.vigilarCambios(nombre, categoria, marca, clave, codigoInventario, claveSat, unidad, disponibilidad, merma, gramaje,
                cantidadMerma, preparado, avisar, plazo, unidadPlazo, avisarAdmin, avisarSupervisor, avisarCaja, desdeTemporada,
                hastaTemporada, repetirTemporada, plazoTemporada, unidadTemporada, presentaciones.nodo());
        a.dialogos().mostrar(d);
    }

    /** Darlo de alta dos veces partiría su inventario en dos: se avisa, sin impedirlo (puede ser de otra marca). */
    /** Una caja que ahora trae el doble se seguiría vendiendo al precio de antes. */
    private static void avisarSiCambioLoQueTrae(AdminContexto a, ProductoCatalogo antes, List<com.cremerias.puntoventa.model.Presentacion> ahora) {
        for (com.cremerias.puntoventa.model.Presentacion x : ahora) {
            antes.presentaciones().stream().filter(y -> y.id().equals(x.id()) && y.factor().compareTo(x.factor()) != 0)
                    .findFirst().ifPresent(y -> a.avisos().advertencia("Cambió cuánto trae «" + x.nombre()
                            + "», pero en las tiendas se sigue cobrando lo de antes. Revisa su precio en «Cambiar precios»."));
        }
    }

    private static void avisarSiSeRepite(AdminContexto a, TextField nombre, Formulario.Campo campo) {
        com.cremerias.puntoventa.ui.componentes.NombreParecido.vigilar(nombre, campo,
                () -> a.admin().productos().listar().stream().map(p -> p.nombre()).toList(), null, "un producto");
    }

    /** Número entero capturado; 0 si está vacío y el máximo si es demasiado grande. */
    private static int entero(String texto) {
        if (texto == null || texto.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(texto.strip());
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }
}
