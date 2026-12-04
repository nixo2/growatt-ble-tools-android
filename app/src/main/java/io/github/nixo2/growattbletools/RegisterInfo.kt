package io.github.nixo2.growattbletools

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nixo2.growattbletools.ble.RegisterReader

internal fun loadRegisterInfo(context: Context, profile: String?): Map<Pair<String, Int>, String> {
    if (profile == null) return emptyMap()
    val header = Regex("""\[([IHC]):(\d+)\]""", RegexOption.IGNORE_CASE)
    val result = linkedMapOf<Pair<String, Int>, String>()
    var key: Pair<String, Int>? = null
    val body = StringBuilder()
    fun flush() {
        val text = body.toString().trim()
        key?.let { if (text.isNotEmpty()) result[it] = text }
        body.clear()
    }
    try {
        context.assets.open("register_info_${profile}.txt").bufferedReader().useLines { lines ->
            lines.forEach { raw ->
                val line = raw.trim().removePrefix("\uFEFF")
                val match = header.matchEntire(line)
                if (match != null) {
                    flush()
                    key = match.groupValues[2].toIntOrNull()?.let { match.groupValues[1].uppercase() to it }
                } else if (key != null && !line.startsWith("#")) {
                    body.appendLine(raw)
                }
            }
        }
        flush()
    } catch (_: java.io.IOException) { return emptyMap() }
    return result
}

internal fun registerInfoFor(entry: RegisterReader.Entry, info: Map<Pair<String, Int>, String>): List<Pair<String, String>> {
    return entry.ids.mapIndexedNotNull { index, id ->
        val type = if (entry.type.contains(',')) {
            if (index == entry.ids.lastIndex) entry.type.substringAfter(',') else entry.type.substringBefore(',')
        } else entry.type
        info[type to id]?.let { "$type:$id" to it }
    }
}

@Composable
internal fun RegisterInfoHeading(title: String, details: List<Pair<String, String>>) {
    var open by remember(title, details) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Text(
            title,
            modifier = Modifier.fillMaxWidth().padding(end = if (details.isNotEmpty()) 36.dp else 0.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (details.isNotEmpty()) {
            val infoColor = MaterialTheme.colorScheme.primary
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Canvas(
                    modifier = Modifier.width(36.dp).fillMaxHeight()
                        .clickable(role = Role.Button) { open = true }
                        .semantics { contentDescription = "Registerinformationen zu $title" }
                ) {
                    val radius = 10.dp.toPx()
                    val stroke = 1.7.dp.toPx()
                    val c = center
                    drawCircle(infoColor, radius, c, style = Stroke(stroke))
                    drawCircle(infoColor, 1.25.dp.toPx(), Offset(c.x, c.y - 4.5.dp.toPx()))
                    drawLine(
                        infoColor,
                        Offset(c.x, c.y - 0.5.dp.toPx()),
                        Offset(c.x, c.y + 5.dp.toPx()),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
    if (open && details.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                SelectionContainer {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        details.forEach { (address, description) ->
                            Text(address, style = MaterialTheme.typography.titleSmall)
                            Text(description, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Schließen") } }
        )
    }
}
