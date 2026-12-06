package io.github.nixo2.growattbletools.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.UUID

@SuppressLint("MissingPermission")
class BleConnection(context: Context, private val status: (String) -> Unit, private val log: (String) -> Unit) {
    private val context = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private val receiver = GrowattProtocol.Receiver()
    private var registerCallback: ((GrowattProtocol.Reply) -> Unit)? = null
    private var restartCallback: (() -> Unit)? = null
    internal fun restartDatalogger(done: () -> Unit) {
        check(ready && expected == 0) { "Nicht bereit" }
        val g = gatt ?: error("Nicht verbunden")
        restartCallback = done
        send(g, GrowattProtocol.set(mapOf(0x20 to "1")), 0x18)
    }
    private var privateSession = false
    fun redactConfiguration() { privateSession = true }
    internal var deviceSerial: String? = null
        private set
    private var ready = false
    internal fun readRegister(frame: ByteArray, func: Int, done: (GrowattProtocol.Reply) -> Unit) {
        check(ready && expected == 0) { "Nicht bereit" }
        val g = gatt ?: error("Nicht verbunden")
        if (func == 0x19 || func == 0x18) privateSession = true
        registerCallback = done
        try { send(g, frame, func) } catch (e: Exception) { fail(e.message ?: "Lesefehler") }
    }
    private var expected = 0
    private var writeDone = false
    private var reply: GrowattProtocol.Reply? = null
    private var mtuSize = 23
    private var timeout: Runnable? = null
    private val serviceId = UUID.fromString("000000ff-0000-1000-8000-00805f9b34fb")
    private val charId = UUID.fromString("0000ff01-0000-1000-8000-00805f9b34fb")
    private val cccdId = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private fun cancelTimeout() { timeout?.let { handler.removeCallbacks(it) }; timeout = null }
    private fun armTimeout() {
        cancelTimeout()
        timeout = Runnable { fail("Zeitüberschreitung beim Verbindungsaufbau.") }.also { handler.postDelayed(it, 20000) }
    }
    private fun fail(message: String) { log(message); close(); status(message) }
    private fun dispatch(g: BluetoothGatt, action: () -> Unit) {
        handler.post { if (gatt === g) try { action() } catch (e: Exception) { fail(e.message ?: "BLE-Fehler") } }
    }
    fun connect(address: String) {
        close()
        try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: error("Kein Bluetooth-Adapter")
            check(adapter.isEnabled) { "Bluetooth ist ausgeschaltet." }
            status("Verbinde …")
            log("Verbindungsaufbau: $address")
            gatt = adapter.getRemoteDevice(address).connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            check(gatt != null) { "connectGatt fehlgeschlagen" }
            armTimeout()
        } catch (e: Exception) { fail(e.message ?: "Verbindung fehlgeschlagen") }
    }
    fun close() {
        cancelTimeout()
        deviceSerial = null
        ready = false; restartCallback = null; registerCallback = null; receiver.clear(); expected = 0; reply = null; writeDone = false; mtuSize = 23
        val old = gatt
        gatt = null
        if (old != null) {
            try { old.disconnect() } catch (_: Exception) {}
            try { old.close() } catch (_: Exception) {}
        }
        privateSession = false
        status("Getrennt")
    }
    private fun discover(g: BluetoothGatt) {
        status("GATT-Dienste werden gesucht …")
        check(g.discoverServices()) { "Service-Suche konnte nicht gestartet werden" }
    }
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, code: Int, state: Int) = dispatch(g) {
            log("Verbindungsstatus: $state, GATT-Code: $code")
            if (code != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                fail("Verbindung beendet (GATT $code)")
            } else if (state == BluetoothProfile.STATE_CONNECTED) {
                status("Verbunden – MTU-Anfrage …")
                if (!g.requestMtu(247)) { log("MTU-Anfrage nicht gestartet"); discover(g) }
            }
        }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, code: Int) = dispatch(g) {
            log("MTU: $mtu (GATT $code)")
            if (code == BluetoothGatt.GATT_SUCCESS) mtuSize = mtu
            discover(g)
        }
        override fun onServicesDiscovered(g: BluetoothGatt, code: Int) = dispatch(g) {
            check(code == BluetoothGatt.GATT_SUCCESS) { "Service-Suche fehlgeschlagen: $code" }
            for (s in g.services) {
                log("Service: ${s.uuid}")
                for (c in s.characteristics) log("  Characteristic: ${c.uuid} (0x${c.properties.toString(16)})")
            }
            val c = g.getService(serviceId)?.getCharacteristic(charId) ?: error("Growatt-Characteristic FF01 fehlt")
            val descriptor = c.getDescriptor(cccdId) ?: error("CCCD fehlt")
            val value = when {
                c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                else -> error("FF01 unterstützt keine Notifications/Indications")
            }
            check(g.setCharacteristicNotification(c, true)) { "Lokale Notification-Aktivierung fehlgeschlagen" }
            status("Aktiviere Notifications …")
            @Suppress("DEPRECATION")
            val started = if (android.os.Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else { descriptor.value = value; g.writeDescriptor(descriptor) }
            check(started) { "CCCD-Schreibvorgang konnte nicht gestartet werden" }
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, code: Int) = dispatch(g) {
            if (d.uuid == cccdId) {
                check(code == BluetoothGatt.GATT_SUCCESS) { "CCCD-Fehler: $code" }
                cancelTimeout()
                status("Verbunden – Notifications aktiv")
                log("FF01 Notifications/Indications aktiviert")
                send(g, GrowattProtocol.auth(), 0x18)
            }
        }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, code: Int) = dispatch(g) {
            if (c.uuid == charId && expected != 0) {
                check(code == BluetoothGatt.GATT_SUCCESS) { "GATT-Schreibfehler: $code" }
                writeDone = true
                val restart = restartCallback
                if (restart != null) {
                    restartCallback = null; cancelTimeout(); expected = 0; reply = null
                    log("Datenlogger-Neustart: GATT-Schreibvorgang bestätigt")
                    restart()
                } else advance(g)
            }
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            receive(g, c.uuid, value.copyOf())
        }
        @Deprecated("Legacy callback for Android 12")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val value = c.value?.copyOf() ?: return
            receive(g, c.uuid, value)
        }
    }
    private fun send(g: BluetoothGatt, frame: ByteArray, func: Int) {
        val c = g.getService(serviceId)?.getCharacteristic(charId) ?: error("FF01 fehlt")
        check(frame.size <= mtuSize - 3) { "MTU zu klein für Growatt-Anfrage: $mtuSize" }
        expected = func; writeDone = false; reply = null
        status(if (restartCallback != null) "Verbunden – Neustartbefehl …" else if (func == 0x18 && registerCallback == null) "Verbunden – Authentifizierung …" else "Verbunden – Geräteabfrage …")
        log(if (privateSession) "TX Konfiguration (Inhalt ausgeblendet)" else "TX (${frame.size} Bytes): ${GrowattProtocol.hex(frame)}")
        @Suppress("DEPRECATION")
        val started = if (android.os.Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, frame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else { c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; c.value = frame; g.writeCharacteristic(c) }
        check(started) { "FF01-Schreibvorgang konnte nicht gestartet werden" }
        cancelTimeout()
        timeout = Runnable { fail("Zeitüberschreitung bei Growatt-Anfrage.") }.also { handler.postDelayed(it, 10000) }
    }
    private fun advance(g: BluetoothGatt) {
        val r = reply ?: return
        if (!writeDone) return
        cancelTimeout(); expected = 0; reply = null
        val cb = registerCallback
        if (cb != null) {
            registerCallback = null
            status("Verbunden – Authentifiziert")
            cb(r)
            return
        }
        check(r.status == 0) { "Growatt-Status: ${r.status}" }
        if (r.func == 0x18) {
            log("Authentifizierung erfolgreich (Status 0)")
            send(g, GrowattProtocol.query(), 0x19)
        } else {
            log("Geräteabfrage erfolgreich (Status 0)")
            for ((id, name) in GrowattProtocol.names) {
                val value = r.values[id]
                log("$name: ${value?.toString(Charsets.UTF_8) ?: "Nicht geliefert"}")
            }
            deviceSerial = r.values[8]?.toString(Charsets.US_ASCII)?.trim(' ', '\u0000', '\r', '\n', '\t')
            ready = true
            status("Verbunden – Authentifiziert")
        }
    }
    private fun receive(g: BluetoothGatt, uuid: UUID, value: ByteArray) = dispatch(g) {
        if (privateSession) log("RX Konfiguration (Inhalt ausgeblendet)") else log("RX ${uuid.toString().substring(4,8)} (${value.size} Bytes): ${value.joinToString(" ") { "%02X".format(it.toInt() and 255) }}")
        if (uuid == charId) for (frame in receiver.feed(value)) {
            val r = GrowattProtocol.parse(frame)
            if (restartCallback != null) { log("Antwort während Neustart: Status ${r.status}") }
            else if (r.func == expected && expected != 0) { reply = r; advance(g) }
            else log("Unerwartete Growatt-Antwort: ${r.func}")
        }
    }
}
