# Venta en ruta: lo que necesita la app del camión

Migración: [`migrations/20261223090000_venta_en_ruta.sql`](migrations/20261223090000_venta_en_ruta.sql). Reemplaza `cremeria-ruta/supabase/propuesta-ruta.sql`: esa ya no se aplica.

## Qué cambió respecto a la propuesta

| | Antes (propuesta) | Ahora |
|---|---|---|
| Camión | `ruta_camiones`: el camión *era* la ruta | La **ruta** es la sucursal (`rutas`: prefijo de folios, vehículo habitual). El **vehículo** va aparte (`vehiculos`). Cada jornada dice qué vehículo salió. |
| Chequeo | No había | Al salir, el chofer revisa los puntos de `chequeo_puntos` (bien / mal / no aplica, comentario y foto opcional). |
| PIN | Único entre personas | **Se puede repetir.** En la app se elige primero a la persona y luego se pide su PIN. |
| Lo que sube el teléfono | `ruta_envios` como JSON, a pasar a `ventas` en una "fase 2" | Se sube con `ruta_subir` y en ese momento se pasa a tablas reales: `ruta_jornadas`, `ruta_ventas` + `ruta_venta_detalle`, `mermas`, `ruta_ubicaciones`, `chequeos`. El inventario de la ruta se descuenta por lotes (PEPS). |
| Teléfono | — | No es un `dispositivo` (eso es para cajas de escritorio). Entra con una cuenta de `usuarios` de la sucursal de la ruta. |

Las ventas de ruta **no** van a `ventas`: esa tabla baja a las cajas de escritorio y exige turno y caja que ellas no tienen.

## Antes de usar la app (lo hace el administrador)

1. En el panel web, **Rutas › Vehículos**: alta de los vehículos.
2. **Rutas › Rutas**: alta de la ruta (crea su sucursal) con su prefijo de folios.
3. **La cuenta del teléfono**, desde la caja de escritorio: en *Usuarios* se da de alta una persona cuya sucursal es la ruta y, en su menú ⋮ › **App del camión y web**, se le pone correo y contraseña. La función [`cuentas-app`](functions/cuentas-app/index.ts) crea la cuenta de Auth y la liga (ya no hace falta *Authentication › Add user* ni `vincular_usuario`). A una persona que no es de ruta, ese mismo botón le da su cuenta del panel web.
4. **Distribuidores**: el personal (chofer, encargado, almacén) con su PIN, en el mismo diálogo, sección *Personal de ruta*. Las personas también son de `usuarios`. (El panel web sigue pudiendo hacerlo con `ruta_guardar_personal`.)
5. El almacén surte a la ruta desde la caja de escritorio, como a cualquier sucursal: así la ruta tiene lotes e inventario.

## La app, paso a paso

Todo con la *publishable key* y la sesión de la cuenta del teléfono (`signInWithPassword`).

### 1. Registrar el teléfono (una vez)

```js
const telefonoId = crypto.randomUUID() // guardarlo en el teléfono para siempre
const { data: [tel] } = await supabase.rpc('ruta_registrar_telefono', { p_id: telefonoId, p_nombre: 'Samsung A15' })
// tel = { telefono_id, terminal: '3F25', sucursal_id, ruta: 'Ruta Norte', prefijo: 'RNORTE' }
```

La **terminal la asigna la nube** (4 caracteres hex, única en la ruta). Llamarla otra vez con el mismo id regresa lo mismo. Folios: `PREFIJO-TERMINAL-consecutivo`, por ejemplo `RNORTE-3F25-000001`; merma `RNORTE-3F25-M000001`.

### 2. Al empezar el día (con internet)

```js
const { data: personal } = await supabase.rpc('ruta_bajar_personal')
// [{ usuario_id, nombre, usuario, rol_ruta: 'CHOFER'|'ENCARGADO'|'ALMACEN', sucursal_id, pin_hash }]
```

Reemplazar la lista local con esto (quien ya no viene, ya no entra). `pin_hash` es bcrypt (`$2a$10$…`): compararlo con `bcrypt.compare(pin, pin_hash)` sin internet. **Primero se elige a la persona, luego su PIN.** Recomendado: bloquear unos minutos tras 5 intentos fallidos, porque son solo 10,000 combinaciones.

Catálogos que se leen directo (RLS deja ver lo de la ruta):

| Qué | Consulta |
|---|---|
| Vehículos | `vehiculos?activo=eq.true&eliminado_en=is.null` |
| Vehículo habitual de la ruta | `rutas?sucursal_id=eq.<ruta>` → `vehiculo_id` |
| Puntos del chequeo | `chequeo_puntos?activo=eq.true&eliminado_en=is.null&order=orden` |
| ¿Una falla crítica impide salir? | `configuracion_general?clave=eq.ruta.chequeo_bloquea_salida` → `SI` / `NO` |
| Productos, presentaciones, precios, existencias | Como en web/móvil: `productos`, `presentaciones`, `lotes` + `lote_precios`, `v_existencias` |

### 3. Subir lo que hay en la cola

Todo lo que pasa en el día se guarda en una cola local y se sube en orden con **una sola función**:

```js
const { data: resultados } = await supabase.rpc('ruta_subir', {
  p_telefono_id: telefonoId,
  p_envios: [
    { id: crypto.randomUUID(), tipo: 'CHEQUEO', creado_en: '2026-12-23T14:00:00Z', datos: { … } },
    { id: crypto.randomUUID(), tipo: 'JORNADA_INICIO', creado_en: '…', datos: { … } },
  ],
})
// resultados = [{ id, estado: 'PROCESADO' }, { id, estado: 'ERROR', error: 'No existe el producto …' }, …]
```

- Cada envío lleva su propio `id` (uuid generado al crearlo). **Reenviar el mismo id no duplica nada**: regresa su estado con `repetido: true`. Si se corta la conexión a la mitad, se reintenta todo.
- `PROCESADO` y `ERROR` significan lo mismo para el teléfono: **ya quedó guardado en la nube**, se quita de la cola. Los errores los revisa y reintenta el administrador en el panel.
- Si la llamada completa falla (sin red, sesión vencida, teléfono dado de baja), no se guardó nada: se reintenta después.
- Mandar en el orden en que se crearon. Si algo llega antes de su jornada (p. ej. una venta antes que la salida), queda en `ERROR` y se procesa solo cuando llega la jornada.
- Los ids de los registros (jornada, venta, merma, chequeo) también los genera el teléfono: reenviar una venta con otro id de envío tampoco la duplica.

### Los envíos

Fechas ISO 8601 en UTC. Dinero en centavos. Cantidades en la unidad del producto (piezas, o kilos con 3 decimales).

**`CHEQUEO`**: antes de salir.

```json
{ "id": "<uuid del chequeo>", "vehiculo_id": "…", "usuario_id": "<quién lo hizo>", "jornada_id": "<opcional>",
  "fecha": "2026-12-23T14:00:00Z", "kilometraje": 40100, "notas": "opcional",
  "respuestas": [
    { "punto_id": "…", "estado": "BIEN" },
    { "punto_id": "…", "estado": "MAL", "comentario": "Rechinan", "foto": "<sucursal_id>/<chequeo_id>/frenos.jpg" },
    { "punto_id": "…", "estado": "NO_APLICA" }
  ] }
```

La nube calcula el resultado: `FALLA_CRITICA` si falló un punto crítico, `CON_FALLAS` si falló otro, `BIEN` si no. Si `ruta.chequeo_bloquea_salida` es `SI` y hay falla crítica, la app no debe dejar iniciar la jornada (la nube lo registra igual, porque la app trabaja sin internet).

Fotos: subirlas a Storage, bucket privado **`chequeos`**, en la carpeta de la ruta (la nube rechaza otra carpeta), y poner esa ruta en `foto`:

```js
await supabase.storage.from('chequeos').upload(`${sucursalId}/${chequeoId}/frenos.jpg`, archivo, { contentType: 'image/jpeg' })
```

JPG, PNG o WebP, hasta 5 MB. Sin internet se guardan y se suben antes del envío `CHEQUEO`.

**`JORNADA_INICIO`**

```json
{ "id": "<uuid de la jornada>", "vehiculo_id": "…", "chofer_id": "…", "salida": "…", "fondo_centavos": 50000,
  "km_salida": 40100, "carga_firmada_por": "<almacenista, opcional>", "chequeo_id": "<opcional>" }
```

**`VENTA`**

```json
{ "id": "<uuid>", "folio": "RNORTE-3F25-000001", "jornada_id": "…", "fecha": "…",
  "metodo": "EFECTIVO", "pagado_centavos": 120000, "cambio_centavos": 4500, "referencia": null,
  "ticket": "QR", "lat": 20.61, "lng": -100.41, "chofer_id": "<opcional: el de la jornada>",
  "detalle": [
    { "producto_id": "…", "cantidad": 1.5, "precio_unitario_centavos": 18500 },
    { "producto_id": "…", "presentacion_id": "<caja de 12>", "cantidad": 1, "precio_unitario_centavos": 60000,
      "descripcion": "opcional", "unidad": "opcional", "cantidad_base": "opcional", "importe_centavos": "opcional" }
  ] }
```

`metodo`: `EFECTIVO`, `TRANSFERENCIA` o `TARJETA`. `ticket`: `IMPRESO`, `REIMPRESO`, `QR`, `ENVIADO` (WhatsApp) o `SIN_TICKET`. Con `presentacion_id`, el inventario se descuenta en unidades base (cantidad × factor). El total lo calcula la nube con los renglones.

**`CANCELACION`**: `{ "venta_id": "…", "motivo": "El cliente la regresó", "autorizada_por": "<encargado>", "fecha": "…" }`. La mercancía regresa a los lotes de los que salió.

**`TICKET`**: `{ "venta_id": "…", "ticket": "REIMPRESO" }` (se reimprimió o se mandó después).

**`MERMA`**: `{ "id": "<uuid>", "folio": "RNORTE-3F25-M000001", "jornada_id": "…", "producto_id": "…", "cantidad": 2, "motivo": "Se echó a perder", "valor_venta_centavos": 13600, "usuario_id": "<opcional>", "fecha": "…" }`. Va a `mermas` con su costo por lotes; `valor_venta_centavos` es lo que se ve en el panel.

**`UBICACIONES`**: `{ "jornada_id": "…", "puntos": [{ "lat": 20.6, "lng": -100.4, "precision_m": 8, "en": "…" }] }`. Uno por minuto en movimiento y uno cada 5 min parado; varios por envío. Reenviar un punto con la misma hora no lo duplica.

**`JORNADA_CIERRE`**

```json
{ "jornada_id": "…", "cierre": "…", "efectivo_contado_centavos": 150000, "km_cierre": 40180,
  "cierre_firmado_por": "<almacenista>", "notas": "opcional",
  "efectivo_desglose": { "billetes": [{ "valor_centavos": 50000, "piezas": 3 }], "monedas_centavos": 0, "total_centavos": 150000 } }
```

Lo que debía entregar (fondo + ventas en efectivo) y lo que queda a cargo del chofer lo calcula la nube, así que una venta que se sube después del cierre también cuenta.

## Carga del camión con escáner (caja del almacén)

La carga sigue siendo un surtido desde la caja de escritorio del almacén, ahora con lector de código de barras: se elige la ruta, se escanea cada producto (la caja de 12 suma 12 piezas; `3*código` suma tres; lo que va a granel pide el peso), se revisa la lista y se confirma con «Surtir». El inventario entra a la ruta en lotes. En el teléfono conviene mostrar esa carga al empezar el día (los `surtidos` + `surtido_detalle` de la sucursal de la ruta, que el RLS ya deja ver) para que el almacenista la firme con su PIN (`carga_firmada_por` en `JORNADA_INICIO`).

## Publicar la app

El APK se publica desde el panel web, **Descarga choferes** (solo administrador): queda en Storage, bucket público `apps` (`choferes/ultima.json` + el `.apk`). Los choferes la bajan de la página pública `/descargas` del panel. Si la app quiere avisar que hay versión nueva, puede leer `choferes/ultima.json` (URL pública del bucket) y comparar `version`.

## Lo que no hace la app

- La carga del camión es un **surtido** desde la caja del almacén y lo que regresa al cerrar, una **devolución de sucursal**: los dos siguen en la caja de escritorio.
- No escribe directo en ninguna tabla de ruta (la API no lo permite): todo pasa por `ruta_subir`.

## El chofer cuenta su carga (migración 20261229090000)

Al escanear el QR de un pedido, el teléfono pide contar cada producto (escaneando, con «Completo» o poniendo el peso).

- `ruta_subir` acepta dos envíos más, que también se guardan sin señal:
  - `CARGA_PEDIDO`: `{id, surtido_id, usuario_id, fecha, renglones: [{detalle_id, cargada, motivo?}]}`. Más de lo autorizado se rechaza; menos necesita motivo. Completo queda `COMPLETA`; si algo falta o ya caducó, `POR_AUTORIZAR`.
  - `PEDIDO_NO_ENTREGADO`: `{id, surtido_id, usuario_id, motivo, fecha}`. El pedido sigue a nombre del camión.
- `ruta_decidir_carga(p_carga_id, p_autorizar, p_nota)`: contesta el administrador, desde la caja o el panel.
- `ruta_pedidos_por_entregar` y `ruta_pedidos_panel` traen además `carga` y `fallo`. Sin la migración esos campos no vienen y las apps trabajan como antes.
- No mueve inventario: lo que faltó se descuenta cuando la tienda recibe; lo que regresa entra al cancelar el surtido.
- En el teléfono, hasta 20 g de diferencia en lo pesado cuenta como completo.

## El chofer cuenta lo que lleva para vender (migración 20270102090000)

La carga del camión se cuenta igual que un pedido, con el mismo envío `CARGA_PEDIDO`.

- `ruta_carga_para_vender(p_dias)`: las cargas del propio camión, con la misma forma que los pedidos y `para_vender: true`. Lo ya contado sigue saliendo 24 horas.
- Contarla es recibirla: completa, o cuando el administrador dice que sí, queda la recepción a nombre del chofer y se le cobra al camión solo lo que recibió.
- Lo que faltó sale del camión y aparece en la caja, en «Lo que no cuadró».
- Sin la migración, el teléfono enseña solo la lista de lo que mandó el almacén, como antes.
