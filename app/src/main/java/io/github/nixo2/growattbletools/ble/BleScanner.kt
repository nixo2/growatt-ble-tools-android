package io.github.nixo2.growattbletools.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid

data class BleDevice(val name: String, val address: String, val rssi: Int, val isNoah: Boolean)

class BleScanner(context: Context) {
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private var timeout: Runnable? = null
    private val service = ParcelUuid.fromString("000000ff-0000-1000-8000-00805f9b34fb")

    @SuppressLint("MissingPermission")
    fun start(onDevice: (BleDevice) -> Unit, onFinished: (String?) -> Unit) {
        stop()
        try {
            val adapter = manager?.adapter ?: error("Kein Bluetooth-Adapter vorhanden.")
            check(adapter.isEnabled) { "Bitte Bluetooth einschalten." }
            val active = adapter.bluetoothLeScanner ?: error("BLE-Scanner nicht verfügbar.")
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handler.post {
                        if (callback !== this) return@post
                        val record = result.scanRecord
                        onDevice(BleDevice(record?.deviceName ?: "Unbekannt", result.device.address,
                            result.rssi, record?.serviceUuids?.contains(service) == true))
                    }
                }
                override fun onScanFailed(errorCode: Int) {
                    handler.post {
                        if (callback !== this) return@post
                        stop()
                        onFinished("BLE-Scan fehlgeschlagen (Code $errorCode).")
                    }
                }
            }
            scanner = active
            callback = cb
            active.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            val end = Runnable { stop(); onFinished(null) }
            timeout = end
            handler.postDelayed(end, 8000L)
        } catch (e: Exception) {
            stop()
            onFinished(e.message ?: "BLE-Scan fehlgeschlagen.")
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        val cb = callback
        callback = null
        if (cb != null) {
            try { scanner?.stopScan(cb) } catch (_: SecurityException) { } catch (_: IllegalStateException) { }
        }
        scanner = null
    }
}
