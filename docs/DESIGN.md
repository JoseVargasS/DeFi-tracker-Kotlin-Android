# Design system: tokens, patterns and visual rules

Audience: agents (or humans) touching any UI, especially the chart. This app is a dark
trading UI: information density and numeric legibility come before decoration.

State: reflects `main` after the multi-broker scanner (2026-11-12) and the chain/chip
deduplication (2026-11-29).

> Rules live in `AGENTS.md`. This document is the inventory behind them: which token exists,
> where it lives, what is tuned by hand, and what is known visual debt. If the two disagree,
> `AGENTS.md` wins.

---

## 1. Non-negotiables

- **Never change the font family or numeric legibility** unless the user asks for it. Prices
  use tabular figures (`GeistTnum`) so digits do not jitter while updating.
- **No new color literals** outside `ui/theme/Color.kt`. If a new tone is needed, add it there
  (Compose `Color` + a `ChartColors` hex if the Canvas needs it).
- **No decorative redesign.** Compact, dark, information-dense; improve the actual workflow.
- Nothing may break narrow phones (avoid hard-coded widths for content rows).
- Keep the visual language consistent with an exchange app (OKX/TradingView-like), not with a
  landing page.

---

## 2. Color (`ui/theme/Color.kt`)

Surface and text:

| Token | Value | Use |
|---|---|---|
| `Black` / `DarkGray` / `LightGray` | `#000000` / `#0A0A0A` / `#1A1A1A` | chart background and app backgrounds |
| `SurfaceColor` | `#121212` | generic surface |
| `CardBg` | `#1A1D23` | cards, rows, chips |
| `InputBg` | `#1E2026` | inputs |
| `SheetBg` / `sheetOverlay` | `#141518` / `#EE141518` | bottom sheets and their scrim |
| `LineDiv` | `#2A2E35` | dividers |
| `TextGray` | `#9AA0A8` | secondary text |
| `border` | `#3A3F47` | outlines |

Semantic:

| Token | Value |
|---|---|
| `AppGreen` / `APP_GREEN_HEX` | `#1ECB81` |
| `AppRed` / `APP_RED_HEX` | `#F6465D` |
| `AppGold` / `GOLD_HEX` | `#FFD60A` |
| `blue` / `BLUE_HEX` | `#2196F3` |
| `lightBlue` | `#64B5F6` |

Active/pressed states are the same hues at `CC` alpha: `activeSurface`, `activeGreen`,
`activeRed`. Overlays: `overlayBlack` (`#66000000`), `darkOverlay` (`#B3000000`).

Chart-only palette (`ChartColors`, hex because it feeds the Canvas):

| Name | Value | Where |
|---|---|---|
| `CHART_GREEN_HEX` / `CHART_RED_HEX` | `#0ECB81` / `#EF5350` | candles, volume |
| `CANDLE_SHADOW_HEX` | `#F4F4F4` | candle shadows (wicks) |
| `TEXT_SECONDARY_HEX` | `#ADB1B8` | axis labels, tags |
| `CARD_HEX` | `#1A1D23` | chart grid |
| `ORANGE_HEX` / `PINK_HEX` / `CYAN_HEX` / `PURPLE_HEX` / `WHITE_HEX` | `#FF9800` / `#E91E63` / `#22D8EB` / `#B39DDB` / `#FFFFFF` | MAs, BB, overlays |
| `SMC_BULL_HEX` / `SMC_BEAR_HEX` | `#26A69A` / `#EF5350` | OB/FVG boxes and the `OB` tag, by side |

Chart alphas are intentional and tuned; do not "normalize" them: SMC order blocks `64`,
FVG `44`, zone borders `180`, premium/discount `12`, equilibrium `170`; volume profile up
`92 / 70,222,226`, down `92 / 255,88,142`, POC `145 / 255,193,7`; measure fill `38` and
stroke `230` of `#1ECB81`.

### 2.1 Broker colors (search results)

`ui/theme/Color.kt` → `BrokerColors`, used by the broker chips in the search row. Order and
`source` strings live in `core/Brokers.kt`; these hexes live here only.

| Broker | Token | Hex |
|---|---|---|
| Bitunix | `BrokerColors.Bitunix` | `#06B6D4` |
| BingX | `BrokerColors.BingX` | `#6366F1` |
| Binance | `BrokerColors.Binance` | `#F0B90B` |
| MEXC | `BrokerColors.Mexc` | `#2EBD85` |

These are UI tokens, not official brand colors. Chip recipe: background
`color.copy(alpha = .18f)`, text the pure color at `9.sp` semibold, rounded `6.dp`; a pair
that is already tracked shows `.08f` background and `.45f` text and is not clickable.
Search rows are `44.dp` tall (one row per pair, chips on the right) so ~10 results fit
without scrolling; do not grow them back into two-line rows.

### 2.2 Chain colors (Balances, Transacciones)

`ui/theme/Color.kt` → `ChainColors`, used by the chain dot, the header and the network pill.
Ids, labels and order live in `core/Chains.kt`; these hexes live here only. Balances and
Transacciones share both catalogs: a chain cannot have two names or two colors depending on
the screen.

| Chain | Token | Hex |
|---|---|---|
| Base | `ChainColors.Base` | `#0052FF` |
| Ethereum | `ChainColors.Ethereum` | `#627EEA` |
| BSC | `ChainColors.Bsc` | `#F3BA2F` |
| Polygon | `ChainColors.Polygon` | `#8247E5` |
| Arbitrum | `ChainColors.Arbitrum` | `#28A0F0` |
| Optimism | `ChainColors.Optimism` | `#FF4F4F` |
| Solana | `ChainColors.Solana` | `#14F195` |

---

## 3. Typography (`ui/theme/Type.kt`)

- Single family: **Geist** (regular/medium/semibold/bold from `res/font`), applied to the whole
  Material 3 `Typography` (`AppTypography`).
- Prices and any live number: `GeistTnum` (`fontFeatureSettings = "tnum"`). This is what keeps
  digits from jumping when the last decimal changes.
- Chart text is **not** Compose text: see §5.

---

## 4. Shapes, spacing and components

- Corner radii in use: `4.dp`–`6.dp` for small chips/tags, `8.dp` for pills and rows,
  `10.dp`–`12.dp` for sheets and cards. Stay in that set.
- Dense rows: `8.dp` horizontal padding, `6.dp` vertical, `6.dp`–`8.dp` gaps between chips.
- **Trade card** (`tradedesk/ui/TradeCardForm.kt` + `TradeDeck.kt`): one card per pager page, so
  it has to fit without scrolling **and** use the full width. Fields are `30.dp` tall
  (`BasicTextField` in an 8 dp-radius `InputBg` box, **not** `OutlinedTextField`: Material's is
  56 dp and eats the card); toggles use one control, `TradeSegment`: an `InputBg` container with
  `2.dp` padding, equal-weight cells, the selected cell in `AppGold.copy(alpha = .20f)` with gold
  bold text (`26.dp` for ajustes, `30.dp` for apalancamiento). Never a row of chips that stops
  mid-card: every band is anchored to both edges.
  Layout: header (par + broker + precio + `par · 1 = tamaño` / `máx Nx`) → **3 bands** separated
  by `8.dp` (`3.dp` inside a band): apalancamiento · [margen|modo|tipo] · importes
  (tamaño/precio/TP/SL, weights) → the line with the **lote** segment (`—|LONG|SHORT`, `24.dp`)
  and the account (`{qty} {unidad} · {nocional} USDT`) → the two side buttons at `40.dp`.
  Card is **276 dp** in a **276 dp** pager; measured on the phone, not guessed. The `Column`
  keeps `verticalScroll` only as a font-scale safety net — if the card scrolls again, the
  layout grew, not the screen. `ENVIAR TODAS (n)` lives next to the page dots, so it costs no
  height.
- **Month curve** (`tradedesk/ui/TradeCalendarTab.kt`, geometry in `tradedesk/domain/TradeCurve.kt`):
  a `28.dp` full-width `Canvas` inside the "Neto del mes" card, `1.dp`/`4.dp` inner padding.
  Polyline at `2f` **px** in `AppGreen` when the month closes positive and `AppRed` when it closes
  negative, area at `lerp(CardBg, color, .16f)`, a `3f` px dot on the last day and a `1f` px
  `LineDiv` at zero **only** when the month's range crosses zero (otherwise the base is the bottom
  edge). Under 2 points in the month, or with `Ocultar montos` on, it draws nothing — that is the
  `set_curva([])` behaviour of the desktop, not a bug. Same px-vs-dp rule as the chart.
- Shared components live in `presentation/components/OptionPillGrid.kt`:
  `PillOption` (data), `PillGrid` (selectable grid used by the indicator sheet), and
  `SheetSectionTitle`. `PillGrid` takes an optional `activeBg` (default transparent, so the
  rest of the app is unchanged): the quick-order sheet passes a gold wash
  (`AppGold.copy(alpha = .18f)`) because there the transparent active pill read as the
  *unselected* one on `SheetBg`. Sheet layout primitives (grid cells, dividers, chart resize
  divider) are in `presentation/crypto_detail/sheets/SheetPrimitives.kt`; the color picker
  is `sheets/WideColorPicker.kt`.
- Bottom sheets: title (`SheetSectionTitle`) + `PillGrid`/`PillOption` rows + actions, on
  `SheetBg`. Keep them compact; long forms scroll, they do not shrink the chart.
- Pair icon (`PairIcon.kt`, list rows): the real logo first (CoinCap, then Binance static, and
  the bare name for `1000PEPE`-style symbols). When **no source has a logo** (commodities like
  `XAU`, TradingView indexes like `BTC.D` or `TOTAL3`), it falls back to a **monogram badge**:
  circle with a soft gradient, an accent ring and a 1–2 character monogram (`Au`, `Oil`, `B%`,
  `T3`). The accents live in `MonogramColors` (`ui/theme/Color.kt`); the rules are
  `pairMonogram` / `monogramAccent` in `PairIcon.kt`. Never a bare letter on a flat circle.
- Increment on charts only through `AndroidView`; do not recreate the chart views (see
  `docs/CHART_PIPELINE.md`).

---

## 5. Chart visuals (the hand-tuned part)

- Candle geometry: `barSpace = 0.18f`, `shadowWidth = 0.7f` (thin wick, fat body, OKX-like).
- Default MAs: width `1.2f`, the 200-period one `1.4f`.
- Initial window: `INITIAL_VISIBLE_CANDLES = 100`.
- **Units are mixed on purpose:**
  - Custom `Canvas` paints (`labelPaint`, tag paints, SMC tags…) use **pixels**. Fixed values
    like `24f`/`28f` are px tuned for this UI, not dp.
  - Density-dependent canvas text scales explicitly, e.g. `pinnedYLabelPaint.textSize =
    density * 10f`.
  - MPAndroidChart **axis** `textSize` (`axisLeft.textSize = 8f`, `xAxis.textSize = 8f`) is dp
    (MPAndroidChart converts it internally).
  - Do not convert one to the other; a "dp fix" on a canvas paint makes chart labels huge or
    microscopic.
- Tags are text on the chart, not boxes over the candles: chips use `argb(215–220)` dark
  backgrounds, MAs of other timeframes are labelled `1h.SMA200`-style with a dashed elbow.
- Volume profile and pinned Y labels share the right edge; they can overlap. That is
  pre-existing visual debt, not a regression (see §7).

---

## 6. Text rules inside the chart

- Price labels: `formatPriceForChart` / `formatAxisPrice` from `core/PriceFormat.kt`. Never
  hand-roll decimals or thousands separators: tiny tokens need adaptive precision.
- Decimals scale with the price, not fixed per band: `priceDecimals` keeps 6 below `$1` and
  opens to 8 under `0.0001` (PEPE at `0.00000812` must not read `0.000008`). The axis
  derives its decimals from the current price and caps at 8 too.
- Number formatting for the Pulse/analysis: `core/PriceFormat.kt` too.
- The candle countdown repaints only its own tag area (`invalidateCountdownIfChanged`); do not
  move it into the general invalidation path.

---

## 7. Known visual debt (pre-existing, unrequested)

- `CryptoDetailScreen.kt` is ~2000 lines; chart code has been extracted to `chart/` and
  `sheets/`, but the screen still holds legacy wiring. Do not grow it.
- The right edge is crowded: pinned Y labels, volume profile, the POC tag, last-price tag and
  SMC/MA tags can overlap in busy configurations (user has 9 MAs + all SMC layers).
- The user's saved configuration (many MAs, all SMC toggles, divergences, taker) is dense by
  nature; the eye toggle ("Ocultar dibujos") is the supported way to get a clean chart.
- Mitigated SMC zones are intentionally **not** drawn (user requirement), so a filled zone
  disappears instead of fading out.
- The live-price tag may have a same-colour `+` segment attached to its left after the tag is
  tapped; it replaces the old separate blue circle and opens the quick-order sheet. It is
  hidden while a chart drawing/measurement tool is active. Broker position levels use
  green/red chart tokens and compact right-edge TP/SL/BE chips; they must not intercept gestures
  in Measure/FIBO/DRAW/LONG/SHORT modes or merge with local planned-position drawings.
- The quick-order sheet follows the trade card rules: numeric fields are `TradeInput`
  (`BasicTextField`, `34.dp`, white text — an `OutlinedTextField` renders its value invisible
  over `InputBg`), segments are `PillGrid` with the gold `activeBg`, and DRY-RUN/REAL is a
  small `40x22.dp` toggle (`Box` + thumb): the Material `Switch` cannot go below its 48 dp
  touch target and covers the header text. Disabled pills still show the selected one; they
  only dim. The leverage suffix is the real multiplication sign `×` (white, bold, `13.sp`):
  a grey lowercase `x` next to the field does not read as leverage. The confirmation shows
  the estimated liquidation price (aislado only); in cruzado it says it depends on your
  balance instead of inventing a number.

---

## 8. Check list before shipping a UI change

- Colors/fonts came from the tokens, no new literals.
- Numbers still tabular and readable at the smallest size used in the app.
- Nothing new hard-codes a width that a narrow phone would clip.
- Loading / empty / error states still distinguishable and unchanged in tone.
- A pair without a real logo shows the monogram badge, never a lone letter.
- The chart still paints with `px` paints and `dp` axes (§5).
- Screenshot before/after on the device for anything visual; the user reviews visuals closely.
