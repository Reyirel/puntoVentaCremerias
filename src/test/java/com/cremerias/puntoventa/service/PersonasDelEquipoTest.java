package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.ConfigLocalRepository;
import com.cremerias.puntoventa.repository.UsuarioRepository;
import com.cremerias.puntoventa.security.PasswordHasher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** «¿Quién eres?»: quién sale en la lista del inicio de sesión. */
class PersonasDelEquipoTest {

    @TempDir
    Path carpeta;
    private Database db;
    private PreferenciasService preferencias;

    @BeforeEach
    void preparar() {
        db = new Database(carpeta.resolve("caja.db"));
        new Migraciones(db).aplicar();
        new DatosIniciales(db, new PasswordHasher(4)).sembrarSiVacia();
        preferencias = new PreferenciasService(db);
    }

    @Test
    void laPrimeraVezNoHayNadie() {
        assertEquals(List.of(), lista());
    }

    @Test
    void laUltimaQueEntroSaleArribaYNoSeRepite() {
        preferencias.recordarPersona(id("cajero"), true);
        preferencias.recordarPersona(id("supervisor"), true);
        preferencias.recordarPersona(id("cajero"), true);
        assertEquals(List.of("cajero", "supervisor"), lista());
    }

    @Test
    void quienNoQuiereSerRecordadoSaleDeLaLista() {
        preferencias.recordarPersona(id("cajero"), true);
        preferencias.recordarPersona(id("supervisor"), true);
        preferencias.recordarPersona(id("cajero"), false);
        assertEquals(List.of("supervisor"), lista());
    }

    @Test
    void quienSeDioDeBajaYaNoSale() {
        preferencias.recordarPersona(id("cajero"), true);
        db.con(c -> {
            try (var st = c.createStatement()) {
                st.execute("UPDATE usuarios SET activo = 0 WHERE usuario = 'cajero'");
            }
            return null;
        });
        assertEquals(List.of(), lista());
    }

    @Test
    void elUsuarioQueYaSeRecordabaAntesNoSePierde() {
        db.con(c -> {
            new ConfigLocalRepository().guardar(c, ConfigLocalRepository.ULTIMO_USUARIO, "supervisor");
            return null;
        });
        assertEquals(List.of("supervisor"), lista());
    }

    private List<String> lista() {
        return preferencias.personasDelEquipo().stream().map(Usuario::usuario).toList();
    }

    private String id(String usuario) {
        return db.con(c -> new UsuarioRepository().buscarPorUsuario(c, usuario)).orElseThrow().id();
    }
}
