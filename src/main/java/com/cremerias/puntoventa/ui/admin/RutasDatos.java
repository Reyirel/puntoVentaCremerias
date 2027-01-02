package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.sync.ErrorNube;
import com.cremerias.puntoventa.sync.Nube;
import com.cremerias.puntoventa.sync.NubeAdmin;
import com.cremerias.puntoventa.sync.PanelNube;
import com.cremerias.puntoventa.util.Cantidades;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

import static com.cremerias.puntoventa.ui.admin.NubeJson.centavos;
import static com.cremerias.puntoventa.ui.admin.NubeJson.centavosONulo;
import static com.cremerias.puntoventa.ui.admin.NubeJson.decimal;
import static com.cremerias.puntoventa.ui.admin.NubeJson.entero;
import static com.cremerias.puntoventa.ui.admin.NubeJson.enteroONulo;
import static com.cremerias.puntoventa.ui.admin.NubeJson.instante;
import static com.cremerias.puntoventa.ui.admin.NubeJson.si;
import static com.cremerias.puntoventa.ui.admin.NubeJson.texto;

/**
 * Ventas en ruta (camiones): lo que suben los teléfonos de los choferes. Son las mismas consultas y
 * funciones que usa el panel web (migración {@code 20261223090000_venta_en_ruta.sql}). Para leer
 * basta la conexión de la caja; para cambiar algo, la sesión del administrador ({@link PanelNube}).
 */
final class RutasDatos {

    private static final ObjectMapper JSON = new ObjectMapper();

    private RutasDatos() {
    }

    // ------------------------------------------------------------------ registros

    record Jornada(String id, String sucursalId, String ruta, String vehiculo, String chofer, Instant salida,
                   Instant cierre, boolean enRuta, long fondo, Integer kmSalida, Integer kmCierre, long vendido,
                   int ventas, int canceladas, Long efectivoEsperado, Long contado, Long aCargo, Long diferencia,
                   int mermas, long merma, Double lat, Double lng, Instant ultimaUbicacion, String chequeoId,
                   String chequeoResultado, int chequeoFallas) {

        /** Estado del chequeo en palabras: Bien, Con fallas, Falla crítica o Sin chequeo. */
        String chequeo() {
            if (chequeoResultado == null) {
                return "Sin chequeo";
            }
            return switch (chequeoResultado) {
                case "BIEN" -> "Bien";
                case "FALLA_CRITICA" -> "Falla crítica";
                default -> "Con fallas (" + chequeoFallas + ")";
            };
        }
    }

    record VentaRuta(String id, String folio, Instant fecha, long total, boolean cancelada, String metodo,
                     String ticket, String motivo) {
        String metodoTexto() {
            return metodo == null ? "—" : switch (metodo) {
                case "EFECTIVO" -> "Efectivo";
                case "TRANSFERENCIA" -> "Transferencia";
                case "TARJETA" -> "Tarjeta";
                default -> metodo;
            };
        }
    }

    record MermaRuta(String id, Instant fecha, String descripcion, String cantidad, String motivo, long importe,
                     boolean deshecha) {

        MermaRuta yaDeshecha() {
            return new MermaRuta(id, fecha, descripcion, cantidad, motivo, importe, true);
        }
    }

    record Telefono(String id, String terminal, String nombre, String sucursalId, boolean activo, Instant registrado,
                    Instant ultimoContacto, String cuenta) {
    }

    record Ruta(String sucursalId, String nombre, String prefijo, boolean activo, String vehiculoId, String vehiculo,
                List<Telefono> telefonos) {
    }

    record Vehiculo(String id, String numero, String placas, String marca, String modelo, Integer anio, Integer km,
                    String notas, boolean activo, Instant ultimoChequeo, String ultimoResultado) {
        String nombre() {
            return numero + (placas == null || placas.isBlank() ? "" : " · " + placas);
        }

        String descripcion() {
            StringBuilder b = new StringBuilder();
            for (String p : new String[]{marca, modelo, anio == null ? null : String.valueOf(anio)}) {
                if (p != null && !p.isBlank()) {
                    b.append(b.isEmpty() ? "" : " ").append(p);
                }
            }
            return b.toString();
        }
    }

    record Punto(String id, String nombre, String descripcion, boolean critico, int orden, boolean activo) {
    }

    record Chequeo(List<Punto> puntos, boolean bloqueaSalida) {
    }

    record Envio(String id, String tipo, Instant creado, Instant recibido, String error, int intentos, String ruta) {
    }

    /** Un producto que va distinto de lo autorizado: lleva menos, o ya caducó. */
    record VaDistinto(String producto, String unidad, String pedida, String cargada, String motivo, boolean caducado) {
        String texto() {
            return producto + ": lleva " + cantidadMerma(cargada, unidad) + " de " + cantidadMerma(pedida, unidad)
                    + (motivo == null ? "" : " · " + motivo) + (caducado ? " · Ya caducó" : "");
        }
    }

    /** Lo que contó el chofer antes de salir. */
    record Carga(String id, String estado, String chofer, String nota, List<VaDistinto> distinto) {
        boolean esperaPermiso() {
            return "POR_AUTORIZAR".equals(estado);
        }
    }

    /**
     * @param conRevision la nube ya sabe de la revisión de la carga
     * @param noSeEntrego por qué no se pudo dejar la última vez; nulo si no ha pasado
     * @param paraVender  no va a una tienda: es lo que el camión lleva para vender
     */
    record Pedido(String id, String folio, Instant fecha, String sucursal, int productos, String ruta,
                  Instant recibido, boolean conDiferencia, String notas, boolean conRevision, Carga carga,
                  String noSeEntrego, boolean paraVender) {
        boolean esperaPermiso() {
            return recibido == null && ruta != null && carga != null && carga.esperaPermiso();
        }

        boolean loTraeDeRegreso() {
            return recibido == null && ruta != null && noSeEntrego != null;
        }

        String para() {
            return paraVender ? "Para vender en el camión" : sucursal;
        }

        String estado() {
            if (paraVender && recibido != null) {
                return conDiferencia ? "Contada con diferencias" : "Ya la contó";
            }
            if (recibido != null) {
                return conDiferencia ? "Recibido con diferencias" : "Recibido";
            }
            if (ruta == null) {
                return "En el almacén";
            }
            if (loTraeDeRegreso()) {
                return "No se entregó";
            }
            if (esperaPermiso()) {
                return "Espera tu permiso";
            }
            if (carga != null && "RECHAZADA".equals(carga.estado())) {
                return "La está contando otra vez";
            }
            if (paraVender) {
                return "Falta que la cuente";
            }
            return conRevision && carga == null ? "Sin revisar la carga" : "En camino";
        }
    }

    record Respuesta(String punto, boolean critico, String estado, String comentario, String foto) {
    }

    record DetalleChequeo(Instant fecha, Integer km, String resultado, String notas, String vehiculo, String quien,
                          List<Respuesta> respuestas) {
    }

    record Personal(String usuarioId, String rol, String sucursalId, boolean activo, String nombre, String usuario) {
        String rolTexto() {
            return rolRuta(rol);
        }
    }

    static String rolRuta(String rol) {
        return rol == null ? "—" : switch (rol) {
            // «Encargado» ya no se da de alta: hacía lo mismo que un chofer. Quien lo tenía sigue entrando.
            case "CHOFER", "ENCARGADO" -> "Chofer";
            case "ALMACEN" -> "Almacén";
            default -> rol;
        };
    }

    // ------------------------------------------------------------------ lecturas

    private static final int POR_CONSULTA = 1000;

    static List<Jornada> jornadas(Nube nube, Instant desde, Instant hasta, String sucursalId)
            throws IOException, ErrorNube {
        String filtro = "or=(estado.eq.EN_RUTA,and(salida.gte." + PanelNube.codificar(desde.toString())
                + ",salida.lt." + PanelNube.codificar(hasta.toString()) + "))";
        String consulta = "v_ruta_jornadas?select=*&" + filtro
                + (sucursalId == null ? "" : "&sucursal_id=eq." + sucursalId) + "&order=salida.desc,jornada_id&limit=" + POR_CONSULTA;
        // La nube da hasta mil por consulta: con 15 rutas, tres meses son más. Se piden todas.
        List<Jornada> lista = new ArrayList<>();
        int llegaron;
        int desdeFila = 0;
        do {
            llegaron = 0;
            for (JsonNode f : nube.consultar(consulta + "&offset=" + desdeFila)) {
                lista.add(jornadas(f));
                llegaron++;
            }
            desdeFila += llegaron;
        } while (llegaron == POR_CONSULTA);
        return lista;
    }

    static List<VentaRuta> ventas(Nube nube, String jornadaId) throws IOException, ErrorNube {
        List<VentaRuta> lista = new ArrayList<>();
        for (JsonNode f : nube.consultar("v_ruta_ventas?select=id,folio,fecha,total_centavos,estado,metodo,ticket,"
                + "motivo_cancelacion&jornada_id=eq." + jornadaId + "&order=fecha.desc")) {
            lista.add(new VentaRuta(texto(f, "id"), texto(f, "folio"), instante(f, "fecha"), centavos(f, "total_centavos"),
                    "CANCELADA".equals(texto(f, "estado")), texto(f, "metodo"), texto(f, "ticket"),
                    texto(f, "motivo_cancelacion")));
        }
        return lista;
    }

    /** Ventas de ruta cuyo folio contiene el texto (el código que enseña el teléfono). */
    static List<VentaRuta> buscarFolio(Nube nube, String folio) throws IOException, ErrorNube {
        String q = folio.strip().replaceAll("[%_,()*]", "");
        List<VentaRuta> lista = new ArrayList<>();
        if (q.isEmpty()) {
            return lista;
        }
        for (JsonNode f : nube.consultar("v_ruta_ventas?select=id,folio,fecha,total_centavos,estado,metodo,ticket,"
                + "motivo_cancelacion,jornada_id&folio=ilike." + PanelNube.codificar("*" + q + "*")
                + "&order=fecha.desc&limit=10")) {
            lista.add(new VentaRuta(texto(f, "jornada_id"), texto(f, "folio"), instante(f, "fecha"),
                    centavos(f, "total_centavos"), "CANCELADA".equals(texto(f, "estado")), texto(f, "metodo"),
                    texto(f, "ticket"), texto(f, "motivo_cancelacion")));
        }
        return lista;
    }

    static Jornada jornada(Nube nube, String jornadaId) throws IOException, ErrorNube {
        for (JsonNode f : nube.consultar("v_ruta_jornadas?select=*&jornada_id=eq." + jornadaId)) {
            return jornadas(f);
        }
        return null;
    }

    private static Jornada jornadas(JsonNode f) {
        return new Jornada(texto(f, "jornada_id"), texto(f, "sucursal_id"), texto(f, "ruta"),
                texto(f, "vehiculo"), texto(f, "chofer"), instante(f, "salida"), instante(f, "cierre"),
                "EN_RUTA".equals(texto(f, "estado")), centavos(f, "fondo_centavos"), enteroONulo(f, "km_salida"),
                enteroONulo(f, "km_cierre"), centavos(f, "vendido_centavos"), entero(f, "ventas"),
                entero(f, "canceladas"), centavosONulo(f, "efectivo_esperado_centavos"),
                centavosONulo(f, "efectivo_contado_centavos"), centavosONulo(f, "a_cargo_centavos"),
                centavosONulo(f, "diferencia_centavos"), entero(f, "mermas"), centavos(f, "merma_centavos"),
                decimal(f, "lat"), decimal(f, "lng"), instante(f, "ultima_ubicacion_en"), texto(f, "chequeo_id"),
                texto(f, "chequeo_resultado"), entero(f, "chequeo_fallas"));
    }

    static List<MermaRuta> mermas(Nube nube, String jornadaId) throws IOException, ErrorNube {
        List<MermaRuta> lista = new ArrayList<>();
        for (JsonNode f : nube.consultar("v_ruta_mermas?select=id,fecha,descripcion,cantidad,unidad,motivo,importe_centavos"
                + "&jornada_id=eq." + jornadaId + "&order=fecha.desc")) {
            String cantidad = texto(f, "cantidad");
            String unidad = texto(f, "unidad");
            lista.add(new MermaRuta(texto(f, "id"), instante(f, "fecha"), texto(f, "descripcion"),
                    cantidadMerma(cantidad, unidad), texto(f, "motivo"), centavos(f, "importe_centavos"), false));
        }
        return lista;
    }

    /** «18 g» y no «0.018 kg»: la merma de las rutas se lee en gramos. */
    static String cantidadMerma(String cantidad, String unidad) {
        if (cantidad == null) {
            return "";
        }
        try {
            return Cantidades.formatear(Unidad.valueOf(unidad), new BigDecimal(cantidad));
        } catch (IllegalArgumentException | NullPointerException otraUnidad) {
            return cantidad + (unidad == null ? "" : " " + unidad.toLowerCase());
        }
    }

    static DetalleChequeo chequeo(Nube nube, String chequeoId) throws IOException, ErrorNube {
        for (JsonNode f : nube.consultar("chequeos?select=fecha,kilometraje,resultado,notas,"
                + "vehiculo:vehiculos(numero_economico,placas),quien:usuarios(nombre_completo),"
                + "respuestas:chequeo_respuestas(punto,critico,estado,comentario,foto)&id=eq." + chequeoId)) {
            List<Respuesta> respuestas = new ArrayList<>();
            for (JsonNode r : f.path("respuestas")) {
                respuestas.add(new Respuesta(texto(r, "punto"), si(r, "critico"), texto(r, "estado"),
                        texto(r, "comentario"), texto(r, "foto")));
            }
            String vehiculo = texto(f, "vehiculo", "numero_economico");
            String placas = texto(f, "vehiculo", "placas");
            return new DetalleChequeo(instante(f, "fecha"), enteroONulo(f, "kilometraje"), texto(f, "resultado"),
                    texto(f, "notas"), vehiculo == null ? null : vehiculo + (placas == null ? "" : " · " + placas),
                    texto(f, "quien", "nombre_completo"), respuestas);
        }
        return null;
    }

    static List<Ruta> rutas(Nube nube) throws IOException, ErrorNube {
        List<Telefono> telefonos = new ArrayList<>();
        for (JsonNode f : nube.consultar("ruta_telefonos?select=id,terminal,nombre,sucursal_id,activo,registrado_en,"
                + "ultimo_contacto,cuenta:usuarios(nombre_completo,usuario)")) {
            telefonos.add(new Telefono(texto(f, "id"), texto(f, "terminal"), texto(f, "nombre"), texto(f, "sucursal_id"),
                    si(f, "activo"), instante(f, "registrado_en"), instante(f, "ultimo_contacto"),
                    texto(f, "cuenta", "usuario")));
        }
        List<Ruta> lista = new ArrayList<>();
        for (JsonNode f : nube.consultar("rutas?select=sucursal_id,prefijo,activo,vehiculo_id,"
                + "sucursal:sucursales(nombre),vehiculo:vehiculos(numero_economico,placas)")) {
            String id = texto(f, "sucursal_id");
            String nombre = texto(f, "sucursal", "nombre");
            String numero = texto(f, "vehiculo", "numero_economico");
            String placas = texto(f, "vehiculo", "placas");
            lista.add(new Ruta(id, nombre == null ? texto(f, "prefijo") : nombre, texto(f, "prefijo"), si(f, "activo"),
                    texto(f, "vehiculo_id"), numero == null ? null : numero + (placas == null ? "" : " · " + placas),
                    telefonos.stream().filter(t -> id != null && id.equals(t.sucursalId())).toList()));
        }
        lista.sort(Comparator.comparing(r -> r.nombre() == null ? "" : r.nombre(), com.cremerias.puntoventa.util.Orden.NOMBRES));
        return lista;
    }

    static List<Vehiculo> vehiculos(Nube nube) throws IOException, ErrorNube {
        List<Vehiculo> lista = new ArrayList<>();
        for (JsonNode f : nube.consultar("vehiculos?select=id,numero_economico,placas,marca,modelo,anio,kilometraje,"
                + "notas,activo,chequeos!vehiculo_id(fecha,resultado)&eliminado_en=is.null&order=numero_economico"
                + "&chequeos.order=fecha.desc&chequeos.limit=1")) {
            String id = texto(f, "id");
            // El último de cada camión: con los últimos 500 de todos, uno parado salía como si nunca se hubiera revisado.
            JsonNode ultimo = f.path("chequeos").get(0);
            lista.add(new Vehiculo(id, texto(f, "numero_economico"), texto(f, "placas"), texto(f, "marca"),
                    texto(f, "modelo"), enteroONulo(f, "anio"), enteroONulo(f, "kilometraje"), texto(f, "notas"),
                    si(f, "activo"), ultimo == null ? null : instante(ultimo, "fecha"),
                    ultimo == null ? null : texto(ultimo, "resultado")));
        }
        lista.sort(Comparator.comparing(Vehiculo::numero, com.cremerias.puntoventa.util.Orden.NOMBRES));
        return lista;
    }

    static Chequeo puntosChequeo(Nube nube) throws IOException, ErrorNube {
        List<Punto> puntos = new ArrayList<>();
        for (JsonNode f : nube.consultar("chequeo_puntos?select=id,nombre,descripcion,critico,orden,activo"
                + "&eliminado_en=is.null&order=orden")) {
            puntos.add(new Punto(texto(f, "id"), texto(f, "nombre"), texto(f, "descripcion"), si(f, "critico"),
                    entero(f, "orden"), si(f, "activo")));
        }
        boolean bloquea = false;
        for (JsonNode f : nube.consultar("configuracion_general?select=valor&clave=eq.ruta.chequeo_bloquea_salida")) {
            bloquea = "SI".equals(texto(f, "valor"));
        }
        return new Chequeo(puntos, bloquea);
    }

    /** Si hay más que estos, se dice «200 o más»: al resolver los primeros salen los demás. */
    static final int MAX_ENVIOS = 200;

    static List<Envio> enviosConError(Nube nube) throws IOException, ErrorNube {
        List<Envio> lista = new ArrayList<>();
        for (JsonNode f : nube.consultar("ruta_envios?select=id,tipo,creado_en,recibido_en,error,intentos,"
                + "sucursal:sucursales(nombre)&estado=eq.ERROR&order=recibido_en.desc&limit=" + MAX_ENVIOS)) {
            lista.add(new Envio(texto(f, "id"), texto(f, "tipo"), instante(f, "creado_en"), instante(f, "recibido_en"),
                    texto(f, "error"), entero(f, "intentos"), texto(f, "sucursal", "nombre")));
        }
        return lista;
    }

    static List<Pedido> pedidos(Nube nube, int dias) throws IOException, ErrorNube {
        JsonNode r = nube.rpc("ruta_pedidos_panel", JSON.createObjectNode().put("p_dias", dias));
        List<Pedido> lista = new ArrayList<>();
        if (r == null || !r.isArray()) {
            return lista;
        }
        for (JsonNode f : r) {
            lista.add(pedido(f));
        }
        // Primero el que tiene a un chofer esperando respuesta.
        lista.sort(Comparator.comparing(p -> !p.esperaPermiso()));
        return lista;
    }

    static Pedido pedido(JsonNode f) {
        JsonNode c = f.path("carga");
        Carga carga = null;
        if (c.isObject()) {
            List<VaDistinto> distinto = new ArrayList<>();
            for (JsonNode d : c.path("diferencias")) {
                distinto.add(vaDistinto(d));
            }
            carga = new Carga(texto(c, "id"), texto(c, "estado"), texto(c, "chofer"), texto(c, "nota"), distinto);
        }
        return new Pedido(texto(f, "id"), texto(f, "folio"), instante(f, "fecha"), texto(f, "sucursal"),
                entero(f, "productos"), texto(f, "ruta"), instante(f, "recibido_en"), si(f, "con_diferencia"),
                texto(f, "notas"), f.has("carga"), carga, texto(f, "fallo", "motivo"), si(f, "para_vender"));
    }

    private static VaDistinto vaDistinto(JsonNode d) {
        return new VaDistinto(texto(d, "nombre"), texto(d, "unidad"), texto(d, "pedida"), texto(d, "cargada"),
                texto(d, "motivo"), si(d, "caducado"));
    }

    /** Qué anotó el chofer de ese producto al salir; nulo si no lo llevó un chofer o no lo revisó. */
    static String loQueCargo(Nube nube, String surtidoId, String producto) throws IOException, ErrorNube {
        for (JsonNode f : nube.consultar("ruta_cargas?select=renglones&estado=neq.REEMPLAZADA&surtido_id=eq." + surtidoId)) {
            for (JsonNode d : f.path("renglones")) {
                if (producto.equals(texto(d, "nombre"))) {
                    VaDistinto v = vaDistinto(d);
                    return new BigDecimal(v.cargada()).compareTo(new BigDecimal(v.pedida())) >= 0
                            ? "Al salir, el chofer anotó que iba completo."
                            : "Al salir, el chofer anotó: " + v.texto() + ".";
                }
            }
        }
        return null;
    }

    static void decidirCarga(NubeAdmin s, String cargaId, boolean autorizar, String nota) throws IOException, ErrorNube {
        s.rpc("ruta_decidir_carga", JSON.createObjectNode().put("p_carga_id", cargaId).put("p_autorizar", autorizar)
                .put("p_nota", nota));
    }

    static List<Personal> personal(Nube nube) throws IOException, ErrorNube {
        List<Personal> lista = new ArrayList<>();
        for (JsonNode f : nube.consultar("ruta_personal?select=usuario_id,rol_ruta,sucursal_id,activo,"
                + "usuario:usuarios(nombre_completo,usuario,activo)")) {
            lista.add(new Personal(texto(f, "usuario_id"), texto(f, "rol_ruta"), texto(f, "sucursal_id"),
                    si(f, "activo"), texto(f, "usuario", "nombre_completo"), texto(f, "usuario", "usuario")));
        }
        lista.sort(Comparator.comparing(p -> p.nombre() == null ? "" : p.nombre(), com.cremerias.puntoventa.util.Orden.NOMBRES));
        return lista;
    }

    // ------------------------------------------------------------------ cambios (administrador)

    static void guardarRuta(NubeAdmin s, String sucursalId, String nombre, String prefijo, String vehiculoId,
                            boolean activo) throws IOException, ErrorNube {
        ObjectNode p = JSON.createObjectNode();
        p.put("p_sucursal_id", sucursalId);
        p.put("p_nombre", nombre);
        p.put("p_prefijo", prefijo);
        p.put("p_vehiculo_id", vehiculoId);
        p.put("p_activo", activo);
        s.rpc("ruta_guardar", p);
    }

    static void cambiarTelefono(NubeAdmin s, String id, boolean activo) throws IOException, ErrorNube {
        s.rpc("ruta_cambiar_telefono", JSON.createObjectNode().put("p_id", id).put("p_activo", activo));
    }

    static void guardarVehiculo(NubeAdmin s, String id, String numero, String placas, String marca, String modelo,
                                Integer anio, Integer km, String notas, boolean activo) throws IOException, ErrorNube {
        ObjectNode p = JSON.createObjectNode();
        p.put("p_id", id);
        p.put("p_numero_economico", numero);
        p.put("p_placas", placas);
        p.put("p_marca", vacioANulo(marca));
        p.put("p_modelo", vacioANulo(modelo));
        p.put("p_anio", anio);
        p.put("p_kilometraje", km);
        p.put("p_notas", vacioANulo(notas));
        p.put("p_activo", activo);
        s.rpc("ruta_guardar_vehiculo", p);
    }

    static void guardarPunto(NubeAdmin s, String id, String nombre, String descripcion, boolean critico,
                             Integer orden, boolean activo) throws IOException, ErrorNube {
        ObjectNode p = JSON.createObjectNode();
        p.put("p_id", id);
        p.put("p_nombre", nombre);
        p.put("p_descripcion", vacioANulo(descripcion));
        p.put("p_critico", critico);
        p.put("p_orden", orden);
        p.put("p_activo", activo);
        s.rpc("ruta_guardar_punto_chequeo", p);
    }

    static void configurarChequeo(NubeAdmin s, boolean bloquea) throws IOException, ErrorNube {
        s.rpc("ruta_configurar_chequeo", JSON.createObjectNode().put("p_bloquea_salida", bloquea));
    }

    static String cancelarVenta(NubeAdmin s, String ventaId, String motivo) throws IOException, ErrorNube {
        JsonNode r = s.rpc("ruta_cancelar_venta", JSON.createObjectNode().put("p_venta_id", ventaId).put("p_motivo", motivo));
        return r == null || r.isNull() ? null : r.asText();
    }

    /** @return el estado con que quedó ({@code PROCESADO} o {@code ERROR}) y el error, si sigue fallando */
    static String[] reprocesar(NubeAdmin s, String envioId) throws IOException, ErrorNube {
        JsonNode r = s.rpc("ruta_reprocesar", JSON.createObjectNode().put("p_envio_id", envioId));
        JsonNode f = r != null && r.isArray() && !r.isEmpty() ? r.get(0) : r;
        return new String[]{texto(f, "estado"), texto(f, "error")};
    }

    static void guardarPersonal(NubeAdmin s, String usuarioId, String rol, String sucursalId, String pin)
            throws IOException, ErrorNube {
        ObjectNode p = JSON.createObjectNode();
        p.put("p_usuario_id", usuarioId);
        p.put("p_rol", rol);
        p.put("p_sucursal_id", sucursalId);
        p.put("p_pin", vacioANulo(pin));
        s.rpc("ruta_guardar_personal", p);
    }

    static void quitarPersonal(NubeAdmin s, String usuarioId) throws IOException, ErrorNube {
        s.rpc("ruta_quitar_personal", JSON.createObjectNode().put("p_usuario_id", usuarioId));
    }

    private static String vacioANulo(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }

    // ------------------------------------------------------------------ errores de los envíos

    private record Explicacion(Pattern patron, String que, String hacer) {
    }

    private static final List<Explicacion> EXPLICACIONES = List.of(
            new Explicacion(Pattern.compile("^No existe el producto", Pattern.CASE_INSENSITIVE),
                    "El teléfono vendió un producto que la nube no conoce: se borró, o se dio de alta en una caja que todavía no lo sube.",
                    "Revisa que la caja del almacén diga «Al día» y pulsa Reintentar."),
            new Explicacion(Pattern.compile("^La (venta|jornada) .* todavía no llega", Pattern.CASE_INSENSITIVE),
                    "Llegó antes de tiempo: lo que va primero (la venta o la salida del camión) aún no sube del teléfono.",
                    "Se arregla solo: pulsa Reintentar en unos minutos."),
            new Explicacion(Pattern.compile("^(No existe el vehículo|El vehículo no existe o está inactivo)", Pattern.CASE_INSENSITIVE),
                    "El camión con el que salió ya no está dado de alta o está desactivado.",
                    "Actívalo en Rutas › Vehículos y pulsa Reintentar."),
            new Explicacion(Pattern.compile("^(No existe la persona|La persona no existe o está desactivada)", Pattern.CASE_INSENSITIVE),
                    "El chofer de ese envío está dado de baja o ya no existe.",
                    "Revísalo en Choferes y pulsa Reintentar."),
            new Explicacion(Pattern.compile("^La presentación .* no es del producto", Pattern.CASE_INSENSITIVE),
                    "El teléfono tiene un catálogo viejo.",
                    "Pide al chofer que cierre y vuelva a abrir la app para actualizarlo, y pulsa Reintentar."),
            new Explicacion(Pattern.compile("^La jornada .* es de otra ruta", Pattern.CASE_INSENSITIVE),
                    "El teléfono mandó datos de un camión de otra ruta.",
                    "Revisa en qué ruta está registrado ese teléfono."),
            new Explicacion(Pattern.compile("^(Este teléfono|La ruta no está dada de alta)", Pattern.CASE_INSENSITIVE),
                    "El teléfono o la ruta está dado de baja o no registrado.",
                    "Revísalo en Rutas y pulsa Reintentar."),
            new Explicacion(Pattern.compile("^(Falta|Cantidad inválida|La venta .* no trae productos|La merma necesita|El chequeo no trae)",
                    Pattern.CASE_INSENSITIVE),
                    "El envío llegó incompleto desde el teléfono.",
                    "Avisa a quien mantiene la app de los choferes y pásale el detalle."));

    /** {qué pasó, qué hacer} en palabras sencillas. */
    static String[] explicarEnvio(String error) {
        String t = error == null ? "" : error.strip();
        for (Explicacion e : EXPLICACIONES) {
            if (e.patron().matcher(t).find()) {
                return new String[]{e.que(), e.hacer()};
            }
        }
        return new String[]{t.isEmpty() ? "No se pudo registrar." : t,
                "Pulsa Reintentar; si vuelve a fallar, avisa a quien mantiene la app."};
    }

    static String tipoEnvio(String tipo) {
        return tipo == null ? "Envío" : switch (tipo) {
            case "VENTA" -> "Venta";
            case "CANCELACION" -> "Cancelación";
            case "MERMA" -> "Merma";
            case "CHEQUEO" -> "Chequeo";
            case "JORNADA_INICIO", "INICIO" -> "Salida del camión";
            case "CARGA_PEDIDO" -> "Revisión de la carga";
            case "PEDIDO_NO_ENTREGADO" -> "Pedido no entregado";
            case "JORNADA_CIERRE", "CIERRE" -> "Cierre del día";
            case "UBICACIONES" -> "Ubicaciones";
            case "TICKET" -> "Ticket";
            default -> tipo.substring(0, 1) + tipo.substring(1).toLowerCase().replace('_', ' ');
        };
    }
}
