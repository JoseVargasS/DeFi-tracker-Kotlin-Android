# Estado del port de la mesa de trading

Port del escritorio "Trade Desk" (Python/PySide6, `C:\Users\JoseV\Desktop\trade-desk`)
a la app Android, en el paquete `com.defitracker.app.tradedesk`.

Plan completo: `C:\Users\JoseV\.opencode\plan\trade-desk-android.md` (fases M0–M6).
Reglas del repo: `AGENTS.md`.

## Fase M0 — reglas de dominio (hecha)

Puerto de `theme.py`, `forms.py`, `pairs.py`, `pnl.py`, `ritmo.py`, `brokers.py`:
formatos, formulario de la tarjeta, filtro del buscador, neto = PnL − fee, ritmo de
envios y ids de broker.

Verificado: 235 tests JVM verdes (incluso 82 de la mesa) en el commit `6ea84b0`.

## Fase M1 — mesa de solo lectura (hecha, falta el cierre con claves)

Objetivo: ver posiciones, ordenes, saldos e historial reales, sin enviar nada.

| Sub-paso | Estado | Que quedo |
|---|---|---|
| M1a Keystore, config, HTTP | Hecho (`fad9b9c`) | Claves AES-GCM en `noBackupFilesDir`, `config.json` con el esquema del escritorio, IPv4 forzada y UA de navegador |
| M1b Clientes de los 3 brokers | Hecho (`47b1f9c`) | Firmas identicas al escritorio, endpoints publicos sin firmar, filas normalizadas a una sola forma |
| M1c Operaciones, calendario, archivo | Hecho (`6ea84b0`) | Una fila por posicion, calendario por dia local, CSV `;`, archivo local con reglas R1–R4 y cuarentena |
| M1d Sesion de solo lectura | Hecho | Un job de precios por broker (0,7 s), cuenta cada 3 s, historial/saldos/funding/IP con su cadencia, backoff 0,7 → 5 s, solo primer plano |
| M1e Pantalla "Trading Zone" | Hecho | Cabecera con saldos/IP/DRY-RUN, deck de tarjetas sin enviar, buscador de pares con (Disponible)/(No disponible), panel de brokers con carga de claves, tabs Posiciones/Ordenes/Historial/Calendario (CSV y filtros), `FLAG_SECURE` e item en la navegacion inferior |

Verificado: `./gradlew clean :app:testDebugUnitTest :app:assembleDebug` verde
(250 tests JVM, 0 fallos) y en el telefono la pantalla abre desde el item "Trading Zone":
cabecera con IP real, buscador con el catalogo de MEXC cargado, alta de tarjeta
`BTC_USDT`, menu de broker con (Disponible)/(Verificando), panel de brokers y dialogo
de claves. Sin claves la tarjeta muestra "Falta la key de MEXC", como en el escritorio.

Falta para cerrar M1:
- Verificacion en el telefono con las claves reales (posiciones, ordenes, saldos e
  historial de los tres brokers). La captura de pantalla no es posible: la seccion
  lleva `FLAG_SECURE` a proposito. Al 19/11 estan comprobados los saldos de los tres
  brokers, el historial (56 operaciones reales) y el precio en vivo de MEXC y de
  Bitunix; faltan posiciones y ordenes abiertas de los tres.
- Corregido en M2: el ticker de Bitunix contestaba `data` como **lista suelta** y el
  parseo (que solo aceptaba objetos) lo descartaba en silencio, asi que la tarjeta de
  un par de Bitunix se quedaba en `—` para siempre. Ahora se lee el `data` crudo y
  `rows()` acepta las dos formas; lo cubre `el ticker real llega como lista suelta`.
- El primer arranque de la pestana se cerraba con `NoSuchMethodException:
  TradeViewModel.<init>` porque KSP no habia generado el factory de Hilt en un build
  incremental; un build limpio lo resuelve. Si vuelve a pasar, es eso y no la pantalla.
- Bitunix devolvia `code 1` ("A system error occurred.") al cargar las claves porque
  el cliente solo firmaba `tickers` y dejaba sin cabeceras `positions`, `open_orders`,
  `history`, `account` y `funding_rate`. Bitunix responde **ese** error cuando la
  peticion sale sin firma (con la firma mal devuelve `10007`), asi que todas las
  llamadas pasan ahora por `signedGet`, como `_get` en `bitunix.py`. Sin key (catalogo
  publico) el cliente no firma, igual que el escritorio.

## Fase M2 — abrir y cerrar (hecha, falta la orden real de 5 USDT)

Objetivo: mandar ordenes, siempre con confirmacion y con DRY-RUN encendido al arrancar.

| Sub-paso | Estado | Que quedo |
|---|---|---|
| M2a Formula de la tarjeta | Hecho | Apalancamiento con campo libre + atajos, margen, modo del tamaño, cantidad vacia por defecto, `Mercado`/`Límite`, TP/SL y cuenta viva (`{qty} unidad · {nocional} USDT`) con el paso del contrato. Rediseño compacto: un solo idioma de control (`TradeSegment`), tres bloques separados por 3 dp y todas las filas ancladas a los dos bordes; **276 dp** de tarjeta dentro de un pager de 276, sin scroll interno y sin huecos a la derecha (antes 292 dp con scroll). El selector de lote y `ENVIAR TODAS` no agregan alto: van en la linea de cuenta y junto a los puntos. Ver `docs/DESIGN.md` §4 |
| M2b Abrir | Hecho | `TradeController.open`: valida en la tarjeta, confirma con filas y aviso (`DRY-RUN: no se enviara nada.` / `ESTO ES REAL`), y en DRY-RUN solo calcula y avisa. Si el precio de la pantalla caduco (>5 s) pide ticker fresco |
| M2c Cerrar una | Hecho | Slider `%` que arranca en 100 y no se recuerda entre filas, `volumen_cerrar` con el paso de la posicion, boton apagado cuando ese `%` deja 0 (`mínimo n% para 1 unidad`), filas de confirmacion y rastro en la barra antes de confirmar (`Cerrar {pct}% · {vol} {unidad} de {symbol}` / `Cierre cancelado`) |
| M2d Cerrar seleccionadas | Hecho | Checkbox por posicion, `Cerrar seleccionadas (n)`, una sola confirmacion y cierres espaciados por broker con `TradeRateGate` |
| M2e Cerrar TODO | Hecho | Confirmacion con aviso duro, `close_all` en MEXC y cierre 1x1 en Bitunix/BingX. Despues **relee el broker hasta 4 s** (`CIERRE_ESPERA`): `{broker}: sigue abierto {lista}` o `{broker}: no se pudo comprobar el cierre`. "Respondio OK" no es "cerro" |
| M2f DRY-RUN | Hecho | Switch en la cabecera, arranca siempre encendido y no se persiste; salir de DRY-RUN pide confirmacion `REAL — las órdenes se envían` |
| M2g Resultado desconocido | Hecho (mensaje) | Un fallo de transporte avisa "no se volvera a enviar" y refresca posiciones/ordenes. La verificacion de solo lectura con muestras es de M4 |
| M2h Nocional de la fila | Hecho | `TradePosition.contractSize` lo llena la sesion con el catalogo y `notional = qty * contractSize * entryPrice`. Antes, una posicion de MEXC (contratos) salia **10.000 veces** mas grande que el escritorio. Lo cubre `TradePositionTest` |

Verificado en el telefono (`192.168.18.4:40203`, 19/11): la zona abre desde el item
`Trading Zone`; la cabecera muestra IP y los saldos de dos brokers; el switch pasa a
`REAL · las órdenes se envían` con su confirmacion y vuelve a `DRY-RUN activo · no abre
ni cierra posiciones`; con `5` en Cantidad y 10x el resumen calcula `7 contratos ·
50.00 USDT`; la confirmacion de LONG lleva las siete filas y el aviso de DRY-RUN; al
aceptar queda `DRY-RUN LONG 7 contratos @ 63,401.1 (no enviado)` y **no se abrio nada**.
Posiciones vacia con `Cerrar seleccionadas (0)` y `CERRAR TODO` apagados. El historial
sigue con sus 56 operaciones reales. Tras reinstalar, el arranque en frio vuelve a
`DRY-RUN activo`: no se persiste.

Verificado en JVM: `./gradlew :app:testDebugUnitTest :app:assembleDebug` verde, **272
tests y 0 fallos** (45 clases; la mesa suma 114: controller 7, payloads de escritura 6,
clientes y firmas 23, dominio 78). `./gradlew :app:lintDebug` deja el error que se
explica abajo.

Falta para cerrar M2:
- **La orden real**: 5 USDT, 1x, DRY-RUN apagado, LONG y cerrar con el boton de la fila.
  Es el unico paso que mueve dinero y lo tiene que hacer el usuario; sin una posicion
  abierta no se pueden recorrer en el telefono ni el cierre parcial ni los dialogos de
  cierre, que solo estan cubiertos por los tests.
- `./gradlew :app:lintDebug` deja **1 error que ya estaba** antes de esta fase, no de la
  mesa: `WrongCall` en `chart/PriceCombinedChart.kt:523` (`drawBaseChart` llama a
  `super.onDraw` a proposito, porque el pintado vive en una extension). No se toco ese
  archivo; si se quiere lint limpio, es un `@SuppressLint("WrongCall")` con su comentario.

## Fase M3 — escrituras de gestion (hecha)

Limite, TP/SL, break-even, BE en lote, margen, cancelar y modificar. Todas pasan con
**DRY-RUN activo** (son gestion de riesgo), salvo el cierre: la apertura/cierre con
limite si se bloquea.

| Sub-paso | Estado | Que quedo |
|---|---|---|
| M3a Limite | Hecho | El precio limite ya viajaba en la tarjeta; ahora el cierre tambien lo lleva (`Mercado`/`Límite` + precio en la fila) con aviso `Orden límite: puede quedar sin llenar.` |
| M3b TP/SL | Hecho | `TradeTpsl.planTpSl` (V) con el cruce del bug 9 y los textos exactos; stops vigentes cruzados con las posiciones (MEXC `stoporder`, Bitunix dos registros por par, BingX condicionales); cancelar todos los stops del `positionId` antes de colocar, reintento 4 × 0,4 s con `5004` y espera de 4 s en Bitunix |
| M3c Break-even | Hecho | `TradeTpsl.breakEvenPrice` (V): entrada + fee + funding, comision de salida estimada con la tasa efectiva, redondeo hacia afuera y rechazo si el precio ya no cubre. Boton en el dialogo y `Poner a BE (n)` en la barra |
| M3d Margen | Hecho | Dialogo con margen actual y monto; añadir/quitar con el payload de cada broker (MEXC `ADD/SUB`, Bitunix `amount` con signo, BingX `type` 1/2) |
| M3e Cancelar | Hecho | Confirmacion por orden y `Cancelar todo`; MEXC array de ids texto, Bitunix agrupado por par, BingX `DELETE` con simbolo |
| M3f Modificar | Hecho | Editor con monto/precio/TP/SL: Bitunix `modify_order` nativo, MEXC y BingX cancelan y reenvian esperando a que la orden desaparezca (2 s, cada 0,1 s) |

Verificado en JVM: 8 casos nuevos en `TradeDeskControllersTest` (cancela los stops viejos,
SL en ganancia -> TP con aviso, TP del lado equivocado, transporte incierto, margen con
signo, y el lote en dry-run/real/incierto) y 10 en `TradeTpslTest` (plan, cruce, BE long y
short, funding, marca desde el PnL).

## Fase M4 — lote, reverse y verificacion (hecha)

| Sub-paso | Estado | Que quedo |
|---|---|---|
| M4a Lote | Hecho | Selector `—/LONG/SHORT` en cada tarjeta, `ENVIAR TODAS (n)` junto a los puntos de pagina, una sola confirmacion con una fila por tarjeta y un solo resumen (`✓/simulada/?/✗`). Brokers en paralelo, tarjetas en serie con `TradeRateGate` |
| M4b Reverse | Hecho | Boton en la fila y confirmacion; MEXC nativo, Bitunix cierra con `place_order` + `reduceOnly` (nunca flash close: deja `30016`), espera 4 s y abre la contraria; BingX igual con +1 % de nocional |
| M4c Verificacion | Hecho | `TradeVerification`: muestras 0,4/1/2/3 s y 3 reintentos a 2 s, sin reenviar nunca. Predicados de apertura, cierre y reverse contra el snapshot previo; el cierre total ya releia el broker |

## Fase M5 — import del PC y CSV (hecha)

| Sub-paso | Estado | Que quedo |
|---|---|---|
| M5a CSV | Hecho (M1) | El calendario exporta con `ACTION_CREATE_DOCUMENT`, separador `;` y fila TOTAL |
| M5b Import | Hecho | Menu de la cabecera -> `Importar del PC`: `ACTION_OPEN_DOCUMENT` lee el archivo y la sesion decide que es: `config.json` (se valida con las reglas de compatibilidad y se guarda normalizado) u `operaciones.json` (se valida y se fusiona con las reglas R1-R4 del archivo). Mensajes `Tarjetas importadas: n` / `Operaciones importadas: n` / `El archivo no es un config.json ni un operaciones.json.` |

## Fase M6 — vigilancia en segundo plano (opcional, hecha)

`TradeWatchService` (foreground, tipo `dataSync`, canal propio `trade_watch`): consulta
posiciones cada 15 s y muestra en la notificacion `{n} posiciones · {pnl} USDT`. **Solo
lectura**: no abre, no cierra y no modifica nada. Se enciende y apaga desde el menu de la
cabecera (`Vigilar en segundo plano`).

## Fases siguientes (pendiente de verificar)

- Verificado en el telefono (19/11, DRY-RUN): la tarjeta muestra el selector de lote y
  `ENVIAR TODAS`; con `5 USDT` y `LONG` el contador pasa a `(1)`, la confirmacion lleva la
  fila `BTC_USDT · LONG` y el aviso de DRY-RUN, y al enviar queda
  `DRY-RUN: no se envio nada` + `simulada (no enviada)` sin abrir nada. El menu de la
  cabecera abre `Importar del PC` y `Vigilar en segundo plano`; al arrancar la vigilancia
  aparece el `ServiceRecord` de `TradeWatchService` con su canal `trade_watch` y el menu
  pasa a `Dejar de vigilar`. Sin crashes en logcat.
- Verificado en JVM: **292 tests, 0 fallos** (la mesa suma 134; `TradeTpslTest` 10 y
  `TradeDeskControllersTest` 8 son de estas fases). `lint` sigue con el unico error
  preexistente del chart.
- **La orden real de 5 USDT** (M2): DRY-RUN apagado, LONG y cerrar con el boton de la fila.
  Es el unico paso que mueve dinero y lo tiene que hacer el usuario.
- Falta recorrer con una posicion y una orden abiertas: TP/SL, BE, margen, cancelar,
  modificar y reverse solo estan cubiertos por los tests (no hay posiciones abiertas).
- Verificacion con las claves reales de posiciones y ordenes abiertas de los tres brokers
  (M1).


