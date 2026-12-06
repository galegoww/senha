package app.cofre

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ExportVaultDialog(store: VaultStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(true) }
    var keyText by remember { mutableStateOf("") }
    var encrypted by remember { mutableStateOf<ByteArray?>(null) }
    var recorded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var complete by remember { mutableStateOf(false) }

    LaunchedEffect(store) {
        try {
            val backup = withContext(Dispatchers.IO) {
                val key = VaultBackup.newKey()
                try {
                    VaultBackup.displayKey(key) to store.exportBackup(key)
                } finally {
                    key.fill(0)
                }
            }
            keyText = backup.first
            encrypted = backup.second
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            message = "Não foi possível preparar o backup."
        } finally {
            busy = false
        }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val payload = encrypted
        if (uri != null && payload != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw java.io.IOException()
                    output.use { it.write(payload) }
                }
                complete = true
                encrypted = null
                keyText = ""
                message = "Backup criptografado exportado."
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                message = "Não foi possível gravar o backup. Escolha outro local."
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Exportar backup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (keyText.isNotEmpty()) {
                    Text("Guarde esta chave de recuperação separada do arquivo. Ela será necessária para restaurar esta cópia.")
                    Text(keyText, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        TextButton(onClick = { copySecret(context, keyText, "Chave copiada") }) { Text("Copiar chave") }
                    }
                    Row {
                        Checkbox(checked = recorded, onCheckedChange = { recorded = it })
                        Text("Guardei a chave de recuperação.", Modifier.padding(top = 12.dp))
                    }
                }
                if (busy) Text("Aguarde…")
                if (message.isNotEmpty()) Text(message)
            }
        },
        confirmButton = {
            if (complete) TextButton(onClick = onDismiss) { Text("Concluir") }
            else Button(enabled = !busy && recorded && encrypted != null, onClick = {
                saveFile.launch("Cofre-backup.cofre")
            }) { Text("Salvar arquivo") }
        },
        dismissButton = { if (!complete) TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
internal fun RestoreVaultDialog(store: VaultStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Uri?>(null) }
    var recovery by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val selectFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            source = uri
            error = ""
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Restaurar backup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Use a chave do backup. Para um arquivo antigo do Cofre, use a senha mestra anterior.")
                OutlinedButton(enabled = !busy, onClick = { selectFile.launch(arrayOf("*/*")) }) {
                    Text(if (source == null) "Selecionar arquivo" else "Arquivo selecionado")
                }
                OutlinedTextField(recovery, { recovery = it }, label = { Text("Chave ou senha anterior") },
                    singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Nova senha mestra") },
                    singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(repeat, { repeat = it }, label = { Text("Repita a nova senha") },
                    singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = !busy && source != null && recovery.isNotEmpty(), onClick = {
                if (password.length < VaultStore.MIN_MASTER_LENGTH || password != repeat) {
                    error = "Use pelo menos ${VaultStore.MIN_MASTER_LENGTH} caracteres e repita a nova senha."
                    return@Button
                }
                val uri = source ?: return@Button
                val recoveryInput = recovery.toCharArray()
                val newPassword = password.toCharArray()
                busy = true
                error = ""
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val input = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException()
                            val data = input.use(VaultBackup::readBounded)
                            store.restoreBackup(data, recoveryInput, newPassword)
                        }
                        onDismiss()
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (_: Exception) {
                        error = "Não foi possível restaurar. Confira a chave e o arquivo."
                    } finally {
                        recoveryInput.fill('\u0000')
                        newPassword.fill('\u0000')
                        busy = false
                    }
                }
            }) { Text(if (busy) "Restaurando…" else "Restaurar") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancelar") } }
    )
}
