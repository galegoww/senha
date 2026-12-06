package app.cofre

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.ln

data class Category(val id: String, val label: String, val emoji: String, val hint: String)

val Categories = listOf(
    Category("bancos", "Bancos", "🏦", "Nome do banco"),
    Category("casa", "Casa", "🏠", "Item (Wi-Fi, alarme, cofre…)"),
    Category("computador", "Computador", "💻", "Computador ou programa"),
    Category("google", "Contas Google", "📧", "Conta Google"),
    Category("navegadores", "Navegadores", "🌐", "Navegador (Chrome, Firefox…)"),
    Category("outros", "Outros", "📁", "Site ou app"),
)

data class Entry(val id: String, val cat: String, val site: String, val user: String, val pw: String)

object Crypto {
    private val rng = SecureRandom()

    fun randomBytes(n: Int) = ByteArray(n).also { rng.nextBytes(it) }
    fun randomInt(bound: Int) = rng.nextInt(bound)

    fun deriveKey(pw: CharArray, salt: ByteArray, rounds: Int): SecretKey {
        val spec = PBEKeySpec(pw, salt, rounds, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return try { SecretKeySpec(raw, "AES") } finally { raw.fill(0) }
        } finally {
            spec.clearPassword()
            pw.fill('\u0000')
        }
    }

    /** Retorna iv (12 bytes) + texto cifrado. */
    fun encrypt(key: SecretKey, plain: ByteArray): ByteArray {
        val iv = randomBytes(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    fun decrypt(key: SecretKey, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return c.doFinal(data, 12, data.size - 12)
    }
}

object Gen {
    private const val AMBIGUOUS = "0O1lI|"

    fun sets(up: Boolean, lo: Boolean, num: Boolean, sym: Boolean, noAmb: Boolean): List<String> {
        val all = buildList {
            if (up) add("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
            if (lo) add("abcdefghijklmnopqrstuvwxyz")
            if (num) add("0123456789")
            if (sym) add("!@#$%^&*()-_=+[]{};:,.?/")
        }
        val r = if (noAmb) all.map { s -> s.filter { it !in AMBIGUOUS } } else all
        return r.ifEmpty { listOf("abcdefghijklmnopqrstuvwxyz") }
    }

    fun password(len: Int, sets: List<String>): String {
        val pool = sets.joinToString("")
        val out = sets.map { it[Crypto.randomInt(it.length)] }.toMutableList()
        while (out.size < len) out.add(pool[Crypto.randomInt(pool.length)])
        for (i in out.lastIndex downTo 1) {
            val j = Crypto.randomInt(i + 1)
            val t = out[i]; out[i] = out[j]; out[j] = t
        }
        return out.take(len).joinToString("")
    }

    fun bits(len: Int, sets: List<String>): Int =
        (len * ln(sets.joinToString("").length.toDouble()) / ln(2.0)).toInt()
}

class VaultStore(private val file: File) {
    var unlocked by mutableStateOf(false)
        private set
    val items = mutableStateListOf<Entry>()
    private val customCategories = mutableStateListOf<Category>()
    val categories: List<Category> get() = Categories + customCategories

    fun categoryOf(id: String) = categories.firstOrNull { it.id == id } ?: Categories.last()
    private var key: SecretKey? = null
    private var salt = ByteArray(0)
    private var legacy = false

    fun exists() = file.exists()

    @Synchronized
    fun create(pw: CharArray) {
        check(!exists())
        installNewVault(pw, emptyList(), emptyList())
    }

    @Synchronized
    fun open(pw: CharArray): Boolean = try {
        val container = readVault(android.util.AtomicFile(file).readFully())
        val savedKey = Crypto.deriveKey(pw.copyOf(), container.salt, container.rounds)
        val contents = decryptContents(savedKey, container.encrypted)
        if (container.legacy) {
            try {
                installNewVault(pw, contents.first, contents.second)
                android.util.AtomicFile(File(file.parentFile, "biometric-key.bin")).delete()
                android.util.AtomicFile(File(file.parentFile, "device-unlock-key.bin")).delete()
            } catch (_: java.io.IOException) {
                activate(savedKey, container.salt, true, contents.first, contents.second)
            }
        } else {
            activate(savedKey, container.salt, false, contents.first, contents.second)
        }
        true
    } catch (_: Exception) {
        false
    } finally {
        pw.fill('\u0000')
    }

    @Synchronized
    fun openWithBiometric(rawKey: ByteArray): Boolean = try {
        val container = readVault(android.util.AtomicFile(file).readFully())
        val biometricKey = SecretKeySpec(rawKey, "AES")
        val contents = decryptContents(biometricKey, container.encrypted)
        activate(biometricKey, container.salt, container.legacy, contents.first, contents.second)
        true
    } catch (_: Exception) {
        false
    }

    @Synchronized
    fun wrapBiometricKey(cipher: Cipher): ByteArray? {
        if (!unlocked) return null
        val rawKey = key?.encoded ?: return null
        return try { cipher.doFinal(rawKey) } finally { rawKey.fill(0) }
    }

    @Synchronized
    fun lock() {
        unlocked = false
        key = null
        items.clear()
        customCategories.clear()
    }

    @Synchronized
    fun addCategory(label: String): Boolean {
        val name = label.trim()
        if (name.isEmpty() || categories.any { it.label.equals(name, ignoreCase = true) }) return false
        val category = Category(UUID.randomUUID().toString(), name, "📁", "Site ou app")
        persist(savedCategories = customCategories + category)
        customCategories.add(category)
        return true
    }

    @Synchronized
    fun add(cat: String, site: String, user: String, pw: String) {
        val entry = Entry(UUID.randomUUID().toString(), cat, site, user, pw)
        persist(savedEntries = listOf(entry) + items)
        items.add(0, entry)
    }

    @Synchronized
    fun remove(id: String) {
        val remaining = items.filterNot { it.id == id }
        persist(savedEntries = remaining)
        items.removeAll { it.id == id }
    }

    @Synchronized
    fun importLogins(logins: List<LoginCandidate>): Int {
        check(unlocked)
        val seen = items.mapTo(mutableSetOf()) { Triple(it.site, it.user, it.pw) }
        val added = logins.mapNotNull { login ->
            if (!seen.add(Triple(login.site, login.username, login.password))) return@mapNotNull null
            Entry(UUID.randomUUID().toString(), "navegadores", login.site, login.username, login.password)
        }
        if (added.isNotEmpty()) {
            persist(savedEntries = added + items)
            items.addAll(0, added)
        }
        return added.size
    }

    @Synchronized
    fun exportBackup(secret: ByteArray): ByteArray {
        check(unlocked)
        val plain = encodeContents(items, customCategories)
        return try { VaultBackup.seal(secret, plain) } finally { plain.fill(0) }
    }

    @Synchronized
    fun restoreBackup(data: ByteArray, recovery: CharArray, newPassword: CharArray) {
        try {
            check(!exists())
            require(newPassword.size >= MIN_MASTER_LENGTH)
            val contents = if (VaultBackup.isBackup(data)) {
                val plain = VaultBackup.unseal(data, recovery)
                try { decodeContents(plain) } finally { plain.fill(0) }
            } else {
                val old = readVault(data)
                val oldKey = Crypto.deriveKey(recovery, old.salt, old.rounds)
                decryptContents(oldKey, old.encrypted)
            }
            installNewVault(newPassword, contents.first, contents.second)
        } finally {
            recovery.fill('\u0000')
            newPassword.fill('\u0000')
        }
    }

    private fun installNewVault(pw: CharArray, entries: List<Entry>, savedCategories: List<Category>) {
        val newSalt = Crypto.randomBytes(16)
        val newKey = Crypto.deriveKey(pw, newSalt, CURRENT_ROUNDS)
        writeVault(newKey, newSalt, false, entries, savedCategories)
        activate(newKey, newSalt, false, entries, savedCategories)
    }

    private fun activate(newKey: SecretKey, newSalt: ByteArray, oldFormat: Boolean, entries: List<Entry>, savedCategories: List<Category>) {
        salt = newSalt
        key = newKey
        legacy = oldFormat
        items.clear()
        items.addAll(entries)
        customCategories.clear()
        customCategories.addAll(savedCategories)
        unlocked = true
    }

    private fun persist(savedCategories: List<Category> = customCategories, savedEntries: List<Entry> = items) {
        writeVault(checkNotNull(key), salt, legacy, savedEntries, savedCategories)
    }

    private fun writeVault(
        activeKey: SecretKey,
        activeSalt: ByteArray,
        oldFormat: Boolean,
        entries: List<Entry>,
        savedCategories: List<Category>
    ) {
        val plain = encodeContents(entries, savedCategories)
        val encrypted = try { Crypto.encrypt(activeKey, plain) } finally { plain.fill(0) }
        val prefix = if (oldFormat) activeSalt else VAULT_HEADER + activeSalt
        val atomicFile = android.util.AtomicFile(file)
        val output = atomicFile.startWrite()
        try {
            output.write(prefix)
            output.write(encrypted)
            atomicFile.finishWrite(output)
        } catch (exception: Exception) {
            atomicFile.failWrite(output)
            throw exception
        }
    }

    private fun decryptContents(activeKey: SecretKey, encrypted: ByteArray): Pair<List<Entry>, List<Category>> {
        val plain = Crypto.decrypt(activeKey, encrypted)
        return try { decodeContents(plain) } finally { plain.fill(0) }
    }

    private fun encodeContents(entries: List<Entry>, savedCategories: List<Category>): ByteArray {
        val arr = JSONArray()
        entries.forEach {
            arr.put(JSONObject().put("id", it.id).put("cat", it.cat).put("site", it.site).put("user", it.user).put("pw", it.pw))
        }
        val categoryArray = JSONArray()
        savedCategories.forEach { category ->
            categoryArray.put(JSONObject().put("id", category.id).put("label", category.label))
        }
        return JSONObject().put("entries", arr).put("categories", categoryArray).toString().toByteArray(Charsets.UTF_8)
    }

    private fun decodeContents(plain: ByteArray): Pair<List<Entry>, List<Category>> {
        val document = org.json.JSONTokener(String(plain, Charsets.UTF_8)).nextValue()
        val arr = if (document is JSONObject) document.getJSONArray("entries") else document as JSONArray
        val savedCategories = (document as? JSONObject)?.optJSONArray("categories") ?: JSONArray()
        val restored = (0 until savedCategories.length()).map { index ->
            val category = savedCategories.getJSONObject(index)
            Category(category.getString("id"), category.getString("label"), "📁", "Site ou app")
        }
        val categoryIds = (Categories + restored).map { it.id }.toSet()
        val entries = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val categoryId = o.optString("cat", "outros")
            Entry(o.getString("id"), categoryId.takeIf { it in categoryIds } ?: "outros",
                o.getString("site"), o.getString("user"), o.getString("pw"))
        }
        return entries to restored
    }

    private class Container(val salt: ByteArray, val encrypted: ByteArray, val legacy: Boolean) {
        val rounds get() = if (legacy) LEGACY_ROUNDS else CURRENT_ROUNDS
    }

    private fun readVault(data: ByteArray): Container {
        val versioned = data.size >= VAULT_HEADER.size && data.copyOfRange(0, VAULT_HEADER.size).contentEquals(VAULT_HEADER)
        val offset = if (versioned) VAULT_HEADER.size else 0
        require(data.size >= offset + 16 + 28)
        return Container(data.copyOfRange(offset, offset + 16), data.copyOfRange(offset + 16, data.size), !versioned)
    }

    companion object {
        const val MIN_MASTER_LENGTH = 15
        private const val LEGACY_ROUNDS = 250_000
        private const val CURRENT_ROUNDS = 600_000
        private val VAULT_HEADER = "COFRE02\u0000".toByteArray(Charsets.US_ASCII)
    }
}

/** Limpa somente a cópia criada por esta chamada, quando ainda acessível ao app. */
fun copySecret(ctx: Context, text: String, msg: String = "Copiado") {
    if (Build.VERSION.SDK_INT < 29) return
    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
    val marker = UUID.randomUUID().toString()
    val clip = ClipData.newPlainText("Senha do Cofre", text)
    clip.description.extras = PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
        putString("app.cofre.CLIP_MARKER", marker)
    }
    cm.setPrimaryClip(clip)
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    Handler(Looper.getMainLooper()).postDelayed({
        val currentMarker = cm.primaryClipDescription?.extras?.getString("app.cofre.CLIP_MARKER")
        if (currentMarker == marker) cm.clearPrimaryClip()
    }, 30_000)
}
