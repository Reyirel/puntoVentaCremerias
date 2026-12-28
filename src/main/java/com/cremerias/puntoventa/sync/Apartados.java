package com.cremerias.puntoventa.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * Documentos que solo puede registrar una computadora de la sucursal (p. ej. la recepción de un
 * surtido): antes de guardarlo, la caja lo aparta en la nube. La primera que lo pide se queda con
 * él; las demás reciben el nombre de esa caja.
 */
public final class Apartados {

    private static final Logger log = LoggerFactory.getLogger(Apartados.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    public static final String RECEPCION_SURTIDO = "RECEPCION_SURTIDO";

    /**
     * Lo demás que solo hace una computadora. En la nube todo va con el mismo tipo, el único que conoce; no se confunde
     * con la recepción de un surtido porque su clave empieza con el nombre de lo que es.
     */
    public static String pedido(String ordenId) {
        return "pedido:" + ordenId;
    }

    public static String diferencia(String recepcionDetalleId) {
        return "diferencia:" + recepcionDetalleId;
    }

    public static String deMas(String sobranteId) {
        return "de-mas:" + sobranteId;
    }

    /** Resultado de apartar. */
    public record Apartado(Estado estado, String otraCaja) {

        public enum Estado {
            /** Esta computadora se quedó con el documento: puede registrarlo. */
            PARA_ESTA_CAJA,
            /** Otra computadora ya lo tiene: no se debe registrar aquí. */
            DE_OTRA_CAJA,
            /** No se pudo comprobar (sin internet o la nube falló): hay que preguntar al usuario. */
            SIN_COMPROBAR,
            /** Caja sin nube (solo local): no hay con quién chocar. */
            SIN_NUBE
        }

        public boolean puedeRegistrar() {
            return estado == Estado.PARA_ESTA_CAJA || estado == Estado.SIN_NUBE;
        }
    }

    private Apartados() {
    }

    /**
     * Aparta varios y se detiene en el primero que no se pudo. Van siempre en el mismo orden: si dos computadoras quieren
     * los mismos, la que llega primero se queda con todos y no uno cada una.
     */
    public static Apartado apartarTodos(Nube nube, String dispositivoId, java.util.Collection<String> claves) {
        for (String clave : new java.util.TreeSet<>(claves)) {
            Apartado a = apartar(nube, dispositivoId, RECEPCION_SURTIDO, clave);
            if (a.estado() != Apartado.Estado.PARA_ESTA_CAJA) {
                return a;
            }
        }
        return new Apartado(nube == null ? Apartado.Estado.SIN_NUBE : Apartado.Estado.PARA_ESTA_CAJA, null);
    }

    public static Apartado apartar(Nube nube, String dispositivoId, String tipo, String clave) {
        if (nube == null) {
            return new Apartado(Apartado.Estado.SIN_NUBE, null);
        }
        ObjectNode p = JSON.createObjectNode();
        p.put("p_tipo", tipo);
        p.put("p_clave", clave);
        p.put("p_dispositivo", dispositivoId);
        try {
            JsonNode r = nube.rpc("apartar_documento", p);
            if (r != null && r.path("mio").asBoolean(false)) {
                return new Apartado(Apartado.Estado.PARA_ESTA_CAJA, null);
            }
            if (r != null && r.has("mio")) {
                String nombre = r.path("nombre").asText("");
                return new Apartado(Apartado.Estado.DE_OTRA_CAJA, nombre.isBlank() ? "otra computadora" : nombre);
            }
            log.warn("Respuesta inesperada al apartar {} {}: {}", tipo, clave, r);
            return new Apartado(Apartado.Estado.SIN_COMPROBAR, null);
        } catch (IOException e) {
            return new Apartado(Apartado.Estado.SIN_COMPROBAR, null);
        } catch (ErrorNube e) {
            log.warn("La nube no pudo apartar {} {}: {}", tipo, clave, e.getMessage());
            return new Apartado(Apartado.Estado.SIN_COMPROBAR, null);
        }
    }
}
