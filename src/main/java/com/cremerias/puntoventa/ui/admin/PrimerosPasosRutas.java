package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.sync.Nube;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Chequeo;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Personal;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Ruta;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Vehiculo;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.function.Consumer;

/**
 * «Para que salga tu primer camión»: los pasos para empezar a usar las rutas, en orden, con
 * palomita en lo que ya está hecho y un botón que lleva a cada lugar. Se oculta solo cuando todo
 * está listo.
 */
final class PrimerosPasosRutas {

    /** Los puntos que casi todo camión revisa; se cargan de un clic. */
    static final List<String[]> PUNTOS_BASICOS = List.of(
            new String[]{"Frenos", "El pedal responde firme y no se va hasta el fondo", "si"},
            new String[]{"Llantas", "Con aire, sin chipotes y sin lisas", "si"},
            new String[]{"Luces", "Faros, calaveras y direccionales encienden", "si"},
            new String[]{"Cinturón de seguridad", "Abrocha y se recoge solo", "si"},
            new String[]{"Refrigeración de la caja", "Enfría como siempre (el producto es lácteo)", "si"},
            new String[]{"Nivel de aceite", "Entre las dos marcas de la varilla", "no"},
            new String[]{"Anticongelante", "El depósito tiene nivel", "no"},
            new String[]{"Espejos", "Completos y bien puestos", "no"},
            new String[]{"Claxon", "Suena", "no"},
            new String[]{"Limpiaparabrisas", "Limpian sin dejar rayas", "no"});

    private record Estado(boolean vehiculo, boolean ruta, boolean puntos, boolean choferes, boolean telefono,
                          boolean carga, List<Ruta> rutas) {
        boolean todo() {
            return vehiculo && ruta && puntos && choferes && telefono && carga;
        }
    }

    private final AdminContexto a;
    private final Consumer<RutasPagina.Vista> irVista;
    private final Runnable alCambiar;
    private final VBox nodo = new VBox(10);
    private final VBox pasos = new VBox(6);
    private final Cargador carga = new Cargador();
    private boolean listo;

    PrimerosPasosRutas(AdminContexto a, Consumer<RutasPagina.Vista> irVista, Runnable alCambiar) {
        this.a = a;
        this.irVista = irVista;
        this.alCambiar = alCambiar;
        Label titulo = new Label("Para que salga tu primer camión");
        titulo.getStyleClass().add("panel-titulo");
        Label desc = new Label("Hazlo en este orden. Cada paso tiene su botón; la palomita aparece sola cuando ya está.");
        desc.getStyleClass().add("panel-descripcion");
        desc.setWrapText(true);
        nodo.getChildren().addAll(new VBox(2, titulo, desc), pasos);
        nodo.getStyleClass().addAll("panel", "panel-aviso");
        nodo.setId("rutas-primeros-pasos");
        nodo.setVisible(false);
        nodo.setManaged(false);
    }

    VBox nodo() {
        return nodo;
    }

    /** Revisa en la nube qué falta (una vez que todo está listo ya no vuelve a consultar). */
    void revisar(Nube nube) {
        if (listo || nube == null) {
            return;
        }
        carga.cargar(() -> {
            List<Vehiculo> vs = RutasDatos.vehiculos(nube);
            List<Ruta> rs = RutasDatos.rutas(nube);
            Chequeo ch = RutasDatos.puntosChequeo(nube);
            List<Personal> ps = RutasDatos.personal(nube);
            boolean carga = a.ctx().database().con(c -> {
                try (var st = c.prepareStatement("SELECT 1 FROM surtidos s JOIN sucursales x ON x.id = s.sucursal_id "
                        + "WHERE x.tipo = 'RUTA' LIMIT 1"); var r = st.executeQuery()) {
                    return r.next();
                }
            });
            return new Estado(vs.stream().anyMatch(Vehiculo::activo), rs.stream().anyMatch(Ruta::activo),
                    ch.puntos().stream().anyMatch(RutasDatos.Punto::activo),
                    ps.stream().anyMatch(p -> p.activo() && "CHOFER".equals(p.rol())),
                    rs.stream().flatMap(r -> r.telefonos().stream()).anyMatch(RutasDatos.Telefono::activo), carga,
                    rs.stream().filter(Ruta::activo).toList());
        }, this::mostrar, e -> {
            nodo.setVisible(false);
            nodo.setManaged(false);
        });
    }

    private void mostrar(Estado e) {
        listo = e.todo();
        nodo.setVisible(!listo);
        nodo.setManaged(!listo);
        if (listo) {
            return;
        }
        Button basicos = Ui.secundario("Usar los 10 puntos básicos", "mdi2c-clipboard-check-outline");
        basicos.setOnAction(x -> cargarBasicos());
        pasos.getChildren().setAll(
                paso(1, e.vehiculo(), "Agrega el camión", "Número económico, placas y kilometraje.",
                        boton("Ir a Vehículos", () -> irVista.accept(RutasPagina.Vista.VEHICULOS))),
                paso(2, e.ruta(), "Crea la ruta", "Su nombre y las letras de sus folios (por ejemplo RNORTE).",
                        boton("Ir a Rutas", () -> irVista.accept(RutasPagina.Vista.RUTAS))),
                paso(3, e.puntos(), "Pon qué revisa el chofer al salir",
                        "Frenos, llantas, luces… Puedes cargar los básicos de un clic y luego ajustarlos.", basicos,
                        boton("Ir a Chequeo", () -> irVista.accept(RutasPagina.Vista.CHEQUEO))),
                paso(4, e.choferes(), "Da de alta a los choferes con su PIN", "Así entran al teléfono del camión.",
                        boton("Ir a Distribuidores", () -> a.irA().accept("distribuidores"))),
                paso(5, e.telefono(), "Prepara el celular del camión",
                        "Ponle un correo y una contraseña, instala la app escaneando el código de Descarga choferes "
                                + "y entra con ellos.",
                        boton("Correo y contraseña del celular", () -> {
                            if (e.rutas().size() == 1) {
                                Ruta r = e.rutas().get(0);
                                AltasSinCaja.cuentaDelTelefono(a, r.sucursalId(), r.nombre());
                            } else {
                                irVista.accept(RutasPagina.Vista.RUTAS);
                                a.avisos().info("Pulsa el celular en el renglón de la ruta.");
                            }
                        }),
                        boton("Ir a Descarga choferes", () -> a.irA().accept("descargas"))),
                paso(6, e.carga(), "Carga el camión", "En Surtidos › Nuevo surtido elige la ruta y escanea lo que lleva.",
                        boton("Ir a Surtidos", () -> a.irA().accept("surtidos"))));
    }

    private static Button boton(String texto, Runnable accion) {
        Button b = Ui.secundario(texto, "mdi2a-arrow-right");
        b.setOnAction(x -> accion.run());
        return b;
    }

    private static HBox paso(int n, boolean hecho, String titulo, String ayuda, Button... botones) {
        Label numero = new Label(hecho ? "" : String.valueOf(n));
        numero.getStyleClass().add("paso-numero");
        if (hecho) {
            numero.setGraphic(new FontIcon("mdi2c-check"));
            numero.getStyleClass().add("paso-hecho");
        }
        Label t = new Label(titulo);
        t.getStyleClass().add("campo-etiqueta");
        Label d = new Label(hecho ? "Listo." : ayuda);
        d.getStyleClass().add("campo-ayuda");
        d.setWrapText(true);
        d.setMinHeight(Region.USE_PREF_SIZE);
        VBox textos = new VBox(2, t, d);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox fila = new HBox(12, numero, textos);
        fila.setAlignment(Pos.CENTER_LEFT);
        if (!hecho) {
            for (Button b : botones) {
                b.setMinWidth(Region.USE_PREF_SIZE);
                fila.getChildren().add(b);
            }
        } else {
            fila.setOpacity(0.65);
        }
        fila.setAccessibleText("Paso " + n + (hecho ? ", listo: " : ", pendiente: ") + titulo);
        return fila;
    }

    private void cargarBasicos() {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Cargar los 10 puntos básicos?",
                "Frenos, llantas, luces, cinturón, refrigeración, aceite, anticongelante, espejos, claxon y "
                        + "limpiaparabrisas. Los 5 primeros son críticos. Después puedes cambiarlos o quitarlos en Chequeo.",
                "Cargar puntos", false, () -> ConexionNube.guardar(a, null, s -> {
                    for (String[] p : PUNTOS_BASICOS) {
                        RutasDatos.guardarPunto(s, null, p[0], p[1], "si".equals(p[2]), null, true);
                    }
                    return true;
                }, x -> {
                    a.avisos().exito("Listo: el chofer ya revisará estos 10 puntos al salir.");
                    alCambiar.run();
                }));
    }
}
