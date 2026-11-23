package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.TextGray

// Jalar hacia abajo para recargar.
// La BOM de Compose de la app (2023.10) todavia no trae PullToRefreshBox, asi
// que se arma con nestedScroll: lo que la lista no consume estando arriba es el
// gesto de jalar. (V) docs/TRADE_DESK.md §7
@Composable
fun TradePullRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val umbral = with(LocalDensity.current) { 72.dp.toPx() }
    val refresco by rememberUpdatedState(refreshing)
    val pedir by rememberUpdatedState(onRefresh)
    var pull by remember { mutableStateOf(0f) }

    val conexion = remember(umbral) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.Drag && available.y > 0f && !refresco) {
                    pull = (pull + available.y / 2f).coerceAtMost(umbral * 2f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull >= umbral && !refresco) pedir()
                pull = 0f
                return Velocity.Zero
            }
        }
    }

    Column(modifier = modifier.nestedScroll(conexion)) {
        when {
            refresco -> Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.height(14.dp),
                    color = AppGold,
                    strokeWidth = 2.dp
                )
                Text(" Actualizando…", color = TextGray, fontSize = 11.sp)
            }
            pull > 0f -> Text(
                text = if (pull >= umbral) "Suelta para actualizar" else "Jala para actualizar",
                color = if (pull >= umbral) AppGold else TextGray,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            )
        }
        content()
    }
}
