package app.cofre

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Root(store: VaultStore) {
    if (store.unlocked) Home(store) else LockScreen(store)
}

@Composable
fun LockScreen(store: VaultStore) {
    val first = remember { !store.exists() }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Cofre", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            if (first) "Crie uma senha mestra. Ela protege tudo e não pode ser recuperada se você esquecer."
            else "Digite a senha mestra para abrir.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = pw, onValueChange = { pw = it }, label = { Text("Senha mestra") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        if (first) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = pw2, onValueChange = { pw2 = it }, label = { Text("Repita a senha mestra") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    err = withContext(Dispatchers.Default) {
                        if (first) when {
                            pw.length < 8 -> "Use pelo menos 8 caracteres."
                            pw != pw2 -> "As senhas não coincidem."
                            else -> { store.create(pw.toCharArray()); "" }
                        } else if (store.open(pw.toCharArray())) "" else "Senha mestra incorreta."
                    }
                    busy = false
                }
            },
            enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text(if (busy) "Aguarde…" else if (first) "Criar cofre" else "Abrir cofre") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(store: VaultStore) {
    var tab by remember { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cofre", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { store.lock() }) {
                        Icon(Icons.Default.Lock, contentDescription = "Bloquear")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Refresh, null) }, label = { Text("Gerar") }
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Lock, null) }, label = { Text("Cofre (${store.items.size})") }
                )
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 0) GeneratorTab(store) else VaultTab(store)
        }
    }
}

@Composable
fun GeneratorTab(store: VaultStore) {
    val ctx = LocalContext.current
    var len by remember { mutableFloatStateOf(20f) }
    var up by remember { mutableStateOf(true) }
    var lo by remember { mutableStateOf(true) }
    var num by remember { mutableStateOf(true) }
    var sym by remember { mutableStateOf(true) }
    var amb by remember { mutableStateOf(false) }
    var nonce by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    val n = len.toInt()
    val sets = remember(up, lo, num, sym, amb) { Gen.sets(up, lo, num, sym, amb) }
    val pw = remember(n, sets, nonce) { Gen.password(n, sets) }
    val bits = Gen.bits(n, sets)
    val level = when { bits < 40 -> "Fraca"; bits < 60 -> "Razoável"; bits < 80 -> "Forte"; else -> "Excelente" }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    pw,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.heightIn(min = 90.dp)
                )
                LinearProgressIndicator(
                    progress = { (bits / 100f).coerceIn(0.1f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
                Text("$level · cerca de $bits bits de entropia", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { nonce++ }, modifier = Modifier.weight(1f)) { Text("Gerar outra") }
                    Button(onClick = { copySecret(ctx, pw, "Senha copiada") }, modifier = Modifier.weight(1f)) { Text("Copiar") }
                }
            }
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Tamanho"); Text("$n", fontWeight = FontWeight.Bold)
                }
                Slider(value = len, onValueChange = { len = it }, valueRange = 8f..64f, steps = 55)
                Opt("Letras maiúsculas", up) { up = it }
                Opt("Letras minúsculas", lo) { lo = it }
                Opt("Números", num) { num = it }
                Opt("Símbolos", sym) { sym = it }
                Opt("Evitar caracteres parecidos (0, O, l, 1)", amb) { amb = it }
            }
        }
        Button(onClick = { saving = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Salvar no cofre")
        }
    }

    if (saving) {
        var site by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Salvar no cofre") },
            text = {
                Column {
                    OutlinedTextField(site, { site = it }, label = { Text("Site ou app") }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(user, { user = it }, label = { Text("Usuário ou e-mail") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (site.isNotBlank()) {
                        store.add(site.trim(), user.trim(), pw)
                        saving = false
                        android.widget.Toast.makeText(ctx, "Salva no cofre", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun Opt(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun VaultTab(store: VaultStore) {
    var q by remember { mutableStateOf("") }
    val list = store.items.filter { (it.site + " " + it.user).contains(q, ignoreCase = true) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = q, onValueChange = { q = it }, placeholder = { Text("Buscar no cofre") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (store.items.isEmpty()) "Cofre vazio. Gere uma senha e toque em Salvar no cofre."
                    else "Nada encontrado para essa busca.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(list, key = { it.id }) { EntryCard(store, it) }
            }
        }
    }
}

@Composable
private fun EntryCard(store: VaultStore, e: Entry) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(e.site, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            if (e.user.isNotEmpty()) Text(e.user, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (shown) e.pw else "••••••••••••",
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(vertical = 10.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { shown = !shown }) { Text(if (shown) "Ocultar" else "Mostrar") }
                Button(onClick = { copySecret(ctx, e.pw, "Senha copiada") }) { Text("Copiar") }
                TextButton(onClick = { if (confirm) store.remove(e.id) else confirm = true }) {
                    Text(if (confirm) "Confirmar" else "Excluir", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
