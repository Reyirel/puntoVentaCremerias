// =====================================================================
// Cuentas para la app del camión y el panel web, desde la caja de escritorio
//
// La caja de escritorio entra a la nube con la cuenta de la caja, que no puede
// crear cuentas de Supabase Auth (eso exige la llave secreta, que nunca va en
// la app). Esta función lo hace por ella, pero solo si quien lo pide es un
// administrador: la caja manda el usuario y la contraseña del administrador
// (los mismos de la caja) y se revisan contra usuarios_credenciales.
//
// Desde el panel web no se manda la contraseña: basta la sesión del administrador
// (Authorization: Bearer <token de su sesión>).
//
// Acciones (campo "accion"):
//   * crear_persona { nombre, usuario_nuevo, contrasena_caja, rol, sucursal_id }
//       Alta de una persona en usuarios con su contraseña de la caja (como en la caja de
//       escritorio). Con una ruta como sucursal es la cuenta del teléfono de ese camión.
//   * estado    { usuario_id }                      → correo ligado y personal de ruta
//   * cuenta    { usuario_id, correo, contrasena_nueva }
//       Crea (o cambia la contraseña de) la cuenta con la que esa persona entra:
//       si su sucursal es una ruta, es la cuenta del teléfono del camión; si no,
//       la del panel web. Queda ligada a usuarios.auth_user_id.
//   * personal  { usuario_id, rol, sucursal_id|null, pin|null }
//       Alta o cambio en el personal de ruta (chofer, encargado, almacén) con su
//       PIN de 4 números. Sin pin conserva el que tenía. Los PIN se pueden repetir.
//   * quitar_personal { usuario_id }               → ya no entra al teléfono
//   * sesion    {}  (solo con usuario y contraseña de la caja)
//       Entrega una sesión de Supabase Auth del propio administrador, para que la caja
//       de escritorio use las mismas pantallas y funciones que el panel web (rutas,
//       vehículos, chequeo, personal de ruta, publicar la app de los choferes). Si el
//       administrador aún no tiene cuenta web, se le crea una interna ligada a él (su
//       contraseña es aleatoria: él entra con la de la caja; la web la pone con «Cuenta web»).
//
// Cada intento del administrador queda en bitacora_accesos; tras 5 contraseñas
// incorrectas en 15 minutos se rechaza hasta que pase ese tiempo.
//
//   supabase functions deploy cuentas-app --use-api --no-verify-jwt
// =====================================================================

import { createClient } from 'npm:@supabase/supabase-js@2';
import bcrypt from 'npm:bcryptjs@2.4.3';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const CORREO = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const MAX_FALLAS = 5;
const MINUTOS = 15;
const FALLA = 'Cuentas de la app: contraseña incorrecta';
// Las dos funciones revisan la misma contraseña: los intentos fallidos cuentan juntos.
const FALLAS = ['Conectar caja: contraseña incorrecta', 'Cuentas de la app: contraseña incorrecta'];
const HASH_RELLENO = bcrypt.hashSync('relleno', 10);
const ROLES = ['CHOFER', 'ENCARGADO', 'ALMACEN'];

const db = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!, {
    auth: { persistSession: false, autoRefreshToken: false },
});

// El panel web la llama desde el navegador, que primero pregunta (OPTIONS) si se le permite.
const CORS = {
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
    'Access-Control-Allow-Methods': 'POST, OPTIONS',
};

class Rechazo extends Error {
    constructor(public estado: number, mensaje: string) {
        super(mensaje);
    }
}

Deno.serve(async (peticion) => {
    if (peticion.method === 'OPTIONS') return new Response(null, { headers: CORS });
    if (peticion.method !== 'POST') return responder(405, { message: 'Usa POST.' });
    let datos: Record<string, unknown>;
    try {
        datos = await peticion.json();
    } catch {
        return responder(400, { message: 'La petición no es JSON.' });
    }
    try {
        const admin = texto(datos.usuario)
            ? await exigirAdministrador(texto(datos.usuario).toLowerCase(),
                typeof datos.contrasena === 'string' ? datos.contrasena : '')
            : await administradorDeLaSesion(peticion.headers.get('Authorization'));
        if (texto(datos.accion) === 'sesion') {
            if (!texto(datos.usuario)) throw new Rechazo(400, 'La sesión se pide con tu usuario y contraseña de la caja.');
            return responder(200, await sesionDe(admin));
        }
        if (texto(datos.accion) === 'crear_persona') {
            return responder(200, await crearPersona(admin, datos));
        }
        const usuarioId = texto(datos.usuario_id).toLowerCase();
        if (!UUID.test(usuarioId)) throw new Rechazo(400, 'Falta la persona.');
        const persona = await buscarPersona(usuarioId);
        switch (texto(datos.accion)) {
            case 'estado':
                return responder(200, await estado(persona));
            case 'cuenta':
                return responder(200, await guardarCuenta(admin, persona, texto(datos.correo).toLowerCase(),
                    typeof datos.contrasena_nueva === 'string' ? datos.contrasena_nueva : ''));
            case 'personal':
                return responder(200, await guardarPersonal(admin, persona, texto(datos.rol).toUpperCase(),
                    texto(datos.sucursal_id).toLowerCase() || null, texto(datos.pin) || null));
            case 'quitar_personal': {
                const { error } = await db.from('ruta_personal').update({ activo: false }).eq('usuario_id', persona.id);
                if (error) throw new Error(error.message);
                await registrarAcceso(admin.usuario, admin.id, true, 'Cuentas de la app: quitó del personal de ruta a ' + persona.usuario);
                return responder(200, await estado(persona));
            }
            default:
                throw new Rechazo(400, 'Acción desconocida.');
        }
    } catch (e) {
        if (e instanceof Rechazo) return responder(e.estado, { message: e.message });
        console.error('cuentas-app', e);
        return responder(500, { message: 'No se pudo completar: ' + (e instanceof Error ? e.message : String(e)) });
    }
});

type Persona = { id: string; usuario: string; nombre_completo: string; auth_user_id: string | null; sucursal_id: string | null };

async function exigirAdministrador(usuario: string, contrasena: string) {
    if (!usuario || !contrasena) throw new Rechazo(400, 'Falta tu usuario o tu contraseña.');
    const intento = await apuntarIntento(usuario);
    if (!intento) throw new Rechazo(429, 'Demasiados intentos. Espera 15 minutos y vuelve a intentar.');

    const { data: candidatos, error } = await db.from('usuarios')
        .select('id, usuario, rol, activo, eliminado_en, usuarios_credenciales(password_hash)')
        .ilike('usuario', usuario.replace(/[\\%_]/g, (c) => '\\' + c));
    if (error) throw new Error(error.message);
    const admin = (candidatos ?? []).find((u) => u.usuario.toLowerCase() === usuario && u.activo && !u.eliminado_en);
    const credencial = Array.isArray(admin?.usuarios_credenciales) ? admin.usuarios_credenciales[0] : admin?.usuarios_credenciales;
    const hash: string | undefined = credencial?.password_hash;
    const coincide = bcrypt.compareSync(contrasena, hash ?? HASH_RELLENO) && hash !== undefined;
    if (!admin || !coincide) {
        throw new Rechazo(401, 'Tu contraseña no coincide con la de la nube.');
    }
    await olvidarIntento(intento);
    if (admin.rol !== 'ADMINISTRADOR') {
        await registrarAcceso(usuario, admin.id, false, 'Cuentas de la app: no es administrador');
        throw new Rechazo(403, 'Solo un administrador puede crear cuentas de la app.');
    }
    return { id: admin.id as string, usuario: admin.usuario as string };
}

/** El administrador que inició sesión en el panel web (su token de Supabase Auth). */
async function administradorDeLaSesion(cabecera: string | null) {
    const token = cabecera?.startsWith('Bearer ') ? cabecera.slice(7).trim() : '';
    const { data, error } = token ? await db.auth.getUser(token) : { data: null, error: null };
    if (!token || error || !data?.user) throw new Rechazo(401, 'Inicia sesión como administrador.');
    const { data: admin, error: errorAdmin } = await db.from('usuarios')
        .select('id, usuario, rol, activo, eliminado_en').eq('auth_user_id', data.user.id).maybeSingle();
    if (errorAdmin) throw new Error(errorAdmin.message);
    if (!admin || !admin.activo || admin.eliminado_en || admin.rol !== 'ADMINISTRADOR') {
        throw new Rechazo(403, 'Solo un administrador puede crear cuentas de la app.');
    }
    return { id: admin.id as string, usuario: admin.usuario as string };
}

/** Alta de una persona con las mismas reglas que la caja de escritorio. */
async function crearPersona(admin: { id: string; usuario: string }, datos: Record<string, unknown>) {
    const nombre = texto(datos.nombre);
    const usuario = texto(datos.usuario_nuevo);
    // El teclado del teléfono agrega un espacio al final: guardado así, la persona ya no entraba.
    const contrasena = texto(datos.contrasena_caja);
    const rol = texto(datos.rol).toUpperCase();
    let sucursalId = texto(datos.sucursal_id).toLowerCase() || null;
    if (!nombre) throw new Rechazo(400, 'Escribe el nombre completo.');
    if (!/^[A-Za-z0-9._-]{3,30}$/.test(usuario)) {
        throw new Rechazo(400, 'El usuario debe tener de 3 a 30 letras o números, sin espacios.');
    }
    revisarContrasena(contrasena, usuario);
    if (!['ADMINISTRADOR', 'SUPERVISOR', 'CAJERO'].includes(rol)) throw new Rechazo(400, 'Elige el rol.');
    if (rol === 'ADMINISTRADOR') {
        // Como en la caja: el administrador trabaja en el almacén central.
        const { data: almacen, error } = await db.from('sucursales').select('id').eq('es_almacen', true).limit(1).maybeSingle();
        if (error) throw new Error(error.message);
        sucursalId = almacen?.id ?? null;
    } else {
        if (!sucursalId || !UUID.test(sucursalId)) throw new Rechazo(400, 'Elige la sucursal o la ruta.');
        const { data: suc, error } = await db.from('sucursales')
            .select('id, activo, eliminado_en, es_almacen').eq('id', sucursalId).maybeSingle();
        if (error) throw new Error(error.message);
        if (!suc || !suc.activo || suc.eliminado_en) throw new Rechazo(400, 'Esa sucursal no existe o está desactivada.');
    }
    const { data: repetido, error: errorRepetido } = await db.from('usuarios').select('nombre_completo')
        .ilike('usuario', usuario.replace(/[\\%_]/g, (c) => '\\' + c)).limit(1).maybeSingle();
    if (errorRepetido) throw new Error(errorRepetido.message);
    if (repetido) throw new Rechazo(409, `El usuario "${usuario}" ya existe (${repetido.nombre_completo}).`);

    const { data: nuevo, error } = await db.from('usuarios')
        .insert({ nombre_completo: nombre, usuario, rol, sucursal_id: sucursalId, activo: true })
        .select('id, usuario, nombre_completo, auth_user_id, sucursal_id').single();
    if (error) throw new Error(error.message);
    // Mismo hash que la caja (BCrypt $2a$, costo 12): así también entra a las cajas.
    const { error: errorClave } = await db.from('usuarios_credenciales')
        .insert({ usuario_id: nuevo.id, password_hash: bcrypt.hashSync(contrasena, 12) });
    if (errorClave) {
        await db.from('usuarios').delete().eq('id', nuevo.id);
        throw new Error(errorClave.message);
    }
    await registrarAcceso(admin.usuario, admin.id, true, `Cuentas de la app: alta de ${usuario} desde el panel web`);
    return { id: nuevo.id, ...(await estado(nuevo as Persona)) };
}

// Las que cualquiera prueba primero (las mismas que rechaza la caja).
const CONOCIDAS = new Set(['admin123', 'administrador', 'password', 'password1', 'contraseña', 'contrasena', '1234567890',
    '123123123', '12121212', '11223344', '12344321', 'qwerty123', 'qwertyuiop', 'asdfghjkl', 'cremeria', 'cremeria1',
    'cremeria123', 'abcd1234', '1q2w3e4r']);

/** Una contraseña nueva: 8 letras o números, que quepa y que no sea fácil de adivinar. Las de antes siguen sirviendo. */
function revisarContrasena(clave: string, usuario: string) {
    if (clave.length < 8) throw new Rechazo(400, 'La contraseña debe tener al menos 8 letras o números.');
    if (new TextEncoder().encode(clave).length > 72) throw new Rechazo(400, 'La contraseña es demasiado larga. Usa una más corta.');
    const paso = clave.charCodeAt(1) - clave.charCodeAt(0);
    const seguida = Math.abs(paso) <= 1 && [...clave.slice(1)].every((_, i) => clave.charCodeAt(i + 1) - clave.charCodeAt(i) === paso);
    if (seguida || CONOCIDAS.has(clave.toLowerCase()) || clave.toLowerCase() === usuario.toLowerCase()) {
        throw new Rechazo(400, 'Esa contraseña es muy fácil de adivinar. Usa otra que no sea su usuario, ni letras repetidas, ni números seguidos.');
    }
}

async function buscarPersona(usuarioId: string): Promise<Persona> {
    const { data, error } = await db.from('usuarios')
        .select('id, usuario, nombre_completo, auth_user_id, sucursal_id, activo, eliminado_en')
        .eq('id', usuarioId).maybeSingle();
    if (error) throw new Error(error.message);
    if (!data) {
        throw new Rechazo(404, 'Esa persona todavía no está en la nube. Espera a que la caja diga «Al día» y vuelve a intentar.');
    }
    if (!data.activo || data.eliminado_en) throw new Rechazo(409, 'Esa persona está desactivada.');
    return data as Persona;
}

async function esRuta(sucursalId: string | null): Promise<boolean> {
    if (!sucursalId) return false;
    const { data, error } = await db.from('sucursales').select('tipo').eq('id', sucursalId).maybeSingle();
    if (error) throw new Error(error.message);
    return data?.tipo === 'RUTA';
}

async function estado(persona: Persona) {
    let correo: string | null = null;
    if (persona.auth_user_id) {
        const { data } = await db.auth.admin.getUserById(persona.auth_user_id);
        correo = data?.user?.email ?? null;
    }
    const { data: personal, error } = await db.from('ruta_personal')
        .select('rol_ruta, sucursal_id, activo').eq('usuario_id', persona.id).maybeSingle();
    if (error) throw new Error(error.message);
    return {
        correo,
        es_ruta: await esRuta(persona.sucursal_id),
        personal: personal ? { rol: personal.rol_ruta, sucursal_id: personal.sucursal_id, activo: personal.activo } : null,
    };
}

async function guardarCuenta(admin: { id: string; usuario: string }, persona: Persona, correo: string, contrasena: string) {
    if (!CORREO.test(correo)) throw new Rechazo(400, 'Escribe un correo válido.');
    revisarContrasena(contrasena, correo.split('@')[0]);

    let cuentaId = await buscarCuenta(correo);
    if (cuentaId) {
        const [{ data: caja }, { data: otro }] = await Promise.all([
            db.from('dispositivo').select('id').eq('auth_user_id', cuentaId).maybeSingle(),
            db.from('usuarios').select('usuario').eq('auth_user_id', cuentaId).neq('id', persona.id).maybeSingle(),
        ]);
        if (caja) throw new Rechazo(409, 'Ese correo ya es la cuenta de una caja. Usa otro.');
        if (otro) throw new Rechazo(409, 'Ese correo ya es la cuenta de «' + otro.usuario + '». Usa otro.');
        const { error } = await db.auth.admin.updateUserById(cuentaId, {
            password: contrasena, email_confirm: true, ban_duration: 'none',
        });
        if (error) throw new Error(error.message);
    } else {
        const { data, error } = await db.auth.admin.createUser({ email: correo, password: contrasena, email_confirm: true });
        if (error) throw new Error(error.message);
        cuentaId = data.user.id;
    }
    // Si tenía otra cuenta ligada, se reemplaza (la anterior deja de entrar como esta persona). Se liga
    // con vincular_usuario (security definer): los disparadores de usuarios viven en el esquema privado.
    const { error: errorLiga } = await db.rpc('vincular_usuario', { p_usuario_id: persona.id, p_correo: correo });
    if (errorLiga) throw new Error(errorLiga.message);
    // La cuenta anterior ya no es de nadie: se bloquea para que su contraseña no siga sirviendo.
    if (persona.auth_user_id && persona.auth_user_id !== cuentaId) {
        const { error } = await db.auth.admin.updateUserById(persona.auth_user_id, {
            password: crypto.randomUUID() + crypto.randomUUID(), ban_duration: '876000h',
        });
        if (error) console.error('cuentas-app: no se pudo bloquear la cuenta anterior', error.message);
    }
    const ruta = await esRuta(persona.sucursal_id);
    await registrarAcceso(admin.usuario, admin.id, true,
        `Cuentas de la app: cuenta ${ruta ? 'del teléfono' : 'web'} de ${persona.usuario} (${correo})`);
    return { ...(await estado(persona)), correo };
}

async function guardarPersonal(admin: { id: string; usuario: string }, persona: Persona, rol: string,
                               sucursalId: string | null, pin: string | null) {
    if (!ROLES.includes(rol)) throw new Rechazo(400, 'El rol de ruta es chofer, encargado o almacén.');
    if (sucursalId && (!UUID.test(sucursalId) || !(await esRuta(sucursalId)))) {
        throw new Rechazo(400, 'Esa sucursal no es una ruta.');
    }
    if (pin !== null && !/^[0-9]{4}$/.test(pin)) throw new Rechazo(400, 'El PIN son 4 números.');
    const { data: actual, error } = await db.from('ruta_personal')
        .select('pin_hash, activo').eq('usuario_id', persona.id).maybeSingle();
    if (error) throw new Error(error.message);
    if (pin === null && (!actual || !actual.activo)) {
        throw new Rechazo(400, 'Asigna un PIN de 4 números (es obligatorio al dar o devolver el acceso).');
    }
    // Mismo formato que espera el teléfono: bcrypt $2a$10$.
    const pinHash = pin !== null ? bcrypt.hashSync(pin, 10) : actual!.pin_hash;
    const { error: errorGuardar } = await db.from('ruta_personal').upsert(
        { usuario_id: persona.id, rol_ruta: rol, sucursal_id: sucursalId, pin_hash: pinHash, activo: true },
        { onConflict: 'usuario_id' },
    );
    if (errorGuardar) throw new Error(errorGuardar.message);
    await registrarAcceso(admin.usuario, admin.id, true,
        `Cuentas de la app: ${persona.usuario} en el personal de ruta (${rol.toLowerCase()})`);
    return await estado(persona);
}

/** Sesión de Auth del administrador (enlace mágico generado y canjeado aquí: no se manda ningún correo). */
async function sesionDe(admin: { id: string; usuario: string }) {
    const { data: fila, error } = await db.from('usuarios').select('auth_user_id').eq('id', admin.id).single();
    if (error) throw new Error(error.message);
    let correo: string | null = null;
    if (fila.auth_user_id) {
        const { data } = await db.auth.admin.getUserById(fila.auth_user_id);
        correo = data?.user?.email ?? null;
    }
    if (!correo) {
        const base = admin.usuario.toLowerCase().replace(/[^a-z0-9._-]/g, '') || 'admin';
        correo = `${base}.caja@cremerias.local`;
        let cuentaId = await buscarCuenta(correo);
        if (!cuentaId) {
            const aleatoria = crypto.randomUUID() + crypto.randomUUID();
            const { data, error: errorCrear } = await db.auth.admin.createUser({ email: correo, password: aleatoria, email_confirm: true });
            if (errorCrear) throw new Error(errorCrear.message);
            cuentaId = data.user.id;
        }
        const { error: errorLiga } = await db.rpc('vincular_usuario', { p_usuario_id: admin.id, p_correo: correo });
        if (errorLiga) throw new Error(errorLiga.message);
    }
    const { data: enlace, error: errorEnlace } = await db.auth.admin.generateLink({ type: 'magiclink', email: correo });
    if (errorEnlace) throw new Error(errorEnlace.message);
    const publica = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_ANON_KEY')!, {
        auth: { persistSession: false, autoRefreshToken: false },
    });
    const { data: canje, error: errorCanje } = await publica.auth.verifyOtp({
        type: 'magiclink', token_hash: enlace.properties.hashed_token,
    });
    if (errorCanje || !canje.session) throw new Error(errorCanje?.message ?? 'No se pudo abrir la sesión.');
    await registrarAcceso(admin.usuario, admin.id, true, 'Cuentas de la app: sesión de administrador desde la caja');
    return {
        access_token: canje.session.access_token,
        refresh_token: canje.session.refresh_token,
        expires_in: canje.session.expires_in,
    };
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

async function registrarAcceso(usuarioTexto: string, usuarioId: string | null, exitoso: boolean, motivo: string) {
    const { error } = await db.from('bitacora_accesos').insert({
        usuario_texto: usuarioTexto, usuario_id: usuarioId, dispositivo_id: null,
        exitoso, motivo, fecha: new Date().toISOString(),
    });
    if (error) console.error('bitacora_accesos', error.message);
}

function texto(valor: unknown): string {
    return typeof valor === 'string' ? valor.trim() : '';
}

function responder(estado: number, cuerpo: unknown): Response {
    return new Response(JSON.stringify(cuerpo), { status: estado, headers: { ...CORS, 'Content-Type': 'application/json' } });
}
