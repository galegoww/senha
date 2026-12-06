package app.cofre

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import java.util.Locale

@Composable
fun CategoryDialog(store: VaultStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    val voiceAvailable = remember(context) {
        Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }
    val recognizer = remember { mutableStateOf<SpeechRecognizer?>(null) }
    DisposableEffect(Unit) {
        onDispose { recognizer.value?.destroy() }
    }

    fun startDictation() {
        if (Build.VERSION.SDK_INT < 31 || !voiceAvailable) return
        message = ""
        try {
            val speech = recognizer.value ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also {
                recognizer.value = it
            }
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onError(error: Int) {
                    listening = false
                    message = "Ditado indisponível. Você pode digitar o nome."
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val transcript = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (transcript.isEmpty()) message = "Nenhum nome reconhecido."
                    else name = transcript
                }
            })
            listening = true
            speech.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            })
        } catch (exception: RuntimeException) {
            listening = false
            message = "Ditado indisponível. Você pode digitar o nome."
        }
    }

    val requestMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startDictation()
        else message = "Sem acesso ao microfone. Você pode digitar o nome."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nova categoria") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; message = "" },
                    label = { Text("Nome da categoria") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (voiceAvailable) {
                    TextButton(enabled = !listening, onClick = {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            startDictation()
                        } else {
                            requestMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }) {
                        Icon(painterResource(R.drawable.cofre_microphone), contentDescription = null)
                        Text(if (listening) "Ouvindo…" else "Ditar nome")
                    }
                }
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank() && !listening, onClick = {
                try {
                    if (store.addCategory(name)) onDismiss()
                    else message = "Já existe uma categoria com esse nome."
                } catch (exception: java.io.IOException) {
                    message = "Não foi possível salvar a categoria."
                }
            }) { Text("Criar categoria") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
