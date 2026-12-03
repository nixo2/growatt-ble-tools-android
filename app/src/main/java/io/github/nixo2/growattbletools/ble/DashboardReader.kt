package io.github.nixo2.growattbletools.ble

internal class DashboardReader(private val connection: BleConnection, private val deviceType: Int? = null) {
    data class Snapshot(val words: Map<Int,Int>, val config: Map<Int,String>, val time: Long, val holding: Map<Int,Int> = emptyMap())
    fun read(keepGoing: () -> Boolean, done: (Snapshot?) -> Unit) {
        val words = mutableMapOf<Int,Int>()
        val starts = ArrayDeque(if (deviceType == 72) listOf(0,16,32,48,64,80,96,108) else listOf(0,16,32,48,64,80,96))
        val holding = mutableMapOf<Int,Int>()
        var meterRead = false
        fun next() {
            if (!keepGoing()) { done(null); return }
            val start = starts.removeFirstOrNull()
            if (start == null) {
                if (deviceType == 72 && !meterRead && words[6] == 1) {
                    meterRead = true
                    connection.readRegister(GrowattProtocol.modbus(3,311,1),0x17) { r ->
                        try { holding[311] = GrowattProtocol.words(r.data,3,1).first() } catch (_: Exception) { }
                        next()
                    }
                    return
                }
                connection.readRegister(GrowattProtocol.query(listOf(55,60)),0x19) { r ->
                    val config = if (r.status == 0) r.values.mapValues { it.value.toString(Charsets.UTF_8).trim('\u0000') } else emptyMap()
                    done(if (keepGoing()) Snapshot(words.toMap(),config,System.currentTimeMillis(),holding.toMap()) else null)
                }
                return
            }
            connection.readRegister(GrowattProtocol.modbus(4,start,16),0x17) { r ->
                try { GrowattProtocol.words(r.data,4,16).forEachIndexed { i,v -> words[start+i]=v } } catch (_: Exception) { /* Missing block remains unavailable. */ }
                next()
            }
        }
        next()
    }
}
