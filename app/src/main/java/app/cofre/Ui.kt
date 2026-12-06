package app.cofre

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val nightColors = darkColorScheme(
    primary = Color(0xFFC49AF6),
    onPrimary = Color(0xFF21122E),
    background = Color(0xFF17171D),
    onBackground = Color(0xFFF6F2FA),
    surface = Color(0xFF17171D),
    onSurface = Color(0xFFF6F2FA),
    onSurfaceVariant = Color(0xFFD2CADB),
    outline = Color(0xFF93869F),
    surfaceVariant = Color(0xFF26252E)
)

@Composable
fun Root(store: VaultStore, pendingLogin: LoginCandidate?, onLoginHandled: () -> Unit) {
    if (store.unlocked) MaterialTheme(colorScheme = nightColors) {
        Home(store)
        if (pendingLogin != null) key(pendingLogin) {
            var saveError by remember { mutableStateOf(false) }
            EntryDialog(
                store = store, title = "Salvar login", initialCat = "navegadores",
                initialPw = pendingLogin.password, initialSite = pendingLogin.site,
                initialUser = pendingLogin.username, revealInitialPassword = false,
                onDismiss = onLoginHandled,
                onSave = { category, site, user, password ->
                    try {
                        store.add(category, site, user, password)
                        onLoginHandled()
                    } catch (_: java.io.IOException) {
                        saveError = true
                    }
                }
            )
            if (saveError) AlertDialog(
                onDismissRequest = { saveError = false },
                text = { Text("Não foi possível salvar o login.") },
                confirmButton = { TextButton(onClick = { saveError = false }) { Text("OK") } }
            )
        }
    } else LockScreen(store)
}

@Composable
fun LockScreen(store: VaultStore) {
    val first = remember { !store.exists() }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var generatingMasterPhrase by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = nightColors

    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(
                Modifier.fillMaxSize().systemBarsPadding().imePadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier.widthIn(max = 440.dp).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(108.dp)
                    )
                    Text("Cofre", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    if (first) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Use uma frase que só você conhece ou gere uma frase aleatória.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    OutlinedTextField(
                        value = pw, onValueChange = { pw = it }, label = { Text("Senha mestra") },
                        singleLine = true,
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { visible = !visible }) {
                                Text(if (visible) "Ocultar" else "Mostrar")
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (first) {
                        TextButton(onClick = { generatingMasterPhrase = true }, enabled = !busy) {
                            Text("Gerar frase-senha")
                        }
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
                                        pw.length < VaultStore.MIN_MASTER_LENGTH -> "Use pelo menos ${VaultStore.MIN_MASTER_LENGTH} caracteres."
                                        pw != pw2 -> "As senhas não coincidem."
                                        else -> try {
                                            store.create(pw.toCharArray())
                                            ""
                                        } catch (_: java.io.IOException) {
                                            "Não foi possível criar o cofre."
                                        }
                                    } else if (store.open(pw.toCharArray())) "" else "Senha mestra incorreta."
                                }
                                busy = false
                            }
                        },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text(if (busy) "Aguarde…" else if (first) "Criar cofre" else "Desbloquear cofre") }
                    if (first) {
                        TextButton(onClick = { restoring = true }, enabled = !busy) {
                            Text("Restaurar backup")
                        }
                    } else BiometricUnlockButton(store)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Senhas salvas neste aparelho",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    if (generatingMasterPhrase) MaterialTheme(colorScheme = colors) {
        MasterPhraseDialog(
            onDismiss = { generatingMasterPhrase = false },
            onUse = { phrase ->
                pw = phrase
                pw2 = phrase
                err = ""
                generatingMasterPhrase = false
            }
        )
    }
    if (restoring) MaterialTheme(colorScheme = colors) {
        RestoreVaultDialog(store) { restoring = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(store: VaultStore) {
    var showGenerator by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cofre", fontWeight = FontWeight.Bold) },
                actions = {
                    CredentialOptions(store)
                    IconButton(onClick = { store.lock() }) {
                        Icon(Icons.Default.Lock, contentDescription = "Bloquear")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = !showGenerator, onClick = { showGenerator = false },
                    icon = { Icon(Icons.Default.Lock, null) }, label = { Text("Cofre (${store.items.size})") }
                )
                NavigationBarItem(
                    selected = showGenerator, onClick = { showGenerator = true },
                    icon = { Icon(Icons.Default.Refresh, null) }, label = { Text("Gerar") }
                )
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (showGenerator) GeneratorTab(store) else VaultTab(store)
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
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        Button(onClick = { copySecret(ctx, pw, "Senha copiada") }, modifier = Modifier.weight(1f)) { Text("Copiar") }
                    }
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
        EntryDialog(
            store = store,
            title = "Salvar no cofre", initialPw = pw, initialCat = "bancos",
            onDismiss = { saving = false },
            onSave = { c, s, u, p ->
                store.add(c, s, u, p)
                saving = false
                android.widget.Toast.makeText(ctx, "Salva no cofre", android.widget.Toast.LENGTH_SHORT).show()
            }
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

/** Diálogo para salvar senha: escolhe a categoria, o nome, o usuário e a senha (gerada ou digitada). */
@Composable
fun EntryDialog(
    store: VaultStore,
    title: String,
    initialPw: String,
    initialCat: String,
    onDismiss: () -> Unit,
    onSave: (cat: String, site: String, user: String, pw: String) -> Unit,
    initialSite: String = "",
    initialUser: String = "",
    revealInitialPassword: Boolean = initialPw.isNotEmpty()
) {
    var cat by remember { mutableStateOf(initialCat) }
    var site by remember { mutableStateOf(initialSite) }
    var user by remember { mutableStateOf(initialUser) }
    var pw by remember { mutableStateOf(initialPw) }
    var show by remember { mutableStateOf(revealInitialPassword) }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    store.categories.forEach { k ->
                        FilterChip(
                            selected = cat == k.id, onClick = { cat = k.id },
                            label = { Text("${k.emoji} ${k.label}") }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    site, { site = it; error = false }, label = { Text(store.categoryOf(cat).hint) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    user, { user = it }, label = { Text("Usuário, e-mail ou agência/conta") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    pw, { pw = it; error = false }, label = { Text("Senha") }, singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "Ocultar" else "Mostrar") } },
                    modifier = Modifier.fillMaxWidth()
                )
                if (error) {
                    Text("Informe o nome e a senha.", color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (site.isBlank() || pw.isEmpty()) error = true
                else onSave(cat, site.trim(), user.trim(), pw)
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
fun VaultTab(store: VaultStore) {
    var query by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf<String?>(null) }
    var addingPassword by remember { mutableStateOf(false) }
    var addingCategory by remember { mutableStateOf(false) }
    val selected = categoryId
    val enteredCategory = selected?.let(store::categoryOf)

    androidx.activity.compose.BackHandler(enabled = selected != null) {
        categoryId = null
        query = ""
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (enteredCategory != null) {
            TextButton(onClick = { categoryId = null; query = "" }) { Text("‹ Categorias") }
            Text("${enteredCategory.emoji}  ${enteredCategory.label}", style = MaterialTheme.typography.titleLarge)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Buscar no cofre") },
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        )

        val showingCategories = selected == null && query.isBlank()
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (showingCategories) {
                items(store.categories, key = { it.id }) { category ->
                    val count = store.items.count { it.cat == category.id }
                    ElevatedCard(onClick = { categoryId = category.id }, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val icon = when (category.id) {
                                "bancos" -> R.drawable.cofre_bancos
                                "casa" -> R.drawable.cofre_casa
                                "computador" -> R.drawable.cofre_computador
                                "google" -> R.drawable.cofre_google
                                "navegadores" -> R.drawable.cofre_navegadores
                                else -> R.drawable.cofre_outros
                            }
                            Icon(painterResource(icon), contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                            Text(category.label, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(if (count == 1) "1 senha" else "$count senhas",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("›", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = { addingCategory = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("+ Nova categoria")
                    }
                }
            } else {
                val matches = store.items.filter { entry ->
                    (selected == null || entry.cat == selected) &&
                        (entry.site + " " + entry.user).contains(query.trim(), ignoreCase = true)
                }
                if (matches.isEmpty()) {
                    item { Text(if (query.isBlank()) "Nenhuma senha nesta categoria." else "Nenhuma senha encontrada.") }
                }
                items(matches, key = { it.id }) { EntryCard(store, it) }
            }
        }
        Button(onClick = { addingPassword = true }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Text("+ Adicionar senha")
        }
    }

    if (addingCategory) {
        CategoryDialog(store = store, onDismiss = { addingCategory = false })
    }
    if (addingPassword) {
        EntryDialog(
            store = store, title = "Adicionar senha", initialPw = "", initialCat = selected ?: "bancos",
            onDismiss = { addingPassword = false },
            onSave = { c, s, u, p -> store.add(c, s, u, p); addingPassword = false }
        )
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
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    Button(onClick = { copySecret(ctx, e.pw, "Senha copiada") }) { Text("Copiar") }
                }
                TextButton(onClick = { if (confirm) store.remove(e.id) else confirm = true }) {
                    Text(if (confirm) "Confirmar" else "Excluir", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
