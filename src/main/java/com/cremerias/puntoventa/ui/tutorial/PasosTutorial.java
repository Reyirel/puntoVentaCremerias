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
            case ADMINISTRADOR -> "Desde aquí controlas todo el negocio: el almacén central, las sucursales, las rutas, "
                    + "el dinero y el personal. Te damos un recorrido por cada parte.";
        }, Ilustraciones::bienvenida));
        pasos.add(new Paso("Funciona aunque no haya internet",
                "Todo se guarda primero en esta computadora, así que puedes seguir trabajando sin conexión. "
                        + "Cuando vuelve el internet, la caja sube sola los cambios a la nube. El ícono de conexión, "
                        + "arriba a la derecha, te dice si está en línea, sincronizando o sin conexión.",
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
                "Cuando el almacén surte tu sucursal, el envío aparece en Recepción. Con «Verificar con escáner» "
                        + "escaneas lo que llegó (o los códigos que te enseña el chofer en su teléfono) y el sistema lo "
                        + "compara con lo enviado. Si algo no llegó o llegó dañado, márcalo: solo entra lo que llegó bien "
                        + "y la central recibe el aviso para aclararlo.",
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

    private static void pasosAdministrador(List<Paso> pasos) {
        pasos.add(new Paso("Todo está en el menú de la izquierda",
                "El menú se agrupa por áreas: Almacén, Sucursales, Finanzas, Personal y Análisis. Arriba de todo está "
                        + "Avisos. Con Ctrl+K saltas a cualquier sección escribiendo su nombre (ej. «surt» → Surtidos). "
                        + "Cada producto lleva el ícono y color de su categoría, y cada lista tiene «Periodo» y «Excel».",
                Ilustraciones::menu));
        pasos.add(new Paso("Avisos: lo que necesita tu atención",
                "En Avisos se juntan las existencias bajas, las órdenes de reabasto, los surtidos con diferencia y los "
                        + "productos que llevan días sin venderse. El número junto a Avisos te dice cuántos hay pendientes.",
                Ilustraciones::avisos));
        pasos.add(new Paso("Inventario por lotes",
                "Cada compra entra como un lote con su costo. Al vender, se toma primero el lote más antiguo (primero en "
                        + "entrar, primero en salir). Así el costo y la utilidad son reales y lo viejo no se queda en bodega.",
                Ilustraciones::peps));
        pasos.add(new Paso("Surte a las sucursales y a las rutas",
                "Desde Surtidos mandas mercancía del almacén a cada sucursal o ruta. Escanea cada producto (una caja suma "
                        + "todas sus piezas) o usa «Lo que está en su mínimo» para llenarlo de un clic. «Surtir lo mismo otra "
                        + "vez» repite un surtido anterior. Si algo llega dañado o no llega, lo verás en Diferencias.",
                Ilustraciones::surtido));
        pasos.add(new Paso("Pedidos automáticos y verificar la carga",
                "Cuando una sucursal llega a su mínimo, su pedido te llega solo a Órdenes de reabasto. Tú decides: "
                        + "surtirlo (puedes cambiar cantidades), juntar varios en uno o rechazarlo. Antes de surtir, "
                        + "«Verificar la carga con escáner» compara lo que sube al camión con lo pedido y te avisa lo que falta.",
                Ilustraciones::verificarCarga));
        pasos.add(new Paso("El QR del pedido para el chofer",
                "Al surtir sale un código QR con el pedido. El chofer lo escanea con la app del camión y la sucursal "
                        + "lo usa para verificar lo que llegó. Si lo necesitas después, está en el menú de cada surtido.",
                Ilustraciones::qrPedido));
        pasos.add(new Paso("Rutas y camiones",
                "Los choferes venden con la app del camión. Antes de salir revisan el vehículo (llantas, frenos, luces…). "
                        + "Los vehículos, el chequeo y las jornadas de cada ruta se consultan en el panel web.",
                Ilustraciones::ruta));
        pasos.add(new Paso("Estado de las cajas",
                "Cada computadora avisa a la nube cada minuto. En Sucursales → Estado de las cajas ves cuál está en "
                        + "línea, cuál lleva rato desconectada, cuál tiene cambios por subir y cuál no tiene la versión más "
                        + "nueva. Lo que hay que revisar sale primero. Una caja «Sin avisos todavía» puede tener la versión "
                        + "anterior: sigue vendiendo y sincronizando, solo falta actualizarla.",
                Ilustraciones::estadoCajas));
        pasos.add(new Paso("Autorizaciones y personal",
                "En Usuarios y horarios das de alta a tu gente, eliges su rol y en qué horario puede entrar. Los "
                        + "supervisores autorizan en caja las cancelaciones, retiros y devoluciones.",
                () -> Ilustraciones.autorizacion("¿Puedo hacer un retiro?")));
        pasos.add(new Paso("Dinero: crédito, gastos y cortes",
                "En Finanzas ves lo que cada sucursal le debe al almacén por sus surtidos, registras gastos y revisas "
                        + "los cortes de caja de todas las sucursales. En Nómina, «Capturar la semana» llena a todos los "
                        + "empleados de una sucursal con lo de la semana anterior.",
                Ilustraciones::corte));
        pasos.add(new Paso("Indicadores del negocio",
                "En Análisis ves las ventas por día, por sucursal y contra la meta, la utilidad y el historial de todo "
                        + "lo que se ha hecho en el sistema.",
                Ilustraciones::indicadores));
    }
}
