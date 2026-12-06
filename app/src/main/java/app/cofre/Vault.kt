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

    fun deriveKey(pw: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(pw, salt, 250_000, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(raw, "AES")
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

    fun exists() = file.exists()

    fun create(pw: CharArray) {
        salt = Crypto.randomBytes(16)
        key = Crypto.deriveKey(pw, salt)
        items.clear()
        customCategories.clear()
        persist()
        unlocked = true
    }

    fun open(pw: CharArray): Boolean = openWithKey { salt -> Crypto.deriveKey(pw, salt) }

    fun openWithBiometric(rawKey: ByteArray): Boolean =
        openWithKey { SecretKeySpec(rawKey, "AES") }

    fun wrapBiometricKey(cipher: Cipher): ByteArray? {
        if (!unlocked) return null
        val rawKey = key?.encoded ?: return null
        return try {
            cipher.doFinal(rawKey)
        } finally {
            rawKey.fill(0)
        }
    }

    private fun openWithKey(loadKey: (ByteArray) -> SecretKey): Boolean = try {
        val data = android.util.AtomicFile(file).readFully()
        val s = data.copyOfRange(0, 16)
        val k = loadKey(s)
        val payload = String(Crypto.decrypt(k, data.copyOfRange(16, data.size)), Charsets.UTF_8)
        val document = org.json.JSONTokener(payload).nextValue()
        val arr = if (document is JSONObject) document.getJSONArray("entries") else document as JSONArray
        val savedCategories = (document as? JSONObject)?.optJSONArray("categories") ?: JSONArray()
        val restored = (0 until savedCategories.length()).map { index ->
            val category = savedCategories.getJSONObject(index)
            Category(category.getString("id"), category.getString("label"), "📁", "Site ou app")
        }
        val categoryIds = (Categories + restored).map { it.id }.toSet()
        val list = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val categoryId = o.optString("cat", "outros")
            Entry(o.getString("id"), categoryId.takeIf { it in categoryIds } ?: "outros",
                o.getString("site"), o.getString("user"), o.getString("pw"))
        }
        salt = s; key = k
        items.clear(); items.addAll(list)
        customCategories.clear(); customCategories.addAll(restored)
        unlocked = true
        true
    } catch (e: Exception) {
        false
    }

    fun lock() {
        unlocked = false
        key = null
        items.clear()
        customCategories.clear()
    }

    fun addCategory(label: String): Boolean {
        val name = label.trim()
        if (name.isEmpty() || categories.any { it.label.equals(name, ignoreCase = true) }) return false
        val category = Category(UUID.randomUUID().toString(), name, "📁", "Site ou app")
        persist(customCategories + category)
        customCategories.add(category)
        return true
    }

    fun add(cat: String, site: String, user: String, pw: String) {
        val entry = Entry(UUID.randomUUID().toString(), cat, site, user, pw)
        persist(savedEntries = listOf(entry) + items)
        items.add(0, entry)
    }

    fun remove(id: String) {
        items.removeAll { it.id == id }
        persist()
    }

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

    private fun persist(
        savedCategories: List<Category> = customCategories,
        savedEntries: List<Entry> = items
    ) {
        val arr = JSONArray()
        savedEntries.forEach {
            arr.put(JSONObject().put("id", it.id).put("cat", it.cat).put("site", it.site).put("user", it.user).put("pw", it.pw))
        }
        val categoryArray = JSONArray()
        savedCategories.forEach { category ->
            categoryArray.put(JSONObject().put("id", category.id).put("label", category.label))
        }
        val payload = if (savedCategories.isEmpty()) arr else
            JSONObject().put("entries", arr).put("categories", categoryArray)
        val blob = Crypto.encrypt(key!!, payload.toString().toByteArray(Charsets.UTF_8))
        val atomicFile = android.util.AtomicFile(file)
        val output = atomicFile.startWrite()
        try {
            output.write(salt + blob)
            atomicFile.finishWrite(output)
        } catch (exception: Exception) {
            atomicFile.failWrite(output)
            throw exception
        }
    }
}

/** Copia como conteúdo sensível e limpa a área de transferência após 30 s. */
fun copySecret(ctx: Context, text: String, msg: String = "Copiado") {
    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
    val clip = ClipData.newPlainText("senha", text)
    if (Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    Handler(Looper.getMainLooper()).postDelayed({
        cm.setPrimaryClip(ClipData.newPlainText("", ""))
    }, 30_000)
}
