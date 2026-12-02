package com.defitracker.app.presentation.crypto_detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.core.Timeframes
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.Geist

// El timeframe elegido, siempre visible en la cabecera del chart. Las pastillas de
// tiempo viven abajo: al arrastrar o hacer scroll uno pierde la referencia y no sabe
// en qué temporal está parado.
@Composable
internal fun ChartIntervalBadge(interval: String, modifier: Modifier = Modifier) {
    val label = Timeframes.find(interval.trim())?.label ?: interval.trim()
    if (label.isBlank()) return
    Box(
        modifier = modifier
            .background(color = AppGold.copy(alpha = 0.2f), shape = RoundedCornerShape(8.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = AppGold,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = Geist
        )
    }
}