package com.cremerias.puntoventa.ui.tutorial;

import java.util.List;
import java.util.Map;

/**
 * Lo que dice la guía de cada pantalla: para qué sirve, el trabajo de principio a fin (flujo) y qué
 * hace cada parte. Escrito para alguien que nunca ha usado el sistema: frases cortas, sin términos
 * técnicos y con el nombre exacto de cada botón.
 *
 * <p>La clave es la de la opción del menú; las del supervisor llevan el prefijo {@code sup.} porque
 * sus pantallas muestran solo su sucursal y tienen otros botones.
 */
public final class GuiasPantallas {

    /** Una etapa del trabajo, en el diagrama de la primera página. */
    public record Etapa(String icono, String texto) {
    }

    /** Un paso de la explicación: una parte de la pantalla o un botón. */
    public record Punto(String icono, String titulo, String texto) {
    }

    public record Guia(String pantalla, String paraQue, List<Etapa> flujo, List<Punto> puntos) {
    }

    private GuiasPantallas() {
    }

    /** La guía de una pantalla, o {@code null} si no tiene. */
    public static Guia de(String clave) {
        return clave == null ? null : GUIAS.get(clave);
    }

    /** Todas las claves con guía (para pruebas). */
    public static java.util.Set<String> claves() {
        return GUIAS.keySet();
    }

    private static Etapa e(String icono, String texto) {
        return new Etapa(icono, texto);
    }

    private static Punto p(String icono, String titulo, String texto) {
        return new Punto(icono, titulo, texto);
    }

    // ------------------------------------------------------------------ caja (cajero y supervisor)

    private static final Guia CAJA = new Guia("Caja",
            "Aquí se cobra. Cada venta es: agregar los productos, cobrar y entregar el ticket. "
                    + "Todo se hace con el lector de códigos y unas cuantas teclas, sin necesidad del ratón.",
            List.of(e("mdi2l-login", "Entras y dices con cuánto cambio empiezas"),
                    e("mdi2b-barcode-scan", "Escanea cada producto"),
                    e("mdi2c-cash-register", "Cobra con F12"),
                    e("mdi2r-receipt", "Entrega el ticket"),
                    e("mdi2c-calculator-variant-outline", "Al final haz tu corte (F9)")),
            List.of(
                    p("mdi2l-login", "Tu turno se abre solo",
                            "Al entrar (o con tu primera venta, si eres supervisor) tu turno se abre solo y te pregunta con cuánto "
                                    + "dinero para dar cambio empiezas. Todo lo que cobres queda a tu nombre hasta tu corte."),
                    p("mdi2b-barcode-scan", "Agrega los productos",
                            "Escanea el código de barras y el producto se agrega solo. Si no tiene código, escribe "
                                    + "su nombre en el buscador (F1), elígelo con las flechas ↑ ↓ y pulsa Enter. "
                                    + "Con el buscador vacío salen los más vendidos."),
                    p("mdi2n-numeric", "¿Cuántos? Cambia la cantidad",
                            "Para cobrar varios iguales, escanéalo varias veces o pulsa F2 y escribe la cantidad. "
                                    + "Lo de granel (queso, crema) pide el peso: 0.250 o 250 es un cuarto de kilo. Supr quita el renglón elegido."),
                    p("mdi2p-package-variant-closed", "El precio de caja se pone solo",
                            "Si juntas las piezas de una caja completa (por ejemplo 12 leches), el sistema cobra el "
                                    + "precio de caja, que es más barato, y lo marca en verde. No tienes que hacer nada."),
                    p("mdi2c-cash-register", "Cobra con F12",
                            "Pulsa F12 (o el botón «Cobrar»), elige cómo paga el cliente y escribe con cuánto paga. "
                                    + "El sistema te dice cuánto cambio dar. Si quieren ticket, pulsa «Imprimir ticket»."),
                    p("mdi2p-pause-circle-outline", "Si el cliente se espera: F3 y F4",
                            "F3 guarda la venta en espera para atender a otro cliente. F4 la recupera para terminarla."),
                    p("mdi2k-keyboard-outline", "Los demás botones y sus teclas",
                            "F5: busca una venta por lo que llevó o su total, para reimprimirla o cancelarla (pide autorización). F6: "
                                    + "meter o sacar efectivo, o pagarle a un proveedor. F7: devolución, con el número del ticket. F8: quita la "
                                    + "venta sin cobrar."),
                    p("mdi2c-calculator-variant-outline", "Al terminar: tu corte (F9)",
                            "Cuenta todo el efectivo del cajón y escríbelo. Si pasó algo, anótalo ahí mismo. Con eso se "
                                    + "cierra tu turno, y la sede principal revisa que cuadre.")));

    // ------------------------------------------------------------------ administrador

    private static final Map<String, Guia> GUIAS = Map.ofEntries(
            Map.entry("caja", CAJA),
            Map.entry("sup.caja", CAJA),

            Map.entry("avisos", new Guia("Inicio",
                    "Es lo primero que ves: lo que está pendiente, con su número, y lo que haces todos "
                            + "los días. Revísalo al empezar el día.",
                    List.of(e("mdi2f-format-list-checks", "Mira «Por hacer»"),
                            e("mdi2g-gesture-tap", "Toca la tarjeta"),
                            e("mdi2c-check-circle-outline", "Resuélvelo allá"),
                            e("mdi2h-home-outline", "Vuelve al Inicio")),
                    List.of(
                            p("mdi2f-flag-checkered", "«Primeros pasos»",
                                    "Mientras falte algo para empezar a vender, arriba sale qué hacer y en "
                                            + "qué orden: sucursales, personal, productos, compra y surtido. Cada "
                                            + "paso tiene su botón y se palomea solo."),
                            p("mdi2f-format-list-checks", "«Por hacer»",
                                    "Va en grupos: primero lo urgente, luego lo que se arregla en un momento y "
                                            + "lo que se captura con la nota en la mano. Toca una tarjeta y te lleva "
                                            + "a resolverlo; empieza por «Empieza aquí»."),
                            p("mdi2b-bell-cog-outline", "«Elegir avisos»",
                                    "Junto a «Por hacer»: apaga los que no te sirvan, como los productos sin código. Lo urgente siempre avisa. "
                                            + "El botón dice cuántos están apagados."),
                            p("mdi2c-cash-lock", "Cajas sin su corte",
                              "Si una caja sigue abierta desde otro día, sale en «Atiende primero». Toca «Ver cuáles» y pulsa «Hacer corte» en esa caja."),
                            p("mdi2c-content-save-alert-outline", "Cajas sin respaldo",
                              "Cada caja guarda una copia al día. Si lleva 3 días sin poder, sale aquí. Toca «Ver qué hacer»: dice cuál es y por qué."),
                            p("mdi2c-cloud-alert", "Cambios que no han podido entrar",
                              "Algo de otra computadora lleva más de un día sin entrar aquí. No se perdió. Toca «Ver cuáles»: dice qué es y qué hacer."),
                            p("mdi2b-barcode-scan", "Productos sin código o sin categoría",
                                    "Se completan ahí mismo, uno tras otro: escaneas el código (o eliges la "
                                            + "categoría), Enter, y aparece el siguiente. «Saltar este» lo deja para "
                                            + "otro momento."),
                            p("mdi2a-account-lock-outline", "Alguien no pudo entrar",
                                    "Un empleado quiso entrar fuera de su horario. Si está bien que trabaje, "
                                            + "pulsa «Dar acceso»: podrá entrar una vez. Si no, «No dejar entrar»: hoy ya no entra y "
                                            + "mañana entra a su hora."),
                            p("mdi2t-tag-off-outline", "Productos sin venta",
                                    "«Ver cuáles» te enseña los que llevan días sin venderse. «Cambiar cuándo "
                                            + "avisar» pone cuántos días esperar en cada sucursal."),
                            p("mdi2g-gesture-tap-button", "«Lo de todos los días»",
                                    "Abajo están los botones de lo que más se hace: nueva compra, nuevo "
                                            + "surtido, nuevo producto, ventas de hoy y cortes de caja."),
                            p("mdi2c-clipboard-list-outline", "«Qué pedir»",
                                    "Compara lo que se vende con lo que queda y te dice qué se va a acabar, "
                                            + "junto por proveedor. Cambia lo que quieras y pulsa «Copiar pedido» "
                                            + "para pegarlo en WhatsApp."),
                            p("mdi2c-clipboard-text-outline", "«Resumen del día»",
                                    "Cuánto vendió cada sucursal y si cuadró su caja, ya escrito para mandarlo."),
                            p("mdi2r-refresh", "Se actualiza solo",
                                    "No hace falta salir y volver a entrar: lo de otras cajas llega solo en "
                                            + "unos segundos.")))),

            Map.entry("productos", new Guia("Productos",
                    "Aquí está el catálogo: todos los productos que maneja el negocio. Se dan de alta una "
                            + "sola vez y sirven para todas las sucursales.",
                    List.of(e("mdi2p-plus-circle-outline", "Pulsa «Nuevo producto»"),
                            e("mdi2f-form-textbox", "Di qué es y cómo se vende"),
                            e("mdi2s-storefront-outline", "Elige en qué sucursales se vende"),
                            e("mdi2c-cart-arrow-down", "Cómpralo para tener existencias"),
                            e("mdi2t-truck-delivery-outline", "Súrtelo a tus sucursales")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Dar de alta un producto",
                                    "Pulsa «Nuevo producto». Escribe el nombre (por ejemplo «Leche entera "
                                            + "1 L»), elige su categoría y si se vende por pieza o por kilo."),
                            p("mdi2b-barcode", "Presentaciones y código de barras",
                                    "Cada forma de venderlo es una presentación: la pieza, la caja de 12, "
                                            + "el paquete de 6. Ponle a cada una su código de barras. Si la caja ya no trae lo "
                                            + "mismo, quítale «Activa» y agrega otra."),
                            p("mdi2s-storefront-outline", "«¿Dónde se vende?»",
                                    "Di en qué sucursales se vende, con su mínimo y su máximo. Lo cambias en el menú ⋯ de "
                                            + "su renglón. Si desmarcas una, deja de venderlo; lo que le quede sigue "
                                            + "en su inventario."),
                            p("mdi2t-tag-text-outline", "Etiquetas de precio",
                                    "En el menú ⋯ del producto, «Imprimir etiqueta de precio». Para varias a "
                                            + "la vez, usa «Marcar varios» y luego «Etiquetas»."),
                            p("mdi2c-calendar-clock", "Etiqueta «Con su caducidad y su lote»",
                                    "Enciéndelo al imprimir: sale una etiqueta por cada entrada que queda en la tienda, con su precio y su fecha. "
                                            + "Lo que no tiene fecha sale sin ella."),
                            p("mdi2m-microsoft-excel", "Muchos de una vez: «Subir desde Excel»",
                                    "Baja la plantilla, escribe un producto por renglón y súbela. Antes de crear algo te dice "
                                            + "cuántos son nuevos y qué falta corregir."),
                            p("mdi2c-content-copy", "Muchos parecidos: «Duplicar»",
                                    "Para otro sabor o tamaño, abre el menú ⋯ de uno parecido y elige "
                                            + "«Duplicar»: solo cambias el nombre y los códigos. «Crear y agregar "
                                            + "otro» guarda y empieza el siguiente."),
                            p("mdi2m-magnify", "Buscar y editar",
                                    "Escribe o escanea en el buscador para encontrarlo. «Editar» cambia "
                                            + "sus datos. Si escaneas uno que no existe, aparece «Nuevo producto» "
                                            + "con el código ya puesto."),
                            p("mdi2c-checkbox-multiple-marked-outline", "Cambiar varios de un jalón",
                                    "Pulsa «Marcar varios», palomea los que quieras y arriba elige «Categoría» "
                                            + "o «Marca» para ponerles la misma a todos. Si te equivocas, pulsa "
                                            + "«Deshacer» en el aviso."),
                            p("mdi2c-calendar-range", "De temporada, o si pierde peso",
                                    "Al editarlo, en «Más opciones». De temporada: di desde y hasta cuándo: se vende, se pide y se deshabilita solo. Antes de que empiece ya lo puedes comprar y surtir. «Sujeto a merma» descuenta los gramos que se pierden cada vez que se vende."),
                            p("mdi2h-history", "«Su historia»",
                                    "En el menú ⋯ de un producto, «Su historia» enseña todo lo que entró y "
                                            + "salió (compras, surtidos, ventas, ajustes), con cuánto había antes "
                                            + "y después."),
                            p("mdi2p-pause-circle-outline", "Ya no lo vendes: «Deshabilitar»",
                              "Lo que ya se compró o vendió no se borra: se deshabilita y conserva su historia. Lo que quede en las tiendas se puede contar y regresar al almacén."),
                            p("mdi2i-information-outline", "Dar de alta no le pone mercancía",
                                    "El producto nace en 0: regístralo en Compras y luego súrtelo a tus "
                                            + "sucursales. Su precio sale solo de tu ganancia («Ganancias y promociones»).")))),

            Map.entry("precios", new Guia("Ganancias y promociones",
                    "Aquí decides cuánto ganas. Pones un porcentaje sobre el costo y el sistema calcula "
                            + "solo el precio de venta de cada producto.",
                    List.of(e("mdi2c-cart-arrow-down", "Compras a un costo"),
                            e("mdi2p-percent-outline", "Se le suma tu ganancia"),
                            e("mdi2c-currency-usd", "Sale el precio de venta"),
                            e("mdi2s-storefront-outline", "Llega a las cajas al surtir")),
                    List.of(
                            p("mdi2p-percent-outline", "La ganancia",
                                    "Es el porcentaje que se le suma al costo. Ejemplo: si un producto "
                                            + "cuesta $20 y la ganancia es 30 %, se vende en $26."),
                            p("mdi2s-sitemap-outline", "Tres tipos de cliente, cada uno con su ganancia",
                                    "«Público en sucursal» es el precio al cliente en la caja. «Bodega a "
                                            + "cremerías» y «Ruta de la Sierra» son lo que se le cobra a una "
                                            + "sucursal o a una ruta por lo que le surtes."),
                            p("mdi2p-plus-circle-outline", "«Poner ganancia»",
                                    "Pone la ganancia de todos los productos, de una categoría o de uno "
                                            + "solo; en todas las sucursales o en una, y desde la fecha que digas."),
                            p("mdi2p-package-variant-closed", "«Mayoreo»",
                                    "Para cobrar más barato cuando compran mucho: en esa pestaña, «Nuevo precio de "
                                            + "mayoreo» pide desde cuándo aplica, el precio y hasta qué fecha."),
                            p("mdi2c-cash-multiple", "«Por cantidad» o «Por importe»",
                                    "Por cantidad: desde 6 piezas. Por importe: desde $500 de ese producto, a precio normal. "
                                            + "Puedes poner los dos: la caja cobra el que salga más barato, nunca los dos."),
                            p("mdi2t-tag-heart-outline", "«Promociones»",
                                    "Baja el precio de un producto por unos días. La caja lo cobra sola y al terminar vuelve "
                                            + "a su precio normal."),
                            p("mdi2f-format-list-bulleted", "«Lista de precios»",
                                    "Los precios de hoy, producto por producto. «Ganancia de este producto» "
                                            + "le da otro porcentaje solo a ese.")))),

            Map.entry("almacen", new Guia("Inventario del almacén",
                    "Aquí ves cuánta mercancía hay en el almacén y cuánto vale. Cada compra entra por separado, "
                            + "con su costo y su fecha.",
                    List.of(e("mdi2c-cart-arrow-down", "Entra una compra"),
                            e("mdi2l-layers-outline", "Se guarda con su fecha"),
                            e("mdi2t-truck-delivery-outline", "Al surtir sale el más viejo"),
                            e("mdi2w-warehouse", "Aquí ves lo que queda")),
                    List.of(
                            p("mdi2w-warehouse", "Cuánto hay de cada producto",
                                    "La tabla muestra cuánto hay y lo que costó. Arriba, las pestañas «Con existencia» "
                                            + "y «Agotados» dicen cuántos hay de cada uno. Busca un producto escribiendo "
                                            + "su nombre o escaneándolo."),
                            p("mdi2p-package-down", "«Lo que ya tenía»",
                                    "Carga lo que ya había en el almacén o en una tienda, con lo que costó. No cuenta como "
                                            + "compra ni deuda. ¿Lo pusiste mal? Elige otra vez ese producto y cámbialo."),
                            p("mdi2m-microsoft-excel", "¿Son muchos? Con Excel",
                                    "En «Lo que ya tenía», elige dónde está y pulsa «Bajar la lista». Escribe cuánto hay y lo que "
                                            + "costó en lo amarillo, y súbela con «Subir mi archivo». La revisas antes de guardar."),
                            p("mdi2l-layers-outline", "«Ver entradas»",
                                    "Muestra cada compra por separado, con su costo y la fecha en que llegó. Al surtir "
                                            + "siempre sale primero lo más antiguo, para que nada se eche a perder."),
                            p("mdi2c-cart-arrow-down", "«Nueva compra»",
                                    "Atajo para registrar mercancía que llegó del proveedor. Es lo mismo que en Compras."),
                            p("mdi2c-clipboard-edit-outline", "«Ajustar»",
                                    "Si contaste y no coincide, corrige la existencia con su motivo (faltante, sobrante, "
                                            + "dañado…). Está en el menú ⋯ de su renglón y queda en Ajustes de inventario.")))),

            Map.entry("compras", new Guia("Compras",
                    "Aquí registras la mercancía que llega de los proveedores. Al registrarla entra al almacén "
                            + "y su costo sirve para calcular los precios.",
                    List.of(e("mdi2t-truck-outline", "Llega el proveedor"),
                            e("mdi2p-plus-circle-outline", "Pulsa «Nueva compra»"),
                            e("mdi2b-barcode-scan", "Escanea lo que llegó y su costo"),
                            e("mdi2c-check-circle-outline", "Registra"),
                            e("mdi2w-warehouse", "Entra al almacén")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Registrar una compra",
                                    "Pulsa «Nueva compra», elige el proveedor y escribe el número de su nota o factura."),
                            p("mdi2b-barcode-scan", "Agregar lo que llegó",
                                    "Escanea o busca cada producto y escribe cuántos llegaron y a qué costo. Si viene en "
                                            + "caja, elige la presentación «Caja» y el sistema cuenta las piezas."),
                            p("mdi2f-file-document-outline", "«Leer factura» lo escribe por ti",
                                    "Si el proveedor te manda su factura en XML, elígela y se ponen solos los productos, "
                                            + "cuánto llegó y a qué costo. También puedes repetir lo de su última compra."),
                            p("mdi2g-gift-outline", "Mercancía de regalo",
                                    "Si el proveedor te regaló piezas, da clic en «De regalo» y escríbelas. Entran al "
                                            + "almacén y lo que pagaste se reparte entre todo lo que llegó."),
                            p("mdi2c-cash-check", "«Pagos en caja»",
                              "Lo que las tiendas le pagaron a un proveedor con dinero de la caja, y si ya está registrada esa compra."),
                            p("mdi2s-scale-balance", "«Quién vende más barato»",
                              "Compara lo último que te cobró cada proveedor por el mismo producto, contando lo que te regaló."),
                            p("mdi2k-keyboard-return", "«Devolver al proveedor»",
                                    "Si algo llegó mal, regístralo aquí: sale del almacén y queda anotado con su motivo. Si fue por error, «Deshacer» en su renglón.")))),

            Map.entry("ajustes", new Guia("Ajustes de inventario",
                    "Aquí corriges las existencias cuando lo que hay no coincide con el sistema: lo que se "
                            + "echó a perder, se rompió o sobró. Cada ajuste queda registrado con su motivo.",
                    List.of(e("mdi2c-clipboard-search-outline", "Cuentas la mercancía"),
                            e("mdi2s-scale-unbalanced", "No coincide"),
                            e("mdi2c-clipboard-edit-outline", "Haces un ajuste con su motivo"),
                            e("mdi2c-check-circle-outline", "La existencia queda correcta")),
                    List.of(
                            p("mdi2c-clipboard-edit-outline", "«Nuevo ajuste»",
                                    "Elige el producto, el motivo (faltante, sobrante, caducado, dañado…) y cuánto. Antes "
                                            + "de guardar te dice en cuánto queda la existencia. Si te equivocas, «Deshacer» en su renglón."),
                            p("mdi2c-clipboard-check-outline", "«Qué contar hoy»",
                                    "Te da diez productos por lugar: los que más se venden, los que no cuadraron y los que "
                                            + "llevan tiempo sin contarse. Escribe cuánto hay o escanéalo; también "
                                            + "puedes contar otros, o imprimir la hoja para quien cuenta."),
                            p("mdi2s-swap-horizontal", "Convertir productos",
                                    "Cuando un producto se convierte en otro (por ejemplo un queso en bloque que se "
                                            + "rebana), registra cuánto sale de uno y cuánto entra del otro. Si te "
                                            + "equivocas, «Deshacer» en su renglón."),
                            p("mdi2a-alert-outline", "Si algo se vendió de más",
                                    "Pasa cuando dos cajas sin internet venden las mismas últimas piezas. Sale un aviso "
                                            + "arriba que dice qué producto contar: pulsa «Contar» y escribe lo que hay.")))),

            Map.entry("surtidos", new Guia("Surtir sucursales",
                    "Aquí mandas mercancía del almacén a las tiendas y a los camiones. Es el corazón del trabajo "
                            + "diario del almacén.",
                    List.of(e("mdi2p-plus-circle-outline", "«Nuevo surtido» y eliges la sucursal"),
                            e("mdi2b-barcode-scan", "Escaneas lo que se carga"),
                            e("mdi2c-check-circle-outline", "Surtir"),
                            e("mdi2q-qrcode", "El chofer lleva el QR"),
                            e("mdi2s-storefront-outline", "La sucursal lo recibe")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Armar el surtido",
                                    "Pulsa «Nuevo surtido» y elige a qué sucursal o ruta va. Escanea cada producto que "
                                            + "subes al camión; una caja de 12 suma 12 y «3*código» suma 3."),
                            p("mdi2s-swap-horizontal", "«De tienda a tienda»",
                                    "Si a una le sobra y a otra le falta, se manda directo. La que recibe lo confirma igual "
                                            + "que un surtido."),
                            p("mdi2a-arrow-collapse-down", "Atajo: lo que está en su mínimo",
                                    "«Agregar lo que le falta» (sale si la sucursal tiene productos en su mínimo) llena el surtido. "
                                            + "Si no tiene mínimos, «Ver lo que hay para mandarle» pone lo del almacén: solo escribe cuánto; "
                                            + "lo que dejes sin cantidad no se manda."),
                            p("mdi2c-clipboard-check-outline", "Revisa la carga",
                                    "«Verificar la carga con escáner» te dice qué está completo y qué falta antes de "
                                            + "mandarlo. Así no se va nada de más ni de menos."),
                            p("mdi2t-trending-up", "Si subió el costo",
                                    "El renglón te dice cuánto sería con tu ganancia. «Usar ese precio» lo pone; si no lo "
                                            + "tocas, se queda el de antes."),
                            p("mdi2q-qrcode", "Surtir y el QR para el chofer",
                                    "Al pulsar «Surtir» sale el ticket y un código QR que el chofer escanea con su "
                                            + "teléfono. Si se te pasó, búscalo aquí: está en el menú ⋯ de su renglón."),
                            p("mdi2c-cash", "«De contado» o «Crédito»",
                                    "De contado es que paga al recibir; a crédito, después. De las dos formas queda en «Lo que deben» desde que lo recibe hasta que confirmas su pago."),
                            p("mdi2t-tag-edit-outline", "Cobrarle otro precio a la tienda",
                              "Toca los precios del renglón y llena «Lo que le cobras a la tienda». Vale solo en ese surtido; el siguiente vuelve a lo de siempre. Te pide el motivo."),
                            p("mdi2g-gas-station-outline", "El costo del envío",
                              "Al surtir, en «Más opciones», puedes anotar la gasolina o el flete. Se suma a lo que costó la mercancía, no a lo que debe la tienda. No lo anotes también en Gastos."),
                            p("mdi2s-storefront-outline", "La sucursal lo recibe",
                                    "Mientras no lo reciben, dice «Por recibir». Si llegó algo de menos o dañado, o de más, "
                                            + "aparece en «Lo que no llegó bien» (el botón sale solo cuando hay algo) para que decidas."),
                            p("mdi2a-account-switch-outline", "Quién lo preparó y quién lo llevó",
                                    "Se anota al surtir, abajo de los productos. Si se te pasó, está en el menú ⋯ del surtido. "
                                            + "Al tocar un surtido también ves las fotos que tomó la tienda.")))),

            Map.entry("ordenes", new Guia("Lo que piden",
                    "Cuando un producto llega a su mínimo en una sucursal, el sistema pide solo lo que le "
                            + "falta. Aquí llegan esos pedidos y tú decides qué se manda.",
                    List.of(e("mdi2a-arrow-collapse-down", "Un producto llega a su mínimo"),
                            e("mdi2c-clipboard-list-outline", "Se hace su pedido"),
                            e("mdi2c-check-decagram-outline", "Tú decides cuánto se manda"),
                            e("mdi2t-truck-delivery-outline", "Se surte")),
                    List.of(
                            p("mdi2c-clipboard-list-outline", "Cada pedido",
                                    "Dice qué sucursal y qué producto, cuánto le quedaba, cuánto pide "
                                            + "para llegar a su máximo y cuánto hay en el almacén. Nada sale hasta "
                                            + "que tú lo surtes."),
                            p("mdi2t-truck-delivery-outline", "«Surtir…»",
                                    "Abre el surtido de ese pedido ya lleno; puedes cambiar la cantidad. "
                                            + "Si no hay en el almacén, el botón dice «Comprar…»: primero se compra "
                                            + "y después se surte."),
                            p("mdi2c-call-split", "Si no alcanza para todas",
                              "En «En el almacén» sale cuánto le toca a cada tienda, según lo que pidió. Si le mandas menos, te pregunta por lo que falta: «Dejarlo pedido» o «Ya no hace falta», con su motivo."),
                            p("mdi2c-check-all", "Si ya no le falta",
                                    "El pedido se quita solo de la lista cuando la tienda ya tiene suficiente, y vuelve si baja "
                                            + "a su mínimo. Lo caducado no cuenta: no se puede vender."),
                            p("mdi2m-monitor-multiple", "Si lo surten en dos computadoras",
                                    "La primera se queda con el pedido y la otra avisa, para no mandarlo dos veces. Sin "
                                            + "internet no se puede saber: te pregunta antes de seguir."),
                            p("mdi2p-playlist-check", "Todo lo que pide una sucursal",
                                    "Cuando una sucursal pide varios productos, arriba de la lista sale "
                                            + "un botón con su nombre para surtirle todo de una vez."),
                            p("mdi2c-close-circle-outline", "Rechazar",
                                    "La ✕ roja lo cierra sin surtir y pide el motivo; si el producto "
                                            + "sigue en su mínimo, más adelante se vuelve a pedir. Si hoy no conviene, "
                                            + "déjalo pendiente."),
                            p("mdi2h-history", "«Atendidos»",
                                    "Los pedidos que ya se surtieron o se rechazaron, con quién lo hizo y "
                                            + "cuándo.")))),

            Map.entry("sucursales", new Guia("Sucursales",
                    "Aquí están tus tiendas y qué le falta a cada una para empezar a vender. Los camiones "
                            + "se dan de alta en Rutas y camiones.",
                    List.of(e("mdi2p-plus-circle-outline", "«Nueva sucursal»"),
                            e("mdi2a-account-plus-outline", "Das de alta a su personal"),
                            e("mdi2p-playlist-plus", "Le asignas sus productos"),
                            e("mdi2t-truck-delivery-outline", "La surtes"),
                            e("mdi2c-cash-register", "Ya puede vender")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Dar de alta una tienda",
                                    "Pulsa «Nueva sucursal» y escribe su nombre: el código corto se pone "
                                            + "solo y lo puedes cambiar. La dirección y el teléfono son opcionales."),
                            p("mdi2f-flag-checkered", "«Para vender»",
                                    "Esta columna dice qué le falta a cada una: su personal, sus "
                                            + "productos o su surtido. Toca la sucursal para ver sus pasos, cada "
                                            + "uno con su botón."),
                            p("mdi2s-sitemap-outline", "«Cómo se le cobra»",
                                    "Con qué ganancia se le cobra a la sucursal lo que le surtes. No cambia "
                                            + "el precio que paga el cliente en la caja."),
                            p("mdi2p-pencil-outline", "Editar o dar de baja",
                                    "«Editar» (el lápiz) cambia sus datos. Si una sucursal cierra, usa "
                                            + "«Deshabilitar»: deja de vender y su historial se conserva.")))),

            Map.entry("productos-sucursal", new Guia("Productos por sucursal",
                    "Aquí dices qué vende cada sucursal y ves cuánto tiene, con qué mínimo y máximo, a "
                            + "qué precio y cuánto ha vendido.",
                    List.of(e("mdi2p-playlist-plus", "Pulsa «Agregar productos a una tienda»"),
                            e("mdi2s-storefront-outline", "Eliges la sucursal"),
                            e("mdi2c-checkbox-marked-outline", "Marcas lo que va a vender"),
                            e("mdi2t-tune-vertical", "Le pones su mínimo y su máximo")),
                    List.of(
                            p("mdi2p-playlist-plus", "«Agregar productos a una tienda»",
                                    "Elige la sucursal y marca lo que va a vender, con su mínimo y su "
                                            + "máximo. «Copiar de otra sucursal» trae los de una tienda parecida, "
                                            + "para no capturar todo otra vez."),
                            p("mdi2v-view-list", "Cuatro vistas de la misma lista",
                                    "«Existencias» dice cuánto tiene cada una; en «Mínimos y máximos» los "
                                            + "cambias; «Precio y ganancia» y «Qué se vende más» dicen a cuánto y "
                                            + "qué tanto se vende."),
                            p("mdi2m-microsoft-excel", "Muchos de una vez: «Cambiar con Excel»",
                                    "Baja la lista, escribe solo los precios, mínimos o máximos nuevos y súbela. Lo vacío no "
                                            + "se toca, y antes de guardar ves qué va a cambiar."),
                            p("mdi2t-tag-outline", "Cambiar un precio",
                                    "Toca el producto y pulsa «Cambiar precio…». La caja lo cobra desde la "
                                            + "siguiente venta, también en lo que ya tenía. Te pide por qué cambió y queda anotado."),
                            p("mdi2m-magnify", "Busca y filtra",
                                    "Escribe o escanea un producto, o elige una sucursal o un estado "
                                            + "(agotados, en su mínimo, sin surtir…). Toca un renglón para ver su "
                                            + "detalle."),
                            p("mdi2i-information-outline", "Qué dice cada letrero",
                                    "«Aún sin surtir»: nunca le ha llegado. «Viene en camino»: ya salió, pero no se vende hasta que lo reciba. «Ya lo pidió»: falta que lo surtas. «En mínimo»: queda poco. «Agotado»: no hay."),
                            p("mdi2i-information-outline", "Las existencias se mueven solas",
                                    "Suben cuando la tienda recibe y bajan con cada venta; lo que viene en camino sale aparte. Si algo no "
                                            + "cuadra con lo que hay en el anaquel, corrígelo en Ajustes de "
                                            + "inventario.")))),

            Map.entry("limites", new Guia("Mínimos y máximos",
                    "Aquí decides cuánto debe tener cada sucursal de cada producto. Al llegar al mínimo, "
                            + "la sucursal pide sola lo que le falta para llegar al máximo.",
                    List.of(e("mdi2t-tune-vertical", "Pones mínimo y máximo"),
                            e("mdi2c-cart-minus", "La sucursal vende"),
                            e("mdi2a-arrow-collapse-down", "Llega al mínimo"),
                            e("mdi2c-clipboard-list-outline", "Se pide solo lo que falta")),
                    List.of(
                            p("mdi2t-tune-vertical", "Escribe los números",
                                    "Elige la sucursal y escribe el mínimo y el máximo de cada producto. "
                                            + "Ejemplo: mínimo 5 y máximo 20: al quedar 5 se piden 15. Lo que se "
                                            + "vende por kilo va en kilos: 13 son 13 kilos y 0.5 es medio kilo."),
                            p("mdi2n-numeric-0-circle-outline", "Máximo en 0",
                                    "Con el máximo en 0 el producto se vende igual, pero no se pide solo "
                                            + "en esa sucursal."),
                            p("mdi2c-content-copy", "«Copiar de otra sucursal…»",
                                    "Para no capturar todo otra vez, copia los mínimos y máximos de una "
                                            + "sucursal parecida y luego ajusta lo que cambie."),
                            p("mdi2c-content-save-outline", "Nada cambia hasta que guardas",
                                    "Al escribir sale una barra abajo con lo que llevas cambiado: "
                                            + "«Guardar cambios» lo aplica y «Descartar» lo deja como estaba. Si otra persona cambió lo mismo, te pregunta.")))),

            Map.entry("devoluciones", new Guia("Devoluciones",
                    "Aquí registras lo que una sucursal le regresa al almacén y ves lo que los clientes "
                            + "regresaron en las cajas.",
                    List.of(e("mdi2s-storefront-outline", "Una sucursal regresa mercancía"),
                            e("mdi2k-keyboard-return", "«Devolución de sucursal»"),
                            e("mdi2w-warehouse", "Lo bueno vuelve al almacén")),
                    List.of(
                            p("mdi2k-keyboard-return", "«Devolución de sucursal»",
                                    "Elige la sucursal, agrega lo que regresa y di si viene en buen "
                                            + "estado. Lo bueno vuelve al almacén; lo dañado o caducado solo sale "
                                            + "de la sucursal. Si te equivocas con algo bueno, «Deshacer»."),
                            p("mdi2c-cash-minus", "«Descontarle a la sucursal lo que devuelve»",
                                    "Enciéndelo al registrar la devolución si esa mercancía ya no la va a pagar: baja lo que debe la tienda."),
                            p("mdi2a-account-outline", "Las de clientes se hacen en la caja",
                                    "Con el botón «Devolución» (F7) y el ticket del cliente. Aquí "
                                            + "aparecen con su folio, quién la hizo y por qué."),
                            p("mdi2c-calendar-range", "Filtra por fecha",
                                    "Usa el botón de fechas para ver un día, una semana o un mes.")))),

            Map.entry("rutas", new Guia("Rutas y camiones",
                    "Aquí ves lo que hacen los camiones que venden en la calle: qué vendió cada uno, si hizo su chequeo, "
                            + "si entregó el dinero y qué pedidos lleva a las sucursales. También das de alta rutas y camiones.",
                    List.of(e("mdi2t-truck-outline", "El chofer sale con el teléfono"),
                            e("mdi2c-cellphone-arrow-down", "Vende y sube todo"),
                            e("mdi2r-receipt-text-outline", "Aquí ves su día"),
                            e("mdi2c-cash-check", "Revisas que entregue el dinero")),
                    List.of(
                            p("mdi2f-flag-checkered", "Para que salga tu primer camión",
                                    "Lo que sigue para empezar, con su botón. En cuanto lo haces sale el siguiente; "
                                            + "cuando todo está listo, desaparece."),
                            p("mdi2r-receipt-text-outline", "«Jornadas»",
                                    "Cada camión que salió: cuánto vendió, su chequeo y si entregó todo el efectivo. Pulsa el ojo "
                                            + "de una jornada para ver sus ventas, la merma y el chequeo. Una merma que apuntó por error se "
                                            + "deshace ahí."),
                            p("mdi2m-magnify", "El buscador",
                                    "Escribe una ruta o un chofer, o escanea el folio del ticket del camión (o escríbelo y pulsa "
                                            + "Enter) para encontrar esa venta. Ahí mismo la "
                                            + "puedes cancelar si fue un error: la mercancía regresa al camión."),
                            p("mdi2a-alert-outline", "Envíos con error",
                                    "Si un teléfono mandó algo que la nube no pudo registrar, aparece aquí con qué hacer. "
                                            + "Corrige lo que dice y pulsa «Reintentar»."),
                            p("mdi2s-storefront-outline", "«Entregas»",
                                    "Lo que va a cada sucursal y lo que cada camión lleva para vender. Si al chofer no le "
                                            + "cuadra (hasta 20 g no cuentan), no sale hasta que pulses «Contestar». Si no lo pudo "
                                            + "entregar y ya lo trajo, pulsa «Ya regresó»."),
                            p("mdi2m-map-marker-path", "«Rutas»",
                                    "Da de alta cada ruta con su prefijo de folios y su camión. Con el celular de su renglón "
                                            + "le pones correo y contraseña a la app, o das de baja un teléfono perdido."),
                            p("mdi2t-truck-outline", "«Vehículos»",
                                    "Cada camión con sus placas y kilometraje, y cuándo fue su último chequeo."),
                            p("mdi2g-gas-station-outline", "«Gasolina»",
                                    "Anota cada carga: kilometraje, litros y cuánto se pagó. Te dice cuántos kilómetros da "
                                            + "cada camión por litro."),
                            p("mdi2c-clipboard-check-outline", "«Chequeo»",
                                    "Lo que el chofer revisa cada mañana (frenos, llantas…). Puedes impedir que salga si un "
                                            + "punto crítico está mal."),
                            p("mdi2s-shield-key-outline", "Tu contraseña",
                                    "Para cambiar algo te pide tu contraseña una sola vez; mientras no cierres el sistema ya no "
                                            + "la vuelve a pedir.")))),
            Map.entry("distribuidores", new Guia("Choferes",
                    "Aquí das de alta a quienes usan el teléfono del camión: choferes y almacenistas, cada uno "
                            + "con su usuario y su PIN de 4 números.",
                    List.of(e("mdi2a-account-plus-outline", "Lo agregas aquí con su PIN"),
                            e("mdi2c-cellphone", "Aparece en el teléfono"),
                            e("mdi2l-lock-open-outline", "Escribe su usuario y su PIN")),
                    List.of(
                            p("mdi2a-account-plus-outline", "«Agregar chofer»",
                                    "Escribe su nombre (o elige a alguien que ya trabaja aquí), di si es chofer "
                                            + "o almacén, en qué ruta trabaja y su PIN. Al terminar salen su usuario y su PIN: dáselos."),
                            p("mdi2a-account-hard-hat-outline", "Chofer o almacén",
                                    "El chofer vende y entrega. El almacenista firma "
                                            + "la carga de la mañana y el cierre."),
                            p("mdi2p-pencil-outline", "Cambiar rol, ruta o PIN",
                                    "Pulsa el lápiz. Si dejas el PIN vacío, conserva el que tenía."),
                            p("mdi2a-account-remove-outline", "Dar de baja",
                                    "En el menú ⋯ de la persona. Ya no podrá entrar al teléfono; no se borra nada.")))),
            Map.entry("descargas", new Guia("App del teléfono",
                    "Aquí está la app del teléfono del camión. El chofer escanea el código con su teléfono y la instala.",
                    List.of(e("mdi2c-cloud-upload-outline", "Se publica la app"),
                            e("mdi2q-qrcode", "El chofer escanea el código"),
                            e("mdi2c-cellphone-check", "La instala y entra")),
                    List.of(
                            p("mdi2q-qrcode", "El código QR",
                                    "Escanéalo con la cámara del teléfono del camión: se descarga la app. También puedes "
                                            + "«Copiar enlace» y mandarlo por WhatsApp."),
                            p("mdi2c-cloud-upload-outline", "«Publicar versión nueva»",
                                    "Cuando haya una versión nueva de la app, elige el archivo .apk, escribe su número de "
                                            + "versión y publícala. Los teléfonos la toman al actualizarse.")))),
            Map.entry("cajas", new Guia("Estado de las cajas",
                    "Aquí ves si todas las computadoras de las tiendas están funcionando y conectadas. Cada una "
                            + "avisa cada minuto.",
                    List.of(e("mdi2m-monitor", "Cada caja avisa"),
                            e("mdi2c-cloud-check-outline", "Llega a la nube"),
                            e("mdi2m-monitor-dashboard", "Aquí ves su estado")),
                    List.of(
                            p("mdi2c-circle-slice-8", "En línea",
                                    "La caja está conectada y al día. Todo bien."),
                            p("mdi2l-lan-disconnect", "Desconectada",
                                    "No ha avisado en un rato: puede estar apagada o sin internet. Sigue vendiendo y sube "
                                            + "todo cuando se conecte."),
                            p("mdi2c-cloud-upload-outline", "Con cambios por subir",
                                    "Tiene ventas o cambios por subir. Si el número no baja, revisa su internet."),
                            p("mdi2a-arrow-up-circle-outline", "Al poner una versión nueva",
                                    "Instálala en todas las computadoras el mismo día, para que todas se entiendan."),
                            p("mdi2u-update", "Sin actualizar",
                                    "Tiene una versión vieja del sistema. Conviene instalarle la nueva."),
                            p("mdi2m-monitor-off", "Se perdió o ya no se usa",
                                    "En los tres puntos de su renglón, «Quitar esta computadora»: ya no podrá ver ni mandar nada.")))),

            Map.entry("credito", new Guia("Lo que deben",
                    "Cuando surtes a una tienda, la tienda le queda debiendo al almacén. Aquí ves "
                            + "cuánto debe cada una y registras lo que paga.",
                    List.of(e("mdi2t-truck-delivery-outline", "Surtes a la tienda"),
                            e("mdi2c-credit-card-clock-outline", "La recibe y sube su saldo"),
                            e("mdi2c-cash-plus", "La tienda paga"),
                            e("mdi2c-check-circle-outline", "Registras el abono")),
                    List.of(
                            p("mdi2c-credit-card-clock-outline", "El saldo",
                                    "Es lo que cada sucursal debe por la mercancía que ya recibió bien, a crédito o de contado. Lo que va en camino se le "
                                            + "cobra cuando la recibe."),
                            p("mdi2c-cash-clock", "«Ya lo recibí»",
                                    "Si la tienda pagó con dinero de su caja, aparece arriba. Cuando lo tengas en la mano, "
                                            + "púlsalo y escribe cuánto llegó: su saldo baja solo."),
                            p("mdi2c-cash-plus", "«Registrar abono»",
                                    "Si pagó de otra forma, como transferencia, elige la sucursal y escribe cuánto. Con «La mitad» o «Liquidar todo» se "
                                            + "llena solo."),
                            p("mdi2c-cash-remove", "Si anotaste mal un abono",
                                    "Pulsa «Quitar» en ese abono y di por qué: la tienda vuelve a deber ese dinero y ya lo puedes "
                                            + "anotar bien. Quedan los dos renglones, con quién lo quitó."),
                            p("mdi2f-file-document-outline", "«Notas pendientes»",
                                    "Cada surtido sin pagar y cuántos días lleva. Lo que paga la tienda se va primero a la nota más vieja. Lo que mandaste «De contado» también sale aquí hasta que confirmes el pago."),
                            p("mdi2h-history", "Sus movimientos",
                                    "Toca una sucursal para ver cada surtido, abono y nota de crédito. Con «PDF» sacas su "
                                            + "cuenta para imprimirla o mandársela; con «Excel», para hacer cuentas.")))),

            Map.entry("gastos", new Guia("Gastos",
                    "Aquí anotas lo que se paga en cada sucursal: renta, luz, transporte. Los sueldos van en «Nómina». Se "
                            + "restan de las ganancias para saber cuánto se ganó de verdad.",
                    List.of(e("mdi2c-cash-minus", "Pagas algo"),
                            e("mdi2p-plus-circle-outline", "«Nuevo gasto»"),
                            e("mdi2f-form-textbox", "Qué se pagó y cuánto"),
                            e("mdi2c-chart-line", "Se resta de la ganancia")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Anotar un gasto",
                                    "Elige arriba la sucursal y el mes. Pulsa «Nuevo gasto» y escribe qué se pagó, cuánto y "
                                            + "cuándo."),
                            p("mdi2r-repeat", "Fijo o variable",
                                    "Fijo es lo que se paga siempre (renta); variable, lo que cambia (una reparación). Se pone solo según el concepto."),
                            p("mdi2p-playlist-plus", "Varios seguidos",
                                    "«Registrar y agregar otro» guarda y deja el formulario listo para el siguiente.")))),

            Map.entry("ventas", new Guia("Ventas",
                    "Aquí están todas las ventas de las cajas, con su ticket. Sirve para encontrar una venta, "
                            + "volver a ver su ticket y revisar las cancelaciones.",
                    List.of(e("mdi2c-calendar-range", "Eliges las fechas"),
                            e("mdi2m-magnify", "Buscas la venta"),
                            e("mdi2r-receipt", "Ves su ticket")),
                    List.of(
                            p("mdi2c-calendar-range", "Elige las fechas y la sucursal",
                                    "Empieza en «Hoy». Toca ese botón para ver Ayer, Últimos 7 días, Este mes… o «Otras "
                                            + "fechas» para elegir el día que quieras. Junto eliges una sucursal o todas."),
                            p("mdi2m-magnify", "Busca una venta",
                                    "Escribe el folio del ticket, el nombre del cajero o la forma de pago."),
                            p("mdi2c-close-circle-outline", "«Solo canceladas»",
                                    "Muestra solo las ventas que se cancelaron, para revisar quién lo hizo y por qué."),
                            p("mdi2t-trending-down", "«Con pérdida»",
                                    "Las ventas donde se cobró menos de lo que costó. En «Ganancia» ves cuánto dejó cada ticket."),
                            p("mdi2r-receipt", "«Ver ticket»",
                                    "Abre el ticket completo de la venta: qué se vendió, cuánto y cómo pagaron. Puedes "
                                            + "volver a imprimirlo."),
                            p("mdi2f-file-excel-outline", "Pásalo a Excel o PDF",
                                    "Sacan la lista como la estás viendo, con sus filtros. «PDF» es para imprimir o mandar; «Excel», para sumar y hacer cuentas. Están en casi todas las listas.")))),

            Map.entry("cortes", new Guia("Cortes de caja",
                    "Aquí ves los cierres de caja de cada turno: cuánto se vendió, cuánto efectivo debía haber "
                            + "y si al contar faltó o sobró.",
                    List.of(e("mdi2c-cash-register", "El cajero vende"),
                            e("mdi2c-calculator-variant-outline", "Hace su corte"),
                            e("mdi2s-scale-balance", "Se compara con lo esperado"),
                            e("mdi2e-eye-outline", "Aquí lo revisas")),
                    List.of(
                            p("mdi2c-cash-register", "Cajas abiertas",
                                    "Una por renglón: quién vende, cuánto lleva y cuánto efectivo debe haber en su cajón. «Hacer "
                                            + "corte» cierra una desde aquí."),
                            p("mdi2s-storefront-outline", "Elige la sucursal y el día",
                                    "Arriba escoges una sucursal o todas. En «Cortes realizados», la fecha que quieres revisar."),
                            p("mdi2s-scale-balance", "Faltante o sobrante",
                                    "Si el cajero contó menos efectivo del que debía haber, sale en rojo como faltante. "
                                            + "Si contó de más, como sobrante."),
                            p("mdi2r-receipt", "El detalle",
                                    "El botón del renglón abre el ticket del corte, con sus ventas y las entradas y salidas "
                                            + "de efectivo.")))),

            Map.entry("usuarios", new Guia("Usuarios y horarios",
                    "Aquí das de alta a cada persona que usa el sistema, con su puesto, su sucursal y su "
                            + "horario.",
                    List.of(e("mdi2a-account-plus-outline", "«Nuevo usuario»"),
                            e("mdi2b-badge-account-outline", "Puesto y sucursal"),
                            e("mdi2c-clock-outline", "Su horario"),
                            e("mdi2l-login", "Ya puede entrar")),
                    List.of(
                            p("mdi2a-account-plus-outline", "Dar de alta a alguien",
                                    "Pulsa «Nuevo usuario» y elige qué va a hacer: «En una caja» (usuario, contraseña, "
                                            + "puesto y su sucursal con un toque) o «En un camión» (si es chofer, su ruta y su PIN)."),
                            p("mdi2c-clock-outline", "«Horario»",
                                    "Si le pones horario, solo puede entrar en esas horas. Si intenta fuera, te llega un "
                                            + "aviso para que decidas."),
                            p("mdi2t-timer-sand", "«Minutos de tolerancia»",
                              "Está arriba de su horario. Con 10, quien entra a las 9:00 puede llegar hasta las 9:10 y no cuenta como tarde. Si pones 0, no se perdona ninguno."),
                            p("mdi2c-calendar-star", "«Días especiales»",
                              "En el menú ⋯ de su renglón: vacaciones, permisos, festivos u otras horas. Eliges desde y hasta qué día. Su horario de siempre no cambia."),
                            p("mdi2a-account-group-outline", "El mismo horario para todos",
                              "Al guardar un horario, marca «Poner el mismo horario a los demás de su sucursal». Reemplaza el que ya tenían."),
                            p("mdi2c-calculator-variant-outline", "Cómo va en la caja",
                                    "Toca a una persona: ves cuánto ha vendido en el mes y si le han cuadrado sus "
                                            + "cortes."),
                            p("mdi2k-key-outline", "«Contraseña»",
                                    "Si alguien la olvidó, pónle una nueva aquí."),
                            p("mdi2w-web", "Cuenta para la página web",
                                    "Está en el menú ⋯ de su renglón y en su panel. Ahí le das un correo y una contraseña para que "
                                            + "entre a la página web."),
                            p("mdi2c-cloud-check-outline", "Sirve en todas las cajas",
                                    "Créalo en una caja conectada («Al día») y en segundos podrá entrar en cualquier "
                                            + "computadora.")))),

            Map.entry("asistencia", new Guia("Entradas y retardos",
                    "Aquí ves quién llegó tarde, quién faltó y cuántos días trabajó cada quien. Nadie lo escribe: sale de "
                            + "la hora en que entran y salen del sistema.",
                    List.of(e("mdi2c-clock-edit-outline", "Le pones su horario"),
                            e("mdi2l-login", "Entra al sistema cada día"),
                            e("mdi2a-account-clock-outline", "Aquí ves si llegó a tiempo"),
                            e("mdi2a-account-cash-outline", "Lo usas al pagar la semana")),
                    List.of(
                            p("mdi2c-calendar-range", "Elige las fechas",
                                    "Empieza en los últimos 7 días. También puedes ver una sola sucursal."),
                            p("mdi2c-calendar-text-outline", "Día por día",
                                    "Toca a una persona: ves a qué hora llegó y se fue cada día."),
                            p("mdi2c-clock-alert-outline", "Sin horario",
                                    "Si no tiene horario solo se sabe qué días vino, no si llegó tarde o faltó."),
                            p("mdi2c-calendar-star", "Si no debía contar como falta",
                              "Toca a la persona, pulsa «Días especiales» y marca ese día como «No trabaja», aunque ya haya pasado. La falta se quita."),
                            p("mdi2f-food-outline", "Salidas a comer",
                              "Si alguien cierra su sesión al salir y vuelve a entrar, en su detalle dice de qué hora a qué hora estuvo fuera."),
                            p("mdi2a-account-key-outline", "Cada quien con su usuario",
                                    "Si alguien trabaja con la sesión de otra persona, aquí va a salir que faltó."),
                            p("mdi2s-store-off-outline", "«Nadie entró ese día»",
                                    "Si en la sucursal no entró nadie (día festivo, tienda cerrada o una caja que no ha "
                                            + "mandado sus datos), no se cuenta como falta.")))),

            Map.entry("nomina", new Guia("Nómina",
                    "Aquí anotas el pago de cada empleado por semana (de lunes a domingo): su sueldo y "
                            + "su comida.",
                    List.of(e("mdi2s-storefront-outline", "Eliges la sucursal y el mes"),
                            e("mdi2t-table-edit", "«Capturar la semana»"),
                            e("mdi2a-account-cash-outline", "Escribes lo de cada quien"),
                            e("mdi2c-content-save-outline", "Guardas")),
                    List.of(
                            p("mdi2s-storefront-outline", "Elige la sucursal y el mes",
                                    "Están arriba de la lista. Al principio salen todas las sucursales, con lo que falta pagar "
                                            + "hasta arriba."),
                            p("mdi2t-table-edit", "«Capturar la semana»",
                                    "Sale una tabla con todos los empleados y su último sueldo ya "
                                            + "escrito: cambia lo que haga falta y pulsa «Guardar la semana». Viendo todas las "
                                            + "sucursales, al guardar una se abre la siguiente que falta."),
                            p("mdi2a-account-clock-outline", "Descontar faltas",
                                    "Junto a cada quien dice cuántos días vino. Si faltó, este botón le quita esos días "
                                            + "al sueldo. No se descuenta solo: tú decides."),
                            p("mdi2a-account-outline", "«Solo un empleado»",
                                    "Para una sola persona: elige su semana y escribe su sueldo y su "
                                            + "comida."),
                            p("mdi2c-cash-check", "«Marcar todo pagado»",
                                    "Cuando ya entregaste el dinero. Lo pagado queda fijo: para corregirlo, primero usa "
                                            + "«Quitar pagado» en su renglón.")))),

            Map.entry("comisiones", new Guia("Comisiones",
                    "Aquí dices cuánto se le paga de más a quien vende: una parte de lo que se gana, o un premio por "
                            + "llegar a una meta. El sistema calcula cuánto le toca a cada quien.",
                    List.of(e("mdi2p-plus-circle-outline", "«Nueva comisión»"),
                            e("mdi2t-target", "Pones la meta y el premio"),
                            e("mdi2c-cash-register", "Venden"),
                            e("mdi2c-calculator", "Sale cuánto le toca a cada quien")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Crear una comisión",
                                    "Pulsa «Nueva comisión». Empieza en «Por ganancia»; en «Tipo» puedes cambiarla a una meta de venta o a "
                                    + "una cantidad por cada pieza."),
                            p("mdi2p-percent-outline", "«Por ganancia»",
                                    "Un porcentaje de lo que se gana (precio menos costo) en todo lo que vende o en una "
                                            + "sola categoría, por ejemplo quesos."),
                            p("mdi2c-calendar-range", "«Vale solo en unas fechas»",
                                    "Está en «Más opciones», por ejemplo para diciembre. Si ya no la vas a dar, ponle «Hasta»: "
                                            + "lo que ya ganaron se queda para pagarlo. Bórrala solo si la hiciste por error."),
                            p("mdi2p-package-variant-closed", "«Qué cuenta»: por caja o por pieza",
                                    "Al elegir un producto que se vende de varias formas, puedes contar solo una: por ejemplo, $20 por cada caja de 12."),
                            p("mdi2a-account-group-outline", "«La ganan entre todos los de la tienda»",
                                    "Se suma lo que venden todos y el premio se divide entre quienes vendieron: en «Partes iguales» o «Según lo que vendió cada quien»."),
                            p("mdi2a-arrow-collapse-up", "«Ponerle un tope»",
                                    "Lo más que se le paga a cada quien en el periodo, aunque venda mucho más."),
                            p("mdi2n-numeric-1-circle-outline", "«No se junta con otras»",
                                    "Enciéndelo en dos o más comisiones: si alguien gana varias en el mismo periodo, solo se le paga la que más le deja."),
                            p("mdi2t-target", "«Cuánto les falta»",
                                    "Cómo va cada quien con su meta de hoy, de la semana o del mes, y cuánto le falta."),
                            p("mdi2c-calculator", "«Comisiones ganadas»",
                                    "En esa pestaña elige las fechas: solo sale cuánto le toca a cada empleado. Toca una para ver de qué tickets salió."),
                            p("mdi2k-keyboard-return", "Si cancelan o devuelven",
                                    "Esa venta deja de contar para la comisión. Si borras una comisión ya pagada, el pago se queda, pero ya no puede enseñar de qué ventas salió."),
                            p("mdi2c-cash-check", "«Marcar todo pagado»",
                                    "Cuando ya les pagaste. Esas comisiones quedan fijas, aunque después cambies la meta "
                                            + "o el premio. Las que están «En curso» se pagan al terminar.")))),

            Map.entry("indicadores", new Guia("Indicadores",
                    "Aquí ves cómo va el negocio en números: cuánto se vende, cuánto se gana y si llegas a la "
                            + "meta del mes.",
                    List.of(e("mdi2c-calendar-range", "Eliges el periodo"),
                            e("mdi2s-storefront-outline", "Eliges la sucursal"),
                            e("mdi2c-chart-line", "Lees los números")),
                    List.of(
                            p("mdi2c-calendar-range", "Elige el periodo y la sucursal",
                                    "Elige el mes, el año o un rango de fechas. A la derecha están «Hoy» y «Esta "
                                            + "semana» para verlos de un clic. Al principio sale todo el negocio; elige una sucursal para ver lo suyo."),
                            p("mdi2c-chart-line", "Las tarjetas de arriba",
                                    "Con una sucursal elegida: lo que vendió, lo que ganó y cómo va contra la "
                                            + "meta. Más abajo, «Lo que te queda» ya descuenta gastos, nómina, comisiones pagadas y lo que se perdió (merma, caducado, dañado y faltante)."),
                            p("mdi2t-target", "Pon la meta del mes",
                                    "Pulsa «Capturar meta» y escribe cuánto quieres vender. También puedes poner meta de "
                                            + "kilos, de artículos por ticket y de ganancia."),
                            p("mdi2c-chart-bar", "Las gráficas",
                                    "La venta por día o por mes de la sucursal elegida. Con «Todas las sucursales» se comparan "
                                            + "entre ellas, para ver cuál va mejor.")))),

            Map.entry("caducidades", new Guia("Caducidades",
                    "Aquí ves qué está por caducar y dónde está, a tiempo para venderlo.",
                    List.of(e("mdi2c-cart-arrow-down", "Anotas la fecha en la compra"),
                            e("mdi2t-truck-delivery-outline", "La sigue hasta la tienda"),
                            e("mdi2c-calendar-clock", "Inicio te avisa 7 días antes")),
                    List.of(
                            p("mdi2c-calendar-plus", "Anótala al comprar",
                                    "En «Nueva compra», debajo de cada producto, pulsa «Anotar caducidad»."),
                            p("mdi2c-calendar-alert", "Que nunca falte",
                                    "Al editar un producto, en «Más opciones», enciende «Pedir siempre la fecha de caducidad». "
                                            + "Así no se puede registrar su compra sin decirla."),
                            p("mdi2c-calendar-edit", "Lo que ya tenías",
                                    "En «Sin fecha» está el resto de tu mercancía. Toca un renglón para ponerle su fecha."),
                            p("mdi2t-tag-text-outline", "Ponla en la etiqueta",
                                    "En «Productos», menú ⋯, «Imprimir etiqueta de precio» y enciende «Con su caducidad y su lote»."),
                            p("mdi2s-sale", "Si está por caducar",
                                    "Mándalo a la tienda donde se vende más o baja su precio en «Productos por sucursal»."),
                            p("mdi2t-trash-can-outline", "Si ya caducó",
                                    "«Sacar del inventario» lo descuenta y lo deja anotado como caducidad.")))),

            Map.entry("paquetes", new Guia("Paquetes",
                    "Para lo que armas con varios productos, como una despensa o una charola.",
                    List.of(e("mdi2p-package-variant-closed", "Das de alta el paquete"),
                            e("mdi2f-format-list-bulleted", "Dices qué lleva"),
                            e("mdi2p-package-variant", "Lo armas"),
                            e("mdi2t-truck-delivery-outline", "Lo surtes y se vende")),
                    List.of(
                            p("mdi2p-package-variant-closed", "Primero es un producto",
                                    "Dalo de alta en «Productos», por pieza y con su código de barras. La caja lo cobra como "
                                            + "cualquier otro."),
                            p("mdi2f-format-list-bulleted", "Qué lleva",
                                    "Escribe lo de un solo paquete. Lo que va por kilo se escribe en gramos; con punto son kilos (1.5)."),
                            p("mdi2p-package-variant", "Armar",
                                    "Di cuántos: sale del almacén lo que llevan y entran los paquetes con lo que costaron."),
                            p("mdi2a-alert-circle-outline", "Fíjate en el número",
                                    "Si armaste de más, en el menú ⋯ está «Desarmar lo último que armaste», mientras no hayas mandado ninguno.")))),

            Map.entry("sobra", new Guia("Lo que sobra",
                    "Mercancía arriba del máximo de una tienda: dinero parado que otra puede vender.",
                    List.of(e("mdi2t-tune-vertical", "Cada tienda tiene su máximo"),
                            e("mdi2t-trending-up", "Aquí sale lo que se pasa"),
                            e("mdi2s-swap-horizontal", "Lo mandas a donde falta")),
                    List.of(
                            p("mdi2s-swap-horizontal", "«Mandar…»",
                                    "Abre el envío ya llenado: de qué tienda sale, a cuál llega y cuánto. Revísalo y pulsa «Mandar»."),
                            p("mdi2s-storefront-outline", "«Ninguna lo necesita»",
                                    "Todas tienen suficiente. Baja su precio o espera antes de volver a comprar."),
                            p("mdi2c-calendar-plus", "«Vender unos días más»",
                                    "La tienda lo puede volver a vender hasta el día que digas. Si está abajo de su mínimo, lo puede volver a pedir. «Dar de baja» cuenta como pérdida y baja tu ganancia."),
                            p("mdi2c-calendar-range", "«Quedó de temporada»",
                                    "Lo que no se vendió antes de que terminara. Véndelo unos días más, regrésalo al almacén o dalo de baja.")))),

            Map.entry("no-cuadro", new Guia("Lo que no cuadró",
                    "Lo que faltó, llegó dañado o llegó de más, para encontrar por qué pasa.",
                    List.of(e("mdi2a-account-check-outline", "Anotas quién prepara y quién lleva"),
                            e("mdi2c-clipboard-check-outline", "La tienda cuenta al recibir"),
                            e("mdi2m-magnify", "Aquí ves con quién se repite")),
                    List.of(
                            p("mdi2c-calendar-week", "Revísalo cada semana",
                                    "Empieza en los últimos 7 días. Puedes cambiar las fechas y pasarlo a Excel."),
                            p("mdi2a-account-outline", "«Sin anotar»",
                                    "Al surtir, escribe quién lo preparó y quién lo lleva. Sin eso no se sabe con quién se repite."),
                            p("mdi2g-gavel", "«Falta aclarar»",
                                    "Se resuelve en «Lo que se mandó», con el botón «Lo que no llegó bien».")))),

            Map.entry("pago", new Guia("Sueldo o comisión",
                    "Para decidir cómo conviene pagar. Se abre desde «Comisiones». Aquí no se cambia ningún pago.",
                    List.of(e("mdi2c-cash", "Capturas los sueldos en «Nómina»"),
                            e("mdi2p-percent-outline", "Escribes un porcentaje"),
                            e("mdi2s-scale-balance", "Comparas cuánto pagarías")),
                    List.of(
                            p("mdi2p-percent-outline", "Cambia el porcentaje",
                                    "Es la parte de la ganancia que le darías a cada quien, sin sueldo fijo."),
                            p("mdi2e-equal", "«Para pagar lo mismo»",
                                    "El porcentaje con el que pagarías igual que hoy entre todos."),
                            p("mdi2a-alert-circle-outline", "Quien no vende",
                                    "A quien acomoda o limpia le saldría $0: a esa persona no le conviene solo comisión."),
                            p("mdi2a-arrow-u-left-top", "No suma igual que Indicadores",
                                    "Lo que un cliente regresó se resta aquí en el mes de la venta; allá, en el mes en que lo regresó.")))),

            Map.entry("quien-gana", new Guia("Quién gana",
                    "Aquí ves la ganancia del mes separada: cuánto es del almacén y cuánto de cada tienda.",
                    List.of(e("mdi2c-calendar-range", "Eliges el mes"),
                            e("mdi2w-warehouse", "Lo que ganó el almacén"),
                            e("mdi2s-storefront-outline", "Lo que ganó la tienda")),
                    List.of(
                            p("mdi2s-scale-balance", "Cómo se reparte",
                                    "Algo costó $100, el almacén se lo dio a la tienda en $110 y ella lo vendió en $140: el almacén "
                                            + "ganó $10 y la tienda $30. Juntos, $40."),
                            p("mdi2t-trending-down", "Lo que se perdió",
                                    "Se le descuenta a quien lo pagó. Lo que se pierde en la tienda es de la tienda; lo del camino, "
                                            + "de quien elegiste al aclararlo."),
                            p("mdi2c-cash-minus", "Faltan los gastos",
                                    "Aquí todavía no se restan gastos ni sueldos. Eso está en «Cómo va» y en «Fin de mes». "
                                            + "Lo que venden los choferes sí cuenta: cada ruta sale en su renglón.")))),
            Map.entry("comparar", new Guia("Comparar",
                    "Aquí ves si cada tienda vende más o menos que antes, en dinero y en kilos.",
                    List.of(e("mdi2c-calendar-range", "Eliges el mes"),
                            e("mdi2c-compare-horizontal", "Contra el año o el mes pasado"),
                            e("mdi2t-target", "Usas la meta de crecer")),
                    List.of(
                            p("mdi2c-compare-horizontal", "Contra qué comparar",
                                    "El año pasado o el mes pasado. Si el mes va corriendo, se compara hasta el mismo día y "
                                            + "hora, para que sea parejo."),
                            p("mdi2w-weight-kilogram", "Fíjate en los kilos",
                                    "Si subieron los precios, la venta sube aunque se venda lo mismo. Los kilos no engañan."),
                            p("mdi2t-target", "Crecer 25 %",
                                    "«Usar +25 % como meta» pone como meta del mes lo que se vendió hace un año más 25 %."),
                            p("mdi2d-database-off-outline", "«Sin datos»",
                                    "Todavía no hay ventas guardadas de ese mes. Mientras se cumple un año, compara contra "
                                            + "el mes pasado.")))),

            Map.entry("cierre", new Guia("Fin de mes",
                    "Aquí ves si va a alcanzar el dinero al terminar el mes, a tiempo para hacer algo.",
                    List.of(e("mdi2c-chart-line", "Lo que se vende ahora"),
                            e("mdi2c-cash-minus", "Menos gastos y sueldos"),
                            e("mdi2c-calendar-check-outline", "Lo que te quedará")),
                    List.of(
                            p("mdi2c-chart-line", "De dónde sale",
                                    "Toma la venta de las últimas 4 semanas y supone que el resto del mes será igual."),
                            p("mdi2c-cash-minus", "Lo que falta pagar",
                                    "Usa los gastos fijos del mes pasado y la última semana de nómina que capturaste."),
                            p("mdi2a-alert-circle-outline", "Si sale en rojo",
                                    "Toca la sucursal: te dice cuánto va a faltar y cuánto más habría que vender cada día."),
                            p("mdi2i-information-outline", "Es un cálculo",
                                    "Con pocos días de ventas es aproximado. No incluye comisiones ni compras de mercancía.")))),

            Map.entry("mayoreo", new Guia("Ventas de mayoreo",
                    "Aquí ves qué se vende por mayoreo y si te conviene.",
                    List.of(e("mdi2t-tag-multiple-outline", "Pones el precio por cantidad"),
                            e("mdi2c-cart-outline", "La caja lo cobra sola"),
                            e("mdi2c-chart-line", "Aquí ves cuánto dejó")),
                    List.of(
                            p("mdi2s-sale", "Descuento",
                                    "Lo que dejaste de cobrar por no venderlo a precio normal."),
                            p("mdi2c-cash-plus", "Ganancia",
                                    "Lo cobrado menos lo que costó. En rojo, ese mayoreo te hace perder: revisa su precio en "
                                            + "«Ganancias y promociones»."),
                            p("mdi2c-currency-usd-off", "«Sin costo»",
                                    "Parte de esa mercancía entró sin costo. Captúralo en tus compras.")))),

            Map.entry("historial", new Guia("Historial",
                    "Aquí queda todo lo que pasa: ventas, mercancía, precios, quién entró y quién salió. Dice "
                            + "quién fue, cuándo y desde dónde. Sirve para aclarar dudas.",
                    List.of(e("mdi2g-gesture-tap", "Alguien hace algo"),
                            e("mdi2h-history", "Queda anotado"),
                            e("mdi2m-magnify", "Aquí lo buscas")),
                    List.of(
                            p("mdi2m-magnify", "Busca",
                                    "Escribe el nombre de una persona, un folio o un producto."),
                            p("mdi2t-tab", "Elige de qué",
                                    "Las pestañas de arriba separan ventas, mercancía, precios, personas y pagos."),
                            p("mdi2g-gesture-tap", "Toca un renglón",
                                    "Ves qué productos llevaba, desde qué computadora se hizo y, si fue un cambio, qué decía antes."),
                            p("mdi2c-calendar-range", "Filtra por fecha",
                                    "Usa el botón de fechas para ver solo un día o una semana."),
                            p("mdi2l-lock-outline", "No se puede borrar",
                                    "Nada de lo que aparece aquí se puede cambiar ni borrar.")))),

            // ------------------------------------------------------------------ supervisor

            Map.entry("sup.cortes", new Guia("Cortes de caja",
                    "Aquí cierras la caja al terminar el turno y revisas los cortes anteriores de tu sucursal.",
                    List.of(e("mdi2c-cash", "Cuentas el efectivo"),
                            e("mdi2c-calculator-variant-outline", "«Hacer corte»"),
                            e("mdi2r-receipt", "Sale el ticket del corte"),
                            e("mdi2s-scale-balance", "La sede principal lo revisa")),
                    List.of(
                            p("mdi2c-calculator-variant-outline", "«Hacer corte»",
                                    "Cuenta todo el efectivo del cajón y escribe cuántos billetes y monedas hay."),
                            p("mdi2s-scale-balance", "Quién revisa",
                                    "La sede principal compara lo contado con lo vendido. Si pasó algo, como un pago a un "
                                            + "proveedor, escríbelo en las notas."),
                            p("mdi2h-history", "Cortes anteriores",
                                    "Abajo están los cortes de días pasados. Toca uno para ver su detalle.")))),

            Map.entry("sup.recepcion", new Guia("Recepción",
                    "Cuando llega mercancía del almacén, aquí la cuentas y confirmas lo que llegó. Lo que "
                            + "faltó o se dañó no entra a tu inventario ni se te cobra; el administrador lo aclara.",
                    List.of(e("mdi2t-truck-outline", "Llega el chofer"),
                            e("mdi2t-truck-check-outline", "Pulsa «Recibir» en su surtido"),
                            e("mdi2b-barcode-scan", "Cuenta lo que bajó"),
                            e("mdi2a-alert-outline", "Anota lo que faltó o se dañó"),
                            e("mdi2c-check-circle-outline", "Confirma")),
                    List.of(
                            p("mdi2t-truck-outline", "Elige el surtido",
                                    "La lista tiene los surtidos que te mandaron. Pulsa «Recibir» en el "
                                            + "que llegó. Hasta que lo confirmes no se puede vender."),
                            p("mdi2c-clipboard-check-outline", "Cuenta cada producto",
                                    "Escribe cuánto llegó bien, o pulsa «Llegó completo» (o la tecla +) si ya lo contaste y "
                                            + "está todo. Si no llegó nada, pon 0."),
                            p("mdi2b-barcode-scan", "Escanea o busca",
                                    "Escanea lo que bajas del camión (o los códigos que te enseña el teléfono del "
                                            + "chofer) y se va contando solo. También puedes escribir parte del nombre y Enter "
                                            + "para ir directo a ese producto."),
                            p("mdi2a-alert-outline", "Si algo faltó o se dañó",
                                    "Escribe cuánto llegó bien y marca por qué: «No llegó» o «Llegó "
                                            + "dañado». El administrador recibe el aviso para aclararlo."),
                            p("mdi2p-package-variant-closed-plus", "Si llegó de más o algo equivocado",
                                    "Escribe todo lo que llegó, aunque sea más. Si es un producto que no venía, usa «Llegó algo "
                                            + "que no venía». Apártalo y no lo vendas hasta que la sede decida."),
                            p("mdi2c-camera-plus-outline", "Fotos",
                                    "Puedes agregar hasta 3 fotos, por ejemplo de una caja golpeada. Pásalas a la "
                                            + "computadora por WhatsApp o cable."),
                            p("mdi2c-check-circle-outline", "Confirma",
                                    "Cuando ya contaste todo, pulsa «Confirmar lo que llegó». Si anotaste algo distinto, "
                                            + "ese mismo botón dice «Confirmar con diferencias».")))),

            Map.entry("sup.devoluciones", new Guia("Devoluciones",
                    "Aquí haces la devolución de un cliente y ves todo lo que se ha regresado en tu "
                            + "tienda.",
                    List.of(e("mdi2r-receipt", "El cliente trae su ticket"),
                            e("mdi2k-keyboard-return", "«Devolución de un cliente»"),
                            e("mdi2c-clipboard-check-outline", "Eliges qué regresa y por qué"),
                            e("mdi2c-cash-refund", "Se le regresa su dinero")),
                    List.of(
                            p("mdi2k-keyboard-return", "«Devolución de un cliente»",
                                    "Escribe el número del final del ticket (de «…-000123», 123), elige "
                                            + "qué se regresa y por qué. Es lo mismo que el botón «Devolución» (F7) "
                                            + "de la caja."),
                            p("mdi2e-eye-outline", "Lo que ya se regresó",
                                    "Cada devolución con su ticket, quién la hizo y el motivo. Usa "
                                            + "el botón de fechas para ver otras.")))),

            Map.entry("sup.productos", new Guia("Productos",
                    "Aquí consultas lo que tiene tu tienda: cuánto queda de cada producto y a qué precio se vende.",
                    List.of(e("mdi2m-magnify", "Buscas el producto"),
                            e("mdi2e-eye-outline", "Ves existencia y precio")),
                    List.of(
                            p("mdi2m-magnify", "Busca",
                                    "Escribe el nombre o escanea el producto."),
                            p("mdi2f-filter-outline", "Las pestañas",
                                    "Cada una dice cuántos hay. «En su mínimo»: se están acabando y el sistema ya los pidió "
                                            + "al almacén. «Agotados»: ya no hay. «Se venden poco»: llevan tiempo sin "
                                            + "venderse, conviene ofrecerlos."),
                            p("mdi2i-information-outline", "Solo consulta",
                                    "Aquí no se cambia nada: la existencia baja con cada venta y sube con cada surtido del "
                                            + "almacén.")))),

            Map.entry("sup.indicadores", new Guia("Indicadores",
                    "Aquí ves cómo va tu tienda: cuánto vende, cuántos tickets hace y si llega a su meta del mes.",
                    List.of(e("mdi2c-calendar-range", "Eliges el periodo"),
                            e("mdi2c-chart-line", "Lees los números")),
                    List.of(
                            p("mdi2c-calendar-range", "Elige el periodo",
                                    "Elige el mes, el año o un rango de fechas. A la derecha están «Hoy» y «Esta "
                                            + "semana» para verlos de un clic."),
                            p("mdi2c-chart-line", "Las tarjetas",
                                    "Cuánto vendió tu tienda, en cuántos tickets y cómo va contra su meta del mes."),
                            p("mdi2c-chart-bar", "Las gráficas",
                                    "La venta por día, para ver qué días se vende más. Más abajo salen los kilos por marca "
                                            + "y las horas de mayor venta.")))));
}
