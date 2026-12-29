package io.github.mki002.paritea.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface Vault {
    fun seal(plain: String): String
    fun open(sealed: String): String?
}

/** Encrypts with a key that never leaves the phone's key store. */
class KeystoreVault : Vault {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    override fun seal(plain: String): String {
        val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String? = runCatching {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, IV)) }
        String(c.doFinal(raw, IV, raw.size - IV))
    }.getOrNull()

    private companion object {
        const val ALIAS = "api-keys"
        const val MODE = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

class ServerStore(context: Context, private val vault: Vault) {
    private val prefs = context.getSharedPreferences("servers", Context.MODE_PRIVATE)

    fun load(): List<Server> = runCatching {
        val a = JSONArray(prefs.getString("list", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Server(o.getString("id"), o.getString("name"), o.getString("url"), o.str("pin"), o.optBoolean("demo"))
        }
    }.getOrDefault(emptyList())

    private fun write(list: List<Server>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("pin", it.certPin).put("demo", it.demo))
        }
        prefs.edit().putString("list", a.toString()).apply()
    }

    /** Adds or replaces a server. [key] stays as it was when null. */
    fun save(server: Server, key: String?) {
        write(load().filter { it.id != server.id } + server)
        if (key != null) prefs.edit().putString("key-${server.id}", vault.seal(key)).apply()
    }

    fun rename(id: String, name: String) = write(load().map { if (it.id == id) it.copy(name = name) else it })

    fun remove(id: String) {
        write(load().filter { it.id != id })
        prefs.edit().remove("key-$id").apply()
    }

    fun key(id: String): String? = prefs.getString("key-$id", null)?.let(vault::open)

    var current: String?
        get() = prefs.getString("current", null)
        set(v) = prefs.edit().putString("current", v).apply()

    /** "auto", "black" or "white". */
    var theme: String
        get() = prefs.getString("theme", null) ?: "auto"
        set(v) = prefs.edit().putString("theme", v).apply()
}
