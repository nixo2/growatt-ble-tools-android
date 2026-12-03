package io.github.nixo2.growattbletools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.nixo2.growattbletools.ble.DashboardReader
import io.github.nixo2.growattbletools.ble.unsigned32
import java.text.DateFormat
import java.util.Date

@Composable
internal fun NexaDashboard(snapshot: DashboardReader.Snapshot?, lastDuration: Long?, busy: Boolean, interval: Int, onInterval: (Int)->Unit, onRefresh: ()->Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val w = snapshot?.words.orEmpty()
    fun value(id:Int, unit:String) = w[id]?.let { "$it $unit" } ?: "—"
    fun energy(id:Int): String {
        val high = w[id - 1] ?: return "—"
        val low = w[id] ?: return "—"
        return "%.1f kWh".format(unsigned32(high, low) / 10.0)
    }
    fun scaled(id: Int, divisor: Double, decimals: Int, unit: String) =
        w[id]?.let { "%.${decimals}f %s".format(it / divisor, unit) } ?: "—"
    fun temperature(id: Int) = w[id]?.takeIf { it != 0 }?.let { "%.1f °C".format(it / 10.0 - 273.1) } ?: "—"
    fun offset(id: Int, factor: Double, offset: Double, decimals: Int, unit: String) =
        w[id]?.let { "%.${decimals}f %s".format(it * factor + offset, unit).trim() } ?: "—"
    val meterStatus = when(w[6]) { 0 -> "nicht verbunden"; 1 -> "verbunden"; null -> "—"; else -> "Status ${w[6]}" }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("NEXA Dashboard", style = MaterialTheme.typography.titleLarge)
            Text(if(snapshot==null) "Noch keine Messwerte" else "Letzte Abfrage: ${DateFormat.getTimeInstance().format(Date(snapshot.time))}" + if(!enabled) " · nicht live" else "")
            lastDuration?.let { Text("Dauer: %.2f s".format(it / 1000.0)) }
        }
        item {
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Gesamt-SOC", style=MaterialTheme.typography.titleMedium)
                Text(value(13,"%"), style=MaterialTheme.typography.headlineLarge)
                w[13]?.let { LinearProgressIndicator(progress={it.coerceIn(0,100)/100f},modifier=Modifier.fillMaxWidth()) }
                Text("Modus: " + when(w[8]) { 0->"Load First"; 1->"Battery First"; 2->"Smart Self-Use"; null->"—"; else->w[8].toString() })
                Text("Akku-Status: " + when(w[10]) { 0->"Idle"; 1->"Laden"; 2->"Entladen"; null->"—"; else->w[10].toString() })
                Text("Ladegrenze: ${value(90,"%") } · Entladegrenze: ${value(91,"%")}")
                Text("SOH: ${value(102,"%")} · Zyklen: ${value(101,"")}")
                DashboardValueRow("NEXA-Temperatur", temperature(98))
                DashboardValueRow("Smart-Meter", meterStatus)
                DashboardValueRow("Netzbezug (Smart-Meter)", if (w[6] == 1) snapshot?.holding?.get(311)?.let { "$it W" } ?: "—" else "—")
                HorizontalDivider()
            Text("Gerätestatus", style = MaterialTheme.typography.titleMedium)
            for ((id, label) in listOf(2 to "Interner Fehler", 3 to "Netzfehler", 4 to "Ausgangsfehler")) {
                DashboardValueRow(label, w[id]?.let { if (it == 0) "0" else "$it (0x%04X)".format(it) } ?: "—")
            }
            } }
        }
        items((w[12] ?: 0).coerceIn(0,4)) { i ->
            val soc=w[29+12*i]; val temp=w[30+12*i]; val heat=w[14]?.let { it and (1 shl i)!=0 }
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("Akku ${i+1}",style=MaterialTheme.typography.titleMedium)
                Text(soc?.let { "$it %" } ?: "—")
                if(soc!=null) LinearProgressIndicator(progress={soc.coerceIn(0,100)/100f},modifier=Modifier.fillMaxWidth())
                Text("Temperatur: " + (temp?.takeIf { it!=0 }?.let { "%.1f °C".format(it/10.0-273.1) } ?: "—"))
                Text("Heizung: " + when(heat) { true->"● Aktiv"; false->"○ Aus"; null->"—" },color=if(heat==true) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface)
            } }
        }
        item {
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Energiefluss",style=MaterialTheme.typography.titleMedium)
                DashboardValueRow("PV-Leistung", value(7, "W"))
                DashboardValueRow("AC-Leistung", w[5]?.let { "${30000 - it} W" } ?: "—")
                DashboardValueRow("Ladeleistung", w[11]?.let { "${it - 30000} W" } ?: "—")
                DashboardValueRow("Akkuspannung", scaled(112, 10.0, 1, "V"))
                DashboardValueRow("Akkustrom", offset(118, 0.1, -3000.0, 1, "A"))
                Text("AC: − Netzbezug · + Abgabe", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                DashboardPvRow("", "PV1", "PV2")
                DashboardPvRow("Spannung", scaled(92, 100.0, 2, "V"), scaled(95, 100.0, 2, "V"))
                DashboardPvRow("Strom", scaled(93, 100.0, 2, "A"), scaled(96, 100.0, 2, "A"))
                DashboardPvRow("Temperatur", temperature(94), temperature(97))
                HorizontalDivider()
                DashboardPvRow("", "PV3", "PV4")
                DashboardPvRow("Spannung", scaled(103, 100.0, 2, "V"), scaled(106, 100.0, 2, "V"))
                DashboardPvRow("Strom", scaled(104, 100.0, 2, "A"), scaled(107, 100.0, 2, "A"))
                DashboardPvRow("Temperatur", temperature(105), temperature(108))
                HorizontalDivider()
                Text("Zellspannung", style = MaterialTheme.typography.titleSmall)
                DashboardValueRow("Minimum", scaled(100, 1000.0, 3, "V"))
                DashboardValueRow("Maximum", scaled(99, 1000.0, 3, "V"))
                val min = w[100]
                val max = w[99]
                DashboardValueRow("Differenz", if (min != null && max != null && min > 0 && max >= min) "${max - min} mV" else "—")
            } }
        }
        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Netzparameter", style = MaterialTheme.typography.titleMedium)
            DashboardValueRow("Spannung", scaled(115, 100.0, 2, "V"))
            DashboardValueRow("Strom", offset(117, 0.01, -300.0, 2, "A"))
            DashboardValueRow("Leistung", offset(116, 0.1, -3000.0, 1, "W"))
            DashboardValueRow("Invertertemperatur", temperature(113))
            HorizontalDivider()
            Text("Off-Grid", style = MaterialTheme.typography.titleMedium)
            DashboardValueRow("Steckdose", when(w[18]) { 0 -> "Aus"; 1 -> "Ein"; null -> "—"; else -> "Unbekannt (${w[18]})" })
            DashboardValueRow("Spannung", scaled(109, 10.0, 1, "V"))
            DashboardValueRow("Strom", offset(110, 0.01, -300.0, 2, "A"))
            DashboardValueRow("Leistung", offset(111, 0.1, -3000.0, 1, "W"))
        } } }
        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
            Text("PV-Ertrag",style=MaterialTheme.typography.titleMedium)
            Text("Heute: ${energy(72)} · Monat: ${energy(74)}")
            Text("Jahr: ${energy(76)} · Abgegeben: ${energy(78)}")
            HorizontalDivider()
            DashboardValueRow("Akkuentladung heute", scaled(79, 10.0, 1, "kWh"))
            DashboardValueRow("Akkuladung heute", scaled(80, 10.0, 1, "kWh"))
            DashboardValueRow("AC-Ausgang heute", scaled(82, 10.0, 1, "kWh"))
        } } }
        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
            Text("Verbindungen",style=MaterialTheme.typography.titleMedium)
            Text("WLAN: " + (snapshot?.config?.get(55)?.let { if(it=="0") "OK" else "Status $it" } ?: "—"))
            Text("MQTT: " + (snapshot?.config?.get(60)?.let { if(it=="16") "OK" else "Status $it" } ?: "—"))
            Text("Smart-Meter: $meterStatus")
        } } }
    }
}
