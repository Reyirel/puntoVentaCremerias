package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.PuestaEnMarchaService.Avance;
import com.cremerias.puntoventa.service.admin.UsuarioService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Alta, edición, habilitación y borrado de sucursales. */
public class SucursalesPagina extends Pagina {

    /** Contexto real de una sucursal para decidir antes de deshabilitarla o eliminarla. */
    private record Contexto(long saldoCredito, List<UsuarioService.Fila> empleados, ReglaPrecio.Canal canal,
                            long conExistencia) {
    }

    private record Datos(List<Sucursal> sucursales, List<Avance> avances, java.util.Set<String> rutas) {
    }

    private enum Ver { TODAS, TIENDAS, CAMIONES }

    /** Solo sale si hay camiones: sin ellos no hay nada que separar. */
    private Segmentado<Ver> ver;
    private java.util.Set<String> rutas = java.util.Set.of();

    private final Cargador carga = new Cargador();
    private final Cargador cargaDetalle = new Cargador();
    /** Qué tiene ya cada sucursal para vender; no trae rutas ni deshabilitadas. */
    private final Map<String, Avance> avances = new HashMap<>();
    private BarraHerramientas barra;
    private TablaDatos<Sucursal> tabla;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;

    public SucursalesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Sucursales";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button nueva = Ui.principal("Nueva sucursal", "mdi2p-plus");
        nueva.setOnAction(e -> formulario(null));
        VBox pagina = Ui.pagina("Sucursales", "Las tiendas que surte el almacén y qué le falta a cada una para empezar a vender.",
                nueva);

        barra = new BarraHerramientas();
        barra.buscador("Buscar nombre, código o dirección");
        ver = new Segmentado<Ver>().opcion(Ver.TODAS, "Todas").opcion(Ver.TIENDAS, "Tiendas").opcion(Ver.CAMIONES, "Camiones");
        ver.setValor(Ver.TODAS);
        ver.managedProperty().bind(ver.visibleProperty());
        ver.setVisible(false);
        ver.valorProperty().addListener((o, x, y) -> filtrar());
        barra.agregar(ver);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        tabla.setClave(Sucursal::id);
        tabla.dosLineas("Sucursal", Sucursal::nombre, s -> s.direccion() == null || s.direccion().isBlank()
                ? "Sin dirección" : s.direccion()).flexible(300);
        tabla.texto("Código", Sucursal::codigo).ancho(130).minimo(130).clase("columna-fuerte")
                .ayuda("Aparece en los folios de venta de sus cajas.");
        tabla.texto("Teléfono", s -> s.telefono() == null || s.telefono().isBlank() ? "—" : s.telefono()).ancho(130).minimo(128);
        var columnaMarcha = tabla.etiqueta("Para vender", this::marcha, m -> m.texto, m -> m.tono).ancho(200)
                .ayuda("Lo primero que le falta: su personal, sus productos o su mercancía. Abre la sucursal para hacerlo.");
        var columnaEstado = tabla.etiqueta("Estado", s -> s.activo() ? 0 : 1, v -> v == 0 ? "Activa" : "Deshabilitada",
                v -> v == 0 ? Etiqueta.Tono.EXITO : Etiqueta.Tono.NEUTRO).ancho(130);
        var columnaAcciones = tabla.acciones(
                Accion.<Sucursal>boton("mdi2p-pencil-outline", "Editar", this::formulario),
                Accion.<Sucursal>menu("mdi2p-percent-outline", s -> "Cómo se le cobra…", this::canal)
                        .si(s -> !s.esAlmacen()),
                Accion.<Sucursal>menu("mdi2e-eye-off-outline", s -> s.activo() ? "Deshabilitar…" : "Habilitar…",
                        this::cambiarActivo),
                Accion.<Sucursal>menu("mdi2t-trash-can-outline", s -> "Eliminar…", this::eliminar).peligrosa());
        tabla.marcar("atenuada", s -> !s.activo());
        tabla.setVacio(new EstadoVacio("mdi2s-storefront-outline", "Aún no hay sucursales.",
                "Crea la primera con «Nueva sucursal».").accion("Nueva sucursal", "mdi2p-plus", () -> formulario(null)));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos sucursales con esa búsqueda.", barra::limpiar));
        tabla.setAlActivar(s -> {
            mostrarDetalle(s);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, s) -> {
            if (s != null && maestro.estaAbierto()) {
                mostrarDetalle(s);
            }
        });

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 560);
        maestro.setAlCerrar(() -> tabla.tabla().requestFocus());
        maestro.setAnchoCompleto(tabla.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            columnaMarcha.columna().setVisible(!reducida);
            columnaEstado.columna().setVisible(!reducida);
            columnaAcciones.columna().setVisible(!reducida);
        });
        pagina.getChildren().add(maestro);
        return Ui.ajustable(pagina, maestro, 300);
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    /** El que se pidió desde «Ir a…»: se elige en cuanto cargue la lista. */
    private String porVer;

    @Override
    public void abrir(String seccion) {
        if (seccion.startsWith("ver:")) {
            porVer = seccion.substring("ver:".length());
            ver.setValor(Ver.TODAS);
            barra.limpiar();
            cargar();
            return;
        }
        if ("nueva".equals(seccion)) {
            formulario(null);
        }
    }

    private MarchaSucursal marcha(Sucursal s) {
        return MarchaSucursal.de(avances.get(s.id()));
    }

    private void cargar() {
        tabla.cargando("Cargando sucursales…");
        carga.cargar(() -> new Datos(a.admin().sucursales().listar(), a.admin().puestaEnMarcha().revisar().sucursales(),
                a.admin().sucursales().idsRutas()), datos -> {
            rutas = datos.rutas();
            ver.setVisible(!rutas.isEmpty());
            avances.clear();
            datos.avances().forEach(x -> avances.put(x.sucursal().id(), x));
            tabla.setDatos(datos.sucursales());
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
        }, e -> tabla.error("No se pudieron cargar las sucursales.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        Ver v = ver.isVisible() && ver.getValor() != null ? ver.getValor() : Ver.TODAS;
        tabla.setFiltro(s -> (v == Ver.TODAS || (v == Ver.CAMIONES) == rutas.contains(s.id())) && Texto.contiene(t, s.nombre(), s.codigo(), s.direccion()));
        long activas = tabla.visibles().stream().filter(Sucursal::activo).count();
        barra.exportar(tabla, "Sucursales");
        barra.setResultados(tabla.cuantos("sucursal", "sucursales") + " · " + activas
                + (activas == 1 ? " activa" : " activas"));
    }

    private void mostrarDetalle(Sucursal s) {
        detalle.setTitulo(s.nombre(), "Código " + s.codigo());
        detalle.setEtiquetas(s.activo() ? Etiqueta.de("Activa", Etiqueta.Tono.EXITO) : Etiqueta.de("Deshabilitada", Etiqueta.Tono.NEUTRO));
        VBox datos = PanelDetalle.seccion("Datos",
                PanelDetalle.dato("Dirección", s.direccion()),
                PanelDetalle.dato("Teléfono", s.telefono()));
        VBox operacion = PanelDetalle.seccion("Operación", Ui.texto("Cargando…", "texto-secundario"));
        List<Node> secciones = new ArrayList<>();
        Avance avance = avances.get(s.id());
        if (avance != null && !avance.lista()) {
            secciones.add(PanelDetalle.seccion("Para que empiece a vender", MarchaSucursal.pasos(a, avance, this::cargar)));
        }
        secciones.addAll(List.of(datos, operacion));
        detalle.setContenido(secciones.toArray(Node[]::new));

        Button editar = Ui.principal("Editar", "mdi2p-pencil-outline");
        editar.setOnAction(e -> formulario(s));
        Button activar = Ui.secundario(s.activo() ? "Deshabilitar" : "Habilitar",
                s.activo() ? "mdi2e-eye-off-outline" : "mdi2e-eye-outline");
        activar.setOnAction(e -> cambiarActivo(s));
        Button eliminar = Ui.boton("Eliminar", "mdi2t-trash-can-outline", "flat", "danger");
        eliminar.setOnAction(e -> eliminar(s));
        if (s.esAlmacen()) {
            detalle.setAcciones(editar, activar, eliminar);
        } else {
            Button canal = Ui.secundario("Cómo se le cobra", "mdi2p-percent-outline");
            canal.setOnAction(e -> canal(s));
            detalle.setAcciones(editar, canal, activar, eliminar);
        }

        cargaDetalle.cargar(() -> contexto(s), c -> {
            List<UsuarioService.Fila> activos = c.empleados().stream().filter(f -> f.usuario().activo()).toList();
            long supervisores = activos.stream().filter(f -> f.usuario().rol() == Rol.SUPERVISOR).count();
            operacion.getChildren().setAll(operacion.getChildren().getFirst(),
                    PanelDetalle.dato("Saldo de crédito con el almacén",
                            c.saldoCredito() != 0 ? Dinero.saldo(c.saldoCredito()) : "No debe nada"),
                    PanelDetalle.dato("Cómo se le cobra", s.esAlmacen() ? "—" : c.canal().nombre()),
                    PanelDetalle.dato("Empleados activos", activos.size() + (supervisores > 0
                            ? " (" + supervisores + (supervisores == 1 ? " supervisor)" : " supervisores)") : "")));
        }, e -> operacion.getChildren().set(1, Ui.texto("No se pudo cargar: " + AdminContexto.mensaje(e), "texto-error")));
    }

    private Contexto contexto(Sucursal s) {
        long saldo = a.admin().credito().saldo(s.id());
        List<UsuarioService.Fila> empleados = a.admin().usuarios().listar().stream()
                .filter(f -> s.id().equals(f.usuario().sucursalId())).toList();
        long conExistencia = s.esAlmacen() ? 0 : a.ctx().inventarioSucursal().listar(s.id()).stream()
                .filter(f -> f.existencia().signum() > 0).count();
        return new Contexto(saldo, empleados, s.esAlmacen() ? null : a.admin().sucursales().canal(s.id()),
                conExistencia);
    }

    /** Con qué margen se le cobra lo surtido: como cremería o como ruta de la Sierra. */
    private void canal(Sucursal s) {
        Cargador.ejecutar(() -> a.admin().sucursales().canal(s.id()), actual -> {
            Dialogo d = new Dialogo("Cómo se le cobra", s.nombre() + " · ahora: " + actual.nombre(),
                    "mdi2p-percent-outline", Dialogo.Tono.ACENTO);
            d.setPrefWidth(560);
            Segmentado<ReglaPrecio.Canal> canal = new Segmentado<ReglaPrecio.Canal>()
                    .opcion(ReglaPrecio.Canal.BODEGA_SUCURSAL, ReglaPrecio.Canal.BODEGA_SUCURSAL.nombre())
                    .opcion(ReglaPrecio.Canal.RUTA_SIERRA, ReglaPrecio.Canal.RUTA_SIERRA.nombre());
            canal.setValor(actual);
            Label ayuda = Ui.texto(actual.descripcion() + ".", "campo-ayuda");
            canal.valorProperty().addListener((o, x, c) -> ayuda.setText(c.descripcion() + "."));
            d.setContenido(Formulario.campo("Se le surte como", new VBox(6, canal, ayuda)),
                    Formulario.nota("mdi2i-information-outline", "Los surtidos siguientes se cobran con la "
                            + "ganancia que pusiste en «Ganancias y promociones». Los surtidos ya registrados no cambian.", null));
            Runnable guardar = () -> {
                ReglaPrecio.Canal elegido = canal.getValor();
                if (elegido == actual) {
                    d.cerrar();
                    return;
                }
                a.guardar(d, "Cómo se le cobra a " + s.nombre() + ": " + elegido.nombre(),
                        () -> a.admin().sucursales().cambiarCanal(s, elegido, a.usuario()), this::cargar);
            };
            d.agregarBoton("Cancelar", null, d::cancelar, "flat");
            d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
            d.setAlCancelar(d::cerrar);
            d.setAlConfirmar(guardar);
            d.vigilarCambios(canal);
            a.dialogos().mostrar(d);
        }, e -> a.avisos().error(AdminContexto.mensaje(e)));
    }

    private void formulario(Sucursal s) {
        boolean nueva = s == null;
        Dialogo d = new Dialogo(nueva ? "Nueva sucursal" : "Editar sucursal",
                nueva ? "Con el nombre basta; lo demás lo puedes completar después." : s.nombre(),
                "mdi2s-storefront-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        TextField codigo = new TextField(nueva ? "" : s.codigo());
        codigo.setPromptText("Ej. NORTE");
        TextField nombre = new TextField(nueva ? "" : s.nombre());
        nombre.setPromptText("Ej. Cremería Norte");
        TextField direccion = new TextField(nueva || s.direccion() == null ? "" : s.direccion());
        direccion.setPromptText("Calle, número y colonia");
        TextField telefono = new TextField(nueva || s.telefono() == null ? "" : s.telefono());
        Formulario.Campo campoCodigo = Formulario.campo("Código corto", codigo)
                .ayuda("Letras o números, sin espacios. Sale en sus tickets: NORTE-1987-000001.");
        Formulario.Campo campoNombre = Formulario.campo("Nombre", nombre);
        codigo.textProperty().addListener((o, x, y) -> campoCodigo.setError(null));
        nombre.textProperty().addListener((o, x, y) -> campoNombre.setError(null));
        com.cremerias.puntoventa.ui.componentes.NombreParecido.vigilar(nombre, campoNombre,
                () -> a.admin().sucursales().listar().stream().map(x -> x.nombre()).toList(),
                nueva ? null : s.nombre(), "una sucursal");
        if (nueva) {
            // El código se propone a partir del nombre mientras no lo escriban a mano.
            boolean[] sugerido = {true};
            List<String> ocupados = a.admin().sucursales().codigosUsados();
            codigo.textProperty().addListener((o, x, y) -> {
                if (codigo.isFocused()) {
                    sugerido[0] = y == null || y.isBlank();
                }
            });
            nombre.textProperty().addListener((o, x, y) -> {
                if (sugerido[0]) {
                    codigo.setText(sugerirCodigo(y, ocupados));
                }
            });
        }
        d.setContenido(Formulario.fila(campoNombre, campoCodigo),
                Formulario.opcional("Dirección", direccion), Formulario.opcional("Teléfono", telefono));
        Runnable guardar = () -> {
            boolean valido = true;
            if (codigo.getText() == null || codigo.getText().isBlank()) {
                campoCodigo.setError("Escribe el código de la sucursal.");
                valido = false;
            }
            if (nombre.getText() == null || nombre.getText().isBlank()) {
                campoNombre.setError("Escribe el nombre de la sucursal.");
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            String codigoTexto = codigo.getText().strip();
            a.guardar(d, (nueva ? "Sucursal creada: " : "Sucursal actualizada: ") + nombre.getText().strip(),
                    () -> a.admin().sucursales().guardar(nueva ? null : s.id(), codigoTexto, nombre.getText(),
                            direccion.getText(), telefono.getText(), a.usuario()), () -> {
                        cargar();
                        if (nueva) {
                            a.admin().sucursales().activas().stream().filter(x -> x.codigo().equalsIgnoreCase(codigoTexto))
                                    .findFirst().ifPresent(x -> SiguientePaso.trasSucursal(a, x));
                        }
                    });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton(nueva ? "Crear sucursal" : "Guardar cambios", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(nombre);
        d.vigilarCambios(codigo, nombre, direccion, telefono);
        a.dialogos().mostrar(d);
    }

    /** Palabras que se repiten en los nombres y no distinguen a una sucursal de otra. */
    private static final Set<String> GENERICAS = Set.of("CREMERIA", "CREMERIAS", "SUCURSAL", "TIENDA", "ABARROTES",
            "LA", "EL", "LAS", "LOS", "DE", "DEL", "SAN", "SANTA");

    /** Lo que distingue al nombre: «Cremería La Esperanza» → «ESPERANZA» (o «ESPERANZA2» si ya se usa). */
    static String sugerirCodigo(String nombre, List<String> usados) {
        String[] palabras = Texto.normalizar(nombre).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 ]", " ").strip()
                .split("\\s+");
        String elegida = Arrays.stream(palabras).filter(p -> p.length() > 1 && !GENERICAS.contains(p)).findFirst()
                .orElse(palabras[0]);
        String base = elegida.substring(0, Math.min(10, elegida.length()));
        String codigo = base;
        for (int n = 2; !base.isEmpty() && usados.contains(codigo); n++) {
            codigo = base + n;
        }
        return codigo;
    }

    /** Deshabilitar es reversible y conserva todo; se explica qué deja de pasar. */
    private void cambiarActivo(Sucursal s) {
        DialogoConfirmacion.mostrar(a.dialogos(), s.activo() ? "¿Deshabilitar " + s.nombre() + "?" : "¿Habilitar " + s.nombre() + "?",
                s.activo() ? "Su gente ya no podrá entrar a la caja y no aparecerá para surtir. Sus ventas, cortes, "
                        + "crédito e historial se conservan, y puedes volver a habilitarla cuando quieras."
                        : "Volverá a aparecer para surtir y en los listados de sucursales activas.",
                s.activo() ? "Deshabilitar" : "Habilitar", false,
                () -> a.enFondo((s.activo() ? "Sucursal deshabilitada: " : "Sucursal habilitada: ") + s.nombre(),
                        () -> a.admin().sucursales().cambiarActivo(s, !s.activo(), a.usuario()), this::cargar));
    }

    /** Eliminar la quita del sistema; la confirmación dice qué tiene pendiente. */
    private void eliminar(Sucursal s) {
        Cargador.ejecutar(() -> contexto(s), c -> {
            if (!c.empleados().isEmpty()) {
                // El sistema no la deja eliminar así: se dice qué hacer en vez de fallar después de confirmar.
                DialogoConfirmacion.aviso(a.dialogos(), "Primero mueve a su gente",
                        s.nombre() + " tiene " + Texto.plural(c.empleados().size(), "usuario", "usuarios") + ": "
                                + String.join(", ", c.empleados().stream().map(f -> f.usuario().nombreCompleto())
                                .limit(6).toList()) + (c.empleados().size() > 6 ? "…" : "")
                                + ".\n\nEn «Usuarios», cámbialos de sucursal o elimínalos. Si solo dejará de operar "
                                + "por un tiempo, mejor deshabilítala.", false);
                return;
            }
            if (c.saldoCredito() > 0 || c.conExistencia() > 0) {
                DialogoConfirmacion.aviso(a.dialogos(), "Todavía no se puede eliminar",
                        (c.conExistencia() > 0 ? s.nombre() + " tiene mercancía de "
                                + Texto.plural(c.conExistencia(), "producto", "productos")
                                + ": mándala a otra tienda o regrésala al almacén. " : "")
                                + (c.saldoCredito() > 0 ? s.nombre() + " debe " + Dinero.formatear(c.saldoCredito())
                                + " al almacén: registra su abono. " : "")
                                + "\n\nSi solo dejará de operar por un tiempo, mejor deshabilítala.", false);
                return;
            }
            StringBuilder texto = new StringBuilder("Dejará de aparecer en el sistema. Sus ventas, cortes y movimientos "
                    + "se conservan en el historial.");
            if (s.activo()) {
                texto.append(" Si solo dejará de operar por un tiempo, mejor deshabilítala.");
            }
            DialogoClave.mostrar(a, "¿Eliminar " + s.nombre() + " (" + s.codigo() + ")?",
                    texto.toString(), "Eliminar sucursal",
                    () -> a.enFondo("Sucursal eliminada: " + s.nombre(),
                            () -> a.admin().sucursales().eliminar(s, a.usuario()), () -> {
                                maestro.cerrar();
                                cargar();
                            }));
        }, e -> a.avisos().error(AdminContexto.mensaje(e)));
    }
}
