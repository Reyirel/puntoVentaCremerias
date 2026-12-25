package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.UsuarioService;
import com.cremerias.puntoventa.ui.componentes.Errores;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Altas de quien no usa una caja: los choferes (con su PIN) y la cuenta del celular de cada camión.
 * El usuario y la contraseña de caja se ponen solos porque nadie los va a usar.
 */
final class AltasSinCaja {

    private AltasSinCaja() {
    }

    /** Por qué todavía no se puede abrir la cuenta del celular de esa ruta (null si ya se puede). */
    static String faltaParaCelular(AdminContexto a, String rutaId) {
        boolean existe = a.admin().usuarios().listar().stream().map(UsuarioService.Fila::usuario)
                .anyMatch(u -> u.activo() && rutaId.equals(u.sucursalId()));
        return existe || a.admin().sucursales().esRuta(rutaId) ? null
                : "Esta ruta todavía no llega a esta caja. Espera unos segundos a que arriba diga «Al día» y vuelve a intentar.";
    }

    /** Abre la cuenta del celular de una ruta; si todavía no existe, la crea primero. */
    static void cuentaDelTelefono(AdminContexto a, String rutaId, String rutaNombre) {
        Usuario existente = a.admin().usuarios().listar().stream().map(UsuarioService.Fila::usuario)
                .filter(u -> u.activo() && rutaId.equals(u.sucursalId())).findFirst().orElse(null);
        if (existente != null) {
            DialogoCuentasApp.mostrar(a, existente);
            return;
        }
        if (!a.admin().sucursales().esRuta(rutaId)) {
            a.avisos().error("Esta ruta todavía no llega a esta caja. Espera a que arriba diga «Al día» y vuelve a intentar.");
            return;
        }
        String usuario = usuarioLibre(a, UsuariosPagina.sugerirUsuario("tel " + rutaNombre));
        a.enFondo("Cuenta del teléfono de " + rutaNombre + " creada. Ponle su correo y contraseña.",
                () -> a.admin().usuarios().crear("Teléfono " + rutaNombre, usuario, claveAlAzar(), Rol.CAJERO, rutaId,
                        a.usuario()),
                () -> {
                    Usuario creado = buscar(a, usuario);
                    if (creado != null) {
                        DialogoCuentasApp.mostrar(a, creado);
                    }
                });
    }

    /** Da de alta a un chofer (o encargado o almacén) en una sola vez: la persona y su PIN. */
    static String crearPersona(AdminContexto a, String nombre) {
        String usuario = usuarioLibre(a, UsuariosPagina.sugerirUsuario(nombre));
        String sucursalId = a.admin().sucursales().almacen().map(s -> s.id())
                .orElseGet(() -> a.admin().sucursales().activas().get(0).id());
        a.admin().usuarios().crear(nombre, usuario, claveAlAzar(), Rol.CAJERO, sucursalId, a.usuario());
        Usuario creado = buscar(a, usuario);
        if (creado == null) {
            throw new IllegalStateException("No se pudo crear a " + nombre + ".");
        }
        return creado.id();
    }

    /** Lo pone en el personal del camión. Espera unos segundos a que la persona suba a la nube. */
    static void ponerEnRuta(AdminContexto a, String usuarioId, String nombre, String rolRuta, String rutaId, String pin,
                            Runnable listo) {
        a.ctx().sincronizador().revisarAhora();
        ConexionNube.guardar(a, null, s -> {
            Exception ultimo = null;
            for (int intento = 0; intento < 10; intento++) {
                try {
                    RutasDatos.guardarPersonal(s, usuarioId, rolRuta, rutaId, pin);
                    return true;
                } catch (Exception e) {
                    ultimo = e;
                    a.ctx().sincronizador().revisarAhora();
                    Thread.sleep(2000);
                }
            }
            throw new IllegalStateException("No se pudo dar de alta en el teléfono del camión: revisa que arriba diga "
                    + "«Al día» y vuelve a intentarlo en «Distribuidores». (" + Errores.mensaje(ultimo) + ")");
        }, x -> {
            a.avisos().exito(nombre + " ya aparece en el teléfono del camión como "
                    + RutasDatos.rolRuta(rolRuta).toLowerCase(Locale.ROOT) + ". Entra con su nombre y su PIN.");
            if (listo != null) {
                listo.run();
            }
        });
    }

    static Usuario buscar(AdminContexto a, String usuario) {
        return a.admin().usuarios().listar().stream().map(UsuarioService.Fila::usuario)
                .filter(x -> x.usuario().equalsIgnoreCase(usuario)).findFirst().orElse(null);
    }

    static String usuarioLibre(AdminContexto a, String base) {
        String raiz = base == null || base.length() < 3 ? "persona" : base.length() > 26 ? base.substring(0, 26) : base;
        Set<String> usados = new HashSet<>();
        a.admin().usuarios().listar().forEach(f -> usados.add(f.usuario().usuario().toLowerCase(Locale.ROOT)));
        String candidato = raiz;
        for (int i = 2; usados.contains(candidato); i++) {
            candidato = raiz + i;
        }
        return candidato;
    }

    static char[] claveAlAzar() {
        String letras = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom azar = new SecureRandom();
        char[] c = new char[20];
        for (int i = 0; i < c.length; i++) {
            c[i] = letras.charAt(azar.nextInt(letras.length()));
        }
        return c;
    }
}
