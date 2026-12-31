package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.PreferenciasService;
import com.cremerias.puntoventa.service.admin.PuestaEnMarchaService;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * «Primeros pasos»: lo que hay que hacer para empezar a vender, en orden, con palomita en lo que ya está y
 * un botón que lleva a hacer lo que sigue. Sale al inicio de Avisos hasta que todas las sucursales están
 * listas, y vuelve solo si se abre una nueva. Se puede encoger a un renglón.
 */
final class PrimerosPasos {

    private final AdminContexto a;
    private final Runnable alCambiar;
    private final PreferenciasService preferencias;
    private final VBox nodo = new VBox();
    private final Cargador carga = new Cargador();

    /** @param alCambiar se llama al terminar un paso que se hace aquí mismo, para volver a revisar todo */
    PrimerosPasos(AdminContexto a, Runnable alCambiar) {
        this.a = a;
        this.alCambiar = alCambiar;
        this.preferencias = a.ctx().preferencias();
        nodo.setId("primeros-pasos");
        nodo.managedProperty().bind(nodo.visibleProperty());
        nodo.setVisible(false);
    }

    VBox nodo() {
        return nodo;
    }

    void revisar() {
        carga.cargar(() -> a.admin().puestaEnMarcha().revisar(), this::pintar, e -> nodo.setVisible(false));
    }

    private void pintar(PuestaEnMarchaService.Estado e) {
        if (e.completo()) {
            nodo.setVisible(false);
            nodo.getChildren().clear();
            return;
        }
        List<Paso> pasos = pasos(e);
        long hechos = pasos.stream().filter(Paso::hecho).count();
        boolean ocultos = preferencias.primerosPasosOcultos();
        Button plegar = Ui.boton(ocultos ? "Ver los pasos" : "Ocultar", ocultos ? "mdi2c-chevron-down" : "mdi2c-chevron-up",
                "flat", "small");
        plegar.setOnAction(x -> {
            preferencias.guardarPrimerosPasosOcultos(!ocultos);
            pintar(e);
        });
        String titulo = "Primeros pasos · " + hechos + " de " + pasos.size();
        if (ocultos) {
            Paso sigue = pasos.stream().filter(p -> !p.hecho()).findFirst().orElseThrow();
            nodo.getChildren().setAll(Ui.panel(titulo, "Sigue: " + minuscula(sigue.titulo()) + ".", plegar));
        } else {
            VBox lista = new VBox(14);
            boolean primero = true;
            for (int i = 0; i < pasos.size(); i++) {
                Paso p = pasos.get(i);
                Button boton = Pasos.boton(p.boton(), p.accion());
                if (!p.hecho() && primero) {
                    boton.getStyleClass().add("accent"); // el que toca hacer ahora
                    primero = false;
                }
                boolean sigue = boton.getStyleClass().contains("accent");
                HBox fila = p.otro() == null ? Pasos.paso(i + 1, p.hecho(), p.titulo(), p.ayuda(), boton)
                        : Pasos.paso(i + 1, p.hecho(), p.titulo(), p.ayuda(), p.otro(), boton);
                if (!p.hecho() && !sigue) {
                    fila.getChildren().getFirst().getStyleClass().add("paso-espera"); // solo resalta el que sigue
                }
                lista.getChildren().add(fila);
            }
            nodo.getChildren().setAll(Ui.panel(titulo,
                    "Lo que hace falta para empezar a vender, en este orden. La palomita sale sola cuando ya está.",
                    plegar, lista));
        }
        nodo.setVisible(true);
    }

    private record Paso(boolean hecho, String titulo, String ayuda, String boton, Runnable accion,
                        Button otro) {
        private Paso(boolean hecho, String titulo, String ayuda, String boton, Runnable accion) {
            this(hecho, titulo, ayuda, boton, accion, null);
        }
    }

    private List<Paso> pasos(PuestaEnMarchaService.Estado e) {
        boolean hay = !e.sucursales().isEmpty();
        List<Paso> p = new ArrayList<>();
        p.add(new Paso(hay, "Crea tus sucursales", "Su nombre y un código corto que las distinga.",
                "Nueva sucursal", () -> a.irA().accept("sucursales#nueva")));
        p.add(new Paso(hay && e.sinPersonal().isEmpty(), "Da de alta a quien supervisa cada una",
                falta(e.sinPersonal(), "Hace falta al menos uno por tienda: recibe la mercancía y autoriza en la caja. Los cajeros van igual."),
                "Nuevo usuario", () -> a.irA().accept(e.sinPersonal().isEmpty() ? "usuarios#nuevo"
                : "usuarios#nuevo:" + e.sinPersonal().getFirst().id())));
        p.add(new Paso(e.productos(), "Da de alta tus productos",
                "Uno por uno, o muchos juntos con «Subir desde Excel». Una sola vez para todas las sucursales.",
                "Ir a Productos", () -> a.irA().accept("productos")));
        // Qué vende cada sucursal no es un paso aparte: lo que se le surte queda como suyo. Sus mínimos y
        // máximos (para que pida sola) se ponen después, en «Productos por sucursal».
        p.add(new Paso(e.precios(), "Pon cuánto le ganas",
                "Un porcentaje, una sola vez: con él se calcula solo el precio de venta de cada producto.",
                "Poner ganancia", () -> DialogoMargen.mostrar(a, alCambiar)));
        p.add(new Paso(e.compra(), "Mete tu mercancía",
                "Lo que ya tienes en el almacén o en tus tiendas, o lo que vas comprando, con lo que te costó.",
                "Nueva compra", () -> DialogoCompra.abrir(a, alCambiar),
                Pasos.boton("Lo que ya tenía", () -> DialogoInventarioInicial.mostrar(a, alCambiar))));
        p.add(new Paso(hay && e.sinSurtir().isEmpty(), "Surte a cada sucursal",
                falta(e.sinSurtir(), "Mándale mercancía del almacén."),
                "Surtir", () -> surtir(primera(e.sinSurtir()))));
        p.add(new Paso(hay && e.sinSurtir().isEmpty() && e.sinRecibir().isEmpty(), "Que la tienda lo reciba",
                falta(e.sinRecibir(), "En la computadora de la tienda, quien supervisa entra con su usuario, abre «Recepción» y "
                        + "confirma lo que llegó. Desde ahí ya se puede vender."),
                "Ver surtidos", () -> a.irA().accept("surtidos")));
        return p;
    }

    private void surtir(Sucursal s) {
        if (s == null) {
            DialogoSurtido.nuevo(a, alCambiar);
        } else {
            DialogoSurtido.paraSucursal(a, s, alCambiar);
        }
    }

    private static Sucursal primera(List<Sucursal> lista) {
        return lista.isEmpty() ? null : lista.getFirst();
    }

    private static String falta(List<Sucursal> sucursales, String ayuda) {
        if (sucursales.isEmpty()) {
            return ayuda;
        }
        String nombres = sucursales.stream().limit(4).map(Sucursal::nombre).collect(Collectors.joining(", "));
        return ayuda + " Falta en: " + nombres
                + (sucursales.size() > 4 ? " y " + (sucursales.size() - 4) + " más." : ".");
    }

    private static String minuscula(String texto) {
        return Character.toLowerCase(texto.charAt(0)) + texto.substring(1);
    }
}
