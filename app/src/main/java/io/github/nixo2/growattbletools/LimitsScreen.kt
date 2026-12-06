package io.github.nixo2.growattbletools

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun LimitsScreen(values: Map<Int,Int>, busy: Boolean, nexa: Boolean, meter: Int?, onWrite: (Map<Int,Int>)->Unit, modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState()) {
    val power = if (nexa) 322 else 252
    val labels = mapOf(250 to "Ladegrenze", 251 to "Entladegrenze", power to "Standardausgangsleistung", 304 to "Immer eingeschaltet", 305 to "Wechselrichter immer ein", 323 to "Einspeisebegrenzung", 324 to "Einspeisegrenze", 325 to "Power+ 1000 W", 326 to "Laden aus dem Netz", 327 to "Off-Grid-Steckdose")
    val switches = setOf(304,305,323,325,326,327)
    val maxPower = if (nexa && values[325] == 1) 1000 else 800
    var editing by remember { mutableStateOf<Int?>(null) }
    var draft by remember { mutableStateOf("") }
    var exportEnabled by remember { mutableStateOf(false) }
    fun state(v: Int?): String = when(v) { 0 -> "Aus"; 1 -> "Ein"; null -> "—"; else -> "Unbekannt ($v)" }
    @Composable fun Field(id: Int) {
        val v = values[id]
        Button(enabled = !busy && v != null && (id !in switches || v in 0..1) && (id != power || !nexa || values[325]?.let { it in 0..1 } == true) && (id !in setOf(323,324) || (values[323]?.let { it in 0..1 } == true && values[324]?.let { it in 0..100 } == true)), modifier = Modifier.fillMaxWidth(), onClick = {
            editing = if (id == 324) 323 else id
            draft = (if (id in setOf(323,324)) values[324] else v).toString()
            exportEnabled = values[323] == 1
        }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(labels.getValue(id)); Text(if (id in switches) state(v) else v?.let { "$it ${if (id == power) "W" else "%"}" } ?: "—")
            }
        }
    }
    @Composable fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); content() } }
    }
    Column(modifier.fillMaxWidth().verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!nexa) { Text("Konfigurierte Betriebsparameter"); AdaptivePair(first = { Field(250); Field(251) }, second = { Field(power) }) }
        else {
            AdaptiveFourGroups(spacing = 12.dp, first = {
Group("Akkugrenzen") { Field(250); Field(251) }
            }, second = {
Group("Leistungssteuerung") { Field(power); Field(325); Field(326) }
            }, third = {
Group("Einspeisebegrenzung") { Text("Smart-Meter: ${when(meter) { 0 -> "nicht verbunden"; 1 -> "verbunden"; else -> "—" }}"); Field(323); Field(324) }
            }, fourth = {
Group("Betriebsbereitschaft") { Field(304); Field(305); Field(327); Text("Off-Grid-Status: ${state(values[18])}") }})
        
        }
        Text("Änderungen werden geschrieben und anschließend zurückgelesen. Fehlende Werte bitte über Reload laden.")
    }
    editing?.let { id ->
        val n = draft.toIntOrNull()
        val valid = when {
            id == 323 -> n != null && n in 0..100
            id in switches -> values[id]?.let { it in 0..1 } == true
            else -> n != null && n in 0..(if (id == power) maxPower else 100) && when(id) {
                250 -> values[251]?.let { n >= it } ?: false
                251 -> values[250]?.let { n <= it } ?: false
                else -> true
            }
        }
        val change = when {
            id == 323 -> n?.let { mapOf(323 to (if (exportEnabled) 1 else 0), 324 to it) } ?: emptyMap()
            id in switches -> values[id]?.let { mapOf(id to (1-it)) } ?: emptyMap()
            else -> n?.let { mapOf(id to it) } ?: emptyMap()
        }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(labels.getValue(id)) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (id == 323) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Aktiviert", Modifier.weight(1f)); Switch(checked = exportEnabled, onCheckedChange = { exportEnabled = it }) }
                }
                if (id == 323 || id !in switches) {
                    OutlinedTextField(value = draft, onValueChange = { draft = it }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(if (id == power) "Leistung (W)" else "Grenze (%)") })
                    Text(if (id == power) "0–$maxPower W" else if (id == 323) "0–100 % · Smart-Meter erforderlich" else "0–100 % · Entladegrenze darf Ladegrenze nicht überschreiten.")
                } else {
                    Text("${state(values[id])} → ${state(change[id])}")
                    if (id == 327) Text("Die Versorgung angeschlossener Verbraucher kann sich ändern.")
                    if (id == 325 && values[id] == 1) Text("Die Standardausgangsleistung kann auf 800 W reduziert werden.")
                }
            }
        }, confirmButton = { TextButton(enabled = valid && !busy && change.any { values[it.key] != it.value }, onClick = { editing = null; onWrite(change) }) { Text("Schreiben") } }, dismissButton = { TextButton(onClick = { editing = null }) { Text("Abbrechen") } })
    }
}
