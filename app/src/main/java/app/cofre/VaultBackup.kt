package app.cofre

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64
import javax.crypto.spec.SecretKeySpec

internal object VaultBackup {
    const val MAX_BYTES = 24 * 1024 * 1024
    private const val KEY_SIZE = 32
    private val header = "COFRE-BACKUP-01\n".toByteArray(Charsets.US_ASCII)

    fun newKey(): ByteArray = Crypto.randomBytes(KEY_SIZE)
    fun displayKey(secret: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(secret)

    fun isBackup(bytes: ByteArray): Boolean =
        bytes.size >= header.size && bytes.copyOfRange(0, header.size).contentEquals(header)

    fun seal(secret: ByteArray, plaintext: ByteArray): ByteArray {
        require(secret.size == KEY_SIZE)
        require(plaintext.size <= MAX_BYTES - header.size - 28)
        return header + Crypto.encrypt(SecretKeySpec(secret, "AES"), plaintext)
    }

    fun unseal(bytes: ByteArray, recovery: CharArray): ByteArray {
        require(isBackup(bytes) && bytes.size in (header.size + 28)..MAX_BYTES)
        val encoded = String(recovery).trim()
        require(encoded.length == 43)
        val secret = Base64.getUrlDecoder().decode(encoded)
        return try {
            require(secret.size == KEY_SIZE && displayKey(secret) == encoded)
            Crypto.decrypt(SecretKeySpec(secret, "AES"), bytes.copyOfRange(header.size, bytes.size))
        } finally {
            secret.fill(0)
        }
    }

    fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_BYTES)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
