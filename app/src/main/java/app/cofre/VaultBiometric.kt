package app.cofre

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Composable
internal fun rememberVaultBiometric(): VaultBiometric? {
    val context = LocalContext.current
    val biometric = remember(context) {
        if (Build.VERSION.SDK_INT >= 28) VaultBiometric(context) else null
    }
    DisposableEffect(biometric) {
        onDispose { biometric?.cancel() }
    }
    return biometric
}

@Composable
internal fun BiometricUnlockButton(store: VaultStore) {
    val biometric = rememberVaultBiometric() ?: return
    var message by remember { mutableStateOf("") }
    TextButton(onClick = {
        if (biometric.enabled) biometric.unlock(store) { message = it }
        else message = "Entre com a senha mestra e ative o desbloqueio do celular no menu do Cofre."
    }) {
        Icon(painterResource(R.drawable.cofre_fingerprint), contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
            if (biometric.usesDeviceCredential || (!biometric.enabled && biometric.supportsDeviceCredential)) {
                "Desbloquear com biometria ou PIN"
            } else "Desbloquear com digital ou rosto"
        )
    }
    if (message.isNotEmpty()) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall)
    }
}

@android.annotation.TargetApi(28)
internal class VaultBiometric(private val context: Context) {
    private val biometricFile = AtomicFile(File(context.filesDir, "biometric-key.bin"))
    private val deviceFile = AtomicFile(File(context.filesDir, "device-unlock-key.bin"))
    private var signal: CancellationSignal? = null
    val supportsDeviceCredential = Build.VERSION.SDK_INT >= 30
    var usesDeviceCredential by mutableStateOf(supportsDeviceCredential && deviceFile.baseFile.exists())
        private set
    var enabled by mutableStateOf(usesDeviceCredential || biometricFile.baseFile.exists())
        private set

    @Suppress("DEPRECATION")
    fun enable(store: VaultStore, status: (String) -> Unit) {
        val withCredential = supportsDeviceCredential
        val file = if (withCredential) deviceFile else biometricFile
        val alias = if (withCredential) DEVICE_ALIAS else BIOMETRIC_ALIAS
        if (Build.VERSION.SDK_INT >= 30) {
            val manager = context.getSystemService(BiometricManager::class.java)
            if (manager.canAuthenticate(authenticators(withCredential)) != BiometricManager.BIOMETRIC_SUCCESS) {
                status("Configure um bloqueio de tela no Android antes de ativar esta opção.")
                return
            }
        }
        try {
            val parameters = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(!withCredential)
            if (Build.VERSION.SDK_INT >= 30) {
                val androidAuthentication = if (withCredential) {
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                } else KeyProperties.AUTH_BIOMETRIC_STRONG
                parameters.setUserAuthenticationParameters(0, androidAuthentication)
            } else {
                parameters.setUserAuthenticationValidityDurationSeconds(-1)
            }
            val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
                init(parameters.build())
                generateKey()
            }
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
            authenticate("Ativar desbloqueio do Cofre", cipher, withCredential, status) { authorized ->
                val encrypted = store.wrapBiometricKey(authorized)
                if (encrypted == null) {
                    status("Desbloqueie o cofre com a senha mestra para ativar a digital.")
                    return@authenticate
                }
                check(authorized.iv.size == IV_SIZE)
                val output = file.startWrite()
                try {
                    output.write(authorized.iv + encrypted)
                    file.finishWrite(output)
                } catch (exception: Exception) {
                    file.failWrite(output)
                    throw exception
                }
                enabled = true
                usesDeviceCredential = withCredential
                status(if (withCredential) "Desbloqueio com biometria ou PIN ativado." else "Desbloqueio por biometria ativado.")
            }
        } catch (_: Exception) {
            status("Desbloqueio do Android indisponível. Confira as configurações do celular.")
        }
    }

    fun unlock(store: VaultStore, status: (String) -> Unit) {
        try {
            val withCredential = usesDeviceCredential
            val file = if (withCredential) deviceFile else biometricFile
            val alias = if (withCredential) DEVICE_ALIAS else BIOMETRIC_ALIAS
            val data = file.readFully()
            require(data.size == IV_SIZE + 32 + 16)
            val key = keyStore().getKey(alias, null) as SecretKey
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, IV_SIZE))
            }
            authenticate("Desbloquear cofre", cipher, withCredential, status) { authorized ->
                val rawKey = authorized.doFinal(data, IV_SIZE, data.size - IV_SIZE)
                try {
                    if (!store.openWithBiometric(rawKey)) status("Use a senha mestra para entrar.")
                } finally {
                    rawKey.fill(0)
                }
            }
        } catch (_: Exception) {
            status("Use a senha mestra e reconfigure o desbloqueio no menu do Cofre.")
        }
    }

    fun disable(status: (String) -> Unit) {
        cancel()
        try {
            val store = keyStore()
            store.deleteEntry(DEVICE_ALIAS)
            store.deleteEntry(BIOMETRIC_ALIAS)
            deviceFile.delete()
            biometricFile.delete()
            usesDeviceCredential = false
            enabled = false
            status("Desbloqueio pelo Android desativado.")
        } catch (_: Exception) {
            status("Não foi possível desativar o desbloqueio pelo Android.")
        }
    }

    fun cancel() {
        signal?.cancel()
        signal = null
    }

    private fun authenticate(
        title: String, cipher: Cipher, withCredential: Boolean, status: (String) -> Unit, use: (Cipher) -> Unit
    ) {
        cancel()
        val request = CancellationSignal()
        signal = request
        val executor = context.mainExecutor
        val builder = BiometricPrompt.Builder(context).setTitle(title)
        if (!withCredential) builder.setNegativeButton("Cancelar", executor) { _, _ -> }
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(authenticators(withCredential))
        }
        builder.build().authenticate(BiometricPrompt.CryptoObject(cipher), request, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    if (signal !== request) return
                    signal = null
                    status(message.toString())
                }

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (signal !== request) return
                    signal = null
                    try {
                        use(checkNotNull(result.cryptoObject?.cipher))
                    } catch (_: Exception) {
                        status("Não foi possível usar o desbloqueio do Android. Use a senha mestra.")
                    }
                }
            })
    }

    @android.annotation.TargetApi(30)
    private fun authenticators(withCredential: Boolean): Int {
        val biometric = BiometricManager.Authenticators.BIOMETRIC_STRONG
        return if (withCredential) biometric or BiometricManager.Authenticators.DEVICE_CREDENTIAL else biometric
    }

    private fun keyStore() = KeyStore.getInstance(STORE).apply { load(null) }

    private companion object {
        const val BIOMETRIC_ALIAS = "cofre.biometric.vault"
        const val DEVICE_ALIAS = "cofre.device.vault"
        const val STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
