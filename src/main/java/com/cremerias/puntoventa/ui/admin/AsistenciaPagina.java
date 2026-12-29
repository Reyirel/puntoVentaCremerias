package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.AsistenciaService;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Dia;
import com.cremerias.puntoventa.service.admin.AsistenciaService.Persona;
import com.cremerias.puntoventa.ui.componentes.AtajosPeriodo;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

/** Quién llegó tarde, quién faltó y cuántos días trabajó cada quien. */
public class AsistenciaPagina extends Pagina {

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("EEE d MMM", Formatos.ES);
    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private final Cargador carga = new Cargador();
    private BarraHerramientas barra;
    private ComboBox<Sucursal> sucursal;
    private DatePicker desde;
    private DatePicker hasta;
    private TablaDatos<Persona> tabla;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;
    private final javafx.animation.PauseTransition alCambiarPeriodo =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(150));

    public AsistenciaPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Entradas y retardos";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Entradas y retardos",
                "Sale de la hora en que cada quien entra y sale del sistema. Toca a alguien para ver sus días.");

        sucursal = new ComboBox<>(FXCollections.observableArrayList(TODAS));
        sucursal.setConverter(Combos.sucursal());
        sucursal.setAccessibleText("Sucursal");
        sucursal.setPrefWidth(BarraHerramientas.ANCHO_SUCURSAL);
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setValue(TODAS);
        sucursal.valueProperty().addListener((o, x, y) -> filtrar());
        desde = new DatePicker(LocalDate.now().minusDays(6));
        hasta = new DatePicker(LocalDate.now());
        for (DatePicker p : List.of(desde, hasta)) {
            p.setEditable(false);
            p.setPrefWidth(150);
            p.valueProperty().addListener((o, x, y) -> alCambiarPeriodo.playFromStart());
        }
        alCambiarPeriodo.setOnFinished(e -> cargar());
        Label del = new Label("Del");
        Label al = new Label("al");
        del.getStyleClass().add("etiqueta-filtro");
        al.getStyleClass().add("etiqueta-filtro");

        barra = new BarraHerramientas();
        barra.buscador("Buscar empleado");
        barra.agregar(sucursal);
        barra.agregar(AtajosPeriodo.fila(del, desde, al, hasta));
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(Persona::usuarioId);
        tabla.dosLineas("Empleado", Persona::nombre, p -> p.sucursal() + (p.conHorario() ? "" : " · sin horario")).flexible(240);
        tabla.texto("Vino", p -> Texto.plural(p.vino(), "día", "días")).ancho(90);
        tabla.etiqueta("Faltas", Persona::faltas, v -> v == 0 ? "Ninguna" : Texto.plural(v, "falta", "faltas"),
                v -> v == 0 ? Etiqueta.Tono.NEUTRO : Etiqueta.Tono.PELIGRO).ancho(116);
        tabla.etiqueta("Llegó tarde", Persona::minutosTarde, v -> v == 0 ? "Nunca" : duracion(v) + " en total",
                v -> v == 0 ? Etiqueta.Tono.NEUTRO : Etiqueta.Tono.AVISO).ancho(170);
        var antes = tabla.texto("Salió antes", p -> p.salidasAntes() == 0 ? "—"
                : Texto.plural(p.salidasAntes(), "vez", "veces")).ancho(120);
        tabla.setVacio(new EstadoVacio("mdi2a-account-clock-outline", "No hay empleados.",
                "Dalos de alta en «Usuarios y horarios»."));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos a nadie con esos filtros.", () -> {
            sucursal.setValue(TODAS);
            barra.limpiar();
        }));
        tabla.setAlActivar(p -> {
            mostrarDetalle(p);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, p) -> {
            if (p != null && maestro.estaAbierto()) {
                mostrarDetalle(p);
            }
        });

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 640);
        maestro.setAlCerrar(() -> tabla.tabla().requestFocus());
        maestro.setAnchoCompleto(tabla.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            antes.columna().setVisible(!reducida);
        });
        pagina.getChildren().add(maestro);
        return Ui.ajustable(pagina, maestro, 320);
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        LocalDate d = desde.getValue();
        LocalDate h = hasta.getValue();
        if (d == null || h == null || h.isBefore(d)) {
            a.avisos().advertencia("Revisa las fechas: la primera debe ser antes de la segunda.");
            return;
        }
        tabla.cargando("Cargando entradas…");
        record Datos(List<Sucursal> sucursales, List<Persona> personas) {
        }
        carga.cargar(() -> new Datos(a.admin().sucursales().listar(),
                a.admin().asistencia().personas(a.usuario(), null, d, h)), datos -> {
            String elegida = sucursal.getValue() == null ? null : sucursal.getValue().id();
            List<Sucursal> opciones = new ArrayList<>(List.of(TODAS));
            datos.sucursales().stream().filter(s -> !s.esAlmacen()).forEach(opciones::add);
            sucursal.setItems(FXCollections.observableArrayList(opciones));
            sucursal.setValue(opciones.stream().filter(s -> elegida != null && elegida.equals(s.id())).findFirst().orElse(TODAS));
            // Quien faltó o llegó tarde, arriba.
            tabla.setDatos(datos.personas().stream().sorted(java.util.Comparator.comparingInt(Persona::faltas)
                    .thenComparingInt(Persona::retardos).reversed()).toList());
            filtrar();
            if (maestro.estaAbierto()) {
                if (tabla.seleccionado() != null) {
                    mostrarDetalle(tabla.seleccionado());
                } else {
                    maestro.cerrar();
                }
            }
        }, e -> tabla.error("No se pudieron cargar las entradas.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        String s = sucursal.getValue() == null ? null : sucursal.getValue().id();
        tabla.setFiltro(p -> Texto.contiene(t, p.nombre()) && (s == null || s.equals(p.sucursalId())));
        int faltas = tabla.visibles().stream().mapToInt(Persona::faltas).sum();
        int retardos = tabla.visibles().stream().mapToInt(Persona::retardos).sum();
        barra.exportar(tabla, "Entradas");
        barra.setResultados(Texto.plural(tabla.mostrados(), "empleado", "empleados") + " · "
                + Texto.plural(faltas, "falta", "faltas") + " · " + Texto.plural(retardos, "retardo", "retardos"));
    }

    private void mostrarDetalle(Persona p) {
        detalle.setTitulo(p.nombre(), p.sucursal());
        detalle.setEtiquetas(Etiqueta.de(Texto.plural(p.vino(), "día", "días"), Etiqueta.Tono.NEUTRO));
        List<Node> filas = new ArrayList<>();
        for (Dia dia : p.dias().reversed()) {
            filas.add(PanelDetalle.filaLista(Texto.capitalizar(DIA.format(dia.fecha())), con(dia.nota(), horas(dia)), null, etiqueta(dia)));
        }
        VBox dias = PanelDetalle.seccion("Día por día", filas.isEmpty()
                ? Ui.texto("No entró en estas fechas.", "texto-secundario") : PanelDetalle.lista(filas));
        if (p.conHorario()) {
            detalle.setContenido(dias);
        } else {
            detalle.setContenido(Ui.texto("No tiene horario: ponle uno para saber si llega tarde o falta.",
                    "texto-secundario"), dias);
        }
        var verHorario = Ui.secundario(p.conHorario() ? "Horario" : "Poner horario", "mdi2c-clock-edit-outline");
        verHorario.setOnAction(e -> a.admin().usuarios().listar().stream().map(f -> f.usuario())
                .filter(u -> u.id().equals(p.usuarioId())).findFirst()
                .ifPresent(u -> DialogoHorario.mostrar(a, u, this::cargar)));
        if (!p.conHorario()) {
            detalle.setAcciones(verHorario);
            return;
        }
        var especiales = Ui.secundario("Días especiales", "mdi2c-calendar-star");
        especiales.setOnAction(e -> a.admin().usuarios().listar().stream().map(f -> f.usuario())
                .filter(u -> u.id().equals(p.usuarioId())).findFirst()
                .ifPresent(u -> DialogoDiasEspeciales.mostrar(a, u, this::cargar)));
        detalle.setAcciones(verHorario, especiales);
    }

    private static Label etiqueta(Dia d) {
        return switch (d.estado()) {
            case TARDE -> Etiqueta.de(duracion(d.minutosTarde()) + " tarde", Etiqueta.Tono.AVISO);
            case FALTO, NO_ENTRO -> Etiqueta.de("Faltó", Etiqueta.Tono.PELIGRO);
            case A_TIEMPO -> Etiqueta.de(d.estado().nombre(), Etiqueta.Tono.EXITO);
            default -> Etiqueta.de(d.estado().nombre(), Etiqueta.Tono.NEUTRO);
        };
    }

    private static String con(String nota, String horas) {
        return nota == null ? horas : horas.isEmpty() ? nota : horas + " · " + nota;
    }

    /** «8:05 a 16:00», y lo que haga falta aclarar. */
    private static String horas(Dia d) {
        if (d.llegada() == null) {
            return "";
        }
        if (d.estado() == AsistenciaService.Estado.NO_ENTRO) {
            return "Llegó a las " + d.llegada() + " y no entró";
        }
        if (d.estado() == AsistenciaService.Estado.AUN_NO_LLEGA) {
            return "Llegó a las " + d.llegada() + " y espera permiso";
        }
        String salida = d.sigueDentro() ? " · sigue dentro" : d.salida() == null ? " · no cerró su sesión" : " a " + d.salida();
        return d.llegada() + salida + (d.minutosAntes() > 0 ? " · salió " + duracion(d.minutosAntes()) + " antes" : "")
                + d.fuera().stream().map(r -> " · fuera de " + r.de() + " a " + r.a() + " (" + duracion(r.minutos()) + ")")
                .collect(java.util.stream.Collectors.joining());
    }

    static String duracion(long minutos) {
        return minutos < 60 ? minutos + " min" : minutos / 60 + " h" + (minutos % 60 == 0 ? "" : " " + minutos % 60 + " min");
    }
}
