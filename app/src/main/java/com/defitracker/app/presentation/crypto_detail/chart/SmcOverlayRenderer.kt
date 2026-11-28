package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.*
import android.graphics.Color as GraphicsColor
import com.github.mikephil.charting.components.YAxis
import java.util.Locale
import kotlin.math.*
import com.defitracker.app.ui.theme.ChartColors

import android.graphics.Canvas
import com.defitracker.app.presentation.crypto_detail.*

// ancho reservado a la derecha para los precios del eje (se pintan despues del SMC y lo tapaban)
private const val AXIS_LABEL_RESERVE_DP = 52f

internal fun PriceCombinedChart.drawSmcBackground(
    canvas: Canvas,
    candles: List<CandleData>,
    visibleStart: Int,
    visibleEnd: Int
) {
    if (!prefsRef.value.smcPremium) return
    val range = stateRef.value.smc.premium ?: return
    if (candles.isEmpty()) return
    val contentLeft = viewPortHandler.contentLeft()
    val contentRight = viewPortHandler.contentRight()
    val contentTop = viewPortHandler.contentTop()
    val contentBottom = viewPortHandler.contentBottom()
    if (contentRight <= contentLeft || contentBottom <= contentTop) return

    val rangeStart = max(0, candles.size - SMC_PREMIUM_LOOKBACK)
    if (rangeStart > visibleEnd) return
    val startX = max(visibleStart, rangeStart)

    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val x0 = floatArrayOf(startX.toFloat(), 0f)
    trans.pointValuesToPixel(x0)
    val x1 = floatArrayOf(visibleEnd.toFloat(), 0f)
    trans.pointValuesToPixel(x1)
    val leftX = min(x0[0], x1[0]).coerceIn(contentLeft, contentRight)
    val rightX = max(x0[0], x1[0]).coerceIn(contentLeft, contentRight)
    val hi = floatArrayOf(0f, range.high.toFloat())
    trans.pointValuesToPixel(hi)
    val eq = floatArrayOf(0f, range.equilibrium.toFloat())
    trans.pointValuesToPixel(eq)
    val lo = floatArrayOf(0f, range.low.toFloat())
    trans.pointValuesToPixel(lo)

    canvas.save()
    canvas.clipRect(contentLeft, contentTop, contentRight, contentBottom)
    try {
        yTagRect.set(leftX, min(hi[1], eq[1]), rightX, max(hi[1], eq[1]))
        canvas.drawRect(yTagRect, smcPremPaint)
        yTagRect.set(leftX, min(eq[1], lo[1]), rightX, max(eq[1], lo[1]))
        canvas.drawRect(yTagRect, smcDiscPaint)
        // fuera del rango visible no se pega al borde: se omite
        if (eq[1] >= contentTop && eq[1] <= contentBottom) {
            canvas.drawLine(leftX, eq[1], rightX, eq[1], smcEqLinePaint)
            // cruzaba todo el ancho sin nombre y parecia un trazo suelto
            canvas.drawText("EQ", leftX + 6f, (eq[1] - 5f).coerceAtLeast(contentTop + 14f), smcEqLabelPaint)
        }
    } finally {
        canvas.restore()
    }
}

// cajas y estructura sobre el chart pero tenues, las velas mandan
internal fun PriceCombinedChart.drawSmcForeground(
    canvas: Canvas,
    candles: List<CandleData>,
    visibleStart: Int,
    visibleEnd: Int
) {
    val smc = stateRef.value.smc
    if (candles.isEmpty()) return
    val smcPrefs = prefsRef.value
    if (!smcPrefs.smcOrderBlocks && !smcPrefs.smcFvg && !smcPrefs.smcStructure && !smcPrefs.smcEqhl && !smcPrefs.smcLiquidity) return
    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val contentLeft = viewPortHandler.contentLeft()
    val contentRight = viewPortHandler.contentRight()
    val contentTop = viewPortHandler.contentTop()
    val contentBottom = viewPortHandler.contentBottom()
    if (contentRight <= contentLeft || contentBottom <= contentTop) return

    canvas.save()
    canvas.clipRect(contentLeft, contentTop, contentRight, contentBottom)
    try {
    if (smcPrefs.smcOrderBlocks || smcPrefs.smcFvg) {
        // OB de otro TF que pisa tu OB: banda gris debajo de la caja (se superpone, igual que el FVG)
        if (smcPrefs.smcOrderBlocks) {
            smc.obConfluence.forEach { band ->
                val top = floatArrayOf(0f, band.top.toFloat())
                trans.pointValuesToPixel(top)
                val bot = floatArrayOf(0f, band.bottom.toFloat())
                trans.pointValuesToPixel(bot)
                val xs = floatArrayOf(band.startIdx.toFloat(), 0f)
                trans.pointValuesToPixel(xs)
                val xe = floatArrayOf(band.endIdx.toFloat(), 0f)
                trans.pointValuesToPixel(xe)
                if (xe[0] < contentLeft || xs[0] > contentRight) return@forEach
                yTagRect.set(
                    xs[0].coerceIn(contentLeft, contentRight),
                    min(top[1], bot[1]),
                    xe[0].coerceIn(contentLeft, contentRight),
                    max(top[1], bot[1])
                )
                canvas.drawRect(yTagRect, smcConfluencePaint)
            }
        }
        // chips ya colocados: solo se evita el choque contra otro chip, no contra uno lejano
        val placedTags = ArrayList<RectF>(smc.zones.size)
        smc.zones.forEach { z ->
            val wantOb = smcPrefs.smcOrderBlocks && z.kind == SmcZoneKind.ORDER_BLOCK
            val wantFvg = smcPrefs.smcFvg && z.kind == SmcZoneKind.FVG
            if (!wantOb && !wantFvg) return@forEach
            // zona llenada/invalidada: fuera del grafico, ya no sirve como referencia
            if (z.mitigated) return@forEach
            // la zona viva llega hasta el borde derecho
            val zoneEnd = candles.size - 1
            if (zoneEnd < visibleStart || z.startIdx > visibleEnd) return@forEach
            val s = max(z.startIdx, 0)
            val e = min(zoneEnd, candles.size - 1)
            if (e <= s) return@forEach
            val xs = floatArrayOf(s.toFloat(), 0f)
            trans.pointValuesToPixel(xs)
            val xe = floatArrayOf(e.toFloat(), 0f)
            trans.pointValuesToPixel(xe)
            val top = floatArrayOf(0f, z.top.toFloat())
            trans.pointValuesToPixel(top)
            val bot = floatArrayOf(0f, z.bottom.toFloat())
            trans.pointValuesToPixel(bot)
            yTagRect.set(
                min(xs[0], xe[0]).coerceIn(contentLeft, contentRight),
                min(top[1], bot[1]),
                max(xs[0], xe[0]).coerceIn(contentLeft, contentRight),
                max(top[1], bot[1])
            )
            val paint = when {
                z.kind == SmcZoneKind.ORDER_BLOCK && z.bullish -> smcObBullPaint
                z.kind == SmcZoneKind.ORDER_BLOCK -> smcObBearPaint
                z.bullish -> smcFvgBullPaint
                else -> smcFvgBearPaint
            }
            canvas.drawRect(yTagRect, paint)
            // borde punteado del lado + tag al inicio del bloque
            val edge = if (z.bullish) smcObBullEdge else smcObBearEdge
            canvas.drawRect(yTagRect, edge)
            // FVG: punteada al medio pa' marcar la zona de entrada
            if (z.kind == SmcZoneKind.FVG) {
                val midY = (yTagRect.top + yTagRect.bottom) / 2f
                canvas.drawLine(yTagRect.left, midY, yTagRect.right, midY, smcEqLinePaint)
            }
            // una banda de confluencia ya resume el grupo con su tag: la zona no repite chip
            val covered = if (z.kind == SmcZoneKind.FVG) {
                smc.confluence.any { b ->
                    z.startIdx >= b.startIdx && z.endIdx <= b.endIdx &&
                        min(b.top, z.top) > max(b.bottom, z.bottom)
                }
            } else {
                smc.obConfluence.any { b -> min(b.top, z.top) > max(b.bottom, z.bottom) }
            }
            if (covered) return@forEach
            val tagPrefix = if (z.kind == SmcZoneKind.FVG) "FVG" else "OB"
            val tag = "$tagPrefix·${stateRef.value.selectedInterval}"
            val tagPaint = when {
                z.kind == SmcZoneKind.ORDER_BLOCK && z.bullish -> smcObBullTagPaint
                z.kind == SmcZoneKind.ORDER_BLOCK -> smcObBearTagPaint
                else -> smcFvgTagPaint
            }
            // chip pegado al borde derecho de su caja, a la izquierda de los precios del eje
            val tw = tagPaint.measureText(tag) + 14f
            val th = tagPaint.textSize + 8f
            val boxRight = min(xe[0], contentRight - AXIS_LABEL_RESERVE_DP * density)
            val lx = (boxRight - tw - 4f).coerceAtLeast(contentLeft)
            if (lx + tw > contentRight) return@forEach
            var ly = (yTagRect.top + 2f).coerceIn(contentTop, (contentBottom - th).coerceAtLeast(contentTop))
            // baja solo mientras choque con otro chip; si ya no cabe, no se dibuja
            while (placedTags.any { it.intersects(lx, ly, lx + tw, ly + th + 2f) }) ly += th + 2f
            if (ly + th > contentBottom) return@forEach
            placedTags += RectF(lx, ly, lx + tw, ly + th)
            yTagRect.set(lx, ly, lx + tw, ly + th)
            canvas.drawRoundRect(yTagRect, 4f, 4f, smcChipPaint)
            canvas.drawText(tag, lx + 7f, ly + th - 6f, tagPaint)
        }

        // un chip por banda de OB: el tag agrupa el grupo y no se repite por cada caja
        if (smcPrefs.smcOrderBlocks) {
            smc.obConfluence.forEach { band ->
                val top = floatArrayOf(0f, band.top.toFloat())
                trans.pointValuesToPixel(top)
                val bot = floatArrayOf(0f, band.bottom.toFloat())
                trans.pointValuesToPixel(bot)
                val xs = floatArrayOf(band.startIdx.toFloat(), 0f)
                trans.pointValuesToPixel(xs)
                val xe = floatArrayOf(band.endIdx.toFloat(), 0f)
                trans.pointValuesToPixel(xe)
                if (xe[0] < contentLeft || xs[0] > contentRight) return@forEach
                // lado del OB propio que pisa la banda
                val own = smc.zones.firstOrNull {
                    it.kind == SmcZoneKind.ORDER_BLOCK && !it.mitigated && it.startIdx == band.startIdx
                } ?: smc.zones.firstOrNull {
                    it.kind == SmcZoneKind.ORDER_BLOCK && !it.mitigated &&
                        min(it.top, band.top) > max(it.bottom, band.bottom)
                }
                val tagPaint = if (own?.bullish == true) smcObBullTagPaint else smcObBearTagPaint
                val tag = "OB·${stateRef.value.selectedInterval}" +
                    sortTfsForTag(band.tfs).joinToString("") { "+$it" }
                val tw = tagPaint.measureText(tag) + 14f
                val th = tagPaint.textSize + 8f
                // pegado al borde derecho de la banda, no en una columna fija
                val boxRight = min(xe[0], contentRight - AXIS_LABEL_RESERVE_DP * density)
                val lx = (boxRight - tw - 4f).coerceAtLeast(contentLeft)
                if (lx + tw > contentRight) return@forEach
                var ly = (min(top[1], bot[1]) + 2f)
                    .coerceIn(contentTop, (contentBottom - th).coerceAtLeast(contentTop))
                while (placedTags.any { it.intersects(lx, ly, lx + tw, ly + th + 2f) }) ly += th + 2f
                if (ly + th > contentBottom) return@forEach
                placedTags += RectF(lx, ly, lx + tw, ly + th)
                yTagRect.set(lx, ly, lx + tw, ly + th)
                canvas.drawRoundRect(yTagRect, 4f, 4f, smcChipPaint)
                canvas.drawText(tag, lx + 7f, ly + th - 6f, tagPaint)
            }
        }
    }

    if (smcPrefs.smcStructure) {
        smc.events.forEach { ev ->
            if (ev.breakIdx < visibleStart || ev.swingIdx > visibleEnd) return@forEach
            val lvl = floatArrayOf(0f, ev.levelPrice.toFloat())
            trans.pointValuesToPixel(lvl)
            val py = lvl[1]
            // un nivel fuera de lo que se ve no se pega al borde: no hay vela que lo respalde
            if (py < contentTop || py > contentBottom) return@forEach
            val xs = floatArrayOf(ev.swingIdx.toFloat(), 0f)
            trans.pointValuesToPixel(xs)
            val xb = floatArrayOf(ev.breakIdx.toFloat(), 0f)
            trans.pointValuesToPixel(xb)
            val linePaint = if (ev.bullish) smcBullLinePaint else smcBearLinePaint
            val labelPaint = if (ev.bullish) smcBullLabelPaint else smcBearLabelPaint
            canvas.drawLine(
                xs[0].coerceIn(contentLeft, contentRight), py,
                xb[0].coerceIn(contentLeft, contentRight), py, linePaint
            )
            val label = if (ev.kind == SmcEventKind.BOS) "BOS" else "CHoCH"
            drawSmcChip(canvas, label, labelPaint, xs[0], py, ev.bullish, contentLeft, contentRight, contentTop, contentBottom, placeLeft = true)
        }
    }

    if (smcPrefs.smcEqhl) {
        smc.eqLevels.forEach { eq ->
            if (eq.idx2 < visibleStart || eq.idx1 > visibleEnd) return@forEach
            val pts = floatArrayOf(0f, eq.price.toFloat())
            trans.pointValuesToPixel(pts)
            val py = pts[1]
            if (py < contentTop || py > contentBottom) return@forEach
            val x1 = floatArrayOf(eq.idx1.toFloat(), 0f)
            trans.pointValuesToPixel(x1)
            val x2 = floatArrayOf(eq.idx2.toFloat(), 0f)
            trans.pointValuesToPixel(x2)
            canvas.drawLine(
                x1[0].coerceIn(contentLeft, contentRight), py,
                x2[0].coerceIn(contentLeft, contentRight), py, smcEqPaint
            )
            val label = if (eq.isHigh) "EQH" else "EQL"
            drawSmcChip(canvas, label, smcEqLabelPaint, x1[0], py, eq.isHigh, contentLeft, contentRight, contentTop, contentBottom, placeLeft = true)
        }
    }

    // pools BSL/SSL + barridos, tags al borde derecho con stagger
    if (smcPrefs.smcLiquidity) {
        var lastTagY = Float.NEGATIVE_INFINITY
        smc.liquidity.sortedByDescending { it.idx }.forEach { liq ->
            if (liq.idx > visibleEnd) return@forEach
            val pts = floatArrayOf(0f, liq.price.toFloat())
            trans.pointValuesToPixel(pts)
            val py = pts[1]
            // pool fuera del rango visible: no se pega al borde
            if (py < contentTop || py > contentBottom) return@forEach
            val x0 = floatArrayOf(liq.idx.toFloat(), 0f)
            trans.pointValuesToPixel(x0)
            val endIdx = liq.sweepIdx ?: (candles.size - 1)
            if (endIdx < visibleStart) return@forEach
            val x1 = floatArrayOf(endIdx.toFloat(), 0f)
            trans.pointValuesToPixel(x1)
            val linePaint = when {
                liq.swept -> smcSweptPaint
                liq.isBuySide -> smcBslPaint
                else -> smcSslPaint
            }
            // El tag se decide ANTES de la linea: toda linea dibujada lleva su
            // nombre y, si el chip no cabe (pegado al borde o encima del
            // anterior), no se dibuja ninguno de los dos. Antes el chip se
            // apilaba contra el fondo y con muchos niveles se solapaban.
            val label = when {
                liq.swept -> "SWEEP"
                liq.isBuySide -> "LIQ↓"
                else -> "LIQ↑"
            }
            val labelPaint = when {
                liq.swept -> smcSweepLabelPaint
                liq.isBuySide -> smcBslLabelPaint
                else -> smcSslLabelPaint
            }
            val w = labelPaint.measureText(label) + 14f
            val h = labelPaint.textSize + 8f
            val arriba = py - h - 4f
            val abajo = py + 4f
            val ly = when {
                arriba >= contentTop && abs(arriba - lastTagY) >= h + 4f -> arriba
                abajo + h <= contentBottom && abs(abajo - lastTagY) >= h + 4f -> abajo
                else -> return@forEach
            }
            lastTagY = ly
            val lineEndX = x1[0].coerceIn(contentLeft, contentRight)
            val lx = (lineEndX - w - 4f)
                .coerceIn(contentLeft, (contentRight - w).coerceAtLeast(contentLeft))
            canvas.drawLine(
                x0[0].coerceIn(contentLeft, contentRight), py,
                lineEndX, py, linePaint
            )
            yTagRect.set(lx, ly, lx + w, ly + h)
            canvas.drawRoundRect(yTagRect, 4f, 4f, smcChipPaint)
            canvas.drawText(label, lx + 7f, ly + h - 6f, labelPaint)
        }
    }

    // bandas grises donde el FVG de otro TF pisa tu zona
    if (smcPrefs.smcFvg) {
        // pasada 1: rectangulos (el orden da igual, misma pintura)
        val confTags = ArrayList<Triple<Float, Float, List<String>>>(smc.confluence.size)
        smc.confluence.forEach { band ->
            val top = floatArrayOf(0f, band.top.toFloat())
            trans.pointValuesToPixel(top)
            val bot = floatArrayOf(0f, band.bottom.toFloat())
            trans.pointValuesToPixel(bot)
            val xs = floatArrayOf(band.startIdx.toFloat(), 0f)
            trans.pointValuesToPixel(xs)
            val xe = floatArrayOf(band.endIdx.toFloat(), 0f)
            trans.pointValuesToPixel(xe)
            if (xe[0] < contentLeft || xs[0] > contentRight) return@forEach
            yTagRect.set(
                xs[0].coerceIn(contentLeft, contentRight),
                min(top[1], bot[1]),
                xe[0].coerceIn(contentLeft, contentRight),
                max(top[1], bot[1])
            )
            canvas.drawRect(yTagRect, smcConfluencePaint)
            // tag compuesto: una linea si entra, dos si es largo, texto pelado
            val ownTf = stateRef.value.selectedInterval
            val confLine1 = "FVG·$ownTf"
            val confLine2 = buildString {
                sortTfsForTag(band.tfs).forEach { append("+").append(it) }
                if (band.hasOb) append(" +OB")
            }.toString()
            val fullTag = "$confLine1$confLine2"
            val availRight = (contentRight - yTagRect.right - 8f).coerceAtLeast(0f)
            val confLines = if (confLine2.isBlank() ||
                smcConfluenceTagPaint.measureText(fullTag) <= availRight
            ) {
                listOf(fullTag)
            } else {
                listOf(confLine1, confLine2)
            }
            val centerY = (min(top[1], bot[1]) + max(top[1], bot[1])) / 2f
            confTags.add(Triple(centerY, yTagRect.right, confLines))
        }
        // pasada 2: tags de arriba hacia abajo para que el stagger no haga cascada
        var lastConfBottom = Float.NEGATIVE_INFINITY
        confTags.sortedBy { it.first }.forEach { (center, rectRight, confLines) ->
            val confH = smcConfluenceTagPaint.textSize + 4f
            val blockH = confLines.size * confH
            // centrado vertical al costado de su propio rectangulo + stagger por bloque
            var centerY = center
            if (centerY - blockH / 2f < lastConfBottom + 4f) {
                centerY = lastConfBottom + 4f + blockH / 2f
            }
            lastConfBottom = centerY + blockH / 2f
            val maxW = confLines.maxOf { smcConfluenceTagPaint.measureText(it) }
            val confLx = (rectRight + 4f).coerceIn(contentLeft, (contentRight - maxW).coerceAtLeast(contentLeft))
            var confTy = (centerY - blockH / 2f).coerceIn(contentTop, (contentBottom - blockH).coerceAtLeast(contentTop))
            confLines.forEach { ln ->
                canvas.drawText(ln, confLx, confTy + confH - 4f, smcConfluenceTagPaint)
                confTy += confH
            }
        }
    }
    } finally {
        canvas.restore()
    }
}

// chip oscuro para que el tag se lea sobre las velas
internal fun PriceCombinedChart.drawSmcChip(
    canvas: Canvas,
    label: String,
    labelPaint: Paint,
    anchorX: Float,
    anchorY: Float,
    above: Boolean,
    contentLeft: Float,
    contentRight: Float,
    contentTop: Float,
    contentBottom: Float,
    placeLeft: Boolean = false
) {
    val w = labelPaint.measureText(label) + 4f
    val h = labelPaint.textSize + 4f
    val lx = if (placeLeft) {
        (anchorX - w - 4f).coerceIn(contentLeft, (contentRight - w).coerceAtLeast(contentLeft))
    } else {
        (anchorX + 4f).coerceIn(contentLeft, (contentRight - w).coerceAtLeast(contentLeft))
    }
    val ly = if (above) {
        (anchorY - h - 4f).coerceIn(contentTop, (contentBottom - h).coerceAtLeast(contentTop))
    } else {
        (anchorY + 4f).coerceIn(contentTop, (contentBottom - h).coerceAtLeast(contentTop))
    }
    canvas.drawText(label, lx, ly + h - 4f, labelPaint)
}

internal fun PriceCombinedChart.trimRatio(r: Float): String {
    val s = String.format(Locale.US, "%.3f", r).trimEnd('0').trimEnd('.')
    if (s.isEmpty()) return "0"
    // estilo tradingview: sin cero inicial (.618 en vez de 0.618)
    return if (s.startsWith("0.")) s.substring(1) else s
}








