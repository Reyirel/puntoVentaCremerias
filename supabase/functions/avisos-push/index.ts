// =====================================================================
// Manda los avisos urgentes como notificación push a los equipos de los
// administradores, aunque tengan el panel cerrado.
//
// Dos formas de llamarla:
//   * La base (pg_cron → privado.push_disparar, cada 5 minutos, solo si hay
//     algo nuevo): header x-avisos-secreto y {"avisos": [{tag, titulo,
//     texto, path}, …]}. Se manda a cada equipo suscrito de un
//     administrador activo.
//   * El panel, al activar los avisos: con la sesión del administrador y
//     {"prueba": true}. Manda un aviso de prueba solo a sus equipos.
//
//   * Solo manda a los servicios push de los navegadores (Google, Mozilla,
//     Apple, Microsoft).
//   * Un equipo que canceló su suscripción (404/410) queda inactivo.
//
// Secretos: VAPID_PUBLIC_KEY, VAPID_PRIVATE_KEY, VAPID_SUBJECT y
// AVISOS_PUSH_SECRETO (el mismo que avisos_push_secreto en Vault).
// Revisa ella misma quién llama, así que se despliega sin verificar JWT:
//   supabase functions deploy avisos-push --use-api --no-verify-jwt
// =====================================================================

import { createClient } from 'npm:@supabase/supabase-js@2';
import webpush from 'npm:web-push@3.6.7';

const SERVICIO_PUSH =
    /^https:\/\/([a-z0-9-]+\.)*(fcm\.googleapis\.com|push\.services\.mozilla\.com|notify\.windows\.com|push\.apple\.com)\//i;
const SECRETO = Deno.env.get('AVISOS_PUSH_SECRETO') ?? '';
const CORS = {
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
    'Access-Control-Allow-Methods': 'POST, OPTIONS',
};

webpush.setVapidDetails(
    Deno.env.get('VAPID_SUBJECT')!,
    Deno.env.get('VAPID_PUBLIC_KEY')!,
    Deno.env.get('VAPID_PRIVATE_KEY')!,
);

const db = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!, {
    auth: { persistSession: false, autoRefreshToken: false },
});

type Aviso = { tag: string; titulo: string; texto: string; path: string };
type Destino = { id: string; endpoint: string; p256dh: string; auth: string };

Deno.serve(async (peticion) => {
    if (peticion.method === 'OPTIONS') return new Response(null, { headers: CORS });
    if (peticion.method !== 'POST') return responder(405, { message: 'Usa POST.' });
    let datos: Record<string, unknown> = {};
    try {
        datos = await peticion.json();
    } catch { /* cuerpo vacío */ }

    try {
        const secreto = peticion.headers.get('x-avisos-secreto');
        if (secreto !== null) {
            if (!SECRETO || !iguales(secreto, SECRETO)) return responder(401, { message: 'No autorizado.' });
            const avisos = limpiar(datos.avisos);
            if (avisos.length === 0) return responder(200, { enviados: 0 });
            return responder(200, await enviar(await destinosDeAdministradores(), avisos));
        }

        if (datos.prueba === true) {
            const usuarioId = await administradorDeLaSesion(peticion);
            if (!usuarioId) return responder(403, { message: 'Solo un administrador puede probar los avisos.' });
            const destinos = await destinosDe(usuarioId);
            if (destinos.length === 0) return responder(404, { message: 'Este equipo no está suscrito.' });
            return responder(200, await enviar(destinos, [{
                tag: 'prueba',
                titulo: 'Avisos activados',
                texto: 'Listo: aquí te avisaremos de lo urgente aunque el panel esté cerrado.',
                path: '/dashboard',
            }]));
        }

        return responder(400, { message: 'Petición no reconocida.' });
    } catch (e) {
        console.error('avisos-push', e);
        return responder(500, { message: 'No se pudieron mandar los avisos.' });
    }
});

// Equipos activos de administradores activos.
async function destinosDeAdministradores(): Promise<Destino[]> {
    const { data, error } = await db
        .from('push_suscripciones')
        .select('id, endpoint, p256dh, auth, usuarios!inner(rol, activo, eliminado_en)')
        .eq('activo', true)
        .eq('usuarios.rol', 'ADMINISTRADOR')
        .eq('usuarios.activo', true)
        .is('usuarios.eliminado_en', null);
    if (error) throw error;
    return (data ?? []) as Destino[];
}

async function destinosDe(usuarioId: string): Promise<Destino[]> {
    const { data, error } = await db
        .from('push_suscripciones')
        .select('id, endpoint, p256dh, auth')
        .eq('activo', true)
        .eq('usuario_id', usuarioId);
    if (error) throw error;
    return data ?? [];
}

// Id del administrador activo dueño de la sesión, o null.
async function administradorDeLaSesion(peticion: Request): Promise<string | null> {
    const jwt = (peticion.headers.get('authorization') ?? '').replace(/^Bearer\s+/i, '');
    if (!jwt) return null;
    const { data: { user } } = await db.auth.getUser(jwt);
    if (!user) return null;
    const { data } = await db
        .from('usuarios')
        .select('id')
        .eq('auth_user_id', user.id)
        .eq('rol', 'ADMINISTRADOR')
        .eq('activo', true)
        .is('eliminado_en', null)
        .maybeSingle();
    return data?.id ?? null;
}

async function enviar(destinos: Destino[], avisos: Aviso[]) {
    const vencidas: string[] = [];
    const conError = new Map<string, string>();
    const entregadas: string[] = [];
    let enviados = 0;

    await Promise.all(destinos.map(async (d) => {
        if (!SERVICIO_PUSH.test(d.endpoint)) {
            vencidas.push(d.id);
            return;
        }
        for (const aviso of avisos) {
            try {
                await webpush.sendNotification(
                    { endpoint: d.endpoint, keys: { p256dh: d.p256dh, auth: d.auth } },
                    JSON.stringify(aviso),
                    // topic: si el equipo está apagado, solo le llega el último aviso de cada tipo
                    { TTL: 6 * 3600, urgency: 'high', topic: aviso.tag },
                );
                enviados++;
            } catch (e) {
                const codigo = (e as { statusCode?: number }).statusCode;
                if (codigo === 404 || codigo === 410) {
                    vencidas.push(d.id);
                    return;
                }
                const cuerpo = (e as { body?: string }).body;
                conError.set(d.id, `${codigo ?? ''} ${cuerpo || (e instanceof Error ? e.message : String(e))}`.trim().slice(0, 300));
            }
        }
        if (!conError.has(d.id)) entregadas.push(d.id);
    }));

    const ahora = new Date().toISOString();
    if (vencidas.length) {
        await db.from('push_suscripciones')
            .update({ activo: false, ultimo_error: 'El equipo canceló la suscripción', actualizado_en: ahora })
            .in('id', vencidas);
    }
    if (entregadas.length) {
        await db.from('push_suscripciones').update({ ultimo_envio_en: ahora, ultimo_error: null }).in('id', entregadas);
    }
    for (const [id, mensaje] of conError) {
        await db.from('push_suscripciones').update({ ultimo_error: mensaje }).eq('id', id);
    }
    return { enviados, equipos: destinos.length, vencidas: vencidas.length, conError: conError.size };
}

// Solo lo esperado, con largos acotados (el aviso viaja cifrado y tiene límite de tamaño).
function limpiar(lista: unknown): Aviso[] {
    if (!Array.isArray(lista)) return [];
    const texto = (v: unknown, max: number) => (typeof v === 'string' ? v.slice(0, max) : '');
    return lista.slice(0, 10).map((a) => ({
        tag: texto(a?.tag, 32).replace(/[^A-Za-z0-9_-]/g, '') || 'aviso',
        titulo: texto(a?.titulo, 80) || 'Cremerías',
        texto: texto(a?.texto, 400),
        path: /^\/[A-Za-z0-9/_-]*$/.test(texto(a?.path, 100)) ? texto(a?.path, 100) : '/dashboard',
    })).filter((a) => a.texto);
}

// Comparación en tiempo constante.
function iguales(a: string, b: string): boolean {
    const x = new TextEncoder().encode(a);
    const y = new TextEncoder().encode(b);
    let dif = x.length ^ y.length;
    for (let i = 0; i < Math.max(x.length, y.length); i++) dif |= (x[i] ?? 0) ^ (y[i] ?? 0);
    return dif === 0;
}

function responder(estado: number, cuerpo: unknown): Response {
    return new Response(JSON.stringify(cuerpo), {
        status: estado,
        headers: { ...CORS, 'Content-Type': 'application/json' },
    });
}
