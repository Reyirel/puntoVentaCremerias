package com.cremerias.puntoventa.security;

import at.favre.lib.crypto.bcrypt.BCrypt;

import java.nio.charset.StandardCharsets;

/**
 * Hash de contraseñas con BCrypt (formato $2a$, compatible con Supabase/pgcrypto),
 * de modo que el inicio de sesión funciona sin internet con las credenciales guardadas.
 */
public class PasswordHasher {

    public static final int COSTO_POR_DEFECTO = 12;

    /** Lo más que se puede cifrar; las letras con acento y la ñ ocupan dos. */
    private static final int BYTES_MAXIMOS = 72;

    private final int costo;

    public PasswordHasher() {
        this(COSTO_POR_DEFECTO);
    }

    public PasswordHasher(int costo) {
        this.costo = costo;
    }

    /** Si es demasiado larga no se puede cifrar. */
    public static boolean cabe(char[] password) {
        java.nio.ByteBuffer bytes = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(password));
        int largo = bytes.remaining();
        java.util.Arrays.fill(bytes.array(), (byte) 0);
        return largo <= BYTES_MAXIMOS;
    }

    public String hash(char[] password) {
        return BCrypt.withDefaults().hashToString(costo, password);
    }

    public boolean verificar(char[] password, String hash) {
        if (hash == null || !cabe(password)) {
            return false;
        }
        return BCrypt.verifyer().verify(password, hash.getBytes(StandardCharsets.UTF_8)).verified;
    }
}
