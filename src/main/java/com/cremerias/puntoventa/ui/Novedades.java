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
    static final String EDICION = "2026-12-27-zzzzzzzzzzzz";

    record Novedad(String icono, String titulo, String detalle) {
    }

    private Novedades() {
    }

    static List<Novedad> para(Rol rol) {
        Novedad buscar = new Novedad("mdi2m-magnify", "Buscar es más fácil",
                "Escribe las palabras en cualquier orden y sin acentos: «oaxaca queso» encuentra «Queso Oaxaca».");
        Novedad deshacer = new Novedad("mdi2u-undo", "Ctrl + Z deshace",
                "Cuando un aviso diga «Deshacer», también puedes pulsar Ctrl + Z.");
        Novedad coma = new Novedad("mdi2n-numeric", "«2,5» ya es dos y medio",
                "En cantidades y dinero la coma vale igual que el punto. Antes no entraba y quedaba 25.");
        Novedad entrar = new Novedad("mdi2a-account-circle-outline", "Entrar es tocar tu nombre",
                "Quien ya entró en esta computadora sale en la lista: tocas tu nombre y solo pones tu contraseña.");
        Novedad corte = new Novedad("mdi2c-calculator-variant-outline", "El corte es solo contar",
                "Cuentas los billetes y monedas del cajón y listo. La sede principal revisa si cuadra.");
        Novedad fondo = new Novedad("mdi2c-cash-multiple", "Di con cuánto empiezas",
                "Al abrir tu turno escribes el dinero que hay para dar cambio. La siguiente vez ya sale escrito.");
        Novedad guias = new Novedad("mdi2s-school-outline", "Guías: dime qué quieres hacer",
                "Abajo, junto a «Atajos», o con Ctrl + G. Eliges qué quieres hacer, te lleva y te señala cada botón. También se imprimen.");
        if (rol == Rol.SUPERVISOR) {
            return List.of(guias, new Novedad("mdi2t-truck-check-outline", "Cuenta lo que recibes",
                    "En «Recepción» cada producto empieza sin contar: escribe cuánto llegó o pulsa «Llegó completo». Si unas llegaron dañadas y otras no llegaron, elige «Las dos cosas»."),
                    new Novedad("mdi2c-cash-clock", "Pagarle al almacén desde la caja",
                    "En «Efectivo» (F6) elige «Pago al almacén». Ahí ves cuánto debe la tienda y te da un comprobante."),
                    new Novedad("mdi2c-close-circle-outline", "Al cancelar una venta te pregunta",
                    "Si algo ya no se puede vender, elige «No, se perdió»: no regresa al inventario."),
                    new Novedad("mdi2t-truck-check-outline", "Recibir: también lo que llegó de más",
                    "Anota lo que sobró o lo que no venía, y agrega fotos si algo llegó mal. La sede principal decide."), fondo, corte, new Novedad("mdi2s-storefront-outline", "Las existencias las corrige la sede",
                    "Si algo no cuadra o se echó a perder, avisa a la sede principal. Tú vendes, recibes, devuelves y "
                            + "haces cortes."), entrar, buscar);
        }
        if (rol != Rol.ADMINISTRADOR) {
            return List.of(guias, fondo, corte, entrar, coma, buscar, deshacer);
        }
        // Pocas y que cambian el día: una lista larga nadie la lee. Lo demás está en «¿Cómo se usa?» de cada pantalla.
        return List.of(
                guias,
                new Novedad("mdi2a-account-group-outline", "Comisiones en equipo, por caja o con tope",
                        "En «Comisiones», al final de «Nueva comisión»: repártela entre la tienda, ponle un tope o di que no se junte con otras."),
                new Novedad("mdi2t-tag-text-outline", "La caducidad en la etiqueta",
                        "Al imprimir etiquetas enciende «Con su caducidad y su lote». También eliges cuántas de cada una."),
                new Novedad("mdi2b-bell-cog-outline", "Apaga los avisos que no te sirven",
                        "En el Inicio, «Elegir avisos». Lo urgente siempre avisa."),
                new Novedad("mdi2f-file-pdf-box", "Listas más claras, en PDF y Excel",
                        "Arriba de cada lista: «PDF» para imprimir o mandar, «Excel» para hacer cuentas. El ticket también se lee mejor."),
                new Novedad("mdi2c-call-split", "Si mandas menos de lo que piden",
                        "Te pregunta si lo que falta se queda pedido o ya no hace falta. Al cambiar un precio también te pide el motivo."),
                new Novedad("mdi2c-cash-plus", "Mayoreo según lo que compran",
                        "En «Cambiar precios», pestaña «Mayoreo», elige «Por importe»: el precio baja desde cierta compra en pesos."),
                new Novedad("mdi2c-calendar-range", "Comisiones con fecha",
                        "En «Comisiones», enciende «Vale solo en unas fechas»: empieza y termina sola."),
                new Novedad("mdi2t-tag-edit-outline", "Otro precio a la tienda, solo esta vez",
                        "Al surtir, toca los precios del renglón y llena «Lo que le cobras a la tienda»."),
                new Novedad("mdi2c-calendar-star", "Vacaciones, permisos y tolerancia",
                        "En «Usuarios y horarios»: minutos de tolerancia y días especiales. En el Inicio ya puedes decir «No dejar entrar»."),
                new Novedad("mdi2m-microsoft-excel", "Cambia muchos precios de una vez",
                        "En «Productos por sucursal», «Cambiar con Excel»: también mínimos y máximos. Antes de guardar ves qué cambia."),
                new Novedad("mdi2t-truck-outline", "Lo que viene en camino va aparte",
                        "En «Productos por sucursal» ves lo que ya está en la tienda y, abajo, lo que todavía no llega."),
                new Novedad("mdi2c-calendar-range", "Lo que quedó de temporada",
                        "En «Surtir sucursales», «Lo que sobra»: véndelo unos días más, regrésalo o dalo de baja."),
                new Novedad("mdi2r-receipt-text-outline", "De qué ventas salió una comisión",
                        "En «Comisiones», «Comisiones ganadas»: toca una y ves sus tickets."),
                new Novedad("mdi2c-cash-clock", "La tienda debe solo lo que recibió",
                        "Se le cobra al recibir, no al mandar. Si algo se perdió, tú decides en «Surtir sucursales» quién lo paga."),
                new Novedad("mdi2t-truck-check-outline", "El chofer cuenta su carga",
                        "Lo de las tiendas y también lo que lleva para vender. Si algo falta no sale hasta que le contestes en «Rutas y camiones», pestaña «Entregas»."),
                new Novedad("mdi2s-scale-balance", "Quién gana",
                        "En «Indicadores», pestaña «Quién gana»: cuánto es del almacén, de cada tienda y de cada ruta."),
                new Novedad("mdi2p-package-down", "Carga lo que ya tenías",
                        "En «Inventario del almacén», botón «Lo que ya tenía». No cuenta como compra ni como deuda. Si son muchos, con Excel."),
                new Novedad("mdi2c-cash-check", "Lo que ya pagaste no cambia",
                        "En «Nómina» y «Comisiones» marca lo pagado: queda fijo aunque después cambies la meta o el premio."),
                new Novedad("mdi2t-trending-down", "Lo perdido ya baja la ganancia",
                        "Lo que falta, se daña o se pierde en el camino se descuenta en «Indicadores»."),
                new Novedad("mdi2t-trending-up", "Si subió el costo, te avisa al surtir",
                        "Te dice qué precio sería con tu ganancia y lo pones con un botón. Tú decides."),
                new Novedad("mdi2t-tag-heart-outline", "Promociones por unos días",
                        "En «Cambiar precios», pestaña «Promociones». Al terminar, el precio normal vuelve solo."),
                new Novedad("mdi2c-calendar-clock", "Que nada entre sin caducidad",
                        "Edita el producto y en «Más opciones» enciende «Pedir siempre la fecha de caducidad»."),
                new Novedad("mdi2s-storefront-outline", "Deja de vender algo en una sola tienda",
                        "En «Productos», «¿Dónde se vende?»: desmarca la tienda. Las demás lo siguen vendiendo."),
                new Novedad("mdi2a-account-clock-outline", "Quién llegó tarde, faltó o salió a comer",
                        "En «Usuarios y horarios», pestaña «Entradas y retardos»: toca a alguien para ver sus días."),
                new Novedad("mdi2c-calendar-check-outline", "¿Va a alcanzar este mes?",
                        "En «Indicadores», «Fin de mes» calcula cuánto te quedará."));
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
