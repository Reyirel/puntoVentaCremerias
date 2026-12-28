// =====================================================================
// Conecta una caja de escritorio nueva con la nube
//
// La caja manda el usuario y la contraseña de quien entra por primera vez
// (los mismos con los que entra en cualquier caja) y su id local. Si son correctos se
// crea la cuenta de Supabase Auth de esa caja, se registra la caja y se le
// devuelven su correo y contraseña para que se sincronice sola. Así nadie
// tiene que crear cuentas ni copiar supabase.properties a mano.
//
//   * Solo un administrador conecta una computadora, sea nueva o ya
//     registrada: la cuenta de una caja puede ver y cambiar todo en la nube.
//     Una caja nueva queda en la primera tienda; una ya registrada conserva
//     su sucursal. Después de conectada, cada quien entra normal.
//   * La contraseña se revisa contra el mismo hash BCrypt con el que entran
//     las cajas (usuarios_credenciales).
//   * Cada intento queda en bitacora_accesos. Tras 5 contraseñas incorrectas
//     de un usuario en 15 minutos se rechaza hasta que pase ese tiempo.
//   * Si la caja ya estaba registrada (por ejemplo, se perdió su
//     supabase.properties), su misma cuenta recibe una contraseña nueva.
//
// La caja todavía no tiene sesión, así que se despliega sin verificar JWT:
//   supabase functions deploy vincular-caja --use-api --no-verify-jwt
// =====================================================================

import { createClient } from 'npm:@supabase/supabase-js@2';
import bcrypt from 'npm:bcryptjs@2.4.3';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const MAX_FALLAS = 5;
const MINUTOS = 15;
const FALLA = 'Conectar caja: contraseña incorrecta';
// Las dos funciones revisan la misma contraseña: los intentos fallidos cuentan juntos.
const FALLAS = ['Conectar caja: contraseña incorrecta', 'Cuentas de la app: contraseña incorrecta'];
// Se compara aunque el usuario no exista, para que la respuesta no delate cuáles existen.
const HASH_RELLENO = bcrypt.hashSync('relleno', 10);

const db = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!, {
    auth: { persistSession: false, autoRefreshToken: false },
});

Deno.serve(async (peticion) => {
    if (peticion.method !== 'POST') {
        return responder(405, { message: 'Usa POST.' });
    }
    let datos: Record<string, unknown>;
    try {
        datos = await peticion.json();
    } catch {
        return responder(400, { message: 'La petición no es JSON.' });
    }
    const usuario = texto(datos.usuario).toLowerCase();
    const contrasena = typeof datos.contrasena === 'string' ? datos.contrasena : '';
    const cajaId = texto(datos.caja_id).toLowerCase();
    const nombre = texto(datos.nombre) || 'Caja';
    if (!usuario || !contrasena || !UUID.test(cajaId)) {
        return responder(400, { message: 'Faltan el usuario, la contraseña o el id de la caja.' });
    }
    try {
        return await conectar(usuario, contrasena, cajaId, nombre);
    } catch (e) {
        console.error('vincular-caja', e);
        return responder(500, { message: 'No se pudo conectar la caja: ' + (e instanceof Error ? e.message : String(e)) });
    }
});

async function conectar(usuario: string, contrasena: string, cajaId: string, nombre: string): Promise<Response> {
    const intento = await apuntarIntento(usuario);
    if (!intento) {
        return responder(429, { message: 'Demasiados intentos con este usuario. Espera 15 minutos y vuelve a intentar.' });
    }

    // El usuario no distingue mayúsculas (como en la caja); ilike con los comodines escapados.
    const { data: candidatos, error: errorUsuario } = await db.from('usuarios')
        .select('id, usuario, rol, activo, eliminado_en, sucursal_id, usuarios_credenciales(password_hash)')
        .ilike('usuario', usuario.replace(/[\\%_]/g, (c) => '\\' + c));
    if (errorUsuario) throw new Error(errorUsuario.message);
    const persona = (candidatos ?? []).find((u) => u.usuario.toLowerCase() === usuario && u.activo && !u.eliminado_en);
    const credencial = Array.isArray(persona?.usuarios_credenciales)
        ? persona.usuarios_credenciales[0]
        : persona?.usuarios_credenciales;
    const hash: string | undefined = credencial?.password_hash;
    const coincide = bcrypt.compareSync(contrasena, hash ?? HASH_RELLENO) && hash !== undefined;
    if (!persona || !coincide) {
        return responder(401, { message: 'Usuario o contraseña incorrectos.' });
    }
    await olvidarIntento(intento);
    // La cuenta de una caja ve y cambia todo: si la pudiera pedir cualquiera, con la contraseña
    // de un cajero se llegaría a la nómina y a las contraseñas de los administradores.
    if (persona.rol !== 'ADMINISTRADOR') {
        await registrarAcceso(usuario, persona.id, null, false, 'Conectar caja: no es administrador');
        return responder(403, { message: 'Para conectar esta computadora a la nube tiene que entrar un administrador '
            + 'la primera vez. Después ya puede entrar cada quien con su usuario.' });
    }

    const { data: caja, error: errorCaja } = await db.from('dispositivo')
        .select('id, sucursal_id, auth_user_id').eq('id', cajaId).maybeSingle();
    if (errorCaja) throw new Error(errorCaja.message);

    let sucursalId: string | null = caja?.sucursal_id ?? null;
    if (!sucursalId) {
        // Como en la caja: la primera sucursal que no es el almacén; si no hay, el almacén.
        // Las rutas no llevan cajas de escritorio (la base lo impide).
        const { data: sucursales, error } = await db.from('sucursales').select('id')
            .eq('activo', true).is('eliminado_en', null).neq('tipo', 'RUTA')
            .order('es_almacen').order('creado_en').limit(1);
        if (error) throw new Error(error.message);
        sucursalId = sucursales?.[0]?.id ?? null;
    }

    const contrasenaCaja = contrasenaAleatoria();
    let cuentaId: string | null = caja?.auth_user_id ?? null;
    let correo = '';
    if (cuentaId) {
        const { data, error } = await db.auth.admin.updateUserById(cuentaId, { password: contrasenaCaja });
        if (data?.user?.email) {
            correo = data.user.email;
        } else {
            // La cuenta de la caja se borró en Auth: se crea otra abajo.
            console.warn('vincular-caja: la cuenta registrada de la caja ya no existe', error?.message);
            cuentaId = null;
        }
    }
    if (!cuentaId) {
        correo = `caja-${cajaId}@cremerias.local`;
        const { data, error } = await db.auth.admin.createUser({
            email: correo, password: contrasenaCaja, email_confirm: true,
        });
        cuentaId = data?.user?.id ?? null;
        if (!cuentaId) {
            // Quedó creada en un intento anterior que no terminó.
            cuentaId = await buscarCuenta(correo);
            if (!cuentaId) throw new Error(error?.message ?? 'No se pudo crear la cuenta de la caja');
            const { error: errorClave } = await db.auth.admin.updateUserById(cuentaId, { password: contrasenaCaja });
            if (errorClave) throw new Error(errorClave.message);
        }
    }

    const { error: errorRegistro } = await db.from('dispositivo').upsert(
        { id: cajaId, nombre, sucursal_id: sucursalId, auth_user_id: cuentaId, activo: true },
        { onConflict: 'id' },
    );
    if (errorRegistro) throw new Error(errorRegistro.message);

    await registrarAcceso(usuario, persona.id, cajaId, true, 'Conectar caja: caja conectada a la nube');
    // ya_registrada: la nube ya conocía esta caja (solo se perdió su cuenta): conserva sus datos.
    return responder(200, { correo, contrasena: contrasenaCaja, caja_id: cajaId, sucursal_id: sucursalId, ya_registrada: !!caja });
}

/** Apunta el intento antes de revisar la contraseña; nulo si ya fueron demasiados. */
async function apuntarIntento(usuario: string): Promise<string | null> {
    const { data, error } = await db.rpc('apuntar_intento', {
        p_usuario: usuario, p_motivo: FALLA, p_motivos: FALLAS, p_max: MAX_FALLAS, p_minutos: MINUTOS,
    });
    if (error) throw new Error(error.message);
    return data as string | null;
}

/** La contraseña era buena: ese intento no cuenta como falla. */
async function olvidarIntento(id: string): Promise<void> {
    const { error } = await db.from('bitacora_accesos').delete().eq('id', id);
    if (error) console.error('bitacora_accesos', error.message);
}

async function buscarCuenta(correo: string): Promise<string | null> {
    for (let pagina = 1; ; pagina++) {
        const { data, error } = await db.auth.admin.listUsers({ page: pagina, perPage: 1000 });
        if (error) throw new Error(error.message);
        const cuenta = data.users.find((u) => u.email?.toLowerCase() === correo);
        if (cuenta) return cuenta.id;
        if (data.users.length < 1000) return null;
    }
}

async function registrarAcceso(usuarioTexto: string, usuarioId: string | null, dispositivoId: string | null,
                               exitoso: boolean, motivo: string): Promise<void> {
    const { error } = await db.from('bitacora_accesos').insert({
        usuario_texto: usuarioTexto, usuario_id: usuarioId, dispositivo_id: dispositivoId,
        exitoso, motivo, fecha: new Date().toISOString(),
    });
    if (error) console.error('bitacora_accesos', error.message);
}

function contrasenaAleatoria(): string {
    const bytes = crypto.getRandomValues(new Uint8Array(32));
    return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function texto(valor: unknown): string {
    return typeof valor === 'string' ? valor.trim() : '';
}

function responder(estado: number, cuerpo: unknown): Response {
    return new Response(JSON.stringify(cuerpo), { status: estado, headers: { 'Content-Type': 'application/json' } });
}
