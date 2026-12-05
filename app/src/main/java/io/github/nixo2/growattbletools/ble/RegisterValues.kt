package io.github.nixo2.growattbletools.ble

internal fun unsigned32(high: Int, low: Int): Long =
    ((high.toLong() and 0xFFFFL) shl 16) or (low.toLong() and 0xFFFFL)


internal fun decodeDateTime(words: List<Int>): java.time.LocalDateTime {
    require(words.size == 6 && words[0] in 0..99) { "DATETIME benötigt sechs Register (YY MM DD HH MM SS)" }
    return java.time.LocalDateTime.of(2000 + words[0], words[1], words[2], words[3], words[4], words[5])
}
internal val deviceTimeFormat = java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm:ss", java.util.Locale.ROOT)
internal data class ClockSample(val device: java.time.LocalDateTime, val phone: java.time.LocalDateTime) {
    val offsetSeconds: Long get() = java.time.Duration.between(phone, device).seconds
}
