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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.session.TradeCardState
import com.defitracker.app.ui.theme.AppGold
import com.defitracker.app.ui.theme.AppGreen
import com.defitracker.app.ui.theme.AppRed
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.ChartColors
import com.defitracker.app.ui.theme.InputBg
import com.defitracker.app.ui.theme.LineDiv
import com.defitracker.app.ui.theme.TextGray

// Deck de tarjetas: una por pagina, con el reordenamiento desde el menu.
// En el escritorio se arrastran; en el telefono se mueven con el menu.
// (V) docs/TRADE_DESK.md §2
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TradeDeck(
    cards: List<TradeCardState>,
    availability: Map<String, Set<String>>,
    // una escritura esta viajando: se apagan los botones de envio
    busy: Boolean = false,
    connected: (String) -> Boolean,
    onAdd: () -> Unit,
    onRemove: (TradeCardState) -> Unit,
    onMove: (TradeCardState, Int) -> Unit,
    onExchange: (TradeCardState, String) -> Unit,
    onPersist: (TradeCardState, String, String, String) -> Unit,
    onSubmit: (TradeCardState, String, CardForm) -> Unit,
    onLote: (TradeCardState, String, CardForm?) -> Unit,
    onSendAll: () -> Unit,
    loteCount: Int,
    onError: (String) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { cards.size + 1 })

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                // alto medido en el telefono: cabecera compacta + 3 bloques
                // (apalancamiento, ajustes, importes) + linea de lote/cuenta +
                // botones. Antes eran 292 dp con scroll interno.
                .height(276.dp)
        ) { page ->
            if (page < cards.size) {
                TradeCardView(
                    card = cards[page],
                    index = page,
                    total = cards.size,
                    availability = availability,
                    busy = busy,
                    connected = connected,
                    onRemove = { onRemove(cards[page]) },
                    onMove = { destino -> onMove(cards[page], destino) },
                    onExchange = { broker -> onExchange(cards[page], broker) },
                    onPersist = { lev, margen, modo ->
                        onPersist(cards[page], lev, margen, modo)
                    },
                    onSubmit = { side, form -> onSubmit(cards[page], side, form) },
                    onLote = { side, form -> onLote(cards[page], side, form) },
                    onError = onError
                )
            } else {
                AddPairCard(onAdd = onAdd)
            }
        }
        // indicador de paginas + ENVIAR TODAS (las tarjetas con lado elegido)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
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
            Text(
                text = "ENVIAR TODAS ($loteCount)",
                color = if (loteCount > 0 && !busy) Color.Black else TextGray,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (loteCount > 0 && !busy) AppGold else InputBg)
                    .clickable(
                        enabled = loteCount > 0 && !busy,
                        role = androidx.compose.ui.semantics.Role.Button
                    ) { onSendAll() }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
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
    busy: Boolean = false,
    connected: (String) -> Boolean,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit,
    onExchange: (String) -> Unit,
    onPersist: (String, String, String) -> Unit,
    onSubmit: (String, CardForm) -> Unit,
    onLote: (String, CardForm?) -> Unit,
    onError: (String) -> Unit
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
        Column(
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState())
        ) {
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
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.weight(1f))
                if (card.price > 0.0) {
                    Text(
                        text = TradeFormat.pct(card.changePct),
                        color = if (card.changePct >= 0.0) AppGreen else AppRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            // la linea de contexto tambien se ancla a los dos extremos: par y
            // tamaño del contrato a la izquierda, tope de apalancamiento a la
            // derecha. Sin huecos muertos.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = resumenTarjeta(card, availability, connected),
                    color = TextGray,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                card.contract?.maxLeverage?.takeIf { it > 0 }?.let { tope ->
                    Text(
                        text = "máx ${tope}x",
                        color = TextGray,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(LineDiv)
            )
            Spacer(modifier = Modifier.height(6.dp))
            TradeCardForm(
                card = card,
                available = card.available,
                brokerConnected = card.card.exchange.isNotEmpty() && connected(card.card.exchange),
                onPersist = onPersist,
                onSubmit = onSubmit,
                onError = onError,
                onLote = onLote,
                busy = busy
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
    val unidad = "1 = ${TradeFormat.qty(contrato.contractSize)} ${contrato.baseCoin}"
    return "${card.card.symbol} · $unidad"
}
