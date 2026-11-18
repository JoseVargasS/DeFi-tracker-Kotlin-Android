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

## Fase M1 — mesa de solo lectura (en curso)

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
  lleva `FLAG_SECURE` a proposito.
- El primer arranque de la pestana se cerraba con `NoSuchMethodException:
  TradeViewModel.<init>` porque KSP no habia generado el factory de Hilt en un build
  incremental; un build limpio lo resuelve. Si vuelve a pasar, es eso y no la pantalla.
- Bitunix devolvia `code 1` ("A system error occurred.") al cargar las claves porque
  el cliente solo firmaba `tickers` y dejaba sin cabeceras `positions`, `open_orders`,
  `history`, `account` y `funding_rate`. Bitunix responde **ese** error cuando la
  peticion sale sin firma (con la firma mal devuelve `10007`), asi que todas las
  llamadas pasan ahora por `signedGet`, como `_get` en `bitunix.py`. Sin key (catalogo
  publico) el cliente no firma, igual que el escritorio.

## Fases siguientes

M2 (abrir/cerrar con DRY-RUN y confirmacion), M3 (limite, TP/SL, BE, margen, cancelar,
modificar), M4 (lote, reverse, verificacion de resultado desconocido), M5 (CSV, import
del PC, pulido), M6 opcional (foreground service). Empiezan solo con la M1 verificada
en el telefono.
