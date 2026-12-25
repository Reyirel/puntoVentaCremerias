package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Personal;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Personal de ruta, igual que en el panel web: choferes, encargados (autorizan cancelaciones) y
 * almacenistas (firman la carga y el cierre), cada uno con su PIN de 4 números para el teléfono.
 */
public class DistribuidoresPagina extends Pagina {

    private static final String[] ROLES = {"CHOFER", "ENCARGADO", "ALMACEN"};
    private static final String TODOS = "Todos";

    private final Cargador carga = new Cargador();
    private BarraHerramientas barra;
    private TablaDatos<Personal> tabla;
    private ComboBox<String> rol;
    private ResumenMetricas.Metrica choferes;
    private ResumenMetricas.Metrica encargados;
    private ResumenMetricas.Metrica almacen;
    private ResumenMetricas.Metrica deBaja;

    public DistribuidoresPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Distribuidores";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button agregar = Ui.principal("Agregar chofer o encargado", "mdi2a-account-plus-outline");
        agregar.setOnAction(e -> editar(null));
        VBox pagina = Ui.pagina("Distribuidores",
                "Quién puede entrar al teléfono del camión: se elige su nombre y escribe su PIN de 4 números.", agregar);
        ResumenMetricas resumen = new ResumenMetricas();
        choferes = resumen.agregar("Choferes").principal();
        encargados = resumen.agregar("Encargados");
        almacen = resumen.agregar("Almacén");
        deBaja = resumen.agregar("Dados de baja");

        barra = new BarraHerramientas();
        barra.buscador("Buscar persona o usuario");
        List<String> opciones = new ArrayList<>(List.of(TODOS));
        opciones.addAll(List.of(ROLES));
        rol = barra.filtro("Es", new ComboBox<>(FXCollections.observableArrayList(opciones)), TODOS,
                r -> TODOS.equals(r) ? "Todos" : RutasDatos.rolRuta(r));
        rol.setValue(TODOS);
        choferes.alPulsar("Ver solo choferes", () -> rol.setValue("CHOFER"));
        encargados.alPulsar("Ver solo encargados", () -> rol.setValue("ENCARGADO"));
        almacen.alPulsar("Ver solo almacenistas", () -> rol.setValue("ALMACEN"));
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        tabla.setClave(Personal::usuarioId);
        tabla.dosLineas("Persona", p -> p.nombre() == null ? "—" : p.nombre(),
                p -> p.usuario() == null ? null : "Usuario: " + p.usuario()).flexible(200);
        tabla.etiqueta("Es", Personal::rolTexto, v -> v, v -> Etiqueta.Tono.INFO).ancho(130)
                .ayuda("Chofer: vende. Encargado: autoriza cancelaciones en el teléfono. Almacén: firma la carga y el cierre.");
        tabla.texto("Ruta", p -> nombreRuta(p.sucursalId())).flexible(150);
        tabla.etiqueta("En el teléfono", p -> p.activo() ? "Puede entrar" : "Dado de baja", v -> v,
                v -> "Puede entrar".equals(v) ? Etiqueta.Tono.EXITO : Etiqueta.Tono.NEUTRO).ancho(150);
        tabla.acciones(
                Accion.boton("mdi2p-pencil-outline", "Cambiar rol, ruta o PIN", (Personal p) -> editar(p)),
                Accion.menu("mdi2a-account-remove-outline", p -> "Dar de baja del teléfono", (Personal p) -> quitar(p))
                        .si(Personal::activo).peligrosa());
        tabla.setAlActivar(this::editar);
        tabla.marcar("atenuada", p -> !p.activo());
        tabla.setVacio(new EstadoVacio("mdi2a-account-hard-hat-outline", "Aún no hay personal de ruta.",
                "Agrega a los choferes, encargados y almacenistas con su PIN para que entren al teléfono del camión."));
        tabla.setSinResultados(EstadoVacio.sinResultados("Nadie coincide con los filtros.", barra::limpiar));

        VBox panel = Ui.panelTabla(barra, tabla);
        VBox.setVgrow(panel, Priority.ALWAYS);
        pagina.getChildren().addAll(resumen, panel);
        Node raiz = Ui.ajustable(pagina, panel, 300);
        RutasPagina.refrescarSolo(raiz, this::cargar);
        return raiz;
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        if (tabla.total() == 0) {     tabla.cargando("Consultando el personal de ruta…"); }
        carga.cargar(() -> RutasDatos.personal(a.ctx().sincronizador().nube()), lista -> {
            tabla.setDatos(lista);
            choferes.setValor(String.valueOf(contar(lista, "CHOFER")));
            encargados.setValor(String.valueOf(contar(lista, "ENCARGADO")));
            almacen.setValor(String.valueOf(contar(lista, "ALMACEN")));
            deBaja.setValor(String.valueOf(lista.stream().filter(p -> !p.activo()).count()));
            filtrar();
        }, e -> tabla.error("No se pudo consultar el personal de ruta.", ConexionNube.explicar(e), this::cargar));
    }

    private static long contar(List<Personal> lista, String rol) {
        return lista.stream().filter(p -> p.activo() && rol.equals(p.rol())).count();
    }

    private void filtrar() {
        String t = barra.busqueda();
        String r = rol.getValue() == null ? TODOS : rol.getValue();
        tabla.setFiltro(p -> (t.isEmpty() || Texto.contiene(p.nombre(), t) || Texto.contiene(p.usuario(), t))
                && (TODOS.equals(r) || r.equals(p.rol())));
        barra.exportar(tabla, "Distribuidores");
        barra.setResultados(Texto.plural(tabla.mostrados(), "persona", "personas"));
    }

    private String nombreRuta(String sucursalId) {
        if (sucursalId == null) {
            return "Cualquier ruta";
        }
        return a.admin().sucursales().rutas().stream().filter(s -> s.id().equals(sucursalId))
                .map(Sucursal::nombre).findFirst().orElse("Ruta");
    }

    /** Alta (sin {@code p}) o cambio de una persona del personal de ruta. */
    private void editar(Personal p) {
        boolean nuevo = p == null;
        Dialogo d = new Dialogo(nuevo ? "Agregar chofer o encargado" : p.nombre(),
                "Para entrar al teléfono del camión", "mdi2a-account-hard-hat-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        ComboBox<Usuario> persona = new ComboBox<>();
        persona.setConverter(Combos.de(u -> u == null ? "Alguien nuevo" : u.nombreCompleto() + " (" + u.usuario() + ")"));
        persona.setMaxWidth(Double.MAX_VALUE);
        List<String> yaEstan = tabla.datos().stream().filter(Personal::activo).map(Personal::usuarioId).toList();
        List<Usuario> opcionesPersona = new ArrayList<>();
        opcionesPersona.add(null);
        a.admin().usuarios().listar().stream().map(f -> f.usuario())
                .filter(u -> u.activo() && !yaEstan.contains(u.id()) && !a.admin().sucursales().esRuta(u.sucursalId()))
                .forEach(opcionesPersona::add);
        persona.getItems().setAll(opcionesPersona);
        persona.setValue(null);
        persona.setPromptText("Alguien nuevo");
        TextField nombreNuevo = new TextField();
        nombreNuevo.setPromptText("Ej. Juan Pérez");
        Formulario.Campo campoNombreNuevo = Formulario.campo("Nombre completo", nombreNuevo);
        nombreNuevo.textProperty().addListener((o, x, y) -> campoNombreNuevo.setError(null));
        ComboBox<String> rolNuevo = new ComboBox<>(FXCollections.observableArrayList(ROLES));
        rolNuevo.setConverter(Combos.de(RutasDatos::rolRuta));
        rolNuevo.setValue(nuevo ? "CHOFER" : p.rol());
        rolNuevo.setMaxWidth(Double.MAX_VALUE);
        List<Sucursal> rutas = new ArrayList<>();
        rutas.add(null);
        rutas.addAll(a.admin().sucursales().rutas());
        ComboBox<Sucursal> ruta = new ComboBox<>(FXCollections.observableArrayList(rutas));
        ruta.setConverter(Combos.de(s -> s == null ? "Cualquier ruta" : s.nombre()));
        ruta.setValue(nuevo ? null : rutas.stream().filter(s -> s != null && s.id().equals(p.sucursalId()))
                .findFirst().orElse(null));
        ruta.setMaxWidth(Double.MAX_VALUE);
        ruta.setPromptText("Cualquier ruta");
        // Su ruta todavía no baja a esta caja: si no se toca el campo, se queda la que tenía.
        boolean rutaNoLlega = !nuevo && p.sucursalId() != null && ruta.getValue() == null;
        boolean[] rutaTocada = {false};
        ruta.valueProperty().addListener((o, x, y) -> rutaTocada[0] = true);
        if (rutaNoLlega) {
            ruta.setPromptText("La de siempre (aún no llega a esta caja)");
            ruta.setValue(null);
            rutaTocada[0] = false;
        }
        TextField pin = new TextField();
        pin.setPromptText("4 números");
        pin.textProperty().addListener((o, x, y) -> {
            if (y != null && !y.matches("\\d{0,4}")) {
                pin.setText(x);
            }
        });
        boolean conservaPin = !nuevo && p.activo();
        Formulario.Campo campoPersona = Formulario.campo("¿Quién?", persona)
                .ayuda("«Alguien nuevo» si todavía no está en el sistema, o elige a alguien que ya trabaja aquí.");
        persona.valueProperty().addListener((o, x, y) -> {
            campoNombreNuevo.setVisible(y == null);
            campoNombreNuevo.setManaged(y == null);
        });
        Formulario.Campo campoPin = Formulario.campo("PIN", pin).ayuda(conservaPin
                ? "Déjalo vacío para conservar el que tiene. Se puede repetir entre personas."
                : nuevo ? "Obligatorio. Se puede repetir entre personas."
                : "Está dado de baja: para que vuelva a entrar al teléfono, ponle un PIN de 4 números.");
        List<Node> partes = new ArrayList<>();
        if (nuevo) {
            partes.add(campoPersona);
            partes.add(campoNombreNuevo);
        }
        partes.add(Formulario.fila(Formulario.campo("Es", rolNuevo)
                        .ayuda("Encargado: autoriza cancelaciones. Almacén: firma la carga."),
                Formulario.campo("Ruta", ruta).ayuda(rutaNoLlega
                        ? "Su ruta todavía no llega a esta caja: si no la cambias, se queda igual."
                        : "«Cualquier ruta» si cubre varias.")));
        partes.add(campoPin);
        d.setContenido(partes.toArray(Node[]::new));
        Runnable guardar = () -> {
            Usuario u = nuevo ? persona.getValue() : null;
            String nombreEscrito = nombreNuevo.getText() == null ? "" : nombreNuevo.getText().strip();
            if (nuevo && u == null && nombreEscrito.isEmpty()) {
                campoNombreNuevo.setError("Escribe su nombre completo.");
                return;
            }
            if (!pin.getText().matches("\\d{4}") && !(conservaPin && pin.getText().isEmpty())) {
                campoPin.setError(!nuevo && !p.activo() && pin.getText().isEmpty()
                        ? "Para volver a darlo de alta, escribe un PIN de 4 números."
                        : "El PIN son 4 números.");
                return;
            }
            Sucursal r = ruta.getValue();
            String rutaId = r != null ? r.id() : rutaNoLlega && !rutaTocada[0] ? p.sucursalId() : null;
            if (nuevo && u == null) {
                // Alguien nuevo: se crea y queda en el teléfono en un solo paso.
                String rolElegido = rolNuevo.getValue();
                String pinElegido = pin.getText();
                d.enviar(() -> AltasSinCaja.crearPersona(a, nombreEscrito), idNuevo -> {
                    d.cerrar();
                    AltasSinCaja.ponerEnRuta(a, idNuevo, nombreEscrito, rolElegido, rutaId, pinElegido, this::cargar);
                });
                return;
            }
            String id = nuevo ? u.id() : p.usuarioId();
            String nombre = nuevo ? u.nombreCompleto() : p.nombre();
            ConexionNube.guardar(a, d, s -> {
                RutasDatos.guardarPersonal(s, id, rolNuevo.getValue(), rutaId, pin.getText());
                return true;
            }, x -> {
                d.cerrar();
                a.avisos().exito(nombre + " ya aparece en el teléfono del camión como "
                        + RutasDatos.rolRuta(rolNuevo.getValue()).toLowerCase() + ".");
                cargar();
            });
        };
        persona.valueProperty().addListener((o, x, y) -> campoPersona.setError(null));
        pin.textProperty().addListener((o, x, y) -> campoPin.setError(null));
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton(nuevo ? "Agregar" : "Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(nuevo ? persona : pin);
        a.dialogos().mostrar(d);
    }

    private void quitar(Personal p) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Dar de baja a " + p.nombre() + "?",
                "Ya no podrá entrar al teléfono del camión. No se borra nada: lo puedes volver a agregar.",
                "Dar de baja", true, () -> ConexionNube.guardar(a, null, s -> {
                    RutasDatos.quitarPersonal(s, p.usuarioId());
                    return true;
                }, x -> {
                    a.avisos().exito(p.nombre() + " ya no entra al teléfono del camión.");
                    cargar();
                }));
    }

}
