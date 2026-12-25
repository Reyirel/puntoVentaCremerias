package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.Modo;
import com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.Paso;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.boton;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.campo;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.id;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.indicacion;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.padre;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.tabla;

/**
 * Convierte la guía de cada pantalla ({@link GuiasPantallas}) en un recorrido sobre la pantalla real:
 * cada punto señala su botón o su parte, y en los trabajos principales (alta de usuario, de producto,
 * surtido, compra, cobrar) la persona lo hace ella misma, paso por paso, dentro de la ventana real.
 */
public final class RecorridosGuiados {

    private RecorridosGuiados() {
    }

    /** A dónde apunta un punto de la guía, si lo hace la persona y qué pasos siguen dentro de su ventana. */
    private record Destino(Function<Parent, Node> objetivo, Modo modo, String texto, List<Paso> antes,
                           List<Paso> despues) {
        static Destino ver(Function<Parent, Node> objetivo) {
            return new Destino(objetivo, Modo.VER, null, List.of(), List.of());
        }

        static Destino hacer(Function<Parent, Node> objetivo, String texto, Paso... despues) {
            return new Destino(objetivo, Modo.HACER, texto, List.of(), List.of(despues));
        }

        Destino conAntes(Paso... pasos) {
            return new Destino(objetivo, modo, texto, List.of(pasos), despues);
        }
    }

    private static Paso mira(Function<Parent, Node> objetivo, String icono, String titulo, String texto) {
        return new Paso(objetivo, icono, titulo, texto, Modo.VER, null);
    }

    private static Paso haz(Function<Parent, Node> objetivo, String icono, String titulo, String texto) {
        return new Paso(objetivo, icono, titulo, texto, Modo.HACER, null);
    }

    /** Último paso dentro de una ventana de alta: practicar sin guardar nada. */
    private static Paso cerrarPractica(String botonGuardar) {
        return haz(boton("Cancelar"), "mdi2c-close-circle-outline", "Para practicar: «Cancelar»",
                "Ya viste cómo se llena. Pulsa «Cancelar» para cerrar sin guardar. Cuando sea de verdad, "
                        + "llena todo y pulsa «" + botonGuardar + "».");
    }

    private static final Destino OMITIR = new Destino(null, Modo.VER, null, List.of(), List.of());

    private static final Map<String, Map<String, Destino>> DESTINOS = Map.ofEntries(
            Map.entry("caja", caja()),
            Map.entry("sup.caja", caja()),
            Map.entry("productos", Map.of(
                    "Dar de alta un producto", Destino.hacer(boton("Nuevo producto"),
                            "Pulsa «Nuevo producto» para abrir la ventana del alta. Te enseño cada campo.",
                            mira(campo("Nombre"), "mdi2f-form-textbox", "El nombre",
                                    "Escribe el nombre como lo conoce la gente, por ejemplo «Leche entera 1 L»."),
                            mira(campo("Categoría"), "mdi2s-shape-outline", "La categoría",
                                    "Elige una o escribe una nueva. Le pone su ícono y su color al producto."),
                            mira(campo("Se vende"), "mdi2s-scale-balance", "¿Pieza o kilo?",
                                    "«Por pieza» para lo que se cuenta; «A granel» para lo que se pesa (queso, crema)."),
                            mira(RecorridoGuiado.texto("Presentaciones"), "mdi2b-barcode", "Presentaciones y códigos",
                                    "Cada forma de venderlo: la pieza, la caja de 12… Ponle a cada una su código de "
                                            + "barras para que el escáner la encuentre."),
                            cerrarPractica("Crear producto")),
                    "Presentaciones y código de barras", OMITIR,
                    "Buscar y editar", Destino.ver(indicacion("Buscar")))),
            Map.entry("rutas", Map.of(
                    "Para que salga tu primer camión", Destino.ver(id("rutas-primeros-pasos")))),
            Map.entry("usuarios", Map.of(
                    "Dar de alta a alguien", Destino.hacer(boton("Nuevo usuario"),
                            "Pulsa «Nuevo usuario» para abrir la ventana del alta. Te enseño qué va en cada campo.",
                            mira(campo("¿Qué va a hacer?"), "mdi2t-truck-outline", "¿En una caja o en un camión?",
                                    "«En una caja» para quien cobra o atiende. «En un camión» para un chofer: solo pides su "
                                            + "nombre, su ruta y su PIN."),
                            mira(campo("Nombre completo"), "mdi2a-account-outline", "Su nombre",
                                    "El nombre completo de la persona. Así aparece en los tickets y en los cortes."),
                            mira(campo("Usuario para iniciar"), "mdi2l-login", "Su usuario",
                                    "Con lo que va a entrar, sin espacios. Por ejemplo «mlopez»."),
                            mira(campo("Contraseña"), "mdi2k-key-outline", "Su contraseña",
                                    "Al menos 6 caracteres. Dísela a la persona; luego la puede cambiar."),
                            mira(campo("Sucursal"), "mdi2s-storefront-outline", "Su sucursal",
                                    "La tienda donde trabaja."),
                            cerrarPractica("Crear usuario")),
                    "«Horario»", Destino.ver(boton("Horario")).conAntes(
                            haz(tabla(), "mdi2g-gesture-tap", "Elige a una persona",
                                    "Toca a cualquier persona de la lista: a la derecha salen sus opciones.")),
                    "«Contraseña»", Destino.ver(boton("Contraseña")),
                    "El globo: «Cuenta web»", Destino.ver(boton("Cuenta web")))),
            Map.entry("surtidos", Map.of(
                    "Armar el surtido", Destino.hacer(boton("Nuevo surtido"),
                            "Pulsa «Nuevo surtido» para abrir la ventana. Te enseño cómo se arma.",
                            mira(indicacion("Elige la sucursal"), "mdi2s-storefront-outline", "¿A dónde va?",
                                    "Elige la sucursal o la ruta que recibe la mercancía."),
                            mira(indicacion("Escanea el código"), "mdi2b-barcode-scan", "Escanea lo que subes",
                                    "Cada lectura suma uno; una caja de 12 suma 12 y «3*código» suma tres."),
                            mira(boton("Lo que está en su mínimo"), "mdi2a-arrow-collapse-up", "El atajo",
                                    "Llena el surtido con lo que le falta a esa sucursal. Puedes cambiar las cantidades."),
                            mira(boton("Verificar la carga"), "mdi2c-clipboard-check-outline", "Revisa la carga",
                                    "Escanea lo que de verdad sube al camión y te dice qué está completo y qué falta."),
                            mira(boton("Surtir"), "mdi2t-truck-delivery-outline", "Surtir",
                                    "Al terminar, «Surtir» saca la mercancía del almacén, imprime el ticket y el QR del chofer."),
                            cerrarPractica("Surtir")),
                    "Atajo: lo que está en su mínimo", OMITIR,
                    "Revisa la carga", OMITIR,
                    "Surtir y el QR para el chofer", Destino.ver(tabla()),
                    "La sucursal lo recibe", Destino.ver(boton("Diferencias")))),
            Map.entry("compras", Map.of(
                    "Registrar una compra", Destino.hacer(boton("Nueva compra"),
                            "Pulsa «Nueva compra» para abrir la ventana. Te enseño cómo se registra.",
                            mira(indicacion("Elige el proveedor"), "mdi2t-truck-outline", "El proveedor",
                                    "Quién te trajo la mercancía. Si es nuevo, lo agregas ahí mismo."),
                            mira(indicacion("Ej. Factura"), "mdi2f-file-document-outline", "Su nota o factura",
                                    "El número del papel que te dejó, para encontrarla después."),
                            mira(indicacion("Escribe o escanea un producto"), "mdi2b-barcode-scan", "Lo que llegó",
                                    "Escanea o busca cada producto y escribe cuántos llegaron y a qué costo."),
                            mira(boton("Registrar compra"), "mdi2c-check-circle-outline", "Registrar",
                                    "Al registrar, la mercancía entra al almacén y su costo sirve para el precio."),
                            cerrarPractica("Registrar compra")),
                    "Agregar lo que llegó", OMITIR)));

    private static Map<String, Destino> caja() {
        return Map.of(
                "Tu turno se abre solo", Destino.ver(padre(id("infoTurno"))),
                "Agrega los productos", Destino.hacer(id("campoBusqueda"),
                        "Escanea un producto, o escribe su nombre (por ejemplo «leche») y pulsa Enter. Así se agrega "
                                + "a la venta. Con el buscador vacío salen los más vendidos."),
                "¿Cuántos? Cambia la cantidad", Destino.ver(id("tablaCarrito")),
                "El precio de caja se pone solo", Destino.ver(id("tarjetaUltimo")),
                "Cobra con F12", Destino.ver(id("botonCobrar")),
                "Si el cliente se espera: F3 y F4", Destino.ver(id("gridAcciones")),
                "Las demás teclas", Destino.ver(id("barraAtajos")),
                "Al terminar: tu corte (F9)", Destino.ver(id("gridAcciones")));
    }

    private static final Pattern ENTRE_COMILLAS = Pattern.compile("«([^»]+)»");

    /** Los pasos del recorrido de una pantalla, o lista vacía si no tiene guía. */
    public static List<Paso> de(String clave) {
        GuiasPantallas.Guia guia = GuiasPantallas.de(clave);
        if (guia == null) {
            return List.of();
        }
        Map<String, Destino> destinos = DESTINOS.getOrDefault(clave, Map.of());
        List<Paso> pasos = new ArrayList<>();
        pasos.add(new Paso(null, "mdi2h-help-circle-outline", "¿Para qué sirve " + guia.pantalla() + "?",
                guia.paraQue() + "\n\nTe enseño cada parte en la pantalla de verdad. Pulsa «Siguiente».",
                Modo.VER, flujo(guia)));
        for (GuiasPantallas.Punto p : guia.puntos()) {
            Destino d = destinos.get(p.titulo());
            if (d == OMITIR) {
                continue;
            }
            if (d == null) {
                d = Destino.ver(automatico(p.titulo()));
            }
            pasos.addAll(d.antes());
            pasos.add(new Paso(d.objetivo(), p.icono(), p.titulo(), d.texto() != null ? d.texto() : p.texto(),
                    d.modo(), null));
            d.despues().forEach(paso -> pasos.add(paso.dentroDeVentana()));
        }
        pasos.add(new Paso(null, "mdi2c-check-circle-outline", "¡Listo!",
                "Ya conoces " + guia.pantalla() + ". Para volver a ver este recorrido pulsa «¿Cómo se usa?» "
                        + "arriba a la derecha.", Modo.VER, null));
        return pasos;
    }

    /** Pantallas con recorrido sobre la pantalla real (todas las que tienen guía). */
    public static Set<String> claves() {
        return GuiasPantallas.claves();
    }

    /** Sin destino escrito a mano: si el título nombra un botón entre «», se señala ese botón. */
    private static Function<Parent, Node> automatico(String titulo) {
        Matcher m = ENTRE_COMILLAS.matcher(titulo);
        return m.find() ? RecorridoGuiado.texto(m.group(1).replace("…", "").strip()) : null;
    }

    /** Las etapas del trabajo, una debajo de otra, apareciendo en orden. */
    private static Node flujo(GuiasPantallas.Guia guia) {
        VBox lista = new VBox(4);
        lista.getStyleClass().add("recorrido-flujo");
        SequentialTransition animacion = new SequentialTransition();
        List<GuiasPantallas.Etapa> etapas = guia.flujo();
        for (int i = 0; i < etapas.size(); i++) {
            GuiasPantallas.Etapa e = etapas.get(i);
            Label numero = new Label(String.valueOf(i + 1));
            numero.getStyleClass().add("guia-etapa-numero");
            FontIcon icono = new FontIcon(e.icono());
            icono.getStyleClass().add("recorrido-flujo-icono");
            Label nombre = new Label(e.texto());
            nombre.setWrapText(true);
            nombre.getStyleClass().add("recorrido-flujo-texto");
            HBox fila = new HBox(8, numero, icono, nombre);
            fila.setAlignment(Pos.CENTER_LEFT);
            fila.getStyleClass().add("recorrido-flujo-fila");
            lista.getChildren().add(fila);
            if (!Diseno.movimientoReducido()) {
                fila.setOpacity(0);
                FadeTransition aparece = new FadeTransition(Duration.millis(240), fila);
                aparece.setToValue(1);
                TranslateTransition entra = new TranslateTransition(Duration.millis(240), fila);
                entra.setFromX(-12);
                entra.setToX(0);
                animacion.getChildren().addAll(new ParallelTransition(aparece, entra), new PauseTransition(Duration.millis(60)));
            }
        }
        if (!animacion.getChildren().isEmpty()) {
            PauseTransition espera = new PauseTransition(Duration.millis(250));
            espera.setOnFinished(x -> animacion.play());
            espera.play();
        }
        return lista;
    }
}
