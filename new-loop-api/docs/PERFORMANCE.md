# Desempeño de los controladores

Métricas por usuario para el gerente de planta: controles de stock (rechazos del repartidor, ediciones, correcciones) y carga de dispensers (duración de la carga, tiempo entre camiones). Spec: `specs/001-operational-metrics/spec.md`.

Los datos salen de dos lugares que **no se borran nunca**:
- **Controles de stock**: la tabla `operation_events`, donde cada envío, edición, rechazo, aprobación y corrección queda registrado en el momento. La historia anterior se importa una sola vez desde la auditoría (ver [Importar la historia](#3-importar-la-historia)).
- **Dispensers**: la tabla `dispenser_movements`, más la duración de la carga que manda la app (`loadDurationSeconds`, ver `DISPENSERS.md`).

---

## Quién ve qué

| Rol          | Ve                                                                 |
|--------------|--------------------------------------------------------------------|
| `ADMIN`      | Todas las sucursales, o la que filtre con `branchId`               |
| `SUPERVISOR` | Solo su sucursal (se ignora el `branchId` que mande)               |
| Otros roles  | Nada: responde `403`                                               |

- Un supervisor **sin sucursal asignada** recibe `403` con un mensaje que lo explica: hay que asignarle una.
- Los movimientos de dispensers cuyo reparto no se pudo identificar (sin sucursal) solo los ve un admin sin filtro de sucursal.

---

## Reglas de negocio

- **Control mal hecho**: un control que el repartidor rechazó al menos una vez, que se editó después de enviarlo o que un supervisor corrigió. Se cuenta **una vez**, el día en que se envió, sin importar cuántas veces pasó. Los errores se miden por cantidad de veces, no por ítems ni unidades.
- **Tasa de error**: controles mal hechos ÷ controles enviados.
- **Aprobado al primer intento**: control de entrada que el repartidor aprobó sin rechazarlo antes.
- **Tiempo de respuesta del repartidor**: desde que el control le llegó (al crearlo, o al reenviarlo después de un rechazo) hasta que lo aprobó o lo rechazó.
- **Duración de la carga**: la mide la app, desde el primer serial escaneado hasta que el envío sale bien. Más de 30 minutos es una **carga lenta** (lo normal son 10 a 15).
- **Tiempo entre camiones**: entre un movimiento y el siguiente del mismo usuario, el mismo día. Un hueco de **60 minutos o más es una pausa**: no entra en el promedio ni en la mediana, se cuenta aparte.
- **Correcciones de un movimiento**: cuentan como un solo movimiento, en la hora y para el usuario del movimiento original. No cuentan como cancelación.
- **Fechas**: todo en hora de Argentina. La semana por defecto va de lunes a domingo.

---

## 1. Resumen

```
GET /performance/summary
Authorization: Bearer <token>
```

### Query params

| Param          | Tipo | Requerido | Default            | Descripción                                                         |
|----------------|------|-----------|--------------------|---------------------------------------------------------------------|
| `from`         | date | No        | lunes de esta semana   | Desde (`YYYY-MM-DD`)                                            |
| `to`           | date | No        | domingo de esta semana | Hasta (`YYYY-MM-DD`), incluido                                  |
| `branchId`     | UUID | No        | todas              | Solo admins: filtra por sucursal                                    |
| `userId`       | UUID | No        | todos              | Filtra por usuario responsable (el controlador)                    |
| `controlType`  | string | No      | ambos              | `EXIT` o `ENTRY`: filtra solo las métricas de controles            |
| `movementType` | string | No      | ambos              | `LOAD` o `UNLOAD`: filtra solo las métricas de dispensers          |

El rango máximo es de **92 días**. Si `to` es anterior a `from` o el rango es más largo, responde `400`.

### Response `200 OK`

```json
{
  "data": {
    "from": "2026-10-26",
    "to": "2026-11-01",
    "users": [
      {
        "userId": "uuid-del-controlador",
        "username": "jperez",
        "controls": {
          "exitsSubmitted": 12,
          "entriesSubmitted": 11,
          "edits": 3,
          "resubmissions": 2,
          "rejectionRounds": 2,
          "firstPassAcceptancePercent": 81.8,
          "avgDriverResponseMinutes": 6.5,
          "corrections": 1,
          "faultyControls": 3,
          "rejectedControls": 2,
          "editedControls": 2,
          "correctedControls": 1,
          "errorPercent": 13.0,
          "controlsWithIntegrationErrors": 0
        },
        "dispensers": {
          "loads": 20,
          "unloads": 18,
          "serials": 412,
          "excludedUnregistered": 3,
          "excludedUnavailableInOdoo": 1,
          "avgLoadMinutes": 12.4,
          "medianLoadMinutes": 11.0,
          "slowLoads": 1,
          "avgGapMinutes": 9.8,
          "medianGapMinutes": 8.5,
          "pauses": 2,
          "cancellations": 1,
          "movementsWithIntegrationErrors": 0
        }
      }
    ],
    "coverage": [
      {
        "branchId": "uuid-de-la-sucursal",
        "branchName": "Ciudadela",
        "controlDate": "2026-10-27",
        "expectedEntries": 45,
        "missingEntries": 1,
        "missingRoutes": ["Rto 112"]
      }
    ],
    "topReasons": [
      { "kind": "REJECTION", "reason": "Faltan bidones", "userId": "uuid-del-repartidor", "username": "chofer1", "count": 4 }
    ]
  },
  "message": "Performance metrics retrieved successfully"
}
```

### Campos de `users[]`

Un elemento por usuario con actividad en el rango. La actividad sin usuario conocido (registros viejos) va junta bajo `"username": "Sin usuario"` y `userId: null`.

**Duraciones en minutos y porcentajes de 0 a 100, redondeados a un decimal.** Un promedio, mediana o porcentaje es `null` cuando no hay datos para calcularlo (por ejemplo, un usuario que solo cargó dispensers tiene `errorPercent: null`). Los contadores sin actividad son `0`.

| Campo (`controls`)               | Qué es                                                               |
|----------------------------------|----------------------------------------------------------------------|
| `exitsSubmitted`                 | Controles de salida enviados                                         |
| `entriesSubmitted`               | Controles de entrada enviados                                        |
| `edits`                          | Veces que se editó un control después de enviarlo                    |
| `resubmissions`                  | De esas ediciones, cuántas fueron para reenviar un control rechazado |
| `rejectionRounds`                | Rechazos del repartidor (cada rechazo cuenta)                        |
| `firstPassAcceptancePercent`     | % de controles aprobados al primer intento. `null` sin aprobaciones  |
| `avgDriverResponseMinutes`       | Tiempo de respuesta promedio del repartidor. `null` sin respuestas   |
| `corrections`                    | Correcciones de un supervisor después de mandar a Aguas              |
| `faultyControls`                 | Controles mal hechos (ver reglas)                                    |
| `rejectedControls`               | De los mal hechos, cuántos rechazó el repartidor al menos una vez    |
| `editedControls`                 | De los mal hechos, cuántos se editaron después de enviarlos          |
| `correctedControls`              | De los mal hechos, cuántos corrigió un supervisor                    |
| `errorPercent`                   | Tasa de error. `null` sin controles enviados                         |
| `controlsWithIntegrationErrors`  | Controles que fallaron al menos una vez al mandarse a Aguas          |

| Campo (`dispensers`)             | Qué es                                                                 |
|----------------------------------|------------------------------------------------------------------------|
| `loads` / `unloads`              | Cargas y descargas (las canceladas no cuentan)                         |
| `serials`                        | Series escaneadas                                                      |
| `excludedUnregistered`           | Series de descargas excluidas por no estar registradas en jMobile      |
| `excludedUnavailableInOdoo`      | Series de cargas excluidas por no estar disponibles en Odoo            |
| `avgLoadMinutes` / `medianLoadMinutes` | Duración de la carga. `null` si la app no mandó ninguna duración |
| `slowLoads`                      | Cargas de más de 30 minutos                                            |
| `avgGapMinutes` / `medianGapMinutes` | Tiempo entre camiones sin contar pausas. `null` si ningún día tuvo dos movimientos, o si todos los huecos fueron pausas |
| `pauses`                         | Huecos de 60 minutos o más                                             |
| `cancellations`                  | Movimientos anulados (las correcciones no cuentan)                     |
| `movementsWithIntegrationErrors` | Movimientos que fallaron al menos una vez al mandarse a Aguas u Odoo   |

### `coverage[]`: repartos que volvieron sin control de entrada

Un elemento por sucursal y fecha. Cada control de salida de un reparto con fecha D espera un control de entrada de ese reparto con fecha D (todo camión que sale, vuelve). Solo se cuentan fechas que **ya terminaron**: lo de hoy no aparece porque los camiones pueden seguir en la calle.

| Campo             | Qué es                                                    |
|-------------------|-----------------------------------------------------------|
| `controlDate`     | Fecha del control                                         |
| `expectedEntries` | Repartos que salieron para esa fecha                      |
| `missingEntries`  | De esos, cuántos no tienen control de entrada            |
| `missingRoutes`   | Códigos de los repartos que faltan                        |

### `topReasons[]`

Los motivos de rechazo (`REJECTION`) y de corrección (`CORRECTION`) más frecuentes, hasta 50, por **quien los escribió** (el repartidor o el supervisor). Se agrupan sin importar mayúsculas ni espacios de más.

---

## 2. Tendencia de un usuario

```
GET /performance/users/{userId}
Authorization: Bearer <token>
```

Mismos query params que el resumen, salvo `userId` (va en la ruta).

### Response `200 OK`

```json
{
  "data": {
    "userId": "uuid-del-controlador",
    "username": "jperez",
    "from": "2026-10-26",
    "to": "2026-11-01",
    "days": [
      { "date": "2026-10-26", "controls": { "...": "igual que en el resumen" }, "dispensers": { "...": "igual que en el resumen" } }
    ],
    "reasons": [
      { "kind": "REJECTION", "reason": "Faltan bidones", "userId": "uuid-del-controlador", "username": "jperez", "count": 3 }
    ]
  },
  "message": "User performance trend retrieved successfully"
}
```

- `days` tiene **todos** los días del rango, en orden, con ceros los días sin actividad.
- `reasons` son los motivos de rechazo y corrección de los controles de ese usuario.

---

## 3. Importar la historia

```
POST /performance/import
Authorization: Bearer <token>
```

**Solo `ADMIN`.** Se corre **una vez**, el mismo día que se despliega la versión que empieza a registrar eventos: la auditoría se borra a los 365 días y cada día de demora pierde un día de historia.

- Toma los controles de stock de la auditoría hasta el momento en que empezó el registro en vivo, así nada se cuenta dos veces.
- Se puede volver a correr sin duplicar nada: lo que ya se importó queda como está.
- Las entradas que no se pueden leer se saltean y se informan.
- La historia importada no tiene errores de integración (no se registraban) ni duración de cargas (no se medía).
- Puede tardar varios minutos: es un solo pedido que no devuelve nada hasta terminar. Si hay un proxy delante con timeout corto, correrlo directo contra el backend (puerto 8095).

### Response `200 OK`

```json
{
  "data": {
    "cutoff": "2026-10-29T08:12:44",
    "controls": 5120,
    "imported": 18433,
    "importedBefore": 0,
    "skipped": 2,
    "skippedByReason": { "MISSING_FIELDS": 2 }
  },
  "message": "Audit history imported successfully"
}
```

| Campo             | Qué es                                                                  |
|-------------------|-------------------------------------------------------------------------|
| `cutoff`          | Hasta cuándo se importó: el primer evento registrado en vivo            |
| `controls`        | Controles con historia en la auditoría                                  |
| `imported`        | Eventos importados en esta corrida                                      |
| `importedBefore`  | Eventos que ya se habían importado en una corrida anterior              |
| `skipped`         | Entradas de la auditoría que no se pudieron leer                        |
| `skippedByReason` | `UNREADABLE_JSON` (el dato guardado está roto) o `MISSING_FIELDS` (le falta el tipo, la sucursal o el reparto) |

## 4. Estadísticas de repartos

```
GET /performance/routes?from=2026-11-02&to=2026-11-08&branchId=...
```

Mismas reglas de acceso y de rango que el resumen: ADMIN (todas las sucursales o la que elija),
SUPERVISOR (solo la suya), máximo 92 días, por defecto la semana actual. Spec 006.

### Definiciones

- **Llegada**: control de ENTRADA no cancelado. La hora es la de creación del control (no la del portón).
- **Estadía**: desde la llegada hasta la creación de la SALIDA del mismo reparto hecha ese mismo día
  (para los 7 días siguientes, por el domingo y los feriados). Si la salida se hizo otro día no hay
  estadía (`withoutStay`); si se creó antes de la llegada es `inconsistent`. Ninguna de las dos entra en
  el promedio.
- **Salida de la mañana**: salida creada el mismo día de su fecha de control (o después), en vez del día
  anterior.
- **Rechazo**: cada vez que el chofer rechaza un control de entrada; cuenta en la fecha del evento y
  usa el código de reparto que tenía en ese momento. `rate` = controles rechazados / llegadas del
  reparto en el rango (`null` si no tuvo llegadas). Si un reparto cambió de código dentro del rango, aparece en dos
  filas (una por código) y cada una se divide por todas las llegadas del reparto. `routeCode` es `null`
  en rechazos viejos que no guardaron el reparto; el panel los muestra como "Sin reparto".

### Response `200 OK` (`data`)

| Campo                 | Qué es                                                                 |
|-----------------------|------------------------------------------------------------------------|
| `stay`                | `avgSeconds`, `medianSeconds`, `stays`, `withoutStay`, `inconsistent`   |
| `stayByBranch[]`      | Promedio de estadía y cantidad por sucursal                            |
| `stayByRoute[]`       | Promedio por reparto, de la estadía más larga a la más corta           |
| `arrivalsByHour[24]`  | Llegadas por hora (0–23). Si `from == to`, `routes[]` trae qué repartos llegaron |
| `arrivalsByDay[]`     | Por fecha: `total` y `branches[]` con la cantidad por sucursal (ceros incluidos) |
| `exitsByDay[]`        | Por fecha: `morning`, `dayBefore` y `morningRoutes[]`                  |
| `morningExitsByRoute[]` | Repartos con salidas de la mañana, de más a menos                    |
| `rejectionsByRoute[]` | `rejections`, `rejectedControls`, `arrivals`, `rate` y hasta 3 `reasons[]` |

Promedios, medianas y tasas sin datos vuelven `null`, nunca `0`.

## 5. Llegadas del rango (para exportar)

```
GET /performance/routes/arrivals?from=2026-12-01&to=2026-12-31&branchId=...
```

Una fila por **llegada** (control de ENTRADA no cancelado) con fecha de control en el rango. Sirve para
exportar un mes entero y ver, por ejemplo, quién llegó después de las 19:00; el archivo lo arma el panel.
`GET /performance/routes` solo trae los repartos de cada hora cuando el rango es de un día. Spec 010.

Mismas reglas de acceso y de rango que el resumen: ADMIN (todas las sucursales o la que elija),
SUPERVISOR (solo la suya), otros roles `403`, máximo 92 días, por defecto la semana actual.

### Response `200 OK` (`data`)

```json
{
  "from": "2026-12-01",
  "to": "2026-12-31",
  "arrivals": [
    { "date": "2026-12-01", "routeCode": "Rto 2",  "branchName": "Ciudadela", "arrivedAt": "17:42:10" },
    { "date": "2026-12-01", "routeCode": "Rto 10", "branchName": "Ciudadela", "arrivedAt": "19:20:03" },
    { "date": "2026-12-02", "routeCode": "Rto 2",  "branchName": "Ciudadela", "arrivedAt": "18:01:55" }
  ]
}
```

| Campo        | Qué es                                                                              |
|--------------|-------------------------------------------------------------------------------------|
| `date`       | Fecha de control de la entrada (`yyyy-MM-dd`)                                       |
| `routeCode`  | Código actual del reparto                                                           |
| `branchName` | Sucursal del control                                                                |
| `arrivedAt`  | Hora de creación del control (`HH:mm:ss`, hora de Argentina); no es la hora del portón |

- **Orden**: por fecha, después por reparto y después por hora. Los repartos van por el número de su
  código (`Rto 2` antes que `Rto 10`); los que no tienen número van al final, alfabéticamente.
- Sin llegadas, `arrivals` viene vacío.
- Si una entrada se cargó un día posterior a su fecha de control, figura en su fecha de control con la
  hora en que se cargó.

## 6. Carga vs descarga

```
GET /performance/load-balance?from=2026-12-01&to=2026-12-31&branchId=...
```

Por reparto, día y producto: cuánto se cargó y cuánto volvió lleno (sin vender), para ver qué repartos
llevan de más y cuánto. Mismas reglas de acceso y de rango que el punto anterior. Spec 010.

### Reglas

- Solo entran los viajes (reparto + fecha de control) que tienen **las dos cosas**: una SALIDA no
  cancelada y una ENTRADA no cancelada con la misma fecha de control. Si falta una, el viaje no aparece.
- `loaded` = `totalQuantity` del producto en la salida. `returnedFull` = `fullQuantity` del producto en
  la entrada. Los recambios y los vacíos no entran.
- Un producto que está en un solo control viene con `0` del otro lado. Una entrada con todo en cero
  ("Vino sin carga"; o sin ningún ítem) cuenta: el viaje aparece con `returnedFull: 0`.
- Los productos marcados con `fullEqualsTotal` (pallets, racks, carros, cajones) **entran** como cualquier
  otro producto, pero siempre con `alwaysReturns: true` (desde 2026-12-18; antes se omitían).
- No vienen las filas con `loaded = 0` y `returnedFull = 0`.
- Las cantidades están en las unidades que guarda el control (no se convierten a bultos).

### Cambio 2026-12-18: datos extra por producto y por viaje

Pedido del cliente (IVESS): ver las cantidades por producto como las muestra la app, quién controló, si se
pidió camión, los productos descartables, y no contar los productos que siempre vuelven. Es aditivo: los
campos de antes no cambian.

- `productOrder`: orden del producto en la app (`displayOrder`). `productType`: `RETORNABLE` o `DESCARTABLE`
  (los descartables vienen como cualquier otro producto).
- `alwaysReturns`: `true` si el producto es equipo (`fullEqualsTotal`) o su código está en la lista de productos que salen y vuelven
  (cajones, canastas, pallets, racks, carros). Esas filas **no se sacan**: vienen marcadas y el cliente decide
  si las cuenta (su balance siempre da 100 %). La lista es la propiedad
  `loop.analytics.load-balance.always-return-codes` (por defecto `3,C,N1,N,ZC,ZR,PM`; se ignoran espacios y
  mayúsculas; cambiarla requiere reiniciar). No es una columna de producto a propósito: no hay migración.
- `exitControllerName` / `entryControllerName`: nombre del usuario que hizo el control de SALIDA / ENTRADA del
  viaje; `null` si ese control no tiene controlador registrado.
- `exitTruckOrdered` / `entryTruckOrdered`: si el camión estaba pedido en el control de SALIDA / ENTRADA;
  `null` si ese control no existe (como solo entran viajes completos, hoy siempre vienen con valor).
- **Orden de despliegue:** el panel actual suma todas las filas; desplegar primero el panel nuevo (funciona con el backend viejo) o los dos juntos, nunca el backend solo.
- Los cuatro campos del viaje se repiten en todas las filas de productos del mismo viaje.

### Response `200 OK` (`data`)

```json
{
  "from": "2026-12-01",
  "to": "2026-12-31",
  "rows": [
    { "date": "2026-12-01", "routeCode": "Rto 2", "branchName": "Ciudadela",
      "productCode": "B20", "productName": "Bidón 20 L", "loaded": 120, "returnedFull": 18,
      "productOrder": 1, "productType": "RETORNABLE", "alwaysReturns": false,
      "exitControllerName": "Ana Pérez", "entryControllerName": "Beto Gómez",
      "exitTruckOrdered": true, "entryTruckOrdered": true },
    { "date": "2026-12-01", "routeCode": "Rto 2", "branchName": "Ciudadela",
      "productCode": "C", "productName": "Canasta de soda", "loaded": 60, "returnedFull": 60,
      "productOrder": 7, "productType": "RETORNABLE", "alwaysReturns": true,
      "exitControllerName": "Ana Pérez", "entryControllerName": "Beto Gómez",
      "exitTruckOrdered": true, "entryTruckOrdered": true }
  ]
}
```

- **Orden**: por fecha, por reparto (mismo criterio numérico que las llegadas) y por producto (su
  `displayOrder` y después el nombre).
- Sin datos, `rows` viene vacío.
