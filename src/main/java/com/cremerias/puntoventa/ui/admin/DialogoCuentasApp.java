package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.PasswordTextField;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.sync.CuentasApp;
import com.cremerias.puntoventa.sync.CuentasApp.Estado;
import com.cremerias.puntoventa.sync.CuentasApp.RolRuta;
import com.cremerias.puntoventa.sync.ProyectoNube;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import javafx.collections.FXCollections;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Acceso de una persona a la app del camión y al panel web, desde la caja de escritorio:
 *
 * <ul>
 *   <li><b>Cuenta para entrar</b>: correo y contraseña. Si la persona es de una ruta, es la cuenta
 *       del teléfono del camión; si no, la del panel web.</li>
 *   <li><b>Personal de ruta</b>: chofer, encargado o almacén, en qué ruta y su PIN de 4 números
 *       (en el teléfono se elige primero a la persona y luego su PIN).</li>
 * </ul>
 *
 * <p>Lo hace la nube (función {@code cuentas-app}); por eso primero se confirma la contraseña del
 * administrador que lo pide.
 */
final class DialogoCuentasApp {

    private DialogoCuentasApp() {
    }

    static void mostrar(AdminContexto a, Usuario persona) {
        Optional<ProyectoNube> proyecto = a.ctx().proyectoNube();
        if (proyecto.isEmpty()) {
            a.avisos().error("Esta computadora no está conectada a la nube: las cuentas de la app se crean en la nube.");
            return;
        }
        // 1. Confirmar quién lo pide (la nube revisa que sea administrador).
        boolean celular = a.admin().sucursales().esRuta(persona.sucursalId());
        Dialogo d = new Dialogo(celular ? "Cuenta del celular" : "Cuenta web", persona.nombreCompleto(),
                celular ? "mdi2c-cellphone-key" : "mdi2w-web", Dialogo.Tono.ACENTO);
        PasswordTextField clave = new PasswordTextField();
        d.setContenido(Formulario.nota("mdi2i-information-outline", celular
                        ? "Aquí pones el correo y la contraseña con los que entra la app en el celular de este camión."
                        : "Aquí le das a " + persona.nombreCompleto() + " un correo y una contraseña para la página web.",
                        "info"),
                Formulario.campo("Tu contraseña (" + a.usuario().usuario() + ")", clave)
                        .ayuda("Para confirmar que eres administrador. Es la misma con la que entras a la caja."));
        Runnable continuar = () -> {
            if (clave.getPassword().isBlank()) {
                d.mostrarError("Escribe tu contraseña.");
                return;
            }
            CuentasApp cuentas = new CuentasApp(proyecto.get(), a.usuario().usuario(), clave.getPassword().toCharArray());
            d.enviar(() -> cuentas.estado(persona.id()), estado -> {
                d.cerrar();
                editar(a, persona, cuentas, estado);
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Continuar", "mdi2a-arrow-right", continuar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(continuar);
        d.setFocoInicial(clave);
        a.dialogos().mostrar(d);
    }

    /** 2. Lo que tiene hoy y lo que se puede cambiar. */
    private static void editar(AdminContexto a, Usuario persona, CuentasApp cuentas, Estado inicial) {
        Estado[] estado = {inicial};
        Dialogo d = new Dialogo(inicial.esRuta() ? "Cuenta del celular" : "Cuenta web", persona.nombreCompleto(),
                inicial.esRuta() ? "mdi2c-cellphone-key" : "mdi2w-web", Dialogo.Tono.ACENTO);
        d.setPrefWidth(600);

        // --- Cuenta para entrar
        Label hoyCuenta = new Label();
        hoyCuenta.getStyleClass().add("campo-ayuda");
        TextField correo = new TextField(inicial.correo() == null ? "" : inicial.correo());
        correo.setPromptText("Ej. ruta1@cremeria.com");
        PasswordTextField nueva = new PasswordTextField();
        Formulario.Campo campoCorreo = Formulario.campo("Correo", correo);
        Formulario.Campo campoNueva = Formulario.campo("Contraseña", nueva).ayuda("Al menos 8 caracteres.");
        Button guardarCuenta = Ui.principal("", "mdi2c-check");

        // --- Personal de ruta
        Label hoyPersonal = new Label();
        hoyPersonal.getStyleClass().add("campo-ayuda");
        ComboBox<RolRuta> rol = new ComboBox<>(FXCollections.observableArrayList(RolRuta.values()));
        rol.setConverter(Combos.de(RolRuta::nombre));
        rol.setPromptText("Elige");
        List<Sucursal> opcionesRuta = new ArrayList<>();
        opcionesRuta.add(null);
        opcionesRuta.addAll(a.admin().sucursales().rutas());
        ComboBox<Sucursal> ruta = new ComboBox<>(FXCollections.observableArrayList(opcionesRuta));
        ruta.setConverter(Combos.de(s -> s == null ? "Cualquier ruta" : s.nombre()));
        ruta.setValue(null);
        TextField pin = new TextField();
        pin.setPromptText("4 números");
        pin.setPrefColumnCount(6);
        pin.textProperty().addListener((o, x, y) -> {
            if (y != null && !y.matches("\\d{0,4}")) {
                pin.setText(x);
            }
        });
        Formulario.Campo campoPin = Formulario.campo("PIN", pin);
        Button guardarPersonal = Ui.principal("Guardar en el personal", "mdi2c-check");
        Button quitarPersonal = Ui.boton("Quitar del personal", "mdi2a-account-remove-outline", "flat", "danger");

        Runnable pintar = () -> {
            Estado e = estado[0];
            String cuentaDe = e.esRuta() ? "el teléfono del camión" : "el panel web";
            hoyCuenta.setText(e.correo() == null
                    ? "Todavía no tiene cuenta para " + cuentaDe + "."
                    : "Hoy entra a " + cuentaDe + " con " + e.correo() + ".");
            guardarCuenta.setText(e.correo() == null ? "Crear cuenta" : "Guardar cambios");
            CuentasApp.Personal p = e.personal();
            boolean activo = p != null && p.activo();
            if (activo) {
                rol.setValue(p.rol());
                ruta.setValue(opcionesRuta.stream().filter(s -> s != null && s.id().equals(p.sucursalId()))
                        .findFirst().orElse(null));
                hoyPersonal.setText("Está en el personal de ruta como " + p.rol().nombre().toLowerCase()
                        + (p.sucursalId() == null ? ", en cualquier ruta." : ".")
                        + " Deja el PIN vacío para conservar el que tiene.");
            } else {
                hoyPersonal.setText("No está en el personal de ruta: no aparece en el teléfono del camión.");
            }
            campoPin.ayuda(activo ? "Vacío: conserva su PIN. Se puede repetir entre personas." : "Obligatorio. Se puede repetir entre personas.");
            quitarPersonal.setVisible(activo);
            quitarPersonal.setManaged(activo);
        };
        pintar.run();

        guardarCuenta.setOnAction(ev -> {
            if (correo.getText().isBlank() || !correo.getText().contains("@")) {
                campoCorreo.setError("Escribe un correo válido.");
                return;
            }
            if (nueva.getPassword().length() < 8) {
                campoNueva.setError("Al menos 8 caracteres.");
                return;
            }
            d.enviar(() -> cuentas.guardarCuenta(persona.id(), correo.getText(), nueva.getPassword().toCharArray()), e -> {
                estado[0] = e;
                nueva.clear();
                pintar.run();
                a.avisos().exito("Listo: " + persona.nombreCompleto() + " ya puede entrar a "
                        + (e.esRuta() ? "la app del camión" : "la web") + " con " + e.correo());
            });
        });
        correo.textProperty().addListener((o, x, y) -> campoCorreo.setError(null));
        nueva.passwordProperty().addListener((o, x, y) -> campoNueva.setError(null));

        guardarPersonal.setOnAction(ev -> {
            if (rol.getValue() == null) {
                d.mostrarError("Elige si es chofer, encargado o almacén.");
                return;
            }
            boolean activo = estado[0].personal() != null && estado[0].personal().activo();
            if (!pin.getText().matches("\\d{4}") && !(activo && pin.getText().isEmpty())) {
                campoPin.setError("El PIN son 4 números.");
                return;
            }
            Sucursal r = ruta.getValue();
            d.enviar(() -> cuentas.guardarPersonal(persona.id(), rol.getValue(), r == null ? null : r.id(), pin.getText()), e -> {
                estado[0] = e;
                pin.clear();
                pintar.run();
                a.avisos().exito(persona.nombreCompleto() + " ya aparece en el teléfono del camión como "
                        + rol.getValue().nombre().toLowerCase() + ".");
            });
        });
        pin.textProperty().addListener((o, x, y) -> campoPin.setError(null));
        quitarPersonal.setOnAction(ev -> com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(a.dialogos(),
                "¿Quitar a " + persona.nombreCompleto() + " del camión?",
                "Ya no podrá entrar al teléfono con su PIN. Si está en ruta, termina su día. Sus ventas se conservan.",
                "Quitar del personal", true, () -> d.enviar(() -> cuentas.quitarPersonal(persona.id()), e -> {
                    estado[0] = e;
                    pintar.run();
                    a.avisos().exito(persona.nombreCompleto() + " ya no entra al teléfono del camión.");
                })));

        HBox botonesCuenta = new HBox(guardarCuenta);
        HBox botonesPersonal = new HBox(8, guardarPersonal, quitarPersonal);
        VBox cuenta = Formulario.seccion(inicial.esRuta() ? "Cuenta del teléfono del camión" : "Cuenta del panel web",
                inicial.esRuta()
                        ? "Con este correo y contraseña se entra a la app en el teléfono de esta ruta."
                        : "Con este correo y contraseña entra a la página web del sistema.",
                hoyCuenta, Formulario.fila(campoCorreo, campoNueva), botonesCuenta);
        VBox personal = Formulario.seccionSeparada("Personal de ruta (PIN)",
                "Para que aparezca en el teléfono del camión: ahí escribe su usuario y su PIN.",
                hoyPersonal, Formulario.fila(Formulario.campo("Es", rol), Formulario.campo("Ruta", ruta), campoPin),
                botonesPersonal);
        // El PIN del teléfono se pone en un solo lugar: «Nuevo usuario › En un camión» o Choferes.
        d.setContenido(cuenta);
        d.agregarBoton("Cerrar", null, d::cerrar, "flat");
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(correo);
        a.dialogos().mostrar(d);
    }
}
