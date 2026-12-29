package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.MaskTextField;
import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Horario semanal de un empleado: entrada, salida y descanso opcional por día. */
final class DialogoHorario {

    private record FilaDia(DayOfWeek dia, CheckBox labora, MaskTextField entrada, MaskTextField salida,
                           CheckBox descanso, MaskTextField inicio, MaskTextField fin) {
    }

    private DialogoHorario() {
    }

    static void mostrar(AdminContexto a, Usuario empleado, Runnable alGuardar) {
        Dialogo d = new Dialogo("Horario de " + empleado.nombreCompleto(),
                "Si llega tarde, sale antes o regresa tarde del descanso, su acceso se bloquea hasta que lo autorices.",
                "mdi2c-clock-edit-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(760);
        Map<DayOfWeek, HorarioDia> guardado = a.ctx().auth().accesos().horario(empleado.id());
        // Sin ningún día laborable no tiene horario: se propone el de costumbre, como a alguien nuevo.
        boolean tiene = guardado.values().stream().anyMatch(HorarioDia::labora);
        List<Usuario> companeros = a.admin().usuarios().listar().stream().map(f -> f.usuario())
                .filter(u -> u.activo() && u.rol() != com.cremerias.puntoventa.model.Rol.ADMINISTRADOR
                        && !u.id().equals(empleado.id()) && java.util.Objects.equals(u.sucursalId(), empleado.sucursalId())).toList();
        // A alguien nuevo se le propone el de un compañero de su tienda: casi siempre es el mismo.
        Usuario deQuien = null;
        Map<DayOfWeek, HorarioDia> actual = tiene ? guardado : Map.of();
        for (Usuario u : tiene ? List.<Usuario>of() : companeros) {
            Map<DayOfWeek, HorarioDia> suyo = a.ctx().auth().accesos().horario(u.id());
            if (suyo.values().stream().anyMatch(HorarioDia::labora)) {
                deQuien = u;
                actual = suyo;
                break;
            }
        }

        GridPane grid = new GridPane(14, 10);
        grid.getStyleClass().add("grid-horario");
        String[] encabezados = {"Día", "Entrada", "Salida", "Descanso", "Inicio", "Fin"};
        for (int i = 0; i < encabezados.length; i++) {
            Label l = new Label(encabezados[i]);
            l.getStyleClass().add("grid-surtido-encabezado");
            grid.add(l, i, 0);
        }
        List<FilaDia> filas = new ArrayList<>();
        int r = 1;
        for (DayOfWeek dia : DayOfWeek.values()) {
            HorarioDia h = actual.getOrDefault(dia, dia.getValue() <= 6
                    ? new HorarioDia(dia, true, LocalTime.of(9, 0), LocalTime.of(18, 0), LocalTime.of(14, 0), LocalTime.of(15, 0))
                    : HorarioDia.descanso(dia));
            if (actual.isEmpty() && dia == DayOfWeek.SUNDAY) {
                h = HorarioDia.descanso(dia);
            }
            CheckBox labora = new CheckBox(h.nombreDia());
            labora.setSelected(h.labora());
            MaskTextField entrada = hora(h.entrada());
            MaskTextField salida = hora(h.salida());
            CheckBox descanso = new CheckBox();
            descanso.setSelected(h.tieneDescanso());
            MaskTextField inicio = hora(h.descansoInicio());
            MaskTextField fin = hora(h.descansoFin());
            entrada.setAccessibleText(h.nombreDia() + ", hora de entrada");
            salida.setAccessibleText(h.nombreDia() + ", hora de salida");
            descanso.setAccessibleText(h.nombreDia() + ", tiene descanso");
            inicio.setAccessibleText(h.nombreDia() + ", empieza el descanso");
            fin.setAccessibleText(h.nombreDia() + ", termina el descanso");
            entrada.disableProperty().bind(labora.selectedProperty().not());
            salida.disableProperty().bind(labora.selectedProperty().not());
            descanso.disableProperty().bind(labora.selectedProperty().not());
            inicio.disableProperty().bind(labora.selectedProperty().not().or(descanso.selectedProperty().not()));
            fin.disableProperty().bind(inicio.disableProperty());
            grid.addRow(r++, labora, entrada, salida, descanso, inicio, fin);
            GridPane.setHalignment(descanso, javafx.geometry.HPos.CENTER);
            filas.add(new FilaDia(dia, labora, entrada, salida, descanso, inicio, fin));
        }
        Button copiar = Ui.secundario("Copiar el lunes a los demás días laborables", "mdi2c-content-copy");
        copiar.setOnAction(e -> {
            FilaDia lunes = filas.getFirst();
            for (FilaDia f : filas.subList(1, filas.size())) {
                if (f.labora().isSelected()) {
                    f.entrada().setText(lunes.entrada().getText());
                    f.salida().setText(lunes.salida().getText());
                    f.descanso().setSelected(lunes.descanso().isSelected());
                    f.inicio().setText(lunes.inicio().getText());
                    f.fin().setText(lunes.fin().getText());
                }
            }
        });
        Label ayuda = Ui.texto((deQuien == null ? "" : "Es el mismo horario de " + deQuien.nombreCompleto()
                + "; cámbialo si es distinto. ") + "Horas en formato de 24 h (ej. 09:00, 18:30). Los días sin marcar son de descanso: "
                + "ese día no puede entrar sin tu permiso.", "campo-ayuda");
        CheckBox paraTodos = new CheckBox("Poner el mismo horario a los demás de su sucursal (" + companeros.size() + ")");
        paraTodos.setId("horario-para-todos");
        paraTodos.setTooltip(new javafx.scene.control.Tooltip(companeros.stream().map(Usuario::nombreCompleto)
                .collect(java.util.stream.Collectors.joining("\n"))));
        Label avisoTodos = Ui.texto("Se cambia el horario que ya tengan.", "campo-ayuda");
        avisoTodos.visibleProperty().bind(paraTodos.selectedProperty());
        avisoTodos.managedProperty().bind(avisoTodos.visibleProperty());
        TextField tolerancia = new TextField(String.valueOf(a.ctx().auth().accesos()
                .tolerancia(tiene || deQuien == null ? empleado.id() : deQuien.id())));
        tolerancia.setId("horario-tolerancia");
        Campos.soloNumeros(tolerancia, 0);
        tolerancia.setPrefColumnCount(4);
        tolerancia.setMaxWidth(90);
        tolerancia.setAlignment(Pos.CENTER_LEFT);
        var campoTolerancia = Ui.campo("Minutos de tolerancia", tolerancia)
                .ayuda("Con 10, quien entra a las 9:00 puede llegar hasta las 9:10. Con 0 se bloquea desde el primer minuto.");
        if (companeros.isEmpty()) {
            d.setContenido(campoTolerancia, grid, copiar, ayuda);
        } else {
            d.setContenido(campoTolerancia, grid, copiar, ayuda, paraTodos, avisoTodos);
        }

        Runnable guardar = () -> {
            List<HorarioDia> semana = new ArrayList<>();
            try {
                for (FilaDia f : filas) {
                    if (!f.labora().isSelected()) {
                        semana.add(HorarioDia.descanso(f.dia()));
                        continue;
                    }
                    boolean conDescanso = f.descanso().isSelected();
                    if (conDescanso && leer(f.inicio()) == null && leer(f.fin()) == null) {
                        d.mostrarError(HorarioDia.descanso(f.dia()).nombreDia()
                                + ": escribe a qué hora empieza y termina el descanso, o quítale la marca.");
                        f.inicio().requestFocus();
                        return;
                    }
                    semana.add(new HorarioDia(f.dia(), true, leer(f.entrada()), leer(f.salida()),
                            conDescanso ? leer(f.inicio()) : null, conDescanso ? leer(f.fin()) : null));
                }
            } catch (DateTimeParseException ex) {
                d.mostrarError("Revisa las horas: usa el formato de 24 h, por ejemplo 09:00 o 18:30.");
                return;
            }
            if (semana.stream().noneMatch(HorarioDia::labora)) {
                d.mostrarError("Marca al menos un día." + (tiene ? " Para que entre a cualquier hora, usa «Quitar horario»."
                        : " Si puede entrar a cualquier hora, cierra esta ventana."));
                return;
            }
            int minutos = tolerancia.getText().isBlank() ? 0 : Integer.parseInt(tolerancia.getText());
            if (minutos > 60) {
                d.mostrarError("La tolerancia puede ser de 60 minutos o menos.");
                tolerancia.requestFocus();
                return;
            }
            List<Usuario> quienes = new ArrayList<>(List.of(empleado));
            if (paraTodos.isSelected()) {
                quienes.addAll(companeros);
            }
            a.guardar(d, quienes.size() == 1 ? "Horario guardado: " + empleado.nombreCompleto()
                            : "Horario guardado para " + quienes.size() + " personas",
                    () -> a.ctx().auth().accesos().guardarHorario(quienes, semana, minutos, a.usuario()), alGuardar);
        };
        d.vigilarCambios(grid, tolerancia, paraTodos);
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        if (tiene) {
            d.agregarBoton("Quitar horario", "mdi2c-clock-remove-outline", () -> com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(
                    a.dialogos(), "¿Quitar el horario de " + empleado.nombreCompleto() + "?",
                    "Podrá entrar a cualquier hora y ya no se contarán sus retardos.", "Quitar horario", true, () -> a.guardar(d,
                            empleado.nombreCompleto() + " ya puede entrar a cualquier hora",
                            () -> a.ctx().auth().accesos().guardarHorario(empleado, java.util.Arrays.stream(DayOfWeek.values())
                                    .map(HorarioDia::descanso).toList(), a.usuario()), alGuardar)), "flat", "danger");
        }
        d.agregarBoton("Guardar horario", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(filas.getFirst().entrada());
        a.dialogos().mostrar(d);
    }

    static MaskTextField hora(LocalTime valor) {
        MaskTextField campo = new MaskTextField("29:59");
        campo.setText(valor == null ? "" : valor.toString());
        campo.setPrefColumnCount(5);
        campo.setAlignment(Pos.CENTER);
        // Al entrar se selecciona la hora para escribir encima (09:00 → 08:30 sin borrar).
        Campos.seleccionarAlEnfocar(campo);
        return campo;
    }

    static LocalTime leer(MaskTextField campo) {
        String t = campo.getText() == null ? "" : campo.getText().strip();
        if (t.isEmpty() || t.contains("_")) {
            return null;
        }
        return LocalTime.parse(t);
    }
}
