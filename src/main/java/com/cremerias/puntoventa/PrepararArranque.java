package com.cremerias.puntoventa;

import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.ResultadoLogin;
import com.cremerias.puntoventa.ui.Navegador;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;

/**
 * Solo al armar el instalador ({@code packaging/empaquetar.ps1}): recorre la entrada, la oficina y la caja y se cierra.
 * Java guarda lo que cargó y la caja instalada abre más rápido. Pide una carpeta de datos aparte para no abrir nunca
 * los de una caja de verdad.
 */
final class PrepararArranque {

    private PrepararArranque() {
    }

    static boolean pedido() {
        return Boolean.getBoolean("cremerias.prepararArranque") && Boolean.getBoolean("cremerias.soloLocal")
                && System.getProperty("cremerias.home") != null;
    }

    static void correr(Navegador navegador, AppContext contexto) {
        Timeline pasos = new Timeline(
                new KeyFrame(Duration.seconds(1), e -> {
                    // La base recién hecha trae este usuario; si no, basta con lo que ya cargó la entrada.
                    if (contexto.auth().iniciarSesion("admin", "admin123".toCharArray(), ModoConexion.OFFLINE)
                            instanceof ResultadoLogin.Exitoso ok) {
                        oficina = ok.sesion();
                        navegador.mostrarInicio(oficina);
                    }
                }),
                new KeyFrame(Duration.seconds(5), e -> {
                    if (oficina != null) {
                        navegador.mostrarInicio(new Sesion(oficina.id(), conRol(oficina.usuario(), Rol.CAJERO),
                                oficina.dispositivoId(), oficina.inicio(), oficina.modo()));
                    }
                }),
                new KeyFrame(Duration.seconds(9), e -> Platform.exit()));
        pasos.play();
    }

    private static Sesion oficina;

    private static Usuario conRol(Usuario u, Rol rol) {
        return new Usuario(u.id(), u.sucursalId(), u.nombreCompleto(), u.usuario(), u.passwordHash(), rol, u.activo(),
                u.debeCambiarPassword(), u.intentosFallidos(), u.bloqueadoHasta(), u.ultimoAcceso());
    }
}
