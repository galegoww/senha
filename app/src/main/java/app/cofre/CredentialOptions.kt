package app.cofre

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LoginCandidate(val site: String, val username: String, val password: String)

@Composable
fun CredentialOptions(store: VaultStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<List<LoginCandidate>?>(null) }
    var status by remember { mutableStateOf("") }
    val biometric = rememberVaultBiometric()
    val openCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val logins = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        ChromeCsv.read(it)
                    } ?: emptyList()
                }
                if (logins.isEmpty()) status = "Nenhuma senha encontrada no arquivo."
                else preview = logins
            } catch (_: IllegalArgumentException) {
                status = "CSV inválido ou maior que o limite de importação."
            } catch (_: java.io.IOException) {
                status = "Não foi possível abrir o arquivo."
            } catch (_: SecurityException) {
                status = "Não foi possível acessar o arquivo."
            }
        }
    }
    Box {
        IconButton(onClick = { menu = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "Opções do Cofre")
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Exportar backup criptografado") }, onClick = {
                menu = false
                exporting = true
            })
            DropdownMenuItem(text = { Text("Importar senhas (CSV)") }, onClick = {
                menu = false
                openCsv.launch(arrayOf("text/*", "application/csv", "application/octet-stream"))
            })
            if (biometric != null) {
                if (biometric.supportsDeviceCredential && !biometric.usesDeviceCredential) {
                    DropdownMenuItem(text = { Text("Ativar biometria ou PIN do celular") }, onClick = {
                        menu = false
                        biometric.enable(store) { result -> status = result }
                    })
                } else if (!biometric.enabled) {
                    DropdownMenuItem(text = { Text("Ativar desbloqueio por digital ou rosto") }, onClick = {
                        menu = false
                        biometric.enable(store) { result -> status = result }
                    })
                }
                if (biometric.enabled) {
                    DropdownMenuItem(text = { Text("Desativar desbloqueio pelo Android") }, onClick = {
                        menu = false
                        biometric.disable { result -> status = result }
                    })
                }
            }
            if (Build.VERSION.SDK_INT >= 28) {
                DropdownMenuItem(text = { Text("Ativar salvamento pelo Android") }, onClick = {
                    menu = false
                    try {
                        context.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                            Uri.parse("package:${context.packageName}")))
                    } catch (_: ActivityNotFoundException) {
                        status = "Selecione o Cofre nas configurações de preenchimento do Android."
                    }
                })
            }
        }
    }
    if (exporting) ExportVaultDialog(store) { exporting = false }
    preview?.let { logins ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Importar senhas") },
            text = { Text("Foram encontrados ${logins.size} logins. Eles serão salvos em Navegadores. Duplicatas idênticas serão ignoradas.") },
            confirmButton = {
                Button(onClick = {
                    try {
                        val added = store.importLogins(logins)
                        status = "${added} login(s) importado(s). Depois de conferir, apague o CSV, que contém senhas legíveis."
                    } catch (_: java.io.IOException) {
                        status = "Não foi possível salvar as senhas importadas."
                    }
                    preview = null
                }) { Text("Importar") }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("Cancelar") } }
        )
    }
    if (status.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { status = "" },
            text = { Text(status) },
            confirmButton = { TextButton(onClick = { status = "" }) { Text("OK") } }
        )
    }
}
