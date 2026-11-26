package com.defitracker.app.presentation.crypto_detail

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.defitracker.app.core.Timeframes
import com.defitracker.app.ui.theme.ChartColors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class MaType { SMA, EMA }

data class MaConfig(
    val id: String,
    val period: Int,
    val type: MaType = MaType.SMA,
    // "chart" = sigue al TF del grafico, o un TF concreto ("5m", "1h", ...)
    val timeframe: String = "chart",
    val colorHex: String,
    val width: Float,
    val visible: Boolean
)

data class IndicatorPrefs(
    val bbVisible: Boolean = true,
    val profileVisible: Boolean = true,
    val volumeVisible: Boolean = true,
    val stochVisible: Boolean = true,
    val rsiVisible: Boolean = true,
    // MACD apagado por defecto para no achicar el precio con 3 subs
    val macdVisible: Boolean = false,
    // C/V del tomador (Binance Futuros), apagado por defecto
    val takerVisible: Boolean = false,
    // delta neto del volumen taker, en el mismo panel que C/V
    val volDeltaVisible: Boolean = false,
    // divergencias RSI estilo TV, apagadas por defecto para no meter ruido
    val rsiDivVisible: Boolean = false,
    // como el Pine (plotHiddenBull/Bear=false), las ocultas van aparte
    val rsiDivHidden: Boolean = false,
    val mas: List<MaConfig> = defaultMas(),
    val fib: FibConfig = FibConfig(),
    // smart money concepts, apagados por defecto para no tapar las velas
    val smcStructure: Boolean = false,
    val smcOrderBlocks: Boolean = false,
    val smcFvg: Boolean = false,
    val smcPremium: Boolean = false,
    val smcEqhl: Boolean = false,
    val smcLiquidity: Boolean = false,
    // ojo global: oculta lineas/medias/dibujos sobre el precio (velas y subs intactos)
    val overlaysHidden: Boolean = false
) {
    // cambia si cambia cualquier ajuste -> el chart reconstruye sin resetear zoom
    fun prefsKey(): String = buildString {
        append(bbVisible).append(profileVisible).append(volumeVisible).append(overlaysHidden).append(stochVisible).append(rsiVisible).append(macdVisible).append(takerVisible).append(volDeltaVisible).append(rsiDivVisible).append(rsiDivHidden)
        mas.forEach { append(it.id).append(it.type).append(it.period).append(it.timeframe).append(it.visible).append(it.colorHex).append(it.width) }
        append(fib.colorHex).append(fib.width).append(fib.hidden).append(fib.enabledLevels.sorted().joinToString(","))
        append(smcStructure).append(smcOrderBlocks).append(smcFvg).append(smcPremium).append(smcEqhl).append(smcLiquidity)
    }

    // identidad de los ajustes que alimentan el SMC: su cache de velas cerradas
    // sólo debe invalidarse cuando cambia alguno de estos
    fun smcSignature(): String =
        "$smcStructure$smcOrderBlocks$smcFvg$smcPremium$smcEqhl$smcLiquidity"

    companion object {
        val MA_PERIODS = listOf(20, 55, 75, 100, 200)
        // TFs elegibles para una MA, "chart" = la del grafico
        val MA_TFS = Timeframes.MA_OPTIONS
        // sin tope de cantidad, lista libre
        val PRESET_COLORS = listOf(
            ChartColors.PINK_HEX, ChartColors.CYAN_HEX, ChartColors.WHITE_HEX, ChartColors.GOLD_HEX,
            ChartColors.CHART_GREEN_HEX, ChartColors.ORANGE_HEX, ChartColors.PURPLE_HEX, ChartColors.APP_RED_HEX
        )
        val ADD_COLORS = listOf(ChartColors.PINK_HEX, ChartColors.CYAN_HEX, ChartColors.GOLD_HEX, ChartColors.CHART_GREEN_HEX, ChartColors.PURPLE_HEX, ChartColors.ORANGE_HEX, ChartColors.WHITE_HEX, ChartColors.APP_RED_HEX)

        fun defaultMas() = listOf(
            MaConfig("ma20", 20, MaType.SMA, "chart", ChartColors.PINK_HEX, 1.2f, true),
            MaConfig("ma55", 55, MaType.SMA, "chart", ChartColors.CYAN_HEX, 1.2f, true),
            MaConfig("ma75", 75, MaType.SMA, "chart", ChartColors.WHITE_HEX, 1.2f, true),
            MaConfig("ma100", 100, MaType.SMA, "chart", ChartColors.GOLD_HEX, 1.2f, true),
            MaConfig("ma200", 200, MaType.SMA, "chart", ChartColors.CHART_GREEN_HEX, 1.4f, true)
        )

        val DEFAULT = IndicatorPrefs()
    }
}

private val Context.indicatorDataStore: DataStore<Preferences> by preferencesDataStore("indicators")

@Singleton
class IndicatorPrefsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val defaults = IndicatorPrefs.DEFAULT

    // ultimo TF usado en el chart: al volver al detalle no debe resetearse a 5m
    @Volatile
    var lastChartInterval: String = ""

    val prefsFlow: Flow<IndicatorPrefs> = context.indicatorDataStore.data.map { p ->
        defaults.copy(
            bbVisible = p[booleanPreferencesKey("bb_visible")] ?: true,
            profileVisible = p[booleanPreferencesKey("profile_visible")] ?: true,
            volumeVisible = p[booleanPreferencesKey("volume_visible")] ?: true,
            stochVisible = p[booleanPreferencesKey("stoch_visible")] ?: true,
            rsiVisible = p[booleanPreferencesKey("rsi_visible")] ?: true,
            macdVisible = p[booleanPreferencesKey("macd_visible")] ?: false,
            takerVisible = p[booleanPreferencesKey("taker_visible")] ?: false,
            volDeltaVisible = p[booleanPreferencesKey("vol_delta_visible")] ?: false,
            rsiDivVisible = p[booleanPreferencesKey("rsi_div_visible")] ?: false,
            rsiDivHidden = p[booleanPreferencesKey("rsi_div_hidden")] ?: false,
            smcStructure = p[booleanPreferencesKey("smc_structure")] ?: false,
            smcOrderBlocks = p[booleanPreferencesKey("smc_ob")] ?: false,
            smcFvg = p[booleanPreferencesKey("smc_fvg")] ?: false,
            smcPremium = p[booleanPreferencesKey("smc_premium")] ?: false,
            smcEqhl = p[booleanPreferencesKey("smc_eqhl")] ?: false,
            smcLiquidity = p[booleanPreferencesKey("smc_liq")] ?: false,
            overlaysHidden = p[booleanPreferencesKey("overlays_hidden")] ?: false,
            // lista de MAs (id|tipo|periodo|color|grosor|visible|tf), migra las 5 fijas una vez
            mas = decodeMas(p[stringPreferencesKey("mas_json")]) ?: IndicatorPrefs.MA_PERIODS.map { period ->
                val d = defaults.mas.first { it.period == period }
                MaConfig(
                    id = d.id,
                    period = period,
                    type = MaType.SMA,
                    timeframe = "chart",
                    colorHex = p[stringPreferencesKey("ma_${period}_color")] ?: d.colorHex,
                    width = p[floatPreferencesKey("ma_${period}_width")] ?: d.width,
                    visible = p[booleanPreferencesKey("ma_${period}_visible")] ?: d.visible
                )
            },
            // config visual del fibo, el dibujo va aparte por simbolo
            fib = FibConfig(
                colorHex = p[stringPreferencesKey("fib_color")] ?: ChartColors.WHITE_HEX,
                width = p[floatPreferencesKey("fib_width")] ?: 1f,
                enabledLevels = p[stringPreferencesKey("fib_levels")]
                    ?.split(",").orEmpty()
                    .mapNotNull { it.toFloatOrNull() }
                    .filter { it in ALL_FIB_LEVELS }
                    .toSet()
                    .ifEmpty { DEFAULT_FIB_LEVELS.toSet() },
                hidden = p[booleanPreferencesKey("fib_hidden")] ?: false
            )
        )
    }

    // lista de fibos por simbolo, cada uno con su estilo+estado propio
    fun fibOverlaysFlow(symbol: String): Flow<List<FibOverlay>> =
        context.indicatorDataStore.data.map { p ->
            decodeFibOverlays(p[stringPreferencesKey("fib_overlays_$symbol")])
        }

    suspend fun saveFibOverlays(symbol: String, overlays: List<FibOverlay>) {
        context.indicatorDataStore.edit { e ->
            e[stringPreferencesKey("fib_overlays_$symbol")] = encodeFibOverlays(overlays.take(MAX_FIBS_PER_SYMBOL))
        }
    }

    // dibujos OKX por simbolo, mismo esquema que los fibos
    fun drawOverlaysFlow(symbol: String): Flow<List<DrawOverlay>> =
        context.indicatorDataStore.data.map { p ->
            decodeDrawOverlays(p[stringPreferencesKey("draw_overlays_$symbol")])
        }

    suspend fun saveDrawOverlays(symbol: String, overlays: List<DrawOverlay>) {
        context.indicatorDataStore.edit { e ->
            e[stringPreferencesKey("draw_overlays_$symbol")] = encodeDrawOverlays(overlays.take(MAX_DRAWS_PER_SYMBOL))
        }
    }

    // posiciones LONG/SHORT por simbolo, mismo esquema que dibujos
    fun positionOverlaysFlow(symbol: String): Flow<List<PositionOverlay>> =
        context.indicatorDataStore.data.map { p ->
            decodePositionOverlays(p[stringPreferencesKey("position_overlays_$symbol")])
        }

    suspend fun savePositionOverlays(symbol: String, overlays: List<PositionOverlay>) {
        context.indicatorDataStore.edit { e ->
            e[stringPreferencesKey("position_overlays_$symbol")] = encodePositionOverlays(overlays.take(MAX_POSITIONS_PER_SYMBOL))
        }
    }

    // migracion del fibo unico anterior a la lista, una sola vez
    suspend fun migrateLegacyFib(symbol: String): List<FibOverlay>? {
        val p = context.indicatorDataStore.data.first()
        val sTime = p[longPreferencesKey("fib_${symbol}_s_time")] ?: return null
        val sPrice = p[floatPreferencesKey("fib_${symbol}_s_price")]?.toDouble() ?: return null
        val eTime = p[longPreferencesKey("fib_${symbol}_e_time")] ?: return null
        val ePrice = p[floatPreferencesKey("fib_${symbol}_e_price")]?.toDouble() ?: return null
        val overlay = FibOverlay(
            id = java.util.UUID.randomUUID().toString(),
            start = FibAnchor(sTime, sPrice),
            end = FibAnchor(eTime, ePrice),
            colorHex = p[stringPreferencesKey("fib_color")] ?: ChartColors.WHITE_HEX,
            width = p[floatPreferencesKey("fib_width")] ?: 1f,
            enabledLevels = p[stringPreferencesKey("fib_levels")]
                ?.split(",").orEmpty().mapNotNull { it.toFloatOrNull() }
                .filter { it in ALL_FIB_LEVELS }.toSet().ifEmpty { DEFAULT_FIB_LEVELS.toSet() },
            hidden = p[booleanPreferencesKey("fib_hidden")] ?: false
        )
        context.indicatorDataStore.edit { e ->
            e.remove(longPreferencesKey("fib_${symbol}_s_time"))
            e.remove(floatPreferencesKey("fib_${symbol}_s_price"))
            e.remove(longPreferencesKey("fib_${symbol}_e_time"))
            e.remove(floatPreferencesKey("fib_${symbol}_e_price"))
            e[stringPreferencesKey("fib_overlays_$symbol")] = encodeFibOverlays(listOf(overlay))
        }
        return listOf(overlay)
    }

    suspend fun save(prefs: IndicatorPrefs) {
        context.indicatorDataStore.edit { e ->
            e[booleanPreferencesKey("bb_visible")] = prefs.bbVisible
            e[booleanPreferencesKey("profile_visible")] = prefs.profileVisible
            e[booleanPreferencesKey("volume_visible")] = prefs.volumeVisible
            e[booleanPreferencesKey("stoch_visible")] = prefs.stochVisible
            e[booleanPreferencesKey("rsi_visible")] = prefs.rsiVisible
            e[booleanPreferencesKey("macd_visible")] = prefs.macdVisible
            e[booleanPreferencesKey("taker_visible")] = prefs.takerVisible
            e[booleanPreferencesKey("vol_delta_visible")] = prefs.volDeltaVisible
            e[booleanPreferencesKey("rsi_div_visible")] = prefs.rsiDivVisible
            e[booleanPreferencesKey("rsi_div_hidden")] = prefs.rsiDivHidden
            e[booleanPreferencesKey("smc_structure")] = prefs.smcStructure
            e[booleanPreferencesKey("smc_ob")] = prefs.smcOrderBlocks
            e[booleanPreferencesKey("smc_fvg")] = prefs.smcFvg
            e[booleanPreferencesKey("smc_premium")] = prefs.smcPremium
            e[booleanPreferencesKey("smc_eqhl")] = prefs.smcEqhl
            e[booleanPreferencesKey("smc_liq")] = prefs.smcLiquidity
            e[booleanPreferencesKey("overlays_hidden")] = prefs.overlaysHidden
            prefs.mas.forEach { ma ->
                e[booleanPreferencesKey("ma_${ma.period}_visible")] = ma.visible
                e[stringPreferencesKey("ma_${ma.period}_color")] = ma.colorHex
                e[floatPreferencesKey("ma_${ma.period}_width")] = ma.width
            }
            e[stringPreferencesKey("mas_json")] = encodeMas(prefs.mas)
            e[stringPreferencesKey("fib_color")] = prefs.fib.colorHex
            e[floatPreferencesKey("fib_width")] = prefs.fib.width
            e[stringPreferencesKey("fib_levels")] = prefs.fib.enabledLevels.sorted().joinToString(",")
            e[booleanPreferencesKey("fib_hidden")] = prefs.fib.hidden
        }
    }
}

// una MA por segmento id|tipo|periodo|color|grosor|visible|tf, ";" entre MAs
private fun encodeMas(mas: List<MaConfig>): String =
    mas.joinToString(";") {
        listOf(it.id, it.type.name, it.period.toString(), it.colorHex, it.width.toString(), bool01(it.visible), it.timeframe).joinToString("|")
    }

private fun decodeMas(raw: String?): List<MaConfig>? {
    if (raw.isNullOrBlank()) return null
    return try {
        raw.split(";").mapNotNull { seg ->
            val p = seg.split("|")
            if (p.size < 7) return@mapNotNull null
            val period = p[2].toIntOrNull()?.coerceIn(2, 500) ?: return@mapNotNull null
            val type = try { MaType.valueOf(p[1]) } catch (_: Exception) { MaType.SMA }
            val tf = p[6].ifBlank { "chart" }.takeIf { it in IndicatorPrefs.MA_TFS } ?: "chart"
            MaConfig(
                id = p[0].ifBlank { "ma$period" },
                period = period,
                type = type,
                timeframe = tf,
            colorHex = p[3].ifBlank { ChartColors.WHITE_HEX },
                width = p[4].toFloatOrNull()?.coerceIn(0.5f, 3f) ?: 1.2f,
                visible = p.flag(5)
            )
        }.ifEmpty { null }
    } catch (_: Exception) {
        null
    }
}
