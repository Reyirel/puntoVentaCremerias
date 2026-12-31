package com.cremerias.puntoventa.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/**
 * La nube con la sesión del administrador: lo mismo que hace el panel web (guardar rutas,
 * vehículos, chequeo, personal de ruta, cancelar ventas de ruta, publicar la app de los choferes).
 *
 * <p>La caja no guarda ninguna contraseña de la nube: el administrador confirma la suya de la caja,
 * la función {@code cuentas-app} revisa que sea administrador y entrega una sesión de Supabase Auth
 * a su nombre. La sesión vive solo en memoria mientras la app está abierta.
 */
public final class PanelNube implements NubeAdmin {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final Duration ESPERA = Duration.ofSeconds(60);

    private final ProyectoNube proyecto;
    private final String usuario;
    private String token;
    private String renovar;
    private Instant vence;

    private PanelNube(ProyectoNube proyecto, String usuario, JsonNode sesion) throws ErrorNube {
        this.proyecto = proyecto;
        this.usuario = usuario;
        tomar(sesion);
    }

    /** Abre la sesión del administrador con su usuario y contraseña de la caja. */
    public static PanelNube abrir(ProyectoNube proyecto, String usuario, char[] contrasena) throws IOException, ErrorNube {
        ObjectNode cuerpo = JSON.createObjectNode().put("accion", "sesion").put("usuario", usuario.strip())
                .put("contrasena", new String(contrasena));
        HttpRequest peticion = HttpRequest.newBuilder(URI.create(proyecto.url() + CuentasApp.FUNCION))
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(cuerpo)))
                .header("apikey", proyecto.clavePublica())
                .header("Content-Type", "application/json")
                .timeout(ESPERA)
                .build();
        HttpResponse<String> r = enviar(peticion);
        if (r.statusCode() >= 300) {
            String mensaje = ClienteSupabase.mensaje(r.body());
            if (r.statusCode() == 400 && mensaje.contains("Acción desconocida")) {
                mensaje = "La nube todavía no tiene la versión de «cuentas-app» que abre la sesión del administrador. "
                        + "Avisa a quien administra Supabase.";
            }
            throw new ErrorNube(r.statusCode(), mensaje);
        }
        return new PanelNube(proyecto, usuario.strip(), JSON.readTree(r.body()));
    }

    /** Usuario de la caja dueño de la sesión. */
    public String usuario() {
        return usuario;
    }

    @Override
    public JsonNode rpc(String funcion, ObjectNode parametros) throws IOException, ErrorNube {
        HttpRequest.Builder p = HttpRequest.newBuilder(URI.create(proyecto.url() + "/rest/v1/rpc/" + funcion))
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(parametros)))
                .header("Content-Type", "application/json");
        String cuerpo = conSesion(p);
        return cuerpo == null || cuerpo.isBlank() ? JSON.nullNode() : JSON.readTree(cuerpo);
    }

    @Override
    public ArrayNode consultar(String consulta) throws IOException, ErrorNube {
        JsonNode r = JSON.readTree(conSesion(HttpRequest.newBuilder(URI.create(proyecto.url() + "/rest/v1/" + consulta)).GET()));
        if (!(r instanceof ArrayNode filas)) {
            throw new ErrorNube(500, "Respuesta inesperada al consultar " + consulta);
        }
        return filas;
    }

    @Override
    public void cambiar(String tabla, String id, ObjectNode datos) throws IOException, ErrorNube {
        String cuerpo = conSesion(HttpRequest.newBuilder(
                        URI.create(proyecto.url() + "/rest/v1/" + tabla + "?id=eq." + codificar(id) + "&select=id"))
                .method("PATCH", HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(datos)))
                .header("Content-Type", "application/json")
                .header("Prefer", "return=representation"));
        // Sin permiso, la nube contesta bien pero no cambia nada.
        if (JSON.readTree(cuerpo).isEmpty()) {
            throw new ErrorNube(403, "La nube no hizo el cambio. Entra con un administrador e intenta de nuevo.");
        }
    }

    /** Sube (o reemplaza) un archivo en Storage. */
    public void subir(String bucket, String ruta, byte[] datos, String tipo) throws IOException, ErrorNube {
        HttpRequest.Builder p = HttpRequest.newBuilder(URI.create(proyecto.url() + "/storage/v1/object/" + bucket + "/" + ruta))
                .POST(HttpRequest.BodyPublishers.ofByteArray(datos))
                .header("Content-Type", tipo)
                .header("x-upsert", "true")
                .header("cache-control", "max-age=0")
                .timeout(Duration.ofMinutes(10));
        conSesion(p);
    }

    /** URL firmada (1 h) de un archivo privado, por ejemplo la foto de un chequeo. */
    public String urlFirmada(String bucket, String ruta) throws IOException, ErrorNube {
        HttpRequest.Builder p = HttpRequest.newBuilder(URI.create(proyecto.url() + "/storage/v1/object/sign/" + bucket + "/" + ruta))
                .POST(HttpRequest.BodyPublishers.ofString("{\"expiresIn\":3600}"))
                .header("Content-Type", "application/json");
        JsonNode r = JSON.readTree(conSesion(p));
        String firmada = r.path("signedURL").asText(r.path("signedUrl").asText(""));
        if (firmada.isBlank()) {
            throw new ErrorNube(500, "La nube no devolvió el enlace del archivo.");
        }
        return proyecto.url() + "/storage/v1" + (firmada.startsWith("/") ? firmada : "/" + firmada);
    }

    /** URL pública de un archivo de un bucket público (la app de los choferes). */
    public static String urlPublica(ProyectoNube proyecto, String bucket, String ruta) {
        return proyecto.url() + "/storage/v1/object/public/" + bucket + "/" + ruta;
    }

    /** Lee un archivo público como texto; {@code null} si no existe. */
    public static String leerPublico(ProyectoNube proyecto, String bucket, String ruta) throws IOException, ErrorNube {
        HttpRequest p = HttpRequest.newBuilder(URI.create(urlPublica(proyecto, bucket, ruta) + "?t=" + System.currentTimeMillis()))
                .header("Cache-Control", "no-cache").timeout(ESPERA).GET().build();
        HttpResponse<String> r = enviar(p);
        if (r.statusCode() == 400 || r.statusCode() == 404) {
            return null;
        }
        if (r.statusCode() >= 300) {
            throw new ErrorNube(r.statusCode(), "No se pudo leer " + ruta);
        }
        return r.body();
    }

    public static String codificar(String valor) {
        return URLEncoder.encode(valor, StandardCharsets.UTF_8);
    }

    private String conSesion(HttpRequest.Builder p) throws IOException, ErrorNube {
        p.header("apikey", proyecto.clavePublica()).header("Accept", "application/json");
        HttpResponse<String> r = enviar(p.copy().header("Authorization", "Bearer " + token()).build());
        if (r.statusCode() == 401) {
            vence = Instant.EPOCH;
            r = enviar(p.header("Authorization", "Bearer " + token()).build());
        }
        if (r.statusCode() >= 300) {
            throw new ErrorNube(r.statusCode(), ClienteSupabase.mensaje(r.body()));
        }
        return r.body();
    }

    private synchronized String token() throws IOException, ErrorNube {
        if (Instant.now().isBefore(vence.minusSeconds(60))) {
            return token;
        }
        HttpRequest p = HttpRequest.newBuilder(URI.create(proyecto.url() + "/auth/v1/token?grant_type=refresh_token"))
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(
                        JSON.createObjectNode().put("refresh_token", renovar))))
                .header("apikey", proyecto.clavePublica())
                .header("Content-Type", "application/json")
                .timeout(ESPERA)
                .build();
        HttpResponse<String> r = enviar(p);
        if (r.statusCode() >= 300) {
            throw new SesionVencida();
        }
        tomar(JSON.readTree(r.body()));
        return token;
    }

    private void tomar(JsonNode sesion) throws ErrorNube {
        token = sesion.path("access_token").asText(null);
        renovar = sesion.path("refresh_token").asText(null);
        vence = Instant.now().plusSeconds(sesion.path("expires_in").asLong(3600));
        if (token == null || renovar == null) {
            throw new ErrorNube(500, "La nube no devolvió la sesión del administrador.");
        }
    }

    private static HttpResponse<String> enviar(HttpRequest p) throws IOException {
        return Peticiones.enviar(HTTP, p);
    }

    /** La sesión ya no se puede renovar: hay que confirmar la contraseña otra vez. */
    public static final class SesionVencida extends ErrorNube {
        public SesionVencida() {
            super(401, "Tu sesión con la nube venció. Confirma tu contraseña otra vez.");
        }
    }
}
