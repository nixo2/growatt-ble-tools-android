package io.github.nixo2.growattbletools

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.unit.dp

data class AccessoryModel(val label: String, val service: String, val kind: Int)
data class AccessoryEntry(val number: String, val mode: String, val state: String, val name: String, val ip: String)
private val models = listOf(
    AccessoryModel("Shelly Pro 3EM", "_http._tcp.",2), AccessoryModel("Shelly 3EM", "_http._tcp.",1),
    AccessoryModel("Shelly Pro 3EM 3CT63", "_http._tcp.",8), AccessoryModel("Shelly Pro EM 50", "_http._tcp.",7),
    AccessoryModel("Shelly Pro 1PM", "_http._tcp.",6), AccessoryModel("Everhome Ecotracker", "_everhome._tcp.",3),
    AccessoryModel("Sparky P1", "_chargee_p1._tcp.",50))
fun parseAccessories(raw: String): List<AccessoryEntry>? {
    val text = raw.removeSuffix("\\x00")
    if (!text.startsWith("DEV:")) return null
    if (text == "DEV:") return emptyList()
    return text.substring(4).split('&').map { item ->
        val m = Regex("(\\d+)-(\\d+)-(\\d+),([^,]*),([^,]*)").matchEntire(item) ?: return null
        AccessoryEntry(m.groupValues[1],m.groupValues[2],m.groupValues[3],m.groupValues[4],m.groupValues[5])
    }
}
fun parseAccessoryMacs(raw: String): List<Long>? {
    if (raw.isBlank()) return emptyList()
    return raw.split('&').map { part ->
        val n = part.trim().toLongOrNull() ?: return null
        if (n !in 0L..0xffffffffffffL) return null
        n
    }.filter { it != 0L }.distinct()
}
private fun macText(n: Long) = (5 downTo 0).joinToString(":") { "%02X".format((n shr (it*8)) and 255) }
@Composable
fun AccessoryScreen(c: Map<Int,String>, h: Map<Int,Int>, results: List<Long>, searchModel: AccessoryModel?, busy: Boolean, message: String,
                    search: (AccessoryModel) -> Unit, pair: (Long,Int) -> Unit, delete: (AccessoryEntry,AccessoryModel) -> Unit, modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState()) {
    var model by remember { mutableStateOf(models.first()) }
    var menu by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf<Long?>(null) }
    var removing by remember { mutableStateOf<AccessoryEntry?>(null) }
    var access by remember { mutableStateOf(0) }
    var custom by remember { mutableStateOf(false) }
    var service by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    Column(modifier.fillMaxWidth().verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (message.isNotBlank()) Text(message)
        AdaptiveFourGroups(spacing = 8.dp, first = {
Text("Messeinrichtung", style = MaterialTheme.typography.titleMedium)
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            Text("Bezug: ${h[311] ?: "–"} W")
            Text("Einspeisung: ${h[310] ?: "–"} W")
            Text("Anzahl Zubehörgeräte (H313): ${h[313] ?: "–"}")
            Text("Routed Modbus (C143): ${c[143] ?: "–"} · nur lesen")
        } }
        }, second = {
Text("Gerätetyp für Suche / Entkopplung", style = MaterialTheme.typography.titleMedium)
        Box { Button(onClick = { menu = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(model.label) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                models.forEach { m -> DropdownMenuItem(text = { Text(m.label) }, onClick = { model = m; menu = false }) }
                DropdownMenuItem(text = { Text("Benutzerdefiniert") }, onClick = { menu = false; custom = true })
            }
        }
        }, third = {
Text("WLAN-Geräte", style = MaterialTheme.typography.titleMedium)
        val entries = c[122]?.let { parseAccessories(it) }
        if (entries == null) Text(c[122]?.let { "Unbekanntes Format: $it" } ?: "Noch nicht gelesen")
        else if (entries.isEmpty()) Text("Keine Einträge")
        else entries.forEach { e ->
            val dark = isSystemInDarkTheme()
            val colors = when (e.state) {
                "0" -> CardDefaults.cardColors(containerColor = if (dark) Color(0xFF553500) else Color(0xFFFFE0B2), contentColor = if (dark) Color(0xFFFFD180) else Color(0xFF713900))
                "5" -> CardDefaults.cardColors(containerColor = if (dark) Color(0xFF303030) else Color(0xFFE5E5E5), contentColor = if (dark) Color(0xFFCCCCCC) else Color(0xFF555555))
                else -> CardDefaults.cardColors()
            }
            Card(Modifier.fillMaxWidth(), colors = colors) { Column(Modifier.padding(12.dp)) {
                Text("DEV:${e.number}-${e.mode}-${e.state} · ${when(e.state) { "0" -> "Ungekoppelt"; "3" -> "Gekoppelt"; "5" -> "Gelöscht"; else -> "Status ${e.state}" }}")
                val n = e.name.toLongOrNull()
                Text(if (e.mode == "7" && n != null && n in 0L..0xffffffffffffL) macText(n) else e.name.ifBlank { "–" })
                Text("IP: ${e.ip.ifBlank { "–" }}")
                if (e.mode == "7" && e.state != "5") OutlinedButton(enabled = !busy, onClick = { removing = e }) { Text(if (e.state == "0") "Entfernen" else "Entkoppeln") }
            } }
        }
        Text("RF-Geräte", style = MaterialTheme.typography.titleMedium)
        Text(c[102] ?: "Noch nicht gelesen")
        }, fourth = {
Text("Verfügbare Geräte", style = MaterialTheme.typography.titleMedium)
        if (results.isEmpty()) Text(c[123]?.let { parseAccessoryMacs(it)?.joinToString(", ") { n -> macText(n) } }?.ifBlank { "Keine Suchergebnisse" } ?: "Keine bestätigten Suchergebnisse")
        results.forEach { n -> Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(macText(n), Modifier.weight(1f)); Button(enabled = !busy && searchModel != null, onClick = { access = 0; pairing = n }) { Text("Koppeln") }
        } } }
        Button(enabled = !busy, onClick = { search(model) }, modifier = Modifier.fillMaxWidth()) { Text("Geräte suchen") }})
        
    }
    pairing?.let { n -> AlertDialog(onDismissRequest = { pairing = null }, title = { Text("Gerät koppeln") }, text = { Column {
        Text(macText(n)); Text(searchModel?.label ?: "")
        listOf("Messen und regeln", "Nur messen").forEachIndexed { i, label -> Row { RadioButton(selected = access == i, onClick = { access = i }); Text(label, Modifier.padding(top = 12.dp)) } }
    } }, confirmButton = { Button(enabled = !busy, onClick = { pairing = null; pair(n,access) }) { Text("Koppeln") } }, dismissButton = { TextButton(onClick = { pairing = null }) { Text("Abbrechen") } }) }
    removing?.let { e -> AlertDialog(onDismissRequest = { removing = null }, title = { Text("Entkoppeln?") }, text = { Text("DEV:${e.number}-${e.mode}-${e.state} (${e.name}) entfernen? Gewählter Gerätetyp: ${model.label}. Bitte Typ prüfen.") }, confirmButton = { Button(enabled = !busy, onClick = { removing = null; delete(e,model) }) { Text("Entkoppeln") } }, dismissButton = { TextButton(onClick = { removing = null }) { Text("Abbrechen") } }) }
    if (custom) AlertDialog(onDismissRequest = { custom = false }, title = { Text("Benutzerdefinierter Gerätetyp") }, text = { Column {
        OutlinedTextField(service,{ service = it },label = { Text("mDNS-Dienst") },singleLine = true)
        OutlinedTextField(kind,{ kind = it },label = { Text("Typ-ID") },singleLine = true)
    } }, confirmButton = { Button(enabled = Regex("[A-Za-z0-9_.-]{1,17}").matches(service) && kind.toIntOrNull()?.let { it in 0..65535 } == true, onClick = { model = AccessoryModel("$service / $kind",service,kind.toInt()); custom = false }) { Text("Übernehmen") } }, dismissButton = { TextButton(onClick = { custom = false }) { Text("Abbrechen") } })
}
