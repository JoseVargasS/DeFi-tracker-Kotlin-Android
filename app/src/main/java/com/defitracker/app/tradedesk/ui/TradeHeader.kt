package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.R
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.model.TradeIp
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.SurfaceColor
import com.defitracker.app.ui.theme.TextGray

// Cabecera fija de la mesa: marca, boton de brokers, saldos, IP y DRY-RUN.
// (V) qt/ventana.py: _cabecera
@Composable
fun TradeHeader(
    balances: Map<String, Double>,
    ip: TradeIp,
    connected: (String) -> Boolean,
    onBrokers: () -> Unit,
    onCopyIp: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceColor)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "TRADE DESK",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onBrokers) {
                Text("Brokers", color = Color.White, fontSize = 12.sp)
            }
            // DRY-RUN: en esta fase no se envia nada, asi que va siempre activo
            Text(
                text = "DRY-RUN",
                color = AppGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            // saldos: uno por broker conectado
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val conectados = TradeBrokers.ALL.filter { connected(it) }
                if (conectados.isEmpty()) {
                    Text("— USDT", color = TextGray, fontSize = 11.sp)
                } else {
                    conectados.forEachIndexed { indice, broker ->
                        if (indice > 0) {
                            Text(
                                text = "·",
                                color = TextGray,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        BrokerDot(TradeBrokers.title(broker))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = TradeFormat.usdt(balances[broker] ?: 0.0),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = " USDT",
                            color = TextGray,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }
            Text(
                text = "IP ${ip.v4.ifEmpty { "—" }}",
                color = TextGray,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = onCopyIp, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copiar IP",
                    tint = TextGray,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

// La franja de estado: el ultimo mensaje de la sesion.
@Composable
fun TradeStatusBar(text: String, isError: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isError) SurfaceColor else SurfaceColor)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = if (isError) com.defitracker.app.ui.theme.AppRed else TextGray,
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
