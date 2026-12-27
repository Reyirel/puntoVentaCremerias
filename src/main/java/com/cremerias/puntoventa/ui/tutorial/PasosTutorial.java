package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import javafx.scene.Node;
import javafx.scene.Parent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.fija;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.id;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.menu;

/** Lo que se le enseña a cada rol, en orden, con su ilustración. */
public final class PasosTutorial {

    /** Un paso del recorrido. La ilustración se arma al mostrarse (y se descarta al pasar al siguiente). */
    public record Paso(String titulo, String texto, Supplier<Ilustraciones.Escena> ilustracion,
                       Function<Parent, Node> objetivo) {
    }

    private PasosTutorial() {
    }

    public static List<Paso> para(Rol rol) {
        List<Paso> pasos = new ArrayList<>();
        pasos.add(new Paso("Bienvenido al sistema de la cremería", switch (rol) {
            case CAJERO -> "Aquí vendes y cobras. En unos pasos te mostramos lo esencial de tu caja: "
                    + "cómo agregar productos, los atajos de teclado, el cobro y el corte de tu turno.";
            case SUPERVISOR -> "Eres responsable de tu sucursal: la caja, los cortes, lo que llega del almacén, "
                    + "las devoluciones y cómo va tu tienda. Te mostramos dónde está cada cosa.";
            case ADMINISTRADOR -> "Desde aquí controlas todo el negocio: las sucursales, el personal, los productos, el "
                    + "almacén, las rutas y el dinero. Te lo mostramos en el orden en que se hace.";
        }, Ilustraciones::bienvenida, null));
        pasos.add(rol == Rol.ADMINISTRADOR
                ? new Paso("Funciona aunque no haya internet",
                        "Cada computadora guarda todo y lo sube sola cuando hay internet, así que nadie deja de vender. En "
                                + "Estado de las cajas ves cuál está en línea, cuál lleva rato desconectada y cuál falta "
                                + "actualizar.",
                        Ilustraciones::estadoCajas, fija("indicador-conexion"))
                : new Paso("Funciona aunque no haya internet",
                        "Todo se guarda primero en esta computadora, así que nunca dejas de vender. Cuando vuelve el "
                                + "internet se sube solo. Este ícono te dice cómo está: una nube con palomita es que todo "
                                + "va bien.",
                        Ilustraciones::sinInternet, fija("indicador-conexion")));

        switch (rol) {
            case CAJERO -> pasosCaja(pasos);
            case SUPERVISOR -> pasosSupervisor(pasos);
            case ADMINISTRADOR -> pasosAdministrador(pasos);
        }

        pasos.add(new Paso("Puedes volver a ver este tutorial",
                "Cuando quieras repasar, abre el menú de tu cuenta (arriba a la derecha, donde está tu nombre) y elige "
                        + "«Ver tutorial». Ahí también cambias el tema, las animaciones y el tamaño de la pantalla (o con Ctrl + y Ctrl −).",
                Ilustraciones::volverAVer, id("menuUsuario")));
        return List.copyOf(pasos);
    }

    private static void pasosCaja(List<Paso> pasos) {
        pasos.add(new Paso("Agrega productos escaneando",
                "Escanea el código o escribe el nombre del producto (F1 te lleva a la búsqueda). Lo que va por peso te "
                        + "pregunta cuántos kilos. Para varias piezas iguales escribe, por ejemplo, 3*código.",
                Ilustraciones::escanear, id("campoBusqueda")));
        pasos.add(new Paso("Precio de caja automático",
                "Si el cliente lleva piezas sueltas que juntan una caja (12 leches = 1 caja de 12), la caja las cobra solas "
                        + "a precio de caja y lo que sobra a precio de pieza. No tienes que cambiar de código: verás la "
                        + "etiqueta verde «Precio de caja» y el total baja. Solo pasa cuando la caja sale más barata.",
                Ilustraciones::precioCaja, id("tablaCarrito")));
        pasos.add(new Paso("Trabaja con el teclado",
                "Las teclas de función hacen todo sin soltar el teclado. Las más usadas: F1 buscar, F2 cambiar la "
                        + "cantidad, F3 y F4 poner y recuperar ventas en espera, F7 devolución y F12 cobrar.",
                Ilustraciones::atajos, id("gridAcciones")));
        pasos.add(new Paso("Cobra y entrega el ticket",
                "Con F12 eliges cómo paga el cliente: efectivo, tarjeta, transferencia o una mezcla. Si paga en efectivo, "
                        + "la caja calcula el cambio. Al terminar se imprime el ticket.",
                Ilustraciones::cobro, id("botonCobrar")));
        pasos.add(new Paso("Cancelaciones, retiros y devoluciones",
                "F8 quita la venta que estás capturando. Pero cancelar una venta ya cobrada (desde F5, ventas del turno), "
                        + "retirar efectivo (F6) o hacer una devolución (F7) necesita la autorización de un supervisor: "
                        + "escribe su usuario y contraseña y queda registrado quién autorizó.",
                () -> Ilustraciones.autorizacion("¿Puedo cancelar esta venta?"), id("accion-F8")));
        pasos.add(new Paso("Cierra tu turno con el corte",
                "Al terminar el día presiona F9: cuenta todo el efectivo del cajón y escríbelo. Con eso se cierra tu "
                        + "turno, y la sede principal revisa que cuadre.",
                Ilustraciones::corte, id("accion-F9")));
    }

    private static void pasosSupervisor(List<Paso> pasos) {
        pasos.add(new Paso("Tu menú de la sucursal",
                "A la izquierda tienes todo lo de tu sucursal: Caja para vender, Cortes de caja, Recepción de lo que manda "
                        + "el almacén, Devoluciones, Productos e Indicadores. Ctrl+K te lleva a cualquiera.",
                Ilustraciones::menuSupervisor, fija("nav-lateral")));
        pasos.add(new Paso("La caja",
                "Vendes igual que tus cajeros: escaneas, cobras con F12 y listo. La primera vez que la abras te enseña "
                        + "cada botón.",
                Ilustraciones::escanear, menu("caja", null)));
        pasos.add(new Paso("Tú autorizas",
                "Cancelar una venta cobrada, retirar efectivo o devolver un producto pide tu usuario y contraseña, y "
                        + "queda anotado quién lo autorizó.",
                () -> Ilustraciones.autorizacion("¿Puedo cancelar esta venta?"), menu("caja", null)));
        pasos.add(new Paso("El corte de cada turno",
                "Al terminar, se cuenta el efectivo del cajón y se escribe. La sede principal revisa que cuadre.",
                Ilustraciones::corte, menu("cortes", null)));
        pasos.add(new Paso("Recibe lo que manda el almacén",
                "Cuando el almacén surte tu sucursal, el envío aparece en Recepción. Pulsa «Recibir» y confirma lo que "
                        + "llegó; con «Verificar con escáner» el sistema lo compara con lo enviado. Si algo no llegó o "
                        + "llegó dañado, márcalo y el administrador recibe el aviso.",
                Ilustraciones::recepcionEscaner, menu("recepcion", null)));
        pasos.add(new Paso("Devoluciones",
                "Las devoluciones de tus clientes se hacen sobre el ticket y se registran con su motivo. Si la "
                        + "existencia no cuadra o algo se echó a perder, avisa a la sede principal: ahí se corrige.",
                Ilustraciones::peps, menu("devoluciones", null)));
        pasos.add(new Paso("Mira cómo va tu sucursal",
                "En Indicadores ves las ventas del día y de la semana contra la meta. Si alguien quiere "
                        + "entrar fuera de su horario, solo el administrador le da acceso.",
                Ilustraciones::indicadores, menu("indicadores", null)));
    }

    /** En el orden en que se echa a andar el negocio: empezar, dar de alta, comprar, surtir y revisar. */
    private static void pasosAdministrador(List<Paso> pasos) {
        pasos.add(new Paso("Empieza por el Inicio",
                "Mientras falte algo para empezar a vender, ahí sale «Primeros pasos»: qué hacer y en qué orden, cada "
                        + "paso con su botón. Después, «Por hacer» te dice qué está pendiente: toca la tarjeta y te lleva "
                        + "a resolverlo.",
                Ilustraciones::avisos, menu("avisos", null)));
        pasos.add(new Paso("Todo está en el menú de la izquierda",
                "Va en el orden en que se trabaja. Lo que es de lo mismo está junto, con pestañas arriba. ¿No "
                        + "encuentras algo? Escríbelo en «Ir a…» (Ctrl+K). Y «¿Cómo se usa?» te enseña cada pantalla.",
                Ilustraciones::menu, fija("nav-lateral")));
        pasos.add(new Paso("Primero: tus sucursales y su personal",
                "Están en Configuración, al final del menú. Da de alta cada tienda y después a quien trabaja en ella, con su puesto y su sucursal. El supervisor "
                        + "autoriza en la caja las cancelaciones, los retiros y las devoluciones.",
                () -> Ilustraciones.autorizacion("¿Puedo hacer un retiro?"), menu("sucursales", "Configuración")));
        pasos.add(new Paso("Después: tus productos y dónde se venden",
                "Cada producto se da de alta una sola vez. Al crearlo eliges en qué sucursales se vende, con su mínimo y "
                        + "su máximo. Para asignar muchos de una vez, o copiar los de otra tienda, usa «Poner mínimos y máximos» "
                        + "en Productos por sucursal.",
                Ilustraciones::asignar, menu("productos", "Productos")));
        pasos.add(new Paso("Compra: entra al almacén",
                "En Compras registras lo que trae el proveedor y a qué costo. Siempre sale "
                        + "primero lo más antiguo: el costo es el real y nada se queda viejo en el almacén.",
                Ilustraciones::peps, menu("compras", "Almacén")));
        pasos.add(new Paso("Surte a las sucursales y a las rutas",
                "En Surtir sucursales mandas mercancía del almacén a cada tienda o camión. «Agregar lo que le falta» lo llena de "
                        + "un clic y el precio sale solo de tu ganancia, que pones una sola vez.",
                Ilustraciones::surtido, menu("surtidos", "Almacén")));
        pasos.add(new Paso("Las sucursales piden solas",
                "Cuando algo llega a su mínimo, la orden aparece en «Lo que piden», dentro de Surtir sucursales. Tú decides cuánto se manda o si "
                        + "se rechaza. Al surtirla, «Verificar la carga con escáner» compara lo que sube al camión con lo "
                        + "que se pidió.",
                Ilustraciones::verificarCarga, menu("surtidos", "Almacén")));
        pasos.add(new Paso("El QR para el chofer",
                "Al surtir sale un código QR. El chofer lo escanea con la app del camión y la sucursal lo usa para revisar "
                        + "lo que llegó. Si lo necesitas después, está en el renglón de cada surtido.",
                Ilustraciones::qrPedido, menu("surtidos", "Almacén")));
        pasos.add(new Paso("Rutas y camiones",
                "Los choferes venden con la app del camión y antes de salir revisan el vehículo. En Rutas y camiones ves "
                        + "qué vendió cada uno, su chequeo y si entregó el dinero.",
                Ilustraciones::ruta, menu("rutas", "Almacén")));
        pasos.add(new Paso("El dinero",
                "En «Ventas y dinero» están las ventas y los cortes de todas las cajas, los gastos y los sueldos. Aquí "
                        + "se revisa que cada caja haya cuadrado.",
                Ilustraciones::corte, menu("cortes", "Ventas y dinero")));
        pasos.add(new Paso("Cómo va el negocio",
                "En Indicadores ves cuánto se vende, cuánto se gana y qué sucursal va mejor. En Historial queda quién hizo "
                        + "cada cosa y cuándo.",
                Ilustraciones::indicadores, menu("indicadores", "Ventas y dinero")));
    }
}
