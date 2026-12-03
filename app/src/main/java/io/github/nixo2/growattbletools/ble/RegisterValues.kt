package io.github.nixo2.growattbletools.ble

internal fun unsigned32(high: Int, low: Int): Long =
    ((high.toLong() and 0xFFFFL) shl 16) or (low.toLong() and 0xFFFFL)
