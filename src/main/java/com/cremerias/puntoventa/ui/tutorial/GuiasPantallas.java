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
            List.of(e("mdi2l-login", "Entras: tu turno se abre solo"),
                    e("mdi2b-barcode-scan", "Escanea cada producto"),
                    e("mdi2c-cash-register", "Cobra con F12"),
                    e("mdi2r-receipt", "Entrega el ticket"),
                    e("mdi2c-calculator-variant-outline", "Al final haz tu corte (F9)")),
            List.of(
                    p("mdi2l-login", "Tu turno se abre solo",
                            "Al entrar con tu usuario, tu turno de caja se abre solo. Arriba ves tu turno; todo lo "
                                    + "que cobres queda a tu nombre hasta que hagas tu corte."),
                    p("mdi2b-barcode-scan", "Agrega los productos",
                            "Escanea el código de barras y el producto se agrega solo. Si no tiene código, escribe "
                                    + "su nombre en el buscador (F1), elígelo con las flechas ↑ ↓ y pulsa Enter. "
                                    + "Con el buscador vacío salen los más vendidos."),
                    p("mdi2n-numeric", "¿Cuántos? Cambia la cantidad",
                            "Para cobrar varios iguales, escanéalo varias veces o pulsa F2 y escribe la cantidad. "
                                    + "Lo de granel (queso, crema) pide el peso en kilos. Supr quita el renglón elegido."),
                    p("mdi2p-package-variant-closed", "El precio de caja se pone solo",
                            "Si juntas las piezas de una caja completa (por ejemplo 12 leches), el sistema cobra el "
                                    + "precio de caja, que es más barato, y lo marca en verde. No tienes que hacer nada."),
                    p("mdi2c-cash-register", "Cobra con F12",
                            "Pulsa F12 (o el botón «Cobrar»), elige cómo paga el cliente y escribe con cuánto paga. "
                                    + "El sistema te dice cuánto cambio dar y sale el ticket."),
                    p("mdi2p-pause-circle-outline", "Si el cliente se espera: F3 y F4",
                            "F3 guarda la venta en espera para atender a otro cliente. F4 la recupera para terminarla."),
                    p("mdi2k-keyboard-outline", "Las demás teclas",
                            "F5: ventas de tu turno (para reimprimir un ticket). F6: meter o sacar efectivo de la caja. "
                                    + "F7: devolución de un cliente. F8: cancelar una venta (pide autorización)."),
                    p("mdi2c-calculator-variant-outline", "Al terminar: tu corte (F9)",
                            "Cuenta el efectivo de la caja y escríbelo. El sistema lo compara con lo que debería "
                                    + "haber y te dice si sobra o falta. Si no cuadra, escribe por qué en las notas. "
                                    + "Con eso se cierra tu turno.")));

    // ------------------------------------------------------------------ administrador

    private static final Map<String, Guia> GUIAS = Map.ofEntries(
            Map.entry("caja", CAJA),
            Map.entry("sup.caja", CAJA),

            Map.entry("avisos", new Guia("Avisos",
                    "Es tu lista de pendientes: aquí aparece todo lo que necesita que tú hagas algo. "
                            + "Revísala al empezar el día y cada que el menú marque un número.",
                    List.of(e("mdi2b-bell-ring-outline", "Llega un aviso"),
                            e("mdi2e-eye-outline", "Léelo"),
                            e("mdi2g-gesture-tap", "Pulsa su botón"),
                            e("mdi2c-check-circle-outline", "Se quita de la lista")),
                    List.of(
                            p("mdi2a-account-lock-outline", "Alguien no pudo entrar",
                                    "Un empleado quiso entrar fuera de su horario y el sistema no lo dejó. Si está bien "
                                            + "que trabaje, pulsa «Dar acceso»: podrá entrar una vez. Si no, déjalo así."),
                            p("mdi2c-clipboard-list-outline", "Las sucursales pidieron mercancía",
                                    "Cuando a una tienda se le acaba algo, pide sola lo que le falta. «Ir a órdenes» te "
                                            + "lleva a revisarlo y decidir qué se le manda."),
                            p("mdi2t-tag-off-outline", "Productos que no se venden",
                                    "Productos que llevan días sin venderse en alguna sucursal. Pulsa «Revisar» para "
                                            + "verlos y decidir si se ofertan o se regresan."),
                            p("mdi2a-alert-outline", "Inventario que no cuadra",
                                    "Si algo quedó en negativo o una sucursal recibió menos de lo que se le mandó, aquí "
                                            + "se avisa para que lo aclares."),
                            p("mdi2r-refresh", "Se actualiza sola",
                                    "No hace falta salir y volver a entrar: los avisos de otras cajas llegan solos en "
                                            + "unos segundos.")))),

            Map.entry("productos", new Guia("Productos",
                    "Aquí está el catálogo: todos los productos que maneja el negocio. Se dan de alta una sola vez "
                            + "y sirven para todas las sucursales.",
                    List.of(e("mdi2p-plus-circle-outline", "Pulsa «Nuevo producto»"),
                            e("mdi2f-form-textbox", "Escribe nombre y categoría"),
                            e("mdi2b-barcode", "Agrega presentaciones y códigos"),
                            e("mdi2c-content-save-outline", "Guarda"),
                            e("mdi2c-cart-arrow-down", "Luego cómpralo para tener existencias")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Dar de alta un producto",
                                    "Pulsa «Nuevo producto». Escribe el nombre (por ejemplo «Leche entera 1 L»), elige "
                                            + "su categoría y si se vende por pieza o por kilo (granel)."),
                            p("mdi2b-barcode", "Presentaciones y código de barras",
                                    "Cada forma de venderlo es una presentación: la pieza, la caja de 12, el paquete de 6. "
                                            + "Ponle a cada una su código de barras; sin código, el escáner no lo encuentra."),
                            p("mdi2c-content-copy", "Muchos parecidos: «Duplicar»",
                                    "Para otro sabor o tamaño, abre el menú ⋮ de uno parecido y elige «Duplicar»: solo "
                                            + "cambias el nombre y los códigos. «Crear y agregar otro» guarda y empieza el siguiente."),
                            p("mdi2m-magnify", "Buscar y editar",
                                    "Escribe o escanea en el buscador para encontrarlo. «Editar» cambia sus datos. Si "
                                            + "escaneas uno que no existe, aparece «Nuevo producto» con el código ya puesto."),
                            p("mdi2i-information-outline", "Dar de alta no le pone mercancía",
                                    "El producto nace en 0. Para tener existencias regístralo en Compras (o con un conteo "
                                            + "en Ajustes). El precio se calcula en Precios y márgenes.")))),

            Map.entry("precios", new Guia("Precios y márgenes",
                    "Aquí decides cuánto ganas. Pones un porcentaje sobre el costo y el sistema calcula solo el "
                            + "precio de venta de cada producto.",
                    List.of(e("mdi2c-cart-arrow-down", "Compras a un costo"),
                            e("mdi2p-percent-outline", "Se le suma tu margen"),
                            e("mdi2c-currency-usd", "Sale el precio de venta"),
                            e("mdi2s-storefront-outline", "Llega a las cajas")),
                    List.of(
                            p("mdi2p-percent-outline", "El margen",
                                    "Es el porcentaje que se le suma al costo. Ejemplo: si un producto cuesta $20 y el "
                                            + "margen es 30 %, se vende en $26."),
                            p("mdi2s-sitemap-outline", "Canales de precio",
                                    "Cada canal (por ejemplo menudeo o mayoreo) puede tener su propio margen. Cada "
                                            + "sucursal usa el canal que le asignes en Sucursales."),
                            p("mdi2p-plus-circle-outline", "«Nueva regla»: precios por volumen",
                                    "Para dar un precio más bajo cuando compran mucho. Escribe desde qué cantidad aplica, "
                                            + "el descuento y desde y hasta qué fecha."),
                            p("mdi2p-pencil-outline", "Un producto con precio especial",
                                    "En la lista de precios, usa «Margen de este producto» para darle otro porcentaje "
                                            + "solo a ese producto.")))),

            Map.entry("almacen", new Guia("Inventario del almacén",
                    "Aquí ves cuánta mercancía hay en el almacén y cuánto vale. Cada compra entra como un lote "
                            + "con su costo y su fecha.",
                    List.of(e("mdi2c-cart-arrow-down", "Entra una compra"),
                            e("mdi2l-layers-outline", "Se guarda como lote"),
                            e("mdi2t-truck-delivery-outline", "Al surtir sale el más viejo"),
                            e("mdi2w-warehouse", "Aquí ves lo que queda")),
                    List.of(
                            p("mdi2w-warehouse", "Cuánto hay de cada producto",
                                    "La tabla muestra la existencia y su valor al costo. Busca un producto escribiendo "
                                            + "su nombre o escaneándolo."),
                            p("mdi2l-layers-outline", "«Ver lotes»",
                                    "Muestra cada entrada por separado, con su costo y caducidad. Al surtir siempre sale "
                                            + "primero el lote más antiguo, para que nada se eche a perder."),
                            p("mdi2c-cart-arrow-down", "«Nueva compra»",
                                    "Atajo para registrar mercancía que llegó del proveedor. Es lo mismo que en Compras."),
                            p("mdi2c-clipboard-edit-outline", "«Ajustar»",
                                    "Si contaste y no coincide, corrige la existencia con su motivo (faltante, sobrante, "
                                            + "dañado…). Queda registrado en Ajustes de inventario.")))),

            Map.entry("compras", new Guia("Compras a proveedores",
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
                            p("mdi2g-gift-outline", "Mercancía de regalo",
                                    "Si el proveedor te regaló piezas, márcalas como bonificadas. No tienes que calcular "
                                            + "nada: el sistema reparte el costo como esté configurado."),
                            p("mdi2k-keyboard-return", "«Devolver al proveedor»",
                                    "Si algo llegó mal, regístralo aquí: sale del almacén y queda anotado con su motivo.")))),

            Map.entry("ajustes", new Guia("Ajustes de inventario",
                    "Aquí corriges las existencias cuando lo que hay no coincide con el sistema: lo que se "
                            + "echó a perder, se rompió o sobró. Cada ajuste queda registrado con su motivo.",
                    List.of(e("mdi2c-clipboard-search-outline", "Cuentas la mercancía"),
                            e("mdi2s-scale-unbalanced", "No coincide"),
                            e("mdi2c-clipboard-edit-outline", "Haces un ajuste con su motivo"),
                            e("mdi2c-check-circle-outline", "La existencia queda correcta")),
                    List.of(
                            p("mdi2c-clipboard-edit-outline", "«Nuevo ajuste»",
                                    "Elige el producto, escribe cuánto sobra (+) o falta (−) y el motivo: sobrante, "
                                            + "faltante, caducado, dañado o cortesía."),
                            p("mdi2b-barcode-scan", "«Conteo con escáner»",
                                    "Para contar todo de una vez: escanea pieza por pieza lo que hay en el anaquel y al "
                                            + "final el sistema hace solo los ajustes de lo que no coincidió."),
                            p("mdi2s-swap-horizontal", "Transformaciones",
                                    "Cuando un producto se convierte en otro (por ejemplo un queso en bloque que se "
                                            + "rebana), registra cuánto sale de uno y cuánto entra del otro."),
                            p("mdi2a-alert-outline", "Existencias negativas",
                                    "Si algo quedó en negativo es porque se vendió más de lo registrado. Cuenta y ajústalo "
                                            + "para que quede bien.")))),

            Map.entry("surtidos", new Guia("Surtidos a sucursales",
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
                            p("mdi2a-arrow-collapse-down", "Atajo: lo que está en su mínimo",
                                    "«Lo que está en su mínimo» llena el surtido con lo que le hace falta a esa sucursal. "
                                            + "Puedes cambiar las cantidades antes de surtir."),
                            p("mdi2c-clipboard-check-outline", "Revisa la carga",
                                    "«Verificar la carga con escáner» te dice qué está completo y qué falta antes de "
                                            + "mandarlo. Así no se va nada de más ni de menos."),
                            p("mdi2q-qrcode", "Surtir y el QR para el chofer",
                                    "Al pulsar «Surtir» sale el ticket y un código QR. El chofer lo escanea con su "
                                            + "teléfono. Si se te pasó, búscalo aquí y pulsa «QR para el chofer»."),
                            p("mdi2s-storefront-outline", "La sucursal lo recibe",
                                    "Mientras no lo reciben, dice «Por recibir». Si llegó algo de menos o dañado, aparece "
                                            + "en «Diferencias» para que lo aclares."),
                            p("mdi2k-keyboard-return", "«Devolución de sucursal»",
                                    "Cuando una tienda regresa mercancía al almacén, regístrala aquí y vuelve a tu inventario.")))),

            Map.entry("ordenes", new Guia("Órdenes de reabasto",
                    "Cuando a una sucursal se le acaba un producto, el sistema pide solo lo que le falta. Aquí "
                            + "llegan esos pedidos y tú decides qué se manda.",
                    List.of(e("mdi2s-storefront-outline", "A la tienda se le acaba algo"),
                            e("mdi2c-clipboard-list-outline", "Te llega su pedido"),
                            e("mdi2c-check-decagram-outline", "Tú decides"),
                            e("mdi2t-truck-delivery-outline", "Se surte")),
                    List.of(
                            p("mdi2c-clipboard-list-outline", "Cada pedido",
                                    "Muestra la sucursal, el producto y cuánto pide para llegar a su máximo. Nada sale del "
                                            + "almacén hasta que tú lo apruebas."),
                            p("mdi2t-truck-delivery-outline", "«Surtir» o «Todas»",
                                    "«Surtir» abre el surtido de ese pedido; puedes cambiar la cantidad. «Todas» junta "
                                            + "todos los pedidos de esa sucursal en un solo surtido."),
                            p("mdi2c-close-circle-outline", "Rechazar",
                                    "Si no se le va a mandar, recházalo y se cierra. Si hoy no conviene, déjalo pendiente "
                                            + "para otro día."),
                            p("mdi2c-checkbox-multiple-marked-outline", "Aprobar varios",
                                    "Marca varios pedidos y pulsa «Aprobar…» para surtirlos de una vez.")))),

            Map.entry("sucursales", new Guia("Sucursales",
                    "Aquí están las tiendas y las rutas (camiones) que surte el almacén. Cada una tiene su "
                            + "código, su tipo y su lista de precios.",
                    List.of(e("mdi2p-plus-circle-outline", "«Nueva sucursal»"),
                            e("mdi2f-form-textbox", "Nombre, código y tipo"),
                            e("mdi2s-sitemap-outline", "Le asignas su canal de precios"),
                            e("mdi2t-truck-delivery-outline", "Ya se le puede surtir")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Dar de alta una tienda o ruta",
                                    "Pulsa «Nueva sucursal», escribe su nombre y un código corto que la distinga. Elige si "
                                            + "es una tienda o una ruta (camión)."),
                            p("mdi2s-sitemap-outline", "«Canal de precios»",
                                    "Decide con qué precios vende esa sucursal (por ejemplo menudeo o mayoreo)."),
                            p("mdi2p-pencil-outline", "Editar o dar de baja",
                                    "«Editar» cambia sus datos. Si una sucursal cierra, desactívala; su historial se "
                                            + "conserva.")))),

            Map.entry("productos-sucursal", new Guia("Productos por sucursal",
                    "Aquí ves lo que tiene cada tienda: cuánto le queda, a qué precio lo vende y cuánto ha "
                            + "vendido. Es solo para consultar.",
                    List.of(e("mdi2s-storefront-outline", "Eliges la sucursal"),
                            e("mdi2m-magnify", "Buscas el producto"),
                            e("mdi2e-eye-outline", "Ves existencia, precio y ventas")),
                    List.of(
                            p("mdi2s-storefront-outline", "Elige la sucursal",
                                    "Arriba escoge qué tienda quieres ver."),
                            p("mdi2m-magnify", "Busca un producto",
                                    "Escribe su nombre o escanéalo para encontrarlo rápido."),
                            p("mdi2i-information-outline", "Se actualiza sola",
                                    "Aquí no se cambia nada: las existencias suben con cada surtido recibido y bajan con "
                                            + "cada venta de la caja.")))),

            Map.entry("limites", new Guia("Mínimos y máximos",
                    "Aquí decides cuánto debe tener cada tienda de cada producto. Cuando baja del mínimo, la "
                            + "tienda pide sola lo que le falta para llegar al máximo.",
                    List.of(e("mdi2t-tune-vertical", "Pones mínimo y máximo"),
                            e("mdi2c-cart-minus", "La tienda vende"),
                            e("mdi2a-arrow-collapse-down", "Llega al mínimo"),
                            e("mdi2c-clipboard-list-outline", "Se pide solo lo que falta")),
                    List.of(
                            p("mdi2t-tune-vertical", "Escribe los números",
                                    "Elige la sucursal y escribe para cada producto su mínimo y su máximo. Ejemplo: "
                                            + "mínimo 5 y máximo 20: al quedar 5 se piden 15."),
                            p("mdi2n-numeric-0-circle-outline", "Máximo en 0",
                                    "Si pones el máximo en 0, ese producto no se pide solo en esa tienda."),
                            p("mdi2c-content-copy", "«Copiar de otra sucursal…»",
                                    "Para no capturar todo otra vez, copia los mínimos y máximos de una tienda parecida "
                                            + "y luego ajusta lo que cambie.")))),

            Map.entry("devoluciones", new Guia("Devoluciones",
                    "Aquí ves lo que los clientes regresaron en las cajas y lo que las sucursales regresaron "
                            + "al almacén. Es para consultar.",
                    List.of(e("mdi2a-account-outline", "Un cliente regresa algo en la caja"),
                            e("mdi2k-keyboard-return", "Se registra con F7"),
                            e("mdi2e-eye-outline", "Aquí lo ves")),
                    List.of(
                            p("mdi2k-keyboard-return", "Devoluciones de clientes",
                                    "Se hacen en la caja con la tecla F7. Aquí aparecen con su ticket, quién la hizo y por qué."),
                            p("mdi2t-truck-delivery-outline", "Devoluciones de sucursales",
                                    "Lo que una tienda regresa al almacén se registra en Surtidos → «Devolución de sucursal»."),
                            p("mdi2c-calendar-range", "Filtra por fecha",
                                    "Usa «Periodo» para ver un día, una semana o un mes.")))),

            Map.entry("rutas", new Guia("Rutas y camiones",
                    "Aquí ves lo que hacen los camiones que venden en la calle: qué vendió cada uno, si hizo su chequeo, "
                            + "si entregó el dinero y qué pedidos lleva a las sucursales. También das de alta rutas y camiones.",
                    List.of(e("mdi2t-truck-outline", "El chofer sale con el teléfono"),
                            e("mdi2c-cellphone-arrow-down", "Vende y sube todo"),
                            e("mdi2r-receipt-text-outline", "Aquí ves su día"),
                            e("mdi2c-cash-check", "Revisas que entregue el dinero")),
                    List.of(
                            p("mdi2f-flag-checkered", "Para que salga tu primer camión",
                                    "Los pasos para empezar, en orden. Cada uno tiene su botón y se palomea solo. "
                                            + "Cuando todo está listo, desaparece."),
                            p("mdi2r-receipt-text-outline", "«Jornadas»",
                                    "Cada camión que salió: cuánto vendió, su chequeo y si entregó todo el efectivo. Pulsa el ojo "
                                            + "de una jornada para ver sus ventas, la merma y el chequeo."),
                            p("mdi2m-magnify", "«Buscar venta»",
                                    "Escanea o escribe el folio del ticket del camión para encontrar esa venta. Ahí mismo la "
                                            + "puedes cancelar si fue un error: la mercancía regresa al camión."),
                            p("mdi2a-alert-outline", "Envíos con error",
                                    "Si un teléfono mandó algo que la nube no pudo registrar, aparece aquí con qué hacer. "
                                            + "Corrige lo que dice y pulsa «Reintentar»."),
                            p("mdi2s-storefront-outline", "«Pedidos»",
                                    "Los surtidos a sucursales: si siguen en el almacén, van en camino o ya llegaron completos."),
                            p("mdi2m-map-marker-path", "«Rutas»",
                                    "Da de alta cada ruta con su prefijo de folios y su camión. Con el celular de su renglón "
                                            + "le pones correo y contraseña a la app, o das de baja un teléfono perdido."),
                            p("mdi2t-truck-outline", "«Vehículos»",
                                    "Cada camión con sus placas y kilometraje, y cuándo fue su último chequeo."),
                            p("mdi2c-clipboard-check-outline", "«Chequeo»",
                                    "Lo que el chofer revisa cada mañana (frenos, llantas…). Puedes impedir que salga si un "
                                            + "punto crítico está mal."),
                            p("mdi2s-shield-key-outline", "Tu contraseña",
                                    "Para cambiar algo te pide tu contraseña una sola vez; mientras no cierres el sistema ya no "
                                            + "la vuelve a pedir.")))),
            Map.entry("distribuidores", new Guia("Distribuidores",
                    "Aquí das de alta a quienes usan el teléfono del camión: choferes, encargados y almacenistas, cada uno "
                            + "con su PIN de 4 números.",
                    List.of(e("mdi2a-account-plus-outline", "Lo agregas aquí con su PIN"),
                            e("mdi2c-cellphone", "Aparece en el teléfono"),
                            e("mdi2l-lock-open-outline", "Elige su nombre y pone su PIN")),
                    List.of(
                            p("mdi2a-account-plus-outline", "«Agregar chofer o encargado»",
                                    "Escribe su nombre (o elige a alguien que ya trabaja aquí), di si es chofer, encargado "
                                            + "o almacén, en qué ruta trabaja y su PIN. Listo en un solo paso."),
                            p("mdi2a-account-hard-hat-outline", "Chofer, encargado o almacén",
                                    "El chofer vende. El encargado autoriza cancelaciones en el teléfono. El almacenista firma "
                                            + "la carga de la mañana y el cierre."),
                            p("mdi2p-pencil-outline", "Cambiar rol, ruta o PIN",
                                    "Pulsa el lápiz. Si dejas el PIN vacío, conserva el que tenía."),
                            p("mdi2a-account-remove-outline", "Dar de baja",
                                    "En el menú ⋮ de la persona. Ya no podrá entrar al teléfono; no se borra nada.")))),
            Map.entry("descargas", new Guia("Descarga choferes",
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
                            p("mdi2c-cloud-upload-outline", "Con pendientes",
                                    "Tiene ventas o cambios por subir. Si el número no baja, revisa su internet."),
                            p("mdi2u-update", "Sin actualizar",
                                    "Tiene una versión vieja del sistema. Conviene instalarle la nueva.")))),

            Map.entry("credito", new Guia("Crédito de sucursales",
                    "Cuando surtes a una tienda a crédito, la tienda le queda debiendo al almacén. Aquí ves "
                            + "cuánto debe cada una y registras lo que paga.",
                    List.of(e("mdi2t-truck-delivery-outline", "Surtes a crédito"),
                            e("mdi2c-credit-card-clock-outline", "Sube su saldo"),
                            e("mdi2c-cash-plus", "La tienda paga"),
                            e("mdi2c-check-circle-outline", "Registras el abono")),
                    List.of(
                            p("mdi2c-credit-card-clock-outline", "El saldo",
                                    "Es lo que cada sucursal debe por la mercancía que se le mandó a crédito."),
                            p("mdi2c-cash-plus", "«Registrar abono»",
                                    "Cuando paga, elige la sucursal y escribe cuánto. Con «La mitad» o «Liquidar todo» se "
                                            + "llena solo."),
                            p("mdi2h-history", "Sus movimientos",
                                    "Toca una sucursal para ver cada surtido, abono y nota de crédito.")))),

            Map.entry("gastos", new Guia("Gastos",
                    "Aquí anotas lo que se paga en cada sucursal: renta, luz, sueldos extra, transporte. Se "
                            + "restan de las ganancias para saber cuánto se ganó de verdad.",
                    List.of(e("mdi2c-cash-minus", "Pagas algo"),
                            e("mdi2p-plus-circle-outline", "«Nuevo gasto»"),
                            e("mdi2f-form-textbox", "Sucursal, tipo y monto"),
                            e("mdi2c-chart-line", "Se resta de la utilidad")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Anotar un gasto",
                                    "Pulsa «Nuevo gasto», elige la sucursal, el tipo de gasto y escribe cuánto y cuándo."),
                            p("mdi2r-repeat", "Fijo o variable",
                                    "Fijo es lo que se paga siempre (renta). Variable, lo que cambia (una reparación)."),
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
                                    "Empieza en «Hoy». Cambia «Del» y «al», o usa el botón de atajos (esta semana, "
                                            + "este mes…). Arriba eliges una sucursal o todas."),
                            p("mdi2m-magnify", "Busca una venta",
                                    "Escribe el folio del ticket, el nombre del cajero o la forma de pago."),
                            p("mdi2c-close-circle-outline", "«Solo canceladas»",
                                    "Muestra solo las ventas que se cancelaron, para revisar quién lo hizo y por qué."),
                            p("mdi2r-receipt", "«Ver ticket»",
                                    "Abre el ticket completo de la venta: qué se vendió, cuánto y cómo pagaron. Puedes "
                                            + "volver a imprimirlo."),
                            p("mdi2f-file-excel-outline", "Pásalo a Excel",
                                    "El botón de Excel de la barra guarda la lista tal como la estás viendo.")))),

            Map.entry("cortes", new Guia("Cortes de caja",
                    "Aquí ves los cierres de caja de cada turno: cuánto se vendió, cuánto efectivo debía haber "
                            + "y si al contar faltó o sobró.",
                    List.of(e("mdi2c-cash-register", "El cajero vende"),
                            e("mdi2c-calculator-variant-outline", "Hace su corte"),
                            e("mdi2s-scale-balance", "Se compara con lo esperado"),
                            e("mdi2e-eye-outline", "Aquí lo revisas")),
                    List.of(
                            p("mdi2s-storefront-outline", "Elige sucursal y fecha",
                                    "Arriba escoge qué tienda y qué días quieres revisar."),
                            p("mdi2s-scale-balance", "Faltante o sobrante",
                                    "Si el cajero contó menos efectivo del que debía haber, sale en rojo como faltante. "
                                            + "Si contó de más, como sobrante."),
                            p("mdi2r-receipt", "El detalle",
                                    "Toca un corte para ver sus ventas, entradas y salidas de efectivo y su ticket.")))),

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
                                            + "puesto y sucursal) o «En un camión» (si es chofer, su ruta y su PIN)."),
                            p("mdi2c-clock-outline", "«Horario»",
                                    "Si le pones horario, solo puede entrar en esas horas. Si intenta fuera, te llega un "
                                            + "aviso para que decidas."),
                            p("mdi2k-key-outline", "«Contraseña»",
                                    "Si alguien la olvidó, pónle una nueva aquí."),
                            p("mdi2w-web", "El globo: «Cuenta web»",
                                    "Está en su renglón y en su panel. Ahí le das un correo y una contraseña para que "
                                            + "entre a la página web."),
                            p("mdi2c-cloud-check-outline", "Sirve en todas las cajas",
                                    "Créalo en una caja conectada («Al día») y en segundos podrá entrar en cualquier "
                                            + "computadora.")))),

            Map.entry("nomina", new Guia("Nómina",
                    "Aquí anotas el pago de cada empleado por semana (de lunes a domingo): su salario y su comida.",
                    List.of(e("mdi2c-calendar-week", "Eliges la semana"),
                            e("mdi2a-account-cash-outline", "Capturas lo de cada quien"),
                            e("mdi2c-content-save-outline", "Guardas")),
                    List.of(
                            p("mdi2c-calendar-week", "Elige la semana",
                                    "Arriba escoge la semana que vas a pagar."),
                            p("mdi2a-account-cash-outline", "«Capturar nómina»",
                                    "Para una persona: escribe su salario y su comida de esa semana."),
                            p("mdi2t-table-edit", "«Capturar la semana»",
                                    "Para todos de una vez: sale una tabla con todos los empleados; llénala y pulsa "
                                            + "«Guardar la semana».")))),

            Map.entry("comisiones", new Guia("Comisiones",
                    "Aquí defines premios para los vendedores: por llegar a una meta o por cada producto vendido. "
                            + "El sistema calcula cuánto le toca a cada quien.",
                    List.of(e("mdi2p-plus-circle-outline", "«Nueva regla»"),
                            e("mdi2t-target", "Pones la meta y el premio"),
                            e("mdi2c-cash-register", "Venden"),
                            e("mdi2c-calculator", "«Calcular»")),
                    List.of(
                            p("mdi2p-plus-circle-outline", "Crear una regla",
                                    "Pulsa «Nueva regla». Elige si es por meta de venta, por meta de un producto o por "
                                            + "cada pieza vendida, y cuánto se paga."),
                            p("mdi2c-calculator", "«Calcular»",
                                    "Elige el periodo y pulsa «Calcular»: sale cuánto ganó cada empleado.")))),

            Map.entry("indicadores", new Guia("Indicadores",
                    "Aquí ves cómo va el negocio en números: cuánto se vende, cuánto se gana y qué productos "
                            + "se venden más.",
                    List.of(e("mdi2c-calendar-range", "Eliges el periodo"),
                            e("mdi2s-storefront-outline", "Eliges la sucursal"),
                            e("mdi2c-chart-line", "Lees los números")),
                    List.of(
                            p("mdi2c-calendar-range", "Elige el periodo y la sucursal",
                                    "Con los botones «Hoy», «Esta semana», «Este mes» o «Mes anterior», o con tus propias "
                                            + "fechas. Arriba eliges qué sucursal ver."),
                            p("mdi2c-chart-line", "Las tarjetas de arriba",
                                    "Cuánto se vendió, cuánto se ganó después de gastos, cuántos tickets y cómo vas contra "
                                            + "la meta del día."),
                            p("mdi2c-chart-bar", "Las gráficas",
                                    "La venta por día o por mes, por marca y la comparación entre sucursales, para ver "
                                            + "cuál va mejor.")))),

            Map.entry("historial", new Guia("Historial",
                    "Aquí queda todo lo que se hace en el sistema: quién lo hizo, cuándo y desde qué "
                            + "sucursal. Sirve para aclarar dudas.",
                    List.of(e("mdi2g-gesture-tap", "Alguien hace algo"),
                            e("mdi2h-history", "Queda anotado"),
                            e("mdi2m-magnify", "Aquí lo buscas")),
                    List.of(
                            p("mdi2m-magnify", "Busca",
                                    "Escribe un folio, un usuario o una palabra para encontrar la acción."),
                            p("mdi2c-calendar-range", "Filtra por fecha",
                                    "Usa «Periodo» para ver solo un día o una semana."),
                            p("mdi2l-lock-outline", "No se puede borrar",
                                    "Nada de lo que aparece aquí se puede cambiar ni borrar.")))),

            // ------------------------------------------------------------------ supervisor

            Map.entry("sup.cortes", new Guia("Cortes de caja",
                    "Aquí cierras la caja al terminar el turno y revisas los cortes anteriores de tu sucursal.",
                    List.of(e("mdi2c-cash", "Cuentas el efectivo"),
                            e("mdi2c-calculator-variant-outline", "«Hacer corte»"),
                            e("mdi2s-scale-balance", "El sistema compara"),
                            e("mdi2r-receipt", "Sale el ticket del corte")),
                    List.of(
                            p("mdi2c-calculator-variant-outline", "«Hacer corte»",
                                    "Cuenta el efectivo de la caja y escríbelo. El sistema lo compara con lo que debería "
                                            + "haber según las ventas."),
                            p("mdi2s-scale-balance", "Faltante o sobrante",
                                    "Si falta dinero sale en rojo; si sobra, también se anota. Revisa antes de confirmar."),
                            p("mdi2h-history", "Cortes anteriores",
                                    "Abajo están los cortes de días pasados. Toca uno para ver su detalle.")))),

            Map.entry("sup.recepcion", new Guia("Recepción",
                    "Cuando llega mercancía del almacén, aquí confirmas lo que llegó. Hasta que lo recibes, no "
                            + "se suma a tu inventario.",
                    List.of(e("mdi2t-truck-outline", "Llega el chofer"),
                            e("mdi2b-barcode-scan", "Verificas con escáner"),
                            e("mdi2a-alert-outline", "Marcas lo que faltó o se dañó"),
                            e("mdi2c-check-circle-outline", "«Recibir»"),
                            e("mdi2s-storefront-outline", "Ya está en tu tienda")),
                    List.of(
                            p("mdi2t-truck-outline", "Elige el surtido",
                                    "En la lista están los surtidos que vienen en camino. Toca el que llegó."),
                            p("mdi2b-barcode-scan", "«Verificar con escáner»",
                                    "Escanea cada producto que bajas del camión (o los códigos que te enseña el teléfono "
                                            + "del chofer). El sistema va contando y te dice si está completo."),
                            p("mdi2c-check-all", "«Llegó completo»",
                                    "Si todo llegó bien, este botón lo marca todo de una vez."),
                            p("mdi2a-alert-outline", "Si algo faltó o se dañó",
                                    "Escribe cuánto llegó bien y marca por qué: «No llegó» o «Llegó dañado». El "
                                            + "administrador recibe el aviso para aclararlo."),
                            p("mdi2c-check-circle-outline", "«Recibir»",
                                    "Confirma. La mercancía se suma a tu inventario y ya se puede vender.")))),

            Map.entry("sup.ajustes", new Guia("Ajustes",
                    "Aquí corriges las existencias de tu tienda cuando no coinciden: lo que caducó, se rompió o "
                            + "sobró. Cada ajuste queda registrado con su motivo.",
                    List.of(e("mdi2c-clipboard-search-outline", "Cuentas"),
                            e("mdi2s-scale-unbalanced", "No coincide"),
                            e("mdi2c-clipboard-edit-outline", "«Nuevo ajuste» con su motivo"),
                            e("mdi2c-check-circle-outline", "Queda correcto")),
                    List.of(
                            p("mdi2c-clipboard-edit-outline", "«Nuevo ajuste»",
                                    "Elige el producto, escribe cuánto sobra (+) o falta (−) y el motivo: caducado, "
                                            + "dañado, faltante, sobrante o cortesía."),
                            p("mdi2b-barcode-scan", "«Conteo con escáner»",
                                    "Escanea todo lo que hay en el anaquel; al final el sistema ajusta solo las diferencias."),
                            p("mdi2s-swap-horizontal", "Transformaciones",
                                    "Cuando un producto se convierte en otro (un queso que se rebana), registra cuánto "
                                            + "sale de uno y cuánto entra del otro.")))),

            Map.entry("sup.devoluciones", new Guia("Devoluciones",
                    "Aquí ves lo que los clientes regresaron en las cajas de tu tienda.",
                    List.of(e("mdi2a-account-outline", "El cliente regresa algo"),
                            e("mdi2k-keyboard-return", "En la caja: F7"),
                            e("mdi2e-eye-outline", "Aquí lo revisas")),
                    List.of(
                            p("mdi2k-keyboard-return", "¿Cómo se hace una devolución?",
                                    "En la caja pulsa F7, busca el ticket de la venta y elige qué se regresa."),
                            p("mdi2e-eye-outline", "Aquí solo se consulta",
                                    "Ves cada devolución con su ticket, quién la hizo y el motivo. Usa «Periodo» para "
                                            + "filtrar por fecha.")))),

            Map.entry("sup.productos", new Guia("Productos",
                    "Aquí consultas lo que tiene tu tienda: cuánto queda de cada producto y a qué precio se vende.",
                    List.of(e("mdi2m-magnify", "Buscas el producto"),
                            e("mdi2e-eye-outline", "Ves existencia y precio")),
                    List.of(
                            p("mdi2m-magnify", "Busca",
                                    "Escribe el nombre o escanea el producto."),
                            p("mdi2f-filter-outline", "Filtra por estado",
                                    "«En mínimo»: se están acabando y el sistema ya los pidió al almacén. «Agotados»: ya no "
                                            + "hay. «Para ofertar»: llevan tiempo sin venderse, conviene ofrecerlos."),
                            p("mdi2i-information-outline", "Solo consulta",
                                    "Aquí no se cambia nada: la existencia baja con cada venta y sube al recibir surtidos.")))),

            Map.entry("sup.indicadores", new Guia("Indicadores",
                    "Aquí ves cómo va tu tienda: cuánto vende, cuántos tickets y qué se vende más.",
                    List.of(e("mdi2c-calendar-range", "Eliges el periodo"),
                            e("mdi2c-chart-line", "Lees los números")),
                    List.of(
                            p("mdi2c-calendar-range", "Elige el periodo",
                                    "Con los botones «Hoy», «Esta semana», «Este mes» o «Mes anterior»."),
                            p("mdi2c-chart-line", "Las tarjetas",
                                    "Cuánto vendió tu tienda, cuántos tickets y cómo va contra su meta del día."),
                            p("mdi2c-chart-bar", "Las gráficas",
                                    "La venta por día y por marca, para ver qué días y qué productos se venden más.")))),

            Map.entry("sup.accesos", new Guia("Accesos",
                    "Aquí aparecen los empleados de tu tienda que quisieron entrar fuera de su horario. Tú "
                            + "decides si los dejas entrar.",
                    List.of(e("mdi2a-account-clock-outline", "Alguien llega fuera de horario"),
                            e("mdi2l-lock-outline", "El sistema no lo deja entrar"),
                            e("mdi2l-lock-open-outline", "Tú pulsas «Dar acceso»"),
                            e("mdi2l-login", "Vuelve a intentar y entra")),
                    List.of(
                            p("mdi2a-account-lock-outline", "Quién quiso entrar",
                                    "Ves su nombre, a qué hora lo intentó y cuál es su horario."),
                            p("mdi2l-lock-open-outline", "«Dar acceso»",
                                    "Si está bien que trabaje, púlsalo y dile que vuelva a intentar. El permiso sirve una "
                                            + "sola vez."),
                            p("mdi2c-clock-outline", "Si pasa seguido",
                                    "Pide al administrador que le cambie el horario en Usuarios.")))));
}
