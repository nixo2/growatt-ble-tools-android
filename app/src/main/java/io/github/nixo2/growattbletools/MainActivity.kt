package io.github.nixo2.growattbletools

import io.github.nixo2.growattbletools.ble.RegisterReader
import io.github.nixo2.growattbletools.ble.ClockSample
import io.github.nixo2.growattbletools.ble.decodeDateTime
import java.time.LocalDateTime
import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.nixo2.growattbletools.ble.DashboardReader
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.selection.SelectionContainer
import io.github.nixo2.growattbletools.ble.BleConnection
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import io.github.nixo2.growattbletools.ble.GrowattProtocol
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.nixo2.growattbletools.ble.BleDevice
import io.github.nixo2.growattbletools.ble.BleScanner
import io.github.nixo2.growattbletools.ui.theme.GrowattBLEToolsTheme

class MainActivity : ComponentActivity() {
    private val appVersion by lazy {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "–"
    }
    private var expertOpen by mutableStateOf(false)
    private var expertBusy by mutableStateOf(false)
    private var expertStarting = false
    private var expertAction: (() -> Unit)? = null
    private var expertResult by mutableStateOf<RawResult?>(null)
    private var expertMessage by mutableStateOf("")
    private fun finishExpert(message: String) {
        expertBusy = false; expertAction = null; expertMessage = message
        appendLog("Registerzugriff: $message"); connection.close()
    }
    private fun logRegisterValues(request: RawRequest, data: ByteArray, label: String) {
        if (request.kind == "C") {
            // Read restrictions do not necessarily prohibit writes containing credentials.
            if (!GrowattProtocol.canReadConfig(request.address)) return
            appendLog("C${request.address} $label: ${data.toString(Charsets.UTF_8)} | HEX: ${GrowattProtocol.hex(data)}")
        } else data.asList().chunked(2).forEachIndexed { i, b ->
            val v = ((b[0].toInt() and 255) shl 8) or (b[1].toInt() and 255)
            appendLog("${request.kind}${request.address+i} $label: $v (0x%04X)".format(v))
        }
    }
    private fun startExpert(request: RawRequest, write: ByteArray? = null) {
        if (busy || !foreground || !expertOpen) return
        val protectedRead = request.kind == "C" && !GrowattProtocol.canReadConfig(request.address)
        if (protectedRead && write == null) {
            expertResult = null; expertMessage = "Lesen dieses Registers gesperrt"; return
        }
        val device = selected ?: return
        if (!hasPermissions()) { expertMessage = "Bluetooth-Berechtigung fehlt"; return }
        expertBusy = true; expertStarting = true; expertResult = null
        expertMessage = "Verbindung wird aufgebaut …"
        expertAction = {
            fun readBack(ack: Boolean = true) {
                expertMessage = if (write == null) "Register werden gelesen …" else "Rücklesen …"
                val frame = if (request.kind == "C") GrowattProtocol.query(listOf(request.address)) else GrowattProtocol.modbus(request.function, request.address, request.count)
                connection.readRegister(frame, if (request.kind == "C") 0x19 else 0x17) { reply ->
                    val data = runCatching {
                        if (request.kind == "C") {
                            require(reply.status == 0) { "Status ${reply.status}" }
                            reply.values[request.address] ?: error("Register nicht geliefert")
                        } else GrowattProtocol.words(reply.data, request.function, request.count).flatMap { listOf((it shr 8).toByte(), it.toByte()) }.toByteArray()
                    }.onFailure { appendLog("Registerzugriff: ${it.message}; Status ${reply.status}" + if (request.kind != "C") " | RTU: ${GrowattProtocol.hex(reply.data.drop(10).toByteArray())}" else "") }.getOrNull()
                    val result = if (data == null) "Keine gültige Leseantwort · Ergebnis prüfen" else {
                        logRegisterValues(request, data, if (write == null) "Istwert" else "Rücklesewert")
                        expertResult = RawResult(request, data)
                        if (write == null) "Register gelesen" else if (!data.contentEquals(write)) "Rücklesewert weicht ab" else if (ack) "Schreiben bestätigt" else "Wert bestätigt · Schreibantwort unklar"
                    }
                    if (write == null) finishExpert(result)
                    else if (request.kind == "C" && request.address == 31) {
                        readClockAfterC31({ expertBusy && ready && foreground }) { sample ->
                            loadMessage = if (sample == null) "Systemzeit nicht überprüfbar · Reload" else "Systemzeit aktualisiert"
                            finishExpert(result + if (sample == null) " · Systemzeit nicht überprüfbar" else " · Systemzeit zurückgelesen")
                        }
                    } else {
                        // Unknown side effects: refresh the complete register profile on this connection.
                        expertMessage = result
                        expertBusy = false; expertAction = null
                        registerBlock = null; fullBusy = true; fullReading = true
                        readFull()
                    }
                }
            }
            appendLog("Registerzugriff: ${if (write == null) "Lesen" else "Schreiben"} ${request.kind}${request.address} (${request.count})")
            if (write == null) readBack() else {
                // Keep the last snapshot until the write has been verified.
                loadMessage = "Register geändert · bisherige Daten bis zur Aktualisierung"
                expertMessage = "Register wird geschrieben …"
                logRegisterValues(request, write, "Sollwert")
                val frame = if (request.kind == "C") GrowattProtocol.setRaw(mapOf(request.address to write)) else GrowattProtocol.writeSlot(request.address, write.asList().chunked(2).map { ((it[0].toInt() and 255) shl 8) or (it[1].toInt() and 255) })
                connection.readRegister(frame, if (request.kind == "C") 0x18 else 0x17) { reply ->
                    val ack = if (request.kind == "C") reply.status == 0 else GrowattProtocol.slotAck(reply.data, request.address, request.count)
                    appendLog("Registerzugriff: Schreibantwort ${if (ack) "OK" else "unklar"}, Status ${reply.status}")
                    if (protectedRead) {
                        expertMessage = if (ack) "Schreiben bestätigt · Rücklesen gesperrt" else "Schreibantwort unklar · Rücklesen gesperrt"
                        expertBusy = false; expertAction = null
                        registerBlock = null; fullBusy = true; fullReading = true
                        readFull()
                    } else readBack(ack)
                }
            }
        }
        try { connection.connect(device.address) } finally { expertStarting = false }
        if (!connecting && !ready) finishExpert("Verbindung fehlgeschlagen")
    }
    private var showLimits by mutableStateOf(false)
    private var firmware by mutableStateOf<String?>(null)
    private val limits = mutableStateMapOf<Int,Int>()
    private var limitBusy by mutableStateOf(false)
    private var limitStarting = false
    private var limitAction: (() -> Unit)? = null
    private var limitMessage by mutableStateOf("")
    private fun finishLimits(message: String) {
        limitBusy = false; limitAction = null; limitMessage = message; connection.close()
    }
    private fun readLimits(expected: Map<Int,Int> = emptyMap(), ack: Boolean = false) {
        limitMessage = "Betriebsparameter werden gelesen …"
        val nexa = deviceType == 72
        val blocks = ArrayDeque(if (nexa) listOf(250 to 2, 304 to 2, 322 to 6) else listOf(250 to 3))
        val fresh = mutableMapOf<Int,Int>()
        fun complete(offGrid: Int?) {
            limits.clear(); limits.putAll(fresh)
            if (nexa && offGrid != null) limits[18] = offGrid
            registerReader?.let { reader ->
                val rows = reader.updateParameters(if (nexa) listOf(250,251,304,305,322,323,324,325,326,327) else listOf(250,251,252), fresh, nexa, offGrid)
                registerRows.clear(); registerRows.addAll(rows)
            }
            if (nexa) snapshot = snapshot?.let { it.copy(words = (it.words - 18) + (offGrid?.let { v -> mapOf(18 to v) } ?: emptyMap())) }
            val complete = fresh.size == if (nexa) 10 else 3
            finishLimits(when {
                !complete || (nexa && offGrid == null) -> "Rücklesen unvollständig · Reload erforderlich"
                expected.isEmpty() -> "Betriebsparameter gelesen"
                expected.any { fresh[it.key] != it.value } -> "Rücklesewert weicht ab!"
                ack -> "Sollwert bestätigt"
                else -> "Sollwert zurückgelesen · Schreibantwort unklar"
            })
        }
        fun next() {
            val block = blocks.removeFirstOrNull()
            if (block == null) {
                if (nexa) connection.readRegister(GrowattProtocol.modbus(4,18,1),0x17) { r ->
                    complete(try { GrowattProtocol.words(r.data,4,1).first() } catch (_: Exception) { null })
                } else complete(null)
                return
            }
            val (start,count) = block
            connection.readRegister(GrowattProtocol.modbus(3,start,count),0x17) { r ->
                try { GrowattProtocol.words(r.data,3,count).forEachIndexed { i,v -> fresh[start+i] = v } } catch (_: Exception) { }
                next()
            }
        }
        next()
    }
    private fun startLimits(change: Map<Int,Int> = emptyMap()) {
        if (busy || !foreground || !showLimits) return
        val device = selected ?: return
        if (!hasPermissions()) { limitMessage = "Bluetooth-Berechtigung fehlt · Reload"; return }
        limitBusy = true; limitStarting = true; limitMessage = "Verbindung wird aufgebaut …"
        limitAction = {
            if (change.isEmpty()) readLimits() else {
                val write = if (322 in change) change + (321 to 0) else change
                val start = write.keys.minOrNull()!!
                val values = write.toSortedMap().values.toList()
                require(write.keys.sorted() == (start until start+values.size).toList())
                limitMessage = "Betriebsparameter werden geschrieben …"
                val affected = change.keys + (if (325 in change) setOf(322) else emptySet())
                affected.forEach { limits.remove(it) }
                if (327 in change) limits.remove(18)
                registerReader?.let { reader ->
                    val rows = reader.updateParameters(affected.toList(), emptyMap(), 327 in change, null)
                    registerRows.clear(); registerRows.addAll(rows)
                }
                if (327 in change) snapshot = snapshot?.let { it.copy(words = it.words - 18) }
                connection.readRegister(GrowattProtocol.writeSlot(start,values),0x17) { r ->
                    readLimits(change,GrowattProtocol.slotAck(r.data,start,values.size))
                }
            }
        }
        try { connection.connect(device.address) } finally { limitStarting = false }
        if (!connecting && !ready) finishLimits("Verbindung fehlgeschlagen")
    }
    private var showSlots by mutableStateOf(false)
    private var slotNumber by mutableStateOf(1)
    private val slots = mutableStateMapOf<Int,List<Int>>()
    private var slotsComplete = false
    private var slotBusy by mutableStateOf(false)
    private var slotStarting = false
    private var slotRunning = false
    private var slotPending: List<Int>? = null
    private var slotMessage by mutableStateOf("")
    private var systemClock by mutableStateOf<ClockSample?>(null)
    private var clockWritePending = false
    private var clockViaC31 = false
    private fun readSystemClock(done: (ClockSample?) -> Unit) {
        connection.readRegister(GrowattProtocol.modbus(3,45,6),0x17) { r ->
            val sample = runCatching {
                val values = GrowattProtocol.words(r.data,3,6)
                appendLog("Systemzeit H45–H50: ${values.joinToString(" ")}")
                ClockSample(decodeDateTime(values), LocalDateTime.now())
            }.onFailure { appendLog("Systemzeit: ${it.message}") }.getOrNull()
            systemClock = sample
            registerReader?.let { reader ->
                val rows = reader.updateSystemClock(sample)
                registerRows.clear(); registerRows.addAll(rows)
            }
            done(sample)
        }
    }
    // C31 may be acknowledged before the holding registers reflect the new clock.
    private fun readClockAfterC31(active: () -> Boolean, done: (ClockSample?) -> Unit) {
        timer.postDelayed({
            if (active()) readSystemClock(done)
        }, 1000L)
    }
    private fun writeSystemClock() {
        val now = LocalDateTime.now()
        val values = listOf(now.year-2000, now.monthValue, now.dayOfMonth, now.hour, now.minute, now.second)
        systemClock = null
        registerReader?.let { reader ->
            val rows = reader.updateSystemClock(null)
            registerRows.clear(); registerRows.addAll(rows)
        }
        appendLog("Systemzeit H45–H50 Sollwerte: ${values.joinToString(" ")}")
        val viaC31 = clockViaC31
        val text = now.format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", java.util.Locale.ROOT))
        val frame = if (viaC31) GrowattProtocol.set(mapOf(31 to text)) else GrowattProtocol.writeSlot(45,values)
        val method = if (viaC31) "C31" else "FC16"
        connection.readRegister(frame, if (viaC31) 0x18 else 0x17) { r ->
            val ack = if (viaC31) r.status == 0 else GrowattProtocol.slotAck(r.data,45,6)
            appendLog("Systemzeit $method: ${if (ack) "OK" else "unklar"} | RTU: ${GrowattProtocol.hex(r.data.drop(10).toByteArray())}")
            val verify: (ClockSample?) -> Unit = { sample ->
                finishSlot(when {
                    sample == null -> "Systemzeit nicht überprüfbar · Reload"
                    kotlin.math.abs(sample.offsetSeconds) <= 3 -> "Systemzeit stimmt mit Smartphone überein" + if (ack) " ($method OK)" else " (Schreibantwort unklar)"
                    else -> "Systemzeit weicht weiterhin ab: ${sample.offsetSeconds} Sek."
                })
            }
            if (viaC31) readClockAfterC31({ slotBusy && slotRunning && ready && foreground }, verify)
            else readSystemClock(verify)
        }
    }
    private fun startSlot(values: List<Int>? = null, sync: Boolean = false, viaC31: Boolean = false) {
        if (busy || !foreground || !showSlots) return
        val device = selected ?: return
        if (!hasPermissions()) { slotMessage = "Bluetooth-Berechtigung fehlt. Bitte Reload."; return }
        if (values == null && !sync) slotsComplete = false
        clockWritePending = sync
        clockViaC31 = viaC31
        slotBusy = true; slotRunning = false; slotStarting = true; slotPending = values; slotMessage = "Verbindung wird aufgebaut …"
        try { connection.connect(device.address) } finally { slotStarting = false }
        if (!connecting && !ready) finishSlot("Verbindung fehlgeschlagen.")
    }
    private fun finishSlot(message: String) {
        slotBusy = false; slotRunning = false; slotPending = null; clockWritePending = false; slotMessage = message; appendLog("Timeslots: $message"); appendLog("Timeslots: Lokaler Verbindungsabbau angefordert"); connection.close()
    }
    private fun readSlot(expected: List<Int>? = null, ack: Boolean = false, wasComplete: Boolean = false) {
        slotMessage = if (expected == null) "Timeslot wird gelesen …" else "Timeslot wird zurückgelesen und geprüft …"
        val n = slotNumber; val base = 254+(n-1)*5
        connection.readRegister(GrowattProtocol.modbus(3,base,5),0x17) { r ->
            val values = try { GrowattProtocol.words(r.data,3,5) } catch (_: Exception) { null }
            if (values == null) { slots.remove(n); slotsComplete = false; finishSlot("Rücklesen fehlgeschlagen · Reload erforderlich") }
            else { slots[n] = values; slotsComplete = wasComplete && slots.size == 9; finishSlot(if (expected == null) "Timeslot gelesen" else if (values == expected) "Sollwerte bestätigt" + if (ack) " (FC16 OK)" else " (FC16-Antwort unklar)" else "Rücklesewerte weichen ab!") }
        }
    }
    // Three complete slot groups, sequentially within one authenticated BLE session.
    private fun readAllSlots(block: Int = 0, loaded: Int = 0) {
        if (!slotBusy || !slotRunning || !ready || !foreground) return
        if (block == 3) {
            slotsComplete = loaded == 9
            readSystemClock { sample -> finishSlot((if (slotsComplete) "9 von 9 Timeslots gelesen" else "$loaded von 9 Timeslots aktualisiert · Reload möglich") + if (sample == null) " · Systemzeit nicht lesbar" else "") }
            return
        }
        val base = 254 + block * 15
        slotMessage = "Timeslots werden gelesen … (${block + 1}/3)"
        appendLog("Timeslots: Lese H$base–${base + 14}")
        connection.readRegister(GrowattProtocol.modbus(3, base, 15), 0x17) { r ->
            val values = try { GrowattProtocol.words(r.data, 3, 15) } catch (e: Exception) {
                appendLog("Timeslots: H$base–${base + 14}: ${e.message}")
                null
            }
            if (values != null) {
                for (i in 0..2) slots[block * 3 + i + 1] = values.subList(i * 5, i * 5 + 5).toList()
            }
            readAllSlots(block + 1, loaded + if (values != null) 3 else 0)
        }
    }
    private fun runSlot() {
        if (clockWritePending) { clockWritePending = false; writeSystemClock(); return }
        val values = slotPending; slotPending = null
        if (values == null) readAllSlots() else {
            slotMessage = "Timeslot wird geschrieben …"
            slots.remove(slotNumber)
            // A failed write/readback must not leave the cache marked complete.
            val wasComplete = slotsComplete
            slotsComplete = false
            connection.readRegister(GrowattProtocol.writeSlot(254+(slotNumber-1)*5,values),0x17) { r ->
                readSlot(values,GrowattProtocol.slotAck(r.data,254+(slotNumber-1)*5),wasComplete)
            }
        }
    }
    private fun selectSlot(n: Int) {
        if (busy) return
        slotNumber = n; slotMessage = ""
        if (slots[n] == null || (n != 1 && !slotsComplete)) startSlot()
    }
    private var showAccessories by mutableStateOf(false)
    private var accessoryBusy by mutableStateOf(false)
    private var accessoryStarting = false
    private var accessoryAction: (() -> Unit)? = null
    private var accessoryMessage by mutableStateOf("")
    private val accessoryC = mutableStateMapOf<Int,String>()
    private val accessoryH = mutableStateMapOf<Int,Int>()
    private var accessoryResults by mutableStateOf<List<Long>>(emptyList())
    private var searchModel by mutableStateOf<AccessoryModel?>(null)
    private var accessoryGeneration = 0
    private fun finishAccessory(message: String) {
        accessoryGeneration++; accessoryBusy = false; accessoryAction = null
        accessoryMessage = message; connection.close()
    }
    private fun startAccessory(action: () -> Unit) {
        if (busy || !foreground || !showAccessories) return
        val device = selected ?: return
        if (!hasPermissions()) { accessoryMessage = "Bluetooth-Berechtigung fehlt"; return }
        accessoryBusy = true; accessoryStarting = true; accessoryAction = action
        accessoryMessage = "Verbindung wird aufgebaut …"
        try { connection.connect(device.address) } catch (e: Exception) { finishAccessory("Verbindung fehlgeschlagen: ${e.message}") } finally { accessoryStarting = false }
        if (accessoryBusy && !connecting && !ready) finishAccessory("Verbindung fehlgeschlagen")
    }
    private fun accessoryQuery(id: Int, next: (String) -> Unit) {
        accessoryMessage = "Gerätedaten C$id werden gelesen …"
        connection.readRegister(GrowattProtocol.query(listOf(id)), 0x19) { reply ->
            val raw = reply.values[id]
            if (reply.status != 0 || raw == null) finishAccessory("C$id nicht lesbar · Reload")
            else { val value = raw.toString(Charsets.US_ASCII).trim(' ', '\r', '\n', '\t', '\u0000'); accessoryC[id] = value; next(value) }
        }
    }
    private fun accessorySet(id: Int, value: String, next: () -> Unit) {
        accessoryMessage = "Gerätebefehl C$id wird gesendet …"
        appendLog("Geräte SET C$id: $value")
        connection.readRegister(GrowattProtocol.set(mapOf(id to value)), 0x18) { reply ->
            if (reply.status != 0) finishAccessory("SET C$id abgelehnt: ${reply.status}") else next()
        }
    }
    private fun accessoryDelay(ms: Long, next: () -> Unit) {
        val generation = accessoryGeneration
        timer.postDelayed({ if (accessoryBusy && foreground && ready && generation == accessoryGeneration) {
            try { next() } catch (e: Exception) { finishAccessory("Geräte: ${e.message} · Reload") }
        } }, ms)
    }
    private fun reloadAccessories(message: String = "Gerätedaten gelesen") {
        val ids = listOf(102,122,123,143)
        fun holding(i: Int) {
            val regs = listOf(310,311,313)
            if (i == regs.size) { finishAccessory(if (regs.all { accessoryH.containsKey(it) }) message else "$message · Messwerte teilweise nicht lesbar"); return }
            val reg = regs[i]; accessoryH.remove(reg)
            accessoryMessage = "Gerätedaten werden zurückgelesen · H$reg …"
            connection.readRegister(GrowattProtocol.modbus(3,reg,1),0x17) { reply ->
                runCatching { GrowattProtocol.words(reply.data,3,1).first() }.getOrNull()?.let { accessoryH[reg] = it }
                holding(i+1)
            }
        }
        fun config(i: Int) { if (i == ids.size) holding(0) else accessoryQuery(ids[i]) { config(i+1) } }
        config(0)
    }
    private fun searchAccessories(model: AccessoryModel) = startAccessory {
        accessoryResults = emptyList(); searchModel = null
        accessoryQuery(122) { before ->
            if (parseAccessories(before) == null) finishAccessory("Unbekannte WLAN-Geräteliste")
            else accessorySet(123,"0") { accessoryQuery(123) { reset ->
                if (reset != "0") finishAccessory("Suchlisten-Reset nicht bestätigt")
                else accessorySet(122,"ADD:111-7-${model.service},${model.kind}") {
                    fun poll(n: Int, previous: List<Long>) {
                        accessoryMessage = "Gerätesuche · ${n*5} s"
                        accessoryDelay(5000) { accessoryQuery(123) { raw ->
                            val found = parseAccessoryMacs(raw)
                            if (found == null) finishAccessory("Unbekanntes Suchlistenformat")
                            else { accessoryResults = (accessoryResults + found).distinct()
                                if (n < 2 || (found != previous && n < 12)) poll(n+1,found)
                                else { searchModel = model; reloadAccessories("Suche beendet · ${accessoryResults.size} Treffer") }
                            }
                        } }
                    }; poll(1,emptyList())
                }
            } }
        }
    }
    private fun pairAccessory(mac: Long, access: Int) = startAccessory {
        accessoryQuery(122) { raw ->
            val pending = parseAccessories(raw)?.filter { it.mode == "7" && it.state == "0" }
            if (searchModel == null || mac !in accessoryResults || pending?.size != 1) finishAccessory("Kein eindeutiger Sucheintrag · erneut suchen")
            else accessorySet(122,"CRL:${pending.single().number}-7-add:sn,$mac|access,$access") {
                fun poll(n: Int) { accessoryMessage = "Gerätestatus wird geprüft · Versuch $n/6 …"; accessoryDelay(2000) { accessoryQuery(122) { current ->
                    val confirmed = parseAccessories(current)?.any { it.mode == "7" && it.state == "3" && it.name.toLongOrNull() == mac } == true
                    if (confirmed || n == 6) { searchModel = null; accessoryResults = emptyList(); reloadAccessories(if (confirmed) "Kopplung bestätigt · Zugriffsmodus angefordert" else "Kopplung noch nicht bestätigt") } else poll(n+1)
                } } }; poll(1)
            }
        }
    }
    private fun deleteAccessory(entry: AccessoryEntry, model: AccessoryModel) = startAccessory {
        accessoryQuery(122) { raw ->
            val entries = parseAccessories(raw)
            if (entries == null || entry !in entries) finishAccessory("Geräteliste geändert · erneut auswählen")
            else accessorySet(122,"DEL:${entry.number}-7-${model.service},${model.kind}") {
                fun poll(n: Int) { accessoryMessage = "Gerätestatus wird geprüft · Versuch $n/6 …"; accessoryDelay(2000) { accessoryQuery(122) { current ->
                    val list = parseAccessories(current)
                    val confirmed = list != null && list.none { it.number == entry.number && it.mode == "7" && it.state != "5" }
                    if (confirmed || n == 6) reloadAccessories(if (confirmed) "Entkopplung bestätigt" else "Entkopplung noch nicht bestätigt") else poll(n+1)
                } } }; poll(1)
            }
        }
    }
    private var showConfig by mutableStateOf(false)
    private var configBusy by mutableStateOf(false)
    private var configMessage by mutableStateOf("")
    private var actual by mutableStateOf<Map<Int,String>>(emptyMap())
    private var credentials by mutableStateOf<Credentials?>(null)
    private var imported by mutableStateOf<Credentials?>(null)
    private val vault by lazy { CredentialVault(this) }
    private val credentialFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Datei fehlt")
            imported = Credentials.parse(text)
        } catch (_: Exception) { configMessage = "Credentials-Import fehlgeschlagen." }
    }
    private var configPending: Map<Int,String>? = null
    private var configLastRead by mutableStateOf<String?>(null)
    private var configStarting = false
    private fun finishConfig(message: String) {
        configPending = null; configBusy = false; configMessage = message
        connection.close(); appendLog("BLE lokal geschlossen · Datenlogger")
    }
    private fun startConfig(values: Map<Int,String> = emptyMap()) {
        if (!showConfig || configBusy || !foreground) return
        val device = selected ?: return
        if (!hasPermissions()) { configMessage = "Bluetooth-Berechtigungen fehlen. Bitte Reload nach Freigabe."; pendingConnect = true; permissionRequest.launch(permissions); return }
        configPending = values; configBusy = true; configMessage = "Verbindung wird aufgebaut …"
        configStarting = true
        try { connection.connect(device.address) } finally { configStarting = false }
        if (connectionStatus == "Getrennt" || !connecting && !connectionStatus.startsWith("Verbunden")) finishConfig("Verbindungsaufbau fehlgeschlagen.")
    }
    private fun configRead(expected: Map<Int,String> = emptyMap()) {
        configMessage = if (expected.isEmpty()) "Istwerte werden gelesen …" else "Sollwerte werden zurückgelesen und geprüft …"
        connection.redactConfiguration()
        try { connection.readRegister(GrowattProtocol.query(listOf(0x11,0x12,0x13,0x38,0x37,0x3c,0x4c)),0x19) { r ->
            if (r.status == 0) {
                actual = r.values.filterKeys { it != 0x39 }.mapValues { it.value.toString(Charsets.UTF_8) }
                configLastRead = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
                val checked = expected.filterKeys { it != 0x39 }
                finishConfig(if (expected.isEmpty()) "Istwerte gelesen." else if (checked.all { actual[it.key] == it.value }) "Lesbare Sollwerte bestätigt." + if (0x39 in expected) " Passwort nicht überprüfbar." else "" else "Schreibbestätigung erhalten, Rücklesewerte fehlen oder weichen ab.")
            } else finishConfig("Abfrage abgelehnt: Status ${r.status}")
        } } catch (_: Exception) { finishConfig("Abfrage fehlgeschlagen.") }
    }
    private fun configRestart() {
        configMessage = "Neustartbefehl wird gesendet …"
        actual = actual.filterKeys { it !in setOf(0x13, 0x37, 0x3c, 0x4c) }
        configLastRead = null
        try {
            connection.restartDatalogger {
                finishConfig("Neustartbefehl gesendet (GATT bestätigt). Neustart und Netzwerkstatus bitte per Reload prüfen.")
            }
        } catch (_: Exception) { finishConfig("Neustartstatus unbekannt. Bitte Reload verwenden.") }
    }
    private fun configWrite(values: Map<Int,String>) {
        configMessage = "Übertragung läuft …"; connection.redactConfiguration()
        try { connection.readRegister(GrowattProtocol.set(values),0x18) { r ->
            if (r.status == 0) { configMessage = "Schreibbestätigung erhalten."; configRead(values) }
            else finishConfig("Schreiben abgelehnt: Status ${r.status}")
        } } catch (_: Exception) { finishConfig("Schreibstatus unbekannt. Bitte Istwerte prüfen.") }
    }
    private fun enterConfig() {
        stopLive(); showLimits = false; showAccessories = false; showSlots = false; showDashboard = false; showRegisters = false; showConfig = true
    }
    private fun leaveConfig() {
        if (busy) return
        showLimits = false; showAccessories = false; showSlots = false; showConfig = false; showDashboard = true; showRegisters = false; showLiveDiagnosis = false
    }
    private lateinit var store: DeviceStore
    private val saved = mutableStateListOf<SavedDevice>()
    private var lastAddress by mutableStateOf<String?>(null)
    private var scanView by mutableStateOf(false)
    private var pendingConnect = false
    private var editDevice by mutableStateOf<SavedDevice?>(null)
    private var deleteDevice by mutableStateOf<SavedDevice?>(null)
    private fun persist() { store.save(saved.toList()) }
    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val incoming = store.decode(contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Datei nicht lesbar"))
            val new = incoming.filter { item -> saved.none { it.address == item.address } }
            saved.addAll(new); persist(); status = "${new.size} Geräte importiert; ${incoming.size-new.size} bereits vorhanden."
        } catch(e: Exception) { status = "Import fehlgeschlagen: ${e.message}" }
    }
    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(store.encode(saved.toList())) } ?: error("Datei nicht beschreibbar")
            status = "Geräteliste exportiert."
        } catch(e: Exception) { status = "Export fehlgeschlagen: ${e.message}" }
    }
    private var deviceType by mutableStateOf<Int?>(null)
    private val supportedProfile get() = DeviceProfile.suffix(deviceType) != null
    private val deviceListScroll = LazyListState()
    private val deviceListGridScroll = LazyStaggeredGridState()
    private var navigationGeneration by mutableStateOf(0)
    private var navigationMoving by mutableStateOf(false)
    private var listPage by mutableStateOf(false)
    private fun openDevice(device: BleDevice) {
        stopLive(); navigationGeneration++; navigationMoving = false; listPage = false; scanView = false
        if (saved.none { it.address == device.address }) { saved.add(SavedDevice(device.address, device.name)); persist() }
        deviceType = saved.firstOrNull { it.address == device.address }?.deviceType
        scanner.stop(); scanning = false
        expertOpen = false; expertResult = null; expertMessage = ""
        showLimits = false; limits.clear(); firmware = null; limitMessage = ""
        systemClock = null; showAccessories = false; accessoryC.clear(); accessoryH.clear(); accessoryResults = emptyList(); searchModel = null; accessoryMessage = ""; slots.clear(); slotsComplete = false; slotNumber = 1; showSlots = false; slotMessage = ""
        showConfig = false; actual = emptyMap(); configMessage = ""; messages.clear(); registerRows.clear(); registerReader = null; registerBlock = null; showRegisters = false; showDashboard = true; snapshot = null; lastDuration = null; showLiveDiagnosis = false
        connectionStatus = "Getrennt"; dashboardMessage = ""; loadMessage = ""; selected = device
        lastAddress = device.address; store.last = device.address
        registerLastRead = null; configLastRead = null; startFull()
    }
    private var fullBusy by mutableStateOf(false)
    private var fullStarting = false
    private var fullReading = false
    private var registerLastRead by mutableStateOf<String?>(null)
    private var loadMessage by mutableStateOf("")
    private var dashboardMessage by mutableStateOf("")
    private val busy get() = expertBusy || limitBusy || accessoryBusy || slotBusy || fullBusy || configBusy || dashboardBusy || reading || connecting
    private var registerReader: RegisterReader? = null
    private var registerBlock: Int? = null
    private fun startFull(marker: Int? = null) {
        if (busy || !foreground) return
        val device = selected ?: return
        if (!hasPermissions()) { pendingConnect = true; permissionRequest.launch(permissions); return }
        stopLive(); registerBlock = marker; fullBusy = true; fullReading = false; loadMessage = if (marker == null) "Alle Werte werden geladen …" else "Registerblock wird aktualisiert …"
        fullStarting = true
        try { connection.connect(device.address) } finally { fullStarting = false }
        if (!connecting && !ready) finishFull(false)
    }
    private fun finishFull(ok: Boolean) {
        fullBusy = false; fullReading = false
        loadMessage = if (ok) "Abfrage abgeschlossen" else "Abfrage unterbrochen · Reload möglich"
        connection.close()
    }
    private fun completeDeviceIdentity(code: Int? = null) {
        val current = selected ?: return
        val index = saved.indexOfFirst { it.address == current.address }
        if (index < 0) return
        val old = saved[index]
        val serial = connection.deviceSerial
        var name = old.name
        if (serial != null && serial.matches(Regex("[A-Za-z0-9]{16}")) && !name.contains(serial)) {
            val advertised = devices[current.address]?.name
            val shortName = advertised?.takeIf { it.length == 12 && serial.endsWith(it) } ?: serial.takeLast(12)
            if (name.contains(shortName)) name = name.replaceFirst(shortName, serial)
        }
        val updated = old.copy(name = name, deviceType = code ?: old.deviceType)
        if (updated != old) {
            saved[index] = updated
            persist()
            if (name != old.name) {
                selected = current.copy(name = name)
                appendLog("Geräteverwaltung: Seriennummer vervollständigt: ${old.name} → $name")
            }
        }
    }
    private fun readFull() {
        fullReading = true
        if (deviceType == null) {
            loadMessage = "Gerätetyp wird ermittelt …"
            try {
                connection.readRegister(GrowattProtocol.query(listOf(13)), 0x19) { reply ->
                    val code = if (reply.status == 0) reply.values[13]?.toString(Charsets.US_ASCII)?.trim(' ', '\u0000', '\r', '\n', '\t')?.toIntOrNull()?.takeIf { it > 0 } else null
                    if (code == null) {
                        finishFull(false); loadMessage = "Gerätetyp nicht ermittelt · Reload möglich"
                    } else {
                        deviceType = code
                        completeDeviceIdentity(code)
                        appendLog("C13: $code · ${DeviceProfile.name(code)}")
                        readProfile()
                    }
                }
            } catch (_: Exception) { finishFull(false) }
        } else { completeDeviceIdentity(); readProfile() }
    }
    private fun readProfile() {
        val profile = DeviceProfile.suffix(deviceType)
        if (profile == null) {
            finishFull(false); loadMessage = "Keine Registerdefinition für ${DeviceProfile.name(deviceType)}"
            return
        }
        loadMessage = if (registerBlock == null) "Register und Gerätedaten werden gelesen …" else "Registerblock wird gelesen …"
        try {
            val marker = registerBlock
            val reader = if (marker == null) RegisterReader(this, connection, profile).also { registerReader = it } else registerReader ?: error("Registerliste fehlt")
            reader.readBlock(marker,{ rows -> registerRows.clear(); registerRows.addAll(rows) }, {
                val now = System.currentTimeMillis()
                val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(now))
                registerLastRead = stamp
                if (marker == null || reader.block(marker).any { it.type == "H" && it.ids.any { id -> id in 45..50 } }) systemClock = reader.clockSample
                if (marker == null) {
                reader.slotOne()?.let { slots[1] = it } ?: run { slots.remove(1); slotsComplete = false }
                snapshot = reader.snapshot(now)
                firmware = reader.firmware(); limits.clear(); limits.putAll(reader.limits())
                actual = reader.configuration()
                accessoryC.clear(); accessoryC.putAll(reader.accessoryConfig())
                accessoryH.clear(); accessoryH.putAll(reader.accessoryHolding())
                configLastRead = stamp
                configMessage = "Istwerte gelesen (fehlende Werte: –)."
                }
                finishFull(true)
            })
        } catch (_: Exception) { finishFull(false) }
    }
    private fun connectSelected() { startFull() }

    private lateinit var scanner: BleScanner
    private lateinit var connection: BleConnection
    private var selected by mutableStateOf<BleDevice?>(null)
    private var connectionStatus by mutableStateOf("Getrennt")
    private val messages = mutableStateListOf<String>()
    private val registerRows = mutableStateListOf<String>()
    private var reading by mutableStateOf(false)
    private var showRegisters by mutableStateOf(false)
    private var showDashboard by mutableStateOf(true)
    private var dashboardBusy by mutableStateOf(false)
    private var snapshot by mutableStateOf<DashboardReader.Snapshot?>(null)
    private var interval by mutableStateOf(0)
    private val timer = Handler(Looper.getMainLooper())
    private val tick = Runnable { refreshDashboard() }
    private var foreground = false
    private var intermittent by mutableStateOf(true)
    private var liveRunning by mutableStateOf(false)
    private var showLiveDiagnosis by mutableStateOf(false)
    private var lastDuration by mutableStateOf<Long?>(null)
    private var cycleStart = 0L
    private var authStart = 0L
    private var authEnd = 0L
    private fun appendLog(message: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date())
        messages.add("$stamp  $message")
        while (messages.size > 1000) messages.removeAt(0)
    }
    private var readStart = 0L
    private var ready = false
    private var cycleClosing = false
    private fun stopLive() {
        liveRunning = false; interval = 0; timer.removeCallbacks(tick); cycleStart = 0L; readStart = 0L; dashboardBusy = false
        connection.close()
    }
    private fun finishCycle(success: Boolean) {
        if (cycleStart != 0L) {
            val now = android.os.SystemClock.elapsedRealtime()
            val total = now-cycleStart
            if(success) lastDuration = total
            val setup = if(authStart != 0L) ", GATT-Aufbau ${authStart-cycleStart} ms" else ""
            val auth = if(authEnd != 0L && authStart != 0L) ", Authentifizierung ${authEnd-authStart} ms" else ""
            val initial = if(authEnd != 0L && readStart != 0L) ", Initialabfrage ${readStart-authEnd} ms" else ""
            appendLog("Dashboard: ${if(success) "OK" else "abgebrochen"}, gesamt $total ms$setup$auth$initial" + if(readStart != 0L) ", Lesen ${now-readStart} ms" else "")
        }
        cycleStart = 0L; readStart = 0L; dashboardBusy = false
        if (intermittent || !liveRunning) { cycleClosing = true; connection.close(); cycleClosing = false; appendLog("BLE lokal geschlossen · Intervallbetrieb") }
        dashboardMessage = if (success) "Dashboard aktualisiert" else "Dashboard-Abfrage fehlgeschlagen · Reload möglich"
        scheduleDashboard()
    }
    private fun scheduleDashboard(immediate: Boolean = false) {
        timer.removeCallbacks(tick)
        if (foreground && selected != null && showDashboard && liveRunning && !reading && !dashboardBusy && (immediate || interval > 0)) {
            timer.postDelayed(tick, if(immediate) 0L else interval*1000L)
        }
    }
    private fun refreshDashboard() {
        if (!foreground || !showDashboard || busy || navigationMoving) return
        timer.removeCallbacks(tick)
        dashboardMessage = "Dashboard-Abfrage gestartet …"
        dashboardBusy = true; cycleStart = android.os.SystemClock.elapsedRealtime(); readStart = 0L; authStart = 0L; authEnd = 0L
        if (ready) readDashboard() else selected?.let { connection.connect(it.address) }
    }
    private fun readDashboard() {
        dashboardMessage = "Live-Werte werden gelesen …"
        readStart = android.os.SystemClock.elapsedRealtime()
        try {
            DashboardReader(connection, deviceType).read({ foreground && showDashboard && dashboardBusy }) { result ->
                if(result != null) snapshot = result
                finishCycle(result != null)
            }
        } catch(e: Exception) { appendLog(e.message ?: "Dashboardfehler"); finishCycle(false) }
    }
    override fun onStart() { super.onStart(); foreground = true; scheduleDashboard() }

    private var connecting by mutableStateOf(false)
    private fun leaveDetail() { stopLive(); selected = null; listPage = false; navigationMoving = false }

    private val devices = mutableStateMapOf<String, BleDevice>()
    private var scanning by mutableStateOf(false)
    private var status by mutableStateOf("Bereit zur Gerätesuche.")
    private val permissions = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val connect = pendingConnect; pendingConnect = false
        if (hasPermissions()) { if (connect) { if (showConfig) startConfig() else startFull() } else beginScan() }
        else { status = "Bluetooth-Berechtigungen fehlen."; if (connect) connectionStatus = status }
    }

    private fun hasPermissions() = permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun requestScan() {
        if (hasPermissions()) beginScan() else permissionRequest.launch(permissions)
    }

    private fun beginScan() {
        devices.clear()
        scanning = true
        status = "Suche läuft (8 Sekunden) …"
        scanner.start(onDevice = { device ->
            val previous = devices[device.address]
            devices[device.address] = device.copy(
                isNoah = device.isNoah || previous?.isNoah == true,
                name = if (device.name == "Unbekannt") previous?.name ?: device.name else device.name
            )
        }, onFinished = { error ->
            scanning = false
            status = error ?: "Suche abgeschlossen."
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DeviceStore(this)
        try { credentials = vault.load() } catch (_: Exception) { configMessage = "Gespeicherte Credentials nicht lesbar." }
        intermittent = getSharedPreferences("dashboard", MODE_PRIVATE).getBoolean("intermittent", true)
        interval = 0
        try { saved.addAll(store.load()) } catch(e: Exception) { status = "Geräteliste nicht lesbar: ${e.message}" }
        lastAddress = store.last
        scanner = BleScanner(this)
        connection = BleConnection(this, { state ->
            connectionStatus = state
            connecting = state.startsWith("Verbinde") || state.startsWith("GATT-Dienste") || state.startsWith("Aktiviere")
            if(state == "Verbunden – Authentifiziert") {
                ready = true
                expertAction?.let { action ->
                    expertAction = null
                    timer.post { if (expertBusy && ready && foreground) try { action() } catch (_: Exception) { finishExpert("Vorgang fehlgeschlagen · Ergebnis prüfen") } }
                }
                limitAction?.let { action ->
                    limitAction = null
                    timer.post { if (limitBusy && ready && foreground) try { action() } catch (_: Exception) { finishLimits("Vorgang fehlgeschlagen · Reload") } }
                }
                accessoryAction?.let { action ->
                    accessoryAction = null
                    timer.post { if (accessoryBusy && ready && foreground) try { action() } catch (e: Exception) { finishAccessory("Geräte: ${e.message} · Reload") } }
                }
                if (slotBusy && !slotRunning) {
                    slotRunning = true
                    timer.post {
                        if (slotBusy && slotRunning && ready && foreground) {
                            try { runSlot() } catch (e: Exception) {
                                appendLog("Timeslot-Fehler: ${e.message}")
                                finishSlot("Vorgang fehlgeschlagen · Ergebnis prüfen (Reload)")
                            }
                        }
                    }
                }
                if (fullBusy && !fullReading) timer.post { if (fullBusy && ready && !fullReading) readFull() }
                if (showConfig && configBusy && configPending != null) {
                    val values = configPending!!; configPending = null
                    timer.post { if (showConfig && configBusy && ready && foreground) { if (values.isEmpty()) configRead() else if (values == mapOf(0x20 to "1")) configRestart() else configWrite(values) } }
                }
                if(dashboardBusy && readStart == 0L) timer.post { if(dashboardBusy && ready && readStart == 0L) readDashboard() }
            } else if(!state.startsWith("Verbunden") && !connecting) {
                ready = false; reading = false
                if (expertBusy && !expertStarting) { expertBusy = false; expertAction = null; expertMessage = "Verbindung unterbrochen · Ergebnis prüfen"; appendLog("Registerzugriff: $expertMessage") }
                if (limitBusy && !limitStarting) { limitBusy = false; limitAction = null; limitMessage = "Verbindung unterbrochen · Ergebnis prüfen (Reload)" }
                if (accessoryBusy && !accessoryStarting) { accessoryGeneration++; accessoryBusy = false; accessoryAction = null; accessoryMessage = "Verbindung unterbrochen · Ergebnis prüfen (Reload)" }
                if (slotBusy && !slotStarting) { slotBusy = false; slotRunning = false; slotPending = null; clockWritePending = false; slotMessage = "Verbindung unterbrochen · Ergebnis prüfen (Reload)"; appendLog("Timeslots: $slotMessage") }
                if (fullBusy && !fullStarting) { fullBusy = false; fullReading = false; loadMessage = "Abfrage unterbrochen · Reload möglich" }
                if (configBusy && !configStarting) { configPending = null; configBusy = false; configMessage = "Verbindung unterbrochen; Ergebnis unbekannt. Bitte Reload verwenden." }
                if(!cycleClosing && dashboardBusy && state != "Getrennt") finishCycle(false)
            }
        }, {
            if (dashboardBusy && it == "FF01 Notifications/Indications aktiviert") authStart = android.os.SystemClock.elapsedRealtime()
            if (dashboardBusy && it.startsWith("Authentifizierung erfolgreich")) authEnd = android.os.SystemClock.elapsedRealtime()
            appendLog(it)
        })
        enableEdgeToEdge()
        setContent {
            GrowattBLEToolsTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    val device = selected
                    if (scanView) ScannerScreen(Modifier.padding(innerPadding))
                    else if (device == null) SavedScreen(Modifier.padding(innerPadding))
                    else key(navigationGeneration, supportedProfile) { DevicePager(device, Modifier.padding(innerPadding)) }
                }
            }
        }
    }

    override fun onStop() {
        foreground = false; limitBusy = false; limitAction = null; accessoryGeneration++; accessoryBusy = false; accessoryAction = null; fullBusy = false; fullReading = false; stopLive()
        super.onStop()
        scanner.stop()
        connection.close()
        if (scanning) { scanning = false; status = "Suche abgebrochen." }
    }

    @Composable
    private fun compactLandscape(): Boolean {
        val config = LocalConfiguration.current
        return config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.screenWidthDp >= 600
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun SavedScreen(modifier: Modifier = Modifier) {
        val compact = compactLandscape()
        Column(modifier.fillMaxSize().padding(if (compact) 8.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp)) {
            if (compact) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Growatt BLE Tools", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Version $appVersion · Meine Geräte", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(onClick = { if (!navigationMoving) { scanView = true; requestScan() } }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("Geräte hinzufügen", maxLines = 1) }
                    OutlinedButton(onClick = { importFile.launch(arrayOf("*/*")) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("Importieren", maxLines = 1) }
                    OutlinedButton(onClick = { exportFile.launch("noah_devices.txt") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("Exportieren", maxLines = 1) }
                }
            } else {
            Text("Growatt BLE Tools", style = MaterialTheme.typography.headlineSmall)
            Text("Version $appVersion · Meine Geräte")
            Button(onClick = { if (!navigationMoving) { scanView = true; requestScan() } }, modifier = Modifier.fillMaxWidth()) { Text("Geräte hinzufügen") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importFile.launch(arrayOf("*/*")) }) { Text("Importieren") }
                OutlinedButton(onClick = { exportFile.launch("noah_devices.txt") }) { Text("Exportieren") }
            }
            }
            if (!compact) Text(status)
            if (!compact && saved.isEmpty()) Text("Noch keine Geräte gespeichert. Suche starten oder Geräteliste importieren.")
            val ordered = saved.sortedByDescending { it.address == lastAddress }
            if (compact) {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = deviceListGridScroll,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalItemSpacing = 8.dp
                ) {
                    if (status.isNotBlank()) item(key = "status", span = StaggeredGridItemSpan.FullLine) { Text(status, style = MaterialTheme.typography.bodySmall) }
                    if (saved.isEmpty()) item(key = "empty", span = StaggeredGridItemSpan.FullLine) { Text("Noch keine Geräte gespeichert. Suche starten oder Geräteliste importieren.") }
                    items(ordered, key = { it.address }) { device ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Text(device.name, style = MaterialTheme.typography.titleMedium)
                                Text(DeviceProfile.name(device.deviceType), style = MaterialTheme.typography.bodySmall)
                                Text(device.address + if (device.address == lastAddress) " · zuletzt gewählt" else "", style = MaterialTheme.typography.bodySmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                    Button(onClick = { if (!navigationMoving) openDevice(BleDevice(device.name, device.address, 0, true)) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("Öffnen") }
                                    TextButton(onClick = { editDevice = device }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Umbenennen") }
                                    TextButton(onClick = { deleteDevice = device }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Entfernen") }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f), state = deviceListScroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ordered, key = { it.address }) { device ->
                        Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(device.name, style = MaterialTheme.typography.titleMedium)
                            Text(DeviceProfile.name(device.deviceType), style = MaterialTheme.typography.bodySmall)
                            Text(device.address + if (device.address == lastAddress) " · zuletzt gewählt" else "")
                            Button(onClick = { if (!navigationMoving) openDevice(BleDevice(device.name, device.address, 0, true)) }) { Text("Öffnen") }
                            Row { TextButton(onClick = { editDevice = device }) { Text("Umbenennen") }; TextButton(onClick = { deleteDevice = device }) { Text("Entfernen") } }
                        }
                        }
                    }
                }
            }
        }
        editDevice?.let { device ->
            var name by remember(device) { mutableStateOf(device.name) }
            AlertDialog(onDismissRequest = { editDevice = null }, title = { Text("Gerät umbenennen") }, text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { val i = saved.indexOfFirst { it.address == device.address }; if(i >= 0) { saved[i] = device.copy(name = name.trim()); persist(); if (selected?.address == device.address) selected = selected?.copy(name = name.trim()) }; editDevice = null }) { Text("Speichern") } }, dismissButton = { TextButton(onClick = { editDevice = null }) { Text("Abbrechen") } })
        }
        deleteDevice?.let { device ->
            AlertDialog(onDismissRequest = { deleteDevice = null }, title = { Text("Gerät entfernen?") }, text = { Text(device.name) }, confirmButton = { TextButton(onClick = { saved.removeAll { it.address == device.address }; if (selected?.address == device.address) leaveDetail(); if(lastAddress == device.address) { lastAddress = null; store.last = null }; persist(); deleteDevice = null }) { Text("Entfernen") } }, dismissButton = { TextButton(onClick = { deleteDevice = null }) { Text("Abbrechen") } })
        }
    }
    @Composable
    private fun ScannerScreen(modifier: Modifier = Modifier) {
        BackHandler { scanner.stop(); scanning = false; scanView = false }
        var showAll by remember { mutableStateOf(false) }
        val visible = devices.values.filter { showAll || it.isNoah }.sortedBy { it.address }
        val compact = compactLandscape()
        Column(modifier.fillMaxSize().padding(if (compact) 8.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp)) {
            if (compact) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { scanner.stop(); scanning = false; scanView = false }) { Text("‹ Meine Geräte") }
                    Column(Modifier.weight(1f)) {
                        Text("Growatt BLE Tools", style = MaterialTheme.typography.titleMedium)
                        Text("Version $appVersion · BLE-Gerätesuche", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { requestScan() }, enabled = !scanning) { Text("Geräte suchen") }
                    Switch(checked = showAll, onCheckedChange = { showAll = it })
                    Text("Alle BLE", style = MaterialTheme.typography.bodySmall)
                }
                if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
            Text("Growatt BLE Tools", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { scanner.stop(); scanning = false; scanView = false }) { Text("‹ Meine Geräte") }
            Text("Version $appVersion · BLE-Gerätesuche", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { requestScan() }, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
                Text("Geräte suchen")
            }
            if (scanning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(status)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = showAll, onCheckedChange = { showAll = it })
                Text("Alle BLE-Geräte anzeigen")
            }
            Text("NOAH: ${devices.values.count { it.isNoah }} · BLE gesamt: ${devices.size}")
            }
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (compact) item(key = "scan-status") { Text("$status · NOAH: ${devices.values.count { it.isNoah }} · BLE gesamt: ${devices.size}", style = MaterialTheme.typography.bodySmall) }
                if (compact) {
                    items(visible.chunked(2), key = { it.first().address }) { pair ->
                        AdaptivePair(first = { ScanDeviceCard(pair[0]) }, second = { pair.getOrNull(1)?.let { ScanDeviceCard(it) } })
                    }
                } else items(visible, key = { it.address }) { device -> ScanDeviceCard(device) }
            }
        }
    }
    @Composable
    private fun ScanDeviceCard(device: BleDevice) {
                    Card(onClick = {
                        if (saved.none { it.address == device.address }) { saved.add(SavedDevice(device.address, device.name)); persist() }
                        scanView = false
                        openDevice(device.copy(name = saved.first { it.address == device.address }.name))
                    }, enabled = device.isNoah, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(device.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                if (saved.any { it.address == device.address }) {
                                    Text("✓ Gespeichert", color = Color(0xFF2E7D32), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            Text(device.address)
                            Text("${device.rssi} dBm · ${if (device.isNoah) "NOAH-Service erkannt" else "Anderes BLE-Gerät"}")
                        }
                    }
    }
    private val pageNames = listOf("Dashboard", "Betriebsparameter", "Timeslots", "Datenlogger", "Kopplungen", "Register", "Geräteliste")

    private fun activatePage(page: Int) {
        if (page != 0) stopLive()
        showDashboard = page == 0; showLimits = page == 1; showSlots = page == 2
        showConfig = page == 3; showAccessories = page == 4; showRegisters = page == 5
        listPage = page == 6
    }

    @Composable
    private fun DevicePager(device: BleDevice, modifier: Modifier = Modifier) {
        val compact = compactLandscape()
        val pages = if (supportedProfile) (0..6).toList() else listOf(0, 5, 6)
        val count = pages.size
        val middle = (Int.MAX_VALUE / 2 / count) * count
        val initial = if (listPage) 6 else if (showLimits) 1 else if (showSlots) 2 else if (showConfig) 3 else if (showAccessories) 4 else if (showRegisters) 5 else 0
        val pager = rememberPagerState(initialPage = middle + pages.indexOf(initial).coerceAtLeast(0)) { Int.MAX_VALUE }
        val scope = rememberCoroutineScope()
        val dashboardScroll = rememberLazyListState()
        val registerScroll = rememberLazyListState()
        val dashboardGrid = rememberLazyStaggeredGridState()
        val registerGrid = rememberLazyStaggeredGridState()
        val limitsScroll = rememberScrollState()
        val slotsScroll = rememberScrollState()
        val configScroll = rememberScrollState()
        val accessoriesScroll = rememberScrollState()
        var menuOpen by remember { mutableStateOf(false) }
        val activePage = pages[pager.settledPage % count]
        val moving = pager.isScrollInProgress
        val locked = busy || moving || expertOpen || showLiveDiagnosis || editDevice != null || deleteDevice != null
        fun navigate(target: Int) {
            if (locked || target !in pages) return
            val current = pager.settledPage
            val forward = (pages.indexOf(target) - current % count + count) % count
            val delta = if (forward > count / 2) forward - count else forward
            scope.launch { pager.animateScrollToPage(current + delta) }
        }
        LaunchedEffect(pager, pages) {
            snapshotFlow { pager.isScrollInProgress to pager.settledPage }.collect { (scrolling, index) ->
                navigationMoving = scrolling
                if (scrolling) timer.removeCallbacks(tick)
                else {
                    val page = pages[index % count]
                    if (page != (if (listPage) 6 else if (showLimits) 1 else if (showSlots) 2 else if (showConfig) 3 else if (showAccessories) 4 else if (showRegisters) 5 else 0)) activatePage(page)
                    if (page == 0) scheduleDashboard()
                }
            }
        }
        BackHandler { if (!locked) { if (activePage == 6) leaveDetail() else navigate(if (activePage == 0) 6 else 0) } }
        val navigationDots: @Composable () -> Unit = {
            Row(Modifier, horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                pages.forEach { page ->
                    val current = page == pages[pager.currentPage % count]
                    Box(Modifier.size(width = 32.dp, height = 28.dp)
                        .semantics { contentDescription = pageNames[page]; this.selected = current }
                        .clickable { navigate(page) }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(if (current) 10.dp else 7.dp).background(
                            if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            CircleShape))
                    }
                }
            }
        }
        Column(modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    TextButton(onClick = { menuOpen = true }) { Text("☰", style = MaterialTheme.typography.headlineSmall) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        pageNames.forEachIndexed { index, name ->
                            DropdownMenuItem(text = { Text(if (activePage == index) "✓ $name" else name) }, enabled = !locked && index in pages && index != activePage, onClick = { menuOpen = false; navigate(index) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Diagnose") }, enabled = !moving && activePage != 6, onClick = { menuOpen = false; showLiveDiagnosis = true })
                    }
                }
                Text(pageNames[activePage], modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (compact) navigationDots()
                if (activePage != 6) Button(enabled = !busy, onClick = { if (locked) return@Button; if (showLimits) startLimits() else if (showAccessories) startAccessory { reloadAccessories() } else if (showSlots) startSlot() else if (showConfig) startConfig() else if (showRegisters || snapshot == null) startFull() else refreshDashboard() }) { Text("Reload") }
            }
            if (!compact) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { navigationDots() }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !busy && !expertOpen && !showLiveDiagnosis && editDevice == null && deleteDevice == null && !menuOpen) { index ->
                val page = pages[index % count]
                val active = index == pager.settledPage && !moving
                if (page == 6) SavedScreen(Modifier.fillMaxSize())
                else DetailScreen(device, page, active, Modifier.fillMaxSize(),
                    dashboardScroll, registerScroll, limitsScroll, slotsScroll, configScroll, accessoriesScroll, dashboardGrid, registerGrid)
            }
        }
    }

    @Composable
    private fun DetailScreen(device: BleDevice, page: Int, active: Boolean, modifier: Modifier,
        dashboardScroll: LazyListState, registerScroll: LazyListState, limitsScroll: ScrollState,
        slotsScroll: ScrollState, configScroll: ScrollState, accessoriesScroll: ScrollState,
        dashboardGrid: LazyStaggeredGridState, registerGrid: LazyStaggeredGridState) {
        val busy = this.busy
        val showDashboard = page == 0
        val showLimits = page == 1
        val showSlots = page == 2
        val showConfig = page == 3
        val showAccessories = page == 4
        val showRegisters = page == 5
        val compact = compactLandscape()
        Column(modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = if (compact) 4.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
            val operation = when {
                fullBusy -> loadMessage
                limitBusy || showLimits -> limitMessage
                accessoryBusy || showAccessories -> accessoryMessage
                slotBusy || showSlots -> slotMessage
                configBusy || showConfig -> configMessage
                dashboardBusy -> dashboardMessage
                showRegisters -> loadMessage
                else -> dashboardMessage.ifEmpty { loadMessage }
            }
            if (compact) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(device.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(DeviceProfile.name(deviceType), style = MaterialTheme.typography.bodySmall)
                    if (showDashboard) Text("Firmware: ${firmware ?: "–"}", style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (connectionStatus == "Getrennt") "BLE lokal freigegeben" else connectionStatus, style = MaterialTheme.typography.bodySmall)
                    Text(operation.ifEmpty { "Bereit" }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                }
            } else {
            Text(device.name, style = MaterialTheme.typography.titleMedium)
            Text(DeviceProfile.name(deviceType), style = MaterialTheme.typography.bodySmall)
            if (showDashboard) Text("Firmware: ${firmware ?: "–"}", style = MaterialTheme.typography.bodySmall)
            Text(if (connectionStatus == "Getrennt") "BLE lokal freigegeben" else connectionStatus, style = MaterialTheme.typography.bodySmall)
                Text(operation.ifEmpty { "Bereit" })
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (active && showLiveDiagnosis) AlertDialog(
                onDismissRequest = { showLiveDiagnosis = false },
                title = { Text("BLE-Diagnose") },
                text = { SelectionContainer { LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(messages.toList()) { Text(it, style = MaterialTheme.typography.bodySmall) }
                } } },
                confirmButton = { TextButton(onClick = {
                    getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Growatt Diagnose", messages.joinToString("\n")))
                }) { Text("Kopieren") } },
                dismissButton = { TextButton(onClick = { showLiveDiagnosis = false }) { Text("Schließen") } }
            )
            if (showLimits) {
                LimitsScreen(limits, busy, deviceType == 72, snapshot?.words?.get(6), { change -> startLimits(change) }, Modifier.weight(1f), limitsScroll)
            } else if (showAccessories) {
                AccessoryScreen(accessoryC, accessoryH, accessoryResults, searchModel, accessoryBusy, "", { searchAccessories(it) }, { mac, access -> pairAccessory(mac, access) }, { entry, model -> deleteAccessory(entry, model) }, Modifier.weight(1f), accessoriesScroll)
            } else if (showSlots) {
                TimeslotScreen(slotNumber, slots[slotNumber], slotBusy, "", { selectSlot(it) }, { startSlot(it) }, Modifier.weight(1f), slotsScroll, systemClock, { viaC31 -> startSlot(sync = true, viaC31 = viaC31) })
            } else if (showConfig) {
                ConfigScreen(Modifier.weight(1f), configScroll)
            } else if (showDashboard) {
                if (!compact) Text("Aktualisieren")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (compact) Text("Aktualisieren", style = MaterialTheme.typography.bodySmall)
                    for (mode in 0..2) FilterChip(selected = if (!liveRunning) mode == 0 else mode == if (intermittent) 1 else 2, enabled = !busy && supportedProfile, onClick = {
                        if (!active || navigationMoving) return@FilterChip
                        stopLive(); if (mode != 0) { intermittent = mode == 1; interval = 10; liveRunning = true; refreshDashboard() }
                    }, modifier = if (compact) Modifier else Modifier.height(60.dp), label = {
                        if (mode == 2 && compact) Text("10 Sek. · BLE dauerhaft")
                        else if (mode == 2) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("10 Sek.")
                            Text("BLE Dauerverbindung", style = MaterialTheme.typography.labelSmall)
                        } else Text(if (mode == 0) "Aus" else "10 Sek.")
                    })
                }
                if (deviceType == 72) {
                    NexaDashboard(snapshot, lastDuration, dashboardBusy, interval, {}, {}, liveRunning, Modifier.weight(1f).fillMaxWidth(), dashboardScroll, dashboardGrid)
                } else if (deviceType == 61) {
                    Dashboard(snapshot, lastDuration, dashboardBusy, interval, {}, {}, liveRunning, Modifier.weight(1f).fillMaxWidth(), dashboardScroll, dashboardGrid)
                } else {
                    Text("Kein Dashboard für ${DeviceProfile.name(deviceType)}")
                }
            } else if (showRegisters) {
                if (active && expertOpen) RawRegisterDialog(expertBusy, expertResult, expertMessage, { request -> startExpert(request) }, { request, data -> startExpert(request, data) }, { expertOpen = false; expertResult = null; expertMessage = "" })
                val registerActions: @Composable () -> Unit = {
                OutlinedButton(enabled = !busy, onClick = { if (active && !navigationMoving) expertOpen = true }) { Text("Freier Registerzugriff") }
                Text("Letzte Abfrage: ${registerLastRead ?: "–"}")
                OutlinedButton(enabled = registerRows.isNotEmpty(), onClick = {
                    getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Growatt Register", device.name + "\n" + device.address + "\n" + registerRows.joinToString("\n\n")))
                }) { Text("Registerwerte kopieren") }
                }
                if (compact) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { registerActions() }
                else registerActions()
                val definitions = registerReader?.entries.orEmpty()
                val infoProfile = DeviceProfile.suffix(deviceType)
                val registerInfo = remember(infoProfile) { loadRegisterInfo(this@MainActivity, infoProfile) }
                // Keep original entry indices for block refresh and stable list keys.
                val segments = remember(definitions) {
                    val result = mutableListOf<List<Int>>()
                    val current = mutableListOf<Int>()
                    fun flush() {
                        if (current.isNotEmpty()) { result.add(current.toList()); current.clear() }
                    }
                    definitions.forEachIndexed { index, entry ->
                        val label = entry.label
                        when {
                            entry.ids.isNotEmpty() -> current.add(index)
                            label.contains(Regex("F[0-9]+:Aktualisieren", RegexOption.IGNORE_CASE)) -> {
                                if (current.any { definitions[it].ids.isNotEmpty() }) flush()
                                current.add(index)
                            }
                            label == "SEITENUMBRUCH" || label == "LEER" || label.all { it == '-' } -> {
                                if (current.any { definitions[it].ids.isNotEmpty() }) flush()
                            }
                            else -> { flush(); current.add(index) }
                        }
                    }
                    flush()
                    result.toList()
                }
                val segmentCard: @Composable (List<Int>) -> Unit = { segment ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                segment.forEach { index ->
                                    val entry = definitions[index]
                                    val row = registerRows.getOrNull(index)
                                    if (entry.ids.isNotEmpty()) {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                val lines = row?.lines().orEmpty()
                                                RegisterInfoHeading(lines.firstOrNull() ?: "${entry.type}:${entry.address}  ${entry.label}", registerInfoFor(entry, registerInfo))
                                                val value = lines.getOrNull(1) ?: "— Nicht gelesen"
                                                val devices = if (entry.type == "C" && entry.ids == listOf(122)) parseAccessories(value) else null
                                                if (devices != null) {
                                                    if (devices.isEmpty()) Text("Keine WLAN-Geräte", style = MaterialTheme.typography.titleMedium)
                                                    devices.sortedBy { it.number.toIntOrNull() ?: Int.MAX_VALUE }.forEach { e ->
                                                        Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                                            Column(Modifier.padding(8.dp)) {
                                                                Text("DEV:${e.number}-${e.mode}-${e.state} · ${when(e.state) { "0" -> "Ungekoppelt"; "3" -> "Gekoppelt"; "5" -> "Gelöscht"; else -> "Status ${e.state}" }}", style = MaterialTheme.typography.titleMedium)
                                                                val n = e.name.toLongOrNull()
                                                                val name = if (e.mode == "7" && n != null && n in 1L..0xffffffffffffL) (5 downTo 0).joinToString(":") { "%02X".format((n shr (it * 8)) and 255) } else e.name
                                                                if (name.isNotBlank()) Text(name)
                                                                if (e.ip.isNotBlank()) Text("IP: ${e.ip}")
                                                            }
                                                        }
                                                    }
                                                } else Text(value, style = MaterialTheme.typography.titleMedium)
                                                lines.drop(2).filter { it.startsWith("HEX:") }.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                            }
                                        }
                                    } else if (entry.label.contains(Regex("F[0-9]+:Aktualisieren", RegexOption.IGNORE_CASE))) {
                                        OutlinedButton(enabled = !busy, onClick = { if (active && !navigationMoving) startFull(index) }) { Text("Aktualisieren") }
                                    } else {
                                        Text(entry.label.substringBefore("[Enter:").trim(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                }
                if (compact) {
                    LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Fixed(2), modifier = Modifier.weight(1f).fillMaxWidth(), state = registerGrid, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalItemSpacing = 12.dp) {
                        items(segments, key = { it.first() }) { segment -> segmentCard(segment) }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = registerScroll, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(segments, key = { it.first() }) { segment -> segmentCard(segment) }
                    }
                }
            } else {
            AdaptivePair(first = {
Text("GATT-Diagnose", style = MaterialTheme.typography.titleMedium)
            Text("Authentifizierung und lesende Geräteabfrage.")
            }, second = {
OutlinedButton(onClick = {
                val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Growatt Diagnose", messages.joinToString("\n")))
            }) { Text("Diagnose kopieren") }
            })
        SelectionContainer(modifier = Modifier.weight(1f)) {
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(messages) { message -> Text(message, style = MaterialTheme.typography.bodySmall) }
                }
            }
            }
        }
    }

    @Composable
    private fun ConfigStatus(label: String, ok: Boolean) {
        if (ok) {
            Surface(color = Color(0xFFD8F3DC), contentColor = Color(0xFF14532D), shape = RoundedCornerShape(8.dp)) {
                Text(label, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
            }
        } else {
            Text(label)
        }
    }

    @Composable
    private fun ConfigScreen(modifier: Modifier, scrollState: ScrollState) {
        var edit by remember { mutableStateOf(0) }
        var first by remember { mutableStateOf("") }
        var second by remember { mutableStateOf("") }
        var visible by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf<Map<Int,String>?>(null) }
        var restartConfirm by remember { mutableStateOf(false) }
        var credentialMenu by remember { mutableStateOf(false) }
        var credentialEdit by remember { mutableStateOf(false) }
        var credentialDelete by remember { mutableStateOf(false) }
        var draft by remember { mutableStateOf(Credentials()) }
        var credentialVisible by remember { mutableStateOf(false) }
        val available = !busy
        Column(modifier.verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("WLAN und MQTT", style = MaterialTheme.typography.titleLarge)

            Text("Letzte Abfrage: ${configLastRead ?: "–"}")
            AdaptivePair(first = {
Text("WLAN", style = MaterialTheme.typography.titleMedium)
            ConfigField(actual[0x38] ?: "Nicht gelesen", available) { first = actual[0x38].orEmpty(); second = ""; visible = false; edit = 1 }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ConfigStatus("WLAN-Status: ${actual[0x37] ?: "–"}", actual[0x37]?.trim()?.toIntOrNull() == 0)
                val rssi = actual[0x4c]?.trim(' ', '\r', '\n', '\t', '\u0000')?.toIntOrNull()
                Text("Signalstärke: ${rssi?.let { "$it dBm" } ?: "– dBm"}")
            }
            }, second = {
Text("MQTT", style = MaterialTheme.typography.titleMedium)
            ConfigField("${actual[0x11] ?: "–"}:${actual[0x12] ?: "–"}", available) { first = actual[0x11].orEmpty(); second = actual[0x12].orEmpty(); edit = 2 }
            ConfigStatus("Aktiver Server: ${actual[0x13] ?: "–"} · Status: ${actual[0x3c] ?: "–"}", actual[0x3c]?.trim()?.toIntOrNull() == 16)
            })
        AdaptivePair(first = {
Button(enabled = available, onClick = { credentialMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Zugangsdaten")
                    Text("WLAN + MQTT", style = MaterialTheme.typography.labelMedium)
                }
            }
            }, second = {
OutlinedButton(enabled = available, onClick = { restartConfirm = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Datenlogger neu starten")
            }})
        
        }
        if (restartConfirm) {
            AlertDialog(onDismissRequest = { restartConfirm = false }, title = { Text("Datenlogger neu starten?") }, text = { Text("Ziel: ${selected?.name}. BLE, WLAN und MQTT können vorübergehend unterbrochen werden. Der Neustart selbst kann nicht direkt bestätigt werden.") }, confirmButton = { TextButton(enabled = available, onClick = { restartConfirm = false; startConfig(mapOf(0x20 to "1")) }) { Text("Neu starten") } }, dismissButton = { TextButton(onClick = { restartConfirm = false }) { Text("Abbrechen") } })
        }
        if (credentialMenu) {
            AlertDialog(onDismissRequest = { credentialMenu = false }, title = { Text("Zugangsdaten") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (credentials == null) "Keine Sollwerte vorhanden" else "Sollwerte verfügbar · Passwort verborgen")
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { credentialMenu = false; credentialFile.launch(arrayOf("*/*")) }) { Text("Importieren") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { draft = credentials ?: Credentials(); credentialVisible = false; credentialMenu = false; credentialEdit = true }) { Text("Editieren") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { credentialMenu = false; credentialDelete = true }) { Text("Löschen") }
                }
            }, confirmButton = { TextButton(onClick = { credentialMenu = false }) { Text("Schließen") } })
        }
        if (credentialDelete) {
            AlertDialog(onDismissRequest = { credentialDelete = false }, title = { Text("Zugangsdaten löschen?") }, text = { Text("Lokale Sollwerte werden gelöscht. Die Einstellungen des NOAH bleiben unverändert.") }, confirmButton = { TextButton(onClick = { try { vault.clear(); credentials = null; configMessage = "Zugangsdaten gelöscht." } catch (_: Exception) { configMessage = "Löschen fehlgeschlagen." }; credentialDelete = false }) { Text("Löschen") } }, dismissButton = { TextButton(onClick = { credentialDelete = false }) { Text("Abbrechen") } })
        }
        if (credentialEdit) {
            val valid = (draft.ssid.isNotBlank() || draft.host.isNotBlank()) && draft.ssid.toByteArray().size <= 32 && draft.password.toByteArray().size <= 63 && draft.host.toByteArray().size <= 253 && (draft.host.isBlank() && draft.port.isBlank() || draft.host.isNotBlank() && (draft.port.toIntOrNull() ?: 0) in 1..65535)
            AlertDialog(onDismissRequest = { credentialEdit = false; draft = Credentials() }, title = { Text("Zugangsdaten editieren") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Lokale Sollwerte · keine Übertragung an den NOAH")
                    OutlinedTextField(draft.ssid, { draft = draft.copy(ssid = it) }, label = { Text("WLAN-SSID") }, singleLine = true)
                    OutlinedTextField(draft.password, { draft = draft.copy(password = it) }, label = { Text("WLAN-Passwort") }, singleLine = true, visualTransformation = if (credentialVisible) VisualTransformation.None else PasswordVisualTransformation())
                    TextButton(onClick = { credentialVisible = !credentialVisible }) { Text(if (credentialVisible) "Verbergen" else "Anzeigen") }
                    OutlinedTextField(draft.host, { draft = draft.copy(host = it) }, label = { Text("MQTT-Server") }, singleLine = true)
                    OutlinedTextField(draft.port, { draft = draft.copy(port = it) }, label = { Text("MQTT-Port") }, singleLine = true)
                }
            }, confirmButton = { TextButton(enabled = valid, onClick = { try { vault.save(draft); credentials = draft; configMessage = "Zugangsdaten gespeichert."; credentialEdit = false; draft = Credentials() } catch (_: Exception) { configMessage = "Speichern fehlgeschlagen."; credentialEdit = false; draft = Credentials() } }) { Text("Speichern") } }, dismissButton = { TextButton(onClick = { credentialEdit = false; draft = Credentials() }) { Text("Abbrechen") } })
        }
        imported?.let { value ->
            AlertDialog(onDismissRequest = { imported = null }, title = { Text("Credentials übernehmen?") }, text = { Text("Nur für diese Sitzung verwenden oder verschlüsselt auf dem Gerät speichern. Keine Übertragung an den NOAH.") }, confirmButton = { TextButton(onClick = { try { vault.save(value); credentials = value; configMessage = "Credentials gespeichert." } catch (_: Exception) { configMessage = "Speichern fehlgeschlagen." }; imported = null }) { Text("Speichern") } }, dismissButton = { TextButton(onClick = { credentials = value; imported = null }) { Text("Nur Sitzung") } })
        }
        if (edit != 0) {
            val wifi = edit == 1
            val valid = first.isNotBlank() && if (wifi) first.toByteArray().size <= 32 && second.toByteArray().size <= 63 else (second.toIntOrNull() ?: 0) in 1..65535 && first.toByteArray().size <= 253
            AlertDialog(onDismissRequest = { edit = 0; second = "" }, title = { Text(if (wifi) "WLAN bearbeiten" else "MQTT bearbeiten") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(first, { first = it }, label = { Text(if (wifi) "SSID" else "Server") }, singleLine = true)
                    OutlinedTextField(second, { second = it }, label = { Text(if (wifi) "Passwort" else "Port") }, singleLine = true, visualTransformation = if (wifi && !visible) PasswordVisualTransformation() else VisualTransformation.None)
                    if (wifi) TextButton(onClick = { visible = !visible }) { Text(if (visible) "Verbergen" else "Anzeigen") }
                    TextButton(enabled = credentials != null, onClick = { credentials?.let { first = if (wifi) it.ssid else it.host; second = if (wifi) it.password else it.port } }) { Text("Sollwerte übernehmen") }
                    if (wifi) Text("SSID und Passwort werden gemeinsam übertragen. Leeres Passwort nur für offenes WLAN.")
                }
            }, confirmButton = { TextButton(enabled = valid && available, onClick = {
                confirm = if (wifi) mapOf(0x38 to first,0x39 to second) else mapOf(0x11 to first,0x12 to second).filter { actual[it.key] != it.value }
                edit = 0; second = ""
            }) { Text("Weiter") } }, dismissButton = { TextButton(onClick = { edit = 0; second = "" }) { Text("Abbrechen") } })
        }
        confirm?.let { values -> AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Datenlogger schreiben?") }, text = { Text("Ziel: ${selected?.name}. Die Netzwerkverbindung kann unterbrochen werden. ${values.size} Parameter übertragen?") }, confirmButton = { TextButton(enabled = available && values.isNotEmpty(), onClick = { confirm = null; startConfig(values) }) { Text("Schreiben") } }, dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } }) }
    }

    @Composable
    private fun ConfigField(value: String, enabled: Boolean, action: () -> Unit) {
        Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), contentPadding = PaddingValues(0.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, Modifier.weight(1f)); Text("›")
            }
        }
    }
}
