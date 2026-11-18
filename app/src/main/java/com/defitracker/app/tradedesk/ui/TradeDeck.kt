package com.defitracker.app.tradedesk.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.session.TradeCardState
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.ChartColors
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.TextGray

// Deck de tarjetas: una por pagina, con el reordenamiento desde el menu.
// En el escritorio se arrastran; en el telefono se mueven con el menu.
// (V) plan §8.2
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TradeDeck(
    cards: List<TradeCardState>,
    availability: Map<String, Set<String>>,
    connected: (String) -> Boolean,
    onAdd: () -> Unit,
    onRemove: (TradeCardState) -> Unit,
    onMove: (TradeCardState, Int) -> Unit,
    onExchange: (TradeCardState, String) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { cards.size + 1 })

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
        ) { page ->
            if (page < cards.size) {
                TradeCardView(
                    card = cards[page],
                    index = page,
                    total = cards.size,
                    availability = availability,
                    connected = connected,
                    onRemove = { onRemove(cards[page]) },
                    onMove = { destino -> onMove(cards[page], destino) },
                    onExchange = { broker -> onExchange(cards[page], broker) }
                )
            } else {
                AddPairCard(onAdd = onAdd)
            }
        }
        // indicador de paginas
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(cards.size + 1) { indice ->
                val activo = pagerState.currentPage == indice
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .size(if (activo) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(if (activo) AppGreen else LineDiv)
                )
            }
        }
    }
}

// La ultima pagina: agregar un par.
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AddPairCard(onAdd: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp),
        onClick = onAdd
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(172.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = AppGreen,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text("+ Añadir par", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// Una tarjeta: par, broker, precio y el resumen del contrato.
@Composable
private fun TradeCardView(
    card: TradeCardState,
    index: Int,
    total: Int,
    availability: Map<String, Set<String>>,
    connected: (String) -> Boolean,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit,
    onExchange: (String) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    var brokerMenu by remember { mutableStateOf(false) }
    val symbol = TradeSymbols.display(card.card.symbol)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = card.contract?.displayName ?: symbol,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(InputBg)
                            .clickable { brokerMenu = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (card.card.exchange.isNotEmpty()) {
                            BrokerDot(
                                TradeBrokers.title(card.card.exchange),
                                connected(card.card.exchange)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = if (card.card.exchange.isEmpty()) {
                                "Broker"
                            } else {
                                TradeBrokers.title(card.card.exchange)
                            },
                            color = TextGray,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                    DropdownMenu(expanded = brokerMenu, onDismissRequest = { brokerMenu = false }) {
                        TradeBrokers.ALL.forEach { broker ->
                            val estado = disponibilidad(availability, broker, card.card.symbol)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "${TradeBrokers.title(broker)} " +
                                            sufijoDisponibilidad(estado),
                                        fontSize = 13.sp
                                    )
                                },
                                enabled = estado != false,
                                onClick = {
                                    brokerMenu = false
                                    onExchange(broker)
                                }
                            )
                        }
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Opciones de la tarjeta",
                            tint = TextGray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Mover a la izquierda", fontSize = 13.sp) },
                            enabled = index > 0,
                            onClick = {
                                menu = false
                                onMove(index - 1)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Mover a la derecha", fontSize = 13.sp) },
                            enabled = index < total - 1,
                            onClick = {
                                menu = false
                                onMove(index + 1)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Quitar par", color = AppRed, fontSize = 13.sp) },
                            onClick = {
                                menu = false
                                onRemove()
                            }
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (card.price > 0.0) TradeFormat.price(card.price) else "—",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.weight(1f))
                if (card.price > 0.0) {
                    Text(
                        text = TradeFormat.pct(card.changePct),
                        color = if (card.changePct >= 0.0) AppGreen else AppRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = resumenTarjeta(card, availability, connected),
                color = TextGray,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// El resumen de la tarjeta: mismo criterio que el escritorio.
// (V) qt/tarjeta.py: _actualizar
private fun resumenTarjeta(
    card: TradeCardState,
    availability: Map<String, Set<String>>,
    connected: (String) -> Boolean
): String {
    val broker = card.card.exchange
    if (broker.isEmpty()) return "Elige un broker para operar"
    if (!connected(broker)) return "Falta la key de $broker"
    val estado = disponibilidad(availability, broker, card.card.symbol)
    if (estado == false) return "Par no disponible en los futuros de este broker"
    val contrato = card.contract ?: return "Verificando contrato de futuros…"
    if (estado == null) return "Verificando contrato de futuros…"
    val apalancamiento = if (contrato.maxLeverage > 0) "${contrato.maxLeverage}x" else ""
    val unidad = "1 = ${TradeFormat.qty(contrato.contractSize)} ${contrato.baseCoin}"
    return listOf(apalancamiento, unidad)
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
}
