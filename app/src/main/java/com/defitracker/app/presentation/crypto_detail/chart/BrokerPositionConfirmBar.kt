package com.defitracker.app.presentation.crypto_detail.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.presentation.crypto_detail.formatPriceForChart
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.TextGray

@Composable
internal fun BrokerPositionConfirmBar(
    pending: PendingBrokerLevel,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text("${pending.kind} ${formatPriceForChart(pending.price)} · ${TradeSymbols.display(pending.position.symbol)}", color = AppGold, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text("Se envía al broker incluso con DRY-RUN · vence en 8 s", color = TextGray, fontSize = 9.sp, maxLines = 1)
        }
        TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Cancelar", color = TextGray, fontSize = 10.sp) }
        Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = AppRed), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(34.dp)) {
            Text("Confirmar", fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
