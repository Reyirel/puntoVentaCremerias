package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.service.Permisos;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.UsuarioRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.util.Cambios;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.util.Tiempo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Alta, edición, contraseña, habilitación y borrado (lógico) de usuarios. */
public class UsuarioService {

    public record Fila(Usuario usuario, String sucursal, boolean tieneHorario, boolean accesoBloqueado) {
    }

    private final Database database;
    private final PasswordHasher hasher;
    private final String dispositivoId;
    private final BitacoraRepository bitacora = new BitacoraRepository();
    private final UsuarioRepository usuarios = new UsuarioRepository();

    public UsuarioService(Database database, PasswordHasher hasher, String dispositivoId) {
        this.database = database;
        this.hasher = hasher;
        this.dispositivoId = dispositivoId;
    }

    public List<Fila> listar() {
        return database.con(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT u.id, COALESCE(s.nombre, 'Sin sucursal') AS sucursal,
                           EXISTS (SELECT 1 FROM horarios h WHERE h.usuario_id = u.id AND h.labora = 1) AS con_horario,
                           EXISTS (SELECT 1 FROM bloqueos_acceso b WHERE b.usuario_id = u.id AND b.estado = 'PENDIENTE') AS bloqueado
                    FROM usuarios u LEFT JOIN sucursales s ON s.id = u.sucursal_id
                    WHERE u.eliminado_en IS NULL
                    ORDER BY CASE u.rol WHEN 'ADMINISTRADOR' THEN 0 WHEN 'SUPERVISOR' THEN 1 ELSE 2 END,
                             u.nombre_completo COLLATE NOCASE""");
                 ResultSet rs = ps.executeQuery()) {
                List<String[]> filas = new ArrayList<>();
                while (rs.next()) {
                    filas.add(new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)});
                }
                List<Fila> lista = new ArrayList<>();
                for (String[] f : filas) {
                    lista.add(new Fila(usuarios.porId(c, f[0]).orElseThrow(), f[1], "1".equals(f[2]), "1".equals(f[3])));
                }
                return lista;
            }
        });
    }

    /** Crea un usuario. Devuelve el folio. */
    public String crear(String nombre, String usuario, char[] password, Rol rol, String sucursalId, Usuario quien) {
        try {
            Permisos.exigirAdministrador(quien, "crear usuarios");
            validar(nombre, usuario, rol, sucursalId);
            validarPassword(password, usuario);
            String hash = hasher.hash(password);
            return database.enTransaccion(c -> {
                Permisos.exigirVigente(c, quien);
                validarUsuarioLibre(c, usuario, null);
                String id = Ids.nuevo();
                usuarios.insertar(c, new Usuario(id, sucursalId, nombre.strip(), usuario.strip(), hash, rol, true,
                        false, 0, null, null));
                return bitacora.registrar(c, AccionBitacora.USUARIO_CREADO, quien, dispositivoId, "usuarios", id,
                        nombre.strip() + " (" + usuario.strip() + ") como " + rol.nombre());
            });
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public String editar(Usuario original, String nombre, String usuario, Rol rol, String sucursalId, Usuario quien) {
        Permisos.exigirAdministrador(quien, "editar usuarios");
        validar(nombre, usuario, rol, sucursalId);
        if (original.id().equals(quien.id()) && rol != Rol.ADMINISTRADOR) {
            throw new IllegalStateException("No puedes quitarte a ti mismo el rol de administrador.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            validarUsuarioLibre(c, usuario, original.id());
            // Su turno sigue siendo de la sucursal anterior: vendería con la existencia de una y el corte de otra.
            if (!sucursalId.equals(original.sucursalId()) && conCajaAbierta(c, original.id())) {
                throw new IllegalStateException(
                        "Tiene una caja abierta en su sucursal de ahora. Haz su corte y después cámbialo de sucursal.");
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE usuarios SET nombre_completo = ?, usuario = ?, rol = ?, sucursal_id = ?, actualizado_en = ?
                    WHERE id = ?""")) {
                ps.setString(1, nombre.strip());
                ps.setString(2, usuario.strip());
                ps.setString(3, rol.name());
                ps.setString(4, sucursalId);
                ps.setString(5, Tiempo.ahora());
                ps.setString(6, original.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.USUARIO_EDITADO, quien, dispositivoId, "usuarios",
                    original.id(), nombre.strip() + ": " + new Cambios()
                            .dato("nombre", original.nombreCompleto(), nombre)
                            .dato("usuario", original.usuario(), usuario)
                            .dato("puesto", original.rol().nombre(), rol.nombre())
                            .dato("sucursal", sucursal(c, original.sucursalId()), sucursal(c, sucursalId)).texto());
        });
    }

    private static String sucursal(Connection c, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT nombre FROM sucursales WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public String cambiarPassword(Usuario usuario, char[] password, Usuario quien) {
        try {
            Permisos.exigirAdministrador(quien, "cambiar contraseñas");
            validarPassword(password, usuario.usuario());
            String hash = hasher.hash(password);
            return database.enTransaccion(c -> {
                Permisos.exigirVigente(c, quien);
                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE usuarios SET password_hash = ?, debe_cambiar_password = 0, intentos_fallidos = 0,
                                            bloqueado_hasta = NULL, actualizado_en = ?
                        WHERE id = ?""")) {
                    ps.setString(1, hash);
                    ps.setString(2, Tiempo.ahora());
                    ps.setString(3, usuario.id());
                    ps.executeUpdate();
                }
                return bitacora.registrar(c, AccionBitacora.USUARIO_PASSWORD, quien, dispositivoId, "usuarios",
                        usuario.id(), "Contraseña de " + usuario.nombreCompleto());
            });
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public String cambiarActivo(Usuario usuario, boolean activo, Usuario quien) {
        Permisos.exigirAdministrador(quien, "activar o desactivar usuarios");
        if (usuario.id().equals(quien.id())) {
            throw new IllegalStateException("No puedes deshabilitar tu propio usuario.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            if (!activo) {
                exigirQueSePuedaQuitar(c, usuario, quien);
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE usuarios SET activo = ?, actualizado_en = ? WHERE id = ?")) {
                ps.setBoolean(1, activo);
                ps.setString(2, Tiempo.ahora());
                ps.setString(3, usuario.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, activo ? AccionBitacora.USUARIO_HABILITADO : AccionBitacora.USUARIO_DESHABILITADO,
                    quien, dispositivoId, "usuarios", usuario.id(), usuario.nombreCompleto());
        });
    }

    public String eliminar(Usuario usuario, Usuario quien) {
        Permisos.exigirAdministrador(quien, "eliminar usuarios");
        if (usuario.id().equals(quien.id())) {
            throw new IllegalStateException("No puedes eliminar tu propio usuario.");
        }
        return database.enTransaccion(c -> {
            Permisos.exigirVigente(c, quien);
            exigirQueSePuedaQuitar(c, usuario, quien);
            String ahora = Tiempo.ahora();
            // Se libera el nombre de usuario para que pueda volver a usarse; el id conserva el historial.
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE usuarios SET eliminado_en = ?, activo = 0, usuario = usuario || '#' || substr(id, 1, 8),
                                        actualizado_en = ?
                    WHERE id = ?""")) {
                ps.setString(1, ahora);
                ps.setString(2, ahora);
                ps.setString(3, usuario.id());
                ps.executeUpdate();
            }
            return bitacora.registrar(c, AccionBitacora.USUARIO_ELIMINADO, quien, dispositivoId, "usuarios",
                    usuario.id(), usuario.nombreCompleto() + " (" + usuario.usuario() + ")");
        });
    }

    /** Con caja abierta seguiría vendiendo, y a quien ya se le quitó el acceso no puede quitárselo a otro. */
    private static void exigirQueSePuedaQuitar(Connection c, Usuario usuario, Usuario quien) throws SQLException {
        if (conCajaAbierta(c, usuario.id())) {
            throw new IllegalStateException("El usuario tiene una caja abierta. Haz su corte primero.");
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM usuarios WHERE id = ? AND activo = 1 AND rol = 'ADMINISTRADOR' AND eliminado_en IS NULL")) {
            ps.setString(1, quien.id());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("Tu usuario ya no es administrador activo: cierra tu sesión.");
                }
            }
        }
    }

    /** Para decirlo antes de confirmar: con su caja abierta no se le puede deshabilitar ni eliminar. */
    public boolean tieneCajaAbierta(Usuario usuario) {
        return database.con(c -> conCajaAbierta(c, usuario.id()));
    }

    private static boolean conCajaAbierta(Connection c, String usuarioId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM turnos_caja WHERE usuario_id = ? AND estado = 'ABIERTO'")) {
            ps.setString(1, usuarioId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void validar(String nombre, String usuario, Rol rol, String sucursalId) {
        if (nombre == null || nombre.isBlank()) {
            throw new IllegalArgumentException("Escribe el nombre completo.");
        }
        if (usuario == null || !usuario.strip().matches("[A-Za-z0-9._-]{3,30}")) {
            throw new IllegalArgumentException("El usuario debe tener de 3 a 30 letras o números, sin espacios.");
        }
        if (rol == null) {
            throw new IllegalArgumentException("Elige el rol.");
        }
        if (sucursalId == null) {
            throw new IllegalArgumentException("Elige la sucursal.");
        }
    }

    /** Cuántas letras o números pide una contraseña nueva, igual que en la app. Las de antes siguen sirviendo. */
    public static final int MINIMO_PASSWORD = 8;

    private static void validarPassword(char[] password, String usuario) {
        if (password == null || password.length < MINIMO_PASSWORD) {
            throw new IllegalArgumentException("La contraseña debe tener al menos " + MINIMO_PASSWORD + " letras o números.");
        }
        if (!PasswordHasher.cabe(password)) {
            throw new IllegalArgumentException("La contraseña es demasiado larga. Usa una más corta.");
        }
        if (esFacil(password) || new String(password).equalsIgnoreCase(usuario == null ? "" : usuario.strip())) {
            throw new IllegalArgumentException("Esa contraseña es muy fácil de adivinar. Usa otra que no sea su usuario,"
                    + " ni letras repetidas, ni números seguidos.");
        }
    }

    /** Las que cualquiera prueba primero. */
    private static final java.util.Set<String> CONOCIDAS = java.util.Set.of("admin123", "administrador", "password", "password1",
            "contraseña", "contrasena", "1234567890", "123123", "123123123", "121212", "12121212", "112233", "11223344",
            "123321", "12344321", "qwerty", "qwerty123", "qwertyuiop", "asdfgh", "asdfghjkl", "cremeria", "cremeria1",
            "cremeria123", "abc123", "abcd1234", "1q2w3e4r");

    /** «111111», «123456», «87654321», «abcdef»: siempre el mismo paso entre una letra y la siguiente. */
    private static boolean esFacil(char[] password) {
        if (CONOCIDAS.contains(new String(password).toLowerCase(java.util.Locale.ROOT))) {
            return true;
        }
        int paso = password[1] - password[0];
        if (Math.abs(paso) > 1) {
            return false;
        }
        for (int i = 2; i < password.length; i++) {
            if (password[i] - password[i - 1] != paso) {
                return false;
            }
        }
        return true;
    }

    private static void validarUsuarioLibre(Connection c, String usuario, String excluir) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT nombre_completo FROM usuarios WHERE usuario = ? COLLATE NOCASE AND id <> ?")) {
            ps.setString(1, usuario.strip());
            ps.setString(2, excluir == null ? "" : excluir);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    throw new IllegalArgumentException("El usuario \"" + usuario.strip() + "\" ya existe ("
                            + rs.getString(1) + ").");
                }
            }
        }
    }
}
