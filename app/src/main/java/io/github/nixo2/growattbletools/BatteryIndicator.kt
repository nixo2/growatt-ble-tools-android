package io.github.nixo2.growattbletools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun BatteryIndicators(words: Map<Int, Int>) {
    val count = (words[12] ?: 0).coerceIn(0, 4)
    Text(if (count == 1) "Akku" else "Gesamt-SOC", style = MaterialTheme.typography.titleMedium)
    if (count != 1) {
        val total = words[13]?.takeIf { it in 0..100 }
        Text(total?.let { "$it %" } ?: "—", style = MaterialTheme.typography.headlineLarge)
        total?.let { LinearProgressIndicator(progress = { it / 100f }, modifier = Modifier.fillMaxWidth()) }
    }
    if (count == 0) {
        Text(if (words[12] == null) "Akkuanzahl unbekannt" else "Keine Akkus erkannt", style = MaterialTheme.typography.bodySmall)
        return
    }
    if (count > 1) HorizontalDivider()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        repeat(count) { i ->
            val soc = words[29 + 12 * i]?.takeIf { it in 0..100 }
            val temp = words[30 + 12 * i]?.takeIf { it != 0 }
            val heat = words[14]?.let { it and (1 shl i) != 0 }
            Column(Modifier.weight(1f).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Akku ${i + 1}", style = MaterialTheme.typography.bodySmall)
                BatterySymbol(soc)
                Text(temp?.let { "%.1f °C".format(it / 10.0 - 273.1) } ?: "—", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                Text(when (heat) { true -> "♨ Heizung an"; false -> "Heizung aus"; null -> "Heizung —" },
                    style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                    color = if (heat == true) Color(0xFFD97706) else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun BatterySymbol(soc: Int?) {
    val outline = MaterialTheme.colorScheme.onSurface
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = when {
        soc == null -> track
        soc >= 50 -> Color(0xFF29966B)
        soc >= 20 -> Color(0xFFD99A25)
        else -> Color(0xFFD34B4B)
    }
    val wide = wideLayout()
    Box(Modifier.size(if (wide) 48.dp else 58.dp, if (wide) 80.dp else 96.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 64f
            val v = size.height / 108f
            drawRoundRect(outline, Offset(22*u, 2*v), Size(20*u, 7*v), CornerRadius(2*u))
            drawRoundRect(track, Offset(5*u, 10*v), Size(54*u, 94*v), CornerRadius(7*u))
            val h = 84*v*(soc ?: 0)/100f
            if (h > 0f) drawRoundRect(fill, Offset(10*u, 99*v-h), Size(44*u, h), CornerRadius(minOf(3*u, h/2)))
            drawRoundRect(outline, Offset(5*u, 10*v), Size(54*u, 94*v), CornerRadius(7*u), style = Stroke(2*u))
        }
        // A small opaque label keeps the value readable at every fill height.
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.extraSmall) {
            Text(soc?.let { "$it%" } ?: "—", Modifier.padding(horizontal = 3.dp, vertical = 1.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}
