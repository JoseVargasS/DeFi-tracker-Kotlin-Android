package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.*
import android.graphics.Canvas
import android.graphics.Color as GraphicsColor
import com.defitracker.app.core.CandleData
import com.defitracker.app.core.SMC_PREMIUM_LOOKBACK
import com.defitracker.app.core.SmcEventKind
import com.defitracker.app.core.SmcZoneKind
import com.defitracker.app.core.sortTfsForTag
import com.defitracker.app.presentation.crypto_detail.*
import com.defitracker.app.ui.theme.ChartColors
import com.github.mikephil.charting.components.YAxis
import java.util.Locale
import kotlin.math.*

private const val SMC_TAG_PAD_X = 14f
private const val SMC_TAG_PAD_Y = 6f

// Aire entre el borde derecho de la vela y el tag. Sin esto el tag arrancaba
// dentro de la ultima vela: pointValuesToPixel da su CENTRO, no su borde.
internal const val SMC_TAG_GAP = 10f

// Borde derecho real de la vela cuyo centro cae en `endXPx`. La caja de una zona
// terminaba en el centro, asi que la vela asomaba medio cuerpo fuera de ella y
// parecia una franja pintada aparte.
internal fun smcZoneRightEdge(endXPx: Float, halfBar: Float): Float = endXPx + halfBar

// Ancla del tag: fuera de la vela y con aire, nunca encima.
internal fun smcTagAnchor(rightEdge: Float, gap: Float = SMC_TAG_GAP): Float = rightEdge + gap

// El tag FVG/OB vive en el CENTRO del lado derecho de SU rectangulo: centrado en
// el alto de su zona y clampizado al panel. Antes vivia en el tope y desaparecia si
// no entraba completo, que lo despegaba de su zona en un pan vertical.
// null solo cuando el tag es mas alto que todo el panel: ahi no hay donde ponerlo.
internal fun smcTagY(
    topY: Float,
    botY: Float,
    tagH: Float,
    contentTop: Float,
    contentBottom: Float
): Float? {
    if (tagH > contentBottom - contentTop) return null
    val centro = (min(topY, botY) + max(topY, botY)) / 2f - tagH / 2f
    return centro.coerceIn(contentTop, contentBottom - tagH)
}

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

    // ancho de la vela: pointValuesToPixel devuelve el centro, no el borde
    val pxA = floatArrayOf(0f, 0f)
    val pxB = floatArrayOf(1f, 0f)
    trans.pointValuesToPixel(pxA)
    trans.pointValuesToPixel(pxB)
    val halfBar = abs(pxB[0] - pxA[0]) / 2f

    canvas.save()
    // los tags viven a la derecha de contentRight cuando la vela llega al borde:
    // el clip tiene que llegar al ancho de la vista o se recortan
    canvas.clipRect(contentLeft, contentTop, width.toFloat(), contentBottom)
    try {
    val pt = chartScratchPt
    if (smcPrefs.smcOrderBlocks || smcPrefs.smcFvg) {
        // OB de otro TF que pisa tu OB: banda gris debajo de la caja (se superpone, igual que el FVG)
        if (smcPrefs.smcOrderBlocks) {
            // la banda llega al borde VIVO, igual que la de FVG: congelada en su endIdx
            // la banda quedaba corta y la caja del grupo asomaba fuera, que se leia como
            // un rectangulo metido en otro
            val bandEnd = candles.size - 1
            smc.obConfluence.forEach { band ->
                pt[0] = 0f; pt[1] = band.top.toFloat(); trans.pointValuesToPixel(pt); val topY = pt[1]
                pt[0] = 0f; pt[1] = band.bottom.toFloat(); trans.pointValuesToPixel(pt); val botY = pt[1]
                pt[0] = band.startIdx.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val startX = pt[0]
                pt[0] = bandEnd.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val endX = pt[0]
                if (endX < contentLeft || startX > contentRight) return@forEach
                yTagRect.set(
                    startX.coerceIn(contentLeft, contentRight),
                    min(topY, botY),
                    smcZoneRightEdge(endX, halfBar).coerceIn(contentLeft, contentRight),
                    max(topY, botY)
                )
                canvas.drawRect(yTagRect, smcConfluencePaint)
            }
        }
        // FVG de TF superior: misma banda y misma capa que el OB (debajo de las cajas).
        // Antes se pintaba DESPUES de las cajas y se veian dos rectangulos por grupo.
        if (smcPrefs.smcFvg) {
            val bandEnd = candles.size - 1
            smc.confluence.forEach { band ->
                pt[0] = 0f; pt[1] = band.top.toFloat(); trans.pointValuesToPixel(pt); val topY = pt[1]
                pt[0] = 0f; pt[1] = band.bottom.toFloat(); trans.pointValuesToPixel(pt); val botY = pt[1]
                pt[0] = band.startIdx.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val startX = pt[0]
                // la banda llega al borde vivo, no al endIdx congelado al detectarla
                pt[0] = bandEnd.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val endX = pt[0]
                if (endX < contentLeft || startX > contentRight) return@forEach
                yTagRect.set(
                    startX.coerceIn(contentLeft, contentRight),
                    min(topY, botY),
                    smcZoneRightEdge(endX, halfBar).coerceIn(contentLeft, contentRight),
                    max(topY, botY)
                )
                canvas.drawRect(yTagRect, smcConfluencePaint)
            }
        }
        fun drawBoxTag(
            line1: String,
            line2: String,
            tagPaint: Paint,
            anchorRight: Float,
            topY: Float,
            botY: Float
        ) {
            val fullTag = if (line2.isEmpty()) line1 else "$line1$line2"
            val availRight = (contentRight - anchorRight - 8f).coerceAtLeast(0f)
            val twoLines = line2.isNotEmpty() && tagPaint.measureText(fullTag) + SMC_TAG_PAD_X > availRight
            val maxLineW = if (twoLines) {
                max(tagPaint.measureText(line1), tagPaint.measureText(line2))
            } else {
                tagPaint.measureText(fullTag)
            }
            val lineH = tagPaint.textSize + 4f
            val tw = maxLineW + SMC_TAG_PAD_X
            val th = (if (twoLines) 2f * lineH else lineH) + SMC_TAG_PAD_Y
            val maxRight = (contentRight - tw - 4f).coerceAtLeast(contentLeft)
            // el ancla ya viene con el aire puesto (smcTagAnchor): no se suma nada aca
            val lx = anchorRight.coerceIn(contentLeft, maxRight)
            if (lx + tw > contentRight) return
            // El tag vive centrado en el alto de SU rectangulo, clampizado al panel: acompana
            // a su zona en un pan vertical en vez de morir en el borde.
            val ly = smcTagY(topY, botY, th, contentTop, contentBottom) ?: return
            yTagRect.set(lx, ly, lx + tw, ly + th)
            canvas.drawRoundRect(yTagRect, 4f, 4f, smcChipPaint)
            if (twoLines) {
                canvas.drawText(line1, lx + 7f, ly + 3f + lineH - 4f, tagPaint)
                canvas.drawText(line2, lx + 7f, ly + 3f + 2f * lineH - 4f, tagPaint)
            } else {
                canvas.drawText(fullTag, lx + 7f, ly + 3f + lineH - 4f, tagPaint)
            }
        }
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
            pt[0] = s.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val startX = pt[0]
            pt[0] = e.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val endX = pt[0]
            pt[0] = 0f; pt[1] = z.top.toFloat(); trans.pointValuesToPixel(pt); val topY = pt[1]
            pt[0] = 0f; pt[1] = z.bottom.toFloat(); trans.pointValuesToPixel(pt); val botY = pt[1]
            // la caja llega hasta el BORDE de la ultima vela, no a su centro: si no, la
            // vela asoma medio cuerpo fuera y parece una franja pintada aparte
            yTagRect.set(
                min(startX, endX).coerceIn(contentLeft, contentRight),
                min(topY, botY),
                smcZoneRightEdge(endX, halfBar).coerceIn(contentLeft, contentRight),
                max(topY, botY)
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
            val tagPaint = when {
                z.kind == SmcZoneKind.ORDER_BLOCK && z.bullish -> smcObBullTagPaint
                z.kind == SmcZoneKind.ORDER_BLOCK -> smcObBearTagPaint
                else -> smcFvgTagPaint
            }
            drawBoxTag(
                line1 = "$tagPrefix·${stateRef.value.selectedInterval}",
                line2 = "",
                tagPaint = tagPaint,
                anchorRight = smcTagAnchor(smcZoneRightEdge(endX, halfBar)),
                topY = topY,
                botY = botY
            )
        }

        // un chip por banda de OB: el tag agrupa el grupo y no se repite por cada caja
        if (smcPrefs.smcOrderBlocks) {
            // la banda y su tag llegan al borde VIVO, igual que las de FVG: anclarlos
            // al endIdx congelado dejaba el tag a mitad del chart, sobre las velas
            val bandEnd = candles.size - 1
            smc.obConfluence.forEach { band ->
                pt[0] = 0f; pt[1] = band.top.toFloat(); trans.pointValuesToPixel(pt); val topY = pt[1]
                pt[0] = 0f; pt[1] = band.bottom.toFloat(); trans.pointValuesToPixel(pt); val botY = pt[1]
                pt[0] = band.startIdx.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val startX = pt[0]
                pt[0] = bandEnd.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val endX = pt[0]
                if (endX < contentLeft || startX > contentRight) return@forEach
                // lado del OB propio que pisa la banda
                val own = smc.zones.firstOrNull {
                    it.kind == SmcZoneKind.ORDER_BLOCK && !it.mitigated && it.startIdx == band.startIdx
                } ?: smc.zones.firstOrNull {
                    it.kind == SmcZoneKind.ORDER_BLOCK && !it.mitigated &&
                        min(it.top, band.top) > max(it.bottom, band.bottom)
                }
                val tagPaint = if (own?.bullish == true) smcObBullTagPaint else smcObBearTagPaint
                val extraTfs = buildString {
                    sortTfsForTag(band.tfs).forEach { append("+").append(it) }
                }
                drawBoxTag(
                    line1 = "OB·${stateRef.value.selectedInterval}",
                    line2 = extraTfs,
                    tagPaint = tagPaint,
                    anchorRight = smcTagAnchor(smcZoneRightEdge(endX, halfBar)),
                    topY = topY,
                    botY = botY
                )
            }
        }
        // un chip por banda de confluencia FVG: la banda ya se dibujo debajo de la caja,
        // y el tag se ancla al borde VIVO, no al endIdx congelado al detectarla
        if (smcPrefs.smcFvg) {
            val ownTf = stateRef.value.selectedInterval
            val bandEnd = candles.size - 1
            smc.confluence.forEach { band ->
                pt[0] = 0f; pt[1] = band.top.toFloat(); trans.pointValuesToPixel(pt); val topY = pt[1]
                pt[0] = 0f; pt[1] = band.bottom.toFloat(); trans.pointValuesToPixel(pt); val botY = pt[1]
                pt[0] = band.startIdx.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val startX = pt[0]
                pt[0] = bandEnd.toFloat(); pt[1] = 0f; trans.pointValuesToPixel(pt); val endX = pt[0]
                if (endX < contentLeft || startX > contentRight) return@forEach
                val extraTfs = buildString {
                    sortTfsForTag(band.tfs).forEach { append("+").append(it) }
                    if (band.hasOb) append(" +OB")
                }
                drawBoxTag(
                    line1 = "FVG·$ownTf",
                    line2 = extraTfs,
                    tagPaint = smcConfluenceTagPaint,
                    anchorRight = smcTagAnchor(smcZoneRightEdge(endX, halfBar)),
                    topY = topY,
                    botY = botY
                )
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
            drawChartChip(canvas, label, labelPaint, smcChipPaint, yTagRect)
        }
    }
    } finally {
        canvas.restore()
    }
}

// etiqueta de estructura (BOS/CHoCH/EQH/EQL): mismo chip que las zonas, si no
// el texto pelado se pierde donde el OB/FVG de al lado si se lee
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
    val w = labelPaint.measureText(label) + 14f
    val h = labelPaint.textSize + 12f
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
    yTagRect.set(lx, ly, lx + w, ly + h)
    drawChartChip(canvas, label, labelPaint, smcChipPaint, yTagRect)
}

internal fun PriceCombinedChart.trimRatio(r: Float): String {
    val s = String.format(Locale.US, "%.3f", r).trimEnd('0').trimEnd('.')
    if (s.isEmpty()) return "0"
    // estilo tradingview: sin cero inicial (.618 en vez de 0.618)
    return if (s.startsWith("0.")) s.substring(1) else s
}








