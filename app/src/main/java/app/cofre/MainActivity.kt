package app.cofre

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.io.File

class MainActivity : ComponentActivity() {
    private val store by lazy { VaultStore(File(filesDir, "vault.bin")) }
    private var leftAt = 0L
    private var pendingLogin by mutableStateOf<LoginCandidate?>(null)
    private val handler = Handler(Looper.getMainLooper())
    private val clearLogin = Runnable { pendingLogin = null }
    private val lockVault = Runnable { store.lock() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bloqueia capturas de tela e a miniatura em "apps recentes".
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        enableEdgeToEdge()
        acceptLogin(intent)
        setContent { CofreTheme { Root(store, pendingLogin) { pendingLogin = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptLogin(intent)
    }

    private fun acceptLogin(intent: Intent) {
        val login = PendingAutofill.take(intent.getStringExtra(PendingAutofill.TICKET)) ?: return
        handler.removeCallbacks(clearLogin)
        pendingLogin = login
        handler.postDelayed(clearLogin, 120_000)
    }

    override fun onDestroy() {
        handler.removeCallbacks(clearLogin)
        handler.removeCallbacks(lockVault)
        store.lock()
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
        handler.postDelayed(lockVault, 60_000)
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(lockVault)
        // Bloqueia se o app ficou mais de 1 minuto em segundo plano.
        if (leftAt != 0L && SystemClock.elapsedRealtime() - leftAt > 60_000) store.lock()
    }
}

@Composable
fun CofreTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
