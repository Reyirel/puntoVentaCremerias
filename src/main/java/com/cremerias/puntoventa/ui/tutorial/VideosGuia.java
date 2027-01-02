package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.config.AppPaths;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.Texto;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;

/** Los videos cortos de «Guías»: el trabajo completo, hecho en la pantalla de verdad, con voz y letreros. */
final class VideosGuia {

    private static final Set<Rol> ADMIN = Set.of(Rol.ADMINISTRADOR);
    private static final Set<Rol> RECIBE = Set.of(Rol.ADMINISTRADOR, Rol.SUPERVISOR);
    private static final Set<Rol> TODOS = Set.of(Rol.values());

    /** {@code palabras}: otras formas en que alguien lo buscaría. */
    record Video(String numero, String titulo, String paraQue, int segundos, Set<Rol> roles, String palabras) {

        String duracion() {
            return tiempo(segundos);
        }

        String clave() {
            return "video." + numero;
        }
    }

    /** En el orden del trabajo: al terminar uno se ofrece el que sigue. */
    private static final List<Video> VIDEOS = List.of(
            new Video("01", "Dar de alta un producto", "Del nombre y su código al precio con que se vende.", 64, ADMIN,
                    "nuevo agregar crear clave"),
            new Video("02", "Registrar una compra", "Lo que trajo el proveedor entra al almacén con su costo.", 59, ADMIN,
                    "proveedor mercancía factura bonificado"),
            new Video("03", "Ganancia, mayoreo y promociones", "Cuánto se gana y cuándo el precio baja solo.", 73, ADMIN,
                    "precio oferta rebaja porcentaje"),
            new Video("04", "Surtir a una tienda", "Mandarle mercancía del almacén a una tienda.", 56, ADMIN,
                    "enviar pedido sucursal piden"),
            new Video("05", "Recibir la mercancía", "Contar lo que llegó y decir si algo faltó.", 36, RECIBE,
                    "recepción surtido dañado no llegó completo"),
            new Video("06", "Vender y cobrar", "Un día en la caja: escanear, cobrar y dar cambio.", 80, TODOS,
                    "venta tarjeta efectivo espera cajero"),
            new Video("07", "Devolución de un cliente", "El cliente regresa algo y se le devuelve su dinero.", 48, TODOS,
                    "regresar cancelar ticket reembolso"),
            new Video("08", "Corte de caja", "Contar el cajón al terminar el turno.", 42, TODOS,
                    "cerrar turno dinero billetes"),
            new Video("09", "Revisar el día", "Los tickets, las devoluciones y los cortes de todas las tiendas.", 39, ADMIN,
                    "ventas faltante sobrante"),
            new Video("10", "Aclarar faltantes y cobrar a las tiendas", "Lo que no llegó bien y el dinero que deben.", 51,
                    ADMIN, "abono deuda crédito saldo"),
            new Video("11", "Contar el inventario", "Ver si lo que dice el sistema es lo que hay.", 62, ADMIN,
                    "conteo ajuste merma dañado"),
            new Video("12", "Abrir una tienda nueva", "Crear la tienda y dar de alta a quien la va a atender.", 55, ADMIN,
                    "sucursal usuario empleado contraseña"),
            new Video("13", "Gastos, sueldos y comisiones", "Anotar la renta, pagar la semana y ver las comisiones.", 62,
                    ADMIN, "nómina luz pago"),
            new Video("14", "Cómo va el negocio", "Cuánto se vendió, cuánto se ganó y qué hizo cada quien.", 26, ADMIN,
                    "indicadores historial comparar utilidad"));

    private VideosGuia() {
    }

    static List<Video> para(Rol rol) {
        return VIDEOS.stream().filter(v -> v.roles().contains(rol)).toList();
    }

    static List<Video> buscar(List<Video> videos, String texto) {
        String q = Texto.normalizar(texto);
        return q.isEmpty() ? videos : videos.stream()
                .filter(v -> Texto.contiene(q, v.titulo(), v.paraQue(), v.palabras())).toList();
    }

    /** El video que le sigue en la lista de ese puesto; {@code null} si era el último. */
    static Video siguiente(Video v, Rol rol) {
        List<Video> suyos = para(rol);
        int i = suyos.indexOf(v) + 1;
        return i > 0 && i < suyos.size() ? suyos.get(i) : null;
    }

    static String tiempo(double segundos) {
        long s = Math.max(0, Math.round(segundos));
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    /** El video viene dentro del programa y el reproductor necesita un archivo: se copia la primera vez que se ve. */
    static Path archivo(Video v) throws IOException {
        URL dentro = VideosGuia.class.getResource("/com/cremerias/puntoventa/videos/" + v.numero() + ".mp4");
        if (dentro == null) {
            throw new IOException("No está el video " + v.numero());
        }
        var conexion = dentro.openConnection();
        try (InputStream in = conexion.getInputStream()) {
            long mide = conexion.getContentLengthLong();
            Path carpeta = Files.createDirectories(AppPaths.home().resolve("videos"));
            Path archivo = carpeta.resolve(v.numero() + ".mp4");
            // Una versión nueva del programa puede traer el video cambiado.
            if (!Files.exists(archivo) || Files.size(archivo) != mide) {
                Path copia = Files.createTempFile(carpeta, v.numero(), ".tmp");
                try {
                    Files.copy(in, copia, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(copia, archivo, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(copia);
                }
            }
            return archivo;
        }
    }
}
