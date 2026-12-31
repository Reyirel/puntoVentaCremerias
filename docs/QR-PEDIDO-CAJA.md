# QR del pedido en la caja del almacén

Al surtir una sucursal o una ruta, la caja muestra un **código QR con el pedido**. Con ese mismo QR se hacen dos cosas:

1. **El chofer lo escanea con su teléfono** (app de los camiones: *Empezar el día → Escanear el QR de mi pedido*, o *Más → Ver pedido del almacén*) y ve qué le van a cargar, para revisarlo al recibir.
2. **Se puede meter el pedido en otra caja** escaneándolo con un lector 2D en *Nuevo surtido* (por ejemplo, si el pedido se armó en una computadora y se surte en otra). No hay que cambiar nada para eso: la caja ya entiende cada renglón.

## Formato (no cambiarlo: el teléfono lo lee así)

Texto con un renglón por producto, cada uno terminado en Enter (`\r\n`):

```
#Surtido S-0042 · Ruta Norte
3*7501000000048
1*7501000000055
2.500*MAN
```

- La primera línea, si empieza con `#`, es el título (folio y ruta). El teléfono lo muestra. Al escanearlo en *Nuevo surtido* esa línea sale como "código no encontrado" y no agrega nada.
- `cantidad*código` es el mismo formato que ya usa `LecturaCodigo` (`3*código` suma tres).
  - **código** = código de barras de la presentación principal; si no tiene, la clave del producto o su código de inventario.
  - **cantidad** = cuántas de la presentación principal. Lo que va a granel lleva los kilos con 3 decimales (en la caja se pide pesar de todos modos).

La primera línea trae siempre el folio tal cual (`#Surtido <folio> · <destino>`): con ese folio la app encuentra el pedido. El código está en `ui/componentes/DialogoQrPedido.java`.

## Cómo probarlo

1. Surtir una ruta con 3 productos (uno por pieza, uno en caja y uno a granel).
2. Al cerrar el ticket debe salir el QR.
3. En el teléfono, con la app de los camiones: *Más → Ver pedido del almacén* → escanear. Deben salir los 3 productos con su cantidad y el folio arriba.
4. Surtir una **sucursal** (con recepción). En el teléfono, *Empezar el día → Tu carga → Escanear pedidos* → escanear su QR: debe decir «Recibiste el pedido de …» y salir en la pestaña *Entregas*.
5. En la caja de esa sucursal, *Recibir surtido → Verificar con escáner*, y escanear los códigos que enseña el teléfono en *Entregas → Entregar*. Debe quedar todo completo.
6. En otra caja, *Nuevo surtido* → escanear el QR con un lector 2D. Deben entrar los 3 productos (el de granel pide el peso). El lector tiene que mandar Enter en cada salto de línea.
