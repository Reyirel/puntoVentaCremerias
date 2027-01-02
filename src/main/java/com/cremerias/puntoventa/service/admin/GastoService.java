package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.model.AccionBitacora;
import com.cremerias.puntoventa.model.Gasto;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.GastoRepository;
import com.cremerias.puntoventa.util.Cambios;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

/**
 * Gastos fijos y variables de cada sucursal (renta, servicios, nómina patronal, etc.), para medir
 * la utilidad neta. Solo el administrador los captura y consulta; se valida aquí, no solo en la UI.
 */
public class GastoService {

    private final Database database;
    private final String dispositivoId;
    private final GastoRepository gastos = new GastoRepository();
    private final BitacoraRepository bitacora = new BitacoraRepository();

    public GastoService(Database database, String dispositivoId) {
        this.database = database;
        this.dispositivoId = dispositivoId;
    }

    public List<Gasto> listar(Usuario quien, String sucursalId, YearMonth mes) {
        validarAdmin(quien);
        ZoneId zona = ZoneId.systemDefault();
        Instant desde = mes.atDay(1).atStartOfDay(zona).toInstant();
        Instant hasta = mes.plusMonths(1).atDay(1).atStartOfDay(zona).toInstant();
        return database.con(c -> gastos.listar(c, sucursalId, desde, hasta));
    }

    /** Suma de gastos del periodo (cualquier rango, no solo un mes), para la utilidad neta de Indicadores. */
    public long totalPeriodo(Usuario quien, String sucursalId, LocalDate desde, LocalDate hasta) {
        validarAdmin(quien);
        ZoneId zona = ZoneId.systemDefault();
        Instant inicio = desde.atStartOfDay(zona).toInstant();
        Instant fin = hasta.plusDays(1).atStartOfDay(zona).toInstant();
        return database.con(c -> gastos.sumar(c, sucursalId, inicio, fin));
    }

    /**
     * Los gastos fijos del mes anterior que este mes todavía no tiene (mismo concepto y categoría): la
     * renta y la luz se repiten cada mes y antes había que capturarlas una por una.
     */
    public List<Gasto> fijosPorRepetir(Usuario quien, String sucursalId, YearMonth mes) {
        List<Gasto> esteMes = listar(quien, sucursalId, mes);
        java.util.Map<String, List<Gasto>> yaEstan = new java.util.HashMap<>();
        for (Gasto g : esteMes) {
            yaEstan.computeIfAbsent(claveRepetido(g), x -> new java.util.ArrayList<>()).add(g);
        }
        List<Gasto> antes = repetibles(quien, sucursalId, mes.minusMonths(1));
        // Dos rentas con el mismo nombre son dos pagos: cada uno registrado este mes quita uno solo, primero el que
        // costó lo mismo.
        List<Gasto> faltan = new java.util.ArrayList<>();
        for (Gasto g : antes) {
            if (!yaEstan.getOrDefault(claveRepetido(g), new java.util.ArrayList<>()).removeIf(new UnaVez(g.montoCentavos()))) {
                faltan.add(g);
            }
        }
        return faltan.stream().filter(g -> {
            List<Gasto> otros = yaEstan.getOrDefault(claveRepetido(g), List.of());
            if (otros.isEmpty()) {
                return true;
            }
            otros.removeFirst(); // la luz o una renta que subió: es el mismo pago con otro monto
            return false;
        }).toList();
    }

    /**
     * Los que se pagaban y el mes pasado ya no se registraron (se busca hasta tres meses atrás). No cuentan como pendientes,
     * porque pudieron dejar de pagarse; solo se enseñan al registrar los de este mes.
     */
    public List<Gasto> salteados(Usuario quien, String sucursalId, YearMonth mes) {
        java.util.Set<String> vistos = new java.util.HashSet<>();
        listar(quien, sucursalId, mes).forEach(g -> vistos.add(claveRepetido(g)));
        repetibles(quien, sucursalId, mes.minusMonths(1)).forEach(g -> vistos.add(claveRepetido(g)));
        List<Gasto> lista = new java.util.ArrayList<>();
        for (int atras = 2; atras <= 3; atras++) {
            repetibles(quien, sucursalId, mes.minusMonths(atras)).stream().filter(g -> vistos.add(claveRepetido(g)))
                    .forEach(lista::add);
        }
        return lista;
    }

    /** La luz cambia de monto, pero también llega cada mes: al registrarla se corrige cuánto fue. */
    private List<Gasto> repetibles(Usuario quien, String sucursalId, YearMonth mes) {
        return listar(quien, sucursalId, mes).stream()
                .filter(g -> g.tipo() == com.cremerias.puntoventa.model.TipoGasto.FIJO
                        || g.categoria() == com.cremerias.puntoventa.model.CategoriaGasto.ELECTRICIDAD)
                .toList();
    }

    /** Solo el primero que costó lo mismo. */
    private static final class UnaVez implements java.util.function.Predicate<Gasto> {
        private final long monto;
        private boolean usado;

        UnaVez(long monto) {
            this.monto = monto;
        }

        @Override
        public boolean test(Gasto g) {
            if (usado || g.montoCentavos() != monto) {
                return false;
            }
            usado = true;
            return true;
        }
    }

    /** Registra en {@code mes} una copia de cada gasto fijo, el mismo día del mes (o el último, si no existe). */
    public int repetirFijos(Usuario quien, List<Gasto> fijos, YearMonth mes) {
        validarAdmin(quien);
        ZoneId zona = ZoneId.systemDefault();
        int hechos = 0;
        for (Gasto g : fijos) {
            int dia = g.fecha() == null ? 1 : g.fecha().atZone(zona).getDayOfMonth();
            Instant fecha = mes.atDay(Math.min(dia, mes.lengthOfMonth())).atStartOfDay(zona).toInstant();
            guardar(new Gasto(null, null, g.sucursalId(), fecha, g.categoria(), g.tipo(), conMes(g.concepto(), mes),
                    g.montoCentavos(), g.nota(), null, null), quien);
            hechos++;
        }
        return hechos;
    }

    private static String claveRepetido(Gasto g) {
        String concepto = java.text.Normalizer.normalize(g.concepto() == null ? "" : g.concepto().strip(),
                java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
        String sinMes = concepto;
        for (String m : MESES) {
            sinMes = sinMes.replaceAll("\\b" + m + "\\b", "");
        }
        // «Internet diciembre 2026» e «Internet enero 2027» son el mismo pago.
        concepto = sinMes.equals(concepto) ? concepto : sinMes.replaceAll("\\b20\\d\\d\\b", "");
        return g.sucursalId() + "|" + g.categoria() + "|" + concepto.replaceAll("\\s+", " ").strip();
    }

    private static final String[] MESES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
            "septiembre", "octubre", "noviembre", "diciembre"};

    /** «Renta de noviembre» copiada a diciembre se llama «Renta de diciembre». */
    public static String conMes(String concepto, YearMonth mes) {
        if (concepto == null) {
            return null;
        }
        String nuevo = MESES[mes.getMonthValue() - 1];
        String resultado = concepto;
        for (String m : MESES) {
            resultado = resultado.replaceAll("\\b" + m + "\\b", nuevo);
            String mayus = Character.toUpperCase(m.charAt(0)) + m.substring(1);
            resultado = resultado.replaceAll("\\b" + m.toUpperCase(java.util.Locale.ROOT) + "\\b", nuevo.toUpperCase(java.util.Locale.ROOT));
            resultado = resultado.replaceAll("\\b" + mayus + "\\b", Character.toUpperCase(nuevo.charAt(0)) + nuevo.substring(1));
        }
        return resultado.equals(concepto) && !concepto.toLowerCase(java.util.Locale.ROOT).contains(nuevo) ? resultado
                : resultado.replaceAll("\\b20\\d\\d\\b", String.valueOf(mes.getYear()));
    }

    /** Crea (id nulo) o edita un gasto. Devuelve el folio. */
    public String guardar(Gasto g, Usuario quien) {
        validarAdmin(quien);
        validar(g);
        boolean nuevo = g.id() == null;
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            // La bitácora exige un folio único por registro; el del gasto solo se asigna al crearlo y ya no cambia.
            String folioBitacora = bitacora.siguienteFolio(c, AccionBitacora.GASTO_CREADO.prefijo(), dispositivoId);
            Gasto aGuardar = nuevo ? new Gasto(Ids.nuevo(), folioBitacora, g.sucursalId(), g.fecha(), g.categoria(),
                    g.tipo(), g.concepto(), g.montoCentavos(), g.nota(), quien.id(), quien.nombreCompleto()) : g;
            Gasto antes = nuevo ? null : gastos.porId(c, g.id()).orElse(null);
            if (nuevo) {
                gastos.insertar(c, aGuardar);
            } else {
                gastos.actualizar(c, aGuardar);
            }
            return bitacora.registrar(c, nuevo ? AccionBitacora.GASTO_CREADO : AccionBitacora.GASTO_EDITADO, quien,
                    dispositivoId, "gastos", aGuardar.id(), descripcion(aGuardar)
                            + (antes == null ? "" : " (" + queCambio(antes, aGuardar) + ")"), folioBitacora);
        });
    }

    public String eliminar(Gasto g, Usuario quien) {
        validarAdmin(quien);
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            gastos.eliminar(c, g.id());
            return bitacora.registrar(c, AccionBitacora.GASTO_ELIMINADO, quien, dispositivoId, "gastos", g.id(),
                    descripcion(g));
        });
    }

    /** «Deshacer» justo después de eliminar un gasto por error. */
    public String restaurar(Gasto g, Usuario quien) {
        validarAdmin(quien);
        return database.enTransaccion(c -> {
            com.cremerias.puntoventa.service.Permisos.exigirVigente(c, quien);
            gastos.restaurar(c, g.id());
            return bitacora.registrar(c, AccionBitacora.GASTO_EDITADO, quien, dispositivoId, "gastos", g.id(),
                    "Se deshizo la eliminación: " + descripcion(g));
        });
    }

    private static String queCambio(Gasto antes, Gasto ahora) {
        return new Cambios()
                .dato("monto", Dinero.formatear(antes.montoCentavos()), Dinero.formatear(ahora.montoCentavos()))
                .dato("concepto", antes.concepto(), ahora.concepto())
                .dato("categoría", antes.categoria().nombre(), ahora.categoria().nombre())
                .dato("tipo", antes.tipo().nombre(), ahora.tipo().nombre())
                .dato("fecha", dia(antes.fecha()), dia(ahora.fecha()))
                .si(!antes.sucursalId().equals(ahora.sucursalId()), "se pasó a otra sucursal")
                .dato("nota", antes.nota(), ahora.nota()).texto();
    }

    private static String dia(java.time.Instant fecha) {
        return com.cremerias.puntoventa.util.EnPalabras.fecha(fecha.atZone(java.time.ZoneId.systemDefault()).toLocalDate());
    }

    private static String descripcion(Gasto g) {
        return g.categoria().nombre() + " (" + g.tipo().nombre() + "): " + g.concepto() + ", "
                + Dinero.formatear(g.montoCentavos());
    }

    private static void validar(Gasto g) {
        if (g.sucursalId() == null) {
            throw new IllegalArgumentException("Elige la sucursal.");
        }
        if (g.fecha() == null) {
            throw new IllegalArgumentException("Elige la fecha del gasto.");
        }
        if (g.fecha().isAfter(Instant.now().plus(java.time.Duration.ofDays(40)))) {
            throw new IllegalArgumentException("Esa fecha todavía está muy lejos: revisa el mes y el año.");
        }
        if (g.categoria() == null) {
            throw new IllegalArgumentException("Elige la categoría.");
        }
        if (g.tipo() == null) {
            throw new IllegalArgumentException("Elige si es fijo o variable.");
        }
        if (g.concepto() == null || g.concepto().isBlank()) {
            throw new IllegalArgumentException("Escribe el concepto del gasto.");
        }
        if (g.montoCentavos() <= 0) {
            throw new IllegalArgumentException("El monto debe ser mayor a cero.");
        }
        if (g.montoCentavos() > 1_000_000_00L) {
            throw new IllegalArgumentException("Es más de un millón de pesos: revisa que no sobre un cero.");
        }
    }

    private static void validarAdmin(Usuario quien) {
        if (quien.rol() != Rol.ADMINISTRADOR) {
            throw new IllegalStateException("Solo el administrador puede ver y capturar gastos.");
        }
    }
}
