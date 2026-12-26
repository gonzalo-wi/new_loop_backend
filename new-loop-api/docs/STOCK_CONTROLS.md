# Controles de Stock

Módulo para registrar salidas y entradas de mercadería de los repartos.

---

## Índice

- [Negocio: Agua y Café](#negocio-agua-y-café)
- [Crear control](#crear-control)
- [Listar controles](#listar-controles)
- [Obtener control por ID](#obtener-control-por-id)
- [Actualizar control](#actualizar-control)
- [Rechazar control (repartidor)](#rechazar-control-repartidor)
- [Corregir control (SUPERVISOR)](#corregir-control-supervisor)
- [Ver remito en PDF](#ver-remito-en-pdf)
- [Pronóstico de carga (CLARKISTA)](#pronóstico-de-carga-clarkista)
- [Referencia de campos](#referencia-de-campos)

---

## Negocio: Agua y Café

Cada reparto y cada producto tiene un negocio (`business`): `WATER` (default) o `COFFEE`. Un control toma el negocio de su reparto y la respuesta lo trae en `business`. Un reparto con controles no cancelados no puede cambiar de negocio.

### Productos del control

- Un control lleva solo productos de su negocio. Una línea en cero de otro negocio se descarta; con cantidad responde `400` "El producto <código> no pertenece al negocio del reparto".
- Se agrega una línea en cero por cada producto activo del negocio que no venga en el request. Al modificar o corregir, las líneas que el control ya tenía se conservan.
- Si el negocio no tiene productos activos, crear responde `400` "El negocio <Agua|Café> no tiene productos activos".
- Un control de café necesita al menos un producto con cantidad (`400` "Un control de café necesita al menos un producto con cantidad"). En salidas cuenta el total; en entradas, total, llenos o cambio.

### Envío a Café

Los controles de café se envían a Café en los mismos momentos en que los de agua se envían a Aguas (también al corregir una entrada). Los estados son los mismos: `SENT_TO_AGUAS` si salió bien, `AGUAS_ERROR` si falló. El formulario y el número de remito de Café se guardan en `aguasFormulario` / `aguasNroRemito`, y el remito PDF los imprime.

- Solo se envían las líneas con cantidad: en salidas el total; en entradas total, llenos y recambio.
- El número de reparto que recibe Café es el código del reparto, así que tiene que ser numérico (el formulario de repartos del panel ya lo exige). Si no lo es, no se llama a Café y queda `AGUAS_ERROR` con "El reparto <código> no tiene número".
- Es un error cualquier respuesta que no sea 2xx con `success: true`, y la falta de respuesta.
- Un control ya enviado no se vuelve a enviar (salvo por una corrección), y dos envíos simultáneos del mismo control se hacen de a uno: Café no detecta duplicados.

Configuración: `CAFE_BASE_URL` y `CAFE_ENVIRONMENT` (`PRUEBA`, `TEST` o `PROD`; por defecto `PRUEBA`; otro valor impide el arranque).

### Reintentos de Café

La respuesta más reciente decide la política:

| Último resultado | Reintento |
|------------------|-----------|
| Cualquier error, salvo un 409 en una salida | Cada 5 minutos, hasta 5 reintentos |
| 409 en una salida (Café todavía no puede recibir esa fecha) | Cada 15 minutos hasta que termina la fecha del control; estos intentos no cuentan para el límite |

Los intervalos son los configurados (`integrations.aguas.retry-interval-ms`, `integrations.aguas.max-retries`, `CAFE_CONFLICT_RETRY_INTERVAL`). Cada intento queda registrado con hora, código y mensaje de Café (tabla `integration_attempts`).

Cuando una salida con 409 se queda sin fecha, el backend escribe en el log `Café: no more automatic retries scheduled for control ...` y no vuelve a intentar: el control queda en `AGUAS_ERROR` con el último mensaje de Café en Integraciones, y hay que resolverlo a mano. El reintento manual de Integraciones funciona aunque los automáticos se hayan terminado, pero solo si el control sigue en `AGUAS_ERROR` y ese envío es el último del control (una corrección genera uno nuevo); si no, responde que no hay nada para reintentar. Si el backend se reinicia, la línea del log puede repetirse una vez.

---

## Crear control

```
POST /stock-controls
Authorization: Bearer <token>
```

Crea un nuevo control de salida (`EXIT`) o entrada (`ENTRY`).

### Request body

```json
{
  "type": "EXIT",
  "branchId": "uuid-de-la-sucursal",
  "routeId": "uuid-del-reparto",
  "controllerId": "uuid-del-controlador",
  "controlDate": "2026-06-25",
  "truckOrdered": true,
  "observations": "Sin novedades",
  "items": [
    {
      "productId": "uuid-del-producto",
      "totalQuantity": 10,
      "fullQuantity": 8,
      "exchangeQuantity": 2,
      "observations": "Observación opcional"
    }
  ]
}
```

| Campo          | Tipo    | Requerido | Default    | Descripción                                              |
|----------------|---------|-----------|------------|----------------------------------------------------------|
| `type`         | string  | Sí        | —          | `EXIT` (salida) o `ENTRY` (entrada)                      |
| `branchId`     | UUID    | Sí        | —          | ID de la sucursal                                        |
| `routeId`      | UUID    | Sí        | —          | ID del reparto                                           |
| `controllerId` | UUID    | No        | —          | ID del usuario controlador                               |
| `controlDate`  | date    | No        | Ver nota   | Fecha del control (`YYYY-MM-DD`)                         |
| `truckOrdered` | boolean | No        | `true`     | Si el camión está ordenado                               |
| `observations` | string  | No        | —          | Observaciones generales (máx. 500 caracteres)            |
| `items`        | array   | Sí        | —          | Al menos un producto (ver tabla de items)                |

> **Nota sobre `controlDate`:**
> - Si no se envía y el tipo es `EXIT` → en un reparto de agua se asigna el **día siguiente** (salteando domingos); en un reparto de café, el **día de hoy**
> - Si no se envía y el tipo es `ENTRY` → se asigna el **día de hoy**
> - Si se envía, se usa la fecha indicada

**Campos de cada item:**

| Campo              | Tipo    | Requerido | Descripción                                    |
|--------------------|---------|-----------|------------------------------------------------|
| `productId`        | UUID    | Sí        | ID del producto                                |
| `totalQuantity`    | integer | Sí        | Cantidad total (≥ 0)                           |
| `fullQuantity`     | integer | Sí        | Cantidad llena (≥ 0). En entradas, para productos con `fullEqualsTotal` el backend guarda el mismo valor que el total (ver [PRODUCTS_MOBILE.md](PRODUCTS_MOBILE.md)) |
| `exchangeQuantity` | integer | Sí        | Cantidad de cambio (≥ 0)                       |
| `observations`     | string  | No        | Observaciones del ítem (máx. 500 caracteres)   |

### Response `201 Created`

```json
{
  "data": {
    "id": "uuid-del-control",
    "type": "EXIT",
    "status": "CONTROLLED",
    "branchId": "uuid-de-la-sucursal",
    "branchName": "Ciudadela",
    "routeId": "uuid-del-reparto",
    "routeCode": "R01",
    "controllerId": "uuid-del-controlador",
    "controlDate": "2026-06-25",
    "truckOrdered": true,
    "observations": "Sin novedades",
    "items": [
      {
        "id": "uuid-del-item",
        "productId": "uuid-del-producto",
        "productCode": "PRD001",
        "productName": "Bidón 20L",
        "productUnit": "UN",
        "totalQuantity": 10,
        "fullQuantity": 8,
        "exchangeQuantity": 2,
        "differenceQuantity": null,
        "observations": "Observación opcional"
      }
    ],
    "confirmedAt": null,
    "createdAt": "2026-06-24T10:30:00",
    "updatedAt": "2026-06-24T10:30:00"
  },
  "message": "Stock control created successfully"
}
```

> `differenceQuantity` siempre viene `null` en controles de salida (`EXIT`). Se calcula en controles de entrada.

---

## Listar controles

```
GET /stock-controls
Authorization: Bearer <token>
```

Devuelve una lista paginada de controles. Todos los filtros son opcionales y se pueden combinar.

### Query params

| Param          | Tipo    | Descripción                                              |
|----------------|---------|----------------------------------------------------------|
| `type`         | string  | Filtrar por tipo: `EXIT` o `ENTRY`                       |
| `status`       | string  | Filtrar por estado (ver tabla de estados)                |
| `routeId`      | UUID    | Filtrar por reparto                                      |
| `controllerId` | UUID    | Filtrar por controlador                                  |
| `from`         | date    | Fecha de control desde (`YYYY-MM-DD`)                    |
| `to`           | date    | Fecha de control hasta (`YYYY-MM-DD`)                    |
| `page`         | integer | Número de página, empieza en `0` (default: `0`)          |
| `size`         | integer | Cantidad de resultados por página (default: `20`)        |
| `sort`         | string  | Ordenamiento (default: `createdAt,desc`)                 |

**Ejemplo — controles pendientes de aprobación para el repartidor:**
```
GET /stock-controls?routeId=uuid-del-reparto&status=PENDING_DRIVER_APPROVAL
```

**Ejemplo — controles de salida de hoy:**
```
GET /stock-controls?type=EXIT&from=2026-06-24&to=2026-06-24
```

### Response `200 OK`

```json
{
  "data": {
    "content": [ /* array de controles */ ],
    "totalElements": 42,
    "totalPages": 3,
    "size": 20,
    "number": 0
  },
  "message": "Stock controls retrieved successfully"
}
```

---

## Obtener control por ID

```
GET /stock-controls/{id}
Authorization: Bearer <token>
```

### Response `200 OK`

Devuelve el mismo objeto que en la respuesta de creación.

### Errores

**`404 Not Found`** — control no encontrado
```json
{
  "status": 404,
  "error": "Not Found",
  "message": "Stock control not found: uuid-del-control"
}
```

---

## Actualizar control

```
PATCH /stock-controls/{id}
Authorization: Bearer <token>
```

Se puede modificar mientras el repartidor no lo aceptó: estados `CONTROLLED`, `PENDING_DRIVER_APPROVAL` o `REJECTED_BY_DRIVER` (todavía no se mandó nada a Aguas). Todos los campos son opcionales — solo se actualizan los que se envíen.

> Si el control estaba `REJECTED_BY_DRIVER`, guardarlo lo **reenvía al repartidor**: vuelve a `PENDING_DRIVER_APPROVAL`, se actualiza `confirmedAt` y se borra `driverRejectionReason`.

> Si se envía `items`, **reemplaza todos los ítems existentes** por los nuevos.

### Request body

```json
{
  "controllerId": "uuid-del-controlador",
  "controlDate": "2026-06-25",
  "truckOrdered": false,
  "observations": "Nueva observación",
  "items": [
    {
      "productId": "uuid-del-producto",
      "totalQuantity": 12,
      "fullQuantity": 10,
      "exchangeQuantity": 2
    }
  ]
}
```

### Response `200 OK`

Devuelve el control actualizado con el mismo formato que la creación.

### Errores

**`409 Conflict`** — control no modificable (el repartidor ya lo aceptó o ya se envió a Aguas)
```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Stock control uuid cannot be modified in status: SENT_TO_AGUAS"
}
```

---

## Rechazar control (repartidor)

```
POST /stock-controls/{id}/reject
Authorization: Bearer <token>
```

Los controles de entrada (`ENTRY`) se crean en `PENDING_DRIVER_APPROVAL`: el repartidor los ve en la app y los acepta (`POST /{id}/approve`, ver [DRIVER_FLOW.md](./DRIVER_FLOW.md)) o los rechaza con este endpoint. Rechazar pasa el control a `REJECTED_BY_DRIVER` y guarda el motivo; **no se envía nada a Aguas**.

Después el controlador lo corrige con [Actualizar control](#actualizar-control): al guardarlo vuelve a `PENDING_DRIVER_APPROVAL` y le aparece de nuevo al repartidor. Recién cuando el repartidor lo acepta se envía a Aguas.

### Request body

```json
{ "reason": "Faltan 2 bidones de 20L" }
```

| Campo    | Tipo   | Requerido | Descripción |
|----------|--------|-----------|-------------|
| `reason` | string | **Sí**    | Motivo del rechazo (máx. 500 caracteres). Se devuelve en `driverRejectionReason` mientras el control siga rechazado y queda en la auditoría |

### Response `200 OK`

Devuelve el control con `status: "REJECTED_BY_DRIVER"` y `driverRejectionReason` cargado.

### Errores

**`400 Bad Request`** — falta `reason` o supera 500 caracteres

**`404 Not Found`** — control no encontrado

**`409 Conflict`** — el control no está en `PENDING_DRIVER_APPROVAL`
```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Stock control uuid must be in status PENDING_DRIVER_APPROVAL but was ACCEPTED_BY_DRIVER"
}
```

### Auditoría

Cada rechazo queda en `GET /audit-logs` con `action: REJECT_STOCK_CONTROL`, el usuario que rechazó y el motivo en `reason`. Las correcciones del controlador quedan como `UPDATE_STOCK_CONTROL` con el antes y el después.

---

## Corregir control (SUPERVISOR)

```
POST /stock-controls/{id}/correct
Authorization: Bearer <token>
```

Permite corregir un control de **entrada (ENTRY)** que ya fue enviado a Aguas, pisando el envío anterior. Pensado para cuando se detecta un error después de que el control ya impactó en Aguas (ej: el chofer cargó mal una cantidad).

**Requiere rol `SUPERVISOR`.** Cualquier otro rol recibe `403 Forbidden`.

Solo aplica a controles `ENTRY` en estado `SENT_TO_AGUAS` o `AGUAS_ERROR`. No está disponible para controles `EXIT` ni para otros estados (por ejemplo, no se puede "corregir" algo que todavía no se envió — para eso está [Actualizar control](#actualizar-control)).

Al confirmarse, la app debe considerar que el reenvío a Aguas es **asíncrono**: el control puede quedar un instante en `SENT_TO_AGUAS` con el `aguasFormulario`/`aguasNroRemito` todavía viejos hasta que el reenvío termine. Si el reenvío falla, el control pasa a `AGUAS_ERROR` (el backend reintenta solo) y puede volver a corregirse.

### Request body

```json
{
  "reason": "El chofer cargó mal la cantidad de cambio del producto PRD001",
  "observations": "Corregido tras reclamo del chofer",
  "truckOrdered": true,
  "items": [
    {
      "productId": "uuid-del-producto",
      "totalQuantity": 12,
      "fullQuantity": 10,
      "exchangeQuantity": 2,
      "observations": "Observación opcional del ítem"
    }
  ]
}
```

| Campo          | Tipo    | Requerido | Descripción                                                        |
|----------------|---------|-----------|---------------------------------------------------------------------|
| `reason`       | string  | **Sí**    | Motivo de la corrección (máx. 500 caracteres). Queda en la auditoría |
| `items`        | array   | **Sí**    | Lista de ítems corregidos, no puede venir vacía. **Reemplaza todos los ítems existentes** (mismo formato que en [Crear control](#crear-control)) |
| `observations` | string  | No        | Observaciones generales del control (máx. 500 caracteres)          |
| `truckOrdered` | boolean | No        | Si el camión está ordenado                                         |

> A diferencia de [Actualizar control](#actualizar-control), no se puede cambiar `controllerId` ni `controlDate` en una corrección.

### Response `200 OK`

Devuelve el control corregido con el mismo formato que la creación (`aguasFormulario`/`aguasNroRemito` se actualizan una vez que el reenvío a Aguas termina).

```json
{
  "data": {
    "id": "uuid-del-control",
    "type": "ENTRY",
    "status": "SENT_TO_AGUAS",
    "observations": "Corregido tras reclamo del chofer",
    "items": [ /* ítems corregidos */ ],
    "aguasFormulario": "R202",
    "aguasNroRemito": 356104,
    "...": "..."
  },
  "message": "Stock control corrected successfully"
}
```

### Errores

**`403 Forbidden`** — el usuario autenticado no tiene rol `SUPERVISOR`
```json
{
  "status": 403,
  "error": "Forbidden",
  "message": "Only users with role SUPERVISOR can correct a stock control"
}
```

**`404 Not Found`** — control no encontrado (se verifica solo si el usuario es SUPERVISOR)
```json
{ "status": 404, "error": "Not Found", "message": "Stock control not found: uuid-del-control" }
```

**`409 Conflict`** — el control no es corregible: es `EXIT`, o su estado no es `SENT_TO_AGUAS`/`AGUAS_ERROR`
```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Stock control uuid cannot be corrected in status: PENDING_DRIVER_APPROVAL"
}
```

**`400 Bad Request`** — falta `reason`, o `items` viene vacío/ausente
```json
{ "status": 400, "error": "Bad Request", "message": "Reason is required" }
```

### Auditoría

Cada corrección queda registrada en `GET /audit` (ver [AUTH.md](./AUTH.md) o el módulo de auditoría) con:
- `action`: `CORRECT_STOCK_CONTROL`
- `username` y `userRole` del supervisor que corrigió
- `reason`: el motivo enviado en el request
- `oldValue`/`newValue`: snapshot completo del control antes y después de la corrección, para poder comparar qué cambió

---

## Ver remito en PDF

Solo disponible para controles de **salida (EXIT)** que ya fueron enviados a Aguas (necesitan tener `aguasFormulario` y `aguasNroRemito` cargados — ver [Referencia de campos](#referencia-de-campos)). Muestra el número de formulario, número de remito y el detalle de productos cargados.

Dos formas de pedirlo:

### Por ID del control

```
GET /stock-controls/{id}/remito
Authorization: Bearer <token>
```

### Por reparto y fecha

```
GET /stock-controls/remito?routeId={routeId}&date=2026-06-25
Authorization: Bearer <token>
```

Busca el control de salida (no cancelado) de ese reparto en esa fecha — como solo puede existir uno por reparto/fecha (regla de duplicados), la búsqueda es siempre unívoca.

### Response `200 OK`

Devuelve el archivo directo, no JSON:
```
Content-Type: application/pdf
Content-Disposition: inline; filename="remito-<id>.pdf"
```

El navegador lo abre directo (se puede ver o guardar desde ahí). El PDF incluye: formulario, número de remito, reparto, sucursal, fecha, controlador, observaciones, y la tabla de productos (código, nombre, total, llenos, cambio).

### Errores

**`404 Not Found`** — no existe el control (por ID), o no hay control de salida para ese reparto/fecha
```json
{ "status": 404, "error": "Not Found", "message": "No EXIT control found for route <routeId> on 2026-06-25" }
```

**`409 Conflict`** — el control existe pero todavía no tiene remito
```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Remito not available for stock control <id>: the control has no remito number yet"
}
```
> Pasa si el control es de tipo `ENTRY` (los remitos son solo de salidas), o si la salida todavía no se envió/confirmó con Aguas o con Café.

### Cantidades en el remito

La columna **Total** muestra los productos por bulto (`packQuantity` > 1) en bultos: 12 unidades con bulto de 6 salen como `2`. Si la cantidad no completa bultos enteros, sale en unidades con una `u` (`15 u`) para que no se lea como bultos. Los productos por unidad no cambian. Solo cambia lo impreso; las cantidades se siguen guardando en unidades.

### Remito de feriado

Si la **fecha del control** (`controlDate`, el día de reparto) está cargada como feriado (`/holidays`), el remito sale sin los datos de la empresa: sin razón social, dirección, teléfono, CUIT, IIBB, condición de IVA ni "Cód. 91 · Comprobante R". El título es `REMITO` y mantiene el Formulario y el Nº de Remito de Aguas. El control se manda a Aguas igual que cualquier otro día.

El calendario se consulta cada vez que se genera el PDF: si se agrega o se borra un feriado, cambia también la reimpresión de remitos ya impresos. Aplica a los dos endpoints de arriba y al lote de abajo, así que la app recibe el mismo remito sin cambios.

### Varios remitos en un PDF

```
POST /stock-controls/remitos
Authorization: Bearer <token>
Content-Type: application/json

{ "ids": ["<controlId>", "<controlId>"] }
```

Devuelve un solo `application/pdf` con un remito por hoja, en el orden pedido (ids repetidos se imprimen una vez). Entre 1 y 100 ids; fuera de eso, `400`. Si alguno no existe o no tiene remito, `409` y no se genera nada; el mensaje lista todos los que fallaron:

```json
{ "status": 409, "message": "Some remitos are not available: route 22: the control has no remito number yet; control <id>: not found" }
```

### Marcar varios como impresos

```
POST /stock-controls/remitos/printed
{ "ids": ["<controlId>", "<controlId>"] }
```

Mismas reglas que el anterior; marca todos en una sola transacción o ninguno. Responde `200` con la lista de controles actualizados.

---

## Feriados

```
GET    /holidays?from=2026-11-01      # cualquier usuario logueado; sin from, desde el 1° del mes actual
POST   /holidays                      # solo ADMIN — { "date": "2026-11-23", "description": "Soberanía Nacional" }
DELETE /holidays/{id}                 # solo ADMIN
```

- Valen para todas las sucursales. Se puede cargar hoy o una fecha pasada (feriado imprevisto).
- Una fecha que ya es feriado → `409`. Un id que no existe → `404`. Otros roles en `POST`/`DELETE` → `403`.
- `GET` devuelve `[{ "id", "date", "description" }]` ordenado por fecha.

---

## Pronóstico de carga (CLARKISTA)

```
GET /load-forecast?routeNumber=179
Authorization: Bearer <token>
```

Para el clarkista que carga los camiones: qué suele llevar el reparto el **próximo día de reparto**.

- **Día de carga** (`loadDate`): mañana, o el lunes si mañana es domingo (la misma fecha que toma una salida creada hoy). Lo calcula el servidor en hora de Argentina.
- **Días de referencia**: los 4 mismos días de la semana anteriores al día de carga (ej. para el martes 17/11: 10/11, 03/11, 27/10 y 20/10).
- **Cantidad por producto**: promedio del `totalQuantity` de los controles de **salida** no cancelados del reparto en esos días. Se divide por la cantidad de controles encontrados (si hubo 2 de 4, por 2), un producto que falta en un control cuenta como 0, y se redondea al entero (2,5 → 3). Los productos que dan 0 no se devuelven.
- **Salidas sin carga**: un control de salida con todos los productos en 0 ("Sale sin carga": el camión sale vacío de planta y vuelve con carga) no cuenta como carga de referencia. No entra en el promedio (ni suma ceros ni cuenta en el divisor) y su fecha no aparece en `basedOnDates`. Si era el único control de referencia, la respuesta viene sin datos.
- El reparto se busca por número entre los repartos **activos de la sucursal** del clarkista ("Rto 179" para 179). Un ADMIN busca en todas las sucursales.

Respuesta `200`:

```json
{
  "success": true,
  "message": "Load forecast retrieved successfully",
  "data": {
    "routeCode": "Rto 179",
    "loadDate": "2026-11-17",
    "basedOnDates": ["2026-10-20", "2026-10-27", "2026-11-03", "2026-11-10"],
    "items": [{ "productCode": "B20", "productName": "Bidón 20 L", "quantity": 120 }]
  }
}
```

- Sin controles de referencia: `basedOnDates` e `items` vacíos (la app muestra "No hay datos").
- `404`: no hay un único reparto activo con ese número (en la sucursal, o en todas para un ADMIN).
- `400`: falta `routeNumber` o no es un entero positivo.
- `403`: cualquier rol que no sea `CLARKISTA` o `ADMIN`.

---

## Referencia de campos

### Estados del control (`status`)

| Estado                   | Descripción                                              |
|--------------------------|----------------------------------------------------------|
| `CONTROLLED`             | Salida recién creada, antes de enviarse a Aguas          |
| `PENDING_DRIVER_APPROVAL`| Entrada esperando la conformidad del repartidor          |
| `ACCEPTED_BY_DRIVER`     | Aprobado por el repartidor                               |
| `REJECTED_BY_DRIVER`     | Entrada rechazada por el repartidor, a corregir          |
| `WITH_DIFFERENCES`       | Aprobado con diferencias registradas                     |
| `SENT_TO_AGUAS`          | Enviado al sistema Aguas                                 |
| `AGUAS_ERROR`            | Error al enviar a Aguas                                  |
| `CANCELLED`              | Cancelado                                                |

### Flujo de estados

```
Salida (EXIT):
CONTROLLED ─► SENT_TO_AGUAS | AGUAS_ERROR        (se envía a Aguas al crearse)

Entrada (ENTRY):
PENDING_DRIVER_APPROVAL  (al crearse)
    ├─► ACCEPTED_BY_DRIVER ─► SENT_TO_AGUAS | AGUAS_ERROR   (POST /approve)
    └─► REJECTED_BY_DRIVER                                   (POST /reject, con motivo)
            └─► PENDING_DRIVER_APPROVAL                      (PATCH: el controlador corrige y reenvía)
```

> Mientras el control está `PENDING_DRIVER_APPROVAL` o `REJECTED_BY_DRIVER` vive solo en Loop: el controlador puede modificarlo (`PATCH`) y nada se manda a Aguas hasta que el repartidor lo acepta.

> Para controles `ENTRY`, una vez en `SENT_TO_AGUAS` o `AGUAS_ERROR`, un `SUPERVISOR` puede volver a corregirlos con `POST /{id}/correct` (ver [Corregir control](#corregir-control-supervisor)). El control permanece en `SENT_TO_AGUAS` (o pasa a `AGUAS_ERROR` si el reenvío falla), no hay un estado nuevo — solo se actualizan sus datos y se reenvía a Aguas.

### Campos de la respuesta del control

| Campo          | Tipo      | Descripción                                         |
|----------------|-----------|-----------------------------------------------------|
| `id`           | UUID      | ID del control                                      |
| `type`         | string    | `EXIT` o `ENTRY`                                    |
| `status`       | string    | Estado actual (ver tabla de estados)                |
| `branchId`     | UUID      | ID de la sucursal                                   |
| `branchName`   | string    | Nombre de la sucursal                               |
| `routeId`      | UUID      | ID del reparto                                      |
| `routeCode`    | string    | Código del reparto                                  |
| `business`     | string    | `WATER` o `COFFEE`, el negocio del reparto (solo lectura) |
| `controllerId` | UUID      | ID del controlador (puede ser `null`)               |
| `driverRejectionReason` | string | Motivo del rechazo del repartidor; solo mientras está `REJECTED_BY_DRIVER` |
| `controlDate`  | date      | Fecha del control                                   |
| `truckOrdered` | boolean   | Si el camión está ordenado                          |
| `observations` | string    | Observaciones generales (puede ser `null`)          |
| `items`        | array     | Productos del control (ver tabla de items)          |
| `confirmedAt`  | datetime  | Fecha y hora de confirmación (null hasta confirmar) |
| `createdAt`    | datetime  | Fecha de creación                                   |
| `updatedAt`    | datetime  | Última actualización                                |

### Campos de cada item en la respuesta

| Campo                | Tipo    | Descripción                                          |
|----------------------|---------|------------------------------------------------------|
| `id`                 | UUID    | ID del ítem                                          |
| `productId`          | UUID    | ID del producto                                      |
| `productCode`        | string  | Código del producto                                  |
| `productName`        | string  | Nombre del producto                                  |
| `productUnit`        | string  | Unidad de medida                                     |
| `totalQuantity`      | integer | Cantidad total                                       |
| `fullQuantity`       | integer | Cantidad llena                                       |
| `exchangeQuantity`   | integer | Cantidad de cambio                                   |
| `differenceQuantity` | integer | Diferencia calculada (`null` en controles de salida) |
| `observations`       | string  | Observaciones del ítem (puede ser `null`)            |
