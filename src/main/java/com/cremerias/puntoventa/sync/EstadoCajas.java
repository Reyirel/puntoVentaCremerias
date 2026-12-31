package com.cremerias.puntoventa.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Cómo está cada computadora de la empresa: cada caja avisa a la nube cada minuto (último contacto,
 * cambios por subir, rechazados y versión) y el administrador las consulta todas juntas.
 */
public final class EstadoCajas {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Sin avisar en este tiempo, la caja ya no se considera en línea. */
    public static final Duration EN_LINEA = Duration.ofMinutes(3);
    /** Sin avisar en este tiempo, la caja se considera desconectada (hay que revisarla). */
    public static final Duration DESCONECTADA = Duration.ofHours(1);

    public enum Conexion {
        EN_LINEA("En línea"), RECIENTE("Sin aviso reciente"), DESCONECTADA("Desconectada"), NUNCA("Sin avisos todavía"),
        DESHABILITADA("Deshabilitada");

        public final String texto;

        Conexion(String texto) {
            this.texto = texto;
        }
    }

    /** Una computadora con su último aviso. {@code ahora} es la hora del servidor al consultar. */
    public record Caja(String id, String nombre, String sucursalId, String sucursal, boolean activa,
                       Instant ultimoContacto, int pendientes, int rechazados, String version,
                       String turnoDe, Instant turnoDesde, Instant ahora) {

        public Conexion conexion() {
            if (!activa) {
                return Conexion.DESHABILITADA;
            }
            if (ultimoContacto == null) {
                return Conexion.NUNCA;
            }
            Duration sinAviso = sinAviso();
            if (sinAviso.compareTo(EN_LINEA) <= 0) {
                return Conexion.EN_LINEA;
            }
            return sinAviso.compareTo(DESCONECTADA) <= 0 ? Conexion.RECIENTE : Conexion.DESCONECTADA;
        }

        /** Tiempo desde el último aviso (cero si el reloj del servidor va detrás). */
        public Duration sinAviso() {
            if (ultimoContacto == null || ahora == null) {
                return Duration.ZERO;
            }
            Duration d = Duration.between(ultimoContacto, ahora);
            return d.isNegative() ? Duration.ZERO : d;
        }
    }

    /** Lo que una caja en línea tarda unos segundos en subir: no vale la pena hacer esperar por eso. */
    private static final int SUBE_EN_SEGUNDOS = 20;

    /** Las otras cajas de esa tienda que pueden tener ventas que aquí todavía no se ven. */
    public static List<Caja> conVentasSinSubir(List<Caja> cajas, String sucursalId, String estaCaja) {
        return cajas.stream().filter(c -> c.activa() && sucursalId.equals(c.sucursalId()) && !c.id().equals(estaCaja))
                .filter(c -> c.conexion() == Conexion.EN_LINEA ? c.pendientes() > SUBE_EN_SEGUNDOS
                        // Apagada, con su corte hecho y todo arriba, no tiene nada que falte.
                        : c.pendientes() > 0 || c.turnoDe() != null).toList();
    }

    private EstadoCajas() {
    }

    /** La caja de la sesión avisa cómo está. */
    static void reportar(Nube nube, int pendientes, int rechazados, String version) throws IOException, ErrorNube {
        ObjectNode p = JSON.createObjectNode();
        p.put("p_pendientes", pendientes);
        p.put("p_rechazados", rechazados);
        p.put("p_version", version);
        nube.rpc("reportar_estado_caja", p);
    }

    /** Todas las cajas de la empresa (solo el administrador o una caja del almacén). */
    public static List<Caja> consultar(Nube nube) throws IOException, ErrorNube {
        JsonNode filas = nube.rpc("estado_cajas", JSON.createObjectNode());
        List<Caja> cajas = new ArrayList<>();
        if (filas == null || !filas.isArray()) {
            return cajas;
        }
        for (JsonNode f : filas) {
            cajas.add(new Caja(texto(f, "dispositivo_id"), texto(f, "nombre"), texto(f, "sucursal_id"),
                    texto(f, "sucursal"), f.path("activo").asBoolean(true), instante(f, "ultimo_contacto"),
                    f.path("pendientes").asInt(0), f.path("rechazados").asInt(0), texto(f, "version"),
                    texto(f, "turno_de"), instante(f, "turno_desde"), instante(f, "ahora")));
        }
        return cajas;
    }

    private static String texto(JsonNode f, String campo) {
        JsonNode v = f.get(campo);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static Instant instante(JsonNode f, String campo) {
        String v = texto(f, campo);
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (RuntimeException e) {
            try {
                return OffsetDateTime.parse(v.replace(' ', 'T')).toInstant();
            } catch (RuntimeException otro) {
                return null;
            }
        }
    }
}
