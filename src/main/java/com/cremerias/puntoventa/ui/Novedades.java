package com.cremerias.puntoventa.ui;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;

/** «Qué hay de nuevo»: lo que cambió en la última versión, en pocas palabras y solo lo que le toca a cada quien. */
final class Novedades {

    /** Cambia con cada lista nueva: así vuelve a salir una vez a cada persona. */
    static final String EDICION = "2027-01-01";

    record Novedad(String icono, String titulo, String detalle) {
    }

    private Novedades() {
    }

    static List<Novedad> para(Rol rol) {
        Novedad buscar = new Novedad("mdi2m-magnify", "Buscar es más fácil",
                "Escribe las palabras en cualquier orden y sin acentos: «oaxaca queso» encuentra «Queso Oaxaca».");
        Novedad deshacer = new Novedad("mdi2u-undo", "Ctrl + Z deshace",
                "Cuando un aviso diga «Deshacer», también puedes pulsar Ctrl + Z.");
        Novedad entrar = new Novedad("mdi2a-account-circle-outline", "Entrar es tocar tu nombre",
                "Quien ya entró en esta computadora sale en la lista: tocas tu nombre y solo pones tu contraseña.");
        Novedad corte = new Novedad("mdi2c-calculator-variant-outline", "El corte es solo contar",
                "Cuentas los billetes y monedas del cajón y listo. La sede principal revisa si cuadra.");
        Novedad fondo = new Novedad("mdi2c-cash-multiple", "Di con cuánto empiezas",
                "Al abrir tu turno escribes el dinero que hay para dar cambio. La siguiente vez ya sale escrito.");
        Novedad guias = new Novedad("mdi2s-school-outline", "Guías: paso a paso o en video",
                "Abajo, junto a «Atajos», o con Ctrl + G. Eliges qué quieres hacer, te lleva y te señala cada botón. En «Videos» lo ves hecho de principio a fin.");
        Novedad cursor = new Novedad("mdi2c-cursor-default-outline", "Pon el cursor y te dice qué hace",
                "Si no sabes para qué es un botón, una pestaña o una opción del menú, deja el cursor encima un momento.");
        if (rol == Rol.SUPERVISOR) {
            return List.of(guias, new Novedad("mdi2t-truck-check-outline", "Cuenta lo que recibes",
                    "En «Recepción» cada producto empieza sin contar: escribe cuánto llegó o pulsa «Llegó completo». Si unas llegaron dañadas y otras no llegaron, elige «Las dos cosas»."),
                    new Novedad("mdi2c-cash-clock", "Pagarle al almacén desde la caja",
                    "En «Meter / sacar» (F6) elige «Sacar» y «Pago al almacén». Ahí ves cuánto debe la tienda y te da un comprobante."),
                    new Novedad("mdi2c-close-circle-outline", "Al cancelar una venta te pregunta",
                    "Si algo ya no se puede vender, elige «No, se perdió»: no regresa al inventario."),
                    new Novedad("mdi2t-truck-check-outline", "Recibir: también lo que llegó de más",
                    "Anota lo que sobró o lo que no venía, y agrega fotos si algo llegó mal. La sede principal decide."), fondo, corte, new Novedad("mdi2s-storefront-outline", "Las existencias las corrige la sede",
                    "Si algo no cuadra o se echó a perder, avisa a la sede principal. Tú vendes, recibes, devuelves y "
                            + "haces cortes."), entrar, cursor);
        }
        if (rol != Rol.ADMINISTRADOR) {
            return List.of(guias, fondo, corte, entrar, cursor, buscar, deshacer);
        }
        // Seis a lo mucho: una lista larga nadie la lee. Al agregar una se quita otra; todo está en «¿Cómo se usa?».
        return List.of(
                guias,
                new Novedad("mdi2c-call-split", "Si mandas menos de lo que piden",
                        "Te pregunta si lo que falta se queda pedido o ya no hace falta. Al cambiar un precio también te pide el motivo."),
                new Novedad("mdi2t-truck-check-outline", "El chofer cuenta su carga",
                        "Lo de las tiendas y también lo que lleva para vender. Si algo falta no sale hasta que le contestes en «Rutas y camiones», pestaña «Entregas»."),
                new Novedad("mdi2c-cash-clock", "La tienda debe solo lo que recibió",
                        "Se le cobra al recibir, no al mandar. Si algo se perdió, tú decides en «Surtir sucursales» quién lo paga."),
                new Novedad("mdi2p-package-variant", "Armar un paquete es más corto",
                        "En «Inventario del almacén», pestaña «Paquetes»: le pones nombre y dices qué lleva. Lo que pesa se suma solo."),
                new Novedad("mdi2p-pencil-outline", "Si te equivocaste, se corrige ahí mismo",
                        "En el renglón de una compra, un surtido en camino, un ajuste o una devolución está «Corregir» o «Deshacer». Ya no hay que hacer cuentas para arreglarlo."));
    }

    static void mostrar(Dialogos dialogos, Rol rol) {
        Dialogo d = new Dialogo("Qué hay de nuevo", "Lo último que mejoró en el sistema.", "mdi2s-star-four-points-outline",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        VBox lista = new VBox(14);
        for (Novedad n : para(rol)) {
            FontIcon icono = new FontIcon(n.icono());
            icono.getStyleClass().add("ir-a-icono");
            Label titulo = new Label(n.titulo());
            titulo.getStyleClass().add("celda-principal");
            Label detalle = new Label(n.detalle());
            detalle.getStyleClass().add("texto-secundario");
            detalle.setWrapText(true);
            VBox textos = new VBox(2, titulo, detalle);
            HBox.setHgrow(textos, Priority.ALWAYS);
            HBox fila = new HBox(14, icono, textos);
            fila.setAlignment(Pos.TOP_LEFT);
            lista.getChildren().add(fila);
        }
        d.setContenido(lista);
        d.agregarBoton("Entendido", null, d::cerrar, "accent");
        d.setAlConfirmar(d::cerrar);
        d.setAlCancelar(d::cerrar);
        dialogos.mostrar(d);
    }
}
