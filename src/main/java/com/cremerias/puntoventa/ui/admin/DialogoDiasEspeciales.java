package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.MaskTextField;
import com.cremerias.puntoventa.model.DiaEspecial;
import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.UsuarioService;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.Texto;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/** Días que una persona no trabaja o trabaja otras horas: vacaciones, permisos, festivos. */
final class DialogoDiasEspeciales {

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale.of("es", "MX"));

    private DialogoDiasEspeciales() {
    }

    static void mostrar(AdminContexto a, Usuario empleado, Runnable alGuardar) {
        List<UsuarioService.Fila> todos = a.admin().usuarios().listar();
        boolean conHorario = todos.stream().anyMatch(f -> f.usuario().id().equals(empleado.id()) && f.tieneHorario());
        if (empleado.rol() == Rol.ADMINISTRADOR || !conHorario) {
            a.avisos().info(empleado.nombreCompleto() + " no tiene horario: puede entrar cualquier día.");
            return;
        }
        List<Usuario> companeros = todos.stream().filter(UsuarioService.Fila::tieneHorario).map(UsuarioService.Fila::usuario)
                .filter(u -> u.activo() && u.rol() != Rol.ADMINISTRADOR && !u.id().equals(empleado.id())
                        && Objects.equals(u.sucursalId(), empleado.sucursalId())).toList();

        Dialogo d = new Dialogo("Días especiales de " + empleado.nombreCompleto(),
                "Vacaciones, permisos, días festivos u otro horario. Su horario de siempre no cambia.",
                "mdi2c-calendar-star", Dialogo.Tono.ACENTO);
        d.setPrefWidth(640);
        Segmentado<Boolean> trabaja = new Segmentado<Boolean>().opcion(false, "No trabaja", "mdi2b-beach")
                .opcion(true, "Trabaja otras horas", "mdi2c-clock-edit-outline");
        trabaja.setValor(false);
        DatePicker desde = fecha("dia-desde");
        DatePicker hasta = fecha("dia-hasta");
        // Casi siempre es un solo día: la última fecha sigue a la primera.
        desde.valueProperty().addListener((o, antes, dia) -> {
            if (dia != null && (hasta.getValue() == null || hasta.getValue().isBefore(dia)
                    || Objects.equals(hasta.getValue(), antes))) {
                hasta.setValue(dia);
            }
        });
        MaskTextField entrada = DialogoHorario.hora(LocalTime.of(9, 0));
        entrada.setId("dia-entrada");
        MaskTextField salida = DialogoHorario.hora(LocalTime.of(14, 0));
        salida.setId("dia-salida");
        MaskTextField inicio = DialogoHorario.hora(null);
        MaskTextField fin = DialogoHorario.hora(null);
        HBox horas = Formulario.fila(Ui.campo("Entrada", entrada), Ui.campo("Salida", salida),
                Ui.campo("Come de", inicio).ayuda("Vacío si no come"), Ui.campo("a", fin));
        horas.visibleProperty().bind(trabaja.valorProperty().isEqualTo(true));
        horas.managedProperty().bind(horas.visibleProperty());
        TextField motivo = new TextField();
        motivo.setId("dia-motivo");
        motivo.setPromptText("Ej. Vacaciones, permiso, día festivo");
        CheckBox paraTodos = new CheckBox("También para los demás de su sucursal (" + companeros.size() + ")");
        paraTodos.setId("dia-para-todos");
        paraTodos.setTooltip(new Tooltip(companeros.stream().map(Usuario::nombreCompleto).collect(Collectors.joining("\n"))));

        List<Node> contenido = new ArrayList<>(List.of(trabaja,
                Formulario.fila(Ui.campo("Desde", desde), Ui.campo("Hasta", hasta)), horas, Ui.campo("¿Por qué?", motivo)));
        if (!companeros.isEmpty()) {
            contenido.add(paraTodos);
        }
        VBox marcados = PanelDetalle.seccion("Ya marcados");
        llenar(a, d, marcados, empleado, alGuardar);
        contenido.add(marcados);
        d.setContenido(contenido.toArray(Node[]::new));

        Runnable guardar = () -> {
            HorarioDia otras = null;
            if (trabaja.getValor()) {
                try {
                    otras = new HorarioDia(desde.getValue().getDayOfWeek(), true, DialogoHorario.leer(entrada),
                            DialogoHorario.leer(salida), DialogoHorario.leer(inicio), DialogoHorario.leer(fin));
                } catch (DateTimeParseException ex) {
                    d.mostrarError("Revisa las horas: usa el formato de 24 h, por ejemplo 09:00 o 18:30.");
                    return;
                }
            }
            List<Usuario> quienes = new ArrayList<>(List.of(empleado));
            if (paraTodos.isSelected()) {
                quienes.addAll(companeros);
            }
            HorarioDia horario = otras;
            LocalDate primero = desde.getValue();
            LocalDate ultimo = hasta.getValue();
            String porque = motivo.getText();
            a.guardar(d, "Listo: " + (primero.equals(ultimo) ? DIA.format(primero)
                            : "del " + DIA.format(primero) + " al " + DIA.format(ultimo))
                            + (quienes.size() == 1 ? "" : ", para " + quienes.size() + " personas"),
                    () -> a.ctx().auth().accesos().guardarDiasEspeciales(quienes, primero, ultimo, horario, porque, a.usuario()),
                    alGuardar);
        };
        d.vigilarCambios(motivo, paraTodos);
        d.agregarBoton("Cerrar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(motivo);
        a.dialogos().mostrar(d);
    }

    /** Los que ya tiene; los seguidos con el mismo motivo salen en un solo renglón. */
    private static void llenar(AdminContexto a, Dialogo d, VBox seccion, Usuario empleado, Runnable alGuardar) {
        List<List<DiaEspecial>> grupos = new ArrayList<>();
        for (DiaEspecial dia : a.ctx().auth().accesos().diasEspeciales(empleado.id(), a.usuario())) {
            DiaEspecial ultimo = grupos.isEmpty() ? null : grupos.getLast().getLast();
            if (ultimo != null && ultimo.fecha().plusDays(1).equals(dia.fecha()) && ultimo.motivo().equals(dia.motivo())
                    && horas(ultimo).equals(horas(dia))) {
                grupos.getLast().add(dia);
            } else {
                grupos.add(new ArrayList<>(List.of(dia)));
            }
        }
        List<Node> filas = new ArrayList<>();
        for (List<DiaEspecial> grupo : grupos) {
            DiaEspecial primero = grupo.getFirst();
            Button quitar = Ui.boton("Quitar", "mdi2c-close", "small", "flat");
            quitar.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            quitar.setOnAction(e -> d.enviar(() -> {
                a.ctx().auth().accesos().quitarDiasEspeciales(grupo, empleado, a.usuario());
                return null;
            }, r -> {
                llenar(a, d, seccion, empleado, alGuardar);
                a.avisos().exito("Listo: vuelve a su horario de siempre");
                alGuardar.run();
            }));
            String cuando = Texto.capitalizar(DIA.format(primero.fecha()))
                    + (grupo.size() == 1 ? "" : " al " + DIA.format(grupo.getLast().fecha()));
            filas.add(PanelDetalle.filaLista(cuando, horas(primero) + " · " + primero.motivo(), null, quitar));
        }
        seccion.getChildren().setAll(seccion.getChildren().getFirst(), PanelDetalle.lista(filas));
        seccion.setVisible(!filas.isEmpty());
        seccion.setManaged(!filas.isEmpty());
    }

    private static String horas(DiaEspecial dia) {
        HorarioDia h = dia.horario();
        return !h.labora() ? "No trabaja" : h.entrada() + " a " + h.salida()
                + (h.tieneDescanso() ? ", descanso " + h.descansoInicio() + " a " + h.descansoFin() : "");
    }

    private static DatePicker fecha(String id) {
        DatePicker p = new DatePicker(LocalDate.now());
        p.setId(id);
        p.setEditable(false);
        p.setMaxWidth(Double.MAX_VALUE);
        return p;
    }
}
