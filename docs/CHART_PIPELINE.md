# Chart pipeline: rendering, viewport and incremental indicators

Audience: any agent (or human) touching the price chart. Read this before editing
`CryptoDetailScreen.kt` (the `PriceChart` block), `chart/*`, `IndicatorTail.kt`,
`ClosedCandleCache.kt`, `MarketChart` wiring or the chart-related parts of the ViewModel.

State: chart snapshot and incremental Taker behavior verified against the working tree on
2026-11-23. Read current test counts from the test results, not from this line.

> Rules live in `AGENTS.md`. This document explains them: why each one exists, the
> measurements behind it, and how to verify it. If the two disagree, `AGENTS.md` wins.

---

## 1. Data flow

```
loadChartData() / syncTail() / tick loop (2 s, DETAIL_REFRESH_MS)
        -> CryptoDetailState                      (main thread, ViewModel)
        -> List<CandleData>.toChartComputation(...)   [Dispatchers.Default]
              fast path: IndicatorTail  -> series tails update; RSI divergences re-evaluated
              full path: everything      -> buildIndicatorTailState() cached
        -> ChartComputation
        -> PriceChart (CryptoDetailScreen `update` block)
              decides: rebuild dataset  OR  patch last point in place
        -> PriceCombinedChart.onDraw + chart/*Renderer
```

On a timeframe switch, a matching `chartSnapshots` entry first restores the stored
`ChartComputation` and related chart state; the normal `loadChartData` refresh then runs.
That warm render does not save or restore a viewport. The existing timeframe, gesture and
dataset rules below remain the source of truth. When enabled, RSI divergences are recalculated
against the candle window; the other listed series reuse their cached prefix and update the
final point.

The tick loop's **price** comes from the shared WebSocket (the live candle's close/high/low
and the volume bar); the REST only refreshes the 24h high/low/percent every 30 s and takes
over if the socket goes stale. The tick cadence itself did not change. Details:
`docs/DATA_SOURCES.md` §4.

The detail tick and the ViewModel's collector of the shared price flow are active only while
the detail destination is at least `STARTED`. Minimizing the app or leaving the detail cancels
these jobs (including in-flight analysis); returning resumes the same 2 s visible cadence.
Chart snapshots, indicator caches and viewport state remain in memory, so resume does not
rebuild the UI just to restart live updates. Resume also forces a fresh detail and candle
request to reconcile any time missed while Android suspended network access. If the forced
candle request fails, the existing candles stay visible, the screen marks them temporarily
stale, and one retry runs after 3 s while the chart is visible; minimizing cancels that retry.
If Pulse is open, its analysis refreshes on return.

`toChartComputation` is the only place that produces `ChartComputation`. Subcharts consume
`state` fields; the price chart consumes the same object plus its own dataset.

---

## 2. Golden rule: what is drawn == state candles of the current interval

If this breaks, the user sees any of: axis frozen, "previous TF" candles, vertical spikes,
marker showing a different date than the axis, Y labels disappearing. It has happened
before (`2c27abd`) and was fixed in `260562b`.

The gate lives in the `PriceChart` update block and must keep all four conditions:

| Piece | Meaning |
|---|---|
| `viewportKey()` (in `CryptoDetailScreen.kt`) | `symbol + interval + size + firstTime + lastTime`. Changes on new candle, window shift, TF or symbol. |
| `intervalChanged` | `state.selectedInterval != lastCandleInterval` (the interval actually painted). |
| `tfSwitching` | `isLoading && isNewDataset && candles.isNotEmpty() && intervalChanged` — the state still carries the previous TF candles; do **not** paint them. |
| `datasetStale` | `chart` candle dataset `entryCount != state.candles.size`. |

```kotlin
val rebuildData = !tfSwitching && (
    isNewDataset || lastPrefsKey.value != prefsKey || intervalChanged || datasetStale
)
```

Rules:

- `state.candles` is **always in ascending time order** (oldest first, newest last). The
  chart indexes candles by position, the SMC walks them as a timeline and the tail sync
  appends to the end, so a non-chronological list reverses the time axis, saturates the SMC
  and makes every refresh append duplicates and shift the chart left. Sources that deliver
  candles newest-first (Bitunix, BingX) are sorted by the repository
  (`ascendingRows()` in `FuturesKlineMapping.kt`); see `docs/DATA_SOURCES.md` §5.
- `state.candles` must end with the **in-progress bucket**, not the last closed candle. The
  2 s tick decides "a candle closed" with `now >= last.time + duration`; if the last candle
  is already closed, every tick runs `syncTail` and the third one forces a full reload. The
  source that omits it (Bitunix) gets a flat live bucket from `withLiveCandle`.
- The live bucket of Bitunix is **not** flat: it is built from the WS `trade` channel
  (`BitunixLiveBuckets` in the repository, read by the 2 s tick). The O/H/L/C/V come from the
  real trades of the bucket, so the candle in progress is drawn with its true shape instead of
  a line at the previous close. The bucket only applies when its start time is the last
  candle's time; otherwise the tick falls back to the previous flat behaviour.
- Never patch in place while `tfSwitching` (the in-place branch is guarded with `!tfSwitching`).
- `updateLastCandleInPlace` writes only when `ds.entryCount == state.candles.size`
  (`ChartUpdates.kt`). Do not relax it back to `>`, that is what wrote today's price into a
  foreign index and produced the spikes.
- Do not "simplify" the key back to `symbol+interval`. It is the regression that froze the
  chart: new candles arrived in state but never reached the dataset.
- `alignViewportXWith(force = ..., ...)`: offsets are recalculated only when the content
  **rectangle** can actually change — the price chart passes `!keepZoom || prepended > 0`
  (first mount / new TF-pair / history prepend) and a subchart passes `firstMount`. It used to
  be `isNewDataset`, which is true on every candle close: the price chart, four subcharts and
  the offsets were reset once per minute and the whole stack flashed. A candle close keeps the
  same margins, so there is nothing to recalculate.
- A subchart at a candle close does **not** rebuild its `LineData`/`BarData`: the series grew
  exactly one point at the end (`tailGrewByOne`, `chart/ChartResizeMath.kt`), so the last drawn
  point is replaced and the new one appended (`syncTail` / `syncStackedTail` in
  `ChartUpdates.kt`). A rebuild replaces the data object, which resets offsets and highlight and
  repaints the sub. Anything else (TF, pair, history prepend, a jump larger than one) still
  rebuilds.

---

## 3. Viewport contract

- The price `CombinedChart` is the X source of truth; subcharts copy its `matrixTouch`
  (`syncViewportFrom`) and reset their own Y.
- New dataset (first mount or new TF): `applySyncAndInitialZoom(resetViewport = true, ...)`
  → initial window = `INITIAL_VISIBLE_CANDLES` (100) candles, fitted Y.
- Same dataset: `keepZoom` restores the user matrix; if the user is at the right edge,
  the matrix is shifted by `delta × px per candle` so the live edge stays visible.
- History on demand: a pan/pinch that leaves `lowestVisibleX < max(100, 1.5 × visible
  width)` asks the ViewModel for the previous batch. The trigger lives in
  `refreshTouchMatrix`, which only runs on gestures — never on the first paint, where the
  initial zoom is not applied yet and `lowestVisibleX` is 0 (firing there opened the chart
  in the past). The batch is prepended by time (`mergeOlderCandles`, no duplicate at the
  seam) and the viewport is preserved by `prependMatrixValues`: the zoom is rescaled by
  `(new - 1) / (old - 1)` and the matrix is shifted by `prepended × px per candle`, so the
  user keeps looking at the same candles with the same zoom. `MSCALE_X` is MPAndroidChart's
  zoom over a base of `contentWidth / (n - 1)` pixels per candle, **not** pixels per candle
  itself: shifting by `delta * MSCALE_X` over-shoots by `(n - 1) / contentWidth`, and not
  rescaling the zoom pulls the chart back by that factor on every prepend.
- One batch at a time (`olderLoading`) with a 1.2 s cooldown, and a per-TF "exhausted"
  flag stops asking after the exchange successfully returns nothing. A **failed** request
  is not "nothing": `getOlderKlines` returns `null` on error and the ViewModel leaves the
  flag alone, so the next gesture retries; treating a timeout/429 as empty used to kill
  scroll-back for that TF until the timeframe changed. Both the flag and the job reset on
  a pair/TF/source change.
- The requested edge is `first.time + bucket duration` for aggregated TFs (calendar 5d/2w
  and MEXC with factor > 1), so the whole edge bucket is refetched; the merge drops the
  repeated edge candle. Aggregated buckets are never half-rebuilt.
- Hard cap of `MAX_HISTORY_CANDLES` (10 000) candles in memory: at the cap no further
  batch is requested, and a batch that crosses it keeps the newest 10 000.
- True exhaustion (`historyExhausted`, mirrored into `CryptoDetailState`) paints the start
  of the data: `drawHistoryStart` puts a chip with the Twemoji sauropod
  (`res/drawable/ic_dino_history.xml`, source in `docs/assets/`) and "Aquí empieza todo"
  **to the left of candle 0**, only while that candle is on screen. The chip never covers
  candle 0: when the candle sits at the left edge there is no room in the pane
  (~57 px vs ~190 px wide) and the chip slides out into the chart's left axis margin,
  partially cropped. Hitting the 10 000 cap is **not** exhaustion and paints nothing.
- The "back to live" button (`jumpToLiveEdge`) restores both axes: it pans X to the last
  candle **and** resets the Y matrix (`MSCALE_Y = 1`, `MTRANS_Y = 0`) while
  `fitYAxisToCandles` re-fits the axis to the candles that will be visible
  (`highestVisibleX - lowestVisibleX`). Panning only X brought the user back to the current
  time at the price level they had scrolled to.
- Prepending bumps `closedCandleVersion` (SMC + tails are recomputed whole) and shifts the
  taker series indices by the prepended count: `takerBuy`/`takerSell` are keyed by candle
  index, so without the shift the subchart painted bars on the wrong candles. Old candles
  have no taker (the Binance Futures endpoint has no `endTime`); that is expected.
- A `force` reload of the **same** pair/TF/source keeps the older candles already loaded
  (merge by time); a new pair/TF/source starts clean.
- TV does not paginate: it asks for `countback = min(size × 2, 20 000)` and the merge
  decides whether that was the end.
- The in-progress candle is already formed **before the first paint**
  (`withFormedLiveCandle`): the Bitunix socket bucket when its `startMs` matches the last
  candle, otherwise the price already in hand. Painting a flat candle and waiting for the
  2 s tick is the regression that made every TF switch look like a bug. It only touches the
  candle whose time is the **current bucket** (`Timeframes.bucketStartMs`): if the series
  has gaps (or the exchange/socket is behind) the last candle is closed and its
  close/high/low must not move.
- `applySyncAndInitialZoom` repositions inside `post { }`. Anything that repositions the
  matrix must not race with that block (see §7).
- **Panel resize (the drag dividers) never touches data.** While a divider is being dragged
  only the heights change: the price chart and every subchart early-return from their update
  block (`resizing`), so no dataset, no offsets and no viewport matrix is recalculated. When
  the finger lifts, one normal pass re-syncs the stack (`syncSubFrame` + `alignViewportXWith`
  with `force = false`). Rebuilding mid-drag reset the offsets on every frame and the stack
  jumped under the finger.
- The divider math is pure and unit-tested (`chart/ChartResizeMath.kt`,
  `ChartResizeMathTest`): `weightDeltaForDrag(dyPx, containerPx, totalWeight)` divides by the
  **measured** height of the container that actually holds the weights (not the whole screen)
  and `splitWeightDelta` clamps once against both panes' min/max. The old code divided by the
  full chart area (so the border lagged the finger, which felt stuck) and clamped twice in
  sequence (so one pane could end outside its own limit). The divider itself is a
  `draggable` in a 24 dp strip (`sheets/SheetPrimitives.kt`, `DIVIDER_H`); `detectDragGestures`
  inside the scrollable column lost the first movement. The `tight` (scroll) mode of the subs
  is frozen from `onDragStart`, otherwise crossing the threshold mid-gesture re-arms the
  layout and the stack jumps.
- The **last** sub panel always has a closing handle below it, fixed at the bottom of the subs
  box (outside the scroll column, so it is always reachable). Its divider above only trades
  height with its neighbour, so without the closing one the bottom panel could not grow
  against the price chart at all. Dragging it down grows the last panel and shrinks the price
  by the same weight while all the other panels keep their size.
- A reload of the **same** pair/TF/source with candles already on screen is silent: the
  ViewModel only sets `isLoading` for a new context (`cachedSnapshot == null && !silentReload`),
  and the progress bar / error line float over the stack instead of being laid out inside the
  column. A bar that participates in the layout shrinks every chart by 3 dp when it appears and
  the stack jumps on each tail repair.
- Last used timeframe is remembered in `IndicatorPrefsRepository.lastChartInterval`
  (written in `loadChartData`, read in the ViewModel `init` when the nav argument is empty).
  It is in-memory only by design.

---

## 4. Incremental indicators (the "point 6" work)

Three cache layers. They are keyed by content/configuration, never by `isLoading` alone.

### 4.0 Per-timeframe chart snapshots

`CryptoDetailViewModel` keeps the three most recently used `(source, symbol, TF, prefs)`
snapshots in memory. A TF switch restores its candles, computed series, taker bars and
history-exhausted state immediately, then refreshes the exchange data. The cache exists only
for the lifetime of this ViewModel; it is lost when the ViewModel is cleared/recreated or
the process dies.
The snapshot is a data/calculation warm start: it does not save a viewport or change the
existing first-mount, timeframe-switch, pan, zoom, highlight or gesture behavior. The normal
candle refresh path still runs after restore; this cache does not promise to skip the main
chart's network/repository refresh.

When a tail seed exists, refreshed candles have the same closed history and required extra-TF
candles match, the snapshot's `IndicatorTailState` is rebased to the current
`closedCandleVersion`. BB, RSI, RSI-MA, StochRSI, MACD and chart-TF MA series reuse their
cached prefixes and update their live point. When enabled, RSI divergences are still
recalculated against the candle window: they depend on the live candle and are intentionally
not tail-cached (§4.6). A changed closed candle, history window, indicator preference or extra-TF input, or
missing tail seed, falls back to the full indicator computation. Force refresh bypasses the
warm restore. Keep the LRU bounded: a full `ChartComputation` retains several aligned series
for each candle.

These snapshots do not replace the `IndicatorTail` or `ClosedCandleCache` contracts below;
they provide a reusable base for TF switches while those caches continue to serve tick updates.

### 4.1 `ClosedCandleCache<T>` (`ClosedCandleCache.kt`)

Single-value cache for whatever depends only on **closed** candles. Today: the SMC
(`smcFor(...)`), key `"$symbol|$interval|${prefs.smcSignature()}|$closedVersion"`.

### 4.2 `IndicatorTail` (`IndicatorTail.kt`)

Recomputes only the last point of BB, RSI, RSI-MA (signal), StochRSI (K and D), MACD
(line/signal/hist) and the chart-TF MAs.

`IndicatorTailState` is the state **at index n-2**:

| field | used by |
|---|---|
| `bbSum`, `bbSumSq` | Bollinger rolling sums |
| `rsiAvgGain`, `rsiAvgLoss` | Wilder RSI |
| `rsiMaSum` | RSI signal line rolling sum |
| `macdFastEma`, `macdSlowEma` | MACD EMA12/EMA26 |

The series prefix comes from the cached `ChartComputation`; only the last element is
replaced (`series.subList(0, size - 1) + (lastIndex to value)`).

### 4.3 Tail key

```kotlin
indicatorTailKey(symbol, interval, prefs, closedVersion, candles)
  = "$symbol|$interval|${prefs.prefsKey()}|$closedVersion|${candles.size}|${candles[size-2].time}"
```

- The live candle (index `n-1`) is deliberately **out** of the key: its close/high/low is
  exactly what the tail recomputes.
- The time of candle `n-2` is **in**: other-TF MAs are aligned by time, so a retimed closed
  candle must invalidate.
- `IndicatorTailKeyTest` locks the contract (same key on a tick, different key on symbol,
  interval, any indicator pref, version, size or a retimed/closed candle).

### 4.4 Invalidation — all points, no exceptions

`closedCandleVersion++` in:

1. `updatePrefs` (any indicator setting),
2. `loadChartData` (new dataset / reload),
3. `syncTail` **only when `merge.closedChanged`**: a closed candle was rewritten or a
   new one arrived. A correction of the live candle alone is applied without bumping
   (the in-place patch writes its O/H/L/C and the SMC/tails do not depend on it),
4. `refreshExtraMas` when extra-TF candles actually changed (other-TF MA alignment),
5. `refreshExtraTfIfBucketsRolled` when a higher-TF extra (SMC confluence or other-TF MA)
   actually changed after its bucket closed.

The tail no longer discards a merge because "same size and same last time": the REST can
correct the live candle's O/H/L without bringing a new bucket, and that is exactly the case
that used to leave the 1h/4h wick stale. `mergeTail` (`TailMerge.kt`) is the pure contract
(`TailMergeTest`).

**Candles travel with their interval.** During a timeframe switch `selectedInterval` changes
the moment you tap, but `state.candles` still belong to the previous interval until the
network answers. `CryptoDetailState.candlesInterval` (`CryptoDetailModels.kt`) is the
interval those candles belong to, and it is written **in the same `copy()`** as the candles —
`withComputation(comp, interval)` is the only function that writes them, so there is exactly
one place to keep the invariant. `syncTail` reads it and bails out when
`candlesInterval != selectedInterval`: no tail of the new interval is ever merged over
candles of the old one, and the tick records the interval of the candles it writes (not the
UI selection) so a warm snapshot can't be stored under the wrong timeframe key
(`CryptoDetailStateTest`). The first attempt at this was a spacing heuristic inside
`mergeTail` ("the step between the last two candles divides the timeframe"): it only saw
finer cadences, needed two candles, misfired on legitimate gaps, and left the same hole in
the other two "merge by time" paths. A state that says what it holds cannot.

**Live-candle repair cadence.** `syncTail` also runs every `LIVE_REPAIR_MS = 30_000L`
while the current bucket is open (`startUpdates`), with the uncached `getLatestKlines`
(10 rows). The 2 s price tick is not slowed and does not hit the network: it only samples
the socket. Without this periodic repair the in-progress candle is built from 2 s samples
alone and loses every spike between ticks on **every** timeframe (1h just makes it obvious).
`loadChartData` runs one tail at the end for the same reason: `getKlines(forceRefresh =
false)` can serve a 30 s-old cache, so the freshly loaded live candle gets corrected at once.

**Higher-TF extras are refreshed per bucket, not per tick.** `extraSmcCandles` and
`extraTfCandles` are requested again when `Timeframes.bucketStartMs(tf, now) >
extraFetchedBucket[tf]` (`extraTfNeedsRefresh`, `ExtraTfRefreshTest`). Before, they were
frozen at load time, so an FVG/OB of 1h/4h mitigated later kept producing confluence for
hours. The refresh runs inside `syncTail` (so at most once per 30 s) and uses
`forceRefresh = false`.

Symbol and interval live in the key. The version travels **with the candle snapshot**
(`closedVersion` parameter of `toChartComputation`): if `syncTail` bumps while a tick is
computing, the old snapshot cannot be stored under the new key.

### 4.5 When the tail gives up

`recomputeIndicatorTail` returns `null` and the caller runs the full computation. Reasons:
series shape mismatch, `buildIndicatorTailState` returns null (`n < 27` today), EMA MA line
too short for a previous value, etc.

**MACD edge:** with exactly `slow + signal - 1 = 34` candles the series has **one** point,
and at that index DEA is the *seed* (mean of 9 DIF), not an EMA step, so it cannot be
derived from the state. The tail recomputes only the full MACD in that case (cheap, correct,
covered by tests for n = 33/34/35/36).

### 4.6 What must NOT be cached

**RSI divergences.** `fractalPivots` confirms pivots in `[lookback, n-6]`, and the pivot at
`n-6` uses the window `[n-11, n-1]`, which includes the live candle. Moving only the last
candle changes the confirmed list (measured: 8 / 1600 random cases). `RsiDivLiveCandleTest`
proves it; keep both variants (`RSI_DIV_LOOKBACK` and `RSI_DIV_EARLY_LOOKBACK`) live.

### 4.7 Known costs (do not "fix" blindly)

- The tail still copies list references per series per tick (O(n)); what it removes is the
  arithmetic and the `Pair`/boxing allocations.
- SMA tails compute the window sum directly (20/200 closes), not the rolling accumulator:
  the difference is far below the 1e-9 test tolerance but it is not bit-identical.

### 4.8 The taker series is network-fed, not computed

`C/V Taker` does not belong to `ChartComputation`. It comes from Binance Futures klines
(`fapi/v1/klines`), aligned to candle **open time** — the tail sync shifts the list, the
timestamps do not — and it is cached by candle time in `takerCache`.

It used to come from `futures/data/takerlongshortRatio`, which only publishes **closed**
buckets: the in-progress candle never appeared in the subchart. The klines endpoint
carries the partial candle, so the live bar exists on every timeframe.

Its network cadence is `Timeframes.takerRefreshMs` (2 s on 1m/5m up to 60 s on 2h+).
The bar itself grows locally on every tick; the call only corrects the buy/sell split.
See `docs/DATA_SOURCES.md` §6.

`Vol Delta` is an alternate view in the same subchart slot as `C/V Taker`; the two
preferences are mutually exclusive. It derives `buy - sell` from the already cached taker
series and draws positive/negative bars around zero. Like `C/V Taker`, its dataset has
**one bar per candle** (`buildVolDeltaBars`, `VolDeltaBars.kt`): a candle with no taker row
yet is a zero-height bar on the zero line — invisible but present, so the bar count always
matches the candle count and every bar sits centered under its candle. A single
`BarDataSet` with one color per entry (green/red by sign); two datasets would let
MPAndroidChart group the bars and shift them off their candle (`VolDeltaBarsTest`).
It has no moving average. It does not add a request or run on the 2 s price tick; it
recalculates only when the taker data is synced, and its series is included in the chart
snapshot for warm restore.

**The series is always aligned by candle time, never by stored position.** `takerSeriesFor`
(`TakerSeries.kt`) rebuilds `buy/sell/volDelta` from `takerCache` against the current candle
list, and `takerRevision` is the single repaint trigger (`TakerSeriesTest`):

- `syncTaker` aligns from the cache **first**, with no network; a 429 or timeout no longer
  leaves the bars shifted. The network only corrects the buy/sell split afterwards.
- `loadOlderHistory` bumps `takerRevision` after the prepend, even if the backfill failed
  and the list size did not change: every index moved.
- Warm restore does **not** copy the snapshot's taker lists (they are indexed to the
  snapshot candles). It restores the cache by time (`restoreTakerCache`) and rebuilds the
  series against the merged candles, which may be longer.

When `loadOlderHistory` prepends a page, that page has no taker in the cache yet, so the
left half of the subchart would have no bars. `backfillTaker` requests the missing range
(Binance Futures, 500 per call, up to 8 pages) and rebuilds `buy/sell/volDelta` for every
candle; if the request fails the prepend still happens, the series is re-aligned by time
and the next gesture retries.

### 4.9 Early divergences expire

`mergeConfirmedAndEarly(confirmed, early, lastIndex)` keeps an early ("Pre") divergence
only while its confirmation window is still open:

```kotlin
e.idx2 + RSI_DIV_LOOKBACK > lastIndex
```

When the window has been evaluated and the divergence did **not** confirm, it is dropped
instead of staying painted forever. The confirmed list is untouched by this rule.

---

## 5. Invariant → symptom

| Broken invariant | What the user sees |
|---|---|
| rebuild gate missing `intervalChanged` / `datasetStale` | previous TF candles, frozen axis, price tag moving alone |
| in-place patch on a mismatched dataset | spikes, wicks across the whole chart |
| `tfSwitching` painting while loading | squeezed chart, candles crowded to one side |
| viewport offsets recalculated per tick | panes jump mid-gesture, crosshair misaligned |
| tail key missing a closed-candle change | stale indicator until the next candle close |
| tail caching divergences | a divergence that never disappears (or appears late) |
| `alignViewportXWith(force = true)` on ticks | `setViewPortOffsets` thrash, subchart misalignment |

---

## 6. Guarded tests (never weaken, add cases instead)

| Test | Guards |
|---|---|
| `IndicatorTailTest` (6) | tail == full within 1e-9 for 12 series; sizes/indices/history; n=34/36 edge; MACD 33..36; extreme trends |
| `IndicatorTailKeyTest` (9) | the key contract in §4.3 |
| `RsiDivLiveCandleTest` (2) | divergences depend on the live candle; the change is the `n-6` pivot; it fails if it finds no case at all |
| `MeasureContextKeyTest` (3) | the measure survives a new candle and dies when the window rolls (see §7) |
| `ClosedCandleCacheTest` (3) | cache hit/miss semantics |
| `RsiCalcTest`, `MacdCalcTest`, `SignalsTest`, `SmcTest`, `RsiDivTest` (5) | the pure math the chart depends on |
| `DrawOverlayCodecTest` (4) | drawing overlay persistence codec (text annotations included) |
| `ChartHighlightTest` (6) | highlights carry a real `dataIndex` (`setDataIndex`, never the 3-arg constructor), so `CombinedData` lookup cannot throw (§3) |
| `LiveCandleBucketTest` (10) | the synthesized in-progress bucket: phase, UTC month start for `1mo`, no-op for sources that already publish it, and the candle already formed before the first paint |
| `PriceFormatTest` (4) | the chart decimal bands (`priceDecimals`, `formatRepositoryPrice`) |
| `FuturesKlineMappingTest` (4) | `ascendingRows()` / `toAscendingRows()` keep Bitunix and BingX pages chronological |
| `TradingViewBarTest` (4) | `tvBar()` accepts 5- and 6-field bars (dominance has no volume) |
| `LivePriceFeedTest` (7) | the socket freshness guard: a dead socket must fall back to REST instead of freezing the price |
| `ChartIntervalsTest` (14) | the timeframe mapping and the calendar aggregation shared by the chart and the alert scanner (the scanner must ask for the same candles) |
| `SmcTagAnchorTest` (12) | tag geometry (§7): `smcZoneRightEdge`, `smcTagAnchor` (default and custom gap) and the `smcTagTop` matrix — the tag sits on top of its own box without stretching or stacking, and a tag that does not fit the visible panel is simply not drawn |he same candles the chart shows), plus the Y fit range and the history merge/prepend math |
| `ChartResizeMathTest` (9) | the drag divider (§3): a 40 px drag moves the border 40 px against the measured container height, one clamp respects both panes' min/max, and `tailGrewByOne` only accepts "same pair/TF, same left edge, exactly one more point" |

Any change to the tail, the gate or a series shape must keep these green; if a new series
is added, extend `IndicatorTailTest` with its last-value comparison.

---

## 7. High-risk zones (read twice before touching)

- **`PriceChart` update block** in `CryptoDetailScreen.kt` — the rebuild gate and the
  in-place branch. It is the single place where the chart can be desynchronized.
- **`viewportKey()`** — changing it silently changes rebuild frequency and correctness.
- **`applySyncAndInitialZoom`** — repositioning happens in `post { }`; do not reorder the
  calls around `chart.data = ...`, `notifyDataSetChanged()` and the matrix restore.
- **`alignViewportXWith`** — offsets vs margins: it passes *margins* to
  `setViewPortOffsets`, and passing `contentBottom()` there collapses the rect. The `force`
  flag must stay tied to a real rectangle change (§2): `isNewDataset` fires on every candle
  close and resetting the offsets there flashes the whole stack once per minute.
- **The `resizing` fast-return in the chart update blocks** — while a divider is dragged only
  the height changes. Removing the guard or rebuilding data there re-arms the offsets every
  frame and the stack jumps under the finger. Do not replace it with a data key: the guard is
  about the gesture, not the candles.
- **`tailGrewByOne` + `syncTail`/`syncStackedTail`** — the sub tail patch assumes the drawn
  dataset is exactly one point short and that the last drawn point is the live candle. If a
  series can shrink, reorder or gain more than one point, it must fall back to the full
  rebuild; `ChartResizeMathTest` is the contract for the predicate.
- **`updateLastCandleInPlace` / `updateLastMAInPlace`** — index arithmetic on live datasets.
- **`SmcOverlayRenderer` mitigated zones** — filled/mitigated zones must stay **hidden**
  (explicit user requirement). Only active zones are drawn, with a side-coloured dashed border
  and a stronger fill on the order block than on the FVG. A zone without confluence keeps its
  dark chip (`OB·<TF>` in the side colour, `FVG·<TF>` in neutral grey), placed **outside to the
  right of its own box** (`xe + 4`, clamped to `contentRight - tw - 4`); when it does not fit it is dropped
  instead of being stacked on the bottom.
- **One SMC label per confluence group** — a zone covered by a confluence band does not repeat
  its own chip. Both FVG bands (`FVG·<TF>+…`) and OB bands (`OB·<TF>+…`) use the same unified
  dark chip placed outside to the right edge of the band, wrapping to two lines when horizontal
  space is tight. FVG confluence bands are drawn **before** the zone boxes (same layer order as
  the OB bands): drawing them after made every group look like two stacked rectangles with the
  chip over the candles. Both band types reach the **live edge** (`candles.size - 1`), not the
  `endIdx` frozen when the band was detected — the OB band and its chip used the frozen index, so
  the band came up short of the live edge (the zone boxes stuck out past it and read as a rectangle
  nested in another, darker) and its chip sat mid-chart on top of the candles, which got worse on
  horizontal zoom. `+OB` on an FVG band is real: `detectFvgConfluenceMultiTF`
  receives the own zones and passes the order blocks to `markObOverlap`.
- **A tag lives centred on the right side of its own rectangle** — `drawBoxTag` uses
  `smcTagY(topY, botY, th, contentTop, contentBottom)`: the chip centres on its zone's height
  (`(top+bottom)/2 − th/2`) and is clamped into the panel, so it follows its zone on a vertical
  pan instead of dying at the edge; it only returns null when the chip is taller than the panel.
  Horizontal behaviour is unchanged: two-line wrap and clamp to `contentRight`, the same as the
  FVG confluence chips, which are the reference. `smcTagY` is part of `SmcTagAnchorTest`.
- **SMC tags anchor outside the candle, never on it** — `pointValuesToPixel` returns the pixel of
  the candle's **centre**, not its border. The zone box therefore used to stop at the centre and
  the candle stuck out half a body past it (it read as an extra painted strip), and the tag
  started 4 px right of the centre, i.e. on top of the last candle. Every place that draws a zone
  or a confluence band now goes through `smcZoneRightEdge(endX, halfBar)` for the box and
  `smcTagAnchor(...)` for the tag, which adds `SMC_TAG_GAP = 10f` of air after the border.
  `halfBar` is measured once per frame from two transformer points, so it follows the zoom.
  `drawSmcForeground` clips to `width` instead of `contentRight` so a tag that reaches the right
  edge is still drawn. `smcTagAnchor`/`smcZoneRightEdge` are the contract: `SmcTagAnchorTest`.
- **One chip in the whole chart** — every single-line tag (axis prices, MA timeframes, crosshair,
  measure tool, drawings, planned positions, volume POC, RSI divergence) is drawn through
  `drawChartChip` (`chart/ChartChips.kt`): one radius (4f), one text pad (7f), the baseline
  vertically centered, and the paint's `textAlign` decides whether the text is left/center/right.
  BOS/CHoCH/EQH/EQL use the same helper, so structure labels carry the dark chip too. The
  exceptions that keep their own geometry are the deliberate ones: the two-line live-price pill,
  the history-start chip (dinosaur icon), the `+` quick-order button, the two-line crosshair
  price/percent tag, the broker TP/SL/BE touch chips (they are buttons, sized in dp), and
  `drawBoxTag` (SMC two-line, anchored to the top of its own rectangle).
- **OB multi-TF** — the higher TFs (up to 5) are fetched when the OB layer is on, not only for
  the FVG. `detectObConfluenceMultiTF` looks for an order block of a higher TF that overlaps a
  live OB of the chart: the overlap is drawn as a grey band under the box (same idea as the FVG
  confluence). A higher-TF OB that touches none of your OB is not drawn: it has no candle index
  in this chart, so there is nowhere to put it. No level is clamped to the pane edge either: a
  BOS/CHoCH, EQH/EQL or liquidity level whose price is outside the visible range is not drawn (a
  line glued to the border reads as a level that is not there), and every liquidity line that is
  drawn carries its tag — when the tag does not fit, the line is dropped too.
- **`IndicatorTail` key/state** — a false cache hit shows a stuck indicator until close.
- **The measure tool (`rangeSelection`)** — it is stored by candle index, so it survives a
  new candle (the last one) but dies when the window rolls (the first candle changes),
  the pair changes or the TF changes. `measureContextKey` (`chart/MeasureContext.kt`) is
  that contract; clearing it on every `viewportKey()` change makes the drawing vanish on
  every candle close. Do not "simplify" it by keying on `viewportKey()`.
- **Broker position overlays and quick-order control** are exchange data/actions, distinct from
  saved local `PositionOverlay`s. The current-price tag is the single control: tapping it
  expands a same-colour `+` segment attached to its left, and only that segment opens the
  quick-order sheet. Tapping the tag itself must not open the crosshair; tapping elsewhere or
  starting a pan collapses the segment, and changing pair/timeframe/tool resets it. The `+`
  hit target is checked only in `DrawingTool.NONE`; `ACTION_DOWN` initializes pan/zoom state
  first. Broker TP/SL/BE chips and level drags are hit-tested before pan and call only
  `TradeSession` through `TradeViewModel`. Dragging or tapping `TP`/`SL` stages a preview; the
  confirmation **modal** is required before any risk write and warns that these writes reach the
  broker even in DRY-RUN. On a level line the price and its `TP`/`SL` label are always drawn;
  `×` sits right of the price and deletes the level through the same `applyTpsl` path, but
  only after that level was touched (its line, price, label or the position tag) — a tap
  outside hides it again.
- **Chart ownership of `TradeSession`** uses a unique owner token in `DisposableEffect` and
  `CHART` mode. Account/catalog jobs are shared with Trading Zone, and no chart jobs start
  without a broker key. Positions/stops keep the 3 s cadence; BingX open orders retain their
  protected 15 s cadence/backoff. Do not create chart-specific sockets.

---

## 8. Verifying on a device

```powershell
# build + install + launch (repo helper; always pass -Device, adb lists mdns duplicates)
./r -Device <serial>

# screenshots: write on the device and pull (do NOT use `exec-out >` from PowerShell)
adb -s <serial> shell screencap -p /sdcard/x.png
adb -s <serial> pull /sdcard/x.png "$env:TEMP\x.png"

# keep the screen alive while measuring (restore afterwards)
adb -s <serial> shell svc power stayon true
adb -s <serial> shell svc power stayon false
```

- Measuring tick cost: add a temporary counter/probe, run 2–3 minutes, read `logcat -s`,
  then **remove the probe** and grep for leftovers before reporting.
- Expected steady state on 1m: ~20 chart updates/min and **1 dataset rebuild/min**
  (one per closed candle). A rebuild per tick means the gate regressed.
- Candle close: the price chart rebuilds once (expected), the **subcharts do not** — their
  dataset is patched, and `resetViewPortOffsets` must not run. Probes in the update blocks and
  in `alignViewportXWith`'s `force` branch tell them apart in one logcat line.
- Divider drag: probe the divider's `positionInRoot()` to get the strip's y, `input swipe` it,
  and check that the weights before/after keep their **sum** (a lost clamp shows up as a
  changed total) while the border moved by roughly the dragged pixels.
- The app has no media permissions; unit tests have no Robolectric/`returnDefaultValues`,
  so keep decision logic free of `Uri`, `Settings` and `Context` if you want it tested.

Full recipes (build, install, screenshots, counters) live in `docs/DEVELOPMENT.md`.

---

## 9. File map: which file to edit

`presentation/crypto_detail/` owns the chart. Pick the file by **change type**.

### 9.1 Entry points and state

| File | Owns |
|---|---|
| `CryptoDetailScreen.kt` | Compose entry point, `PriceChart` AndroidView wiring, toolbar/sheet state, dataset rebuild gate. Legacy size (~2,090 lines): **do not add new chart code here**, create a focused file. |
| `CryptoDetailViewModel.kt` | detail state, source-specific loads, three-entry per-timeframe chart snapshot LRU, tail synchronization, off-main chart computation, indicator toggles, Pulse refresh, taker alignment, CRUD for fibs / drawings / positions / alerts. |
| `chart/PriceCombinedChart.kt` | the `CombinedChart` subclass, shared paints, the `updateState(...)` boundary, callbacks. |
| `chart/MeasureContext.kt` | `measureContextKey`: what invalidates the measure tool. |

### 9.2 Rendering

| File | Owns |
|---|---|
| `chart/PriceChartMainRenderer.kt` | base price drawing, extrema labels, price/crosshair tags, MA timeframe tags, the draw dispatcher. |
| `chart/QuickOrderButton.kt` | canvas-drawn + button and its tool-aware hit region beside the live-price tag. |
| `chart/BrokerPositionOverlayRenderer.kt` | one tag per (symbol, side) with the summed net, its BE/TP/SL buttons, the per-broker detail panel, TP/SL/BE lines and hit regions; separate from planned positions. |
| `chart/BrokerGroups.kt` | groups the broker positions by (canonical symbol, side): weighted entry, summed net, initial margin and % (pure). |
| `chart/BrokerTagLayout.kt` | places the tag on its line, moves it out of the price tag's way and returns the leader elbow (pure). |
| `chart/BrokerLevelStaging.kt` | keeps a just-confirmed TP/SL drawn until the 3 s poller reflects it (20 s cap, pure with an injectable clock). |
| `chart/BrokerLevelDialog.kt` | the confirmation modal and the single write entry (`applyBrokerLevel`) for TP/SL/BE/delete. |
| `chart/BrokerCloseDialog.kt` | the close confirmation: one checkbox row per position of the group, all checked. |
| `presentation/crypto_detail/ChartHeaderBadges.kt` | the interval badge in the chart header, so the selected timeframe is always visible. |
| `chart/SmcOverlayRenderer.kt` | SMC zones, tags, liquidity/equilibrium labels, ratio formatting. |
| `chart/VolumeOverlayRenderer.kt` | normal volume, taker volume, volume-profile overlays. |
| `chart/RangeSelectionRenderer.kt` | measurement rendering and hit testing. |
| `chart/FibOverlayRenderer.kt` | Fibonacci hit testing, dragging, levels, pending hints. |
| `chart/DrawOverlayRenderer.kt` | drawing tools: hit testing, dragging, shape + text rendering. |
| `chart/PositionOverlayRenderer.kt` | LONG/SHORT geometry, labels, hit testing, dragging. |
| `chart/ChartRendering.kt` | shared axes, renderers, typography, datasets, MA labels, initial candle window. |
| `chart/ChartUpdates.kt` | in-place live-tick updates (candles, MAs, StochRSI, RSI, MACD) and the sub tail patch (`syncTail`, `syncStackedTail`). |
| `chart/ChartSynchronization.kt` | subchart refs, pan forwarding, viewport/zoom sync, highlight propagation, `highlightXSafe`. |
| `chart/ChartHighlight.kt` | safe crosshair highlights: `dataIndex` fix, block lookup, `highlightSafe`. |

### 9.3 Gestures

| File | Owns |
|---|---|
| `chart/ChartGestureController.kt` | the whole touch flow: pan/zoom, drawing mode, overlay select/drag, range measurement, crosshair, pinch, long press. |
| `chart/ChartGestureMath.kt` | viewport matrix helpers, touch→candle, resize preservation, pan/Y-zoom/pinch primitives, range tap. |

### 9.4 Maths and models (pure)

| File | Owns |
|---|---|
| `core/Smc.kt` | swings, BOS/CHoCH, order blocks, FVG, premium/equilibrium, liquidity, confluence. |
| `RsiCalc.kt` | RSI, RSI MA, EMA series, tolerant kline parsing. |
| `RsiDiv.kt` | regular/hidden RSI divergences, confirmed and early lookbacks. |
| `MacdCalc.kt` | MACD(12, 26, 9) aligned to candle indices. |
| `Signals.kt` | MA rejection, FVG tap, sweep/reclaim. |
| `Analysis.kt` | Pulse analysis, S/R zones, multi-timeframe MA matrix, bias, score. |
| `core/PriceFormat.kt` | chart / Pulse / repository / axis-price / compact-volume formatting policies. |
| `LivePriceFeed.kt` | the socket freshness guard for the detail's live price (pure functions). |
| `FibDrawing.kt`, `DrawOverlay.kt`, `PositionOverlay.kt` | overlay models and their persistence codecs. |
| `ClosedCandleCache.kt` | single-value cache for closed-candle-only results (today the SMC). |
| `IndicatorTail.kt` | incremental tail of the chart series, `indicatorTailKey`, fallbacks. |
| `ChartResizeMath.kt` | panel-height drag math (px → weight, single-clamp split) and `tailGrewByOne`, the predicate that decides sub tail patch vs full rebuild. |

### 9.5 Sheets and preferences

| File | Owns |
|---|---|
| `sheets/IndicatorsSheet.kt` | indicator visibility toggles, entry point for MA settings. |
| `sheets/MaListSheet.kt` | MA list and MA row helpers. |
| `sheets/DrawingToolsSheet.kt` | drawing-tool sheet, tool cells, overlay edit bar, text annotations. |
| `sheets/DrawTextDialog.kt` | text annotation dialog for the drawing tools. |
| `sheets/FibLevelsSheet.kt` | Fibonacci level/colour/width configuration. |
| `sheets/PositionConfigSheet.kt` | floating position bar, leverage, position form. |
| `tradedesk/ui/QuickOrderSheet.kt` | compact chart order sheet, broker availability, remembered fields, shared order confirmation. |
| `sheets/AnalysisSheet.kt` | Pulse analysis sheet. |
| `sheets/SheetPrimitives.kt` | shared sheet primitives. |
| `sheets/WideColorPicker.kt` | shared HSV/hex colour picker. |
| `presentation/components/OptionPillGrid.kt` | `PillGrid` / `PillOption` / `SheetSectionTitle`. |
| `IndicatorPrefs.kt` | `IndicatorPrefs`, MA configuration, DataStore settings, per-symbol overlay persistence. |
| `PriceAlertSheet.kt` | price-alert UI (storage and monitoring live in `data/local` and `alerts`). |

---

## 10. Adding a new sub-indicator

Use the MACD behaviour as the reference (`MacdCalc.kt` + `chart/MacdChart.kt`). Every new
chart component goes in its own focused file; never grow `CryptoDetailScreen.kt`.

1. **Pure calc** in `presentation/crypto_detail/<Name>Calc.kt`, aligned to candle index as
   `List<Pair<Long, Double>>`.
2. **State**: fields in `CryptoDetailState` + `ChartComputation`; compute inside
   `toChartComputation` (already off-main); copy into all three `state.copy` blocks
   (tick, `loadChartData`, `syncTail`).
3. **Prefs**: a `*Visible` flag (default off unless requested) in `IndicatorPrefs` +
   DataStore key + `prefsKey()` + `toggle*()` in the ViewModel.
4. **Sub chart**: an `AndroidView` cloning `RsiChart` (viewport, time axis, in-place tick
   update) in its own file. If it needs bars, use `CombinedChart` like `MacdChart`.
5. **Highlight rule (crash standard)**: never call `highlightValue(x, 0)` directly on a
   `CombinedChart` sub — `CombinedData` throws `IndexOutOfBoundsException`
   (`dataIndex -1`). The cause is MPAndroidChart's constructor
   `Highlight(x, dataSetIndex, stackIndex)`: it never sets `dataIndex`, so it stays `-1`.
   The only valid way is `setDataIndex(...)`, and the block must be the real one
   (candles for the price chart, lines for MACD). Always go through `highlightXSafe(x)`
   or `highlightSafe(x)` from `chart/ChartHighlight.kt`, with the `try/catch` fallback
   that clears the highlight. `ChartHighlightTest` pins the crash and the contract.
6. **Wiring**: integrate through the extracted chart wiring (`PriceChart` refs, `sync*`
   helpers, layout weights/dividers, `IndicatorsSheet` grid). Do not append wiring to
   `CryptoDetailScreen.kt`.
7. **Network-fed series** (taker C/V and derived Vol Delta are the exception): fetch in `loadChartData` / tick
   via `repository`, align by candle time in the ViewModel, keep them out of
   `toChartComputation`. A local series derived only from taker C/V should reuse that
   cache and cadence instead of adding another request.
8. **Exactness**: if the series must stay exact on every tick, add its tail to
   `IndicatorTail` (state at `n-2` + a last-value recompute) and cover it in
   `IndicatorTailTest` with a 1e-9 last-value comparison. Series that depend on the live
   candle (like RSI divergences) must stay in the full path.

