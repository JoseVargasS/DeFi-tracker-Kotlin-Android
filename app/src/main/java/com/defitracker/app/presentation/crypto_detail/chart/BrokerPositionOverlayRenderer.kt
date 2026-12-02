package com.defitracker.app.presentation.crypto_detail.chart

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Color as AndroidColor
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradePnl
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.TradeTpsl
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.ui.theme.ChartColors
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.utils.Transformer
import java.util.Locale

// Un tag por (simbolo, lado) con el neto sumado, sus botones BE/TP/SL y el panel de
// detalle por broker. Los botones viven a la izquierda del tag y solo con el tag
// expandido: antes estaban siempre visibles y se comian el chart.
// Las medidas salen de textSize y density; ninguna en dp fijo.

internal data class BrokerOverlayHit(
    val groupKey: String,
    val kind: String,      // TAG | BE | TP | SL | TP_DEL | SL_DEL
    val rect: RectF,
    val level: Double,     // nivel con el que arranca el arrastre; 0 en BE y en los borrados
    val isChip: Boolean
)

// Nivel que el dedo esta proponiendo mientras arrastra (una sola linea, sin tocar las reales).
internal data class BrokerProposal(val groupKey: String, val kind: String, val price: Double)

private val BROKER_GREEN_INT = AndroidColor.parseColor(ChartColors.CHART_GREEN_HEX)
private val BROKER_RED_INT = AndroidColor.parseColor(ChartColors.CHART_RED_HEX)
private val BROKER_CARD_INT = AndroidColor.parseColor(ChartColors.CARD_HEX)
private val BROKER_GRAY_INT = AndroidColor.parseColor(ChartColors.TEXT_SECONDARY_HEX)
private val BROKER_BLUE_INT = AndroidColor.parseColor(ChartColors.CYAN_HEX)

private const val TAG_TEXT = 10f
private const val DETAIL_TEXT = 9f
private const val PAD_X = 7f
private const val PAD_Y = 4f
private const val GAP = 3f
private const val ELBOW_DX = 12f
private const val CORNER = 5f
// los botones van casi cuadrados, el tag conserva su esquina redondeada
private const val BTN_CORNER = 1.5f
private const val POINTER = 5f
private const val PANEL_ALPHA = 217
private const val BUTTON_ALPHA = 232
// alto del boton de pulso (36dp) mas su padding inferior (28dp) en PriceChartView
private const val FAB_CLEARANCE = 64f

internal fun PriceCombinedChart.drawBrokerPositions(canvas: Canvas) {
    brokerOverlayHits.clear()
    val state = stateRef.value
    val symbol = TradeSymbols.canonical(state.symbol)
    val positions = brokerPositions.filter { TradeSymbols.canonical(it.symbol) == symbol }
    if (positions.isEmpty() || state.candles.isEmpty()) {
        brokerTagExpandedKey = null
        return
    }
    brokerLevelStaging.sync(positions)
    val price = brokerLivePrice.takeIf { it > 0.0 } ?: positions.first().markPrice
    val groups = brokerGroups(positions, price)
    // un tag que ya no existe no puede quedar expandido
    if (groups.none { it.key == brokerTagExpandedKey }) brokerTagExpandedKey = null

    val trans = getTransformer(YAxis.AxisDependency.LEFT)
    val left = viewPortHandler.contentLeft()
    val right = viewPortHandler.contentRight()
    val top = viewPortHandler.contentTop()
    val bottom = viewPortHandler.contentBottom()
    val d = density.coerceAtLeast(1f)
    val pt = chartScratchPt

    for (group in groups) {
        for (position in group.positions) {
            drawBrokerLevel(canvas, position, group, "TP", left, right, top, bottom, d, trans, pt)
            drawBrokerLevel(canvas, position, group, "SL", left, right, top, bottom, d, trans, pt)
        }
    }
    drawBrokerProposal(canvas, groups, left, right, top, bottom, d, trans, pt)

    val bands = mutableListOf<TagBand>()
    if (!lastPriceTagRect.isEmpty) bands += TagBand(lastPriceTagRect.top, lastPriceTagRect.bottom)
    // el boton de orden rapida vive en la esquina: el tag no se le encima
    if (!quickOrderHitRect.isEmpty) bands += TagBand(quickOrderHitRect.top, quickOrderHitRect.bottom)
    for (group in groups) {
        val realAnchorY = brokerPriceToY(group.entry, trans, pt)
        // la entrada fuera del pane: el tag se pega al borde (como TradingView) y el codo
        // apunta hacia donde esta el precio, en vez de desaparecer. Con la entrada por
        // debajo se deja libre la esquina del boton de pulso (64dp).
        val fuera = realAnchorY < top || realAnchorY > bottom
        val anchorY = if (realAnchorY > bottom) {
            (bottom - FAB_CLEARANCE * d).coerceAtLeast(top)
        } else {
            realAnchorY.coerceIn(top, bottom)
        }
        val color = if (group.net >= 0.0) BROKER_GREEN_INT else BROKER_RED_INT
        if (!fuera) {
            brokerEntryPaint.color = color
            brokerEntryPaint.alpha = 255
            canvas.drawLine(left, anchorY, right, anchorY, brokerEntryPaint)
        }

        val line1 = "${group.side} ${group.leverage}x"
        val line2 = String.format(
            Locale.US, "%s USDT  %s",
            TradeFormat.usdt(group.net, sign = true),
            group.pct?.let { TradeFormat.pct(it) } ?: "(—)"
        )
        val lineH = TAG_TEXT * d * 1.35f
        brokerLabelPaint.textSize = TAG_TEXT * d
        brokerLabelPaint.textAlign = Paint.Align.LEFT
        val tagW = maxOf(
            brokerLabelPaint.measureText(line1),
            brokerLabelPaint.measureText(line2)
        ) + 2f * PAD_X * d
        val tagH = lineH * 2f + 2f * PAD_Y * d
        val slot = placeBrokerTag(anchorY, tagW, tagH, right, top, bottom, bands, GAP * d)
        bands += TagBand(slot.top, slot.bottom)

        // los botones van antes que el tag: si la fila no cabe, el tag queda encima
        if (brokerTagExpandedKey == group.key) {
            drawBrokerButtons(canvas, group, slot, left, top, bottom, d)
        }
        if (slot.leader) {
            brokerEntryPaint.color = color
            canvas.drawLine(slot.left - ELBOW_DX * d, anchorY, slot.left, slot.pointerY, brokerEntryPaint)
        }

        val rect = chartScratchRect
        rect.set(slot.left, slot.top, slot.right, slot.bottom)
        brokerChipPaint.color = BROKER_CARD_INT
        brokerChipPaint.alpha = 255
        canvas.drawRoundRect(rect, CORNER * d, CORNER * d, brokerChipPaint)
        val pointer = brokerPointerPath
        pointer.reset()
        pointer.moveTo(slot.left, slot.pointerY - POINTER * d * 0.8f)
        pointer.lineTo(slot.left - POINTER * d, slot.pointerY)
        pointer.lineTo(slot.left, slot.pointerY + POINTER * d * 0.8f)
        pointer.close()
        canvas.drawPath(pointer, brokerChipPaint)

        brokerLabelPaint.color = color
        // los botones cambiaron tamano y alineacion: se reponen antes de pintar el tag
        brokerLabelPaint.textSize = TAG_TEXT * d
        brokerLabelPaint.textAlign = Paint.Align.LEFT
        val textX = slot.left + PAD_X * d
        canvas.drawText(line1, textX, slot.top + PAD_Y * d + TAG_TEXT * d, brokerLabelPaint)
        canvas.drawText(line2, textX, slot.top + PAD_Y * d + TAG_TEXT * d + lineH, brokerLabelPaint)
        brokerOverlayHits += BrokerOverlayHit(
            group.key, "TAG", RectF(slot.left, slot.top, slot.right, slot.bottom), group.entry, true
        )
        if (brokerTagExpandedKey == group.key) {
            drawBrokerDetail(canvas, group, slot, price, left, right, top, bottom, d)
        }
    }
}

// TP/SL de una posicion. El nivel optimista gana mientras el poller no lo confirma, para
// que la linea no desaparezca al cerrar el modal.
private fun PriceCombinedChart.drawBrokerLevel(
    canvas: Canvas,
    position: TradePosition,
    group: BrokerGroup,
    kind: String,
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    d: Float,
    trans: Transformer,
    pt: FloatArray
) {
    val staged = brokerLevelStaging.level(position, kind)
    val level = staged ?: if (kind == "TP") position.tp else position.sl
    if (level <= 0.0) return
    val y = brokerPriceToY(level, trans, pt)
    if (y !in top..bottom) return
    // el SL se pinta verde cuando esta del lado de la ganancia: es el caso del break-even
    val enGanancia = if (position.side == "LONG") {
        level > position.entryPrice
    } else {
        level < position.entryPrice
    }
    val color = if (kind == "TP" || enGanancia) BROKER_GREEN_INT else BROKER_RED_INT
    drawBrokerLevelLine(
        canvas, y, level, color, 255, left, right, d,
        group.key, kind, nivelTocado(group.key, kind)
    )
    brokerOverlayHits += BrokerOverlayHit(
        group.key, kind, RectF(left, y - 10f * d, right, y + 10f * d), level, false
    )
}

private fun PriceCombinedChart.drawBrokerProposal(
    canvas: Canvas,
    groups: List<BrokerGroup>,
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    d: Float,
    trans: Transformer,
    pt: FloatArray
) {
    val proposal = brokerProposal ?: return
    if (groups.none { it.key == proposal.groupKey }) return
    if (proposal.price <= 0.0) return
    val y = brokerPriceToY(proposal.price, trans, pt)
    if (y !in top..bottom) return
    val color = if (proposal.kind == "SL") BROKER_RED_INT else BROKER_GREEN_INT
    // el chip y su etiqueta acompañan al dedo; la × no se registra, el gesto ya esta tomado
    drawBrokerLevelLine(
        canvas, y, proposal.price, color, 160, left, right, d,
        proposal.groupKey, proposal.kind, nivelTocado(proposal.groupKey, proposal.kind),
        registrar = false
    )
}

// La × de un nivel solo aparece cuando ese nivel fue tocado (el tag de la posicion, la
// linea, su precio o su etiqueta) y se va con el siguiente toque afuera: borrar no es un
// roce. Precio y etiqueta TP/SL, en cambio, se ven siempre.
private fun PriceCombinedChart.nivelTocado(groupKey: String, kind: String): Boolean =
    brokerTagExpandedKey == groupKey || brokerLevelTouched == brokerLevelKey(groupKey, kind)

private fun PriceCombinedChart.drawBrokerLevelLine(
    canvas: Canvas,
    y: Float,
    level: Double,
    color: Int,
    alpha: Int,
    left: Float,
    right: Float,
    d: Float,
    groupKey: String,
    kind: String,
    showDel: Boolean,
    registrar: Boolean = true
) {
    brokerLevelPaint.color = color
    brokerLevelPaint.alpha = alpha
    canvas.drawLine(left, y, right, y, brokerLevelPaint)
    brokerLevelPaint.alpha = 255

    val textH = DETAIL_TEXT * d
    val padX = PAD_X * d
    val padY = PAD_Y * d
    val chipH = textH + 2f * padY
    val corner = CORNER * d
    val rect = chartScratchRect
    brokerLabelPaint.textSize = textH
    brokerLabelPaint.color = color

    // precio en el borde izquierdo: ahi no hay tags de MA ni de posicion
    brokerLabelPaint.textAlign = Paint.Align.LEFT
    var x = left
    val priceW = brokerLabelPaint.measureText(TradeFormat.price(level)) + 2f * padX
    rect.set(x, y - chipH / 2f, x + priceW, y + chipH / 2f)
    brokerChipPaint.color = BROKER_CARD_INT
    brokerChipPaint.alpha = PANEL_ALPHA
    canvas.drawRoundRect(rect, corner, corner, brokerChipPaint)
    canvas.drawText(TradeFormat.price(level), x + padX, rect.centerY() + textH * 0.35f, brokerLabelPaint)
    x += priceW + GAP * d

    // etiqueta TP/SL: sin ella no se sabe de un vistazo cual linea es cual. Tocarla
    // tambien muestra la ×.
    val kindW = brokerLabelPaint.measureText(kind) + 2f * padX
    rect.set(x, y - chipH / 2f, x + kindW, y + chipH / 2f)
    brokerChipPaint.alpha = BUTTON_ALPHA
    canvas.drawRoundRect(rect, BTN_CORNER * d, BTN_CORNER * d, brokerChipPaint)
    drawBrokerBorder(canvas, rect, d, color, BTN_CORNER)
    brokerLabelPaint.textAlign = Paint.Align.CENTER
    canvas.drawText(kind, rect.centerX(), rect.centerY() + textH * 0.35f, brokerLabelPaint)
    if (registrar) {
        brokerOverlayHits += BrokerOverlayHit(groupKey, kind, RectF(rect), level, true)
    }

    if (!showDel) return
    x += kindW + GAP * d
    val delW = brokerLabelPaint.measureText("×") + 1.6f * padX
    rect.set(x, y - chipH / 2f, x + delW, y + chipH / 2f)
    brokerChipPaint.alpha = PANEL_ALPHA
    canvas.drawRoundRect(rect, BTN_CORNER * d, BTN_CORNER * d, brokerChipPaint)
    drawBrokerBorder(canvas, rect, d, color, BTN_CORNER)
    canvas.drawText("×", rect.centerX(), rect.centerY() + textH * 0.35f, brokerLabelPaint)
    if (registrar) {
        brokerOverlayHits += BrokerOverlayHit(groupKey, "${kind}_DEL", RectF(rect), 0.0, true)
    }
}

// Fila BE · TP · SL a la izquierda del tag. TP verde, SL rojo, BE gris apagado o celeste
// si el precio ya permite mover el stop a la entrada. Todo punteado y translucido: dentro
// de un Canvas no hay blur de fondo real.
private fun PriceCombinedChart.drawBrokerButtons(
    canvas: Canvas,
    group: BrokerGroup,
    slot: BrokerTagSlot,
    left: Float,
    top: Float,
    bottom: Float,
    d: Float
) {
    val beOk = group.positions.any { TradeTpsl.beAvailable(it) != null }
    val items = listOf(
        Triple("BE", "BE", if (beOk) BROKER_BLUE_INT else BROKER_GRAY_INT),
        Triple("TP", if (group.tp > 0.0) "TP" else "+TP", BROKER_GREEN_INT),
        Triple("SL", if (group.sl > 0.0) "SL" else "+SL", BROKER_RED_INT)
    )

    val textH = DETAIL_TEXT * d
    val padX = PAD_X * d
    val padY = PAD_Y * d
    brokerLabelPaint.textSize = textH
    brokerLabelPaint.textAlign = Paint.Align.CENTER
    val width = items.maxOf { brokerLabelPaint.measureText(it.second) } + 2f * padX
    val height = textH + 2f * padY
    val gap = GAP * d
    val total = items.size * width + (items.size - 1) * gap
    val right = (slot.left - 6f * d).coerceAtLeast(left + total + 2f * d)
    var x = right - total
    val y = ((slot.top + slot.bottom) / 2f - height / 2f).coerceIn(top, maxOf(top, bottom - height))
    val rect = chartScratchRect
    for ((kind, text, color) in items) {
        val enabled = kind != "BE" || beOk
        rect.set(x, y, x + width, y + height)
        brokerChipPaint.color = BROKER_CARD_INT
        brokerChipPaint.alpha = BUTTON_ALPHA
        canvas.drawRoundRect(rect, BTN_CORNER * d, BTN_CORNER * d, brokerChipPaint)
        drawBrokerBorder(canvas, rect, d, color, BTN_CORNER)
        brokerLabelPaint.color = if (enabled) color else BROKER_GRAY_INT
        canvas.drawText(text, rect.centerX(), rect.centerY() + textH * 0.35f, brokerLabelPaint)
        brokerOverlayHits += BrokerOverlayHit(
            group.key,
            if (enabled) kind else "OFF",
            RectF(x - 2f * d, y - 2f * d, x + width + 2f * d, y + height + 2f * d),
            if (enabled && kind != "BE") brokerDefaultLevel(group, kind) else 0.0,
            true
        )
        x += width + gap
    }
}

// Con el tag expandido: una fila por broker con su neto y su %, y la base del calculo.
private fun PriceCombinedChart.drawBrokerDetail(
    canvas: Canvas,
    group: BrokerGroup,
    slot: BrokerTagSlot,
    price: Double,
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    d: Float
) {
    val rows = group.positions.map { position ->
        val pct = TradePnl.roiPct(position, price)
        Triple(
            TradeBrokers.title(position.exchange),
            TradeFormat.usdt(TradePnl.net(position, price), sign = true),
            pct?.let { TradeFormat.pct(it) } ?: "(—)"
        )
    }
    val base = buildString {
        append("Margen ").append(TradeFormat.usdt(group.initialMargin))
    }
    // el funding va dentro del fee: al usuario le importa el costo total, no el desglose
    val feeTotal = "Fee total " + TradeFormat.fee(group.fee + group.funding)
    val textH = DETAIL_TEXT * d
    val padX = PAD_X * d
    val padY = PAD_Y * d
    val rowH = textH * 1.5f
    brokerLabelPaint.textSize = textH
    brokerLabelPaint.textAlign = Paint.Align.LEFT
    var nameW = 0f
    var numW = 0f
    for ((name, net, pct) in rows) {
        nameW = maxOf(nameW, brokerLabelPaint.measureText(name))
        numW = maxOf(numW, brokerLabelPaint.measureText("$net  $pct"))
    }
    val columnGap = 10f * d
    val panelW = maxOf(
        nameW + columnGap + numW + 2f * padX,
        brokerLabelPaint.measureText(base) + 2f * padX,
        brokerLabelPaint.measureText(feeTotal) + 2f * padX
    )
    val panelH = (rows.size + 2) * rowH + 2f * padY
    var panelTop = slot.bottom + GAP * d
    if (panelTop + panelH > bottom) panelTop = slot.top - GAP * d - panelH
    panelTop = panelTop.coerceIn(top, maxOf(top, bottom - panelH))
    // el tag del precio manda: el panel se corre a la izquierda antes que meterse debajo
    val topeDerecha = if (!lastPriceTagRect.isEmpty &&
        panelTop < lastPriceTagRect.bottom && panelTop + panelH > lastPriceTagRect.top
    ) {
        lastPriceTagRect.left - GAP * d
    } else {
        right
    }
    val panelRight = minOf(slot.right, topeDerecha)
    val panelLeft = (panelRight - panelW).coerceAtLeast(left)

    val rect = chartScratchRect
    rect.set(panelLeft, panelTop, panelRight, panelTop + panelH)
    brokerChipPaint.color = BROKER_CARD_INT
    brokerChipPaint.alpha = PANEL_ALPHA
    canvas.drawRoundRect(rect, CORNER * d, CORNER * d, brokerChipPaint)

    var y = panelTop + padY + textH
    for ((name, net, pct) in rows) {
        brokerLabelPaint.textAlign = Paint.Align.LEFT
        brokerLabelPaint.color = BROKER_GRAY_INT
        canvas.drawText(name, panelLeft + padX, y, brokerLabelPaint)
        brokerLabelPaint.textAlign = Paint.Align.RIGHT
        brokerLabelPaint.color = if (net.startsWith("-")) BROKER_RED_INT else BROKER_GREEN_INT
        canvas.drawText("$net  $pct", panelRight - padX, y, brokerLabelPaint)
        y += rowH
    }
    brokerLabelPaint.textAlign = Paint.Align.LEFT
    brokerLabelPaint.color = BROKER_GRAY_INT
    canvas.drawText(base, panelLeft + padX, y, brokerLabelPaint)
    canvas.drawText(feeTotal, panelLeft + padX, y + rowH, brokerLabelPaint)
}

private fun PriceCombinedChart.drawBrokerBorder(
    canvas: Canvas,
    rect: RectF,
    d: Float,
    color: Int,
    corner: Float
) {
    brokerBorderPaint.color = color
    brokerBorderPaint.alpha = 200
    brokerBorderPaint.strokeWidth = d
    canvas.drawRoundRect(rect, corner * d, corner * d, brokerBorderPaint)
}

// Sin nivel puesto el boton arranca a 1 % de la entrada, del lado que corresponde.
private fun brokerDefaultLevel(group: BrokerGroup, kind: String): Double {
    val actual = if (kind == "TP") group.tp else group.sl
    if (actual > 0.0) return actual
    val favorable = if (group.side == "LONG") 1.0 else -1.0
    val direction = if (kind == "TP") favorable else -favorable
    return group.entry * (1.0 + direction * 0.01)
}

private fun PriceCombinedChart.brokerPriceToY(price: Double, trans: Transformer, pt: FloatArray): Float {
    pt[0] = 0f
    pt[1] = price.toFloat()
    trans.pointValuesToPixel(pt)
    return pt[1]
}

internal fun PriceCombinedChart.brokerOverlayHit(x: Float, y: Float): BrokerOverlayHit? =
    brokerOverlayHits.firstOrNull { it.isChip && it.rect.contains(x, y) }
        ?: brokerOverlayHits.lastOrNull { it.rect.contains(x, y) }
