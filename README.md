# Octopus DeFi Tracker

Android app for tracking crypto pairs, interactive price charts, multi-chain wallet balances, and transaction history. The app is built with Kotlin, Jetpack Compose, Hilt, Room, Retrofit, OkHttp WebSockets, MPAndroidChart, Coil, and DataStore.

## What The App Does

Octopus is organized around three main tabs plus the Trading Zone:

- `Pairs`: track USDT crypto pairs across **Binance spot, MEXC futures, Bitunix futures and BingX futures**, search symbols, view live prices, open detail charts, and review RSI divergence alerts from the bell icon.
- `Wallet`: save wallet addresses, inspect multi-chain token balances, copy/delete wallets, and refresh balances.
- `History`: inspect wallet transactions grouped by network using CoinStats wallet transactions.
- `Trading Zone`: real-money desk (positions, orders, history, calendar) for MEXC, Bitunix and BingX with the user's own keys, plus the quick order sheet reachable from the chart.

The detail screen includes candlestick charts, volume, Bollinger Bands, StochRSI, MACD, RSI divergence marks (`Bull`/`Bear` plus early `Pre-Bull`/`Pre-Bear`), moving averages and SMC overlays.

## Current Features

- Real-time pair tracking for Binance, MEXC, Bitunix and BingX: one live price socket per exchange, shared by the whole app, plus a selective REST fallback that only asks for what the socket does not cover.
- Search and add tracked crypto pairs (a pair is `(symbol, source)`, so the same USDT pair on two brokers is two rows).
- Pair detail screen with candlestick chart, live price updates (2 s in every timeframe while the screen is at least `STARTED`), volume, Bollinger Bands, StochRSI, RSI divergences, MACD, taker volume (Binance Futures for every source), moving averages and SMC structure/zones.
- Chart scroll-back: dragging to the left edge loads older candles (up to 10 000 per timeframe) while keeping your zoom and the highlight, with a history-start marker when the exchange runs out.
- Push alerts for RSI divergences (`Pre-Bull`/`Pre-Bear` early signals that upgrade to `Bull`/`Bear` on confirmation) across all four brokers, with a foreground monitor scanning every 60s across configurable timeframes (default `5m`, `15m`, `30m`, `1h`).
- Alerts bottom sheet behind the bell icon: unread dot, arrow icons per direction, tap-to-open chart on the alert timeframe, and mark-all-seen action.
- Saved wallet list backed by Room.
- Multi-chain wallet balances through CoinStats.
- Transaction history through CoinStats, grouped by network.
- Price alerts per pair, supporting LONG/SHORT targets or ranges, persisted per source and delivered by the foreground monitor, with a notification tone chosen from the system picker.
- Chart drawings, Fibonacci retracements, and LONG/SHORT position overlays persisted per symbol.
- Pan started on a locked Fibonacci or drawing overlay keeps the chart smooth from the current touch position.
- Pulse analysis sheet with multi-timeframe moving-average confluence, support/resistance, RSI divergence, sweep/reclaim, and market-structure context.
- Quick order sheet on the chart: multi-select brokers, shared margin/leverage, Aislado/Cruzado margin mode (MEXC sends it in the order; Bitunix and BingX change it on the account before opening), estimated liquidation price in the confirmation, and one batch send through the Trading Zone rules.
- Trading Zone: read positions, orders, balances and history from MEXC, Bitunix and BingX with the user's own keys, and write orders (open, close, TP/SL, break-even, margin, cancel, modify, reverse, batch) **always starting in DRY-RUN**, with a confirmation dialog per write and a local `trades.log`. Break-even carries a 5 bp anti-slippage buffer before rounding to the tick.
- Compose navigation with animated transitions.
- Dark Material 3 UI tuned for a trading/portfolio app.
- Splash screen with app branding.

## Tech Stack

- Language: Kotlin
- UI: Jetpack Compose, Material 3, Compose Animation
- Navigation: Navigation Compose
- Dependency Injection: Hilt
- Persistence: Room
- Networking: Retrofit + Gson and OkHttp WebSockets
- Async: Kotlin Coroutines and Flow
- Charts: MPAndroidChart through `AndroidView`
- Images: Coil
- Preferences: Jetpack DataStore Preferences
- Minimum SDK: 26
- Target/Compile SDK: 35 (edge-to-edge is enabled in `MainActivity`)
- Java/Kotlin target: JVM 17

## Project Structure

```text
app/src/main/java/com/defitracker/app/
|-- core/
|   |-- Constants.kt
|   `-- Timeframes.kt
|-- alerts/
|   |-- DivAlertNotifier.kt
|   |-- DivMonitorPrefs.kt
|   `-- DivScanService.kt
|-- data/
|   |-- local/
|   |   |-- AppDatabase.kt
|   |   |-- DivAlertDao.kt
|   |   |-- DivAlertEntity.kt
|   |   |-- PriceAlertDao.kt
|   |   |-- PriceAlertEntity.kt
|   |   |-- TrackedPairDao.kt
|   |   |-- TrackedPairEntity.kt
|   |   |-- WalletDao.kt
|   |   `-- WalletEntity.kt
|   |-- remote/
|   |   |-- BinanceApi.kt
|   |   |-- BinanceFuturesApi.kt
|   |   |-- BinanceTickerStream.kt
|   |   |-- CoinStatsApi.kt
|   |   |-- MexcFuturesApi.kt
|   |   |-- MexcTickerStream.kt
|   |   |-- dto/
|   |   `-- tv/
|   |       `-- TradingViewClient.kt
|   `-- repository/
|       `-- CryptoRepositoryImpl.kt
|-- di/
|   `-- AppModule.kt
|-- domain/
|   |-- model/
|   `-- repository/
|-- presentation/
|   |-- alerts/
|   |   |-- AlertsBottomSheet.kt
|   |   `-- AlertsViewModel.kt
|   |-- crypto_detail/
|   |   |-- Analysis.kt
|   |   |-- chart/
|   |   |   |-- ChartRendering.kt
|   |   |   |-- ChartSynchronization.kt
|   |   |   |-- ChartUpdates.kt
|   |   |   |-- ChartGestureController.kt
|   |   |   |-- ChartGestureMath.kt
|   |   |   |-- DrawOverlayRenderer.kt
|   |   |   |-- FibOverlayRenderer.kt
|   |   |   |-- MacdChart.kt
|   |   |   |-- PositionOverlayRenderer.kt
|   |   |   |-- PriceChartMainRenderer.kt
|   |   |   |-- PriceChartRenderState.kt
|   |   |   |-- PriceCombinedChart.kt
|   |   |   |-- RangeSelectionRenderer.kt
|   |   |   |-- RsiChart.kt
|   |   |   |-- SmcOverlayRenderer.kt
|   |   |   |-- StochRsiChart.kt
|   |   |   |-- TakerChart.kt
|   |   |   |-- TakerSeries.kt
|   |   |   |-- TailMerge.kt
|   |   |   `-- VolumeOverlayRenderer.kt
|   |   |-- ClosedCandleCache.kt
|   |   |-- CryptoDetailScreen.kt
|   |   |-- CryptoDetailViewModel.kt
|   |   |-- DrawOverlay.kt
|   |   |-- FibDrawing.kt
|   |   |-- IndicatorPrefs.kt
|   |   |-- IndicatorTail.kt
|   |   |-- MacdCalc.kt
|   |   |-- PositionOverlay.kt
|   |   |-- PriceAlertSheet.kt
|   |   |-- PriceFormat.kt
|   |   |-- RsiCalc.kt
|   |   |-- sheets/
|   |   |   |-- AnalysisSheet.kt
|   |   |   |-- DrawingToolsSheet.kt
|   |   |   |-- FibLevelsSheet.kt
|   |   |   |-- IndicatorsSheet.kt
|   |   |   |-- MaListSheet.kt
|   |   |   |-- PositionConfigSheet.kt
|   |   |   |-- SheetPrimitives.kt
|   |   |   `-- WideColorPicker.kt
|   |   |-- RsiDiv.kt
|   |   |-- Signals.kt
|   |   `-- Smc.kt
|   |-- crypto_list/
|   |-- transactions/
|   |-- tradedesk/          (Trading Zone)
|   |   |-- domain/        (pure rules + tests: TP/SL, break-even, sizing, liquidation,
|   |   |                   margin modes, rate gate, models)
|   |   |-- data/          (broker clients, keystore, config.json, trades.log)
|   |   |-- session/       (live session, broker gateway, key store holder)
|   |   |-- controller/    (the only code that writes to a broker)
|   |   |-- ui/            (TradeScreen, quick order sheet)
|   |   `-- service/       (read-only TradeWatchService)
|   `-- wallet/
|-- ui/theme/
|-- DeFiTrackerApp.kt
`-- MainActivity.kt
```

`core/Timeframes.kt` is the single catalog for interval labels, candle durations, Binance/MEXC/TradingView mappings, alert intervals, MA timeframes, taker support, and chart aggregation. Chart colors are centralized in `ui/theme/Color.kt` under `ChartColors`.

Developer documentation: `AGENTS.md` is the working contract for agents and contributors (rules, chart map, trade-desk rules, critical zones), with the details split into `docs/CHART_PIPELINE.md` (chart data flow, dataset rebuild gate, viewport, incremental indicator caches and their invalidation), `docs/DATA_SOURCES.md` (endpoints, sockets, cadences and cache costs), `docs/ALERTS_NOTIFICATIONS.md` (price alerts, notification channel per tone, sound URI rules), `docs/TRADE_DESK.md` (Trading Zone file map, money rules, broker quirks, `trades.log`, device verification) and `docs/DESIGN.md` (color/typography tokens, shared components, chart visual values and known visual debt). Build and device recipes: `docs/DEVELOPMENT.md`.

## Data Sources

The app currently has clients for several APIs:

- Binance: symbol search, ticker stats, prices, and klines.
- Binance WebSocket: `BinanceTickerStream` streams spot mini-tickers for live Pairs prices.
- Binance Futures: `BinanceFuturesApi` supplies unauthenticated taker buy/sell volume for the optional chart subpanel, for every source.
- MEXC Futures: perpetual contract list, REST tickers/klines, and `MexcTickerStream` for live futures prices and RSI divergence scans.
- Bitunix futures: contract list, REST tickers/klines, and `BitunixTickerStream` (a `PING` text frame every 20 s keeps the socket alive, and the trade channel builds the live candle bucket).
- BingX futures: contract list, REST tickers/klines, and `BingxTickerStream` (gzip binary frames decompressed in-app).
- TradingView: `TradingViewClient` uses a WebSocket chart session for the `TV` source, including timeframe resolution mapping and short-lived memoization.
- CoinStats: wallet balances and transaction history.

All four ticker sockets converge in `CryptoRepositoryImpl.observeLivePrices()`, which is **shared** (one socket per exchange for the whole app): collecting a cold copy opens a second one. The detail screen trusts the socket only while its tick is fresh (15 s) and falls back to REST otherwise.

### API Keys

The CoinStats API key is read locally from `local.properties` and exposed to the app through Gradle `BuildConfig`. This file is ignored by Git and must not be committed.

To configure it:

1. Copy `local.properties.example` to `local.properties` in the repository root.
2. Set `COINSTATS_API_KEY` to your CoinStats API key:

```properties
COINSTATS_API_KEY=your_coinstats_api_key
```

The build uses an empty value when the property is missing. Wallet and History show a configuration error until the key is added.

## Setup

### Requirements

- Android Studio Iguana or newer.
- Android SDK 35 installed.
- JDK 17. Android Studio's bundled JBR works.
- Internet access for Gradle dependencies and external APIs.

### Open In Android Studio

1. Open this directory in Android Studio.
2. Let Gradle sync finish.
3. Select the `app` configuration.
4. Run on an emulator or physical device running Android 8.0+.

### Command Line Build

The repository includes `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, and the wrapper properties. The wrapper is configured for Gradle 8.14.5.

```bash
./gradlew :app:assembleDebug
```

On Windows with JDK 17:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:assembleDebug
```

In this workspace, the debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Unit Tests

401 JVM unit tests (63 classes, no Robolectric) cover the pure chart math (RSI, MACD, SMC, signals, formatting), the incremental indicator tail and its cache key contract, the alert sound rules, and the whole Trading Zone domain (TP/SL and break-even, sizing, liquidation estimate, margin mode per broker, write payloads on the wire, batch and controller flows, `trades.log`, archive):

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

### Build, Install And Launch On A Device

The repo ships a helper that builds, installs with the right `adb -s <serial>` and launches the
app (pass the device explicitly: `adb devices` usually lists a wireless serial plus an mDNS
duplicate):

```powershell
./r -Device <adb-serial>
```

## Main Screens

### Pairs

Files:

- `presentation/crypto_list/CryptoListScreen.kt`
- `presentation/crypto_list/CryptoListViewModel.kt`
- `presentation/crypto_list/PairOrderRepository.kt`
- `presentation/crypto_list/components/CryptoPairItem.kt`

Behavior:

- Loads available USDT symbols from Binance (spot) and MEXC, Bitunix and BingX (futures).
- Adds/removes tracked pairs stored in Room, keyed by `(symbol, source)`.
- Refreshes prices selectively: only the pairs the socket does not cover (TradingView pairs, pairs without a tick for 30 s, pairs still at `0.00`).
- Receives live Binance spot and MEXC, Bitunix and BingX futures prices through reconnecting WebSocket streams.
- Bell icon with unread dot opens the alerts bottom sheet (RSI divergence history, timeframe filters, monitoring toggle, mark-all-seen).
- Tapping an alert navigates to the pair chart on the alert timeframe.

### Alerts (RSI Divergences)

Files:

- `alerts/DivScanService.kt`
- `alerts/DivAlertNotifier.kt`
- `alerts/DivMonitorPrefs.kt`
- `presentation/alerts/AlertsBottomSheet.kt`
- `presentation/alerts/AlertsViewModel.kt`
- `presentation/crypto_detail/RsiDiv.kt`
- `presentation/crypto_detail/RsiCalc.kt`

Behavior:

- Foreground service scans tracked MEXC futures pairs every 60s, sequentially with small delays to respect rate limits. Requires `POST_NOTIFICATIONS`; the service notification channel is silent (`IMPORTANCE_MIN`, no status-bar icon).
- Detects TradingView-style RSI divergences twice per scan: lookback 2 (early `Pre-Bull`/`Pre-Bear`, yellow) and lookback 5 (confirmed `Bull`/`Bear`, green/red). A confirmed signal upgrades the same alert row instead of duplicating it.
- Only fresh signals notify (pivot within the last 3 closed candles); history older than 7 days is pruned.
- Push and sheet taps deep-link to `crypto_detail/{symbol}/{source}?interval={interval}`.
- Monitored timeframes are configurable and persisted in DataStore (default `5m`, `15m`, `30m`, `1h`).
- Price alerts play the tone picked in the alert sheet: each tone gets its own notification channel (`price_alerts_<hash>`) and the previous tone channels are deleted. Divergence alerts use the system default tone.

### Crypto Detail

Files:

- `presentation/crypto_detail/CryptoDetailScreen.kt`
- `presentation/crypto_detail/CryptoDetailViewModel.kt`
- `presentation/crypto_detail/ClosedCandleCache.kt`
- `presentation/crypto_detail/IndicatorTail.kt`
- `presentation/crypto_detail/Analysis.kt`
- `presentation/crypto_detail/DrawOverlay.kt`
- `presentation/crypto_detail/FibDrawing.kt`
- `presentation/crypto_detail/IndicatorPrefs.kt`
- `presentation/crypto_detail/MacdCalc.kt`
- `presentation/crypto_detail/PositionOverlay.kt`
- `presentation/crypto_detail/PriceAlertSheet.kt`
- `presentation/crypto_detail/PriceFormat.kt`
- `presentation/crypto_detail/RsiCalc.kt`, `RsiDiv.kt`, `Signals.kt`, and `Smc.kt`

Behavior:

- Reads `symbol`, `source`, and optional `interval` from navigation arguments (alerts open the chart directly on their timeframe, and the last used interval is remembered when the argument is empty).
- Loads pair details and kline data from Binance, MEXC Futures, or TradingView depending on `source`.
- Receives Binance Futures taker buy/sell volume when the optional `C/V Taker` subchart is enabled and aligns it by candle time.
- Computes Bollinger Bands, moving averages, StochRSI, RSI, MACD, RSI divergences, SMC overlays, and Pulse inputs off the main thread where applicable.
- Every 2 s tick only the last point of each series is recalculated (`IndicatorTail`) and the SMC is reused while the closed candles do not change (`ClosedCandleCache`); the full history is recomputed on candle close, timeframe change or settings change.
- Dragging to the left edge asks the exchange for the previous candle batch (one at a time, up to 10 000 candles per timeframe) and marks the first available candle when the exchange has no more history.
- The quick order sheet (LONG/SHORT on MEXC, Bitunix and BingX) reuses the Trading Zone batch path, applies the chosen margin mode per broker and shows the estimated liquidation price in the confirmation.
- The drawn candle dataset is rebuilt only when the candle window, the interval or an indicator setting changes; otherwise the last point is patched in place. This is what keeps pan/zoom and new candles in sync.
- Filled/mitigated SMC zones are not drawn (only active zones, with dashed border and tag), and the chart reopens on the last timeframe you were watching.
- Paints confirmed (`Bull`/`Bear`) and early (`Pre-Bull`/`Pre-Bear`) RSI divergence marks, plus OKX-style text-only SMC tags (BOS/CHoCH/EQ/FVG) placed off candle bodies.
- Supports per-symbol drawings, Fibonacci retracements, LONG/SHORT position overlays, and price-alert configuration from the detail chart.
- Persists indicator visibility/configuration in DataStore, including moving-average type/period/timeframe/color/width, SMC toggles, Fibonacci settings, and overlay data.
- The Pulse sheet evaluates support/resistance zones, 21/50/200 MA confluence across 15m/1h/4h, fresh RSI divergence, sweep/reclaim, and latest structure.
- Uses MPAndroidChart in Compose through `AndroidView`.
- The candle countdown updates only its price-tag area; price/data refreshes remain independent.
- Chart subcomponents, synchronization, live updates, the `PriceCombinedChart` view, gesture controller, overlay renderers, and bottom sheets live in the focused `crypto_detail/chart/` and `crypto_detail/sheets/` packages; `CryptoDetailScreen.kt` keeps the main screen and Compose/AndroidView wiring.

Timeframe selection and exchange resolution use `core/Timeframes.kt`. Price formatting lives in `PriceFormat.kt`: chart, Pulse, and repository policies remain named separately because they preserve different existing output contracts. Chart and overlay colors use `ui/theme/Color.kt:ChartColors` without changing their visible values.

### Wallet Explorer

Files:

- `presentation/wallet/WalletScreen.kt`
- `presentation/wallet/WalletViewModel.kt`

Behavior:

- Saves wallets in Room.
- Loads balances from CoinStats by chain.
- Uses sequential calls with small delays to avoid API rate limits.
- Shows real API/auth/rate-limit errors instead of silently treating them as empty balances.

### Transaction History

Files:

- `presentation/transactions/TransactionsScreen.kt`
- `presentation/transactions/TransactionsViewModel.kt`
- `data/remote/dto/CoinStatsTransactionDto.kt`

Behavior:

- Uses CoinStats `/wallet/transactions`.
- Queries networks sequentially to avoid rate limits.
- Filters CoinStats `Fill` records because they are synthetic balance entries rather than useful user transactions.
- Groups transactions by network in the UI.

### Trading Zone

Files:

- `tradedesk/ui/TradeScreen.kt` (entry screen, event queue and dialogs)
- `tradedesk/session/TradeSession.kt` (foreground session) and `TradeSessionJobs.kt` (pollers)
- `tradedesk/controller/*` (the only code that writes to a broker)
- `tradedesk/data/broker/*` (MEXC, Bitunix and BingX private clients)

Behavior:

- Reads balances, positions, open orders, funding and history from the three brokers; the four bottom tabs are the same as the desktop app (Positions, Orders, History, Calendar).
- Writes go through `TradeBrokerGateway` with a confirmation dialog, a per-broker rate gate and **DRY-RUN on by default** on every cold start. DRY-RUN is never persisted; open/close are blocked while it is on, while TP/SL, break-even and margin pass through it.
- A transport failure is treated as an **unknown result**: the order is never re-sent automatically, and a read-only verification asks the broker what actually happened.
- Margin mode (Aislado/Cruzado) is chosen per quick order: MEXC carries it in the order (`openType` 1/2), while Bitunix and BingX store it per pair on the account, so the batch reads the current mode and changes it before opening, aborting that item with the broker error if the change is rejected.
- Keys are stored encrypted in the phone keystore (`tradedesk/data/keys/TradeKeyStore.kt`) and never reach a log, an error message or a notification.
- `config.json` (deck cards), `operaciones.json` (local operations archive, merged with R1–R4), `trades.log` (1 MB × 3 rotation) and the CSV export live under `filesDir/tradedesk/`.
- The optional `TradeWatchService` is a read-only foreground service: it shows open positions and PnL in a notification.

Full contract, broker quirks, cadences and the device verification recipe: `docs/TRADE_DESK.md`.

## Local Database

Room database:

```text
data/local/AppDatabase.kt
```

Entities:

- `TrackedPairEntity`
- `WalletEntity`
- `DivAlertEntity` (RSI divergence alerts with `PRE`/`CONFIRMED` status)
- `PriceAlertEntity` (point/range LONG/SHORT price alerts)

DAOs:

- `TrackedPairDao`
- `WalletDao`
- `DivAlertDao`
- `PriceAlertDao`

The database is version 7. `MIGRATION_5_6` adds the `price_alerts` table without touching existing data, and `MIGRATION_6_7` rebuilds `tracked_pairs` with the composite `(symbol, source)` primary key (new table → copy rows → drop → rename). `AppModule.kt` registers both, and keeps `fallbackToDestructiveMigration()` **only in debug builds** (`if (BuildConfig.DEBUG)`): in release a schema without a registered migration fails loudly instead of wiping local data. Every production-facing schema change needs an explicit, registered migration.

## Dependency Injection

Hilt module:

```text
app/src/main/java/com/defitracker/app/di/AppModule.kt
```

It provides:

- Retrofit API clients.
- Binance/MEXC WebSocket ticker streams and the TradingView WebSocket client through a shared OkHttp client.
- Room database and DAOs.
- `CryptoRepositoryImpl` implementation.

## Known Notes And Caveats

- Do not make aggressive parallel calls to CoinStats; it can hit rate limits quickly.
- Keep divergence scans sequential with delays; parallelizing MEXC kline calls risks 429s. Android requires the monitor's foreground service notification; its channel stays silent and icon-free by design.
- Some third-party wallet transaction feeds include spam/fake tokens. UI should display the data clearly, but future filtering may be needed.
- `MIGRATION_5_6` and `MIGRATION_6_7` preserve existing Room data (price alerts, and the composite `(symbol, source)` key on tracked pairs); the fallback can still wipe local Room data if a future schema change has no registered migration.
- API keys should not remain hard-coded for a public release.
- A price alert can end up silent if the saved tone stops existing (for example after the media provider reindexes its ids). The app deliberately does not probe or "validate" the URI: it has no media read permission and the sound is played by the system. Picking the tone again creates a fresh channel and fixes it.
- `MediaPlayer: NullPointerException: uri` lines in logcat come from MIUI/HyperOS and its hour-of-day notification sound, not from this app.

## Troubleshooting

### Wallet balances show empty

Check:

- `COINSTATS_API_KEY` is configured in `local.properties` and is valid.
- The address is a public wallet address supported by CoinStats.
- The API did not return 401/403/429.

The app now surfaces common CoinStats auth/rate-limit errors in UI state.

### Transaction history is empty

Check:

- The wallet is saved and selected.
- CoinStats supports the selected chain/address.
- CoinStats did not return synthetic-only records. `Fill` records are intentionally filtered.

### Price alert arrives silently

Check, in order:

- Settings -> Notifications -> Octopus -> "Alertas de precio": the channel matching the tone should exist and not be disabled.
- Pick the tone again from the alert sheet; the app creates a new channel per tone and deletes the old ones.
- Divergence alerts (`div_alerts`) use the system default tone by design; only price alerts carry the picked one.
- MIUI/HyperOS sometimes keeps the previous channel cached; toggling the tone forces a new channel.

### Build cannot find Java

Set `JAVA_HOME` to JDK 17. With Android Studio:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
```

### Build cannot find Gradle

Use the versioned wrapper from the repository:

```powershell
.\gradlew.bat :app:assembleDebug
```

The project uses Gradle 8.14.5 as configured in `gradle/wrapper/gradle-wrapper.properties`.

## License

This project is for demonstration and personal development use unless a separate license is added.
