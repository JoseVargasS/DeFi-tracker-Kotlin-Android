package com.defitracker.app.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.defitracker.app.ui.theme.CardBg
import com.defitracker.app.ui.theme.TextGray

// pill estilo OKX: activo = borde blanco, inactivo = gris oscuro, tap directo sin switch

data class PillOption(
    val title: String,
    val selected: Boolean,
    val onToggle: () -> Unit,
    val enabled: Boolean = true
)

@Composable
fun PillGrid(
    options: List<PillOption>,
    columns: Int = 4,
    // fondo del pill activo. Transparente en el resto de la app (solo borde);
    // la orden rapida pasa uno dorado porque ahi el seleccionado se confundia
    // con el de al lado.
    activeBg: Color = Color.Transparent
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(columns.coerceAtLeast(1)).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { opt ->
                    // el seleccionado se ve seleccionado aunque este deshabilitado:
                    // si no, no se distingue cual es el valor vigente
                    val activo = opt.selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (activo) activeBg else CardBg)
                            .border(
                                0.5.dp,
                                if (activo) Color.White else Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable(enabled = opt.enabled) { opt.onToggle() }
                            .alpha(if (opt.enabled) 1f else 0.45f)
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = opt.title,
                            color = if (activo) Color.White else TextGray,
                            fontSize = 13.sp,
                            fontWeight = if (activo) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                // rellena la fila incompleta pa' que las celdas midan igual
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun SheetSectionTitle(text: String) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium
    )
}
