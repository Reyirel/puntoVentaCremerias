# App del camión: mejoras para usarla rápido en la calle

Complemento de [RUTA.md](RUTA.md), que dice **qué** manda la app a la base. Este documento dice **cómo** conviene que se sienta en el teléfono. El chofer la usa de pie, con prisa, al sol, a veces con guantes y casi siempre con mala señal.

Prioridad: **A** = antes de salir a la calle, **B** = primeras semanas, **C** = cuando haya tiempo.

## 1. Nunca depender de la señal (A)

- **Todo se guarda primero en el teléfono** (SQLite o equivalente) y se sube después con `ruta_subir`. Ninguna pantalla debe esperar a internet para seguir.
- **Barra de estado siempre visible**: «Todo subido» / «3 por subir» / «Sin señal desde las 10:40». Al tocarla, sube ya.
- **Reintento automático** al recuperar señal y cada pocos minutos, con espera creciente (30 s, 1 min, 2 min… máximo 10 min). Mandar en lotes de hasta 50 envíos.
- **La cola no se borra nunca** salvo por la respuesta de la nube (`PROCESADO` o `ERROR`). Si la app se cierra, se actualiza o se reinicia el teléfono, la cola sigue ahí.
- **Ubicación**: mandar un `UBICACION` cada 5 minutos o cada 300 m mientras la jornada está abierta, aunque el camión esté parado. **Por qué:** el panel avisa «camión sin señal» si pasan más de 2 horas sin ubicación, y le llega una notificación al administrador. Sin GPS, la app sigue funcionando y solo deja de mandar ubicaciones.

## 2. Empezar el día en menos de un minuto (A)

Un solo recorrido, una pantalla por paso, con botón grande «Siguiente» abajo:

1. **¿Quién eres?** Botones grandes con el nombre de cada persona (de `ruta_bajar_personal`). Sin teclado.
2. **PIN**: teclado numérico propio, de dígitos grandes. Bloquear 5 minutos tras 5 intentos fallidos.
3. **Vehículo**: ya viene elegido el habitual de la ruta (`rutas.vehiculo_id`), con un botón para «salió otro». Pedir el kilometraje con teclado numérico, sugiriendo el último conocido.
4. **Chequeo** (ver abajo).
5. **Tu carga de hoy**: la lista del surtido que se escaneó en el almacén (producto y cantidad). El almacenista pone su PIN para firmarla (`carga_firmada_por`).
6. **Fondo**: cuánto efectivo lleva para cambio.
7. «Salir a ruta» → `JORNADA_INICIO`.

Si el chofer se equivoca en un paso, «Atrás» regresa sin perder lo capturado.

## 3. Chequeo del vehículo (A)

- **Un punto por pantalla**, con dos botones enormes: **Bien** (verde) y **Mal** (rojo), más «No aplica» pequeño. Al tocar uno pasa solo al siguiente.
- **Mal** abre el comentario (con dictado por voz del teclado) y la cámara para una foto opcional.
- **Fotos**: reducir a 1280 px de lado mayor y JPEG calidad 0.7 antes de guardarlas, y subirlas en segundo plano al bucket `chequeos`. Si no hay señal, se suben después; el chequeo no espera la foto.
- **Punto crítico con falla**: si `ruta.chequeo_bloquea_salida` = `SI`, la app no deja salir y lo dice claro: «Frenos marcado como Mal. Avisa al administrador antes de salir.» Si es `NO`, deja salir con un aviso rojo. El panel lo marca en rojo de todos modos.
- Al final, un resumen: «10 puntos: 9 bien, 1 mal».

## 4. Vender rápido (A)

- **Escanear con la cámara** el código de barras (`presentaciones.codigo_barras`): cada lectura suma una pieza, con vibración y sonido corto para confirmar. Si el código no existe, avisar sin cerrar la cámara.
- **Sin código**: buscador con los productos que más vende esa ruta arriba, y botones + / − grandes.
- **A granel**: teclado numérico para el peso en kilos (`0.458`), mostrando el importe mientras se escribe.
- **No vender lo que no hay en el camión**: existencia local = carga − vendido − merma. Avisar al llegar a cero, y dejar continuar solo con confirmación.
- **Total enorme** en la parte de abajo y un solo botón «Cobrar».
- **Cobrar en efectivo**: botones con los billetes comunes ($50, $100, $200, $500) y el **cambio** grande en pantalla.
- **Ticket**: QR en pantalla para que el cliente lo escanee, o impreso si hay impresora. Que nunca bloquee la venta.
- **Cancelar** una venta del día pide motivo con opciones rápidas: «El cliente la regresó», «Me equivoqué», «Otro».

## 5. Cerrar el día sin errores (A)

- **Contar el efectivo billete por billete**: un renglón por denominación con + / −, el total al día y las monedas en un solo campo. Esto llena `efectivo_desglose`.
- Antes de confirmar, mostrar **«Debías entregar $X · Estás entregando $Y»** en grande. Si no cuadra, la diferencia en rojo y la pregunta «¿Volver a contar?».
- Pedir el kilometraje final, sugiriendo el de la salida.
- Después de `JORNADA_CIERRE`, la pantalla de «Día cerrado» con lo vendido y, si quedó algo pendiente por subir, que lo diga claramente.

## 6. Hecha para la calle (A)

- **Botones de al menos 48 dp** y separados; lo importante, al alcance del pulgar, abajo.
- **Alto contraste** para leer al sol; no usar gris claro sobre blanco para datos.
- **Texto que crece** con el tamaño de letra del teléfono, sin cortarse.
- **Bloqueo automático** tras 5 minutos sin uso: vuelve a pedir PIN, sin perder la venta en curso.
- **Mensajes en palabras del chofer**: «No hay señal, tu venta quedó guardada», no «Error de red 503».
- Todo funciona con una mano.

## 7. Mantenerla al día (B)

- Al abrir con señal, leer `choferes/ultima.json` del bucket público `apps` y, si hay una versión más nueva, avisar con un botón «Actualizar» que abra el APK. **No** forzar la actualización con ventas sin subir: primero que suba la cola.
- Mostrar la versión en el menú: ayuda cuando el administrador pregunta por teléfono.

## 8. Lo que ayuda al administrador (B)

- **Merma** con foto opcional y motivo rápido (caducado, roto, devolución).
- **Resumen del día** para el chofer: ventas, efectivo, lo que le queda en el camión.
- Enviar el nombre del modelo del teléfono en `ruta_registrar_telefono` (`p_nombre`): en el panel se ve qué teléfono dar de baja si se pierde.

## 9. Cuidado con los folios (A)

- El consecutivo vive en el teléfono y **nunca se reinicia**. Si se reinstala la app, se genera un `telefonoId` nuevo y la nube le asigna otra terminal, así que los folios no chocan.
- Guardar el `telefonoId` en almacenamiento que sobreviva a actualizaciones de la app.

## Cómo probarla antes de entregarla

1. Modo avión toda una jornada: iniciar, vender 20 veces, merma, cancelar una y cerrar. Quitar el modo avión y comprobar que en el panel (**Rutas › Jornadas**) aparece todo, sin duplicados.
2. Cerrar la app a la fuerza a media venta y volver a abrir: la venta en curso y la cola siguen ahí.
3. Chequeo con Frenos en «Mal», con el bloqueo activado y desactivado en **Rutas › Chequeo**.
4. Un PIN mal 5 veces: debe bloquear.
5. Con el teléfono en letra grande y al sol: todo se lee y nada se corta.
