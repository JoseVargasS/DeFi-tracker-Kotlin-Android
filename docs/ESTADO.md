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
| M1e Pantalla "Trading Zone" | Pendiente | Cabecera, deck sin enviar, tabs Posiciones/Ordenes/Historial/Calendario, `FLAG_SECURE`, item de navegacion |

Verificado hasta ahora: `./gradlew :app:testDebugUnitTest :app:assembleDebug` verde
(245 tests JVM, 92 de la mesa).

Falta para cerrar M1:
- Pantalla con el item "Trading Zone" en la navegacion inferior.
- `FLAG_SECURE` mientras la seccion esta visible.
- Carga de claves por broker desde la pantalla (las claves del PC no se copian).
- Verificacion en el telefono con las claves reales (posiciones, ordenes, saldos e
  historial de los tres brokers) y captura.

## Fases siguientes

M2 (abrir/cerrar con DRY-RUN y confirmacion), M3 (limite, TP/SL, BE, margen, cancelar,
modificar), M4 (lote, reverse, verificacion de resultado desconocido), M5 (CSV, import
del PC, pulido), M6 opcional (foreground service). Empiezan solo con la M1 verificada
en el telefono.
