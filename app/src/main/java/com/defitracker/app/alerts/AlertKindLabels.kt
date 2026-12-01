package com.defitracker.app.alerts

// Etiquetas de los tipos de alerta, en un solo mapa para la notificación y para la
// lista. La notificación tenía su propio `when` con 4 entradas, así que los tipos
// nuevos (CONF_*, MA_REJECT_*, FVG_TAP_*, SWEEP_*) salían como el código crudo:
// "MA_REJECT_BULL · Toca para ver la gráfica" en lugar de "Mechazo en media alcista".
// Un kind desconocido sigue mostrando el código: mejor el crudo que nada.
internal fun alertKindLabel(kind: String): String = when (kind) {
    "REG_BULL" -> "Alcista regular"
    "HID_BULL" -> "Alcista oculta"
    "REG_BEAR" -> "Bajista regular"
    "HID_BEAR" -> "Bajista oculta"
    "CONF_BULL" -> "🔥 Doble confirmación alcista"
    "CONF_BEAR" -> "🔥 Doble confirmación bajista"
    "MA_REJECT_BULL" -> "Mechazo en media alcista"
    "MA_REJECT_BEAR" -> "Mechazo en media bajista"
    "FVG_TAP_BULL" -> "Toque en FVG alcista"
    "FVG_TAP_BEAR" -> "Toque en FVG bajista"
    "SWEEP_BULL" -> "Barrido + reclaim alcista"
    "SWEEP_BEAR" -> "Barrido + reclaim bajista"
    else -> kind
}