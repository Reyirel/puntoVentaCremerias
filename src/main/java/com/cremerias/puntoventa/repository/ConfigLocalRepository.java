package com.cremerias.puntoventa.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public class ConfigLocalRepository {

    public static final String ULTIMO_USUARIO = "login.ultimo_usuario";
    /** La última hora que se supo por la nube: esta computadora no puede marcar una anterior. */
    public static final String HORA_BUENA = "reloj.hora_buena";
    public static final String TEMA = "ui.tema";
    public static final String MOVIMIENTO_REDUCIDO = "ui.movimiento_reducido";
    /** Entradas seguidas en que las animaciones se vieron trabadas, y qué día: «2|2026-12-29». */
    public static final String MOVIMIENTO_TRABADO = "ui.movimiento_trabado";
    public static final String MENU_COMPACTO = "ui.menu_compacto";
    /** Más el nombre del grupo: «1» plegado, «0» abierto. */
    public static final String MENU_PLEGADO = "ui.menu_plegado.";
    public static final String RESUMEN_OCULTO = "ui.resumen_oculto";
    public static final String TICKET_NEGRITAS = "ticket.todo_en_negritas";
    public static final String TAMANO_INTERFAZ = "ui.tamano";
    /** «Primeros pasos» encogido a un renglón. */
    public static final String PRIMEROS_PASOS_OCULTOS = "ui.primeros_pasos_ocultos";
    /** Prefijo: se le agrega el id del usuario (cada persona ve el tutorial una vez en cada caja). */
    public static final String TUTORIAL_VISTO = "ui.tutorial_visto.";
    /** Guía de una pantalla ya vista: le sigue {@code <pantalla>.<usuarioId>}. */
    public static final String GUIA_VISTA = "ui.guia_vista.";

    public Optional<String> obtener(Connection c, String clave) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT valor FROM config_local WHERE clave = ?")) {
            ps.setString(1, clave);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getString(1)) : Optional.empty();
            }
        }
    }

    public void guardar(Connection c, String clave, String valor) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO config_local (clave, valor) VALUES (?, ?)
                ON CONFLICT (clave) DO UPDATE SET valor = excluded.valor""")) {
            ps.setString(1, clave);
            ps.setString(2, valor);
            ps.executeUpdate();
        }
    }

    public void eliminar(Connection c, String clave) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM config_local WHERE clave = ?")) {
            ps.setString(1, clave);
            ps.executeUpdate();
        }
    }
}
