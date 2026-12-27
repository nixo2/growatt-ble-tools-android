package io.github.nixo2.growattbletools

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.nixo2.growattbletools.ble.ClockSample
import io.github.nixo2.growattbletools.ble.deviceTimeFormat

private val modes = listOf("Load First", "Battery First", "Smart Self-Use")
private fun clock(v: Int) = "%02d:%02d".format(v shr 8,v and 255)
private fun parseClock(s: String): Int? {
    val m = Regex("(\\d{1,2}):(\\d{2})").matchEntire(s.trim()) ?: return null
    val h=m.groupValues[1].toInt(); val min=m.groupValues[2].toInt()
    return if(h in 0..23 && min in 0..59) (h shl 8) or min else null
}
@Composable
internal fun TimeslotScreen(number: Int, values: List<Int>?, busy: Boolean, message: String, select: (Int)->Unit, write: (List<Int>)->Unit, modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState(), systemClock: ClockSample? = null, syncClock: (Boolean) -> Unit = {}) {
    var viaC31 by remember { mutableStateOf(false) }
    var confirmClock by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var edit by remember(number) { mutableStateOf(false) }
    var confirmDelete by remember(number) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Button(enabled = !busy && number>1,onClick={select(number-1)}) { Text("‹") }
            Box {
                TextButton(enabled = !busy,onClick={menu=true}) { Text("Timeslot $number ▾",style=MaterialTheme.typography.titleLarge) }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) { for(n in 1..9) DropdownMenuItem(text={Text("Timeslot $n" )},onClick={menu=false;select(n)}) }
            }
            Button(enabled = !busy && number<9,onClick={select(number+1)}) { Text("›") }
        }
        if(message.isNotEmpty()) Text(message)
        AdaptivePair(first = {
if(values==null) Text("Keine Werte geladen. Bitte Reload verwenden.") else {
            Card(onClick={edit=true},enabled=!busy,modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Text("${clock(values[0])} – ${clock(values[1])}",style=MaterialTheme.typography.headlineMedium)
                    Text("Betriebsart: ${modes.getOrNull(values[2]) ?: values[2].toString()}")
                    Text("Ausgangsleistung: ${values[3]} W")
                    Text(if(values[4]==1) "Aktiviert" else if(values[4]==0) "Deaktiviert" else "Status: ${values[4]}")
                    Text("Bearbeiten ›")
                }
            }
        }
        }, second = {
if (!wideLayout()) HorizontalDivider()
        Button(onClick = { confirmClock = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Systemzeit")
                Text(systemClock?.device?.format(deviceTimeFormat) ?: "Nicht gelesen")
            }
        }
        Text(systemClock?.let { "Abweichung zur Smartphone-Uhr: %+d Sek. (bei Abfrage)".format(it.offsetSeconds) } ?: "Abweichung: –")})
        
    }
    if (confirmClock) AlertDialog(onDismissRequest = { confirmClock = false }, title = { Text("Systemzeit synchronisieren?") },
        text = { Column {
            Text("Die lokale Smartphone-Zeit wird geschrieben und über H45–H50 überprüft.")
            Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = !viaC31, onClick = { viaC31 = false }); Text("H45–H50 (Modbus FC16)") }
            Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = viaC31, onClick = { viaC31 = true }); Text("C31 (Datum und Uhrzeit)") }
        } },
        confirmButton = { Button(enabled = !busy, onClick = { confirmClock = false; syncClock(viaC31) }) { Text("Synchronisieren") } },
        dismissButton = { TextButton(onClick = { confirmClock = false }) { Text("Abbrechen") } })
    if(edit && values!=null) {
        var start by remember { mutableStateOf(clock(values[0])) }; var end by remember { mutableStateOf(clock(values[1])) }
        var mode by remember { mutableStateOf(values[2]) }; var power by remember { mutableStateOf(values[3].toString()) }; var active by remember { mutableStateOf(values[4]) }
        val a=parseClock(start); val b=parseClock(end); val w=power.toIntOrNull()
        AlertDialog(properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = !wideLayout()), modifier = if (wideLayout()) Modifier.fillMaxWidth(0.9f) else Modifier, onDismissRequest={edit=false},title={Text("Timeslot $number bearbeiten")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                AdaptivePair(first = {
                OutlinedTextField(start,{start=it},label={Text("Startzeit (HH:MM)")},singleLine=true)
                OutlinedTextField(end,{end=it},label={Text("Endzeit (HH:MM)")},singleLine=true)
                }, second = {
                modes.forEachIndexed { i,label -> Row(verticalAlignment=Alignment.CenterVertically) { RadioButton(selected=mode==i,onClick={mode=i}); Text(label) } }
                OutlinedTextField(power,{power=it},label={Text("Ausgangsleistung (W)")},singleLine=true)
                Row(verticalAlignment=Alignment.CenterVertically) { Text("Aktiviert",Modifier.weight(1f)); Switch(checked=active==1,onCheckedChange={active=if(it) 1 else 0}) }
                })
                Text("Alle fünf Register werden gemeinsam geschrieben und anschließend zurückgelesen.")
                OutlinedButton(onClick={confirmDelete=true}, enabled=!busy, modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Text("Löschen") }
            }
        },confirmButton={Button(enabled=a!=null && b!=null && w!=null && w in 0..65535 && mode in 0..2 && active in 0..1,onClick={edit=false;write(listOf(a!!,b!!,mode,w!!,active))}) {Text("Schreiben")}},dismissButton={TextButton(onClick={edit=false}) {Text("Abbrechen")}})
    }
    if(confirmDelete && edit && values!=null) {
        AlertDialog(onDismissRequest={confirmDelete=false}, title={Text("Timeslot $number löschen?")},
            text={Text("Alle fünf Register werden auf 0 gesetzt und geschrieben. Der Timeslot wird deaktiviert.")},
            confirmButton={Button(enabled=!busy, onClick={confirmDelete=false; edit=false; write(List(5){0})}, colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error, contentColor=MaterialTheme.colorScheme.onError)) {Text("Löschen")}},
            dismissButton={TextButton(onClick={confirmDelete=false}) {Text("Abbrechen")}})
    }
}
