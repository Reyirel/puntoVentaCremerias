package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.CombustibleService.Carga;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

/** «Gasolina» de Rutas y camiones: cada carga de combustible y cuánto rinde cada camión. */
final class GasolinaVista {

    /** @param km último kilometraje conocido, o nulo */
    record Camion(String id, String nombre, Integer km) {
    }

    private static final Camion TODOS = new Camion(null, "Todos los camiones", null);

    private final AdminContexto a;
    /** Los camiones dados de alta; falla si no hay conexión. */
    private final Callable<List<Camion>> enLaNube;
    private final Cargador carga = new Cargador();
    private final BarraHerramientas barra = new BarraHerramientas();
    private final TablaDatos<Carga> tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
    private final ComboBox<Camion> camion = new ComboBox<>(FXCollections.observableArrayList(TODOS));
    private final ComboBox<YearMonth> mes = new ComboBox<>(FXCollections.observableArrayList(
            IntStream.rangeClosed(0, 11).mapToObj(i -> YearMonth.now().minusMonths(i)).toList()));
    private final ResumenMetricas.Metrica pagado;
    private final ResumenMetricas.Metrica litros;
    private final ResumenMetricas.Metrica rinde;
    private final VBox nodo;
    private List<Carga> todas = List.of();
    private List<Camion> camiones = List.of();
    private boolean acomodando;

    GasolinaVista(AdminContexto a, Callable<List<Camion>> enLaNube) {
        this.a = a;
        this.enLaNube = enLaNube;
        ResumenMetricas resumen = new ResumenMetricas();
        pagado = resumen.agregar("Se pagó en el mes").principal();
        litros = resumen.agregar("Litros");
        rinde = resumen.agregar("Kilómetros por litro");

        camion.setConverter(Combos.de(Camion::nombre));
        camion.setAccessibleText("Camión");
        camion.setValue(TODOS);
        mes.setConverter(Combos.mes());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(mes);
        mes.setAccessibleText("Mes");
        mes.setValue(YearMonth.now());
        camion.valueProperty().addListener((o, x, y) -> filtrar());
        mes.valueProperty().addListener((o, x, y) -> filtrar());
        barra.agregar(camion);
        barra.agregar(mes);
        barra.buscador("Buscar quién cargó");
        barra.setAlCambiar(this::filtrar);
        Button anotar = Ui.principal("Anotar carga", "mdi2p-plus");
        anotar.setOnAction(e -> formulario(null));
        barra.agregarDerecha(anotar);

        tabla.setClave(Carga::id);
        tabla.dosLineas("Camión", Carga::vehiculo, g -> "Cargó " + g.responsable()).flexible(180);
        tabla.texto("Fecha", g -> Formatos.FECHA_CORTA.format(g.fecha())).ancho(120);
        tabla.dosLineas("Kilometraje", g -> Texto.numero(g.kilometraje()) + " km", g -> g.recorridos() == null
                ? "Primera carga" : "Recorrió " + Texto.numero(g.recorridos()) + " km").ancho(150);
        tabla.texto("Litros", g -> g.litros().toPlainString() + " L").ancho(90);
        tabla.dinero("Se pagó", Carga::importeCentavos).ancho(120).clase("columna-fuerte");
        tabla.texto("Rinde", g -> g.rendimiento() == null ? "—" : g.rendimiento().toPlainString() + " km por litro")
                .ancho(140).ayuda("Kilómetros desde la carga anterior entre los litros de esta. Sale bien si llenan el tanque.");
        tabla.acciones(Accion.boton("mdi2p-pencil-outline", "Editar", this::formulario),
                Accion.<Carga>menu("mdi2t-trash-can-outline", g -> "Eliminar", this::eliminar).peligrosa());
        tabla.setAlActivar(this::formulario);
        tabla.setVacio(new EstadoVacio("mdi2g-gas-station-outline", "No hay cargas anotadas.",
                "Anota cada carga de gasolina para saber cuánto gasta y cuánto rinde cada camión.")
                .accion("Anotar carga", "mdi2p-plus", () -> formulario(null)));
        tabla.setSinResultados(EstadoVacio.sinResultados("No hay cargas con estos filtros.", () -> {
            camion.setValue(TODOS);
            barra.limpiar();
        }));
        VBox panel = Ui.panelTabla(barra, tabla);
        VBox.setVgrow(panel, Priority.ALWAYS);
        nodo = new VBox(Diseno.ESPACIO_M, resumen, panel);
    }

    VBox nodo() {
        return nodo;
    }

    BarraHerramientas barra() {
        return barra;
    }

    void cargar() {
        record Datos(List<Carga> cargas, List<Camion> camiones) {
        }
        if (tabla.total() == 0) {
            tabla.cargando("Cargando…");
        }
        carga.cargar(() -> {
            List<Carga> cargas = a.admin().combustible().listar(a.usuario());
            Map<String, Camion> conocidos = new LinkedHashMap<>();
            try {
                enLaNube.call().forEach(v -> conocidos.put(v.id(), v));
            } catch (Exception sinConexion) {
                // Sin internet se sigue anotando con los camiones que ya tienen cargas.
            }
            // La más reciente primero: el último kilometraje es el mayor entre el chequeo y la última carga.
            for (Carga g : cargas) {
                conocidos.merge(g.vehiculoId(), new Camion(g.vehiculoId(), g.vehiculo(), g.kilometraje()),
                        (v, n) -> new Camion(v.id(), v.nombre(), v.km() == null ? n.km() : Integer.valueOf(Math.max(v.km(), n.km()))));
            }
            return new Datos(cargas, List.copyOf(conocidos.values()));
        }, d -> {
            todas = d.cargas();
            camiones = d.camiones();
            acomodando = true;
            Camion elegido = camion.getValue();
            List<Camion> opciones = new ArrayList<>(List.of(TODOS));
            opciones.addAll(camiones);
            camion.getItems().setAll(opciones);
            camion.setValue(opciones.stream().filter(x -> elegido != null && x.id() != null && x.id().equals(elegido.id()))
                    .findFirst().orElse(TODOS));
            acomodando = false;
            tabla.setDatos(todas);
            filtrar();
        }, e -> tabla.error("No se pudo cargar la gasolina.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        if (acomodando) {
            return;
        }
        String id = camion.getValue() == null ? null : camion.getValue().id();
        YearMonth m = mes.getValue() == null ? YearMonth.now() : mes.getValue();
        java.util.function.Predicate<Carga> delMes = g -> YearMonth.from(g.fecha()).equals(m)
                && (id == null || id.equals(g.vehiculoId()));
        String t = barra.busqueda();
        tabla.setFiltro(g -> delMes.test(g) && Texto.contiene(t, g.responsable(), g.vehiculo()));
        barra.exportar(tabla, "Gasolina");
        barra.setResultados(tabla.cuantos("carga", "cargas"));

        List<Carga> suyas = todas.stream().filter(delMes).toList();
        BigDecimal total = suyas.stream().map(Carga::litros).reduce(BigDecimal.ZERO, BigDecimal::add);
        long importe = suyas.stream().mapToLong(Carga::importeCentavos).sum();
        pagado.setValor(Dinero.formatear(importe)).setContexto(Texto.plural(suyas.size(), "carga", "cargas"));
        litros.setValor(total.stripTrailingZeros().toPlainString()).setContexto(total.signum() == 0 ? "—"
                : "A " + Dinero.formatear(BigDecimal.valueOf(importe).divide(total, 0, RoundingMode.HALF_UP).longValue())
                        + " el litro");
        List<Carga> medibles = suyas.stream()
                // Dos cargas con el mismo kilometraje también gastaron esos litros.
                .filter(g -> g.recorridos() != null && g.recorridos() >= 0).toList();
        BigDecimal conRecorrido = medibles.stream().map(Carga::litros).reduce(BigDecimal.ZERO, BigDecimal::add);
        long km = medibles.stream().mapToLong(Carga::recorridos).sum();
        rinde.setValor(conRecorrido.signum() == 0 || km == 0 ? "—" : BigDecimal.valueOf(km).divide(conRecorrido, 1,
                RoundingMode.HALF_UP).toPlainString()).setContexto(conRecorrido.signum() == 0
                ? "Sale desde la segunda carga" : "En " + Texto.numero(km) + " km recorridos");
    }

    private void eliminar(Carga g) {
        a.enFondoConDeshacer("Carga eliminada", () -> a.admin().combustible().eliminar(g, a.usuario()), this::cargar, "Carga recuperada",
                () -> a.admin().combustible().restaurar(g, a.usuario()));
    }

    private void formulario(Carga g) {
        boolean nueva = g == null;
        if (nueva && camiones.isEmpty()) {
            a.avisos().info("Primero da de alta el camión en «Vehículos».");
            return;
        }
        Dialogo d = new Dialogo(nueva ? "Anotar carga de gasolina" : "Editar carga", null, "mdi2g-gas-station-outline",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(540);
        ComboBox<Camion> cual = new ComboBox<>(FXCollections.observableArrayList(camiones));
        cual.setConverter(Combos.de(Camion::nombre));
        cual.setPromptText("Elige el camión");
        cual.setMaxWidth(Double.MAX_VALUE);
        String elegido = !nueva ? g.vehiculoId() : camion.getValue() != null && camion.getValue().id() != null
                ? camion.getValue().id() : camiones.size() == 1 ? camiones.getFirst().id() : null;
        cual.setValue(camiones.stream().filter(x -> x.id().equals(elegido)).findFirst().orElse(null));
        DatePicker fecha = new DatePicker(nueva ? LocalDate.now() : g.fecha());
        fecha.setEditable(false);
        TextField km = new TextField(nueva ? "" : String.valueOf(g.kilometraje()));
        Campos.soloNumeros(km, 0);
        km.setPromptText("Lo que marca el tablero");
        TextField cuantos = new TextField(nueva ? "" : g.litros().toPlainString());
        Campos.soloNumeros(cuantos, 3);
        cuantos.setPromptText("Ej. 40");
        CampoDinero importe = new CampoDinero().normal();
        importe.setPromptText("0.00");
        if (!nueva) {
            importe.setCentavos(g.importeCentavos());
        }
        TextField quien = new TextField(nueva ? "" : g.responsable());
        quien.setPromptText("Nombre del chofer");
        Formulario.Campo campoCual = Formulario.campo("Camión", cual);
        Formulario.Campo campoKm = Formulario.campo("Kilometraje", km);
        Formulario.Campo campoLitros = Formulario.campo("Litros", cuantos);
        Formulario.Campo campoImporte = Formulario.campo("Cuánto se pagó", importe);
        Formulario.Campo campoQuien = Formulario.campo("Quién cargó", quien);
        // Al elegir el camión sale su último kilometraje y quien cargó la vez pasada.
        String[] puesto = {""};
        Runnable alElegir = () -> {
            Camion v = cual.getValue();
            campoCual.setError(null);
            campoKm.ayuda(nueva && v != null && v.km() != null ? "La última vez tenía " + Texto.numero(v.km()) + " km." : "");
            if (nueva && v != null && quien.getText().equals(puesto[0])) {
                puesto[0] = todas.stream().filter(x -> x.vehiculoId().equals(v.id())).findFirst()
                        .map(Carga::responsable).orElse("");
                quien.setText(puesto[0]);
            }
        };
        cual.valueProperty().addListener((o, x, y) -> alElegir.run());
        alElegir.run();
        km.textProperty().addListener((o, x, y) -> campoKm.setError(null));
        cuantos.textProperty().addListener((o, x, y) -> campoLitros.setError(null));
        importe.textProperty().addListener((o, x, y) -> campoImporte.setError(null));
        quien.textProperty().addListener((o, x, y) -> campoQuien.setError(null));
        d.setContenido(Formulario.fila(campoCual, Formulario.campo("Fecha", fecha)), campoKm,
                Formulario.fila(campoLitros, campoImporte), campoQuien);
        Runnable guardar = () -> {
            boolean valido = true;
            if (cual.getValue() == null) {
                campoCual.setError("Elige el camión.");
                valido = false;
            }
            Integer k = null;
            BigDecimal l = null;
            try {
                k = Integer.valueOf(km.getText().strip());
            } catch (NumberFormatException e) {
                campoKm.setError("Escribe el kilometraje.");
                valido = false;
            }
            try {
                l = new BigDecimal(cuantos.getText().replace(',', '.').strip());
            } catch (NumberFormatException e) {
                campoLitros.setError("Escribe los litros.");
                valido = false;
            }
            if (importe.centavosOCero() <= 0) {
                campoImporte.setError("Escribe cuánto se pagó.");
                valido = false;
            }
            if (quien.getText().isBlank()) {
                campoQuien.setError("Escribe quién cargó.");
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            Carga datos = new Carga(nueva ? null : g.id(), nueva ? null : g.folio(), fecha.getValue(),
                    cual.getValue().id(), cual.getValue().nombre(), k, l, importe.centavosOCero(), quien.getText(), null);
            Runnable anotar = () -> a.guardar(d, nueva ? "Carga anotada" : "Carga corregida",
                    () -> a.admin().combustible().guardar(datos, a.usuario()), this::cargar);
            Integer ultimo = cual.getValue().km();
            // Un número de menos echa a perder lo que rinde el camión en esta carga y en la que sigue.
            if (nueva && ultimo != null && k < ultimo && !fecha.getValue().isBefore(LocalDate.now())) {
                DialogoConfirmacion.mostrar(a.dialogos(), "¿Está bien el kilometraje?", "Escribiste "
                        + Texto.numero(k) + " km y la última vez " + cual.getValue().nombre() + " tenía " + Texto.numero(ultimo) + " km.",
                        "Sí, está bien", false, anotar);
                return;
            }
            java.util.Optional<String> raro = com.cremerias.puntoventa.service.admin.CombustibleService.raro(datos,
                    nueva ? ultimo : null);
            if (raro.isPresent()) {
                DialogoConfirmacion.mostrar(a.dialogos(), "Revisa la carga", raro.get(), "Sí, está bien", false, anotar);
                return;
            }
            anotar.run();
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton(nueva ? "Anotar carga" : "Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(cual.getValue() == null ? cual : km);
        d.vigilarCambios(cual, fecha, km, cuantos, importe, quien);
        a.dialogos().mostrar(d);
    }
}
