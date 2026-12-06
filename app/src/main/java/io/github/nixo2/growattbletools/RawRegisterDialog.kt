package io.github.nixo2.growattbletools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.compose.ui.unit.dp
import io.github.nixo2.growattbletools.ble.GrowattProtocol

internal data class RawRequest(val kind: String, val address: Int, val count: Int) {
    val function get() = if (kind == "I") 4 else 3
}
internal data class RawResult(val request: RawRequest, val data: ByteArray)
private fun number(s: String, hex: Boolean = false): Int? {
    val v = s.trim()
    return if (v.startsWith("0x", true)) v.drop(2).toIntOrNull(16) else v.toIntOrNull(if (hex) 16 else 10)
}
@Composable
internal fun RawRegisterDialog(busy: Boolean, result: RawResult?, message: String,
    read: (RawRequest) -> Unit, write: (RawRequest, ByteArray) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("raw_register_access", Context.MODE_PRIVATE) }
    var kind by remember { mutableStateOf(prefs.getString("kind", "H")?.takeIf { it in listOf("I", "H", "C") } ?: "H") }
    val addresses = remember { mutableStateMapOf<String, String>().apply {
        for (k in listOf("I", "H", "C")) put(k, prefs.getString("address_$k", "250") ?: "250")
    } }
    val counts = remember { mutableStateMapOf<String, String>().apply {
        for (k in listOf("I", "H")) put(k, prefs.getString("count_$k", "1") ?: "1")
    } }
    val address = addresses.getValue(kind)
    val count = if (kind == "C") "1" else counts.getValue(kind)
    var hex by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val addr = number(address)
    val n = if (kind == "C") 1 else number(count)
    val request = if (addr != null && addr in 0..65535 && n != null && n in 1..16 && addr + n <= 65536) RawRequest(kind, addr, n) else null
    val current = result?.takeIf { it.request == request }?.data
    val words = current?.takeIf { kind != "C" }?.asList()?.chunked(2)?.map { ((it[0].toInt() and 255) shl 8) or (it[1].toInt() and 255) }
    val tokens = input.trim().split(Regex("[\\s,;]+"))
    val data = if (kind == "C") {
        if (hex) tokens.map { number(it, true) }.takeIf { it.all { v -> v != null && v in 0..255 } }?.map { it!!.toByte() }?.toByteArray()
        else input.toByteArray(Charsets.UTF_8)
    } else tokens.map { number(it, hex) }.takeIf { it.size == n && it.all { v -> v != null && v in 0..65535 } }?.flatMap { listOf((it!! shr 8).toByte(), it.toByte()) }?.toByteArray()
    val canWrite = request != null && kind != "I" && data != null && (if (kind == "C") data.size <= 128 else request.count <= 5)
    val wide = wideLayout()
    AlertDialog(properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = !wide), modifier = if (wide) Modifier.fillMaxWidth(0.9f) else Modifier, onDismissRequest = { if (!busy) close() }, title = { Text("Freier Registerzugriff") },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AdaptivePair(first = {
Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in listOf("I", "H", "C")) FilterChip(selected = kind == k, enabled = !busy, onClick = { kind = k; prefs.edit().putString("kind", k).apply(); input = ""; hex = false }, label = { Text(k) })
            }
            OutlinedTextField(address, { addresses[kind] = it; prefs.edit().putString("address_$kind", it).apply() }, enabled = !busy, label = { Text("Adresse (dezimal / 0xHEX)") }, singleLine = true)
            if (kind != "C") OutlinedTextField(count, { counts[kind] = it; prefs.edit().putString("count_$kind", it).apply() }, enabled = !busy, label = { Text("Anzahl (1–16)") }, singleLine = true)
            Button(enabled = !busy && request != null, onClick = { read(request!!) }) { Text("Lesen") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) Text(message)
            if (current != null) SelectionContainer { Column {
                Text("Rohwert HEX: ${GrowattProtocol.hex(current)}")
                if (kind == "C") Text("UTF-8: ${current.toString(Charsets.UTF_8)}") else Text("Dezimal: ${words?.joinToString(" ")}")
            } }
            }, second = {
if (kind != "I") {
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !hex, enabled = !busy, onClick = { hex = false; input = "" }, label = { Text(if (kind == "C") "Text" else "Dezimal") })
                    FilterChip(selected = hex, enabled = !busy, onClick = { hex = true; input = "" }, label = { Text("HEX") })
                }
                OutlinedTextField(input, { input = it }, enabled = !busy, label = { Text(if (kind == "C") "Neuer Wert (max. 128 Bytes)" else "Neue Werte (max. 5 Wörter)") })
                Text(if (kind == "C") "HEX: einzelne Bytes, z. B. 01 FF. C-Register können Zugangsdaten enthalten." else "Werte durch Leerzeichen trennen. FC16.", style = MaterialTheme.typography.bodySmall)
                Button(enabled = !busy && canWrite, onClick = { confirm = true }) { Text("Schreiben") }
            } else Text("Input-Register sind nur lesbar.")})
        
        } }, confirmButton = { TextButton(enabled = !busy, onClick = close) { Text("Schließen") } })
    if (confirm && request != null && data != null) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("${request.kind}${request.address} schreiben?") },
        text = { Text("Alt (HEX): ${current?.let { GrowattProtocol.hex(it) } ?: "nicht gelesen"}\nNeu (HEX): ${GrowattProtocol.hex(data)}\n\nUnbekannte Register können die Gerätefunktion verändern. Nach dem Schreiben Gerätedaten per Reload aktualisieren.") },
        confirmButton = { TextButton(onClick = { confirm = false; write(request, data) }) { Text("Schreiben") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Abbrechen") } })
}
