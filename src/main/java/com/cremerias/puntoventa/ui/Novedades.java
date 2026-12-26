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
    static final String EDICION = "2026-12-26-q";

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
        if (rol == Rol.SUPERVISOR) {
            return List.of(new Novedad("mdi2t-truck-check-outline", "Recibir: también lo que llegó de más",
                    "Anota lo que sobró o lo que no venía, y agrega fotos si algo llegó mal. La sede principal decide."), fondo, corte, new Novedad("mdi2s-storefront-outline", "Las existencias las corrige la sede",
                    "Si algo no cuadra o se echó a perder, avisa a la sede principal. Tú vendes, recibes, devuelves y "
                            + "haces cortes."), entrar, coma, buscar, deshacer);
        }
        if (rol != Rol.ADMINISTRADOR) {
            return List.of(fondo, corte, entrar, coma, buscar, deshacer);
        }
        return List.of(
                new Novedad("mdi2c-calendar-clock", "Que nada se eche a perder",
                        "En «Nueva compra» anota cuándo caduca. La fecha sigue a la mercancía e Inicio te avisa 7 días antes."),
                new Novedad("mdi2p-package-variant", "Arma paquetes",
                        "En «Inventario del almacén», «Paquetes»: di qué lleva una despensa o charola y ármalas. Lo que llevan "
                                + "se descuenta solo."),
                new Novedad("mdi2c-calendar-check-outline", "¿Va a alcanzar este mes?",
                        "En «Indicadores», «Fin de mes» calcula cuánto te quedará. «Comparar» dice si vendes más que antes y "
                                + "«Mayoreo», cuánto te deja."),
                new Novedad("mdi2c-calendar-sync-outline", "Los pagos de cada mes no se olvidan",
                        "Inicio avisa si falta registrar la renta, la luz u otro gasto fijo. Se registran juntos."),
                new Novedad("mdi2t-truck-check-outline", "Lo que llega de más ya no se pierde",
                        "La tienda anota lo que sobró o vino equivocado y manda fotos; tú decides si se queda o regresa. Y al "
                                + "surtir puedes anotar quién lo preparó y quién lo lleva."),
                new Novedad("mdi2p-percent-outline", "Comisiones por ganancia",
                        "En «Comisiones», elige el tipo «Por ganancia»: pagas un porcentaje de lo que se gana, en todo o en "
                                + "una categoría."),
                new Novedad("mdi2a-account-clock-outline", "Quién llegó tarde y quién faltó",
                        "En «Usuarios y horarios», pestaña «Entradas y retardos». Y al capturar la nómina ves cuántos días "
                                + "vino cada quien; si faltó, puedes descontarlo con un botón."),
                new Novedad("mdi2c-clipboard-check-outline", "Qué contar hoy",
                        "En Inicio: diez productos al día por lugar, los que más conviene revisar. También se imprime la hoja."),
                new Novedad("mdi2s-swap-horizontal", "De una tienda a otra",
                        "En «Surtir sucursales», «De tienda a tienda» manda lo que le sobra a una y le falta a otra."),
                new Novedad("mdi2p-printer-outline", "Imprime tus existencias",
                        "En «Inventario del almacén» y «Productos por sucursal», junto a Excel. Y lo que ya no es de "
                                + "temporada dejó de pedirse solo."),
                new Novedad("mdi2c-cash-plus", "Cuánto ganas en cada venta",
                        "En «Ventas» cada ticket dice su ganancia, y «Con pérdida» junta los que se cobraron abajo del "
                                + "costo. Por producto está en «Productos por sucursal», en «Ventas y rotación»."),
                new Novedad("mdi2c-cash-minus", "Pagos a proveedores con su compra",
                        "Al pagar con dinero de la caja se dice a quién y qué nota. En «Compras», «Pagos en caja» te avisa "
                                + "si un pago no tiene compra."),
                new Novedad("mdi2c-cash-multiple", "Las cajas dicen con cuánto empiezan",
                        "Al abrir el turno se anota el dinero para dar cambio, y ya cuenta en el corte."),
                entrar, coma,
                new Novedad("mdi2s-shield-check-outline", "Las sucursales pueden menos",
                        "Corregir existencias, convertir productos y ver la ganancia es solo tuyo. En su corte cuentan "
                                + "sin saber cuánto debe haber; la diferencia la ves tú en «Cortes de caja»."),
                new Novedad("mdi2t-tag-outline", "Cambia el precio de lo que ya está en la tienda",
                        "En «Productos por sucursal» toca un producto y pulsa «Cambiar precio…». Lo puedes cambiar en "
                                + "todas las sucursales de una vez."),
                new Novedad("mdi2t-trending-down", "Te avisa si vas a perder dinero",
                        "Al comprar ves si el costo subió o bajó, y al surtir te avisa si un precio quedó abajo de lo "
                                + "que costó."),
                new Novedad("mdi2h-hand-coin-outline", "Comisiones más justas",
                        "Lo que un cliente devolvió ya no cuenta, y una semana partida entre dos meses se paga completa "
                                + "en el mes en que termina."),
                new Novedad("mdi2t-truck-delivery-outline", "Surte lo que acabas de comprar",
                        "Al registrar una compra, «Surtir lo comprado» abre el surtido con los productos ya puestos."),
                new Novedad("mdi2m-menu", "El menú es más corto",
                        "Lo que es de lo mismo quedó junto, con pestañas arriba: «Surtir sucursales», «Gastos y sueldos», "
                                + "«Ventas» y «Rutas y camiones»."),
                new Novedad("mdi2c-clipboard-list-outline", "Qué pedir",
                        "En Inicio ves lo que se va a acabar, junto por proveedor. «Copiar pedido» lo deja listo para "
                                + "pegarlo en WhatsApp."),
                new Novedad("mdi2c-clipboard-text-outline", "Resumen del día",
                        "También en Inicio: cuánto vendió cada sucursal y si cuadró su caja, listo para mandar."),
                new Novedad("mdi2t-tag-text-outline", "Etiquetas de precio",
                        "En Productos, abre el menú ⋯ de uno o usa «Marcar varios» para imprimirlas con su código."),
                new Novedad("mdi2f-file-document-outline", "La compra se llena con la factura",
                        "En «Nueva compra» pulsa «Leer factura» y elige el XML del proveedor: pone los productos, las "
                                + "cantidades y los costos. También puedes repetir la última compra."),
                new Novedad("mdi2c-compass-outline", "«Ir a…» encuentra todo",
                        "Con Ctrl + K también llegas a un producto, una persona, una sucursal o un proveedor."),
                buscar,
                new Novedad("mdi2m-microsoft-excel", "Excel con un clic",
                        "Se guarda solo en Documentos, y ahí mismo lo abres o lo pasas a una USB."));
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
