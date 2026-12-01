# Plan: 7 fases de infraestructura y refinamiento

Ejecutado en orden, con tests al final de cada fase. Si algo queda en rojo no se avanza.

Estado: **las 7 fases ejecutadas; 413 tests / 63 clases / 0 fallos**.

## FASE 1 — CI (GitHub Actions)

- [x] `.github/workflows/android.yml` creado con el contenido pedido (YAML de 2 espacios)
- [x] YAML validado con PyYAML: 1 job, 7 pasos, triggers `push`/`pull_request` sobre `main`
- [x] Sin pasos de emulator ni `local.properties` (la key de CoinStats tiene default vacío)

## FASE 2 — Target/Compile SDK 35

- [x] AGP leído: **8.13.2** (>= 8.6.0) → se queda, no se sube a 8.7.3 ni a AGP 8.9+
- [x] `compileSdk = 35`, `targetSdk = 35`, `minSdk` sigue en 26
- [x] `enableEdgeToEdge()` en `MainActivity.onCreate`, antes de `setContent`
- [x] Insets revisados **en el teléfono**: Pairs (`screencap`), CryptoDetail (`screencap`) y
      Trading Zone (`uiautomator dump`, porque tiene `FLAG_SECURE`) nada tapado
- [x] README (Tech Stack) al día

## FASE 3 — `fallbackToDestructiveMigration` solo en debug

- [x] `di/AppModule.kt`: builder + `if (BuildConfig.DEBUG) builder.fallbackToDestructiveMigration()`
- [x] Release nunca borra datos por un schema sin migración
- [x] AGENTS.md (Database Notes) y README actualizados en el mismo cambio

## FASE 4 — Partir archivos legacy (solo movimientos verbatim)

- [x] `core/LiveCandleForm.kt`: `withLiveCandle`, `withFormedLiveCandle`, `monthStartUtc`
- [x] `CryptoDetailModels.kt`: `DetailSeed`, `CryptoDetailState`, `CandleData`
- [x] `PriceChartView.kt`: composable `PriceChart`, `cachedChartTypeface`, `OKXChartMarker`
- [x] Sin tocar el gate rebuild/patch-in-place ni `viewportKey()`
- [x] Compila; ViewModel 2167→2044 y Screen 2246→949; tests verdes tras cada movimiento
- [ ] **Pendiente de decisión del usuario**: `PriceChartView.kt` quedó en 1430 líneas y AGENTS.md
      §File Size pide < ~600 en archivos nuevos. Reportado, no improvisada la división.

## FASE 5 — Liquidación con mmr real + en filas de posiciones

- [x] `MarketContract.maintenanceMarginRate: Double? = null`: hoy **ninguno** de los tres
      brokers lo manda en el catálogo que ya se parsea, así que se deja `null` y no se
      inventa endpoint (contrato del usuario)
- [x] `TradeSizing.mmrFor(contract)` → 0,5 % genérico cuando no viene
- [x] QuickOrderSheet: liquidación por broker en la confirmación (con el contrato de ese broker)
- [x] Trading Zone: fila "Liq. estimada" en `TradeTabs.kt` (posición) y `TradePositionDialogs.kt` (TP/SL)
- [x] `TradeSizingTest` (5→10): `mmrFor`, dirección del efecto del mantenimiento

## FASE 6 — Modo de margen por broker + buffer BE configurable

- [x] `QuickOrderForms.items(..., marginModeByBroker)` + fila de pills por broker en la hoja
- [x] `modoEfectivo(broker)` manda en la confirmación (modo por broker y liquidación)
- [x] `TradeQuickOrderTest` (10→11): el override pisa al compartido (openType por broker)
- [x] `breakEvenPrice(position, long, slippagePct)` + `beSlippageFor(broker)` (MEXC 5 pb,
      Bitunix/BingX 8 pb, piso `BE_SLIPPAGE_PCT`)
- [x] Todos los call-sites usan el del broker: BE individual, BE en lote, botón del diálogo
      TP/SL y chip BE del chart
- [x] `TradeTpslTest` (13→16): colchón por broker, más colchón aleja el BE, sin colchón
      vuelve al valor anterior, redondeo hacia afuera intacto

## FASE 7 — Tests de visibilidad/geometría del renderer SMC

- [x] `SmcTagAnchorTest` (6→12): matriz de `smcTagTop` (entra / cruza arriba / cruza abajo /
      panel de altura cero / no depende del orden), `smcZoneRightEdge` con varias medias y
      `smcTagAnchor` con gap por defecto y custom
- [x] `docs/CHART_PIPELINE.md` §6 documenta la matriz

---

## Registro de hallazgos y decisiones

- **AGP**: 8.13.2 en el `plugins` de `build.gradle.kts`. No existe `gradle/libs.versions.toml`.
- **compileSdk 35 con Kotlin 1.9.22**: compatible, compiló sin cambios.
- **`fallbackToDestructiveMigration`**: AGENTS.md lo llamaba "last-resort development fallback";
  restringirlo a debug es más estricto, no una contradicción. Documento actualizado.
- **`PriceChartView.kt` (1430 líneas)**: la fase manda mover `PriceChart` verbatim y el resultado
  cruza el límite de AGENTS.md §File Size. Se deja el movimiento fiel y se reporta; dividirlo
  habría sido improvisar sobre un composable que la fase manda no tocar.
- **mmr del catálogo**: ninguno de los tres brokers publica la tasa de mantenimiento en los
  campos que la app ya parsea, así que la liquidación estimada usa 0,5 % genérico. Queda
  documentado el punto exacto donde enchufar el campo cuando se confirme su nombre.