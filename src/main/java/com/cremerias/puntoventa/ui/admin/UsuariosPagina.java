package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.PasswordTextField;
import com.cremerias.puntoventa.model.DiaEspecial;
import com.cremerias.puntoventa.model.HorarioDia;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.UsuarioService;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.ElegirUno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Usuarios: alta con rol y sucursal, edición, contraseña, horario, habilitación y borrado. */
public class UsuariosPagina extends Pagina {

    /** Estado del usuario en una sola palabra (para ordenar y filtrar). */
    private enum Estado {
        ACTIVO("Activo", Etiqueta.Tono.EXITO), BLOQUEADO("Acceso bloqueado", Etiqueta.Tono.PELIGRO),
        DESHABILITADO("Deshabilitado", Etiqueta.Tono.NEUTRO);

        final String texto;
        final Etiqueta.Tono tono;

        Estado(String texto, Etiqueta.Tono tono) {
            this.texto = texto;
            this.tono = tono;
        }
    }

    private static final String TODOS_ROLES = "Todos los puestos";

    private final Cargador carga = new Cargador();
    private final Cargador cargaDetalle = new Cargador();
    private final Cargador cargaMes = new Cargador();
    private BarraHerramientas barra;
    private ComboBox<String> rol;
    private TablaDatos<UsuarioService.Fila> tabla;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;

    public UsuariosPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Usuarios y horarios";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button nuevo = Ui.principal("Nuevo usuario", "mdi2p-plus");
        nuevo.setOnAction(e -> nuevo(null));
        VBox pagina = Ui.pagina("Usuarios y horarios",
                "Cada empleado tiene un puesto y una sucursal. Si tiene horario y no lo cumple, su acceso se bloquea.", nuevo);

        barra = new BarraHerramientas();
        barra.buscador("Buscar nombre, usuario o sucursal");
        List<String> roles = new ArrayList<>(List.of(TODOS_ROLES));
        for (Rol r : Rol.values()) {
            roles.add(r.nombre());
        }
        rol = barra.filtro("Puesto", new ComboBox<>(FXCollections.observableArrayList(roles)), TODOS_ROLES, r -> r);
        rol.setValue(TODOS_ROLES);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(f -> f.usuario().id());
        tabla.dosLineas("Empleado", f -> f.usuario().nombreCompleto(), f -> "Usuario: " + f.usuario().usuario()).flexible(220);
        tabla.nodo("Puesto", f -> Etiqueta.conIcono(f.usuario().rol().nombre(), f.usuario().rol().icono(), Etiqueta.Tono.NEUTRO))
                .ancho(150).minimo(150).exportar(f -> f.usuario().rol().nombre());
        tabla.textoLargo("Sucursal", UsuarioService.Fila::sucursal).flexible(200);
        var columnaHorario = tabla.etiqueta("Horario", f -> f.usuario().rol() == Rol.ADMINISTRADOR ? 2 : f.tieneHorario() ? 0 : 1,
                v -> v == 0 ? "Con horario" : v == 1 ? "A cualquier hora" : "Siempre (admin.)",
                v -> Etiqueta.Tono.NEUTRO).ancho(150);
        var columnaEstado = tabla.etiqueta("Estado", UsuariosPagina::estado, e -> e.texto, e -> e.tono).ancho(136);
        var columnaAcciones = tabla.acciones(
                Accion.<UsuarioService.Fila>boton("mdi2p-pencil-outline", "Editar", f -> formulario(f.usuario())),
                Accion.<UsuarioService.Fila>boton("mdi2c-clock-edit-outline", "Horario",
                        f -> DialogoHorario.mostrar(a, f.usuario(), this::cargar))
                        .si(f -> f.usuario().rol() != Rol.ADMINISTRADOR),
                Accion.<UsuarioService.Fila>menu("mdi2c-calendar-star", f -> "Días especiales…",
                        f -> DialogoDiasEspeciales.mostrar(a, f.usuario(), this::cargar)).si(UsuarioService.Fila::tieneHorario),
                Accion.<UsuarioService.Fila>menu("mdi2k-key-outline", f -> "Cambiar contraseña…", f -> password(f.usuario())),
                Accion.<UsuarioService.Fila>menu("mdi2w-web", f -> "Cuenta para la página web…",
                        f -> DialogoCuentasApp.mostrar(a, f.usuario())),
                Accion.<UsuarioService.Fila>menu("mdi2e-eye-off-outline",
                        f -> f.usuario().activo() ? "Deshabilitar…" : "Habilitar…", f -> cambiarActivo(f.usuario())),
                Accion.<UsuarioService.Fila>menu("mdi2t-trash-can-outline", f -> "Eliminar…", f -> eliminar(f.usuario()))
                        .peligrosa());
        tabla.marcar("atenuada", f -> !f.usuario().activo());
        tabla.setVacio(new EstadoVacio("mdi2a-account-group-outline", "No hay usuarios.", null)
                .accion("Nuevo usuario", "mdi2p-plus", () -> nuevo(null)));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos usuarios con estos filtros.", barra::limpiar));
        tabla.setAlActivar(f -> {
            mostrarDetalle(f);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, f) -> {
            if (f != null && maestro.estaAbierto()) {
                mostrarDetalle(f);
            }
        });

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 640);
        maestro.setAlCerrar(() -> {
            cargaDetalle.cancelar();
            tabla.tabla().requestFocus();
        });
        maestro.setAnchoCompleto(tabla.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            columnaHorario.columna().setVisible(!reducida);
            columnaEstado.columna().setVisible(!reducida);
            columnaAcciones.columna().setVisible(!reducida);
        });
        pagina.getChildren().add(maestro);
        return Ui.ajustable(pagina, maestro, 320);
    }

    private static Estado estado(UsuarioService.Fila f) {
        return !f.usuario().activo() ? Estado.DESHABILITADO : f.accesoBloqueado() ? Estado.BLOQUEADO : Estado.ACTIVO;
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    /** {@code nuevo}, o {@code nuevo:<id de la sucursal>} para que ya salga elegida. */
    /** El que se pidió desde «Ir a…»: se elige en cuanto cargue la lista. */
    private String porVer;

    @Override
    public void abrir(String seccion) {
        if (seccion.startsWith("ver:")) {
            porVer = seccion.substring("ver:".length());
            barra.limpiar();
            cargar();
            return;
        }
        if (seccion.equals("nuevo")) {
            nuevo(null);
        } else if (seccion.startsWith("nuevo:")) {
            nuevo(seccion.substring("nuevo:".length()));
        }
    }

    private void cargar() {
        tabla.cargando("Cargando usuarios…");
        carga.cargar(() -> a.admin().usuarios().listar(), lista -> {
            tabla.setDatos(lista);
            filtrar();
            if (porVer != null) {
                if (tabla.seleccionar(porVer)) {
                    maestro.abrir();
                }
                porVer = null;
            }
            if (maestro.estaAbierto()) {
                if (tabla.seleccionado() != null) {
                    mostrarDetalle(tabla.seleccionado());
                } else {
                    maestro.cerrar();
                }
            }
        }, e -> tabla.error("No se pudieron cargar los usuarios.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        String r = rol.getValue() == null ? TODOS_ROLES : rol.getValue();
        tabla.setFiltro(f -> Texto.contiene(t, f.usuario().nombreCompleto(), f.usuario().usuario(), f.sucursal())
                && (TODOS_ROLES.equals(r) || f.usuario().rol().nombre().equals(r)));
        long bloqueados = tabla.datos().stream().filter(f -> estado(f) == Estado.BLOQUEADO).count();
        barra.exportar(tabla, "Usuarios");
        barra.setResultados(tabla.cuantos("usuario", "usuarios")
                + (bloqueados > 0 ? " · " + bloqueados + " con acceso bloqueado" : ""));
    }

    private void mostrarDetalle(UsuarioService.Fila f) {
        Usuario u = f.usuario();
        detalle.setTitulo(u.nombreCompleto(), "Usuario: " + u.usuario());
        Estado e = estado(f);
        detalle.setEtiquetas(Etiqueta.conIcono(u.rol().nombre(), u.rol().icono(), Etiqueta.Tono.NEUTRO), Etiqueta.de(e.texto, e.tono));
        VBox datos = PanelDetalle.seccion("Datos",
                PanelDetalle.dato("Sucursal", f.sucursal()),
                PanelDetalle.dato("Último acceso", u.ultimoAcceso() == null ? "Nunca" : Formatos.fechaHora(u.ultimoAcceso())),
                PanelDetalle.dato("Intentos fallidos", String.valueOf(u.intentosFallidos())));
        List<Node> secciones = new ArrayList<>(List.of(datos));
        VBox mes = PanelDetalle.seccion("Este mes en la caja");
        mes.setVisible(false);
        mes.setManaged(false);
        secciones.add(mes);
        java.time.LocalDate hoy = java.time.LocalDate.now();
        cargaMes.cargar(() -> new com.cremerias.puntoventa.service.admin.ResumenDiaService(a.ctx().database())
                .persona(u.id(), hoy.withDayOfMonth(1), hoy), p -> llenarMes(mes, p), err -> { });
        if (u.bloqueado(Instant.now())) {
            secciones.add(Formulario.nota("mdi2l-lock-outline", "Bloqueado por intentos fallidos hasta "
                    + Formatos.fechaHora(u.bloqueadoHasta()) + ". Cambiar su contraseña quita el bloqueo.", "aviso"));
        }
        VBox horario = PanelDetalle.seccion("Horario", Ui.texto(u.rol() == Rol.ADMINISTRADOR
                ? "Sin restricción de horario." : "Cargando…", "texto-secundario"));
        secciones.add(horario);
        detalle.setContenido(secciones.toArray(Node[]::new));

        Button editar = Ui.principal("Editar", "mdi2p-pencil-outline");
        editar.setOnAction(x -> formulario(u));
        Button verHorario = Ui.secundario("Horario", "mdi2c-clock-edit-outline");
        verHorario.setOnAction(x -> DialogoHorario.mostrar(a, u, this::cargar));
        Button clave = Ui.secundario("Contraseña", "mdi2k-key-outline");
        clave.setOnAction(x -> password(u));
        Button app = Ui.secundario("Cuenta web", "mdi2w-web");
        app.setOnAction(x -> DialogoCuentasApp.mostrar(a, u));
        app.setAccessibleText("Cuenta web: correo y contraseña para la página web");
        if (u.rol() == Rol.ADMINISTRADOR) {
            detalle.setAcciones(editar, clave, app); // entra a cualquier hora: el horario no le aplica
        } else {
            detalle.setAcciones(editar, verHorario, clave, app);
        }

        if (u.rol() != Rol.ADMINISTRADOR) {
            cargaDetalle.cargar(() -> new Tiempos(a.ctx().auth().accesos().horario(u.id()),
                            a.ctx().auth().accesos().tolerancia(u.id()), a.ctx().auth().accesos().diasEspeciales(u.id(), a.usuario())),
                    t -> llenarHorario(horario, t, u),
                    err -> horario.getChildren().set(1, Ui.texto("No se pudo cargar el horario.", "texto-error")));
        }
    }

    /** Cuánto vendió y cómo le cuadró la caja; quien no cobra no lleva esta parte. */
    private static void llenarMes(VBox seccion, com.cremerias.puntoventa.service.admin.ResumenDiaService.Persona p) {
        if (p.tickets() == 0 && p.cortes() == 0 && p.canceladas() == 0) {
            return;
        }
        seccion.getChildren().add(PanelDetalle.dato("Vendió", Dinero.formatear(p.ventas()) + " en "
                + Texto.plural(p.tickets(), "venta", "ventas")));
        if (p.canceladas() > 0) {
            seccion.getChildren().add(PanelDetalle.dato("Canceladas", Texto.plural(p.canceladas(), "venta", "ventas")));
        }
        if (p.cortes() > 0) {
            seccion.getChildren().add(PanelDetalle.dato("Cortes", p.descuadres() == 0
                    ? p.cortes() == 1 ? "1, y cuadró" : p.cortes() + ", todos cuadraron"
                    : p.descuadres() + " de " + p.cortes() + " no " + (p.descuadres() == 1 ? "cuadró" : "cuadraron")));
        }
        if (p.faltantes() > 0) {
            seccion.getChildren().add(PanelDetalle.dato("Le faltó", Dinero.formatear(p.faltantes())));
        }
        if (p.sobrantes() > 0) {
            seccion.getChildren().add(PanelDetalle.dato("Le sobró", Dinero.formatear(p.sobrantes())));
        }
        seccion.setVisible(true);
        seccion.setManaged(true);
    }

    /** Su horario de siempre y lo que lo cambia. */
    private record Tiempos(Map<DayOfWeek, HorarioDia> semana, int tolerancia, List<DiaEspecial> especiales) {
    }

    private void llenarHorario(VBox seccion, Tiempos t, Usuario u) {
        Map<DayOfWeek, HorarioDia> mapa = t.semana();
        if (mapa.values().stream().noneMatch(HorarioDia::labora)) {
            seccion.getChildren().set(1, Ui.texto("Sin horario: puede entrar a cualquier hora.", "texto-secundario"));
            return;
        }
        List<Node> filas = new ArrayList<>();
        for (DayOfWeek dia : DayOfWeek.values()) {
            HorarioDia h = mapa.getOrDefault(dia, HorarioDia.descanso(dia));
            String horas = !h.labora() ? "Descansa"
                    : h.entrada() + " – " + h.salida() + (h.tieneDescanso() ? " · comida " + h.descansoInicio() + "–" + h.descansoFin() : "");
            filas.add(PanelDetalle.dato(h.nombreDia(), horas));
        }
        VBox v = new VBox(4);
        v.getChildren().addAll(filas);
        if (t.tolerancia() > 0) {
            v.getChildren().add(PanelDetalle.dato("Tolerancia", Texto.plural(t.tolerancia(), "minuto", "minutos")));
        }
        java.time.LocalDate hoy = java.time.LocalDate.now();
        long proximos = t.especiales().stream().filter(x -> !x.fecha().isBefore(hoy)).count();
        Button especiales = Ui.secundario(proximos == 0 ? "Días especiales" : "Días especiales (" + proximos + ")",
                "mdi2c-calendar-star");
        especiales.setOnAction(x -> DialogoDiasEspeciales.mostrar(a, u, this::cargar));
        v.getChildren().add(especiales);
        seccion.getChildren().set(1, v);
    }

    /** @param sucursalId la sucursal ya elegida, o null (si solo hay una, sale elegida sola) */
    private void nuevo(String sucursalId) {
        formulario(null, sucursalId);
    }

    private void formulario(Usuario u) {
        formulario(u, u.sucursalId());
    }

    private void formulario(Usuario u, String sucursalId) {
        boolean nuevo = u == null;
        Dialogo d = new Dialogo(nuevo ? "Nuevo usuario" : "Editar usuario",
                nuevo ? "Elige qué va a hacer y llena sus datos." : u.nombreCompleto(),
                "mdi2a-account-group-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(580);
        TextField nombre = new TextField(nuevo ? "" : u.nombreCompleto());
        TextField usuario = new TextField(nuevo ? "" : u.usuario());
        usuario.setPromptText("Ej. mlopez");
        if (nuevo) {
            // El usuario se propone solo con el nombre (María López → mlopez); si lo escriben a mano, se respeta.
            java.util.Set<String> ocupados = new java.util.HashSet<>();
            a.admin().usuarios().listar().forEach(x -> ocupados.add(x.usuario().usuario().toLowerCase(java.util.Locale.ROOT)));
            boolean[] propio = {false};
            boolean[] poniendo = {false};
            usuario.textProperty().addListener((o, x, y) -> {
                if (!poniendo[0]) {
                    propio[0] = y != null && !y.isBlank();
                }
            });
            nombre.textProperty().addListener((o, x, y) -> {
                if (propio[0]) {
                    return;
                }
                poniendo[0] = true;
                usuario.setText(usuarioPropuesto(y, ocupados));
                poniendo[0] = false;
            });
        }
        PasswordTextField password = new PasswordTextField();
        // Se escribe una sola vez: para no equivocarse, se puede ver.
        javafx.scene.control.CheckBox verPassword = new javafx.scene.control.CheckBox("Ver la contraseña");
        password.revealPasswordProperty().bind(verPassword.selectedProperty());
        ElegirUno<Rol> puesto = new ElegirUno<>(Rol::nombre, r -> switch (r) {
            case ADMINISTRADOR -> "mdi2w-warehouse";
            case SUPERVISOR -> "mdi2a-account-check-outline";
            case CAJERO -> "mdi2c-cash-register";
        });
        puesto.setOpciones(List.of(Rol.CAJERO, Rol.SUPERVISOR, Rol.ADMINISTRADOR));
        Sucursal almacen = a.admin().sucursales().almacen().orElse(null);
        java.util.function.Supplier<List<Sucursal>> tiendas = () -> a.admin().sucursales().activas().stream()
                .filter(x -> !a.admin().sucursales().esRuta(x.id()) || (!nuevo && x.id().equals(u.sucursalId())))
                .toList();
        List<Sucursal> lugares = tiendas.get();
        ElegirUno<Sucursal> sucursal = new ElegirUno<>(Sucursal::nombre, x -> a.admin().sucursales().esRuta(x.id())
                ? "mdi2t-truck-outline" : "mdi2s-storefront-outline");
        sucursal.setOpciones(lugares);
        Formulario.Campo campoRol = Formulario.campo("Puesto", puesto);
        Formulario.Campo campoSucursal = Formulario.campo("¿En qué sucursal trabaja?", sucursal);
        // Sin sucursales no hay nada que tocar: se dice y se lleva a crear la primera.
        Button crearSucursal = new Button("Crear la primera sucursal", new org.kordamp.ikonli.javafx.FontIcon("mdi2p-plus"));
        crearSucursal.setOnAction(e -> {
            d.cerrar();
            a.irA().accept("sucursales#nueva");
        });
        puesto.valorProperty().addListener((o, x, r) -> {
            boolean admin = r == Rol.ADMINISTRADOR;
            mostrar(!admin && !lugares.isEmpty(), campoSucursal);
            mostrar(!admin && lugares.isEmpty(), crearSucursal);
            campoRol.ayuda(r == null ? null : switch (r) {
                case ADMINISTRADOR -> "Trabaja en el almacén central y ve todas las sucursales: no hay que elegirle una.";
                case SUPERVISOR -> "Vende, autoriza en la caja, hace los cortes y recibe lo que manda el almacén.";
                case CAJERO -> "Vende y cobra en la caja de su sucursal.";
            });
        });
        // A una tienda sin supervisor le falta uno antes que un cajero: es quien recibe y autoriza.
        String tiendaDelAlta = lugares.size() == 1 ? lugares.getFirst().id() : sucursalId;
        boolean faltaSupervisor = nuevo && tiendaDelAlta != null && a.admin().usuarios().listar().stream()
                .map(x -> x.usuario()).noneMatch(x -> x.activo() && x.rol() == Rol.SUPERVISOR && tiendaDelAlta.equals(x.sucursalId()));
        puesto.setValor(!nuevo ? u.rol() : faltaSupervisor ? Rol.SUPERVISOR : Rol.CAJERO);
        if (lugares.size() == 1) {
            sucursal.setValor(lugares.getFirst());
        } else {
            lugares.stream().filter(s -> s.id().equals(sucursalId)).findFirst().ifPresent(sucursal::setValor);
        }
        Formulario.Campo campoNombre = Formulario.campo("Nombre completo", nombre);
        com.cremerias.puntoventa.ui.componentes.NombreParecido.vigilar(nombre, campoNombre,
                () -> a.admin().usuarios().listar().stream().map(x -> x.usuario().nombreCompleto()).toList(),
                nuevo ? null : u.nombreCompleto(), "a alguien");
        Formulario.Campo campoUsuario = Formulario.campo("Usuario para iniciar sesión", usuario);
        Formulario.Campo campoPassword = Formulario.campo("Contraseña", password);
        if (nuevo) {
            campoPassword.ayuda(AYUDA_PASSWORD);
        }
        nombre.textProperty().addListener((o, x, y) -> campoNombre.setError(null));
        usuario.textProperty().addListener((o, x, y) -> campoUsuario.setError(null));
        password.passwordProperty().addListener((o, x, y) -> campoPassword.setError(null));
        sucursal.valorProperty().addListener((o, x, y) -> {
            campoSucursal.setError(null);
            campoSucursal.ayuda(y != null && a.admin().sucursales().esRuta(y.id())
                    ? "Es la cuenta del celular de ese camión." : null);
        });
        // Quién es, qué hace y dónde; al final, con qué entra.
        VBox filaRol = new VBox(14, campoRol, campoSucursal, crearSucursal);
        VBox contenido = new VBox(14, campoNombre, filaRol);
        Node filaClaves = nuevo ? Formulario.fila(campoUsuario, new VBox(6, campoPassword, verPassword)) : campoUsuario;
        contenido.getChildren().add(filaClaves);

        // Lo primero al dar de alta: qué va a hacer la persona. Así cada quien llena solo lo suyo.
        Segmentado<String> tipo = new Segmentado<String>()
                .opcion(CAJA, "En una caja", "mdi2c-cash-register")
                .opcion(CAMION, "En un camión", "mdi2t-truck-outline");
        Formulario.Campo campoTipo = Formulario.campo("¿Qué va a hacer?", tipo);
        ComboBox<String> rolRuta = new ComboBox<>(FXCollections.observableArrayList("CHOFER", "ALMACEN"));
        rolRuta.setConverter(Combos.de(RutasDatos::rolRuta));
        rolRuta.setValue("CHOFER");
        rolRuta.setMaxWidth(Double.MAX_VALUE);
        List<Sucursal> rutasConCualquiera = new ArrayList<>();
        rutasConCualquiera.add(null);
        rutasConCualquiera.addAll(a.admin().sucursales().rutas());
        ComboBox<Sucursal> rutaCamion = new ComboBox<>(FXCollections.observableArrayList(rutasConCualquiera));
        rutaCamion.setConverter(Combos.de(x -> x == null ? "Cualquier ruta" : x.nombre()));
        rutaCamion.setMaxWidth(Double.MAX_VALUE);
        rutaCamion.setPromptText("Cualquier ruta");
        TextField pin = new TextField();
        pin.setPromptText("4 números");
        pin.textProperty().addListener((o, x, y) -> {
            if (y != null && !y.matches("\\d{0,4}")) {
                pin.setText(x);
            }
        });
        Formulario.Campo campoPin = Formulario.campo("PIN para el teléfono", pin)
                .ayuda("Entra al teléfono del camión con su usuario, que sale al terminar, y este PIN. Se puede repetir entre personas.");
        Node filaCamion = Formulario.fila(Formulario.campo("Es", rolRuta)
                        .ayuda("Chofer: vende y entrega. Almacén: firma la carga."),
                Formulario.campo("Ruta", rutaCamion).ayuda("«Cualquier ruta» si cubre varias."));
        pin.textProperty().addListener((o, x, y) -> campoPin.setError(null));
        if (nuevo) {
            contenido.getChildren().add(0, campoTipo);
            contenido.getChildren().addAll(filaCamion, campoPin);
            Runnable mostrarTipo = () -> {
                String t = tipo.getValor();
                mostrar(CAJA.equals(t), filaClaves, filaRol);
                mostrar(CAMION.equals(t), filaCamion, campoPin);
            };
            tipo.valorProperty().addListener((o, x, y) -> mostrarTipo.run());
            mostrarTipo.run();
        }
        d.setContenido(contenido);
        Consumer<Boolean> guardarYSeguir = otro -> {
            String t = nuevo ? tipo.getValor() : CAJA;
            if (CAMION.equals(t)) {
                guardarCamion(d, nombre, campoNombre, rolRuta.getValue(), rutaCamion.getValue(), pin, campoPin);
                return;
            }
            boolean valido = true;
            if (nombre.getText() == null || nombre.getText().isBlank()) {
                campoNombre.setError("Escribe el nombre completo.");
                valido = false;
            }
            if (usuario.getText() == null || usuario.getText().isBlank()) {
                campoUsuario.setError("Escribe el usuario con el que entrará.");
                valido = false;
            }
            if (nuevo && password.getPassword().isBlank()) {
                campoPassword.setError("Escribe su contraseña.");
                valido = false;
            }
            if (puesto.getValor() != Rol.ADMINISTRADOR && sucursal.getValor() == null) {
                if (lugares.isEmpty()) {
                    d.mostrarError("Primero crea la sucursal donde va a trabajar.");
                } else {
                    campoSucursal.setError("Toca la sucursal donde va a trabajar.");
                }
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            Sucursal lugar = puesto.getValor() == Rol.ADMINISTRADOR ? almacen : sucursal.getValor();
            String elegida = lugar == null ? null : lugar.id();
            char[] clave = password.getPassword().toCharArray();
            Rol rolElegido = puesto.getValor();
            String nombreTexto = nombre.getText();
            String usuarioTexto = usuario.getText();
            Runnable enviar = () -> a.guardar(d, (nuevo ? "Usuario creado: " : "Usuario actualizado: ") + nombreTexto.strip()
                            + " · " + rolElegido.nombre() + (lugar == null ? "" : " en " + lugar.nombre()),
                    () -> nuevo
                            ? a.admin().usuarios().crear(nombreTexto, usuarioTexto, clave, rolElegido, elegida, a.usuario())
                            : a.admin().usuarios().editar(u, nombreTexto, usuarioTexto, rolElegido, elegida, a.usuario()),
                    () -> {
                        cargar();
                        if (otro) {
                            nuevo(rolElegido == Rol.ADMINISTRADOR ? null : elegida); // casi siempre son varios de la misma sucursal
                        } else if (nuevo && rolElegido != Rol.ADMINISTRADOR) {
                            SiguientePaso.trasUsuario(a, () -> ofrecerHorario(usuarioTexto.strip()));
                        } else if (nuevo) {
                            ofrecerCuentaWeb(usuarioTexto.strip());
                        } else if (rolElegido == Rol.ADMINISTRADOR && u.rol() != Rol.ADMINISTRADOR) {
                            // La que tenía pudo ser de 6: la de administrador abre todo y lleva 8.
                            a.avisos().conAccion("Ya es administrador. Ponle una contraseña nueva de 8 letras o números.",
                                    "Cambiar contraseña", () -> password(u.conRol(Rol.ADMINISTRADOR), true));
                        }
                    });
            if (rolElegido == Rol.ADMINISTRADOR && (nuevo || u.rol() != Rol.ADMINISTRADOR)) {
                DialogoClave.mostrar(a, "Confirma que eres tú", nombreTexto.strip()
                        + " podrá ver y cambiar todo: dinero, precios y usuarios.", "Hacer administrador", enviar);
            } else {
                enviar.run();
            }
        };
        Runnable guardar = () -> guardarYSeguir.accept(false);
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        if (nuevo) {
            Button otro = d.agregarBoton("Crear y agregar otro", "mdi2p-plus", () -> guardarYSeguir.accept(true), "");
            // Los de un camión tienen su propio alta, que sigue en la ruta.
            otro.visibleProperty().bind(tipo.valorProperty().isEqualTo(CAJA));
            otro.managedProperty().bind(otro.visibleProperty());
        }
        d.agregarBoton(nuevo ? "Crear usuario" : "Guardar cambios", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(nombre);
        d.vigilarCambios(nombre, usuario, password, puesto, sucursal);
        a.dialogos().mostrar(d);
    }

    private static final String CAJA = "CAJA";
    private static final String CAMION = "CAMION";

    private static void mostrar(boolean si, Node... nodos) {
        for (Node n : nodos) {
            n.setVisible(si);
            n.setManaged(si);
        }
    }

    /** Alta de un chofer o almacén: su nombre, su ruta y su PIN, todo de una vez. */
    /** «María López Pérez» → «mlopez»; si ya existe, «mlopez2». Sin acentos ni espacios. */
    static String usuarioPropuesto(String nombre, java.util.Set<String> ocupados) {
        if (nombre == null || nombre.isBlank()) {
            return "";
        }
        String limpio = java.text.Normalizer.normalize(nombre.strip().toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("[^a-z0-9 ]", "");
        String[] partes = limpio.split("\\s+");
        String base = partes.length == 1 ? partes[0] : partes[0].charAt(0) + partes[1];
        if (base.isEmpty()) {
            return "";
        }
        String propuesta = base;
        for (int i = 2; ocupados.contains(propuesta); i++) {
            propuesta = base + i;
        }
        return propuesta;
    }

    private void guardarCamion(Dialogo d, TextField nombre, Formulario.Campo campoNombre, String rolRuta,
                               Sucursal rutaCamion, TextField pin, Formulario.Campo campoPin) {
        boolean valido = true;
        String nombreTexto = nombre.getText() == null ? "" : nombre.getText().strip();
        if (nombreTexto.isEmpty()) {
            campoNombre.setError("Escribe el nombre completo.");
            valido = false;
        }
        if (!pin.getText().matches("\\d{4}")) {
            campoPin.setError("Escribe un PIN de 4 números.");
            valido = false;
        }
        if (!valido) {
            com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
        }
        String pinTexto = pin.getText();
        String rutaId = rutaCamion == null ? null : rutaCamion.id();
        String[] id = new String[1];
        a.guardar(d, RutasDatos.rolRuta(rolRuta) + " creado: " + nombreTexto,
                () -> {
                    id[0] = AltasSinCaja.crearPersona(a, nombreTexto);
                    return null;
                },
                () -> {
                    cargar();
                    AltasSinCaja.ponerEnRuta(a, id[0], nombreTexto, rolRuta, rutaId, pinTexto, null);
                });
    }

    /** Un administrador nuevo casi siempre necesita entrar a la página web: se le ofrece de una vez. */
    private void ofrecerCuentaWeb(String usuarioTexto) {
        a.admin().usuarios().listar().stream().map(UsuarioService.Fila::usuario)
                .filter(x -> x.usuario().equalsIgnoreCase(usuarioTexto)).findFirst()
                .ifPresent(nuevo -> a.avisos().conAccion(nuevo.nombreCompleto() + " ya puede entrar a las cajas. "
                                + "Para la página web necesita su correo y contraseña.", "Crear cuenta web",
                        () -> DialogoCuentasApp.mostrar(a, nuevo)));
    }

    /** Un empleado nuevo sin horario puede entrar a cualquier hora: se ofrece fijarlo ya. */
    private void ofrecerHorario(String usuarioTexto) {
        a.admin().usuarios().listar().stream().map(UsuarioService.Fila::usuario)
                .filter(x -> x.usuario().equalsIgnoreCase(usuarioTexto)).findFirst()
                .ifPresent(nuevo -> a.avisos().conAccion("Sin horario, " + nuevo.nombreCompleto()
                                + " puede entrar a cualquier hora.", "Fijar horario",
                        () -> DialogoHorario.mostrar(a, nuevo, this::cargar)));
    }

    /** Inicial del nombre + primer apellido, sin acentos ni espacios: «María López Ruiz» → «mlopez». */
    static String sugerirUsuario(String nombreCompleto) {
        String limpio = java.text.Normalizer.normalize(nombreCompleto == null ? "" : nombreCompleto,
                        java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z ]", " ").strip();
        if (limpio.isEmpty()) {
            return "";
        }
        String[] partes = limpio.split("\\s+");
        return partes.length == 1 ? partes[0] : partes[0].charAt(0) + partes[1];
    }

    private static final String AYUDA_PASSWORD = "Al menos " + UsuarioService.MINIMO_PASSWORD + " letras o números.";

    private void password(Usuario u) {
        password(u, false);
    }

    /** @param clavePedida ya la escribió hace un momento, al hacerlo administrador */
    private void password(Usuario u, boolean clavePedida) {
        Dialogo d = new Dialogo("Cambiar contraseña", u.nombreCompleto(), "mdi2k-key-outline", Dialogo.Tono.ACENTO);
        PasswordTextField password = new PasswordTextField();
        PasswordTextField confirmar = new PasswordTextField();
        Formulario.Campo campoConfirmar = Formulario.campo("Confirmar", confirmar);
        confirmar.passwordProperty().addListener((o, x, y) -> campoConfirmar.setError(null));
        d.setContenido(Formulario.campo("Nueva contraseña", password).ayuda(AYUDA_PASSWORD + " También quita el bloqueo por intentos fallidos."),
                campoConfirmar);
        Runnable guardar = () -> {
            if (!password.getPassword().equals(confirmar.getPassword())) {
                campoConfirmar.setError("Las contraseñas no coinciden.");
                return;
            }
            char[] clave = password.getPassword().toCharArray();
            Runnable cambiar = () -> a.guardar(d, "Contraseña cambiada: " + u.nombreCompleto(),
                    () -> a.admin().usuarios().cambiarPassword(u, clave, a.usuario()), this::cargar);
            if (u.rol() == Rol.ADMINISTRADOR && !clavePedida) {
                // La de un administrador abre todo: que no la cambie quien encontró la computadora abierta.
                DialogoClave.mostrar(a, "Confirma que eres tú", "Vas a cambiar la contraseña de un administrador.",
                        "Cambiar contraseña", cambiar);
            } else {
                cambiar.run();
            }
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar contraseña", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(password);
        d.vigilarCambios(password, confirmar);
        a.dialogos().mostrar(d);
    }

    /** Se dice antes de pedir la contraseña, no después: si no, se confirma en balde. */
    private boolean faltaSuCorte(Usuario u) {
        if (!a.admin().usuarios().tieneCajaAbierta(u)) {
            return false;
        }
        DialogoConfirmacion.aviso(a.dialogos(), "Primero haz su corte",
                u.nombreCompleto() + " tiene su caja abierta. El corte se hace en la caja donde vende; después ya puedes quitarle el acceso.", false);
        return true;
    }

    private void cambiarActivo(Usuario u) {
        if (u.activo() && faltaSuCorte(u)) {
            return;
        }
        DialogoConfirmacion.mostrar(a.dialogos(), (u.activo() ? "¿Deshabilitar a " : "¿Habilitar a ") + u.nombreCompleto() + "?",
                u.activo() ? "No podrá iniciar sesión hasta que lo vuelvas a habilitar. Sus ventas y su historial se conservan."
                        : "Podrá volver a iniciar sesión.",
                u.activo() ? "Deshabilitar" : "Habilitar", false,
                () -> a.enFondo((u.activo() ? "Usuario deshabilitado: " : "Usuario habilitado: ") + u.nombreCompleto(),
                        () -> a.admin().usuarios().cambiarActivo(u, !u.activo(), a.usuario()), this::cargar));
    }

    private void eliminar(Usuario u) {
        if (faltaSuCorte(u)) {
            return;
        }
        DialogoClave.mostrar(a, "¿Eliminar a " + u.nombreCompleto() + "?",
                "Ya no podrá entrar y no aparecerá en los listados. Sus ventas y acciones se conservan en el historial."
                        + (u.activo() ? " Si solo dejará de trabajar un tiempo, mejor deshabilítalo." : ""),
                "Eliminar usuario",
                () -> a.enFondo("Usuario eliminado: " + u.nombreCompleto(),
                        () -> a.admin().usuarios().eliminar(u, a.usuario()), () -> {
                            maestro.cerrar();
                            cargar();
                        }));
    }
}
