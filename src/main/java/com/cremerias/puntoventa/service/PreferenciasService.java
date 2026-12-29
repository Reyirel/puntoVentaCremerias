package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.ConfigLocalRepository;
import com.cremerias.puntoventa.repository.UsuarioRepository;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Preferencias de esta terminal guardadas en la base local. */
public class PreferenciasService {

    private final Database database;
    private final ConfigLocalRepository config = new ConfigLocalRepository();
    private final UsuarioRepository usuarios = new UsuarioRepository();
    private static final String PERSONAS = "ui.personas_del_equipo";

    public PreferenciasService(Database database) {
        this.database = database;
    }

    /** Cuántas personas caben en «¿Quién eres?» sin tener que recorrer la lista. */
    private static final int MAXIMO_PERSONAS = 5;

    /**
     * Quienes ya entraron en esta computadora y se dejaron recordar, primero la última. Quien se dio de baja
     * ya no sale.
     */
    public List<Usuario> personasDelEquipo() {
        return database.con(c -> {
            List<Usuario> personas = new ArrayList<>();
            for (String id : idsDePersonas(c)) {
                usuarios.porId(c, id).filter(Usuario::activo).ifPresent(personas::add);
            }
            if (personas.isEmpty()) {
                // Antes solo se recordaba el último usuario escrito.
                Optional<String> ultimo = config.obtener(c, ConfigLocalRepository.ULTIMO_USUARIO);
                if (ultimo.isPresent()) {
                    usuarios.buscarPorUsuario(c, ultimo.get()).filter(Usuario::activo).ifPresent(personas::add);
                }
            }
            return personas;
        });
    }

    /** La persona entró: queda primera en la lista, o sale de ella si no quiere que se le recuerde. */
    public void recordarPersona(String usuarioId, boolean recordar) {
        database.con(c -> {
            List<String> ids = new ArrayList<>(idsDePersonas(c));
            ids.remove(usuarioId);
            if (recordar) {
                ids.addFirst(usuarioId);
            }
            config.guardar(c, PERSONAS, String.join(",", ids.subList(0, Math.min(ids.size(), MAXIMO_PERSONAS))));
            config.eliminar(c, ConfigLocalRepository.ULTIMO_USUARIO);
            return null;
        });
    }

    private List<String> idsDePersonas(Connection c) throws SQLException {
        return config.obtener(c, PERSONAS).filter(v -> !v.isBlank()).map(v -> List.of(v.split(","))).orElse(List.of());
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

    /** Sin animaciones ni sombras. Mientras nadie lo elija, lo decide la caja según lo que aguanta esta computadora. */
    public boolean movimientoReducido() {
        return movimientoElegido().orElseGet(() -> !aguantaAnimaciones());
    }

    /** Lo que eligió la persona: tranquilo o animado; vacío si lo dejó en automático. */
    public Optional<Boolean> movimientoElegido() {
        return database.con(c -> config.obtener(c, ConfigLocalRepository.MOVIMIENTO_REDUCIDO)).map("1"::equals);
    }

    /** Lo que decide «Automático»: la fuerza del equipo y cómo se vieron de verdad las últimas entradas. */
    public boolean aguantaAnimaciones() {
        return !esLenta(Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory())
                && !seVeTrabado(java.time.LocalDate.now());
    }

    private static final int TRABADAS = 2;
    /** Cada tanto se vuelve a probar: pudo ser un mal día (Windows actualizándose) y no la computadora. */
    private static final int DIAS_PARA_PROBAR = 14;

    boolean seVeTrabado(java.time.LocalDate hoy) {
        String[] p = trabado();
        return Integer.parseInt(p[0]) >= TRABADAS && hoy.isBefore(java.time.LocalDate.parse(p[1]).plusDays(DIAS_PARA_PROBAR));
    }

    /** Cómo se vio la animación de entrada. Una vez trabada puede ser casualidad; dos seguidas, ya no. */
    public void anotarMovimiento(boolean fluido, java.time.LocalDate hoy) {
        int antes = Integer.parseInt(trabado()[0]);
        int ahora = fluido ? 0 : Math.min(TRABADAS, antes + 1);
        if (antes == 0 && ahora == 0) {
            return;
        }
        database.con(c -> {
            config.guardar(c, ConfigLocalRepository.MOVIMIENTO_TRABADO, ahora + "|" + hoy);
            return null;
        });
    }

    private String[] trabado() {
        return database.con(c -> config.obtener(c, ConfigLocalRepository.MOVIMIENTO_TRABADO))
                .filter(v -> v.matches("\\d\\|\\d{4}-\\d{2}-\\d{2}")).orElse("0|2000-01-01").split("\\|");
    }

    /** Otra vez en automático: también se olvida lo medido, para volver a probar. */
    public void movimientoAutomatico() {
        database.con(c -> {
            config.eliminar(c, ConfigLocalRepository.MOVIMIENTO_REDUCIDO);
            config.eliminar(c, ConfigLocalRepository.MOVIMIENTO_TRABADO);
            return null;
        });
    }

    /** @param memoria la que Java puede usar, que es la cuarta parte de la del equipo: 1 GB son 4 GB */
    static boolean esLenta(int procesadores, long memoria) {
        return procesadores <= 2 || memoria <= 1_100L * 1024 * 1024;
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

    /** Es su primera vez: para esta persona todo es nuevo, no hay nada que contarle. */
    public boolean sinNovedadesPrevias(String usuarioId) {
        return database.con(c -> config.obtener(c, "ui.novedades." + usuarioId)).isEmpty();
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
