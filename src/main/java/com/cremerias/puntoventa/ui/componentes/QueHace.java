package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.ui.tutorial.GuiasPantallas;

import java.util.Map;

/**
 * Qué hace cada cosa, en una frase, para el mensaje que sale al poner el cursor encima. Aquí van solo los nombres que
 * por sí solos pueden dejar duda («Convertir», «En espera»); «Guardar» o «Cerrar» no lo necesitan. La pantalla que ya puso
 * su propio mensaje manda sobre este.
 */
public final class QueHace {

    private QueHace() {
    }

    /** Lo que hace un botón o una pestaña con ese nombre, o {@code null} si no hace falta explicarlo. */
    public static String de(String nombre) {
        return nombre == null ? null : BOTONES.get(limpio(nombre));
    }

    /** Para qué sirve una opción del menú: la primera frase de su guía. */
    public static String pantalla(String clave, String nombre) {
        GuiasPantallas.Guia g = GuiasPantallas.de(clave);
        if (g == null) {
            return nombre;
        }
        String para = g.paraQue().strip();
        int punto = para.indexOf(". ");
        return nombre + "\n" + (punto < 0 ? para : para.substring(0, punto + 1));
    }

    /** «Convertir…» y «Recuperar (3)» son «Convertir» y «Recuperar». */
    private static String limpio(String nombre) {
        return nombre.replaceAll("\\s*(\\(\\d+\\)|…|\\.\\.\\.)\\s*$", "").strip();
    }

    static Map<String, String> botones() {
        return BOTONES;
    }

    private static final Map<String, String> BOTONES = Map.ofEntries(
            // Pestañas
            Map.entry("Ajustes", "Corrige la cantidad de un producto cuando no coincide con lo que hay"),
            Map.entry("Convertir productos", "Pasa mercancía de un producto a otro, por ejemplo un queso entero a paquetes"),
            Map.entry("Cómo se calculan", "Dice cuánto gana de más cada persona y por vender qué"),
            Map.entry("Cuánto les falta", "Muestra cuánto le falta a cada quien para llegar a su meta"),
            Map.entry("Comisiones ganadas", "Muestra lo que ya se ganó cada quien y si ya se le pagó"),
            Map.entry("Pagos en caja", "Muestra lo que las cajas les pagaron a los proveedores con el dinero del cajón"),
            Map.entry("Devoluciones a proveedor", "Muestra la mercancía que se le regresó a un proveedor"),
            Map.entry("Quién vende más barato", "Compara lo que cobra cada proveedor por el mismo producto"),
            Map.entry("De clientes", "Muestra lo que los clientes regresaron en las cajas"),
            Map.entry("De sucursales al almacén", "Muestra la mercancía que las tiendas le regresaron al almacén"),
            Map.entry("Por surtir", "Muestra lo que las tiendas pidieron y todavía no se les manda"),
            Map.entry("Atendidos", "Muestra los pedidos que ya se mandaron o ya no hicieron falta"),
            Map.entry("Ganancia por cliente", "Dice qué porcentaje se le gana a cada tipo de cliente"),
            Map.entry("Mayoreo", "Pone un precio más bajo a partir de cierta cantidad"),
            Map.entry("Promociones", "Pone un precio especial que empieza y termina solo"),
            Map.entry("Lista de precios", "Muestra a cuánto se vende cada producto"),
            Map.entry("Con pérdida", "Muestra las ventas en las que se cobró menos de lo que costó"),
            Map.entry("Solo canceladas", "Muestra las ventas que se cancelaron, con su motivo"),
            Map.entry("Con existencia", "Deja en la lista solo lo que todavía hay"),
            Map.entry("Agotados", "Deja en la lista solo lo que ya se acabó"),
            Map.entry("Deshabilitados", "Muestra los que ya no se usan; se pueden volver a habilitar"),
            Map.entry("En su mínimo", "Muestra lo que ya se está acabando y hay que pedir"),
            Map.entry("Se venden poco", "Muestra lo que casi no sale, para ofrecerlo o ya no pedirlo"),
            Map.entry("Aún sin surtir", "Muestra lo que se vende en esta tienda pero nunca le ha llegado"),
            // La oficina
            Map.entry("Qué contar hoy", "Escoge unos cuantos productos para contarlos y ver si cuadran"),
            Map.entry("Qué pedir", "Hace la lista de lo que se va a acabar, separada por proveedor"),
            Map.entry("Resumen del día", "Arma un texto con lo que vendió cada tienda, listo para mandarlo por WhatsApp"),
            Map.entry("Copiar para WhatsApp", "Copia el texto; en WhatsApp solo lo pegas y lo mandas"),
            Map.entry("De tienda a tienda", "Manda mercancía de una tienda a otra sin pasar por el almacén"),
            Map.entry("Lo que no llegó bien", "Muestra lo que faltó o llegó dañado, para decir quién lo paga"),
            Map.entry("Aclarar", "Abre lo que no llegó bien para decir quién lo paga"),
            Map.entry("Surtir", "Prepara el envío de mercancía del almacén a la tienda"),
            Map.entry("Surtir el camión", "Prepara la mercancía que el chofer lleva para vender"),
            Map.entry("Comprar", "No hay en el almacén: abre una compra con este producto"),
            Map.entry("Dejarlo pedido", "Lo que no mandas hoy sigue en «Lo que piden»"),
            Map.entry("Ya no hace falta", "Quita del pedido lo que no mandas"),
            Map.entry("Dejar de verificar", "Regresa a capturar sin comparar con el escáner"),
            Map.entry("Convertir un producto", "Pasa mercancía de un producto a otro, por ejemplo un queso entero a paquetes"),
            Map.entry("Armar", "Saca del almacén lo que lleva el paquete y mete el paquete ya armado"),
            Map.entry("Juntar", "Deja una sola forma de escribirlo en todos los productos"),
            Map.entry("Registrar abono", "Anota lo que la tienda pagó y baja lo que debe"),
            Map.entry("Cómo se le cobra", "Dice con qué ganancia se le surte a esta tienda"),
            Map.entry("Cambiar con Excel", "Cambia precios, mínimos y máximos de muchos productos a la vez"),
            Map.entry("Subir desde Excel", "Da de alta muchos productos de una vez con un archivo"),
            Map.entry("Bajar la lista", "Guarda un archivo de Excel con lo que hay ahora, para cambiarlo ahí"),
            Map.entry("Bajar la plantilla", "Guarda un archivo de Excel vacío con las columnas que hay que llenar"),
            Map.entry("Mínimos y máximos", "Dice cuánto debe tener la tienda: al llegar al mínimo pide sola"),
            Map.entry("Copiar de otra sucursal", "Pone aquí los mismos productos, mínimos y máximos de otra tienda"),
            Map.entry("Poner ganancia", "Pones un porcentaje y el sistema calcula el precio de venta"),
            Map.entry("Sueldo o comisión", "Compara cuánto pagarías con sueldo fijo y cuánto con comisión"),
            Map.entry("Anotar carga", "Anota la gasolina que se le puso a un camión"),
            Map.entry("Copiar enlace", "Copia la dirección para mandársela al chofer"),
            Map.entry("Publicar versión nueva", "Pone la app nueva para que los choferes la bajen"),
            Map.entry("Que salga así", "Acepta la diferencia: el camión puede salir con lo que contó"),
            Map.entry("Que la cuente otra vez", "Le pide al chofer que vuelva a contar antes de salir"),
            Map.entry("No dejar entrar", "Le cierra la entrada al sistema a esta persona por hoy"),
            Map.entry("Sacar del inventario", "Lo da de baja: cuenta como pérdida"),
            // La caja
            Map.entry("Exacto", "Pone que te pagaron justo lo de la venta, sin cambio"),
            Map.entry("Completar con tarjeta", "Pone en tarjeta lo que falta por pagar"),
            Map.entry("Vender en su turno", "Sigue con la caja que ya está abierta; lo que vendas cuenta en ese turno"),
            Map.entry("Hacer su corte", "Cierra el turno de esa persona contando su dinero"),
            Map.entry("Voy a regresar", "Sales y tu caja se queda abierta como está"),
            Map.entry("Empiezo sin cambio", "Abre la caja con $0 en el cajón"),
            Map.entry("Verificar con escáner", "Compara lo que escaneas con lo que mandó el almacén"),
            Map.entry("Llegó algo que no venía", "Anota un producto que llegó y no está en la lista"),
            Map.entry("Atajos", "Muestra las teclas que hacen lo mismo que los botones"),
            Map.entry("Guías", "Dices qué quieres hacer y te enseña paso a paso"));
}
