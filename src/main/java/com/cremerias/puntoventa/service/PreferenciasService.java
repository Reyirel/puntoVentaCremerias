package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.repository.ConfigLocalRepository;

import java.util.Optional;

/** Preferencias de esta terminal guardadas en la base local. */
public class PreferenciasService {

    private final Database database;
    private final ConfigLocalRepository config = new ConfigLocalRepository();

    public PreferenciasService(Database database) {
        this.database = database;
    }

    public Optional<String> ultimoUsuario() {
        return database.con(c -> config.obtener(c, ConfigLocalRepository.ULTIMO_USUARIO));
    }

    public void recordarUsuario(String usuario) {
        database.con(c -> {
            if (usuario == null) {
                config.eliminar(c, ConfigLocalRepository.ULTIMO_USUARIO);
            } else {
                config.guardar(c, ConfigLocalRepository.ULTIMO_USUARIO, usuario);
            }
            return null;
        });
    }

    public boolean temaOscuro() {
        return database.con(c -> config.obtener(c, ConfigLocalRepository.TEMA)).map("oscuro"::equals).orElse(false);
    }

    /** Tamaño de la interfaz en porcentaje (100 = normal). Es del equipo, no de cada usuario. */
    public int tamano() {
        return database.con(c -> config.obtener(c, ConfigLocalRepository.TAMANO_INTERFAZ)).map(v -> {
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return 100;
            }
        }).orElse(100);
    }

    public void guardarTamano(int porcentaje) {
        database.con(c -> {
            config.guardar(c, ConfigLocalRepository.TAMANO_INTERFAZ, String.valueOf(porcentaje));
            return null;
        });
    }

    public void guardarTemaOscuro(boolean oscuro) {
        database.con(c -> {
            config.guardar(c, ConfigLocalRepository.TEMA, oscuro ? "oscuro" : "claro");
            return null;
        });
    }

    /** Sin animaciones de transición (para quien las encuentra molestas o en equipos lentos). */
    public boolean movimientoReducido() {
        return marcada(ConfigLocalRepository.MOVIMIENTO_REDUCIDO);
    }

    public void guardarMovimientoReducido(boolean reducido) {
        marcar(ConfigLocalRepository.MOVIMIENTO_REDUCIDO, reducido);
    }

    /** Menú lateral del panel solo con íconos. */
    public boolean menuCompacto() {
        return marcada(ConfigLocalRepository.MENU_COMPACTO);
    }

    public void guardarMenuCompacto(boolean compacto) {
        marcar(ConfigLocalRepository.MENU_COMPACTO, compacto);
    }

    /** Si un grupo del menú lateral está plegado; vacío si la persona nunca lo ha tocado en esta caja. */
    public java.util.Optional<Boolean> grupoPlegado(String grupo) {
        return database.con(c -> config.obtener(c, ConfigLocalRepository.MENU_PLEGADO + grupo)).map("1"::equals);
    }

    public void guardarGrupoPlegado(String grupo, boolean plegado) {
        marcar(ConfigLocalRepository.MENU_PLEGADO + grupo, plegado);
    }

    /** «Primeros pasos» de Avisos encogido a un renglón. */
    public boolean primerosPasosOcultos() {
        return marcada(ConfigLocalRepository.PRIMEROS_PASOS_OCULTOS);
    }

    public void guardarPrimerosPasosOcultos(boolean ocultos) {
        marcar(ConfigLocalRepository.PRIMEROS_PASOS_OCULTOS, ocultos);
    }

    /** Imprimir todo el ticket en negritas (sale más oscuro en térmicas con poco contraste). */
    public boolean ticketEnNegritas() {
        return marcada(ConfigLocalRepository.TICKET_NEGRITAS);
    }

    public void guardarTicketEnNegritas(boolean negritas) {
        marcar(ConfigLocalRepository.TICKET_NEGRITAS, negritas);
    }

    /** Si esta persona ya vio (o saltó) el tutorial de bienvenida en esta caja. */
    public boolean tutorialVisto(String usuarioId) {
        return marcada(ConfigLocalRepository.TUTORIAL_VISTO + usuarioId);
    }

    public void guardarTutorialVisto(String usuarioId) {
        marcar(ConfigLocalRepository.TUTORIAL_VISTO + usuarioId, true);
    }

    /** Si esta persona ya vio en esta caja la guía de una pantalla (se muestra una sola vez). */
    public boolean guiaVista(String usuarioId, String pantalla) {
        return marcada(ConfigLocalRepository.GUIA_VISTA + pantalla + "." + usuarioId);
    }

    public void guardarGuiaVista(String usuarioId, String pantalla) {
        marcar(ConfigLocalRepository.GUIA_VISTA + pantalla + "." + usuarioId, true);
    }

    /** Si la persona ocultó el resumen de números de arriba de las listas. */
    public boolean resumenOculto() {
        return marcada(ConfigLocalRepository.RESUMEN_OCULTO);
    }

    public void guardarResumenOculto(boolean oculto) {
        marcar(ConfigLocalRepository.RESUMEN_OCULTO, oculto);
    }

    /** Qué producto resultó ser un renglón de las facturas de un proveedor, para no volver a preguntarlo. */
    public Optional<String> productoDeFactura(String huella) {
        return database.con(c -> config.obtener(c, "factura.producto." + huella));
    }

    public void recordarProductoDeFactura(String huella, String productoId) {
        database.con(c -> {
            config.guardar(c, "factura.producto." + huella, productoId);
            return null;
        });
    }

    /** Si esta persona ya vio esa edición de «Qué hay de nuevo». */
    public boolean novedadesVistas(String usuarioId, String edicion) {
        return database.con(c -> config.obtener(c, "ui.novedades." + usuarioId)).map(edicion::equals).orElse(false);
    }

    public void guardarNovedadesVistas(String usuarioId, String edicion) {
        database.con(c -> {
            config.guardar(c, "ui.novedades." + usuarioId, edicion);
            return null;
        });
    }

    private boolean marcada(String clave) {
        return database.con(c -> config.obtener(c, clave)).map("1"::equals).orElse(false);
    }

    private void marcar(String clave, boolean valor) {
        database.con(c -> {
            config.guardar(c, clave, valor ? "1" : "0");
            return null;
        });
    }
}
