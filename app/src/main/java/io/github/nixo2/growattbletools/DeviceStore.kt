package io.github.nixo2.growattbletools

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal data class SavedDevice(val address: String, val name: String, val deviceType: Int? = null)
internal class DeviceStore(context: Context) {
    private val prefs = context.getSharedPreferences("noah_devices", Context.MODE_PRIVATE)
    fun decode(text: String): List<SavedDevice> {
        val array = JSONArray(text.trim().removePrefix("\uFEFF"))
        return (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val address = item.getString("address").trim().uppercase(Locale.ROOT)
            require(Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}").matches(address)) { "Ungültige MAC-Adresse: $address" }
            val name = item.getString("name").trim()
            require(name.isNotEmpty()) { "Gerätename fehlt" }
            SavedDevice(address, name, item.optString("device_type").toIntOrNull()?.takeIf { it > 0 })
        }.distinctBy { it.address }
    }
    fun encode(devices: List<SavedDevice>): String = JSONArray().apply {
        devices.forEach { put(JSONObject().put("address", it.address).put("name", it.name).apply { it.deviceType?.let { code -> put("device_type", code) } }) }
    }.toString(2)
    fun load() = decode(prefs.getString("devices", "[]") ?: "[]")
    fun save(devices: List<SavedDevice>) { prefs.edit().putString("devices", encode(devices)).apply() }
    var last: String?
        get() = prefs.getString("last", null)
        set(value) { prefs.edit().putString("last", value).apply() }
}
