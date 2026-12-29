# Supabase — base en la nube del punto de venta

Base **provisional para pruebas** del sistema en línea (web, móvil y la sincronización de las cajas de escritorio).

| | |
|---|---|
| Proyecto | `puntoVentaCremerias` (ref `lradrurqdllgbvhsgfbb`), región us-east-1, Micro |
| URL de la API | `https://lradrurqdllgbvhsgfbb.supabase.co` |
| Panel | https://supabase.com/dashboard/project/lradrurqdllgbvhsgfbb |
| Contraseña de Postgres | En el Llavero de macOS: «Supabase puntoVentaCremerias (BD)» |

## Claves

- **Publishable key** (antes *anon key*): la que usan web, móvil y cajas. Se obtiene en el panel → *Project Settings → API Keys*. Por sí sola no da acceso a nada: todo depende de la sesión del usuario y del RLS.
- **Secret key / service_role**: se salta toda la seguridad. **Nunca** va dentro de una app (web, móvil ni la caja); solo en servidores propios o Edge Functions.

## Cómo está organizado

Las migraciones están en [`migrations/`](migrations/) y se aplican en orden:

| Migración | Qué hace |
|---|---|
| `…050000_configuracion_base` | Tablas nuevas sin exposición automática, RLS automático, esquema `privado`, triggers de fechas |
| `…050100_tablas` | Las 30 tablas del punto de venta |
| `…050200_seguridad` | Permisos por tabla y políticas RLS |
| `…050300_vistas_y_funciones` | Vistas de existencias y crédito, funciones `mi_perfil`, `registrar_caja`, `vincular_usuario`, Realtime |
| `…050400_indices_y_perfil` | Índices para consultas frecuentes |
| `…060000_sincronizacion_cajas` | Las cajas sincronizan todo; función `subir_cambios` |
| `…060100_bajar_cambios` | Función `bajar_cambios` (lo que cambió desde la última vez, por tabla) |
| `…20261223090000_venta_en_ruta` | Venta en ruta: tipo de sucursal (TIENDA/RUTA), vehículos, chequeo, jornadas, ventas de ruta y bandeja `ruta_envios`. Lo que manda la app del camión: [RUTA.md](RUTA.md) |
| `…20261226090000_cambiar_precio_en_tienda` | Deja cambiar el precio de lo que ya está en la tienda (`lote_precios.cambiado_en`); gana el cambio más nuevo. Va antes que la versión de la caja que lo use |
| `…20261226170000_comisiones_por_ganancia` | Tabla `comisiones_ganancia`: porcentaje de la ganancia, de todo o de una categoría. Solo agrega; las cajas funcionan antes y después de aplicarla |
| `…20261226190000_llegada_de_surtidos` | Tablas `surtido_encargados`, `sobrantes_surtido` y `fotos_surtido`, y la función `ver_fotos_surtido`. Solo agrega; las fotos suben, pero las cajas no las bajan: se piden al abrirlas |
| `…20261226210000_caducidad_sat_y_paquetes` | Tablas `caducidades_lote`, `claves_sat`, `componentes_paquete` y `paquetes_armados`. Solo agrega; las cajas funcionan antes y después de aplicarla |
| `…20261226230000_combustible_por_camion` | Tabla `cargas_combustible`: gasolina de cada camión. Solo agrega; las cajas funcionan antes y después de aplicarla |
| `…20261227120000_no_pisar_lo_nuevo` | Un cambio viejo no pisa a uno más nuevo |
| `…20261227160000_cerrar_acceso_de_cajas` | Qué puede consultar cada cuenta |
| `…20261227200000_reglas_de_escritura` | Quién escribe la operación, fechas del futuro y bajas que no reviven |
| `…20261228090000_pagos_al_personal` | Tabla `pagos_personal`: semanas de sueldo y bonos ya pagados. Solo agrega |
| `…20261229090000_carga_del_chofer` | Tablas `ruta_cargas` y `ruta_entregas_fallidas`: el chofer cuenta su carga antes de salir |
| `…20261230090000_caducidad_obligatoria_y_suspender` | Tablas `productos_con_caducidad` (no entran sin fecha) y `suspensiones_sucursal` (lo que una tienda dejó de vender). Solo agrega; las cajas funcionan antes y después de aplicarla. |
| `…20270102090000_carga_para_vender` | El chofer cuenta lo que lleva para vender y con eso queda recibido (ver `RUTA.md`) |
| `…20270103090000_quien_gana` | Función `quien_gana(desde, hasta)`: la ganancia por sucursal y cuánto es del almacén, para la app móvil. Misma cuenta que `IndicadoresRepository`. Solo agrega |
| `…20270106090000_ganancia_de_lo_convertido` | `quien_gana` también cuenta la ganancia del almacén en lo que la tienda convirtió, como la caja |
| `…20270107090000_ventas_por_dia` | Función `ventas_por_dia(desde, hasta, zona)`: venta neta y tickets por sucursal y día, para las metas de la app |

Es el **mismo modelo y los mismos nombres** que la base local de las cajas (SQLite, `src/main/resources/db/migration`), para que la sincronización sea directa. Convenciones:

- **ids** `uuid`. Los genera quien crea el registro (así se puede trabajar sin conexión); si no se mandan, los genera el servidor.
- **Dinero en centavos** (`*_centavos`, `bigint`): `$12.50` = `1250`.
- **Cantidades** `numeric(14,3)` en la unidad base del producto: piezas, o kilos con 3 decimales (`0.250` = 250 g). Una presentación (caja, pieza de queso…) tiene un `factor` en unidades base.
- **Fechas** `timestamptz` (UTC).
- **No se borra nada**: `activo`, `eliminado_en` o `estado`. La API no permite `DELETE`. Lo que se "borra" en la app queda con `eliminado_en`: en web/móvil hay que filtrar `eliminado_en=is.null` para no mostrarlo (así el borrado llega a todas las cajas y no se pierde el historial).
- **`sincronizado_en`** (todas las tablas): hora del servidor en que llegó la última versión de la fila. Para bajar solo lo que cambió: `sincronizado_en > última vez`.
- **`actualizado_en`**: si el cliente lo manda (cambio hecho sin conexión) se respeta; si no, lo pone el servidor.
- Valores fijos como `text` con `check` (por ejemplo `rol in ('ADMINISTRADOR','SUPERVISOR','CAJERO')`).

### Tablas

| Área | Tablas |
|---|---|
| Sucursales y acceso | `sucursales` (una es el almacén central, `es_almacen`), `dispositivo` (cajas), `usuarios`, `usuarios_credenciales` (hash BCrypt para el acceso sin conexión), `sesiones`, `bitacora_accesos`, `horarios`, `bloqueos_acceso` |
| Catálogo | `categorias`, `productos`, `presentaciones` |
| Inventario | `lotes` (PEPS, costo por lote), `lote_precios` (precio por presentación en cada lote), `movimientos_inventario` |
| Caja | `turnos_caja`, `movimientos_caja`, `ventas`, `venta_detalle`, `venta_pagos` |
| Almacén | `limites_sucursal` (mín/máx), `ordenes_reabastecimiento`, `surtidos`, `surtido_detalle`, `movimientos_credito`, `mermas` |
| Administración | `reglas_comision`, `metas_sucursal`, `alertas_sucursal`, `configuracion_general`, `bitacora` |

Vistas: `v_existencias` (por producto y sucursal), `v_existencias_lote`, `v_saldo_credito` (cargos − abonos por sucursal). Respetan el RLS de quien consulta.

## Quién ve y cambia qué

Cada petición lleva la sesión de una **persona** (`usuarios.auth_user_id`) o de una **caja** (`dispositivo.auth_user_id`).

| Quién | Ve | Cambia |
|---|---|---|
| Sin sesión (`anon`) | Nada | Nada |
| Cuenta no ligada a un usuario o caja activa | Nada | Nada |
| Administrador, y cajas del almacén central | Todo | Todo (sin borrar) |
| Supervisor / cajero | Catálogo, sucursales y lo de **su** sucursal | Operación de su sucursal: turnos, ventas, movimientos, mermas, órdenes, bloqueos, bitácora |
| Caja de escritorio (cualquiera) | Todo | Todo (sin borrar) |

Las cajas sincronizan todo porque en cualquier caja puede entrar el administrador (surtidos, catálogo, usuarios…) o gente de otra sucursal, y la base local de cada caja ya guarda todas las sucursales. Las personas en web/móvil sí quedan limitadas a su sucursal.

Además:

- El catálogo, los lotes y precios, los surtidos, el crédito, los límites, las metas, las comisiones, los horarios y la configuración solo los cambia el administrador.
- Los movimientos, las bitácoras, el detalle y los pagos de venta, los lotes, los surtidos, las mermas y el crédito son **solo alta**: no se modifican después.
- Nadie fuera del administrador puede cambiar el rol, la sucursal o la cuenta de un usuario, ni la sucursal o la cuenta de una caja.
- `usuarios_credenciales` no lo ven supervisores ni cajeros.

Las reglas finas por rol (por ejemplo, quién autoriza una cancelación) las aplica la aplicación. La base garantiza que nadie salga de su sucursal ni toque lo que es del administrador.

## Cuentas

El registro libre está **desactivado**: las cuentas solo las crea el administrador.

**Persona (web/móvil):**

1. Que exista en `usuarios` (alta desde la caja del almacén o desde la web por un administrador).
2. Panel → *Authentication → Users → Add user*: correo y contraseña (marcar *Auto Confirm User*).
3. Ligarla: `select vincular_usuario('<id del usuario>', 'correo@ejemplo.com');`
   - El **primer administrador** se liga desde el *SQL Editor* del panel, que no lleva sesión de usuario.
   - Después, un administrador ya ligado puede ligar a los demás desde la app.

**Caja (escritorio):** ver [Cajas de escritorio](#cajas-de-escritorio).

## Funciones (RPC)

| Función | Para qué |
|---|---|
| `mi_perfil()` | Después de iniciar sesión: `tipo` (`USUARIO`/`CAJA`), `id`, `nombre`, `rol`, `sucursal_id`, `sucursal`, `es_almacen` |
| `registrar_caja(p_id, p_nombre, p_sucursal_id)` | Alta de una caja con su propia cuenta |
| `vincular_usuario(p_usuario_id, p_correo)` | Ligar una persona con su cuenta de Auth (solo administrador) |
| `subir_cambios(p_cambios)` | La caja sube un lote de filas tal como están en su base local, en una transacción. Una fecha del futuro se guarda como «ahora», y con `base` (la versión que conocía la caja) no se revive lo que otro ya dio de baja |
| `bajar_cambios(p_cursores, p_limite)` | La caja baja lo que cambió en cada tabla desde su último cursor |
| `push_suscribir(p_endpoint, p_p256dh, p_auth, p_dispositivo)` / `push_desuscribir(p_endpoint)` | El panel registra o quita el equipo de un administrador para los avisos push (ver [Avisos push](#avisos-push)) |
| `push_equipos(p_endpoint)` / `push_quitar(p_id)` | El administrador ve qué equipos reciben los avisos (marca el suyo) y quita uno, p. ej. un teléfono perdido |

Función Edge [`cuentas-app`](functions/cuentas-app/index.ts): desde la caja de escritorio (Usuarios › menú ⋮ › *App del camión y web*), un administrador crea la cuenta del teléfono de una ruta o la del panel web de cualquier persona, y da de alta el personal de ruta con su PIN. Revisa la contraseña del administrador contra `usuarios_credenciales` (5 intentos en 15 minutos). Se despliega con `supabase functions deploy cuentas-app --use-api --no-verify-jwt`.

Función Edge [`vincular-caja`](functions/vincular-caja/index.ts): conecta una computadora nueva con el usuario y la contraseña de cualquier usuario activo que no sea de una ruta (ver [Cajas de escritorio](#cajas-de-escritorio)). Nunca la deja en una sucursal de ruta: las rutas no llevan cajas de escritorio.

Venta en ruta (`ruta_*`): ver [RUTA.md](RUTA.md). Las sucursales de ruta sí bajan a las cajas (el almacén las surte), pero sus jornadas, ventas y chequeos viven en tablas que las cajas no piden.

## Avisos push

Lo urgente le llega al administrador como notificación aunque tenga el panel cerrado (migración `…100000_avisos_push`):

1. En el panel, campana → «Activar»: el navegador se suscribe y el equipo queda en `push_suscripciones` (con `push_suscribir`; la tabla no se lee ni se cambia por la API y no baja a las cajas).
2. Cada 5 minutos **pg_cron** corre `privado.push_disparar()`: busca lo nuevo (falla crítica en el chequeo, camión más de 2 horas sin ubicación, envíos con error, cortes con diferencia, productos bajo el mínimo), lo marca en `privado.push_enviados` para no repetirlo y, solo si hay algo y alguien suscrito, llama con **pg_net** a la función Edge [`avisos-push`](functions/avisos-push/index.ts).
3. La función lo manda a cada equipo activo de un administrador activo. Un equipo que canceló su suscripción queda inactivo solo.

Secretos (no están en el repositorio):

| Dónde | Nombre | Qué es |
|---|---|---|
| Vault | `avisos_push_url` | URL de la función |
| Vault y secretos de la función | `avisos_push_secreto` / `AVISOS_PUSH_SECRETO` | Lo que la base manda para que la función sepa que es ella |
| Secretos de la función | `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT` | Llaves con las que se firman los avisos. La pública también está en la web (`src/lib/push.js`): si se cambian, hay que cambiarla ahí |

Desplegar: `supabase functions deploy avisos-push --use-api --no-verify-jwt` (revisa ella misma quién llama). En una base local sin los secretos de Vault no se llama a nada.

## Tiempo real

Publicadas en Realtime (respetan el RLS): `ventas`, `turnos_caja`, `ordenes_reabastecimiento`, `bloqueos_acceso`, `ruta_envios`.

## Ejemplos (supabase-js)

```js
import { createClient } from '@supabase/supabase-js'

const supabase = createClient('https://lradrurqdllgbvhsgfbb.supabase.co', '<publishable key>')

await supabase.auth.signInWithPassword({ email, password })
const { data: [perfil] } = await supabase.rpc('mi_perfil')

// Ventas de hoy de su sucursal con detalle y pagos
const { data: ventas } = await supabase
  .from('ventas')
  .select('folio, fecha, total_centavos, estado, venta_detalle(descripcion, cantidad, importe_centavos), venta_pagos(metodo, monto_centavos)')
  .gte('fecha', new Date(new Date().setHours(0, 0, 0, 0)).toISOString())
  .order('fecha', { ascending: false })

// Existencias por producto y sucursal
const { data: existencias } = await supabase
  .from('v_existencias')
  .select('existencia, sucursal_id, producto_id')

// Avisos de ventas nuevas al momento
supabase.channel('ventas')
  .on('postgres_changes', { event: 'INSERT', schema: 'public', table: 'ventas' }, (cambio) => console.log(cambio.new))
  .subscribe()
```

## Cajas de escritorio

La app de escritorio sigue trabajando siempre sobre su base local (SQLite) y se sincroniza sola cada 10 segundos cuando hay internet ([`sync/`](../src/main/java/com/cremerias/puntoventa/sync)):

- **Sube** lo encolado en `sync_outbox` con `subir_cambios`: el estado actual de cada fila con sus hijas (detalle y pagos de una venta, precios de un lote, detalle de un surtido). Si la nube rechaza un cambio, los demás sí suben y ese queda en la cola con su error.
- **Baja** con `bajar_cambios` lo que cambió en la nube (otras cajas, web, móvil) y lo guarda sin volver a encolarlo. Un registro con cambios locales que aún no suben no se toca.
- Sin internet la caja trabaja igual; el indicador de la barra de estado dice si está en línea, sincronizando, sin conexión o con error (el detalle aparece al pasar el mouse).

**Conectar una caja (automático):** en cualquier computadora, descargar el proyecto, abrir la app y **entrar la primera vez con un administrador que ya exista en la nube** (el mismo usuario y contraseña de siempre), con internet. Ya conectada, cada quien entra con el suyo. Un cajero o supervisor no puede conectarla: la cuenta de una caja ve y cambia todo. No hay que crear cuentas ni copiar archivos.

1. La app trae el proyecto de Supabase (`src/main/resources/com/cremerias/puntoventa/nube.properties`: URL y clave pública). Una computadora sin `supabase.properties` no crea los usuarios de ejemplo: espera a que entre alguien. Una caja conectada a la nube tampoco los crea nunca (se subirían a la nube con contraseñas conocidas).
2. Si el usuario no está en la caja, la app llama a la función [`vincular-caja`](functions/vincular-caja/index.ts) con el usuario, la contraseña y el id local de la caja. La función revisa la contraseña contra `usuarios_credenciales`, exige que sea un administrador activo, crea la cuenta de la caja (`caja-<id>@cremerias.local`, contraseña aleatoria) y registra la caja en `dispositivo`. Una caja nueva queda en la primera tienda (se cambia en la app); una caja ya registrada conserva su sucursal.
3. La app guarda esa cuenta en `~/.cremerias-pos/supabase.properties` (en Windows `C:\Users\<usuario>\.cremerias-pos`), baja todo de la nube y entra.
   - Si esa computadora ya tenía datos propios (se usó sin la nube), primero se guarda una copia en `~/.cremerias-pos/reserva/cremerias_antes_de_conectar_<fecha>.db` y luego se cambian por los de la nube. La caja conserva su id.
   - Después de eso cualquier usuario (cajero, supervisor) entra normal, también sin internet.

Cada intento queda en `bitacora_accesos` (lo apunta `apuntar_intento`, de uno en uno por usuario); tras 5 contraseñas incorrectas de un usuario en 15 minutos, la función lo rechaza hasta que pase ese tiempo. Si una caja pierde su `supabase.properties`, se vuelve a conectar igual, con un administrador: su misma cuenta recibe una contraseña nueva.

La función se despliega sin verificar JWT (la caja todavía no tiene sesión): `supabase functions deploy vincular-caja --use-api --no-verify-jwt`.

No conviene conectar una caja nueva a mano (crear la cuenta en el panel y escribir `supabase.properties`): una cuenta que todavía no es de ninguna caja no ve nada por el RLS, así que la caja nueva no puede bajar los datos ni saber en qué sucursal registrarse. Si pasa, la app lo detecta (con esa cuenta la caja nunca ha recibido nada de la nube), no intenta sincronizar y la trata como una caja sin conectar: al entrar un administrador de la nube se conecta con su propia cuenta como en el paso 2, y lo que tuviera queda en la copia de `reserva/`. La cuenta hecha a mano se puede borrar del panel. Tampoco hay que copiar el `supabase.properties` de otra caja: cada caja necesita su propia cuenta y la otra queda con error de sincronización.

Para probar la sincronización contra la nube sobre una **copia** de la base: `./mvnw test -Dtest=SincronizacionNubeTest -Dnube.bd=<copia.db> -Dnube.config=<supabase.properties>`.

## Cambios al esquema

1. `supabase migration new <nombre>` y escribir el SQL. **Nunca** editar una migración ya aplicada.
2. `supabase db push` (la CLI ya está ligada al proyecto; usa tu sesión de `supabase login`, no pide la contraseña).
3. Revisar con `supabase db advisors --linked`.
4. Si el cambio también aplica a las cajas, hacer la migración equivalente en SQLite (`V{n}__*.sql`).

Toda tabla nueva en `public` nace con RLS activado y **sin permisos**: hay que darle `grant` y políticas en la misma migración, o no se podrá usar desde la API.

`config.toml` está alineado con la configuración del proyecto. Antes de `supabase config push`, revisar `supabase config diff` para no cambiar nada sin querer.

## Pendiente

- Función para registrar una venta completa en una sola transacción (venta, detalle, pagos e inventario por PEPS) para web/móvil.
- Cargar los datos de prueba de la base local, si se quieren para probar.
