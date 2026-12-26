package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Lo que se le enseña a cada rol, en orden, con su ilustración. */
public final class PasosTutorial {

    /** Un paso del recorrido. La ilustración se arma al mostrarse (y se descarta al pasar al siguiente). */
    public record Paso(String titulo, String texto, Supplier<Ilustraciones.Escena> ilustracion) {
    }

    private PasosTutorial() {
    }

    public static List<Paso> para(Rol rol) {
        List<Paso> pasos = new ArrayList<>();
        pasos.add(new Paso("Bienvenido al sistema de la cremería", switch (rol) {
            case CAJERO -> "Aquí vendes y cobras. En unos pasos te mostramos lo esencial de tu caja: "
                    + "cómo agregar productos, los atajos de teclado, el cobro y el corte de tu turno.";
            case SUPERVISOR -> "Eres responsable de tu sucursal: la caja, los cortes, lo que llega del almacén, "
                    + "los ajustes de inventario y las devoluciones. Te mostramos dónde está cada cosa.";
            case ADMINISTRADOR -> "Desde aquí controlas todo el negocio: las sucursales, el personal, los productos, el "
                    + "almacén, las rutas y el dinero. Te lo mostramos en el orden en que se hace.";
        }, Ilustraciones::bienvenida));
        pasos.add(rol == Rol.ADMINISTRADOR
                ? new Paso("Funciona aunque no haya internet",
                        "Cada computadora guarda todo y lo sube sola cuando hay internet, así que nadie deja de vender. En "
                                + "Estado de las cajas ves cuál está en línea, cuál lleva rato desconectada y cuál falta "
                                + "actualizar.",
                        Ilustraciones::estadoCajas)
                : new Paso("Funciona aunque no haya internet",
                        "Todo se guarda primero en esta computadora, así que puedes seguir trabajando sin conexión. "
                                + "Cuando vuelve el internet, la caja sube sola los cambios a la nube. El ícono de "
                                + "conexión, arriba a la derecha, te dice si está en línea, sincronizando o sin conexión.",
                        Ilustraciones::sinInternet));

        switch (rol) {
            case CAJERO -> pasosCaja(pasos, false);
            case SUPERVISOR -> pasosSupervisor(pasos);
            case ADMINISTRADOR -> pasosAdministrador(pasos);
        }

        pasos.add(new Paso("Puedes volver a ver este tutorial",
                "Cuando quieras repasar, abre el menú de tu cuenta (arriba a la derecha, donde está tu nombre) y elige "
                        + "«Ver tutorial». Ahí también cambias el tema, las animaciones y el tamaño de la pantalla (o con Ctrl + y Ctrl −).",
                Ilustraciones::volverAVer));
        return List.copyOf(pasos);
    }

    private static void pasosCaja(List<Paso> pasos, boolean resumido) {
        pasos.add(new Paso("Agrega productos escaneando",
                "Escanea el código de barras o escribe el nombre o la clave del producto (F1 te lleva a la búsqueda; "
                        + "con la búsqueda vacía, F1 o la flecha ↓ muestran lo más vendido para elegirlo sin escribir). "
                        + "Lo que va por peso toma el kilo de la báscula. Para varias piezas iguales escribe, por ejemplo, "
                        + "3*código. El total se actualiza solo.",
                Ilustraciones::escanear));
        pasos.add(new Paso("Precio de caja automático",
                "Si el cliente lleva piezas sueltas que juntan una caja (12 leches = 1 caja de 12), la caja las cobra solas "
                        + "a precio de caja y lo que sobra a precio de pieza. No tienes que cambiar de código: verás la "
                        + "etiqueta verde «Precio de caja» y el total baja. Solo pasa cuando la caja sale más barata.",
                Ilustraciones::precioCaja));
        if (!resumido) {
            pasos.add(new Paso("Trabaja con el teclado",
                    "Las teclas de función hacen todo sin soltar el teclado. Las más usadas: F1 buscar, F2 cambiar la "
                            + "cantidad, F3 y F4 poner y recuperar ventas en espera, F7 devolución y F12 cobrar.",
                    Ilustraciones::atajos));
        }
        pasos.add(new Paso("Cobra y entrega el ticket",
                "Con F12 eliges cómo paga el cliente: efectivo, tarjeta, transferencia o una mezcla. Si paga en efectivo, "
                        + "la caja calcula el cambio. Al terminar se imprime el ticket.",
                Ilustraciones::cobro));
        pasos.add(new Paso("Cancelaciones, retiros y devoluciones",
                "F8 quita la venta que estás capturando. Pero cancelar una venta ya cobrada (desde F5, ventas del turno), "
                        + "retirar efectivo (F6) o hacer una devolución (F7) necesita la autorización de un supervisor: "
                        + "escribe su usuario y contraseña y queda registrado quién autorizó.",
                () -> Ilustraciones.autorizacion("¿Puedo cancelar esta venta?")));
        pasos.add(new Paso("Cierra tu turno con el corte",
                "Al terminar el día presiona F9: cuenta el efectivo que tienes y escríbelo. La caja lo compara con lo que "
                        + "debería haber según las ventas, entradas y retiros, y te dice si cuadra.",
                Ilustraciones::corte));
    }

    private static void pasosSupervisor(List<Paso> pasos) {
        pasos.add(new Paso("Tu menú de la sucursal",
                "A la izquierda tienes todo lo de tu sucursal: Caja para vender, Cortes de caja, Recepción de lo que manda "
                        + "el almacén, Ajustes, Devoluciones, Productos, Indicadores y Accesos. Ctrl+K te lleva a cualquiera.",
                Ilustraciones::menuSupervisor));
        pasosCaja(pasos, true);
        pasos.add(new Paso("Recibe lo que manda el almacén",
                "Cuando el almacén surte tu sucursal, el envío aparece en Recepción. Pulsa «Recibir» y confirma lo que "
                        + "llegó; con «Verificar con escáner» el sistema lo compara con lo enviado. Si algo no llegó o "
                        + "llegó dañado, márcalo y el administrador recibe el aviso.",
                Ilustraciones::recepcionEscaner));
        pasos.add(new Paso("Ajustes de inventario y devoluciones",
                "Si algo se dañó o caducó, regístralo en Ajustes con su motivo. Para contar el inventario usa «Conteo "
                        + "con escáner»: escaneas lo que hay y el sistema ajusta solo las diferencias. "
                        + "Las devoluciones de tus clientes se hacen sobre el ticket y se registran con su motivo.",
                Ilustraciones::peps));
        pasos.add(new Paso("Mira cómo va tu sucursal",
                "En Indicadores ves las ventas del día y de la semana contra la meta. En Accesos desbloqueas a quien "
                        + "quiso entrar fuera de su horario.",
                Ilustraciones::indicadores));
    }

    /** En el orden en que se echa a andar el negocio: empezar, dar de alta, comprar, surtir y revisar. */
    private static void pasosAdministrador(List<Paso> pasos) {
        pasos.add(new Paso("Empieza por el Inicio",
                "Mientras falte algo para empezar a vender, ahí sale «Primeros pasos»: qué hacer y en qué orden, cada "
                        + "paso con su botón. Después, «Por hacer» te dice qué está pendiente: toca la tarjeta y te lleva "
                        + "a resolverlo.",
                Ilustraciones::avisos));
        pasos.add(new Paso("Todo está en el menú de la izquierda",
                "Arriba lo de todos los días: Almacén, Productos y Ventas y dinero. Lo que es de lo mismo va junto, con pestañas arriba. "
                        + "Configuración va plegada al final: un clic en su nombre la abre. "
                        + "En «Ir a…» (Ctrl+K) escribes lo que buscas o quieres hacer, como «mínimos» o «nuevo usuario», "
                        + "y te lleva. «¿Cómo se usa?» te enseña cada pantalla.",
                Ilustraciones::menu));
        pasos.add(new Paso("Primero: tus sucursales y su personal",
                "Da de alta cada tienda y después a quien trabaja en ella, con su puesto y su sucursal. El supervisor "
                        + "autoriza en la caja las cancelaciones, los retiros y las devoluciones.",
                () -> Ilustraciones.autorizacion("¿Puedo hacer un retiro?")));
        pasos.add(new Paso("Después: tus productos y dónde se venden",
                "Cada producto se da de alta una sola vez. Al crearlo eliges en qué sucursales se vende, con su mínimo y "
                        + "su máximo. Para asignar muchos de una vez, o copiar los de otra tienda, usa «Poner mínimos y máximos» "
                        + "en Productos por sucursal.",
                Ilustraciones::asignar));
        pasos.add(new Paso("Compra: entra al almacén",
                "En Compras registras lo que trae el proveedor y a qué costo. Cada compra es un lote y siempre sale "
                        + "primero el más antiguo: el costo es el real y nada se queda viejo en el almacén.",
                Ilustraciones::peps));
        pasos.add(new Paso("Surte a las sucursales y a las rutas",
                "En Surtir sucursales mandas mercancía del almacén a cada tienda o camión. «Agregar lo que le falta» lo llena de "
                        + "un clic y el precio sale solo de tu ganancia, que pones una sola vez.",
                Ilustraciones::surtido));
        pasos.add(new Paso("Las sucursales piden solas",
                "Cuando algo llega a su mínimo, la orden aparece en Pedidos de sucursales. Tú decides cuánto se manda o si "
                        + "se rechaza. Al surtirla, «Verificar la carga con escáner» compara lo que sube al camión con lo "
                        + "que se pidió.",
                Ilustraciones::verificarCarga));
        pasos.add(new Paso("El QR para el chofer",
                "Al surtir sale un código QR. El chofer lo escanea con la app del camión y la sucursal lo usa para revisar "
                        + "lo que llegó. Si lo necesitas después, está en el renglón de cada surtido.",
                Ilustraciones::qrPedido));
        pasos.add(new Paso("Rutas y camiones",
                "Los choferes venden con la app del camión y antes de salir revisan el vehículo. En Rutas y camiones ves "
                        + "qué vendió cada uno, su chequeo y si entregó el dinero.",
                Ilustraciones::ruta));
        pasos.add(new Paso("El dinero",
                "En Finanzas están las ventas y los cortes de todas las cajas, los gastos, la nómina y lo que cada "
                        + "sucursal le debe al almacén por lo que se le surtió a crédito.",
                Ilustraciones::corte));
        pasos.add(new Paso("Cómo va el negocio",
                "En Indicadores ves cuánto se vende, cuánto se gana y qué sucursal va mejor. En Historial queda quién hizo "
                        + "cada cosa y cuándo.",
                Ilustraciones::indicadores));
    }
}
