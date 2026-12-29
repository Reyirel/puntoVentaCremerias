package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.sync.Nube;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Chequeo;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Personal;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Ruta;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Vehiculo;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;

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
    private final VBox nodo = new VBox();
    private final VBox pasos = new VBox();
    private final javafx.scene.control.Label cual = new javafx.scene.control.Label();
    private final Cargador carga = new Cargador();
    private boolean listo;

    PrimerosPasosRutas(AdminContexto a, Consumer<RutasPagina.Vista> irVista, Runnable alCambiar) {
        this.a = a;
        this.irVista = irVista;
        this.alCambiar = alCambiar;
        // Un solo renglón: es una ayuda para empezar, no le quita lugar a la lista.
        cual.getStyleClass().add("campo-ayuda");
        nodo.getStyleClass().addAll("panel", "paso-siguiente");
        nodo.getChildren().addAll(cual, pasos);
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
        List<javafx.scene.layout.HBox> todos = List.of(
                Pasos.paso(1, e.vehiculo(), "Agrega el camión", "Número económico, placas y kilometraje.",
                        Pasos.boton("Ir a Vehículos", () -> irVista.accept(RutasPagina.Vista.VEHICULOS))),
                Pasos.paso(2, e.ruta(), "Crea la ruta", "Su nombre y las letras de sus folios (por ejemplo RNORTE).",
                        Pasos.boton("Ir a Rutas", () -> irVista.accept(RutasPagina.Vista.RUTAS))),
                Pasos.paso(3, e.puntos(), "Pon qué revisa el chofer al salir",
                        "Frenos, llantas, luces… Puedes cargar los básicos de un clic y luego ajustarlos.", basicos,
                        Pasos.boton("Ir a Chequeo", () -> irVista.accept(RutasPagina.Vista.CHEQUEO))),
                Pasos.paso(4, e.choferes(), "Da de alta a los choferes con su PIN", "Así entran al teléfono del camión.",
                        Pasos.boton("Ir a Choferes", () -> a.irA().accept("distribuidores"))),
                Pasos.paso(5, e.telefono(), "Prepara el celular del camión",
                        "Ponle un correo y una contraseña, instala la app escaneando el código de App del teléfono "
                                + "y entra con ellos.",
                        Pasos.boton("Correo y contraseña del celular", () -> {
                            if (e.rutas().size() == 1) {
                                Ruta r = e.rutas().get(0);
                                AltasSinCaja.cuentaDelTelefono(a, r.sucursalId(), r.nombre());
                            } else {
                                irVista.accept(RutasPagina.Vista.RUTAS);
                                a.avisos().info("Pulsa el celular en el renglón de la ruta.");
                            }
                        }),
                        Pasos.boton("Ir a App del teléfono", () -> a.irA().accept("descargas"))),
                Pasos.paso(6, e.carga(), "Carga el camión", "En Surtir sucursales › Nuevo surtido elige la ruta y escanea lo que lleva.",
                        Pasos.boton("Surtir el camión", () -> a.irA().accept("surtidos"))));
        // Los que ya están no se enseñan: con el que sigue basta, y las listas quedan a la vista.
        boolean[] hechos = {e.vehiculo(), e.ruta(), e.puntos(), e.choferes(), e.telefono(), e.carga()};
        for (int i = 0; i < hechos.length; i++) {
            if (!hechos[i]) {
                cual.setText("Para que salga tu primer camión · paso " + (i + 1) + " de " + hechos.length);
                pasos.getChildren().setAll(todos.get(i));
                break;
            }
        }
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
