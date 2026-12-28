# Punto de Venta Cremerías Chinos

Sistema de punto de venta de escritorio para una cremería con una o varias sucursales. Funciona
**offline-first**: cada caja guarda todo en su propia base de datos local (SQLite) y, si se conecta,
sincroniza con un proyecto de Supabase compartido entre todas las sucursales.

**Versión:** la de [`pom.xml`](pom.xml). Sube sola cada vez que se arma el programa con `packaging/empaquetar.ps1`.

## Tecnología

- **Java 21** + **JavaFX 21** (interfaz de escritorio), tema [AtlantaFX](https://github.com/mkpaz/atlantafx) e iconos [Ikonli](https://kordamp.org/ikonli/).
- **SQLite** como base de datos local de cada caja (offline-first).
- **Supabase** (PostgreSQL + Edge Functions) como nube opcional para sincronizar varias cajas/sucursales.
- **BCrypt** para contraseñas, **SLF4J + Logback** para logs, **Jackson** para JSON.
- Empaquetado con **jpackage** (ejecutable e instalador autocontenidos, sin pedir Java instalado), para Windows y macOS.

## Módulos principales

- **Caja / Venta**: cobro con báscula (PLU), código de barras, pago mixto, ventas en espera, notas sin venta, «lo más vendido» con F1 y **precio de caja automático** (las piezas sueltas que juntan una caja se cobran a precio de caja si sale más barato).
- **Catálogo**: productos con ícono por categoría, presentaciones (kilo, pieza, caja), precios por canal (mostrador/mayoreo), temporadas, duplicar producto.
- **Inventario**: existencias por sucursal y almacén, lotes con PEPS (primero en entrar, primero en salir), ajustes y conteo con escáner, transformaciones, reabastecimiento automático (la sucursal pide sola al llegar a su mínimo por ventas, ajustes, devoluciones o recepciones incompletas; la central decide qué surtir).
- **Surtidos**: escáner con cajas y `3*código`, «lo que está en su mínimo», **verificar la carga con escáner** antes de surtir, QR del pedido para el chofer, recepción con escáner y motivo por diferencia («Llegó dañado» / «No llegó»).
- **Compras y devoluciones**: compras a proveedor, devoluciones de cliente y a proveedor.
- **Administración**: usuarios y roles, permisos, reglas de horario de caja, gastos, nómina, crédito a clientes.
- **Indicadores**: ventas por día, evolución, reconciliación de caja (arqueo).
- **Estado de las cajas**: cada computadora avisa a la nube cada minuto; el administrador ve cuál está desconectada, con cambios por subir o sin actualizar. Varias computadoras por sucursal sin recibir dos veces el mismo surtido ni duplicar órdenes.
- **Ayuda en la app**: «Primeros pasos» en Avisos (sucursales → personal → productos → qué vende cada sucursal, con su mínimo y su máximo → compra → margen → surtir, con palomita en lo que ya está), «¿Cómo se usa?» en cada pantalla, tutorial animado por rol (se repite desde el menú de la cuenta → «Ver tutorial»), tamaño de pantalla de 100 a 150 %, «Ir a…» con Ctrl+K (por nombre o por lo que se quiere hacer: «nuevo usuario», «mínimos») y exportar a Excel en todas las listas.
- **Sincronización con la nube**: una caja nueva se conecta sola la primera vez que entra un administrador de Supabase; después sincroniza en segundo plano. Ver [`supabase/README.md`](supabase/README.md) para el detalle del backend.

## Roles

`ADMINISTRADOR`, `SUPERVISOR` y `CAJERO`, cada uno con su propia vista y permisos (ver `src/main/java/com/cremerias/puntoventa/ui/roles` y `service/Permisos.java`).

## Estructura del proyecto

```
src/main/java/com/cremerias/puntoventa/
├── ui/            interfaz JavaFX (admin, supervisor, caja, componentes compartidos)
├── service/       lógica de negocio (ventas, inventario, administración, indicadores...)
├── repository/    acceso a la base de datos local (SQLite)
├── sync/          conexión y sincronización con Supabase
├── db/            conexión, migraciones y respaldos de la base local
├── model/         entidades del dominio
├── security/      hash de contraseñas
└── config/        rutas de datos de la aplicación (AppPaths)

supabase/          esquema, políticas y Edge Functions del backend en la nube
packaging/         scripts para generar el ejecutable/instalador
docs/              manuales (PDF), auditoría, plan y bitácora de cambios del proyecto
```

## Documentación

- [`docs/manuales/`](docs/manuales/): manuales del cajero, del supervisor (con hoja de datos por sucursal), del administrador y técnico. Se hacen con `python docs/manuales/generar.py`, a partir de los mismos textos de «¿Cómo se usa?».
- [`docs/Guia_Administrador_Cremeria.pdf`](docs/Guia_Administrador_Cremeria.pdf): guía anterior del administrador; la reemplaza el manual nuevo.
- [`docs/QR-PEDIDO-CAJA.md`](docs/QR-PEDIDO-CAJA.md): formato del QR del pedido que lee la app del chofer.
- [`supabase/README.md`](supabase/README.md) y [`supabase/RUTA.md`](supabase/RUTA.md): backend en la nube y lo que necesita la app del camión.

## Requisitos para desarrollar

- JDK 21+ (con `jpackage` incluido, viene en el JDK normal).
- Maven Wrapper incluido (`mvnw` / `mvnw.cmd`), no se necesita Maven instalado.
- El proyecto en sí es multiplataforma; `packaging/empaquetar.ps1` genera el instalador de Windows y `packaging/empaquetar-prueba-mac.sh` el de macOS.

## Correr en modo desarrollo

```
./mvnw.cmd clean javafx:run
```

## Pruebas

```
./mvnw.cmd test
```

## Generar el ejecutable / instalador

```
powershell -ExecutionPolicy Bypass -File packaging\empaquetar.ps1                  # version normal
powershell -ExecutionPolicy Bypass -File packaging\empaquetar.ps1 -Instalador      # ademas el instalador .exe (requiere WiX Toolset)
powershell -ExecutionPolicy Bypass -File packaging\empaquetar.ps1 -Prueba          # version de prueba: solo local, base limpia, admin / admin123
```

La bandera `-Prueba` arma una build que **nunca se conecta a la nube** (aunque el jar traiga el
proyecto de Supabase) y guarda sus datos en `~/.cremerias-pos-prueba`, separado de una instalación
real (`~/.cremerias-pos`). Al primer arranque solo crea el usuario `admin` / `admin123`, sin
sucursales ni catálogo de ejemplo — todo lo demás lo da de alta el propio administrador. Se usa
para que alguien pruebe la aplicación sin tocar datos reales ni necesitar internet.

En macOS se usa `packaging/empaquetar-prueba-mac.sh` para generar el `.app`/`.dmg` equivalente.

El resultado queda en `target\dist\image\<nombre>\` (carpeta portable) y, con `-Instalador`, también
en `target\dist\installer\`.
