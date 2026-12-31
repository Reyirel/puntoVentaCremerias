package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.Modo;
import com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.Paso;
import javafx.scene.Node;
import javafx.scene.Parent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.boton;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.campo;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.clase;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.id;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.indicacion;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.padre;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.primero;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.tabla;
import static com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado.texto;

/**
 * Convierte la guía de cada pantalla ({@link GuiasPantallas}) en un recorrido sobre la pantalla real:
 * cada punto señala su botón o su parte, y en los trabajos principales (alta de usuario, de producto,
 * surtido, compra, cobrar) la persona lo hace ella misma, paso por paso, dentro de la ventana real.
 */
public final class RecorridosGuiados {

    private RecorridosGuiados() {
    }

    /** A dónde apunta un punto de la guía, si lo hace la persona y qué pasos siguen dentro de su ventana. */
    private record Destino(Function<Parent, Node> objetivo, Modo modo, String texto, List<Paso> antes,
                           List<Paso> despues) {
        static Destino ver(Function<Parent, Node> objetivo) {
            return new Destino(objetivo, Modo.VER, null, List.of(), List.of());
        }

        static Destino hacer(Function<Parent, Node> objetivo, String texto, Paso... despues) {
            return new Destino(objetivo, Modo.HACER, texto, List.of(), List.of(despues));
        }

        Destino conAntes(Paso... pasos) {
            return new Destino(objetivo, modo, texto, List.of(pasos), despues);
        }
    }

    private static Paso mira(Function<Parent, Node> objetivo, String icono, String titulo, String texto) {
        return new Paso(objetivo, icono, titulo, texto, Modo.VER, null);
    }

    private static Paso haz(Function<Parent, Node> objetivo, String icono, String titulo, String texto) {
        return new Paso(objetivo, icono, titulo, texto, Modo.HACER, null);
    }

    /** Último paso dentro de una ventana de alta: practicar sin guardar nada. */
    private static Paso cerrarPractica(String botonGuardar) {
        return haz(boton("Cancelar"), "mdi2c-close-circle-outline", "Para practicar: «Cancelar»",
                "Ya viste cómo se llena. Pulsa «Cancelar» para cerrar sin guardar. Cuando sea de verdad, "
                        + "llena todo y pulsa «" + botonGuardar + "».");
    }

    private static final Destino OMITIR = new Destino(null, Modo.VER, null, List.of(), List.of());

    private static final Map<String, Map<String, Destino>> DESTINOS = Map.ofEntries(
            Map.entry("caja", caja()),
            Map.entry("sup.caja", caja()),
            Map.entry("caducidades", Map.of(
                    "Anótala al comprar", Destino.ver(null),
                    "Lo que ya tenías", Destino.ver(texto("Sin fecha")),
                    "Si está por caducar", Destino.ver(tabla()),
                    "Si ya caducó", Destino.ver(primero(boton("Sacar del inventario"), tabla())))),
            Map.entry("paquetes", Map.of(
                    "Primero es un producto", Destino.ver(null),
                    "Qué lleva", Destino.ver(primero(boton("Cambiar lo que lleva"), boton("Nuevo paquete"))),
                    "Armar", Destino.ver(primero(boton("Armar"), tabla())),
                    "Fíjate en el número", Destino.ver(null))),
            Map.entry("sobra", Map.of(
                    "«Vender unos días más»", Destino.ver(primero(boton("Vender unos días más"), clase("segmentado"))),
                    "«Mandar…»", Destino.ver(primero(boton("Mandar"), tabla())),
                    "«Ninguna lo necesita»", Destino.ver(primero(texto("Ninguna lo necesita"), texto("Conviene mandar a"))),
                    "«Quedó de temporada»", Destino.ver(clase("segmentado")))),
            Map.entry("no-cuadro", Map.of(
                    "Revísalo cada semana", Destino.ver(boton("Elegir el periodo")),
                    "«Sin anotar»", Destino.ver(primero(texto("Lo preparó"), texto("Quién lo preparó"))),
                    "«Falta aclarar»", Destino.ver(primero(texto("Falta aclarar"), texto("Se decidió"))))),
            Map.entry("pago", Map.of(
                    "Cambia el porcentaje", Destino.ver(id("pago-porcentaje")),
                    "Quien no vende", Destino.ver(tabla()))),
            Map.entry("comparar", Map.of(
                    "Contra qué comparar", Destino.ver(clase("segmentado")),
                    "Fíjate en los kilos", Destino.ver(texto("Cambio en kilos")),
                    "Crecer 25 %", Destino.ver(primero(boton("Usar +25"), texto("Para crecer"), tabla())),
                    "«Sin datos»", Destino.ver(tabla()))),
            Map.entry("cierre", Map.of(
                    "De dónde sale", Destino.ver(texto("Se venderá")),
                    "Lo que falta pagar", Destino.ver(texto("Falta pagar")),
                    "Si sale en rojo", Destino.ver(texto("Le quedará")),
                    "Es un cálculo", Destino.ver(tabla()))),
            Map.entry("mayoreo", Map.of(
                    "Descuento", Destino.ver(texto("Descuento que diste")),
                    "Ganancia", Destino.ver(texto("Ganancia")),
                    "«Sin costo»", Destino.ver(tabla()))),
            Map.entry("asistencia", Map.of(
                    "Si no debía contar como falta", Destino.ver(tabla()),
                    "Elige las fechas", Destino.ver(boton("Elegir el periodo")),
                    "Día por día", Destino.ver(tabla()),
                    "Sin horario", Destino.ver(tabla()),
                    "Salidas a comer", Destino.ver(tabla()),
                    "«Nadie entró ese día»", Destino.ver(tabla()),
                    "Cada quien con su usuario", Destino.ver(null))),
            Map.entry("quien-gana", Map.of(
                    "Cómo se reparte", Destino.ver(tabla()),
                    "Lo que se perdió", Destino.ver(tabla()))),
            Map.entry("descargas", Map.of(
                    "El código QR", Destino.ver(primero(boton("Copiar enlace"), texto("Cómo se instala"))))),
            Map.entry("avisos", Map.of(
                    "Cajas sin respaldo", Destino.ver(id("por-hacer")),
                    "Productos sin código o sin categoría", Destino.ver(id("por-hacer")),
                    "Alguien no pudo entrar", Destino.ver(id("por-hacer")),
                    "Productos sin venta", Destino.ver(id("por-hacer")),
                    "«Primeros pasos»", Destino.ver(id("primeros-pasos")),
                    "Cajas sin su corte", Destino.ver(id("por-hacer")))),
            Map.entry("productos", Map.ofEntries(
                    Map.entry("Dar de alta un producto", Destino.hacer(boton("Nuevo producto"),
                            "Pulsa «Nuevo producto» para abrir la ventana del alta. Te enseño cada campo.",
                            mira(campo("Nombre"), "mdi2f-form-textbox", "El nombre",
                                    "Escribe el nombre como lo conoce la gente, por ejemplo «Leche entera 1 L»."),
                            mira(campo("Categoría"), "mdi2s-shape-outline", "La categoría",
                                    "Elige una o escribe una nueva. Le pone su ícono y su color al producto."),
                            mira(campo("¿Cómo se vende?"), "mdi2s-scale-balance", "¿Pieza o kilo?",
                                    "«Por pieza» para lo que se cuenta; «Por kilo» para lo que se pesa (queso, crema)."),
                            mira(texto("Presentaciones"), "mdi2b-barcode", "Presentaciones y códigos",
                                    "Cada forma de venderlo: la pieza, la caja de 12… Ponle a cada una su código de "
                                            + "barras para que el escáner la encuentre."),
                            mira(texto("Más opciones"), "mdi2d-dots-horizontal", "Lo demás es opcional",
                                    "Clave, temporada, merma y avisos están aquí guardados. Ábrelo solo si lo "
                                            + "necesitas."),
                            cerrarPractica("Crear producto"))),
                    Map.entry("Etiquetas de precio", Destino.ver(boton("Más acciones"))),
                    Map.entry("Etiqueta «Con su caducidad y su lote»", Destino.ver(boton("Más acciones"))),
                    Map.entry("De temporada, o si pierde peso", Destino.ver(boton("Más acciones"))),
                    Map.entry("Cambiar varios de un jalón", Destino.ver(boton("Marcar varios"))),
                    Map.entry("Presentaciones y código de barras", OMITIR),
                    Map.entry("«¿Dónde se vende?»", Destino.ver(boton("Más acciones"))),
                    Map.entry("«Su historia»", Destino.ver(boton("Más acciones"))),
                    Map.entry("Ya no lo vendes: «Deshabilitar»", Destino.ver(boton("Más acciones"))),
                    Map.entry("Muchos parecidos: «Duplicar»", Destino.ver(boton("Más acciones"))),
                    Map.entry("Buscar y editar", Destino.ver(indicacion("Buscar"))))),
            Map.entry("precios", Map.of(
                    "«Por cantidad» o «Por importe»", Destino.ver(texto("Mayoreo")),
                    "La ganancia", Destino.ver(tabla()),
                    "Tres tipos de cliente, cada uno con su ganancia", Destino.ver(texto("Público en sucursal")))),
            Map.entry("almacen", Map.of(
                    "¿Son muchos? Con Excel", Destino.ver(boton("Lo que ya tenía")),
                    "Cuánto hay de cada producto", Destino.ver(tabla()),
                    "«Ajustar»", Destino.ver(primero(boton("Ajustar"), boton("Más acciones"))))),
            Map.entry("sucursales", Map.of(
                    "Dar de alta una tienda", Destino.ver(boton("Nueva sucursal")),
                    "«Cómo se le cobra»", Destino.ver(primero(boton("Cómo se le cobra"), tabla())).conAntes(
                            haz(tabla(), "mdi2g-gesture-tap", "Elige una sucursal",
                                    "Toca una de tus tiendas en la lista: a la derecha salen sus datos y sus pasos.")),
                    "Editar o dar de baja", Destino.ver(primero(boton("Más acciones"), boton("Editar"))))),
            Map.entry("productos-sucursal", Map.of(
                    "Cambiar un precio", Destino.ver(tabla()),
                    "Qué dice cada letrero", Destino.ver(tabla()),
                    "Cuatro vistas de la misma lista", Destino.ver(clase("segmentado")),
                    "Muchos de una vez: «Cambiar con Excel»", Destino.ver(boton("Cambiar con Excel")),
                    "Busca y filtra", Destino.ver(indicacion("Buscar")),
                    "Las existencias se mueven solas", Destino.ver(tabla()))),
            Map.entry("limites", Map.of(
                    "Máximo en 0", Destino.ver(tabla()),
                    "Nada cambia hasta que guardas", Destino.ver(tabla()),
                    "Escribe los números", Destino.ver(tabla()))),
            Map.entry("ordenes", Map.of(
                    "Si ya no le falta", Destino.ver(tabla()),
                    "Cada pedido", Destino.ver(tabla()),
                    "«Surtir…»", Destino.ver(tabla()),
                    "Si no alcanza para todas", Destino.ver(texto("En el almacén")),
                    "Rechazar", Destino.ver(primero(boton("Rechazar"), tabla())))),
            Map.entry("devoluciones", Map.of(
                    "«Descontarle a la sucursal lo que devuelve»", Destino.ver(boton("Devolución de sucursal")),
                    "Las de clientes se hacen en la caja", Destino.ver(texto("De clientes")),
                    "Filtra por fecha", Destino.ver(boton("Elegir el periodo")))),
            Map.entry("credito", Map.of(
                    "«Ya lo recibí»", Destino.ver(primero(boton("Ya lo recibí"), tabla())),
                    "Si anotaste mal un abono", Destino.ver(tabla()),
                    "El saldo", Destino.ver(tabla()),
                    "Sus movimientos", Destino.ver(tabla()))),
            Map.entry("gastos", Map.of(
                    "Fijo o variable", Destino.ver(boton("Nuevo gasto")),
                    "Varios seguidos", Destino.ver(boton("Nuevo gasto")),
                    "Anotar un gasto", Destino.ver(boton("Nuevo gasto")))),
            Map.entry("nomina", Map.of(
                    "Descontar faltas", Destino.ver(boton("Capturar la semana")),
                    "Elige la sucursal y el mes", Destino.ver(indicacion("Elige la sucursal")))),
            Map.entry("distribuidores", Map.of(
                    "Cambiar rol, ruta o PIN", Destino.ver(boton("Cambiar rol")),
                    "Dar de baja", Destino.ver(boton("Más acciones")))),
            Map.entry("cajas", Map.of(
                    "En línea", Destino.ver(padre(texto("En línea"))),
                    "Desconectada", Destino.ver(padre(texto("Desconectadas"))),
                    "Con cambios por subir", Destino.ver(padre(texto("Con cambios por subir"))),
                    "Sin actualizar", Destino.ver(padre(texto("Sin actualizar"))))),
            Map.entry("indicadores", Map.of(
                    "Elige el periodo y la sucursal", Destino.ver(clase("segmentado")),
                    "Las tarjetas de arriba", Destino.ver(primero(padre(clase("kpi")), indicacion("Elige la sucursal"))),
                    "Pon la meta del mes", Destino.ver(primero(boton("Capturar meta"), boton("Editar meta"),
                            texto("Meta del mes"), indicacion("Elige la sucursal"))),
                    "Las gráficas", Destino.ver(primero(padre(clase("leyenda-grafica")), tabla())))),
            Map.entry("sup.indicadores", Map.of(
                    "Elige el periodo", Destino.ver(clase("segmentado")),
                    "Las tarjetas", Destino.ver(padre(clase("kpi"))),
                    "Las gráficas", Destino.ver(padre(clase("leyenda-grafica"))))),
            Map.entry("ventas", Map.of(
                    "Elige las fechas y la sucursal", Destino.ver(boton("Elegir el periodo")),
                    "Busca una venta", Destino.ver(indicacion("Buscar")),
                    "«Ver ticket»", Destino.ver(tabla()),
                    "Pásalo a Excel o PDF", Destino.ver(boton("Excel")))),
            Map.entry("cortes", Map.of(
                    "Cajas abiertas", Destino.ver(texto("Cajas abiertas")),
                    "Elige la sucursal y el día", Destino.ver(texto("Cortes realizados")),
                    "Faltante o sobrante", Destino.ver(texto("Diferencia")),
                    "El detalle", Destino.ver(tabla()))),
            Map.entry("comisiones", Map.of(
                    "«Vale solo en unas fechas»", Destino.ver(boton("Nueva comisión")),
                    "«Qué cuenta»: por caja o por pieza", Destino.ver(boton("Nueva comisión")),
                    "«La ganan entre todos los de la tienda»", Destino.ver(boton("Nueva comisión")),
                    "«Ponerle un tope»", Destino.ver(boton("Nueva comisión")),
                    "«No se junta con otras»", Destino.ver(boton("Nueva comisión")),
                    "«Marcar todo pagado»", Destino.ver(primero(boton("Marcar todo pagado"), texto("Comisiones ganadas"))),
                    "Crear una comisión", Destino.ver(boton("Nueva comisión")),
                    "«Por ganancia»", Destino.ver(boton("Nueva comisión")),
                    "«Cuánto les falta»", Destino.ver(texto("Cuánto les falta")),
                    "«Comisiones ganadas»", Destino.ver(texto("Comisiones ganadas")))),
            Map.entry("historial", Map.of(
                    "Elige de qué", Destino.ver(clase("pestanas")),
                    "Toca un renglón", Destino.ver(tabla()),
                    "Busca", Destino.ver(clase("campo-busqueda-admin")),
                    "Filtra por fecha", Destino.ver(boton("Elegir el periodo")),
                    "No se puede borrar", Destino.ver(tabla()))),
            Map.entry("ajustes", Map.of(
                    "Convertir productos", Destino.ver(texto("Convertir productos")))),
            Map.entry("sup.recepcion", Map.of(
                    "Elige el surtido", Destino.hacer(boton("Recibir"),
                            "Pulsa «Recibir» en el surtido que llegó. Te enseño cómo se confirma.",
                            mira(clase("recepcion-llego"), "mdi2c-clipboard-check-outline", "Cuenta cada producto",
                                    "Escribe cuánto llegó bien, o pulsa «Llegó completo» (o la tecla +) si ya lo contaste y "
                                            + "está todo. Si no llegó nada, pon 0."),
                            mira(clase("recepcion-buscar"), "mdi2b-barcode-scan", "Escanea o busca",
                                    "Escanea lo que bajas del camión (o los códigos que te enseña el teléfono del chofer) y se "
                                            + "va contando solo. También puedes escribir parte del nombre y Enter para ir a ese "
                                            + "producto."),
                            mira(clase("recepcion-llego"), "mdi2a-alert-outline", "Si algo faltó o se dañó",
                                    "Escribe solo lo que llegó bien y marca por qué faltó: «No llegó» o "
                                            + "«Llegó dañado». El administrador recibe el aviso para aclararlo."),
                            mira(boton("Llegó algo que no venía"), "mdi2p-package-variant-closed-plus", "Si bajaron algo de más",
                                    "Si llegó algo que no está en la lista, pulsa aquí y anota qué y cuánto. Apártalo: la sede decide."),
                            mira(boton("Confirmar lo que llegó"), "mdi2c-check-circle-outline", "Confirma",
                                    "Cuando ya contaste todo, pulsa aquí. Con faltantes, este mismo botón dice «Confirmar "
                                            + "con diferencias»."),
                            cerrarPractica("Confirmar lo que llegó")),
                    "Cuenta cada producto", OMITIR,
                    "Escanea o busca", OMITIR,
                    "Si algo faltó o se dañó", OMITIR,
                    "Si llegó de más o algo equivocado", OMITIR,
                    "Fotos", OMITIR,
                    "Confirma", OMITIR)),
            Map.entry("sup.productos", Map.of(
                    "Busca", Destino.ver(indicacion("Buscar")),
                    "Las pestañas", Destino.ver(clase("pestanas")),
                    "Solo consulta", Destino.ver(tabla()))),
            Map.entry("sup.cortes", Map.of(
                    "Cortes anteriores", Destino.ver(tabla()))),
            Map.entry("sup.devoluciones", Map.of(
                    "Lo que ya se regresó", Destino.ver(tabla()))),
            Map.entry("rutas", Map.of(
                    "El buscador", Destino.ver(indicacion("Buscar ruta")),
                    "Para que salga tu primer camión", Destino.ver(id("rutas-primeros-pasos")),
                    "«Rutas»", Destino.ver(clase("rutas-vistas")))),
            Map.entry("usuarios", Map.of(
                    "«Minutos de tolerancia»", Destino.ver(primero(boton("Horario"), tabla())),
                    "«Días especiales»", Destino.ver(tabla()),
                    "Cómo va en la caja", Destino.ver(tabla()),
                    "Dar de alta a alguien", Destino.hacer(boton("Nuevo usuario"),
                            "Pulsa «Nuevo usuario» para abrir la ventana del alta. Te enseño qué va en cada campo.",
                            mira(campo("¿Qué va a hacer?"), "mdi2t-truck-outline", "¿En una caja o en un camión?",
                                    "«En una caja» para quien cobra o atiende. «En un camión» para un chofer: solo pides su "
                                            + "nombre, su ruta y su PIN."),
                            mira(campo("Nombre completo"), "mdi2a-account-outline", "Su nombre",
                                    "El nombre completo de la persona. Así aparece en los tickets y en los cortes."),
                            mira(campo("Puesto"), "mdi2b-badge-account-outline", "Su puesto",
                                    "«Cajero» vende y cobra. «Supervisor» además autoriza y recibe los surtidos. "
                                            + "«Administrador» ve todo."),
                            mira(campo("¿En qué sucursal trabaja?"), "mdi2s-storefront-outline", "Su sucursal",
                                    "La tienda donde trabaja."),
                            mira(campo("Usuario para iniciar"), "mdi2l-login", "Su usuario",
                                    "Con lo que va a entrar, sin espacios. Por ejemplo «mlopez»."),
                            mira(campo("Contraseña"), "mdi2k-key-outline", "Su contraseña",
                                    "Al menos 8 letras o números. Dísela a la persona."),
                            cerrarPractica("Crear usuario")),
                    "«Horario»", Destino.ver(boton("Horario")).conAntes(
                            haz(tabla(), "mdi2g-gesture-tap", "Elige a una persona",
                                    "Toca a cualquier persona de la lista: a la derecha salen sus opciones.")),
                    "El mismo horario para todos", Destino.ver(boton("Horario")),
                    "«Contraseña»", Destino.ver(primero(boton("Contraseña"), tabla())),
                    "Cuenta para la página web", Destino.ver(tabla()))),
            Map.entry("surtidos", Map.of(
                    "Si subió el costo", Destino.ver(boton("Nuevo surtido")),
                    "Cobrarle otro precio a la tienda", Destino.ver(boton("Nuevo surtido")),
                    "Quién lo preparó y quién lo llevó", Destino.ver(boton("Nuevo surtido")),
                    "Armar el surtido", Destino.hacer(boton("Nuevo surtido"),
                            "Pulsa «Nuevo surtido» para abrir la ventana. Te enseño cómo se arma.",
                            mira(indicacion("Elige la sucursal"), "mdi2s-storefront-outline", "¿A dónde va?",
                                    "Elige la sucursal o la ruta que recibe la mercancía."),
                            mira(indicacion("Escanea el código"), "mdi2b-barcode-scan", "Escanea lo que subes",
                                    "Cada lectura suma uno; una caja de 12 suma 12 y «3*código» suma tres."),
                            mira(boton("Agregar lo que le falta"), "mdi2a-arrow-collapse-up", "El atajo",
                                    "Sale cuando esa sucursal tiene productos en su mínimo: los agrega con lo que les falta. Puedes cambiar las cantidades."),
                            mira(boton("Verificar la carga"), "mdi2c-clipboard-check-outline", "Revisa la carga",
                                    "En cuanto agregas productos sale «Verificar la carga con escáner»: escaneas lo que "
                                            + "sube al camión y te dice qué está completo y qué falta."),
                            mira(boton("Surtir"), "mdi2t-truck-delivery-outline", "Surtir",
                                    "Al terminar, «Surtir» saca la mercancía del almacén, imprime el ticket y el QR del chofer."),
                            cerrarPractica("Surtir")),
                    "Atajo: lo que está en su mínimo", OMITIR,
                    "Revisa la carga", OMITIR,
                    "El costo del envío", Destino.ver(boton("Nuevo surtido")),
                    "Surtir y el QR para el chofer", Destino.ver(tabla()),
                    "La sucursal lo recibe", Destino.ver(tabla()))),
            Map.entry("compras", Map.of(
                    "Mercancía de regalo", Destino.ver(boton("Nueva compra")),
                    "Registrar una compra", Destino.hacer(boton("Nueva compra"),
                            "Pulsa «Nueva compra» para abrir la ventana. Te enseño cómo se registra.",
                            mira(indicacion("Elige el proveedor"), "mdi2t-truck-outline", "El proveedor",
                                    "Quién te trajo la mercancía. Si es nuevo, lo agregas ahí mismo."),
                            mira(indicacion("Ej. Factura"), "mdi2f-file-document-outline", "Su nota o factura",
                                    "El número del papel que te dejó, para encontrarla después."),
                            mira(indicacion("Escribe o escanea un producto"), "mdi2b-barcode-scan", "Lo que llegó",
                                    "Escanea o busca cada producto y escribe cuántos llegaron y a qué costo."),
                            mira(boton("Registrar compra"), "mdi2c-check-circle-outline", "Registrar",
                                    "Al registrar, la mercancía entra al almacén y su costo sirve para el precio."),
                            cerrarPractica("Registrar compra")),
                    "Agregar lo que llegó", OMITIR,
                    "«Leer factura» lo escribe por ti", Destino.ver(boton("Nueva compra")),
                    "«Devolver al proveedor»", Destino.ver(primero(boton("Devolver al proveedor"),
                            boton("Más acciones"), tabla())))));

    private static Map<String, Destino> caja() {
        return Map.of(
                "Tu turno se abre solo", Destino.ver(padre(id("infoTurno"))),
                "Agrega los productos", Destino.hacer(id("campoBusqueda"),
                        "Escanea un producto, o escribe su nombre (por ejemplo «leche») y pulsa Enter. Así se agrega "
                                + "a la venta. Con el buscador vacío salen los más vendidos."),
                "¿Cuántos? Cambia la cantidad", Destino.ver(id("tablaCarrito")),
                "El precio de caja se pone solo", Destino.ver(primero(id("tarjetaUltimo"), id("tablaCarrito"))),
                "Cobra con F12", Destino.ver(id("botonCobrar")),
                "Si el cliente se espera: F3 y F4", Destino.ver(id("accion-F3")),
                "Los demás botones y sus teclas", Destino.ver(id("gridAcciones")),
                "Al terminar: tu corte (F9)", Destino.ver(id("accion-F9")));
    }

    /** El dibujo animado con que empieza cada pantalla; las demás usan sus etapas ({@link Ilustraciones#etapas}). */
    private static final Map<String, Supplier<Ilustraciones.Escena>> ESCENAS = Map.ofEntries(
            Map.entry("caja", Ilustraciones::escanear),
            Map.entry("sup.caja", Ilustraciones::escanear),
            Map.entry("avisos", Ilustraciones::avisos),
            Map.entry("almacen", Ilustraciones::peps),
            Map.entry("surtidos", Ilustraciones::surtido),
            Map.entry("ordenes", Ilustraciones::verificarCarga),
            Map.entry("productos-sucursal", Ilustraciones::asignar),
            Map.entry("limites", Ilustraciones::asignar),
            Map.entry("rutas", Ilustraciones::ruta),
            Map.entry("cajas", Ilustraciones::estadoCajas),
            Map.entry("cortes", Ilustraciones::corte),
            Map.entry("sup.cortes", Ilustraciones::corte),
            Map.entry("indicadores", Ilustraciones::indicadores),
            Map.entry("sup.indicadores", Ilustraciones::indicadores),
            Map.entry("sup.recepcion", Ilustraciones::recepcionEscaner));

    private static final Pattern ENTRE_COMILLAS = Pattern.compile("«([^»]+)»");

    /** Los pasos del recorrido de una pantalla, o lista vacía si no tiene guía. */
    public static List<Paso> de(String clave) {
        GuiasPantallas.Guia guia = GuiasPantallas.de(clave);
        if (guia == null) {
            return List.of();
        }
        Map<String, Destino> destinos = DESTINOS.getOrDefault(clave, Map.of());
        List<Paso> pasos = new ArrayList<>();
        pasos.add(new Paso(null, null, "¿Para qué sirve " + guia.pantalla() + "?",
                guia.paraQue() + " Te enseño cada parte en la pantalla de verdad.",
                Modo.VER, ESCENAS.getOrDefault(clave, () -> Ilustraciones.etapas(guia.flujo()))));
        for (GuiasPantallas.Punto p : guia.puntos()) {
            Destino d = destinos.get(p.titulo());
            if (d == OMITIR) {
                continue;
            }
            if (d == null) {
                d = Destino.ver(automatico(p.titulo()));
            }
            pasos.addAll(d.antes());
            pasos.add(new Paso(d.objetivo(), p.icono(), p.titulo(), d.texto() != null ? d.texto() : p.texto(),
                    d.modo(), null));
            d.despues().forEach(paso -> pasos.add(paso.dentroDeVentana()));
        }
        pasos.add(new Paso(null, "mdi2c-check-circle-outline", "¡Listo!",
                "Ya conoces " + guia.pantalla() + ". Para volver a ver este recorrido "
                        + (clave.endsWith("caja") ? "abre el menú de tu nombre, arriba a la derecha, y elige «Cómo se usa esta pantalla»"
                        : "pulsa «¿Cómo se usa?» arriba a la derecha") + ". Y en «Guías», abajo, eliges qué quieres hacer y te enseña cómo.", Modo.VER, null));
        return pasos;
    }

    /** Para pruebas: destinos escritos para un punto que ya no está en su guía (ya no se verían). */
    static List<String> destinosSinPunto() {
        List<String> sobran = new ArrayList<>();
        DESTINOS.forEach((clave, destinos) -> destinos.keySet().stream()
                .filter(t -> GuiasPantallas.de(clave) == null
                        || GuiasPantallas.de(clave).puntos().stream().noneMatch(p -> p.titulo().equals(t)))
                .forEach(t -> sobran.add(clave + ": " + t)));
        return sobran;
    }

    /** Sin destino escrito a mano: si el título nombra algo entre «», se señala ese botón o ese texto. */
    private static Function<Parent, Node> automatico(String titulo) {
        Matcher m = ENTRE_COMILLAS.matcher(titulo);
        if (!m.find()) {
            return null;
        }
        String nombre = m.group(1).replace("…", "").strip();
        return primero(boton(nombre), texto(nombre));
    }
}
