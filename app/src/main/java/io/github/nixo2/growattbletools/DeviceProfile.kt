package io.github.nixo2.growattbletools

internal object DeviceProfile {
    fun name(code: Int?): String = when (code) {
        null -> "Gerätetyp noch nicht ermittelt"
        61 -> "Growatt NOAH 2000"
        72 -> "Growatt NEXA 2000"
        73 -> "Growatt AURA/NODE 5000"
        83 -> "Growatt VETA 2200"
        else -> "Unbekannter Gerätetyp ($code)"
    }
    fun suffix(code: Int?): String? = when (code) {
        61 -> "noah"
        72 -> "nexa"
        else -> null
    }
}
