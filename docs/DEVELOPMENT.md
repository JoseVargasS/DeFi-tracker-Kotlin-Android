# Development environment, device verification and measurements

Audience: any agent (or human) that needs to build, install, measure or profile this
app. Read this before adding a temporary probe, running adb, or reporting a
performance claim.

State: reflects the working tree after the seven infrastructure phases (2026-11-30,
**413 unit tests / 63 classes** green). Read the count from the test results, not from this
line.

> Rules live in `AGENTS.md`. This document has the recipes.

---

## 1. Build and test

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:Path="$env:JAVA_HOME\bin;$env:Path"

.\gradlew.bat :app:testDebugUnitTest --console=plain   # JVM unit tests
.\gradlew.bat :app:assembleDebug --console=plain       # debug APK
```

The wrapper is versioned in the repo. On Unix-like shells use `./gradlew`. If the
wrapper cannot run, use Android Studio or an installed Gradle with JDK 17.

**Always report the real per-class test counts** (read
`app/build/test-results/testDebugUnitTest/*.xml`), not just "BUILD SUCCESSFUL". The
suite covers the chart caches, the incremental tail, the key contracts, the alert math,
the socket parsers, the kline order and the list price merge, plus the pure indicator maths
and the trade desk (`com.defitracker.app.tradedesk.*`: domain rules, broker payloads and
signatures, controllers, `trades.log`, the status-bar rule).

Unit tests run on the JVM **without Robolectric and without `returnDefaultValues`**:
`Uri`, `Settings` and `Context` throw. Keep decision logic in pure Kotlin if it has to
be tested — that is why the cache keys and the staleness guards are plain functions.

## CI: manual, a proposito

`.github/workflows/android.yml` corre `:app:testDebugUnitTest` + `:app:assembleDebug`
solo en **pull request** y en **`workflow_dispatch`** (manual). **No corre en push**:
esta politica commitea directo a la rama por defecto, asi que el pipeline no se dispara
solo. Para correrlo: GitHub -> pestaña **Actions** -> workflow de Android -> **Run
workflow**. No agregues trigger de `push` sin consultarlo: duplicaria cada build local.

---

## 2. Install and launch on a device

```powershell
./r -Device <adb-serial>        # repo helper: r.ps1 -> run-debug.ps1
```

Always pass `-Device`: `adb devices` usually lists a wireless serial **and** an mDNS
duplicate of the same device, and installing to the wrong one wastes a build.

---

## 3. Screenshots

```powershell
adb -s <serial> shell screencap -p /sdcard/x.png
adb -s <serial> pull /sdcard/x.png "$env:TEMP\x.png"
```

Do **not** use `adb exec-out screencap -p > file.png` from PowerShell: it corrupts the
binary.

Exception: the **`Trading Zone` sets `FLAG_SECURE`**, so its `screencap` is black *by
design*. Read that screen with `uiautomator dump` (the text tree still works) and its files
with `adb shell run-as com.defitracker.app cat files/tradedesk/...`. Full recipe:
`docs/TRADE_DESK.md` §10.

---

## 4. Measurements

Keep the screen on while measuring, and restore it afterwards:

```powershell
adb -s <serial> shell svc power stayon true
adb -s <serial> shell svc power stayon false
```

With the screen off the chart never recomposes and every counter reads zero.

### 4.1 Counting chart updates and dataset rebuilds

There is no permanent instrumentation. Add a temporary counter (a `Log.d` in the
`PriceChart` update block, one for the tick and one for the rebuild branch), run 2–3
minutes, read it with:

```powershell
adb -s <serial> logcat -s CryptoDetailVM ChartPipeline
```

Then **remove the probe and grep for leftovers before reporting**:

```powershell
Select-String -Path app/src/main/java -Pattern "probe|TEMP|counter" -Recurse
```

### 4.2 Expected steady state (1m timeframe)

| Metric | Expected |
|---|---|
| chart updates | ~20 per minute (one per 2 s tick) |
| dataset rebuilds | **1 per minute** (one per closed candle) |
| REST calls to the exchange | ~2 per minute (the 24h stats) + taker per its cadence; the price comes from the socket |

The Taker poll cadence does not change when its history is cached. Its initial request can
read up to 500 bars; normal cached corrections use a 10-row limit and usually return only
the current bar. This reduces response size and Binance request weight, not poll count.
Battery savings have not been measured; do not report them as a benchmark result.

More than one rebuild per minute means the rebuild gate regressed — see
`docs/CHART_PIPELINE.md` §2.

### 4.3 Confirming the chart pauses in background

Use the same device and open chart for both samples. Let the chart settle, sample the app
process with `adb shell top -b -n 15 -d 1 | grep com.defitracker.app`, press Home, wait at
least 8 s for `ON_STOP` and the shared socket's 5 s grace period, then repeat the sample.
The detail tick, live-price collector and chart's `CHART` trade-session owner must stop while
the destination is below `STARTED`; the process should idle apart from unrelated work such as
the separate alert scanner. On return, the chart price/candle must resume at its normal 2 s
cadence and keep its viewport. Treat these samples as a regression check, not a battery-life
benchmark.

---

## 5. Editing files safely

- **Never** rewrite Kotlin sources with PowerShell `Set-Content` / `Out-File`: it
  re-encodes UTF-8 (mojibake in the accents, plus a BOM). Use the editor tools.
- Keep the file's existing line endings; the repo is mixed CRLF/LF and Git warns about
  it on every diff.
- Files under `app/src/main/java/com/defitracker/app/presentation/crypto_detail/` and
  `app/src/main/java/com/defitracker/app/tradedesk/` must stay under ~600 lines. If a change
  would cross that, split by responsibility first (`TradeSessionJobs.kt` and
  `TradeEvents.kt` are the recent examples on the trade desk).
- **Known debt**: `PriceChartView.kt` sits at ~1430 lines. Its `PriceChart` composable was
  moved there verbatim (the split of the legacy files was explicit about not touching it), so
  dividing it means a dedicated change, not a drive-by. Same category as
  `CryptoDetailScreen.kt`.

---

## 6. Temporary probes

Probes are fine for verification, but they are not part of the deliverable:

1. Remove the probe code.
2. Grep for leftovers (see §4.1).
3. Say in the final report whether a probe was used and that it was removed.
