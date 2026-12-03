# Trade Desk — la mesa de trading del móvil

Port del escritorio **Trade Desk** (Python/PySide6, `C:\Users\JoseV\Desktop\trade-desk`) a
la app, en el paquete `com.defitracker.app.tradedesk`. Mueve **dinero real**: se abre desde
el ítem `Trading Zone` de la barra inferior y arranca siempre en **DRY-RUN**.

Las reglas duras están en `AGENTS.md` §"Trade Desk". Este doc explica el porqué, el mapa de
archivos, los flujos y cómo verificarlo. Si algo aquí y `AGENTS.md` se contradicen, manda
`AGENTS.md` y este doc se corrige en el mismo cambio.

Los comentarios `(V) …` del código de `tradedesk/` dicen de dónde sale cada regla: el
escritorio (con el nombre del archivo `.py`) o una sección de este doc.

---

## 1. Qué hace y qué no

| Hace | No hace |
|---|---|
| Lee saldos, posiciones, órdenes abiertas e historial de MEXC, Bitunix y BingX | No opera al contado: solo futuros USDⓈ-M (USDT) |
| Abre (mercado/límite), cierra (una, marcadas, todas), reverse y lote | No gestiona cuentas ni transferencias entre billeteras |
| Gestiona TP/SL, break-even, margen, cancelar y modificar órdenes | No copia operaciones ni sigue a otros traders |
| Importa `config.json` / `operaciones.json` del PC y exporta CSV | No sincroniza con el escritorio en vivo (solo import de archivos) |
| Deja rastro en `trades.log` y archivo local de operaciones | No toca la base Room ni el chart |

Los **cuatro pares de datos del chart** (Binance, MEXC, Bitunix, BingX spot/futuros públicos)
son otra cosa: eso vive en `docs/DATA_SOURCES.md`. Aquí solo se usan las **APIs privadas**
con claves del usuario.

---

## 2. Mapa de archivos

`app/src/main/java/com/defitracker/app/tradedesk/`

### `domain/` — reglas puras (sin Android, testeables en JVM)

| Archivo | Responsabilidad |
|---|---|
| `TradeBrokers.kt` | Los tres ids (`mexc`, `bitunix`, `bingx`) y su título visible desde `core/Brokers.kt` |
| `TradeSymbols.kt` | Símbolo canónico (`BTCUSDT`) y la forma de cada broker (`BTC_USDT`, `BTC-USDT`) |
| `TradeFormat.kt` | Formatos de la mesa (precio, cantidad, PnL, USDT) |
| `TradeNumbers.kt` | Redondeos y tolerancias numéricas |
| `TradeForms.kt` | Formulario de la tarjeta: validación, nocional, volumen de cierre |
| `TradeMarginModes.kt` | El modo de margen de la UI y la forma exacta de cada broker (`openType`, `ISOLATION`/`CROSS`, `ISOLATED`/`CROSSED`) |
| `QuickOrderForms.kt` | Una orden rápida por broker: símbolo, lado, margen y apalancamiento compartidos |
| `TradeSizing.kt` | Tamaño → contratos/monedas según el paso del contrato |
| `TradePairs.kt` | Filtro del buscador de pares |
| `TradePnl.kt` | Neto = PnL − fee |
| `TradeTpsl.kt` | Plan de TP/SL, cruce del bug 9, precio de break-even |
| `TradeOperations.kt` | Agrupa órdenes del broker en una fila por operación |
| `TradeCalendar.kt` | Días, semanas, métricas del mes y `curve()` (curva acumulada) |
| `TradeCurve.kt` | Geometría pura de la curva (`monthCurve`) → `Canvas` |
| `TradeDates.kt` | Fechas locales y textos de fecha |
| `TradeRateGate.kt` | Ritmo de escrituras por broker (ver §6) |
| `archive/TradeArchive.kt` | Archivo local de operaciones + reglas de fusión R1–R4 + cuarentena |
| `archive/TradeArchiveJson.kt` | Lectura/escritura del JSON del archivo |
| `model/*.kt` | `TradeCard`, `CardForm`, intents (`TradeOpenIntent`, `TradeCloseIntent`, `TradeTpslIntent`, `TradeMarginIntent`, `TradeModifyIntent`), `TradePosition`, `TradeOpenOrder`, `MarketContract`, `OperationRow`, … |

### `data/` — HTTP, claves y archivos

| Archivo | Responsabilidad |
|---|---|
| `broker/TradeBrokerClient.kt` | Interfaz común de los tres clientes privados |
| `broker/MexcTradeClient.kt` | MEXC: firmas, `externalOid` de 24 hex, órdenes por contratos |
| `broker/BitunixTradeClient.kt` | Bitunix: **todas** las llamadas firmadas (`signedGet`), stops en dos registros |
| `broker/BingxTradeClient.kt` | BingX: `POST` **sin** `Content-Type: application/json`, condicionales, y el fee/funding de la posición sumados de `/user/income` (`/positions` no los trae; ver §8) |
| `broker/TradeSigners.kt` | HMAC/firmas por broker (contrato testeado) |
| `broker/TradeHttp.kt` | Cliente OkHttp de la mesa (timeouts, `retryOnConnectionFailure(false)` en MEXC) |
| `broker/TradeJson.kt` | Parseo tolerante (`data` como objeto **o** lista suelta) |
| `broker/TradeErrors.kt` | `TradeBrokerError` (código de negocio), `TradeTransportException` (resultado incierto) y el mapa de textos por código |
| `broker/TradeIpClient.kt` | IP pública IPv4 de los brokers (whitelist) |
| `keys/TradeKeyStore.kt` | Claves por broker en AES-GCM dentro de `noBackupFilesDir` |
| `store/TradeConfigStore.kt` | `config.json` (tarjetas): lectura, escritura **atómica**, import |
| `store/TradeLog.kt` | `trades.log`: formato, rotación 1 MB × 3, escritura en IO |

### `session/` — la sesión viva (singleton, solo primer plano)

| Archivo | Responsabilidad |
|---|---|
| `TradeSession.kt` | Ciclo de vida, tarjetas, catálogo, `start()`/`stop()`, refrescos |
| `TradeSessionMode.kt` | Registro idempotente de propietarios y modos `CHART` / `FULL` |
| `TradeSessionJobs.kt` | Los jobs: ticker, cuenta, secundario (historial/saldos/funding/IP), catálogo |
| `TradeEvents.kt` | `log` (trades.log), `emitError` (poller) y `emitAlert` (escritura) |
| `TradeBusy.kt` | Candado de escrituras: una por fila a la vez y las claves que usa la UI |
| `TradeState.kt` | Flujos que observa la UI + canal de eventos + `TEvents` |
| `TradePolling.kt` | `TradeBackoff` (0,7 → 5 s) y `TradePriceCache` (5 s de edad) |
| `TradeHistoryStore.kt` | Historial paginado, caché `(broker, orderId)` y fusión con el archivo |
| `TradeBrokerGateway.kt` | Fachada de los tres clientes: lo único que usan controllers y jobs |

### `controller/` — escrituras

| Archivo | Responsabilidad |
|---|---|
| `TradeController.kt` | Abrir, cerrar una, cerrar marcadas, cerrar todo, reverse |
| `TradeOrdersController.kt` | Cancelar, cancelar todo, modificar |
| `TradeTpslController.kt` | TP/SL, break-even, break-even en lote, margen |
| `TradeBatchController.kt` | `ENVIAR TODAS` (lote) |
| `TradeVerification.kt` | Verificación de solo lectura cuando el resultado quedó desconocido |

### `service/` y `ui/`

| Archivo | Responsabilidad |
|---|---|
| `service/TradeWatchService.kt` | M6: foreground `dataSync`, lee posiciones cada 15 s (solo lectura) |
| `ui/TradeScreen.kt` | Pantalla completa: cabecera, deck, tabs, diálogos y cola de eventos |
| `ui/TradeViewModel.kt` | Puente con `TradeSession` (Hilt) |
| `ui/QuickOrderSheet.kt` | Hoja multi-broker del chart: DRY-RUN, mercado/límite, margen común y confirmación |
| `ui/TradeHeader.kt` | Saldos, IP, switch DRY-RUN y menú |
| `ui/TradeDeck.kt` | Pager de tarjetas, puntos y `ENVIAR TODAS` |
| `ui/TradeCardForm.kt` | La tarjeta (medidas en `docs/DESIGN.md` §4) |
| `ui/TradeTabs.kt` | Las cuatro pestañas y la fila de posición/orden |
| `ui/TradeCalendarTab.kt` | Calendario, métricas, curva del mes y CSV |
| `ui/TradeHistoryTab.kt` | Historial con "Ver más" |
| `ui/TradeDialogs.kt` / `TradePositionDialogs.kt` | Claves, import, TP/SL, margen, confirmaciones |
| `ui/TradeConfirm.kt`, `TradePending.kt`, `TradeUi.kt`, `TradeBar.kt`, `TradeRefresh.kt` | Piezas compartidas, barra de estado y pull-to-refresh |

---

## 3. Las reglas del dinero (y por qué)

1. **DRY-RUN arranca encendido en cada arranque en frío y no se persiste.** Está en
   `TradeState.dryRun = MutableStateFlow(true)`. No se guarda en `config.json` ni en
   preferencias: la app no puede "recordar" que el usuario apagó DRY-RUN.
2. **Abrir y cerrar se bloquean con DRY-RUN; la gestión de riesgo pasa igual.** TP/SL, BE y
   margen se aplican con DRY-RUN encendido porque no abren exposición nueva.
3. **Fallo de transporte = resultado desconocido, nunca reenviar.** `TradeTransportException`
   marca que la orden pudo haber llegado. El controller emite el aviso `No pudimos confirmar…`
   (modal) y lanza `TradeVerification`, que consulta al broker en **0,4 / 1 / 2 / 3 s** y
   luego 3 reintentos a 2 s. Si no hay respuesta, lo dice. Jamás un `openOrder` de reintento.
4. **Una escritura jamás se paraleliza por broker.** El lote abre los brokers en paralelo
   pero las tarjetas de un mismo broker van en serie con `TradeRateGate`.
5. **Las claves viven cifradas y nunca salen.** AES-GCM en `noBackupFilesDir`; `trades.log`
   registra mensajes, jamás keys, secretos ni firmas.
6. **Un error de IP no se disfraza de vacío.** `TradeErrors.ipNotAuthorized(broker)` se
   muestra tal cual: si la key no tiene la IP actual en el whitelist, el usuario lo lee.
7. **`config.json` nunca se pierde por un fallo a medias.** Escritura en `.tmp` + `Files.move`
   con `ATOMIC_MOVE`; si falla, queda el archivo anterior y se avisa en la barra.
8. **Una escritura por fila a la vez.** `TradeBusy` (`session/TradeBusy.kt`) marca la fila
   (`TradeBusyKeys.fila`) mientras la solicitud viaja: un segundo toque se descarta **antes**
   de tocar la red y la pantalla apaga todos los botones de escritura
   (`TradeViewModel.busyClaves`). Nació de un caso real: tocar BE varias veces porque no se
   veía reacción terminó en `100410 endpoint trigger frequency limit` de BingX. La barra
   avisa al instante (`Poniendo a BE · BTC_USDT…`) y el candado se suelta al terminar o al
   fallar. Cualquier ruta de escritura nueva debe pasar por `busy.ejecutar(...)`; lo cubre
   `TradeBusyTest`.
9. **La orden rápida del chart no abre una ruta de escritura nueva.** Multi-selecciona
   brokers, arma un `TradeBatchController.Item` por broker y llama `sendBatch`: una sola
   confirmación, la misma compuerta `LOTE`, el mismo DRY-RUN y el mismo trato de resultado
   desconocido. Cada broker calcula su propia cantidad desde el nocional compartido.
10. **El modo de margen elegido se aplica en los tres brokers y nunca se abre con el modo
   equivocado.** MEXC lo lleva en el `openType` de la orden (1 aislado / 2 cruzado).
   Bitunix y BingX lo guardan **en la cuenta por par**, así que el lote lee el vigente
   (`TradeBatchController.asegurarModo`) y, si difiere, lo cambia por el gateway antes de
   abrir; si el cambio falla (los dos lo rechazan con posición u orden abierta en el par),
   esa tarjeta se aborta con el error del broker y no se abre. Si ni siquiera se puede leer
   el modo, tampoco se abre. El DRY-RUN solo lo simula (`OK DRY-RUN modo …`), no toca la
   cuenta, y el modo elegido se guarda en preferencias locales.
11. **El break-even lleva colchón anti-deslizamiento.** `TradeTpsl.BE_SLIPPAGE_PCT` (5 pb)
   se aplica al break-even teórico del lado de la salida (LONG sube, SHORT baja) antes de
   redondear al tick, y `covers` se recalcula con el precio final: el SL de BE se ejecuta a
   mercado y el relleno real se corre un poco, así el tick nunca deja pérdida. No toca el
   plan de TP/SL, la proyección de funding ni la estimación de comisión.
12. **La liquidación que se muestra es una estimación, no un dato del broker.**
    `TradeSizing.liquidation(entry, long, leverage, crossed, mmr)` solo calcula el modo
    **aislado** (`entrada × (1 − 1/apalancamiento + mantenimiento)`); en cruzado devuelve
    `null` porque depende del saldo libre y del resto de posiciones, y ahi la confirmación
    dice "depende de tu saldo". La tasa de mantenimiento la da el contrato
    (`MarketContract.maintenanceMarginRate`, hoy `null` en los tres brokers: ninguno la manda
    en el catálogo que ya se parsea), así que `TradeSizing.mmrFor(contract)` cae al 0,5 %
    genérico; cuando se confirme el nombre real del campo se rellena en el parseo y la
    estimación se vuelve exacta. Se muestra en la confirmación de la orden rápida (por
    broker), en la fila de cada posición y en el diálogo de TP/SL, siempre etiquetada como
    estimada.
13. **La orden rápida permite un modo de margen propio por broker.** El segmento
    Aislado/Cruzado sigue siendo compartido, pero debajo aparece una fila por broker
    seleccionado que pisa esa elección solo para esa cuenta (`QuickOrderForms.items(...,
    marginModeByBroker)`). El lote no cambia: cada ítem ya lleva su modo y
    `asegurarModo` lo deja vigente antes de abrir.
14. **El colchón del break-even es por broker.** `TradeTpsl.beSlippageFor(broker)` da
    5 pb a MEXC y 8 pb a Bitunix y BingX (alts más anchos); `BE_SLIPPAGE_PCT` es el piso
    para cualquier broker nuevo. Lo usan el BE individual, el BE en lote, el botón del
    diálogo de TP/SL y el chip BE del chart.

---

## 4. Flujo de una escritura

```
UI (TradeScreen)                 →  confirmación (TradeConfirm / TradePending)
TradeViewModel                   →  TradeSession.controller.open(...)
TradeController                  →  valida forma, resuelve precio fresco (>5 s = pide ticker)
TradeBrokerGateway               →  Mexc/Bitunix/BingxTradeClient (firma, POST)
broker                           →  respuesta o TradeTransportException
controller                       →  log("OK …") / log("ERR …") + status() o error()/emitAlert()
TradeSession.refreshAccount()    →  relee posiciones y órdenes del broker
TradeState                       →  la UI repinta filas y barra
```

Toda escritura deja línea en `trades.log` (`OK …` / `ERR …`), y el cierre deja además
`cierre {symbol} {pct}% vol={vol} ({exchange})` **antes** de mandar, igual que el escritorio:
así un cierre parcial que "no hace nada" se puede rastrear después.

La orden rápida del chart sigue el mismo camino después de su confirmación:

```
QuickOrderSheet → QuickOrderForms.items → TradeViewModel.sendBatch
                → TradeBatchController → TradeBrokerGateway → broker
```

El modo de margen del segmento Aislado/Cruzado se aplica en los tres brokers (regla 10):
MEXC en el `openType` de la orden y Bitunix/BingX cambiándolo en la cuenta antes de abrir.
El segmento está habilitado con cualquier broker seleccionado, y la confirmación dice por
broker qué va a pasar (`Aislado (sin cambio)`, `Aislado (cambia desde Cruzado)`, `MEXC (en la
orden)` o, en DRY-RUN, `(simulado, no toca la cuenta)`); para eso la hoja lee el modo vigente
con `TradeViewModel.marginMode`, que es solo lectura. Los campos numéricos de la hoja usan
`TradeInput` (`BasicTextField`, texto blanco explícito), no `OutlinedTextField`: en la hoja el
texto salía invisible sobre `InputBg`. Mercado calcula la vista previa con el precio de
referencia y al enviar cada broker toma su ticker; límite envía el precio del campo a todos
los brokers.

---

## 5. Eventos y barra de estado

Tres eventos, tres destinos (`session/TradeEvents.kt`, `session/TradeState.kt`):

| Evento | Origen | Destino |
|---|---|---|
| `TradeEvent.Error` | poller: ticker, posiciones, catálogo, historial | barra de estado, **8 s** y se apaga solo |
| `TradeEvent.Alert` | escrituras: rechazada, resultado desconocido | `AlertDialog` con "Aceptar", no se apaga solo |
| `TradeEvent.Notice` | archivo local (operaciones corruptas, cuarentena) | barra con detalle |

Regla de la barra (`ui/TradeBar.kt`, `siguienteErrorDeBarra`): el mismo texto repetido **no**
reinicia el reloj y, mientras el error está vigente, un `status` normal no lo pisa. Copia
literal de `qt/ventana.py` (`_drenar` + `_mostrar_estado(..., 8000)`).

Por qué: el ticker de MEXC puede devolver `510 Demasiadas peticiones` en ráfaga y el poller
reintenta cada ~2,6 s. Sin la ventana de 8 s y el dedupe, la barra queda clavada para siempre
(es el bug que ya se pagó una vez) o se llena de modales.

Cubierto por `TradeBarTest`.

---

## 6. Los tres brokers (diferencias que importan)

| | MEXC | Bitunix | BingX |
|---|---|---|---|
| Símbolo | `BTC_USDT` | `BTCUSDT` | `BTC-USDT` |
| Tamaño | contratos enteros | `qtyStep` del par | `minQty` del par |
| Firma | HMAC + `externalOid` de 24 hex (idempotencia) | **todas** las llamadas firmadas (`signedGet`); sin firma responde `code 1`, con firma mala `10007` | HMAC; `POST` **sin** `Content-Type: application/json` |
| Stops | `stoporder` | dos registros por par | condicionales (la TP y el SL son ordenes separadas: al colocar se cancelan TODAS las vivas del par y lado, ver `condicionales()`) |
| Modo de margen | en la orden: `openType` 1/2 | cuenta por par: `get_leverage_margin_mode` / `change_margin_mode` | cuenta por par: `swap/v2/trade/marginType` (GET/POST) |
| Modificar | cancela + espera + reenvía | `modify_order` nativo | cancela + espera + reenvía |
| Reverse | nativo | cierra con `place_order` + `reduceOnly` (nunca flash close: deja `30016`), espera 4 s y abre la contraria | igual que Bitunix, +1 % de nocional |
| Ritmo de escrituras | 2/s | 4/s | 2/s |
| HTTP | `retryOnConnectionFailure(false)` | — | — |

`RITMO_ORDEN` en `TradeRateGate.kt` es la tabla real (MEXC `order/create` aguanta 4 cada 2 s;
Bitunix `flash_close` 5/s; de BingX no hay dato publicado, se usa 2/s).

Otros detalles que no se tocan sin leer el código:

- El cierre parcial usa `TradeForms.closeVolume(qty, pct, qtyStep)`; el paso viene de la
  posición (`TradeSession.conPaso`), no de una consulta nueva.
- Cancelar los stops viejos antes de poner TP/SL nuevos; en Bitunix reintenta 4 × 0,4 s con
  `5004` y espera 4 s.
- Una orden TCP lenta no es cancelación: `CancellationException` siempre se re-lanza.
- **"Respondió OK" no es "cerró".** Cerrar todo vuelve a leer cada broker hasta 4 s
  (`TradeController.CIERRE_ESPERA_MS`, sondeo cada 400 ms) y avisa
  `{broker}: sigue abierto {lista}` o `{broker}: no se pudo comprobar el cierre`.
- El nocional de una fila es `qty * contractSize * entryPrice`. El `contractSize` lo llena la
  sesión desde el catálogo (`conPaso`): sin él, una posición de MEXC sale **10.000 veces** más
  grande que en el escritorio. Lo cubre `TradePositionTest`.

---

## 7. Persistencia

Todo en `filesDir/tradedesk/`:

| Archivo | Qué guarda | Notas |
|---|---|---|
| `config.json` | Las tarjetas del deck | Escritura atómica; import del PC validado con las mismas reglas |
| `operaciones.json` | Archivo local de operaciones | Se fusiona con el broker por clave estable (R1–R4) |
| `operaciones.json.bak` | Copia previa | Se escribe antes de reemplazar; un archivo corrupto va a cuarentena |
| `trades.log` (+ `.1..3`) | Rastro `OK`/`ERR`/`cierre` | 1 MB por archivo, 3 copias; línea `yyyy-MM-dd HH:mm:ss  mensaje` |

- **`config.json`** es el esquema del escritorio: `{"cards":[{"id","symbol","exchange",
  "leverage","margin","size_mode"}]}`. El mismo par puede estar en dos brokers: el `id` se
  desambigua (`BTC_USDT#2`).
- **Reglas R1–R4 del archivo** (en `TradeArchive.kt`): R1 una lista de órdenes nueva que es
  subconjunto estricto de la archivada no la borra; R2 una fila cuya lista es subconjunto de
  otra archivada no se agrega; R3 tras fusionar se descartan las que son subconjunto estricto
  de otra; R4 las filas viejas sin órdenes usan la heurística `cierre|`/`fifo|`.
- **`lessComplete` protege a los tres brokers, no solo a MEXC.** La cola FIFO de Bitunix/BingX
  arma la fila con las órdenes que el broker devolvió en su ventana: si un cierre cae fuera,
  `TradeOperations.group` emite la fila a medias (`salida` 0, `pnl` 0, `fee` prorrateada) y el
  merge la escribía encima de la completa que ya estaba archivada — y cada refresco de la
  página 1 del historial la volvía a corromper. La guarda solo miraba `mexc` + `pos|`, así que
  las filas `fifo|` de los otros dos brokers quedaban sin protección. Ahora compara cantidad,
  `entrada`, `salida`, `pnl` y `fee` contra la archivada para cualquier broker. Contrato:
  `TradeArchiveTest` (una fila parcial no pisa la completa; una parcial archivada sí se
  actualiza cuando llega la completa).
- **Importar del PC** (`menú de la cabecera`): `ACTION_OPEN_DOCUMENT` lee un archivo y la
  sesión decide qué es — `config.json` (valida compatibilidad y guarda normalizado) u
  `operaciones.json` (valida y fusiona con R1–R4). Mensajes: `Tarjetas importadas: n`,
  `Operaciones importadas: n` o `El archivo no es un config.json ni un operaciones.json.`
- **CSV**: el calendario exporta con `ACTION_CREATE_DOCUMENT`, separador `;` y fila `TOTAL`.

---

## 8. Cadencias y backoff

| Qué | Cada | Dónde |
|---|---|---|
| Precio: un par por vuelta, round-robin por broker | 0,7 s | `tickerJob` |
| Posiciones + stops (por broker) | 3 s | `accountJob` |
| Órdenes abiertas MEXC/Bitunix | 3 s | `accountJob` |
| Órdenes abiertas BingX | 15 s tras éxito | `accountJob` |
| Reintento de órdenes BingX fallidas | 30 s, luego duplica hasta 5 min | `TradeOrdersPollGate` |
| Historial (solo con la pestaña visible) | 15 s | `secondaryJob` |
| Saldos de los tres brokers | 15 s | `secondaryJob` |
| Funding por par | 60 s | `secondaryJob` |
| IP pública | 900 s | `secondaryJob` |
| Vigilancia en segundo plano | 15 s | `TradeWatchService` |
| Compuerta de escrituras | MEXC 2/s · Bitunix 4/s · BingX 2/s | `TradeRateGate` |
| Backoff del poller general al fallar | 0,7 → 1,4 → 2,8 → 5 s (tope) | `TradeBackoff` |
| Precio máximo para enviar | 5 s (`PRECIO_MAX_EDAD_MS`) | `TradePriceCache` |

El `TradeOrdersPollGate` se comparte entre `accountJob` y los refrescos inmediatos posteriores
a escrituras. Ningún camino vuelve a llamar a las órdenes abiertas de BingX antes de 15 s tras
un éxito. Los errores de cualquier endpoint de órdenes no ralentizan posiciones/stops. Cada
reintento fallido de BingX amplía solo su propia espera; un éxito restablece el intervalo de 15 s.

La sesión es **solo primer plano**. `TradeScreen` toma un propietario `FULL`; el chart toma uno
`CHART`. La sesión comparte account/catalog entre ambos y los jobs completos solo viven mientras
exista un propietario `FULL`. El modo chart, con al menos una key, ejecuta posiciones/stops cada
3 s y respeta los 15 s de órdenes abiertas BingX; sin keys no ejecuta jobs. Al salir el último
propietario se cancelan todos. `TradeWatchService` (opcional) es lo único que sobrevive, y solo lee.
El chart conserva su propietario `CHART` únicamente mientras su destino está al menos en
`STARTED`: minimizar la app o salir del detalle lo libera; al volver lo adquiere otra vez. Si la
Trading Zone mantiene un propietario `FULL`, la sesión compartida sigue sus reglas normales.

El `+` del tag de precio abre una hoja local con datos ya cargados; no hace una llamada de red
al abrirse. Tocar el tag de precio muestra un segmento `+` pegado a su izquierda y ese
segmento abre la hoja. Los brokers sin key o sin el par quedan deshabilitados con el motivo
visible. Se pueden seleccionar varios brokers: comparten margen y apalancamiento, y cada uno
calcula su cantidad con `TradeSizing`. Mercado o límite, una sola confirmación y un único
`sendBatch`; el enlace `Órdenes y posiciones →` cierra la hoja y abre la Trading Zone.
La hoja también puede cambiar DRY-RUN/REAL: apagar DRY-RUN pide confirmación y el cambio
afecta a toda la sesión, nunca se persiste. Broker(es), leverage, margen y modo de margen se
guardan en preferencias locales; DRY-RUN nunca se persiste.

Las posiciones del broker en el chart usan el precio visible para PnL y conservan el ajuste que
reporta el broker en su mark price. **Un solo tag por (par, lado)**: con dos brokers en el mismo
par el neto se suma y la entrada es el promedio ponderado por monedas. El tag muestra
`SHORT 8x` arriba y el neto con su % abajo, donde

    neto = PnL en vivo − fee − funding          (MEXC y Bitunix los mandan en la fila de la
                                             posicion; BingX no, y su cliente los suma de
                                             su endpoint de income, ver §2)
    %    = neto / margen inicial × 100          (margen inicial = nocional / apalancamiento)

**El signo de fee y funding lo manda cada broker a su modo** (verificado en device contra
respuestas reales): BingX y Bitunix los firman como el income (− = salió la plata, + = entró);
MEXC los manda como costo positivo. Los tres se guardan en la app en **convenio de costo**
(positivo = pagado) para que `net = PnL − fee − funding` reste lo uno y sume lo otro, y
`TradePnl.visto` devuelve el signo de la app del broker para pintar: verde = entró plata,
rojo = salió. Bitunix antes los guardaba en `abs()`, que convertía un financiamiento recibido
en costo: el neto restaba plata que te pagaron.

**BingX no manda fee ni funding en `/openApi/swap/v2/user/positions`** (verificado contra su doc:
la respuesta trae margen, mark price, PnL y liquidez, y nada de costos), así que su cliente suma
los dos de `/openApi/swap/v2/user/income`, donde llegan como eventos `FUNDING_FEE` y
`TRADING_FEE` con signo (− = se pagó). Esos eventos **no traen `positionId`**, así que la suma
arranca del **último cierre de cualquier lado** anterior a la primera vista (las filas
`REALIZED_PNL` con `Close Long`/`Close Short` marcan la frontera): en modo de una vía —lo normal—
la posición anterior quedó cerrada ahí y lo posterior es de esta, y así se reproduce lo que muestra
la app de BingX (verificado en device contra posiciones reales: `Funding +0.8295` / `Fee −0.9970`
y `Fee −0.0119` / `Funding 0`, iguales a su income). Mirar solo el lado opuesto fue un bug: al
venir de voltear una posición del **mismo** lado, sus fees y su financiamiento se colaban en la
suma. Sin ningún cierre en la ventana, todo el historial del par es de esta posición. El income se re-lee
cada 30 s mientras el poller de posiciones pasa cada 3 s, y si falla la posición se lee igual con
los dos en 0. **Límites conocidos**: un cierre parcial de esta misma posición anterior a la
primera vista adelanta el ancla y pierde el financiamiento de ese tramo; en modo cobertura
(largo y corto a la vez) los eventos de la otra vía se mezclan. La fila de la Trading Zone y el
panel del chart pintan fee y funding **con signo y color** (verde = entró plata, rojo = salió),
igual que el PnL. La tasa vigente y el próximo cobro salen del `premiumIndex` público (antes el
chip de funding de BingX estaba en 0 porque no había endpoint conocido).

El margen **depositado** (`TradePosition.margin`, el que se agrega para alejar la liquidación) no
entra en esa cuenta: usarlo daba −2,87 % donde Bitunix y BingX dicen −5,76 %. Tocar el tag abre,
a su izquierda, los botones punteados `BE TP SL` (TP verde, SL rojo, BE gris apagado o celeste
cuando el precio ya pasó la entrada) y, justo debajo, un cuadro angosto con una fila por broker
(`Bitunix +1.23 2.45%`) y abajo `Margen total …` y `Costo total …` (el funding va sumado al fee:
al usuario le importa el costo total, no el desglose). El botón `Cerrar` va en el lado opuesto a
ese cuadro —los dos al mismo lado y el cuadro tapa el botón—. En la línea de
cada nivel se ven **siempre** el precio y su etiqueta `TP`/`SL`; la `×` de borrar vive ahí mismo,
a la derecha del precio, y solo aparece cuando ese nivel fue tocado (su línea, su precio, su
etiqueta o el tag de la posición), desapareciendo con el siguiente toque afuera: borrar no es un
roce. Si la entrada queda fuera del pane el tag se pega al borde con un codo hacia el precio.
El tag es de **tres líneas** (`SHORT 8x` / neto / %) para no tapar el chart, y la cabecera lleva
el timeframe elegido al lado del par.

`TP`/`SL` se arrastran (o se tocan para partir del 1% de la entrada); al soltar sale el **modal de
confirmación** `TP · BTCUSDT` con un renglón por broker y el aviso de que se envía al broker
incluso en DRY-RUN. El modal es el único punto que escribe: `TradeSession.applyTpsl` (con
`tp`/`sl` en `null` para la `×`), y `BE` usa `TradeTpsl.beAvailable` + `TradeSession.breakEvenAll`
—nunca un `forEach` de `breakEven`, que descarta la segunda fila por `TradeBusy`—. El nivel
confirmado se pinta de inmediato (`BrokerLevelStaging`) y se suelta cuando el poller lo refleja o
a los 20 s. Esas acciones son escrituras reales incluso en DRY-RUN: no se prueban con posiciones
reales.

**Cerrar desde el chart.** El cuarto botón del tag, `Cerrar`, abre un modal con una caja por
posición del grupo, todas marcadas; el confirma manda `TradeViewModel.closeSelected`. Ese camino
lanza **un job por broker y los brokers salen en paralelo**, en fila dentro de cada broker para
respetar su `TradeRateGate`: en fila entre brokers el cierre de Bitunix + BingX pagaba los dos
tiempos de red uno detrás del otro. El candado de `TradeBusy` cubre el lote entero y un fallo de
transporte sigue siendo resultado desconocido (se consulta, no se reenvía). Con DRY-RUN el botón
se pinta apagado pero sigue abriendo el modal, que lleva su propio interruptor de DRY-RUN (el
mismo `DryRunToggle` compacto de la orden rápida): apagarlo ahí mismo enciende el confirmar, y
mientras esté prendido no se cierra nada. Un botón que no hace nada al tocarlo escondería la
función entera, y el DRY-RUN arranca prendido en cada sesión. `TradeControllerTest` lo guarda
con un gateway que no contesta el cierre de un broker hasta que el otro esté en vuelo: en fila,
la prueba se cuelga.

---

## 9. Tests

Todos en JVM, sin Robolectric. **230 tests de la mesa** (de 491 totales en la suite, última verificación 2026-12-02).

| Clase | Tests | Qué guarda |
|---|---|---|
| `domain.TradeCalendarTest` | 19 | Días, semanas, métricas del mes, `curve()` |
| `domain.archive.TradeArchiveTest` | 16 | R1–R4, backup, cuarentena, archivo corrupto |
| `domain.TradeTpslTest` | 20 | Plan de TP/SL, cruce, BE long/short con colchón configurable por broker, `priceScale` 0 y 4, funding, `beAvailable` |
| `controller.TradeDeskControllersTest` | 12 | Stops viejos, SL/TP del lado equivocado, transporte incierto, lote y modo de margen |
| `data.broker.TradeWritePayloadM3Test` | 12 | Payloads de TP/SL, cancelar, modificar, margen |
| `data.broker.TradeMarginModePayloadTest` | 8 | Modo de margen de Bitunix/BingX: leer, cambiar, valores por broker, error visible |
| `domain.TradeFormsTest` | 8 | Validación de la tarjeta y volumen de cierre |
| `domain.TradeOperationsTest` | 8 | Agrupación de operaciones |
| `data.broker.BitunixTradeClientTest` | 9 | Firmas, ticker como lista suelta, stops, fee/funding firmados por el broker |
| `controller.TradeControllerTest` | 8 | Abrir/cerrar dry y real, resultado incierto, **cierre de dos brokers en paralelo** |
| `data.broker.MexcTradeClientTest` | 7 | Firmas, `externalOid`, órdenes |
| `session.TradeHistoryStoreTest` | 6 | Paginado, caché por orden, fusión con archivo |
| `data.broker.TradeWritePayloadTest` | 6 | Payloads de apertura/cierre por broker |
| `domain.TradePnlTest` / `TradeSizingTest` / `TradePositionTest` | 9 / 10 / 2 | Neto, **ROI sobre el margen inicial**, tamaño, **liquidación estimada** y `mmrFor`, nocional |
| `domain.TradeQuickOrderTest` | 11 | PnL vivo, cantidad/tamaño, símbolos, BE, modo de margen por broker y override por broker |
| `session.TradeSessionOwnersTest` | 2 | Propietarios idempotentes y compuerta de órdenes BingX |
| `data.store.TradeLogTest` | 5 | Línea con hora, rotación 1 MB, 3 copias |
| `presentation.crypto_detail.chart.BrokerGroupsTest` / `BrokerTagLayoutTest` / `BrokerLevelStagingTest` | 6 / 8 / 5 | Neto sumado y entrada ponderada, ROI del grupo; colocación del tag y codo; nivel optimista del TP/SL |
| `data.broker.BingxTradeClientTest` | 12 | Firmas, condicionales (cancelar todas las vivas del par y lado), tasa del premiumIndex y fee/funding del income con su ancla de cierre (cualquier lado) |
| `domain.TradePairsTest` / `TradeCurveTest` | 4 / 4 | Buscador / geometría de la curva |
| `data.broker.TradeSignersTest` | 4 | Firmas idénticas al escritorio |
| `session.TradePollingTest` | 4 | Backoff y edad del precio |
| `ui.TradeBarTest` | 4 | 8 s, dedupe del mismo texto, otro texto reinicia |
| `domain.TradeFormatTest` | 3 | Formatos |

Comandos y conteo real por clase: `docs/DEVELOPMENT.md`.

---

## 10. Verificación en el móvil

La zona lleva **`FLAG_SECURE`**: no hay capturas, el `screencap` sale negro. Todo se verifica
por el árbol de accesibilidad y por los archivos, no por imagen.

```powershell
$adb = "C:\Users\JoseV\AppData\Local\Android\Sdk\platform-tools\adb.exe"
$s   = "<serial de adb devices -l>"

# árbol de la UI (sí funciona con FLAG_SECURE)
& $adb -s $s shell uiautomator dump /sdcard/ui.xml
& $adb -s $s shell cat /sdcard/ui.xml > "$env:TEMP\ui.xml"   # luego leer textos y bounds

# archivos de la mesa
& $adb -s $s shell run-as com.defitracker.app ls -l files/tradedesk
& $adb -s $s shell run-as com.defitracker.app cat files/tradedesk/config.json
& $adb -s $s shell run-as com.defitracker.app tail -20 files/tradedesk/trades.log
```

Recetas útiles:

- **Probar la barra de 8 s** sin tocar el wifi (cortar el wifi corta adb si es inalámbrico):
  agrega un par que el broker no admita (`ZZZZZ_USDT` en `bitunix`). Produce
  `precio ZZZZZ_USDT: 20015: this Futures is not allowed to trade.` cada ~2,6 s y el dedupe
  lo mantiene. Para que pare, quita la tarjeta con `⋮ de la tarjeta` → **`Quitar par`** →
  `Quitar` (el texto del ítem, no el centro de la fila: caer en "Mover a la derecha" es el
  error clásico) y la barra se vacía sola en menos de 8 s.
- **Probar una escritura sin plata**: con DRY-RUN encendido, tamaño `5` y `LONG` en el lote,
  `ENVIAR TODAS (1)` → confirmar. Debe quedar `DRY-RUN: no se envio nada` +
  `simulada (no enviada)` y aparecer `OK  DRY-RUN LONG … (no enviado)` en `trades.log`.
- **Probar la orden rápida del chart**: abre un par, toca el tag de precio y el `+` pegado;
  elige dos brokers con key, margen `10`, `10x` y mercado. La confirmación debe mostrar una
  fila por broker y aviso DRY-RUN. Enviar no llega al broker y la barra muestra una línea por
  broker. No pruebes REAL contra un broker.
- **Volver a dejar el teléfono limpio**: el deck debe quedar con `BTC_USDT` y `ETH_USDT`, sin
  tarjetas de prueba; apaga `svc power stayon false` al terminar.
- **Pantalla trabada / registro de la orden**: `trades.log` es la primera fuente. Si el log
  no se escribe, la barra lo avisa una sola vez (`No se pudo escribir trades.log: …`).

---

## 11. Historial de fases (M0–M6)

| Fase | Qué entregó | Commit |
|---|---|---|
| M0 | Reglas de dominio: formatos, formulario, buscador, neto, ritmo, ids de broker | `04d4860` |
| M1a–M1b | Claves AES-GCM, `config.json`, IPv4 forzada, UA de navegador; clientes y firmas de los tres brokers | `fad9b9c`, `47b1f9c` |
| M1c–M1e | Operaciones, calendario, archivo R1–R4, sesión de solo lectura, pantalla Trading Zone con las cuatro pestañas | `6ea84b0`, `487f224`, `cb6a866` |
| M2 | Abrir/cerrar con confirmación y DRY-RUN, cierre parcial y total, nocional de la fila | `53c88f4` |
| M3 | Límite, TP/SL, break-even, margen, cancelar, modificar | `53c88f4` |
| M4 | Lote, reverse, verificación de resultado desconocido | `53c88f4` |
| M5 | Import de `config.json`/`operaciones.json` y CSV | `53c88f4` |
| M6 | `TradeWatchService` (foreground, solo lectura) | `53c88f4` |
| M2 bis + cierre | Curva del mes, barra de 8 s con dedupe, error de orden en modal, `TradeSession` partido, `config.json` atómico, `trades.log` | `feat(tradedesk): dismiss poll errors, month curve, atomic config and trades.log` |

Verificado en el teléfono (22/11, DRY-RUN): `trades.log` escribiendo, la barra vaciándose sola
al quitar el par malo, el calendario con la curva sin recortes, el lote simulado y los saldos
de Bitunix/BingX.

Verificado con **dinero real** (22/11): una orden de 5 USDT a 1x, LONG, abierta y cerrada con el
botón de la fila. El flujo completo quedó probado de punta a punta; las fases M0–M6 están
cerradas.

---

## 12. Trampas conocidas

- **El saldo `0.00` de MEXC es real**, no un bug: esa cuenta de futuros no tiene USDT. El
  escritorio da lo mismo con las mismas claves.
- **`510 Demasiadas peticiones`** es transitorio (arranque en frío, o el escritorio `pythonw`
  pegando a la misma IP). El backoff real llega a 5 s, aunque el texto diga "espera un
  segundo": el texto es port literal del escritorio y no se cambia.
- **El único error de lint es del chart** (`WrongCall` en `chart/PriceCombinedChart.kt`), no
  de la mesa.
- **`TradeSession.kt` está a ~582 líneas** (tope del repo ~600): si hay que crecer, saca algo
  a `TradeSessionJobs.kt` (jobs) o a `TradeEvents.kt` (eventos), o a un archivo nuevo por
  responsabilidad.
- **`NoSuchMethodException: TradeViewModel.<init>` al abrir la pestaña** casi siempre es KSP que
  no generó el factory de Hilt en un build incremental: un build limpio lo resuelve. No es la
  pantalla.
- Antes de agregar un broker: `TradeBrokers.ALL`, `TradeRateGate.RITMO_ORDEN`,
  `TradeSymbols` y `TradeBrokerGateway` son los cuatro puntos que hay que tocar.
