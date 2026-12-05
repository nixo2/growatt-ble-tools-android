package io.github.nixo2.growattbletools.ble

// Port of protocol.py from meiser79/growatt_noah_ble.
import io.github.nixo2.growattbletools.BuildConfig
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec

internal object GrowattProtocol {
    private val serial = "0000000000".toByteArray()
    private fun u16(n: Int) = byteArrayOf((n shr 8).toByte(), n.toByte())
    private fun read(b: ByteArray, i: Int) = ((b[i].toInt() and 255) shl 8) or (b[i+1].toInt() and 255)
    fun hex(b: ByteArray) = b.joinToString(" ") { "%02X".format(it.toInt() and 255) }
    fun crc(b: ByteArray): Int {
        var c = 65535
        for (v in b) { c = c xor (v.toInt() and 255); repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xA001 else c ushr 1 } }
        return c
    }
    private fun crypt(b: ByteArray, mode: Int): ByteArray = Cipher.getInstance("AES/CBC/NoPadding").run {
        init(mode, SecretKeySpec(BuildConfig.GROWATT_AES_KEY.toByteArray(), "AES"), IvParameterSpec(BuildConfig.GROWATT_AES_IV.toByteArray())); doFinal(b)
    }
    fun frame(func: Int, data: ByteArray): ByteArray {
        val pad = (16 - data.size % 16) % 16
        val enc = crypt(data + ByteArray(pad) { pad.toByte() }, Cipher.ENCRYPT_MODE)
        val body = u16(8+enc.size) + u16(6) + u16(data.size+2) + byteArrayOf(1,func.toByte()) + enc
        return body + u16(crc(body))
    }
    fun set(values: Map<Int, String>): ByteArray = setRaw(values.mapValues { it.value.toByteArray(Charsets.UTF_8) })
    fun setRaw(values: Map<Int, ByteArray>): ByteArray {
        val block = values.entries.fold(byteArrayOf()) { a, (id, bytes) ->
            a + u16(id) + u16(bytes.size) + bytes
        }
        return frame(0x18, serial + u16(values.size) + u16(block.size) + block)
    }
    fun auth(): ByteArray {
        val key = BuildConfig.GROWATT_HANDSHAKE_KEY.toByteArray()
        val block = u16(0x36) + u16(key.size) + key
        return frame(0x18, serial + u16(1) + u16(block.size) + block)
    }
    val names = linkedMapOf(0x08 to "Seriennummer", 0x15 to "Firmware", 0x37 to "WiFi Status", 0x3C to "Connection State")
    fun canReadConfig(id: Int): Boolean = id != 54 && id != 57
    fun query(ids: Collection<Int> = names.keys): ByteArray {
        require(ids.all(::canReadConfig)) { "Geschütztes Konfigurationsregister" }
        return frame(0x19, serial + u16(ids.size) + ids.fold(byteArrayOf()) { a, id -> a + u16(id) })
    }
    data class Reply(val func: Int, val status: Int, val values: Map<Int, ByteArray>, val data: ByteArray)
    fun parse(b: ByteArray): Reply {
        require(b.size >= 26 && read(b,0)+2 == b.size && read(b,2)==7 && crc(b.copyOfRange(0,b.size-2))==read(b,b.size-2)) { "Ungültiger Frame" }
        val enc = b.copyOfRange(8,b.size-2)
        val n = read(b,4)-2
        require(enc.size % 16 == 0 && n in 10..enc.size) { "Ungültige Nutzdatenlänge" }
        val d = crypt(enc,Cipher.DECRYPT_MODE).copyOf(n)
        val func = b[7].toInt() and 255
        val values = linkedMapOf<Int,ByteArray>()
        if (func == 0x19) {
            var i = 13
            while (i < d.size) {
                require(i+4 <= d.size) { "TLV-Header unvollständig" }
                val id = read(d,i); val len = read(d,i+2); i += 4
                require(i+len <= d.size) { "TLV-Wert unvollständig" }
                values[id] = d.copyOfRange(i,i+len); i += len
            }
        }
        return Reply(func, if (func == 0x17) 0 else d[12].toInt() and 255,values,d)
    }
    fun modbus(kind: Int, start: Int, count: Int): ByteArray {
        val req = byteArrayOf(1, kind.toByte()) + u16(start) + u16(count)
        val c = crc(req)
        return frame(0x17, serial + u16(8) + req + byteArrayOf(c.toByte(), (c shr 8).toByte()))
    }
    fun writeSlot(start: Int, values: List<Int>): ByteArray {
        require(values.size in 1..6 && values.all { it in 0..65535 })
        val req = byteArrayOf(1,16) + u16(start) + u16(values.size) + byteArrayOf((2*values.size).toByte()) + values.fold(byteArrayOf()) { a,v -> a + u16(v) }
        val c = crc(req)
        return frame(0x17, serial + u16(req.size+2) + req + byteArrayOf(c.toByte(), (c shr 8).toByte()))
    }
    fun slotAck(data: ByteArray, start: Int, count: Int = 5): Boolean {
        if (data.size < 10) return false
        var r = data.copyOfRange(10,data.size)
        if (r.size >= 2 && read(r,0)==r.size-2) r=r.copyOfRange(2,r.size)
        return r.size==8 && r[0].toInt()==1 && r[1].toInt()==16 && read(r,2)==start && read(r,4)==count && crc(r.copyOfRange(0,6))==((r[6].toInt() and 255) or ((r[7].toInt() and 255) shl 8))
    }
    fun words(data: ByteArray, kind: Int, count: Int): List<Int> {
        require(data.size >= 10)
        val body = data.copyOfRange(10,data.size)
        val candidates = mutableListOf(body)
        if (body.size >= 2 && read(body,0)==body.size-2) candidates.add(0,body.copyOfRange(2,body.size))
        for (r in candidates) {
            if (r.size != 5+2*count || r[0].toInt()!=1 || r[1].toInt()!=kind || (r[2].toInt() and 255)!=2*count) continue
            if (crc(r.copyOfRange(0,r.size-2)) != ((r[r.size-2].toInt() and 255) or ((r.last().toInt() and 255) shl 8))) continue
            return List(count) { read(r,3+2*it) }
        }
        error("Keine gültige RTU-Antwort")
    }
    class Receiver {
        private var buf = byteArrayOf()
        fun clear() { buf = byteArrayOf() }
        fun feed(chunk: ByteArray): List<ByteArray> {
            buf += chunk
            val frames = mutableListOf<ByteArray>()
            while (buf.size >= 4) {
                val n = read(buf,0)+2
                if (read(buf,2)!=7 || n !in 26..4096 || (n-10)%16 != 0) { buf = buf.copyOfRange(1,buf.size); continue }
                if (buf.size < n) break
                if (crc(buf.copyOfRange(0,n-2)) != read(buf,n-2)) { buf = buf.copyOfRange(1,buf.size); continue }
                frames.add(buf.copyOfRange(0,n)); buf = buf.copyOfRange(n,buf.size)
            }
            return frames
        }
    }
}
