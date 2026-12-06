package io.github.nixo2.growattbletools

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.nixo2.growattbletools.ble.DashboardReader
import io.github.nixo2.growattbletools.ble.unsigned32
import java.text.DateFormat
import java.util.Date

@Composable
internal fun Dashboard(snapshot: DashboardReader.Snapshot?, lastDuration: Long?, busy: Boolean, interval: Int, onInterval: (Int)->Unit, onRefresh: ()->Unit, enabled: Boolean, modifier: Modifier = Modifier, scrollState: LazyListState = rememberLazyListState(), gridState: LazyStaggeredGridState = rememberLazyStaggeredGridState()) {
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
    val wide = wideLayout()
    val card0: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                BatteryIndicators(w)
                HorizontalDivider()
                Text("Modus: " + when(w[8]) { 0->"Load First"; 1->"Battery First"; 2->"Smart Self-Use"; null->"—"; else->w[8].toString() })
                Text("Akku-Status: " + when(w[10]) { 0->"Idle"; 1->"Laden"; 2->"Entladen"; null->"—"; else->w[10].toString() })
                Text("Ladegrenze: ${value(90,"%") } · Entladegrenze: ${value(91,"%")}")
                Text("SOH: ${value(102,"%")} · Zyklen: ${value(101,"")}")
                DashboardValueRow("NOAH-Temperatur", temperature(98))
            } }
    }
    val card1: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Energiefluss",style=MaterialTheme.typography.titleMedium)
                DashboardValueRow("PV-Leistung", value(7, "W"))
                DashboardValueRow("Ausgangsleistung", value(2, "W"))
                DashboardValueRow("Ladeleistung", w[11]?.let { "${it - 30000} W" } ?: "—")
                DashboardValueRow("Ausgangsspannung", scaled(109, 100.0, 2, "V"))
                HorizontalDivider()
                DashboardPvRow("", "PV1", "PV2")
                DashboardPvRow("Spannung", scaled(92, 100.0, 2, "V"), scaled(95, 100.0, 2, "V"))
                DashboardPvRow("Strom", scaled(93, 100.0, 2, "A"), scaled(96, 100.0, 2, "A"))
                DashboardPvRow("Temperatur", temperature(94), temperature(97))
                HorizontalDivider()
                Text("Zellspannung", style = MaterialTheme.typography.titleSmall)
                DashboardValueRow("Minimum", scaled(100, 1000.0, 3, "V"))
                DashboardValueRow("Maximum", scaled(99, 1000.0, 3, "V"))
                val min = w[100]
                val max = w[99]
                DashboardValueRow("Differenz", if (min != null && max != null && min > 0 && max >= min) "${max - min} mV" else "—")
            } }
    }
    val card2: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
            Text("PV-Ertrag",style=MaterialTheme.typography.titleMedium)
            Text("Heute: ${energy(72)} · Monat: ${energy(74)}")
            Text("Jahr: ${energy(76)} · Abgegeben: ${energy(78)}")
        } }
    }
    val card3: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
            Text("Verbindungen",style=MaterialTheme.typography.titleMedium)
            Text("WLAN: " + (snapshot?.config?.get(55)?.let { if(it=="0") "OK" else "Status $it" } ?: "—"))
            Text("MQTT: " + (snapshot?.config?.get(60)?.let { if(it=="16") "OK" else "Status $it" } ?: "—"))
        } }
    }
    val heading: @Composable () -> Unit = { AdaptivePair(first = { Text("Dashboard", style = MaterialTheme.typography.titleLarge) }, second = {
            Text(if(snapshot==null) "Noch keine Messwerte" else "Letzte Abfrage: ${DateFormat.getTimeInstance().format(Date(snapshot.time))}" + if(!enabled) " · nicht live" else "")
            lastDuration?.let { Text("Dauer: %.2f s".format(it / 1000.0)) } }) }
    if (wide) {
        LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Fixed(2), modifier = modifier, state = gridState, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalItemSpacing = 10.dp) {
            item(key = "heading", span = StaggeredGridItemSpan.FullLine) { heading() }
            item(key = "card0") { card0() }
            item(key = "card1") { card1() }
            item(key = "card2") { card2() }
            item(key = "card3") { card3() }
        }
    } else {
        LazyColumn(modifier, state = scrollState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { heading() }
            item { card0() }
            item { card1() }
            item { card2() }
            item { card3() }
        }
    }
}

@Composable
internal fun DashboardValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun DashboardPvRow(label: String, pv1: String, pv2: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, Modifier.weight(1.2f), style = MaterialTheme.typography.bodyMedium)
        Text(pv1, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Text(pv2, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
