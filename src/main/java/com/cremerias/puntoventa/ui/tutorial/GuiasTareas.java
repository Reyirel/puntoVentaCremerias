package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;

import java.util.List;
import java.util.Set;

/**
 * Las guías por tarea («quiero cambiar un precio»): cada una lleva a la pantalla, señala el botón exacto y al final
 * dice en qué fijarse, con un ejemplo de todos los días. {@link GuiasPantallas} explica pantallas; aquí se
 * explican trabajos, que muchas veces pasan por varias.
 *
 * <p>Una guía que nombra un botón que no existe es peor que no tener guía: GuiasTareasTest revisa cada nombre.
 */
public final class GuiasTareas {

    /**
     * Un paso.
     *
     * @param ruta  a qué pantalla ir antes; null si sigue en la misma
     * @param senal qué se señala: el texto de un botón, «#id», «@tabla», uno u otro con «|», o null para explicarlo al centro
     */
    public record Paso(String ruta, String senal, String titulo, String texto) {
    }

    public record Tarea(String id, String icono, String titulo, String paraQue, Set<Rol> roles, List<Paso> pasos,
                        String ojo, String ejemplo) {
    }

    private static final Set<Rol> ADMIN = Set.of(Rol.ADMINISTRADOR);
    private static final Set<Rol> SUPERVISOR = Set.of(Rol.SUPERVISOR);
    /** Quienes tienen la caja enfrente. */
    private static final Set<Rol> CAJA = Set.of(Rol.SUPERVISOR, Rol.CAJERO);

    private GuiasTareas() {
    }

    private static Paso en(String ruta, String senal, String titulo, String texto) {
        return new Paso(ruta, senal, titulo, texto);
    }

    private static Paso y(String senal, String titulo, String texto) {
        return new Paso(null, senal, titulo, texto);
    }

    private static Tarea tarea(String id, String icono, String titulo, String paraQue, Set<Rol> roles, String ojo,
                               String ejemplo, Paso... pasos) {
        return new Tarea(id, icono, titulo, paraQue, roles, List.of(pasos), ojo, ejemplo);
    }

    private static final List<Tarea> TAREAS = List.of(
            // ---------------------------------------------------------------- en la caja
            tarea("cobrar", "mdi2c-cash-register", "Cobrar una venta",
                    "Pasar los productos, cobrar y dar el ticket.", CAJA,
                    "Si el cliente se arrepiente antes de pagar, F8 borra la venta. Si ya pagó, se cancela desde «Ventas» (F5) con un supervisor.",
                    "Llevan 3 leches y medio kilo de queso: escribes 3* y escaneas la leche; al agregar el queso te pregunta el peso.",
                    en("caja", "#campoBusqueda", "Agrega los productos", "Escanea el código o escribe el nombre y pulsa Enter. Para varias piezas iguales escribe 3* y escanea."),
                    y("#tablaCarrito", "Revisa la lista", "Con F2 cambias cuántos son. Si las piezas juntan una caja y sale más barato, el precio de caja se pone solo."),
                    y("#botonCobrar", "Cobra con F12", "Elige cómo paga: efectivo, tarjeta, transferencia o una mezcla. Si es efectivo, te dice el cambio."),
                    y("#accion-F3", "Si el cliente se espera", "F3 guarda su venta para atender a otra persona. F4 la recupera.")),
            tarea("cancelar", "mdi2k-keyboard-return", "Cancelar o devolver una venta",
                    "Cuando una venta salió mal o el cliente regresa algo.", CAJA,
                    "Siempre lo autoriza un supervisor. Si el producto ya no se puede vender, elige «No, se perdió»: así no regresa al inventario.",
                    "Cobraste dos veces la misma crema hace un minuto: cancela esa venta. Si regresan un yogur de ayer, usa «Devolución».",
                    en("caja", "#accion-F5", "Se cobró mal: «Ventas» (F5)", "Busca la venta por lo que llevó o por el total, elígela y pulsa «Cancelar venta». Se deshace completa y te pregunta si la mercancía regresa."),
                    y("#accion-F7", "Regresan algo: «Devolución» (F7)", "Escribe el número del final del ticket; si no lo trae, escanea lo que regresa. Elige qué regresa y por qué. La venta se queda; solo se devuelve eso."),
                    y("#accion-F8", "Todavía no pagan: «Cancelar» (F8)", "Borra lo que llevas capturado. No pide permiso porque todavía no se cobra nada.")),
            tarea("efectivo", "mdi2s-swap-horizontal", "Meter o sacar dinero de la caja",
                    "Para retiros, cambio o pagos con dinero del cajón.", CAJA,
                    "Todo lo que saques sin anotar va a salir como faltante en tu corte.",
                    "Llega el del hielo y le pagas $150 del cajón: F6, «Sacar», $150, y escribes para qué fue.",
                    en("caja", "#accion-F6", "Pulsa «Meter / sacar» (F6)", "Elige «Meter» si pones dinero, por ejemplo cambio, o «Sacar» si lo tomas."),
                    y("#accion-F6", "Di cuánto y para qué", "Escribe el monto y el concepto. Para sacar, un supervisor autoriza y queda anotado quién fue.")),
            tarea("pagar-almacen", "mdi2c-cash-clock", "Pagarle al almacén",
                    "Mandar a la sede principal lo que debe la tienda.", SUPERVISOR,
                    "Lo que debe la tienda no baja al mandarlo, sino cuando la sede lo recibe y lo confirma. Guarda tu comprobante.",
                    "La tienda debe $3,000 y mandas $2,000 con el chofer. Cuando la sede los tenga en la mano, la deuda queda en $1,000.",
                    en("caja", "#accion-F6", "Pulsa «Meter / sacar» (F6)", "Elige «Sacar» y, en el concepto, «Pago al almacén»."),
                    y("#accion-F6", "Mira cuánto deben", "Ahí mismo dice cuánto debe la tienda, qué mandaste sin confirmar y qué viene en camino. Escribe el monto y pulsa «Registrar».")),
            tarea("corte", "mdi2c-calculator-variant-outline", "Hacer el corte",
                    "Contar el dinero y cerrar el turno.", CAJA,
                    "No te dice cuánto debería haber: tú solo cuentas. La sede principal revisa si cuadra.",
                    "Cuentas 4 billetes de $500 y 10 de $100: escribes 4 y 10, y el total de $3,000 se suma solo.",
                    en("caja", "#accion-F9", "Pulsa «Corte» (F9)", "Hazlo al terminar tu turno, cuando ya no haya clientes."),
                    y("#accion-F9", "Cuenta todo el cajón", "Escribe cuántos billetes y monedas hay de cada uno, con todo y el dinero que tenías para dar cambio."),
                    y("#accion-F9", "Si pasó algo, escríbelo", "Hay un lugar para notas. Por ejemplo, que se pagó la luz con dinero del cajón.")),
            // ---------------------------------------------------------------- supervisor
            tarea("recibir", "mdi2t-truck-check-outline", "Recibir mercancía del almacén",
                    "Contar lo que trae el chofer y ponerlo a la venta.", SUPERVISOR,
                    "Hasta que confirmes, esa mercancía no se puede vender. Lo que no llegó o llegó dañado no se le cobra a la tienda al recibir.",
                    "Mandaron 24 yogures y llegaron 22, uno de ellos roto: escribes 21 y eliges «Las dos cosas».",
                    en("recepcion", "Recibir", "Busca el surtido", "Pulsa «Recibir» en el que llegó. Si no hay ninguno, todavía no te mandan nada."),
                    y("@tabla", "Cuenta cada producto", "Escribe cuánto llegó bien o pulsa «Llegó completo». También puedes escanearlo, o escribir su nombre arriba para no buscarlo en la lista."),
                    y("@tabla", "Si algo no está bien", "Marca si no llegó o llegó dañado. Si viene algo que no pediste, usa «Llegó algo que no venía» y apártalo. Puedes agregar fotos."),
                    y("@tabla", "Confirma", "Pulsa «Confirmar lo que llegó». Desde ese momento ya se puede vender y la sede se entera de lo que faltó.")),
            tarea("queda", "mdi2p-package-variant-closed", "Saber qué se está acabando",
                    "Ver cuánto queda y qué viene en camino.", SUPERVISOR,
                    "No tienes que pedir: lo que llega a su mínimo se le pide solo a la sede. Si algo no cuadra con el anaquel, avísale; ella lo corrige.",
                    "Quedan 2 cremas y dice «vienen 24 pzas»: ya las mandaron, pero no se venden hasta que las recibas.",
                    en("productos", "En su mínimo", "Lo que se está acabando", "Esta pestaña junta lo que ya llegó a su mínimo. La de «Agotados» es lo que ya no hay."),
                    y("Aún sin surtir|@tabla", "Lo que nunca ha llegado", "Son productos que tu tienda va a vender, pero el almacén todavía no te los manda por primera vez."),
                    y("@tabla", "Lo que viene en camino", "Debajo de lo que hay dice cuánto viene, si ya lo mandaron.")),
            // ---------------------------------------------------------------- administrador: mercancía
            tarea("empezar", "mdi2f-flag-checkered", "Empezar desde cero",
                    "El orden para que una tienda empiece a vender.", ADMIN,
                    "Lo que ya tienes no lo metas como compra: saldrían compras y deudas que no existen. Para eso está «Lo que ya tenía».",
                    "Abres con 40 productos en el anaquel: primero los das de alta, luego cargas cuántos hay y cuánto te costaron.",
                    en("sucursales", "Nueva sucursal", "1. Tu tienda", "Dala de alta con su nombre. Al tocarla en la lista te dice qué le falta para vender."),
                    en("usuarios", "Nuevo usuario", "2. Tu gente", "Crea a quien va a cobrar y a su supervisor, cada quien con su propia contraseña."),
                    en("productos", "Subir desde Excel", "3. Tus productos", "Uno por uno con «Nuevo producto», o muchos juntos desde Excel."),
                    en("precios", "Poner ganancia", "4. Tu ganancia", "Cuánto le sumas a lo que te costó. Con eso sale solo el precio de venta."),
                    en("almacen", "Lo que ya tenía", "5. Lo que ya tienes", "Carga la mercancía que ya hay en el almacén o en la tienda, con lo que costó. Si son muchos, con Excel. ¿Pusiste mal un dato? Vuelve a elegir ese producto y cámbialo."),
                    en("surtidos", "Nuevo surtido", "6. Manda mercancía", "Lo que está en el almacén se manda a la tienda. Cuando lo reciba, ya lo puede vender.")),
            tarea("producto", "mdi2p-package-variant-closed-plus", "Dar de alta un producto",
                    "Con su código, dónde se vende y sus reglas.", ADMIN,
                    "Un producto nuevo empieza en 0. Para que haya, regístralo en «Compras» y mándalo a la tienda.",
                    "El jamón pierde 20 gramos al rebanar cada kilo: enciende «Sujeto a merma» y escribe 20 en su presentación.",
                    en("productos", "Nuevo producto", "Pulsa «Nuevo producto»", "Escribe el nombre, su categoría y si se vende por pieza o por kilo."),
                    y("Nuevo producto", "Sus presentaciones", "Pieza, caja de 12, paquete… cada una con su código de barras. Sin código, el escáner no la encuentra."),
                    y("Nuevo producto", "Si es de temporada", "En «Más opciones» pon desde y hasta cuándo se vende. Al terminar se deshabilita solo; con «Se repite automáticamente» regresa cada año."),
                    y("Nuevo producto", "Si pierde peso o caduca", "También ahí: «Sujeto a merma» descuenta los gramos que se pierden al venderlo, y «Pedir siempre la fecha de caducidad» no deja comprarlo sin ella."),
                    y("Más acciones", "Dónde se vende", "En el menú ⋯ de su renglón, «¿Dónde se vende?»: marca las tiendas, con su mínimo y su máximo.")),
            tarea("compra", "mdi2c-cart-arrow-down", "Registrar una compra",
                    "Meter al almacén lo que trajo el proveedor.", ADMIN,
                    "Revisa el costo antes de guardar: de ahí salen el precio de venta y tu ganancia.",
                    "Compras 10 cajas y te regalan 1: escribes 10 y pones 1 en «De regalo». Entran 11 y cada una te sale más barata.",
                    en("compras", "Nueva compra", "Pulsa «Nueva compra»", "Elige al proveedor y escribe el número de su nota. Si te dio su factura en XML, «Leer factura» llena todo."),
                    y("Nueva compra", "Lo que llegó", "Escanea cada producto y escribe cuántos y a qué costo. Debajo de cada uno puedes «Anotar caducidad»."),
                    y("@tabla", "Si te equivocaste", "En el menú ⋯ de su renglón, «Corregir» la abre ya llena: cambias lo que está mal y guardas. Solo mientras todo siga en el almacén."),
                    y("Proveedores", "Tus proveedores", "En esta pestaña están sus datos."),
                    y("Quién vende más barato", "Compara antes de comprar", "Lo último que te cobró cada proveedor por el mismo producto.")),
            tarea("surtir", "mdi2t-truck-delivery-outline", "Mandar mercancía a una tienda",
                    "Sacarla del almacén y que la tienda la reciba.", ADMIN,
                    "De contado también queda como deuda al recibir, hasta que confirmes el pago en «Lo que deben». Lo que va en camino todavía no se cobra.",
                    "Mandas 24 cremas. La tienda ve «vienen 24 pzas» y ya no las vuelve a pedir, pero las vende hasta que las reciba.",
                    en("surtidos", "Nuevo surtido", "Pulsa «Nuevo surtido»", "Elige la tienda o la ruta. «Agregar lo que le falta» lo llena con lo que está en su mínimo."),
                    y("Nuevo surtido", "Revisa la carga", "Escanea lo que subes al camión. «Verificar la carga con escáner» te dice si falta o sobra algo."),
                    y("Nuevo surtido", "De contado o a crédito", "«De contado» es que paga al recibir; «Crédito», que paga después. Anota también quién lo prepara y quién lo lleva."),
                    y("@tabla", "Mira si ya llegó", "Mientras diga «Por recibir», la tienda no lo ha contado. En su menú ⋯ está el QR y «Corregir…», por si mandaste algo mal.")),
            tarea("entre-tiendas", "mdi2s-swap-horizontal", "Mandar de una tienda a otra",
                    "Cuando a una le sobra y a otra le falta.", ADMIN,
                    "La que recibe lo confirma en «Recepción», igual que un surtido. Hasta entonces no lo puede vender.",
                    "Al Centro le sobran 12 yogures y en Norte ya no hay: los mandas directo, sin que pasen por el almacén.",
                    en("sobra", "Mandar|@tabla", "Mira qué conviene mandar", "Aquí sale lo que pasa del máximo de una tienda y a cuál le hace falta. «Mandar…» abre el envío ya lleno."),
                    en("surtidos", "De tienda a tienda", "O escógelo tú", "Elige de cuál sale, a cuál llega y qué se manda. Al terminar pulsa «Mandar»."),
                    y("De tienda a tienda", "Si también se pasa la deuda", "Con «Pasar también lo que se debe», a la que manda se le descuenta de su deuda y a la que recibe se le carga.")),
            tarea("no-llego", "mdi2a-alert-circle-outline", "Aclarar lo que no llegó bien",
                    "Cuando la tienda recibe de menos, dañado o de más.", ADMIN,
                    "Al recibir no se le cobra a la tienda lo que faltó. Solo lo paga si tú enciendes «Que lo pague la tienda».",
                    "Faltaron 2 quesos y aparecen en el refrigerador: eliges «Regresó al almacén» y vuelven a tu inventario.",
                    en("surtidos", "Lo que no llegó bien", "Ábrelo aquí", "Este botón solo sale cuando una tienda anotó algo. Si no lo ves, no hay nada que aclarar."),
                    y("Lo que no llegó bien", "Decide qué pasó", "Pulsa «Aclarar»: si apareció, regresa al almacén; si se perdió, baja tu ganancia; si en la tienda contaron mal, «Sí llegó» y entra a su inventario."),
                    en("no-cuadro", "@tabla", "Fíjate si se repite", "Aquí ves con quién pasa más: quién lo preparó, quién lo llevó y a qué tienda.")),
            tarea("piden", "mdi2c-clipboard-list-outline", "Atender lo que piden las tiendas",
                    "Las tiendas piden solas lo que llega a su mínimo.", ADMIN,
                    "Rechazar no es para siempre: si el producto sigue en su mínimo, más adelante se vuelve a pedir.",
                    "Hay 10 cremas y dos tiendas piden 10 cada una: te dice cuánto le toca a cada quien para que ninguna se quede sin nada.",
                    en("ordenes", "Surtir|@tabla", "Pulsa «Surtir…»", "Abre el envío ya lleno. Si no hay en el almacén, el botón dice «Comprar…»."),
                    y("@tabla", "Si no alcanza", "En «En el almacén» dice cuánto hay y cuánto le toca a cada tienda. Si mandas menos, te pregunta si lo demás se queda pedido o ya no hace falta."),
                    y("Atendidos", "Lo que ya se resolvió", "Lo surtido y lo rechazado, con quién lo hizo.")),
            // ---------------------------------------------------------------- administrador: precios y tiendas
            tarea("precio", "mdi2t-tag-outline", "Cambiar un precio",
                    "En una tienda, en todas o a muchos productos.", ADMIN,
                    "El cambio vale desde la siguiente venta, también para lo que ya estaba en la tienda. Te avisa si queda abajo de lo que costó.",
                    "Cuesta $20 y quieres ganar 30 %: el precio queda en $26 en todas las tiendas.",
                    en("precios", "Poner ganancia", "Para todos: tu ganancia", "Pon un porcentaje a todo, a una categoría o a un producto. El precio se calcula solo."),
                    en("productos-sucursal#precios", "@tabla", "Solo en una tienda", "Toca el producto y pulsa «Cambiar precio…». Escribe por qué cambia: queda anotado."),
                    y("Cambiar con Excel", "Muchos juntos", "Con Excel cambias muchos a la vez. Tiene su propia guía: «Cambiar mucho con Excel».")),
            tarea("excel", "mdi2m-microsoft-excel", "Cambiar mucho con Excel",
                    "Precios, mínimos y máximos en un solo archivo.", ADMIN,
                    "Si alguien cambió algo después de que bajaste la lista, te avisa y no lo encima: baja la lista otra vez. Lo que se vende por kilo lleva mínimo y máximo en kilos.",
                    "Para que el queso tenga mínimo de 6 kilos escribe 6; medio kilo es 0.5.",
                    en("productos-sucursal", "Cambiar con Excel", "Pulsa «Cambiar con Excel»", "Baja la lista: sale cada producto de cada tienda, con lo que tiene ahora."),
                    y("Cambiar con Excel", "Escribe solo lo nuevo", "Llena «Precio nuevo», «Mínimo nuevo» o «Máximo nuevo». Lo que dejes vacío no se toca. No cambies las columnas «de ahora»."),
                    y("Cambiar con Excel", "Súbela y revisa", "Antes de guardar ves qué va a cambiar y qué está mal. Si algo está mal, corrígelo en el mismo archivo y vuelve a subirlo."),
                    y("@tabla", "Lo que aún no llega", "Si la tienda todavía no recibe ese producto, su precio se pone al surtirlo, no con Excel.")),
            tarea("minimos", "mdi2a-arrow-expand-vertical", "Poner mínimos y máximos",
                    "Para que cada tienda pida sola lo que le falta.", ADMIN,
                    "Con el máximo en 0 no se pide solo. Si dos computadoras sin internet cambian lo mismo, se queda lo último que llegue.",
                    "Mínimo 5 y máximo 20: cuando queden 5, se piden 15. Si ya vienen 15 en camino, no se piden otra vez.",
                    en("productos-sucursal", "Agregar productos a una tienda", "Una tienda nueva", "Marca lo que va a vender y escribe sus números. «Copiar de otra sucursal» te ahorra capturar todo."),
                    en("productos-sucursal#limites", "@tabla", "Cambiar los que ya tiene", "Escribe los nuevos aquí mismo y pulsa «Guardar cambios». Lo que va por kilo se escribe en kilos: 13 son 13 kilos y 0.5 es medio kilo.")),
            tarea("estados", "mdi2i-information-outline", "Entender qué dice cada producto",
                    "Qué significa cada letrero en las tiendas.", ADMIN,
                    "Que diga «Viene en camino» no quiere decir que ya se pueda vender: falta que la tienda lo reciba.",
                    "La tienda tiene 3 cremas y abajo dice «vienen 24 pzas»: puede vender 3 hoy y tendrá 27 cuando reciba.",
                    en("productos-sucursal#existencias", "@tabla", "Nunca le ha llegado", "«Aún sin surtir»: la tienda lo va a vender, pero no se le ha mandado. «Viene en camino»: ya salió y no lo ha recibido."),
                    y("@tabla", "Ya se está acabando", "«En mínimo»: queda poco. «Ya lo pidió»: falta que lo surtas. «Agotado»: ya no hay."),
                    y("@tabla", "Todo bien", "«Con existencia»: tiene más que su mínimo. No hay que hacer nada.")),
            tarea("promocion", "mdi2t-tag-heart-outline", "Poner una promoción",
                    "Bajar un precio por unos días.", ADMIN,
                    "Al terminar, el precio normal regresa solo. No tienes que acordarte.",
                    "Yogur 20 % menos de viernes a domingo: el lunes la caja ya lo cobra normal.",
                    en("precios#promociones", "Promociones", "Abre «Promociones»", "Ahí ves las que están activas, las que faltan por empezar y cuánto se ha vendido con cada una."),
                    y("Nueva promoción", "Pulsa «Nueva promoción»", "Elige el producto, cuánto menos, cuántos días dura y en qué tienda. Después pulsa «Poner promoción».")),
            tarea("caducidad", "mdi2c-calendar-clock", "Que nada se eche a perder",
                    "Ver qué va a caducar y venderlo a tiempo.", ADMIN,
                    "Solo te puede avisar de lo que tiene fecha. Revisa «Sin fecha» de vez en cuando.",
                    "12 cremas vencen en 5 días y una tienda casi no vende: mándalas a la que más vende, o ponles promoción.",
                    en("caducidades", "@tabla", "Lo que está por caducar", "Dice qué, cuánto y en qué lugar. El Inicio también te avisa 7 días antes."),
                    y("Sin fecha", "Lo que no tiene fecha", "Toca un renglón para ponerle la suya."),
                    y("Sacar del inventario|@tabla", "Lo que ya caducó", "«Sacar del inventario» lo descuenta y lo deja anotado como caducidad.")),
            tarea("temporada", "mdi2c-calendar-range", "Decidir qué hacer con lo que sobró",
                    "Cuando termina la temporada o una tienda tiene de más.", ADMIN,
                    "«Dar de baja» cuenta como pérdida y baja tu ganancia. Queda anotado en «Ajustes de inventario» como producto dañado.",
                    "Quedaron 8 roscas el 7 de enero: véndelas hasta el 10, o dalas de baja si ya no sirven.",
                    en("sobra#temporada", "Vender unos días más|@tabla", "Vender unos días más", "Pones hasta qué día y se puede volver a vender. Si está abajo de su mínimo, la tienda puede volver a pedirlo."),
                    y("Regresar al almacén|@tabla", "Regresar al almacén", "Sale de la tienda y vuelve a tu inventario, para otra tienda o para la siguiente temporada."),
                    y("Dar de baja|@tabla", "Dar de baja", "Para lo que ya no sirve. Se descuenta del inventario."),
                    en("sobra#maximo", "Mandar|@tabla", "Si a una le sobra y a otra no", "«Mandar…» pasa lo que está arriba del máximo a la tienda que lo necesita.")),
            tarea("contar", "mdi2c-clipboard-check-outline", "Contar y corregir el inventario",
                    "Cuando lo que hay no es lo que dice el sistema.", ADMIN,
                    "Solo la sede corrige existencias. Si una tienda ve algo raro, te avisa y tú lo arreglas.",
                    "El sistema dice 10 y hay 8: escribes 8 y las 2 que faltan quedan anotadas con su motivo.",
                    en("ajustes", "Qué contar hoy", "Cuenta pocos cada día", "Te da diez productos por lugar. Escribe cuánto hay, escanéalo o imprime la hoja para quien cuenta."),
                    y("Nuevo ajuste", "Corregir uno", "Elige el producto, el motivo y cuánto. Si te equivocas, «Deshacer» en su renglón lo deja como estaba."),
                    en("productos", "Más acciones", "¿A dónde se fue?", "En el menú ⋯ del producto, «Su historia» enseña cada entrada y cada salida.")),
            tarea("paquete", "mdi2p-package-variant", "Armar un paquete",
                    "Una despensa o una charola con varios productos.", ADMIN,
                    "Si armaste de más, en el menú ⋯ de su renglón está «Desarmar lo último que armaste». Solo mientras no hayas mandado ninguno.",
                    "Una despensa lleva 2 leches y 1 queso. Si armas 10, salen del almacén 20 leches y 10 quesos y entran 10 despensas.",
                    en("paquetes", "Nuevo paquete", "Di qué lleva", "Ponle nombre y agrega lo que lleva uno solo. Lo que pesa se suma solo; si ya lo tenías como producto, elígelo."),
                    y("Armar|@tabla", "Ármalo", "En su renglón, «Armar» y cuántos. Te dice para cuántos alcanza con lo que hay en el almacén."),
                    en("surtidos", "Nuevo surtido", "Mándalo a la tienda", "Se surte y se cobra como cualquier otro producto.")),
            tarea("proveedor", "mdi2k-keyboard-return", "Devolverle algo al proveedor",
                    "Cuando lo que trajo salió mal.", ADMIN,
                    "Solo se puede devolver lo que todavía está en el almacén. Lo que ya está en una tienda, primero regrésalo.",
                    "De 20 cremas, 3 llegaron abiertas: buscas esa compra, devuelves 3 y quedan 17 en el almacén.",
                    en("compras", "@tabla", "Busca la compra", "Toca la compra donde vino. En su detalle, o en el menú ⋯ de su renglón, está «Devolver al proveedor»."),
                    y("@tabla", "Di qué regresa", "Escribe cuánto regresa y por qué. Si te equivocas, en «Devoluciones a proveedor» está «Deshacer».")),
            tarea("regresar", "mdi2k-keyboard-return", "Regresar mercancía al almacén",
                    "Lo que una tienda le devuelve a la sede.", ADMIN,
                    "Lo dañado o caducado sale de la tienda, pero no vuelve al almacén.",
                    "Regresan 5 quesos buenos que no se vendieron: suben a tu almacén y, si lo enciendes, se le descuentan de lo que debe.",
                    en("devoluciones", "Devolución de sucursal", "Pulsa «Devolución de sucursal»", "Elige la tienda, agrega lo que regresa y di si viene bien."),
                    y("Devolución de sucursal", "Si se le descuenta", "Con «Descontarle a la sucursal lo que devuelve», lo que debe la tienda baja por ese valor. Lo verás en su cuenta.")),
            // ---------------------------------------------------------------- administrador: dinero
            tarea("cobrar-tienda", "mdi2c-cash-check", "Cobrarle a una tienda",
                    "Ver cuánto debe y anotar lo que paga.", ADMIN,
                    "Confirma con «Ya lo recibí» solo cuando tengas el dinero en la mano. Si llegó menos, ahí mismo escribes cuánto.",
                    "Debe una nota de $1,000 de hace 20 días y otra de $500 de ayer. Si paga $1,200, se paga la vieja y $200 de la nueva.",
                    en("credito", "@tabla", "Cuánto debe cada una", "Toca una tienda para ver su cuenta. Solo se cobra lo que ya recibió bien."),
                    y("Notas pendientes", "Qué falta pagar", "«Notas pendientes» enseña cada surtido sin pagar y cuántos días lleva. Cada pago se va primero a la más vieja."),
                    y("Registrar abono", "Anota lo que pagó", "Escribe cuánto pagó, por ejemplo por transferencia. Si pagó con dinero de su caja, sale arriba con «Ya lo recibí».")),
            tarea("sueldos", "mdi2a-account-cash-outline", "Pagar sueldos y comisiones",
                    "La semana de cada quien y lo que se ganó de más.", ADMIN,
                    "Lo que marcas como pagado ya no cambia. Para corregirlo, primero pulsa «Quitar pagado».",
                    "Alguien vendió $10,000 y ganó comisión, pero luego cancelaron $1,000: la comisión se calcula sobre $9,000.",
                    en("nomina", "Capturar la semana", "La semana", "Sale cada empleado con su último sueldo y los días que vino. Cambia lo que haga falta y guarda."),
                    en("comisiones#ganadas", "Comisiones ganadas", "Las comisiones", "Elige las fechas y toca una para ver de qué ventas salió. Lo cancelado y lo devuelto ya no cuenta."),
                    y("Marcar todo pagado|@tabla", "Cuando ya pagaste", "Queda fijo aunque después cambies la meta. Una comisión ya pagada no se borra: si ya no la vas a dar, ponle fecha en «Hasta».")),
            tarea("gasto", "mdi2c-cash-minus", "Anotar un gasto",
                    "La renta, la luz o una reparación.", ADMIN,
                    "Los sueldos van en «Nómina». El flete que ya anotaste al surtir no lo pongas otra vez aquí: se restaría dos veces.",
                    "Pagas $1,200 de luz del Centro: eliges esa tienda, escribes el gasto y su ganancia del mes baja $1,200.",
                    en("gastos", "Nuevo gasto", "Pulsa «Nuevo gasto»", "Escribe qué se pagó, cuánto, cuándo y de qué sucursal fue."),
                    y("Fijos del mes pasado|Nuevo gasto", "Lo que se paga cada mes", "«Fijos del mes pasado» anota de una vez la renta y lo demás que se repite.")),
            tarea("ticket", "mdi2r-receipt-text-outline", "Encontrar una venta",
                    "Para ver su ticket o volver a imprimirlo.", ADMIN,
                    "La venta de una tienda se cancela o se devuelve en su caja, con un supervisor. Aquí solo se consulta.",
                    "Preguntan por un cobro de ayer: eliges «Ayer», escribes el final del folio y abres su ticket.",
                    en("ventas", "Elegir el periodo", "Elige cuándo fue", "Empieza en «Hoy». Ahí mismo eliges otro día y la sucursal."),
                    y("Ver ticket|@tabla", "Abre su ticket", "Busca por folio, por cajero o por forma de pago. «Ver ticket» lo abre y lo puedes volver a imprimir."),
                    en("rutas", "Jornadas", "Si la vendió un chofer", "Escribe el folio en el buscador y pulsa Enter. Si fue un error, desde ahí la cancelas y la mercancía regresa al camión.")),
            tarea("ganancia", "mdi2c-chart-line", "Saber cuánto gané",
                    "Lo que queda después de pagar todo.", ADMIN,
                    "Si no anotas gastos y sueldos, va a parecer que ganaste más de lo que de verdad te queda.",
                    "Vendiste $100,000, la mercancía costó $70,000 y pagaste $20,000 de renta y sueldos: te quedan $10,000.",
                    en("indicadores", "Lo que te queda|@tabla", "Lo que te queda", "La venta, menos lo que costó, los gastos, los sueldos, las comisiones pagadas y lo que se perdió."),
                    en("quien-gana", "@tabla", "Quién lo ganó", "Cuánto es del almacén, de cada tienda y de cada ruta."),
                    en("comparar", "@tabla", "Mejor o peor que antes", "Contra el mes pasado o el año pasado, en dinero y en kilos."),
                    en("cierre", "@tabla", "Si va a alcanzar", "Calcula cómo va a terminar el mes si se sigue vendiendo igual.")),
            tarea("cortes", "mdi2c-calculator-variant-outline", "Revisar los cortes",
                    "Ver si a alguna caja le faltó dinero.", ADMIN,
                    "La tienda no ve cuánto debía haber: solo cuenta. Por eso la revisión es tuya.",
                    "Debía haber $5,000 y contaron $4,850: sale un faltante de $150. Revisa si hubo un pago sin anotar.",
                    en("cortes", "Cajas abiertas", "Las que siguen abiertas", "Si una quedó abierta desde otro día, «Hacer corte» la cierra desde aquí."),
                    y("Cortes realizados", "Los que ya se hicieron", "Elige la tienda y el día. En rojo, lo que faltó."),
                    y("@tabla", "Mira el detalle", "El botón del renglón abre el corte con sus ventas, entradas y retiros.")),
            // ---------------------------------------------------------------- administrador: gente, camiones, sistema
            tarea("persona", "mdi2a-account-plus-outline", "Dar de alta a una persona",
                    "Con su puesto, su contraseña y su horario.", ADMIN,
                    "«Dar acceso» deja entrar una sola vez. Si va a trabajar otro día a esa hora, cámbiale el horario.",
                    "Alguien cubre un turno el domingo y no le toca: le das acceso y entra ese día; el siguiente domingo no podrá.",
                    en("usuarios", "Nuevo usuario", "Pulsa «Nuevo usuario»", "Elige si va a estar en una caja o en un camión y llena sus datos."),
                    y("@tabla", "Su horario", "Con «Horario», en su renglón, solo entra en esas horas. Sin horario entra a cualquier hora, pero no se sabe si llegó tarde."),
                    en("avisos", "Dar acceso|#por-hacer", "Si quiso entrar fuera de su hora", "En el Inicio decides: «Dar acceso» o «No dejar entrar». Si dices que no, hoy ya no entra."),
                    en("asistencia", "@tabla", "Quién llegó tarde o faltó", "Se llena solo con la hora en que cada quien entra al sistema.")),
            tarea("vacaciones", "mdi2c-calendar-star", "Dar un día libre o vacaciones",
                    "Para que no le cuente como falta, o trabaje otras horas ese día.", ADMIN,
                    "Es para quien tiene horario. Quien no tiene puede entrar cualquier día y no se le cuentan faltas.",
                    "Ana sale de vacaciones del 5 al 10: eliges «No trabaja», esas fechas y escribes «Vacaciones». El 11 entra a su hora de siempre.",
                    en("usuarios", "@tabla", "Busca a la persona", "En el menú ⋯ de su renglón elige «Días especiales…»."),
                    y("@tabla", "Elige los días", "«No trabaja» o «Trabaja otras horas», desde qué día, hasta qué día y por qué. Si es festivo, marca también a los demás de su sucursal."),
                    en("asistencia", "@tabla", "Revisa que quedó", "Toca a la persona: esos días dicen «No le tocaba» y no cuentan como falta.")),
            tarea("camion", "mdi2t-truck-outline", "Preparar un camión",
                    "Ruta, chofer, carga y salida.", ADMIN,
                    "Si algo no le cuadra al chofer, no puede salir hasta que le contestes. En lo que va por kilo no importan hasta 20 gramos.",
                    "Le mandaste 5 kilos y contó 4: te sale «Contestar». Si está bien, elige «Que salga así»; si no, «Que la cuente otra vez».",
                    en("rutas", "Rutas", "La ruta y su camión", "En «Rutas» y «Vehículos» los das de alta. Arriba te dice qué falta para que salga el primero."),
                    en("distribuidores", "Agregar chofer", "El chofer", "Con su nombre, su ruta y su PIN. Al terminar sale su usuario: con los dos entra en el teléfono."),
                    en("surtidos", "Nuevo surtido", "Su carga", "Se la mandas con un surtido, igual que a una tienda, eligiendo la ruta."),
                    en("rutas", "Entregas", "Si no le cuadra", "El chofer cuenta en su teléfono lo de vender y lo de las tiendas. Si algo falta, aquí te sale «Contestar».")),
            // ---------------------------------------------------------------- para todos
            tarea("sin-internet", "mdi2w-wifi-off", "Trabajar sin internet",
                    "Se vende igual; lo guardado se manda después.", Set.of(Rol.values()),
                    "Una computadora nueva sí necesita internet la primera vez.",
                    "Se va el internet a mediodía y vuelve a las 6: esas ventas llegan solas a la sede en cuanto regresa.",
                    y(".indicador-conexion", "Aquí ves cómo está", "Una nube con palomita quiere decir que todo ya se mandó. Tócalo para ver qué falta."),
                    y(null, "Sigue trabajando", "Se vende, se cobra y se hace el corte normal. No apagues la computadora mientras se está mandando lo pendiente."),
                    y(null, "Cuidado con las últimas piezas", "Si dos cajas sin internet venden las mismas últimas piezas, al volver sale un aviso para contar ese producto.")),
            tarea("version", "mdi2a-arrow-up-circle-outline", "Poner una versión nueva",
                    "Que todas las computadoras tengan la misma.", ADMIN,
                    "Ponla en todas las computadoras el mismo día. Si una se queda con la vieja, puede no entender lo que mandan las demás.",
                    "Son tres tiendas: al cerrar, se instala en las tres, y en la mañana todas dicen el mismo número de versión.",
                    en("cajas", "Sin actualizar", "Cuáles faltan", "Aquí ves qué cajas tienen todavía una versión anterior."),
                    y(null, "Sabrás cuando haya una", "Abajo, junto al número de versión, sale un aviso. Pídele a quien instala el sistema que la ponga: no se instala sola.")),
            tarea("no-sale", "mdi2l-lifebuoy", "Si algo no sale",
                    "Lo que más pasa y cómo se arregla.", Set.of(Rol.values()),
                    "Si pides ayuda, di qué estabas haciendo, qué letrero salió y el número de versión de abajo.",
                    "No te deja cobrar: mira si tu turno está abierto y si la lista tiene productos.",
                    y(null, "El escáner no encuentra un producto", "Búscalo por su nombre. Si aparece, le falta su código de barras: avisa a la sede para que se lo ponga."),
                    y(null, "Dice que no hay y sí hay", "Puede ser que falte recibir un surtido. Si no es eso, la sede tiene que contarlo y corregirlo."),
                    y(null, "No imprime", "Revisa que la impresora esté prendida y con papel. La venta ya quedó guardada: el ticket se vuelve a imprimir desde las ventas."),
                    y(".indicador-conexion", "No llega lo de otra tienda", "Mira la conexión aquí. Si dice que no hay internet, llegará solo cuando vuelva.")));

    /** Las que le tocan a un puesto, en el orden en que se trabaja. */
    public static List<Tarea> para(Rol rol) {
        return TAREAS.stream().filter(t -> t.roles().contains(rol)).toList();
    }

    static List<Tarea> todas() {
        return TAREAS;
    }
}
