package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.MetodoPago;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.Pago;

import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Si el corte se hizo desde otro lado, nada se puede registrar en el turno que ya se cerró. */
class TurnoCerradoTest {

    @TempDir
    Path carpeta;

    private Database db;
    private CajaService caja;
    private VentaService ventas;
    private Sesion cajero;
    private Sesion supervisor;
    private List<VentaService.Renglon> renglones;
    private final List<Pago> pagos = List.of(new Pago(MetodoPago.EFECTIVO, 100_000, null));

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("turno.db"));
        new Migraciones(db).aplicar();
        PasswordHasher hasher = new PasswordHasher(4);
        String matriz = new DatosIniciales(db, hasher).sembrarSiVacia();
        new DatosDemo(db).cargarSiVacio(matriz);
        String equipo = db.con(c -> new DispositivoRepository().obtenerOCrear(c, matriz));
        AuthService auth = new AuthService(db, hasher, Clock.systemUTC(), equipo);
        cajero = entrar(auth, "cajero", "cajero123");
        supervisor = entrar(auth, "supervisor", "super123");
        caja = new CajaService(db, equipo);
        ventas = new VentaService(db, equipo);
        CatalogoService catalogo = new CatalogoService(db, matriz);
        catalogo.recargar();
        renglones = List.of(new VentaService.Renglon(catalogo.buscar("bolillo", 1).getFirst(), BigDecimal.TWO));
    }

    private static Sesion entrar(AuthService auth, String usuario, String clave) {
        return ((ResultadoLogin.Exitoso) auth.iniciarSesion(usuario, clave.toCharArray(), ModoConexion.OFFLINE)).sesion();
    }

    @Test
    void noSeVendeNiSeMueveEfectivoEnUnTurnoCerrado() {
        Turno turno = caja.abrir(cajero, 0);
        ventas.registrar(renglones, pagos, cajero, turno);
        caja.cerrar(turno, caja.resumen(turno).efectivoEsperado(), null, supervisor.usuario());

        assertThrows(IllegalStateException.class, () -> ventas.registrar(renglones, pagos, cajero, turno));
        assertThrows(IllegalStateException.class, () -> caja.registrarMovimiento(turno,
                CajaService.TipoMovimiento.ENTRADA, 5_000, "Cambio", cajero.usuario(), null));

        assertEquals(1, caja.resumen(turno).numeroVentas());
        assertEquals(0, caja.resumen(turno).entradas());
    }

    @Test
    void noSeCancelaUnaVentaDeUnCorteYaHecho() {
        Turno turno = caja.abrir(cajero, 0);
        String venta = ventas.registrar(renglones, pagos, cajero, turno).ventaId();
        caja.cerrar(turno, caja.resumen(turno).efectivoEsperado(), null, supervisor.usuario());

        assertThrows(IllegalStateException.class, () -> ventas.cancelar(venta, turno, cajero.usuario(),
                supervisor.usuario(), "Se cobró dos veces"));
        assertEquals(1, caja.resumen(turno).numeroVentas());
    }
}
