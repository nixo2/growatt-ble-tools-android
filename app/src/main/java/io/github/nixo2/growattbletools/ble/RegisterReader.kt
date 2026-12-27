package io.github.nixo2.growattbletools.ble

import android.content.Context
import java.math.BigDecimal

internal class RegisterReader(context: Context, private val connection: BleConnection, private val profile: String) {
    data class Entry(val address: String, val label: String, val factor: String, val unit: String, val type: String, val ids: List<Int>)
    private val info = context.assets.open("register_info_${profile}.txt").bufferedReader().use { it.readText() }
    val entries = context.assets.open("registers_${profile}.txt").bufferedReader().useLines { lines ->
        lines.map { it.trim().removePrefix("\uFEFF") }.takeWhile { !it.matches(Regex("\\[F[1-8]\\]", RegexOption.IGNORE_CASE)) }.filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("Register|") }.map { line ->
            if (line.startsWith("**")) Entry("",line.trim('*'),"","","",emptyList()) else {
                val c = line.split('|').map { it.trim() }
                val ids = c[0].split(',').flatMap { part ->
                    val t = part.trim()
                    when { "->" in t -> t.split("->").map { it.trim().toInt() }.let { (a,n) -> (a until a+n).toList() }; "-" in t -> t.split('-').map { it.trim().toInt() }.let { (a,z) -> (a..z).toList() }; else -> listOf(t.toInt()) }
                }
                Entry(c[0],c[1],c[2],c[3],c.getOrElse(4){"I"},ids)
            }
        }.toList()
    }
    var clockSample: ClockSample? = null
        private set
    private val words = mutableMapOf<Pair<String,Int>,Int>()
    private val config = mutableMapOf<Int,ByteArray>()
    private data class Task(val type: String,val start:Int,val count:Int)
    fun readAll(update: (List<String>) -> Unit, finished: () -> Unit) = readBlock(null, update, finished)
    fun block(marker: Int): List<Entry> = entries.drop(marker + 1).takeWhile { it.ids.isNotEmpty() }
    fun readBlock(marker: Int?, update: (List<String>) -> Unit, finished: () -> Unit) {
        val selected = if (marker == null) entries else block(marker)
        if (marker == null) { words.clear(); config.clear(); clockSample = null }
        val wanted = mutableMapOf("I" to sortedSetOf<Int>(),"H" to sortedSetOf<Int>())
        val cs = linkedSetOf<Int>()
        for(e in selected) when(e.type) {
            "I","H" -> wanted.getValue(e.type).addAll(e.ids)
            "C" -> cs.addAll(e.ids)
            "I,C","H,C" -> { wanted.getValue(e.type.take(1)).addAll(e.ids.dropLast(1)); cs.add(e.ids.last()) }
        }
        if (marker != null) {
            wanted.forEach { (type, ids) -> ids.forEach { words.remove(type to it) } }
            cs.forEach { config.remove(it) }
        }
        if (wanted.getValue("H").any { it in 45..50 }) clockSample = null
        val tasks = ArrayDeque<Task>()
        for(start in listOf(0,16,32,48,64,80,96,108)) if(wanted.getValue("I").any { it in start until start+16 }) tasks.add(Task("I",start,16))
        for(type in listOf("I","H")) {
            val ids = wanted.getValue(type).filter { type != "I" || it > 123 }
            var i=0
            while(i<ids.size) { val start=ids[i++]; var end=start; while(i<ids.size && ids[i]-end<=3 && ids[i]-start<16) end=ids[i++]; tasks.add(Task(type,start,end-start+1)) }
        }
        if (marker == null) cs.addAll(listOf(0x13,0x38))
        cs.filter(GrowattProtocol::canReadConfig).forEach { tasks.add(Task("C",it,1)) }
        fun next() {
            update(render())
            val t=tasks.removeFirstOrNull() ?: run { finished(); return }
            val kind=if(t.type=="I") 4 else 3
            connection.readRegister(if(t.type=="C") GrowattProtocol.query(listOf(t.start)) else GrowattProtocol.modbus(kind,t.start,t.count),if(t.type=="C") 0x19 else 0x17) { r ->
                if(t.type=="C") { if(r.status==0) r.values[t.start]?.let { config[t.start]=it } }
                else try { GrowattProtocol.words(r.data,kind,t.count).forEachIndexed { i,v -> words[t.type to t.start+i]=v }; if (t.type == "H" && t.start <= 45 && t.start+t.count > 50) clockSample = runCatching { ClockSample(decodeDateTime((45..50).map { words.getValue("H" to it) }), java.time.LocalDateTime.now()) }.getOrNull() } catch(_:Exception) {
                    if(t.count>1) wanted.getValue(t.type).filter { it in t.start until t.start+t.count && (t.type to it) !in words }.reversed().forEach { tasks.addFirst(Task(t.type,it,1)) }
                }
                next()
            }
        }
        next()
    }
    fun accessoryConfig(): Map<Int,String> = config.filterKeys { it in listOf(102,122,123,143) }.mapValues { it.value.toString(Charsets.US_ASCII).trim(' ', '\r', '\n', '\t', '\u0000') }
    fun accessoryHolding(): Map<Int,Int> = words.filterKeys { it.first == "H" && it.second in listOf(310,311,313) }.mapKeys { it.key.second }
    fun limits(): Map<Int,Int> {
        val ids = if (profile == "nexa") listOf(250,251,304,305,322,323,324,325,326,327) else listOf(250,251,252)
        val result = words.filterKeys { it.first == "H" && it.second in ids }.mapKeys { it.key.second }.toMutableMap()
        if (profile == "nexa") words["I" to 18]?.let { result[18] = it }
        return result
    }
    fun updateParameters(ids: List<Int>, values: Map<Int,Int>, updateOffGrid: Boolean, offGrid: Int?): List<String> {
        ids.forEach { words.remove("H" to it) }
        values.forEach { (id,value) -> words["H" to id] = value }
        if (updateOffGrid) { words.remove("I" to 18); offGrid?.let { words["I" to 18] = it } }
        return render()
    }
    fun updateSystemClock(sample: ClockSample?): List<String> {
        clockSample = sample
        (45..50).forEach { words.remove("H" to it) }
        sample?.device?.let { time ->
            listOf(time.year - 2000, time.monthValue, time.dayOfMonth, time.hour, time.minute, time.second)
                .forEachIndexed { index, value -> words["H" to (45 + index)] = value }
        }
        return render()
    }
    fun firmware(): String? {
        val a = words["I" to 119] ?: return null
        val b = words["I" to 120] ?: return null
        val c = config[21]?.toString(Charsets.US_ASCII)?.trim('\u0000')?.replace(".", "") ?: return null
        return "${a and 255}.${b shr 8}.${b and 255}.$c"
    }
    fun slotOne(): List<Int>? = (254..258).map { words["H" to it] }.let { if (it.all { v -> v != null }) it.filterNotNull() else null }
    fun configuration(): Map<Int,String> = config.filterKeys { it in listOf(0x11,0x12,0x13,0x38,0x37,0x3c,0x4c) }.mapValues { it.value.toString(Charsets.UTF_8).trim('\u0000') }
    fun snapshot(time: Long) = DashboardReader.Snapshot(words.filterKeys { it.first == "I" }.mapKeys { it.key.second }, configuration(), time, accessoryHolding())
    private fun legend(value:String, unit:String):String {
        val parts=unit.split(',').map { Regex("(\\d+)\\s+(.+)").matchEntire(it.trim()) }
        if(parts.all { it!=null }) return "$value (${parts.firstOrNull { it?.groupValues?.get(1)==value }?.groupValues?.get(2) ?: "unbekannt"})"
        return "$value $unit".trim()
    }
    private fun render():List<String> = entries.map { e ->
        if(e.ids.isEmpty()) return@map e.label
        val prefix="${e.type}:${e.address}  ${e.label}"
        try {
            val f=e.factor
            val mixed=e.type.contains(',')
            val raw=if(e.type=="C") emptyList() else (if(mixed)e.ids.dropLast(1) else e.ids).map { words[e.type.take(1) to it] }
            val c=if(e.type=="C") e.ids.map { config[it] } else if(mixed) listOf(config[e.ids.last()]) else emptyList()
            val uint32 = f.split(Regex("\\s+")).contains("UINT32")
            val dump=raw.joinToString(" ") { it?.let { "%04X".format(it) } ?: "????" }
            if(raw.any { it==null } || c.any { it==null }) return@map "$prefix\n— Nicht gelesen" + (if (dump.isNotEmpty() && !f.contains("NOHEX")) " | $dump" else "")
            val w=raw.filterNotNull(); val bytes=w.flatMap { listOf((it shr 8).toByte(),it.toByte()) }.toByteArray()
            val combined = if (uint32) { require(e.type in listOf("I", "H") && w.size == 2 && e.ids[1] == e.ids[0] + 1) { "UINT32 benötigt zwei aufeinanderfolgende Register" }; unsigned32(w[0], w[1]) } else null
            val shown=when {
                mixed -> { val m=Regex("Comb((?:HB|LB)+)\\+ASCIIstrip\\(([^)]*)\\)").matchEntire(f) ?: error("Comb"); val selectors=Regex("HB|LB").findAll(m.groupValues[1]).map { it.value }.toList(); var i=0; val out=mutableListOf<Int>(); for(v in w) { if(selectors[i]=="HB") { out.add(v shr 8); i++; if(i<selectors.size && selectors[i]=="LB") {out.add(v and 255);i++} } else {out.add(v and 255);i++} }; out.joinToString(""){"$it${e.unit}"}+c[0]!!.toString(Charsets.US_ASCII).replace(m.groupValues[2],"") }
                e.type=="C" -> c.filterNotNull().joinToString(", ") { v -> val text=v.toString(Charsets.UTF_8).trim('\u0000'); when(f) { "MAC" -> text.split('&').mapNotNull { it.trim().toLongOrNull() }.filter { it in 1 until (1L shl 48) }.distinct().joinToString(" & ") { n -> (5 downTo 0).joinToString(":") { "%02X".format((n shr (8*it)) and 255) } }.ifEmpty { "Keine Suchergebnisse" }; "RAWHEX" -> GrowattProtocol.hex(v); else -> legend(text,e.unit) } }
                f=="ASCII" -> bytes.toString(Charsets.US_ASCII).trimEnd('\u0000')
                f.equals("DATETIME", ignoreCase = true) -> { require(e.ids.zipWithNext().all { (a,b) -> b == a+1 }); decodeDateTime(w).format(deviceTimeFormat) }
                f=="TIME" -> { val h=w[0] shr 8; val m=w[0] and 255; require(h<24 && m<60); "%02d:%02d Uhr".format(h,m) }
                f=="HEX" -> GrowattProtocol.hex(bytes)
                f.startsWith("bit") -> { val (a,z)=f.removePrefix("bit").split('-').map { it.toInt() }; (if(a<=z) a..z else a downTo z).joinToString("") { ((w[0] shr it) and 1).toString() }+" "+e.unit }
                else -> { val nulls=Regex("NULL([0-9,]+)").find(f)?.groupValues?.get(1)?.split(',')?.map { it.toLong() } ?: emptyList(); val expr=f.replace(Regex("NULL[0-9,]+|NOHEX|\\bUINT32\\b"),"").trim(); val m=Regex("\\*?([+-]?\\d+(?:\\.\\d+)?)(?:\\s*([+-])\\s*(\\d+(?:\\.\\d+)?))?").matchEntire(expr) ?: error("Formel nicht unterstützt: $expr"); val v=(combined?.let { listOf(it) } ?: w.map { it.toLong() }).joinToString(", ") { n -> if(n in nulls) "-" else { var d=BigDecimal(n)*BigDecimal(m.groupValues[1]); if(m.groupValues[2].isNotEmpty()) { val off=BigDecimal(m.groupValues[3]); d=if(m.groupValues[2]=="+") d+off else d-off }; d.stripTrailingZeros().toPlainString() } }; legend(v,e.unit) }
            }
            "$prefix\n$shown" + (if(dump.isNotEmpty() && !f.contains("NOHEX")) "\nHEX: ${combined?.let { "%08X".format(it) } ?: dump}" else "") + (if(e.type=="I" && e.ids==listOf(14)) "\n"+info.substringAfter("[I:14]").trim() else "")
        } catch(ex:Exception) { "$prefix\nUmrechnung: ${ex.message}" }
    }
}
