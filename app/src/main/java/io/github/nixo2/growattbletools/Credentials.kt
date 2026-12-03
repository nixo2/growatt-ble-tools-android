package io.github.nixo2.growattbletools

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.io.File

internal data class Credentials(val ssid: String = "", val password: String = "", val host: String = "", val port: String = "") {
    companion object {
        fun parse(text: String): Credentials {
            var section = ""
            val values = mutableMapOf<String,String>()
            for (raw in text.removePrefix("\uFEFF").lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
                if (line.startsWith("[") && line.endsWith("]")) { section = line.substring(1,line.length-1).uppercase(); continue }
                require('=' in line) { "Ungültiges Dateiformat" }
                values[section + "." + line.substringBefore('=').trim().lowercase()] = line.substringAfter('=').trim()
            }
            require(values.keys.any { it in listOf("WIFI.ssid","WIFI.password","MQTT.host","MQTT.port") })
            return Credentials(values["WIFI.ssid"].orEmpty(),values["WIFI.password"].orEmpty(),values["MQTT.host"].orEmpty(),values["MQTT.port"].orEmpty())
        }
    }
    fun encode() = "[WIFI]\nssid = $ssid\npassword = $password\n[MQTT]\nhost = $host\nport = $port\n"
}
internal class CredentialVault(context: Context) {
    private val file = File(context.noBackupFilesDir,"credentials.gcm")
    private val alias = "noah_credentials_v1"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()); generateKey()
        }
    }
    fun save(value: Credentials) {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key())
        require(c.iv.size == 12); file.writeBytes(c.iv + c.doFinal(value.encode().toByteArray()))
    }
    fun load(): Credentials? {
        if (!file.exists()) return null
        val b = file.readBytes(); require(b.size > 28)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b.copyOfRange(0,12)))
        return Credentials.parse(c.doFinal(b.copyOfRange(12,b.size)).toString(Charsets.UTF_8))
    }
    fun clear() { check(!file.exists() || file.delete()); KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) } }
}
