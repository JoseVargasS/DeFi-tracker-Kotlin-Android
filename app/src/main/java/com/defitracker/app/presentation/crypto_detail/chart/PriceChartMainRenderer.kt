package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.*
import android.graphics.Canvas
import android.graphics.Color as GraphicsColor
import com.defitracker.app.core.CandleData
import com.defitracker.app.core.formatAxisPrice
import com.defitracker.app.core.formatPriceForChart
import com.defitracker.app.presentation.crypto_detail.*
import com.defitracker.app.ui.theme.ChartColors
import com.github.mikephil.charting.components.YAxis
import java.util.Locale
import kotlin.math.*
import kotlin.math.max
import kotlin.math.roundToInt

internal fun PriceCombinedChart.drawPinnedYLabels(canvas: Canvas, candles: List<CandleData>) {
    if (candles.isEmpty()) return
    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val contentRight = viewPortHandler.contentRight()
    val contentTop = viewPortHandler.contentTop()
    val contentBottom = viewPortHandler.contentBottom()
    val refClose = candles.lastOrNull()?.close ?: 0.0
    // rango del eje como respaldo: con un rect/transform degenerado el eje se
    // quedaba sin numeros hasta que salias y volvias a entrar
    val axisA = axisLeft.axisMinimum
    val axisB = axisLeft.axisMaximum
    val axisLo = (if (axisA < axisB) axisA else axisB).toDouble()
    val axisHi = (if (axisA > axisB) axisA else axisB).toDouble()
    val n = 6
    for (i in 0 until n) {
        val py = contentTop + (contentBottom - contentTop) * i / (n - 1)
        val raw = trans.getValuesByTouchPoint(0f, py).y
        val v: Double = when {
            raw.isFinite() -> raw.toDouble()
            axisHi > axisLo -> axisHi - (axisHi - axisLo) * i / (n - 1)
            else -> refClose
        }
        if (!v.isFinite()) continue
        canvas.drawText(
            formatAxisPrice(v, refClose, stateRef.value.daySubDollar),
            contentRight - 6f,
            py + pinnedYLabelPaint.textSize * 0.35f,
            pinnedYLabelPaint
        )
    }
}

// chip de precio pegado al eje derecho (rectangulos y herramienta Medir)
internal fun PriceCombinedChart.drawAxisPriceChip(canvas: Canvas, price: Double, top: Float) {
    val refClose = stateRef.value.candles.lastOrNull()?.close ?: price
    val txt = formatAxisPrice(price, refClose, stateRef.value.daySubDollar)
    val h = drawLabelPaint.textSize + 8f
    val w = drawLabelPaint.measureText(txt) + 12f
    val leftRaw = viewPortHandler.contentRight() + 2f
    val offRight = (leftRaw + w - (width.toFloat() - 2f)).coerceAtLeast(0f)
    val left = leftRaw - offRight
    val chipTop = top.coerceIn(
        viewPortHandler.contentTop(),
        (viewPortHandler.contentBottom() - h).coerceAtLeast(viewPortHandler.contentTop())
    )
    yTagRect.set(left, chipTop, left + w, chipTop + h)
    val previousColor = drawLabelPaint.color
    drawLabelPaint.color = GraphicsColor.WHITE
    drawChartChip(canvas, txt, drawLabelPaint, drawChipPaint, yTagRect, radius = 4f, padX = 6f)
    drawLabelPaint.color = previousColor
}

// linea punteada + tag con precio actual y countdown al cierre
internal fun PriceCombinedChart.drawLastPriceTag(canvas: Canvas, candles: List<CandleData>) {
    val current = stateRef.value
    val last = candles.lastOrNull()
    if (last == null) {
        lastPriceTagRect.setEmpty()
        return
    }
    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val contentLeft = viewPortHandler.contentLeft()
    val contentRight = viewPortHandler.contentRight()
    val contentTop = viewPortHandler.contentTop()
    val contentBottom = viewPortHandler.contentBottom()

    val pts = floatArrayOf((candles.size - 1).toFloat(), last.close.toFloat())
    trans.pointValuesToPixel(pts)
    val py = pts[1].coerceIn(contentTop, contentBottom)

    val tagColor = if (last.close >= last.open) {
        GraphicsColor.parseColor(ChartColors.CHART_GREEN_HEX)
    } else {
        GraphicsColor.parseColor(ChartColors.CHART_RED_HEX)
    }
    lastPriceLinePaint.color = tagColor
    lastPriceTagPaint.color = tagColor
    canvas.drawLine(contentLeft, py, contentRight, py, lastPriceLinePaint)

    val priceText = formatPriceForChart(last.close, stateRef.value.daySubDollar)
    val countdown = formatCandleCountdown(current.selectedInterval, last.time)
    val textSize = lastPriceTextPaint.textSize
    val padX = 12f
    val padY = 6f
    val tagW = max(
        lastPriceTextPaint.measureText(priceText),
        lastPriceTextPaint.measureText(countdown)
    ) + padX * 2f
    val tagH = textSize * 2f + padY * 2f + 6f
    val chartW = width.toFloat()
    // paneado atras: el tag deja su sitio al boton que vuelve al vivo (OKX)
    val atLiveEdge = highestVisibleX >= candles.size - 1.5f
    val jumpSize = 26f * density
    val jumpGap = 6f
    val maxTagRight = chartW - 2f - if (atLiveEdge) 0f else jumpSize + jumpGap
    var tagRight = contentRight - 2f + tagW
    if (tagRight > maxTagRight) {
        tagRight = maxTagRight
    }
    val tagLeft = tagRight - tagW
    val tagTop = (py - tagH / 2f).coerceIn(
        contentTop,
        max(contentTop, contentBottom - tagH)
    )
    lastPriceTagRect.set(tagLeft, tagTop, tagRight, tagTop + tagH)
    yTagRect.set(lastPriceTagRect)
    lastPriceCountdown = countdown
    canvas.drawRoundRect(yTagRect, 6f, 6f, lastPriceTagPaint)
    canvas.drawText(priceText, yTagRect.centerX(), tagTop + padY + textSize, lastPriceTextPaint)
    canvas.drawText(countdown, yTagRect.centerX(), tagTop + padY + textSize * 2f + 4f, lastPriceTextPaint)

    if (atLiveEdge) {
        lastPriceJumpRect.setEmpty()
        return
    }
    // boton con chevron ">>" pegado al borde derecho
    val jumpLeft = chartW - 2f - jumpSize
    val jumpTop = (py - jumpSize / 2f).coerceIn(
        contentTop,
        (contentBottom - jumpSize).coerceAtLeast(contentTop)
    )
    lastPriceJumpRect.set(jumpLeft, jumpTop, jumpLeft + jumpSize, jumpTop + jumpSize)
    canvas.drawRoundRect(lastPriceJumpRect, 7f, 7f, drawChipPaint)
    canvas.drawRoundRect(lastPriceJumpRect, 7f, 7f, lastPriceJumpBorderPaint)
    val cx = lastPriceJumpRect.centerX()
    val cy = lastPriceJumpRect.centerY()
    val a = jumpSize * 0.15f
    lastPriceJumpPath.reset()
    lastPriceJumpPath.moveTo(cx - a * 1.7f, cy - a)
    lastPriceJumpPath.lineTo(cx - a * 0.3f, cy)
    lastPriceJumpPath.lineTo(cx - a * 1.7f, cy + a)
    lastPriceJumpPath.moveTo(cx + a * 0.3f, cy - a)
    lastPriceJumpPath.lineTo(cx + a * 1.7f, cy)
    lastPriceJumpPath.lineTo(cx + a * 0.3f, cy + a)
    canvas.drawPath(lastPriceJumpPath, lastPriceJumpPaint)
}

// tags de MAs de otro TF: codo punteado 45° + etiqueta al borde (1h.SMA20)
internal fun PriceCombinedChart.drawMaTfTags(canvas: Canvas, candles: List<CandleData>) {
    if (candles.isEmpty()) return
    val interval = stateRef.value.selectedInterval
    val mas = prefsRef.value.mas.filter { it.visible && it.timeframe != "chart" && it.timeframe != interval }
    if (mas.isEmpty()) return
    val lines = stateRef.value.maLines
    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val contentLeft = viewPortHandler.contentLeft()
    val contentRight = viewPortHandler.contentRight()
    val contentTop = viewPortHandler.contentTop()
    val contentBottom = viewPortHandler.contentBottom()
    data class Tag(val py: Float, val px: Float, val text: String, val color: Int)
    val tags = ArrayList<Tag>()
    mas.forEach { ma ->
        val line = lines[ma.id] ?: return@forEach
        if (line.isEmpty()) return@forEach
        val last = line.last()
        val pts = floatArrayOf(last.first.toFloat(), last.second.toFloat())
        trans.pointValuesToPixel(pts)
        val px = pts[0].coerceIn(contentLeft, contentRight)
        val py = pts[1].coerceIn(contentTop, contentBottom)
        val color = try {
            GraphicsColor.parseColor(ma.colorHex)
        } catch (_: Exception) {
            GraphicsColor.WHITE
        }
        val kind = if (ma.type == MaType.EMA) "EMA" else "SMA"
        tags.add(Tag(py, px, "${ma.timeframe}.$kind${ma.period}", color))
    }
    if (tags.isEmpty()) return
    tags.sortBy { it.py }
    val th = maTagTextPaint.textSize + 10f
    val minGap = th + 6f
    // codo 45° + horizontal a la altura del chip, apilados sin encimarse
    var cursor = Float.NEGATIVE_INFINITY
    tags.forEach { t ->
        // prefiere arriba del punto, abajo si no hay aire
        var cy = t.py - (th + minGap)
        if (cy < contentTop + th / 2f) cy = t.py + (th + minGap)
        cy = cy.coerceIn(contentTop + th / 2f, (contentBottom - th / 2f).coerceAtLeast(contentTop + th / 2f))
        if (cy < cursor) cy = cursor
        cy = min(cy, contentBottom - th / 2f)
        cursor = cy + minGap
        val tw = maTagTextPaint.measureText(t.text)
        val tagRight = contentRight - 4f
        val tagLeft = (tagRight - tw - 16f).coerceAtLeast(contentLeft)
        // 45°: avance horizontal = subida; luego recto hasta el tag
        var kx = (t.px + abs(cy - t.py)).coerceIn(contentLeft, contentRight)
        if (kx > tagLeft - 4f) kx = (tagLeft - 4f).coerceAtLeast(contentLeft)
        maTagDashPaint.color = t.color
        canvas.drawLine(t.px, t.py, kx, cy, maTagDashPaint)
        canvas.drawLine(kx, cy, tagLeft, cy, maTagDashPaint)
        val ty = cy - th / 2f
        yTagRect.set(tagLeft, ty, tagRight, ty + th)
        maTagTextPaint.color = t.color
        drawChartChip(canvas, t.text, maTagTextPaint, drawChipPaint, yTagRect)
    }
    maTagTextPaint.color = GraphicsColor.WHITE
}

// marca la primera vela cuando ya no hay historia mas atras
internal fun PriceCombinedChart.drawHistoryStart(canvas: Canvas, candles: List<CandleData>) {
    if (!stateRef.value.historyExhausted || candles.isEmpty()) return
    val contentLeft = viewPortHandler.contentLeft()
    val contentRight = viewPortHandler.contentRight()
    val contentTop = viewPortHandler.contentTop()
    val contentBottom = viewPortHandler.contentBottom()
    if (contentRight <= contentLeft || contentBottom <= contentTop) return
    val pts = floatArrayOf(0f, candles.first().low.toFloat())
    getTransformer(YAxis.AxisDependency.LEFT).pointValuesToPixel(pts)
    // solo cuando el inicio esta a la vista
    if (pts[0] < contentLeft - 1f || pts[0] > contentRight) return

    val text = "Aquí empieza todo"
    val textSize = maTagTextPaint.textSize
    val icon = textSize * 1.3f
    val padX = 10f
    val padY = 7f
    val h = max(icon, textSize) + padY * 2f
    val w = padX * 2f + icon + 8f + maTagTextPaint.measureText(text)
    // siempre a la izquierda de la vela 0: con la vela en el borde el chip se sale al
    // margen del eje, pero nunca tapa la vela ni queda a su derecha
    val left = pts[0] - 12f - w
    if (left + w <= 2f) return
    val top = ((contentTop + contentBottom) / 2f - h / 2f)
        .coerceIn(contentTop + 2f, max(contentTop + 2f, contentBottom - h))
    // rect propio: yTagRect lo comparten los tags de precio y sus hit tests
    val chip = RectF(left, top, left + w, top + h)
    canvas.drawRoundRect(chip, 8f, 8f, drawChipPaint)
    historyDinoDrawable()?.let { dino ->
        val iconTop = top + (h - icon) / 2f
        dino.setBounds(
            (left + padX).toInt(),
            iconTop.toInt(),
            (left + padX + icon).toInt(),
            (iconTop + icon).toInt()
        )
        dino.draw(canvas)
    }
    val previousColor = maTagTextPaint.color
    maTagTextPaint.color = GraphicsColor.parseColor(ChartColors.TEXT_SECONDARY_HEX)
    canvas.drawText(text, left + padX + icon + 8f, top + h / 2f + textSize * 0.35f, maTagTextPaint)
    maTagTextPaint.color = previousColor
}

// volumen taker apilado (buy abajo, sell arriba) al fondo del chart
internal fun PriceCombinedChart.drawPriceChart(canvas: Canvas) {
    val entries = stateRef.value.candles
    if (entries.isEmpty()) {
        drawBaseChart(canvas)
        return
    }

    val visibleStart = lowestVisibleX.toInt().coerceIn(0, entries.size - 1)
    val visibleEnd = highestVisibleX.toInt().coerceIn(0, entries.size - 1)
    if (visibleStart >= visibleEnd) {
        drawBaseChart(canvas)
        return
    }
    // rect degenerado (ancho/alto cero en layout o cambio de TF):
    // ningun coerceIn de etiquetas abajo puede reventar
    if (viewPortHandler.contentRight() <= viewPortHandler.contentLeft() ||
        viewPortHandler.contentBottom() <= viewPortHandler.contentTop()
    ) {
        drawBaseChart(canvas)
        return
    }
    if (prefsRef.value.profileVisible) {
        drawFixedRangeVolumeProfile(canvas, entries, visibleStart, visibleEnd)
    }
    drawVolumeOverlay(canvas, entries, visibleStart, visibleEnd)
    if (!prefsRef.value.overlaysHidden) {
        drawSmcBackground(canvas, entries, visibleStart, visibleEnd)
    }
    drawBaseChart(canvas)
    drawHistoryStart(canvas, entries)

    var maxIndex = visibleStart
    var minIndex = visibleStart
    for (index in visibleStart..visibleEnd) {
        val entry = entries[index]
        if (entry.high > entries[maxIndex].high) {
            maxIndex = index
        }
        if (entry.low < entries[minIndex].low) {
            minIndex = index
        }
    }
    val maxEntry = entries[maxIndex]
    val minEntry = entries[minIndex]

    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val contentLeft = viewPortHandler.contentLeft()
    val contentRight = viewPortHandler.contentRight()
    val contentTop = viewPortHandler.contentTop()
    val contentBottom = viewPortHandler.contentBottom()

    // --- Draw Max/Min Refined ---
    // Draw Max Label
    run {
        val pts = floatArrayOf(maxIndex.toFloat(), maxEntry.high.toFloat())
        trans.pointValuesToPixel(pts)
        val px = pts[0]
        val py = pts[1]
        val label = formatPriceForChart(maxEntry.high, stateRef.value.daySubDollar)
        val labelWidth = labelPaint.measureText(label)
        val lineEndX = if (px + labelWidth + 16f < contentRight) px + 20f else px - 20f
        canvas.drawLine(px, py, lineEndX, py, linePaint)
        val textX = if (px + labelWidth + 16f < contentRight) lineEndX + 4f else lineEndX - labelWidth - 4f
        canvas.drawText(label, textX, py + 10f, labelPaint)
    }

    // Draw Min Label
    run {
        val pts = floatArrayOf(minIndex.toFloat(), minEntry.low.toFloat())
        trans.pointValuesToPixel(pts)
        val px = pts[0]
        val py = pts[1]
        val label = formatPriceForChart(minEntry.low, stateRef.value.daySubDollar)
        val labelWidth = labelPaint.measureText(label)
        val lineEndX = if (px + labelWidth + 16f < contentRight) px + 20f else px - 20f
        canvas.drawLine(px, py, lineEndX, py, linePaint)
        val textX = if (px + labelWidth + 16f < contentRight) lineEndX + 4f else lineEndX - labelWidth - 4f
        canvas.drawText(label, textX, py + 10f, labelPaint)
    }

    // la medicion tambien se recorta: sus etiquetas no deben invadir los ejes
    canvas.save()
    canvas.clipRect(contentLeft, contentTop, contentRight, contentBottom)
    try {
        drawPriceRangeSelection(canvas, entries)
    } finally {
        canvas.restore()
    }
    if (!prefsRef.value.overlaysHidden) {
        canvas.save()
        canvas.clipRect(contentLeft, contentTop, contentRight, contentBottom)
        try {
            drawFibOverlays(canvas, entries)
            drawDrawOverlays(canvas, entries)
            drawPositionOverlays(canvas, entries)
            drawSmcForeground(canvas, entries, visibleStart, visibleEnd)
            drawMaTfTags(canvas, entries)
        } finally {
            canvas.restore()
        }
    }
    drawPinnedYLabels(canvas, entries)
    drawLastPriceTag(canvas, entries)
    drawBrokerPositions(canvas)
    drawQuickOrderButton(canvas)

    // --- Draw Crosshair Lines Manually (Exact Y, X libre estilo OKX) ---
    val h = highlighted?.getOrNull(0)
    if (h == null) {
        crossX.floatValue = -1f
        return
    }

    val snapped = floatArrayOf(h.x, h.y)
    trans.pointValuesToPixel(snapped)
    val py = if (lastTouchYPx >= 0) lastTouchYPx.coerceIn(contentTop, contentBottom) else snapped[1]

    // X libre: la cruz sale del dedo y puede pasar la ultima vela (lienzo virtual),
    // igual que fibo/dibujos; el highlight solo aporta el valor de la vela
    val freeIdx = if (lastTouchXPx >= 0f) {
        trans.getValuesByTouchPoint(lastTouchXPx, py).x.roundToInt()
            .coerceIn(0, entries.size - 1 + FIB_VIRTUAL_EXTEND)
    } else {
        h.x.roundToInt().coerceIn(0, entries.size - 1 + FIB_VIRTUAL_EXTEND)
    }
    val xPts = floatArrayOf(freeIdx.toFloat(), 0f)
    trans.pointValuesToPixel(xPts)
    val px = xPts[0].coerceIn(contentLeft, contentRight)

    // la vertical la dibuja el overlay de Compose sobre todo el stack (OKX)
    crossX.floatValue = px
    // Horizontal Line
    canvas.drawLine(contentLeft, py, contentRight, py, linePaint)
    // Intersection Dot
    canvas.drawCircle(px, py, 6f, dotPaint)
    canvas.drawCircle(px, py, 6f, dotOutlinePaint)

    // Y-Axis Tag (Price + %) - Use Exact Y
    val priceAtTouch = trans.getValuesByTouchPoint(0f, py).y
    val currentPrice = stateRef.value.detail?.price?.toDoubleOrNull() ?: entries.lastOrNull()?.close ?: 0.0
    val pctFromCurrent = if (currentPrice != 0.0) (priceAtTouch - currentPrice) / currentPrice * 100 else 0.0

    // mismos decimales que el tag de precio actual
    val refClose = entries.lastOrNull()?.close ?: currentPrice
    val priceText = formatAxisPrice(priceAtTouch, refClose, stateRef.value.daySubDollar)
    val pctText = String.format(Locale.US, "%+.2f%%", pctFromCurrent)

    val twPrice = tagTextPaint.measureText(priceText)
    val twPct = tagTextPaint.measureText(pctText)
    val maxWidth = maxOf(twPrice, twPct)
    val thY = tagTextPaint.textSize
    val lineHeight = thY + 8f

    val tagRight = contentRight + maxWidth + 20f
    val chartWidth = width.toFloat()
    val offsetRight = if (tagRight > chartWidth) tagRight - chartWidth + 4f else 0f

    val tagGap = 6f
    yTagRect.set(
        contentRight - offsetRight,
        py + tagGap,
        contentRight + maxWidth + 20f - offsetRight,
        py + tagGap + (lineHeight * 2) + 4f
    )
    // dos lineas: el helper solo cubre una, aqui se pinta el precio y el % a mano
    canvas.drawRoundRect(yTagRect, 4f, 4f, tagBackgroundPaint)
    canvas.drawText(priceText, yTagRect.centerX(), py + tagGap + thY + 2f, tagTextPaint)
    canvas.drawText(pctText, yTagRect.centerX(), py + tagGap + (thY * 2) + 10f, tagTextPaint)

    // X-Axis Tag (Date): en zona virtual hora proyectada, no la ultima vela
    val dateText = if (freeIdx >= entries.size) {
        crossTimeSdf.format(java.util.Date(fibIndexToTime(entries, freeIdx, stateRef.value.selectedInterval)))
    } else {
        xAxis.valueFormatter.getFormattedValue(freeIdx.toFloat()).replace("|", " ")
    }
    val twX = tagTextPaint.measureText(dateText)
    xTagRect.set(px - twX/2 - 10f, contentBottom, px + twX/2 + 10f, contentBottom + thY + 16f)
    drawChartChip(canvas, dateText, tagTextPaint, tagBackgroundPaint, xTagRect, padX = 10f)
}







