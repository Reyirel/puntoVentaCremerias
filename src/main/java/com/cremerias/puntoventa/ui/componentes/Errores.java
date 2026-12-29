package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.sync.CuentaDeCajaInvalida;
import com.cremerias.puntoventa.sync.ErrorNube;

import java.util.Locale;

/**
 * Lo que lee la persona cuando algo falla. Los mensajes del sistema («No hay existencia suficiente…»)
 * ya están escritos para ella y pasan tal cual; lo que viene de la base de datos, de la red o de la
 * nube («UNIQUE constraint failed: productos.codigo», «java.net.ConnectException», «new row violates
 * row-level security policy») se vuelve una frase que dice qué pasó y qué hacer. El original queda
 * en la bitácora de la aplicación.
 */
public final class Errores {

    static final String REPETIDO = "Ya existe un registro con esos datos. Revisa que no lo hayas dado de alta antes.";
    static final String LIGADO = "Está ligado a otros registros y no se puede cambiar así.";
    static final String DATO_INVALIDO = "Falta un dato o alguno no es válido. Revisa lo que escribiste.";
    static final String OCUPADA = "La base de datos está ocupada en este momento. Intenta de nuevo en unos segundos.";
    static final String SIN_ESPACIO = "Esta computadora ya no tiene espacio y no se guardó lo último que hiciste. "
            + "Borra archivos que no uses, vacía la papelera e inténtalo de nuevo.";
    static final String SIN_ESCRITURA = "Esta computadora no deja guardar los datos de la caja y no se guardó lo último que hiciste. "
            + "Cierra la caja y vuelve a abrirla; si sigue igual, pide que revisen los permisos de su carpeta.";
    static final String FALLO_DISCO = "El disco de esta computadora falló y no se guardó lo último que hiciste. Revisa que tenga "
            + "espacio e inténtalo de nuevo; si sigue igual, pide que la revisen.";
    static final String SIN_CONEXION = "No hay conexión con la nube. Revisa el internet e inténtalo de nuevo; "
            + "lo que se vende en la caja se guarda y se sube solo después.";
    static final String TARDO = "La nube tardó demasiado en responder. Inténtalo de nuevo.";
    static final String SIN_PERMISO = "Tu cuenta no tiene permiso para hacer esto. Pídeselo al administrador.";
    static final String SESION = "La conexión con la nube se venció. Vuelve a intentarlo; si sigue, cierra sesión y vuelve a entrar.";
    public static final String CUENTA_CAJA = "La nube ya no reconoce esta computadora. Hay que conectarla de nuevo con un usuario "
            + "que sí esté en la nube. Mientras, la caja sigue vendiendo y no se pierde nada.";
    static final String ARCHIVO = "No se pudo leer o guardar el archivo. Si está abierto en otro programa (como Excel), "
            + "ciérralo e inténtalo de nuevo.";
    static final String MUY_GRANDE = "Alguno de los números es demasiado grande. Revisa la cantidad y el costo.";
    static final String GENERICO = "Ocurrió un error inesperado. Inténtalo de nuevo; si sigue pasando, avisa al administrador.";

    private Errores() {
    }

    public static String mensaje(Throwable e) {
        if (e == null) {
            return GENERICO;
        }
        // Primero lo que se reconoce por su tipo, en toda la cadena de causas.
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof java.net.http.HttpTimeoutException || t instanceof java.net.SocketTimeoutException) {
                return TARDO;
            }
            if (t instanceof java.net.ConnectException || t instanceof java.net.UnknownHostException
                    || t instanceof java.net.NoRouteToHostException || t instanceof java.nio.channels.UnresolvedAddressException) {
                return SIN_CONEXION;
            }
            if (t instanceof java.io.IOException && sinEspacio(t.getMessage())) {
                return SIN_ESPACIO;
            }
            if (t instanceof ArithmeticException && String.valueOf(t.getMessage()).toLowerCase(Locale.ROOT).contains("overflow")) {
                return MUY_GRANDE;
            }
            if (t instanceof java.nio.file.FileSystemException || t instanceof java.io.FileNotFoundException) {
                return ARCHIVO;
            }
            if (t instanceof java.sql.SQLException sql) {
                return deBase(sql.getMessage());
            }
            if (t instanceof CuentaDeCajaInvalida) {
                return CUENTA_CAJA;
            }
            if (t instanceof ErrorNube nube) {
                return deNube(nube);
            }
        }
        // Luego el primer mensaje que se pueda leer: el de la excepción o el de alguna de sus causas.
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String m = t.getMessage();
            if (m != null && m.startsWith("Error en la base")) {
                continue;
            }
            String tecnico = deBase(m);
            if (tecnico != null && !tecnico.equals(GENERICO)) {
                return tecnico;
            }
            if (legible(m)) {
                return m.strip();
            }
        }
        return GENERICO;
    }

    /** El problema es de la computadora (sin espacio, sin permiso o disco con fallas), no de lo que se capturó. */
    public static boolean esDelDisco(Throwable e) {
        String m = mensaje(e);
        return m.equals(SIN_ESPACIO) || m.equals(SIN_ESCRITURA) || m.equals(FALLO_DISCO);
    }

    /** Como lo dicen SQLite, Windows en inglés y en español, y Mac. */
    private static boolean sinEspacio(String m) {
        String t = m == null ? "" : m.toLowerCase(Locale.ROOT);
        return t.contains("sqlite_full") || t.contains("disk is full") || t.contains("not enough space")
                || t.contains("no space left") || t.contains("espacio suficiente") || t.contains("espacio en disco insuficiente");
    }

    /** Lo que responde SQLite, en palabras; {@link #GENERICO} si no se reconoce. */
    static String deBase(String m) {
        if (m == null) {
            return GENERICO;
        }
        if (sinEspacio(m)) {
            return SIN_ESPACIO;
        }
        String t = m.toUpperCase(Locale.ROOT);
        if (t.contains("SQLITE_READONLY") || t.contains("READONLY DATABASE") || t.contains("SQLITE_CANTOPEN")) {
            return SIN_ESCRITURA;
        }
        if (t.contains("SQLITE_IOERR") || t.contains("DISK I/O ERROR")) {
            return FALLO_DISCO;
        }
        if (t.contains("UNIQUE CONSTRAINT") || t.contains("SQLITE_CONSTRAINT_UNIQUE") || t.contains("SQLITE_CONSTRAINT_PRIMARYKEY")) {
            return REPETIDO;
        }
        if (t.contains("FOREIGN KEY") || t.contains("SQLITE_CONSTRAINT_FOREIGNKEY")) {
            return LIGADO;
        }
        if (t.contains("CHECK CONSTRAINT") || t.contains("NOT NULL CONSTRAINT") || t.contains("SQLITE_CONSTRAINT")) {
            return DATO_INVALIDO;
        }
        if (t.contains("SQLITE_BUSY") || t.contains("DATABASE IS LOCKED")) {
            return OCUPADA;
        }
        return GENERICO;
    }

    /** Lo que responde la nube: los mensajes propios de sus funciones pasan; lo de Postgres se traduce. */
    static String deNube(ErrorNube e) {
        return deNube(e.getMessage(), e.estado());
    }

    /** Lo que guardó la cola de subida cuando la nube rechazó un cambio, en palabras. */
    public static String deNubeTexto(String mensaje) {
        return deNube(mensaje, 0);
    }

    private static String deNube(String mensaje, int estado) {
        String m = mensaje == null ? "" : mensaje;
        String t = m.toLowerCase(Locale.ROOT);
        if (t.contains("duplicate key") || t.contains("already exists") || t.contains("23505")) {
            return REPETIDO;
        }
        if (t.contains("foreign key") || t.contains("23503")) {
            return LIGADO;
        }
        if (t.contains("row-level security") || t.contains("permission denied") || t.contains("42501") || estado == 403) {
            return SIN_PERMISO;
        }
        if (t.contains("jwt") || estado == 401) {
            return SESION;
        }
        if (t.contains("violates") || t.contains("null value") || t.contains("invalid input syntax") || t.contains("23514")) {
            return DATO_INVALIDO;
        }
        if (estado >= 500 && !legible(m)) {
            return "La nube tuvo un problema. Espera un momento e inténtalo de nuevo.";
        }
        return legible(m) ? m.strip() : GENERICO;
    }

    /** Una frase para una persona, no un rastro técnico. */
    static boolean legible(String m) {
        if (m == null || m.isBlank() || m.length() > 400) {
            return false;
        }
        String t = m.toLowerCase(Locale.ROOT);
        return !(t.contains("exception") || t.contains("java.") || t.contains("javax.") || t.contains("sql")
                || t.contains("constraint") || t.contains("\tat ") || t.contains(" at com.") || t.startsWith("{")
                || t.contains("null pointer") || t.equals("null") || t.contains("cannot invoke") || t.contains("index ")
                && t.contains("out of bounds") || t.contains("for input string") || t.contains("http/"));
    }
}
