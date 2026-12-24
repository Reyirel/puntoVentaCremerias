package com.cremerias.puntoventa.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Cuentas de la app del camión y del panel web, creadas desde la caja de escritorio por un
 * administrador (función {@code cuentas-app} de Supabase). La caja no puede crear cuentas de Auth
 * con su propia sesión; la función lo hace si el usuario y la contraseña son de un administrador.
 *
 * <p>Una persona cuya sucursal es una ruta recibe la cuenta del teléfono del camión; cualquier otra,
 * la del panel web. Aparte, cualquier persona puede estar en el personal de ruta (chofer, encargado o
 * almacén) con un PIN de 4 números.
 */
public final class CuentasApp {

    static final String FUNCION = "/functions/v1/cuentas-app";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /** Rol en el personal de ruta. */
    public enum RolRuta {
        CHOFER("Chofer"), ENCARGADO("Encargado"), ALMACEN("Almacén");

        private final String nombre;

        RolRuta(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }
    }

    /** {@code sucursalId} nulo: puede trabajar en cualquier ruta. */
    public record Personal(RolRuta rol, String sucursalId, boolean activo) {
    }

    /** Lo que tiene hoy la persona en la nube. */
    public record Estado(String correo, boolean esRuta, Personal personal) {
    }

    private final ProyectoNube proyecto;
    private final String admin;
    private final String contrasena;

    /** @param admin usuario y contraseña del administrador que lo hace (los de la caja) */
    public CuentasApp(ProyectoNube proyecto, String admin, char[] contrasena) {
        this.proyecto = proyecto;
        this.admin = admin.strip();
        this.contrasena = new String(contrasena);
    }

    public Estado estado(String usuarioId) throws IOException, ErrorNube {
        return llamar(cuerpo("estado", usuarioId));
    }

    public Estado guardarCuenta(String usuarioId, String correo, char[] contrasenaNueva) throws IOException, ErrorNube {
        return llamar(cuerpo("cuenta", usuarioId).put("correo", correo.strip())
                .put("contrasena_nueva", new String(contrasenaNueva)));
    }

    /** @param pin 4 números, o nulo para conservar el que tenía */
    public Estado guardarPersonal(String usuarioId, RolRuta rol, String sucursalId, String pin)
            throws IOException, ErrorNube {
        ObjectNode c = cuerpo("personal", usuarioId).put("rol", rol.name());
        if (sucursalId != null) {
            c.put("sucursal_id", sucursalId);
        }
        if (pin != null && !pin.isBlank()) {
            c.put("pin", pin.strip());
        }
        return llamar(c);
    }

    public Estado quitarPersonal(String usuarioId) throws IOException, ErrorNube {
        return llamar(cuerpo("quitar_personal", usuarioId));
    }

    private ObjectNode cuerpo(String accion, String usuarioId) {
        return JSON.createObjectNode().put("accion", accion).put("usuario", admin)
                .put("contrasena", contrasena).put("usuario_id", usuarioId);
    }

    private Estado llamar(ObjectNode cuerpo) throws IOException, ErrorNube {
        HttpRequest peticion = HttpRequest.newBuilder(URI.create(proyecto.url() + FUNCION))
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(cuerpo)))
                .header("apikey", proyecto.clavePublica())
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(60))
                .build();
        HttpResponse<String> respuesta;
        try {
            respuesta = HTTP.send(peticion, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Conexión con la nube interrumpida", e);
        }
        if (respuesta.statusCode() == 404 && respuesta.body().contains("NOT_FOUND")) {
            throw new ErrorNube(404, "La nube todavía no tiene la función para crear cuentas de la app.");
        }
        if (respuesta.statusCode() >= 300) {
            throw new ErrorNube(respuesta.statusCode(), ClienteSupabase.mensaje(respuesta.body()));
        }
        return leer(JSON.readTree(respuesta.body()));
    }

    static Estado leer(JsonNode n) {
        JsonNode p = n.path("personal");
        Personal personal = p.isObject() ? new Personal(RolRuta.valueOf(p.path("rol").asText()),
                p.path("sucursal_id").isTextual() ? p.path("sucursal_id").asText() : null,
                p.path("activo").asBoolean()) : null;
        return new Estado(n.path("correo").isTextual() ? n.path("correo").asText() : null,
                n.path("es_ruta").asBoolean(), personal);
    }
}
