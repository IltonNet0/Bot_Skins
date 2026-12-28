package com.iltonnet.botskins

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.iltonnet.botskins.automation.ReminderWorker
import com.iltonnet.botskins.automation.WebViewAutomationEngine
import com.iltonnet.botskins.data.AppSettings
import com.iltonnet.botskins.data.AppUpdateInfo
import com.iltonnet.botskins.data.LocalStore
import com.iltonnet.botskins.data.SiteId
import com.iltonnet.botskins.data.SkinReward
import com.iltonnet.botskins.data.TelegramClient
import com.iltonnet.botskins.data.UpdateChecker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DarkPalette = darkColorScheme(
    primary = Color(0xFF00E676),
    onPrimary = Color(0xFF062111),
    secondary = Color(0xFF40C4FF),
    background = Color(0xFF0D1117),
    surface = Color(0xFF161B22),
    surfaceVariant = Color(0xFF21262D),
    onBackground = Color(0xFFE6EDF3),
    onSurface = Color(0xFFE6EDF3)
)

class MainActivity : ComponentActivity() {

    private var autoCollectTrigger = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderWorker.ensureChannel(this)
        if (intent?.getBooleanExtra(ReminderWorker.EXTRA_AUTO_COLLECT, false) == true) {
            autoCollectTrigger.value = true
        }

        setContent {
            MaterialTheme(colorScheme = DarkPalette) {
                BotSkinsApp(
                    autoCollectRequested = autoCollectTrigger.value,
                    onAutoCollectConsumed = { autoCollectTrigger.value = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(ReminderWorker.EXTRA_AUTO_COLLECT, false)) {
            autoCollectTrigger.value = true
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BotSkinsApp(
    autoCollectRequested: Boolean,
    onAutoCollectConsumed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { LocalStore(context) }
    val telegram = remember { TelegramClient() }
    val updateChecker = remember { UpdateChecker() }
    val engine = remember { WebViewAutomationEngine(store, telegram) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(store.getSettings()) }
    var rewards by remember { mutableStateOf(store.getRewards()) }
    var isCollecting by remember { mutableStateOf(false) }
    var ticker by remember { mutableIntStateOf(0) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    val liveLogs = remember { mutableStateListOf<String>() }

    // Permissão de notificação no Android 13+ e verificação automática de atualização ao abrir
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        launch {
            availableUpdate = updateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
        }
        // Atualiza contagem regressiva a cada 30s
        while (true) {
            delay(30_000L)
            ticker++
        }
    }

    // Pop-up automático se houver versão mais nova no GitHub Releases (download + instalação direto no app)
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var updateStatusMsg by remember { mutableStateOf("") }
    var downloadedApkFile by remember { mutableStateOf<java.io.File?>(null) }

    availableUpdate?.let { update ->
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) availableUpdate = null },
            title = { Text("🚀 Nova atualização (${update.latestVersion})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(update.releaseNotes, fontSize = 13.sp)
                    if (isDownloadingUpdate) {
                        Text("Baixando atualização... $downloadProgress%", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (updateStatusMsg.isNotBlank()) {
                        Text(updateStatusMsg, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    } else {
                        Text(
                            "O download e a instalação acontecem direto por aqui, mantendo seus logins, histórico e Telegram.",
                            fontSize = 12.sp,
                            color = Color(0xFF8B949E)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isDownloadingUpdate,
                    onClick = {
                        val existingFile = downloadedApkFile
                        if (existingFile != null && existingFile.exists()) {
                            val launched = updateChecker.installApk(context, existingFile)
                            if (launched) {
                                availableUpdate = null
                            } else {
                                updateStatusMsg = "Ative 'Permitir desta fonte' e toque novamente em Instalar."
                            }
                            return@Button
                        }
                        isDownloadingUpdate = true
                        downloadProgress = 0
                        updateStatusMsg = ""
                        scope.launch {
                            val file = updateChecker.downloadApk(context, update.downloadUrl) { pct ->
                                downloadProgress = pct
                            }
                            isDownloadingUpdate = false
                            if (file != null) {
                                downloadedApkFile = file
                                val launched = updateChecker.installApk(context, file)
                                if (launched) {
                                    availableUpdate = null
                                } else {
                                    updateStatusMsg = "Ative 'Permitir desta fonte' na tela que abriu e volte aqui para tocar em Instalar."
                                }
                            } else {
                                updateStatusMsg = "❌ Falha ao baixar atualização. Tente novamente."
                            }
                        }
                    }
                ) {
                    Text(
                        when {
                            isDownloadingUpdate -> "Baixando..."
                            downloadedApkFile != null -> "Instalar agora"
                            else -> "Atualizar agora"
                        }
                    )
                }
            },
            dismissButton = {
                if (!isDownloadingUpdate) {
                    TextButton(onClick = { availableUpdate = null }) {
                        Text("Agora não")
                    }
                }
            }
        )
    }

    // WebView único e persistente compartilhado entre Login e Coleta
    val sharedWebView = remember {
        WebView(context).apply {
            this.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                javaScriptCanOpenWindowsAutomatically = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                userAgentString = userAgentString.replace("; wv", "")
            }
            val wv = this
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(wv, true)
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    CookieManager.getInstance().flush()
                }
            }
            webChromeClient = WebChromeClient()
            loadUrl("https://csgo-skins.com/case/daily-case")
        }
    }

    fun startCollection() {
        if (isCollecting) return
        isCollecting = true
        liveLogs.clear()
        liveLogs.add("🚀 Iniciando coleta automática...")
        scope.launch {
            try {
                engine.runAll(sharedWebView, settings) { msg ->
                    liveLogs.add(msg)
                }
                rewards = store.getRewards()
                ticker++
                if (settings.enableReminder24h) {
                    val delayMs = store.getNextAvailableDelayMs(settings)
                    ReminderWorker.scheduleNext(context, delayMs)
                    liveLogs.add("⏰ Próximo lembrete agendado para ${formatDuration(delayMs)}.")
                }
            } catch (e: Exception) {
                liveLogs.add("❌ Erro: ${e.message}")
                telegram.sendError(settings, "APP / COLETA", e.message ?: "Erro desconhecido")
            } finally {
                isCollecting = false
            }
        }
    }

    // Se o usuário tocou na notificação de 24h, inicia a coleta automaticamente
    LaunchedEffect(autoCollectRequested) {
        if (autoCollectRequested) {
            selectedTab = 0
            onAutoCollectConsumed()
            delay(800L)
            startCollection()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF161B22)) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Início") },
                    label = { Text("Início") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Language, contentDescription = "Login") },
                    label = { Text("Login") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = {
                        rewards = store.getRewards()
                        selectedTab = 2
                    },
                    icon = { Icon(Icons.Default.History, contentDescription = "Histórico") },
                    label = { Text("Histórico") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Ajustes") },
                    label = { Text("Ajustes") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> DashboardScreen(
                    settings = settings,
                    rewards = rewards,
                    store = store,
                    ticker = ticker,
                    isCollecting = isCollecting,
                    liveLogs = liveLogs,
                    webView = sharedWebView,
                    onStartCollect = { startCollection() },
                    onToggleSite = { site, enabled ->
                        settings = when (site) {
                            SiteId.CSGOSKINS_DAILY -> settings.copy(enableDailyCase = enabled)
                            SiteId.CSGOSKINS_CS2 -> settings.copy(enableCs2Case = enabled)
                            SiteId.SKINCLUB_LVL3 -> settings.copy(enableSkinClub = enabled)
                            SiteId.KEYDROP_LVL0 -> settings.copy(enableKeyDrop = enabled)
                        }
                        store.saveSettings(settings)
                    },
                    onResetCooldown = { site ->
                        store.resetCooldown(site)
                        ticker++
                    }
                )

                1 -> LoginBrowserScreen(webView = sharedWebView)

                2 -> HistoryScreen(rewards = rewards)

                3 -> SettingsScreen(
                    initialSettings = settings,
                    onSave = { updated ->
                        settings = updated
                        store.saveSettings(updated)
                        if (updated.enableReminder24h) {
                            ReminderWorker.scheduleNext(context, store.getNextAvailableDelayMs(updated))
                        } else {
                            ReminderWorker.cancel(context)
                        }
                    },
                    onTestTelegram = { current, onResult ->
                        scope.launch {
                            val ok = telegram.sendMessage(
                                current.telegramToken,
                                current.telegramChatId,
                                current.telegramMainThreadId,
                                "✅ <b>Bot Skins Android conectado com sucesso!</b>"
                            )
                            onResult(if (ok) "✅ Mensagem enviada ao Telegram!" else "❌ Falha ao enviar. Confira Token/Chat ID.")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun DashboardScreen(
    settings: AppSettings,
    rewards: List<SkinReward>,
    store: LocalStore,
    ticker: Int,
    isCollecting: Boolean,
    liveLogs: List<String>,
    webView: WebView,
    onStartCollect: () -> Unit,
    onToggleSite: (SiteId, Boolean) -> Unit,
    onResetCooldown: (SiteId) -> Unit
) {
    // força recomposição quando ticker mudar
    val _tick = ticker
    val totalValue = remember(rewards) { rewards.sumOf { it.valueFloat ?: 0.0 } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "🎮 Bot Skins",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Coleta diária automática pelo celular (IP residencial)",
                fontSize = 13.sp,
                color = Color(0xFF8B949E)
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Skins coletadas", fontSize = 12.sp, color = Color(0xFF8B949E))
                        Text("${rewards.size}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Total acumulado", fontSize = 12.sp, color = Color(0xFF8B949E))
                        Text(
                            text = String.format(Locale.US, "%.2f", totalValue),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = onStartCollect,
                enabled = !isCollecting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isCollecting) "Coletando skins..." else "Coletar Agora",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (isCollecting) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // Quando estiver coletando, exibe o WebView ao vivo para o usuário acompanhar ou clicar em Turnstile se aparecer
        if (isCollecting) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Navegador ao vivo", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        AndroidView(
                            factory = { webView },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                }
            }
        }

        if (liveLogs.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0B0F14)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Log da execução", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Color(0xFF8B949E))
                        Spacer(Modifier.height(6.dp))
                        liveLogs.takeLast(8).forEach { line ->
                            Text(line, fontSize = 12.sp, color = Color(0xFFD0D7DE))
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Sites configurados (cooldown 24h)",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(SiteId.entries) { site ->
            val remMs = store.getRemainingCooldownMs(site)
            val enabled = settings.isSiteEnabled(site)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(site.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        val statusText = when {
                            !enabled -> "Desativado"
                            remMs == 0L -> "🟢 Pronto para coletar"
                            else -> "⏳ Faltam ${formatDuration(remMs)}"
                        }
                        Text(statusText, fontSize = 12.sp, color = Color(0xFF8B949E))
                    }
                    if (remMs > 0L) {
                        IconButton(onClick = { onResetCooldown(site) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Resetar cooldown", tint = Color(0xFF8B949E))
                        }
                    }
                    Switch(checked = enabled, onCheckedChange = { onToggleSite(site, it) })
                }
            }
        }
    }
}

@Composable
private fun LoginBrowserScreen(webView: WebView) {
    val quickLinks = listOf(
        "Steam" to "https://steamcommunity.com/login/home/",
        "CSGO-SKINS" to "https://csgo-skins.com/case/daily-case",
        "CS2 Case" to "https://csgo-skins.com/case/cs2-case",
        "Skin.Club" to "https://skin.club/pt/cases/open/lvl-3",
        "Key-Drop" to "https://key-drop.com/pt/daily-case/level/0"
    )
    var selectedLink by remember { mutableStateOf(quickLinks[1].first) }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = "Faça login 1 vez na Steam e nos sites abaixo:",
                fontSize = 13.sp,
                color = Color(0xFF8B949E)
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(quickLinks) { (label, url) ->
                    FilterChip(
                        selected = selectedLink == label,
                        onClick = {
                            selectedLink = label
                            webView.loadUrl(url)
                        },
                        label = { Text(label) }
                    )
                }
            }
        }

        AndroidView(
            factory = { webView },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
private fun HistoryScreen(rewards: List<SkinReward>) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    if (rewards.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Nenhuma skin coletada ainda.", color = Color(0xFF8B949E))
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Histórico de Skins (${rewards.size})", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        items(rewards) { reward ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!reward.imageUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = reward.imageUrl,
                            contentDescription = reward.fullName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0D1117))
                                .padding(4.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(reward.fullName, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("${reward.siteName} • ${reward.rarity}", fontSize = 12.sp, color = Color(0xFF8B949E))
                        Text(dateFmt.format(Date(reward.timestampMs)), fontSize = 11.sp, color = Color(0xFF6E7681))
                    }
                    Text(
                        text = reward.valueDisplay,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    initialSettings: AppSettings,
    onSave: (AppSettings) -> Unit,
    onTestTelegram: (AppSettings, (String) -> Unit) -> Unit
) {
    var userLabel by remember { mutableStateOf(initialSettings.userLabel) }
    var autoSwapNick by remember { mutableStateOf(initialSettings.autoSwapCs2Nick) }
    var reminder24h by remember { mutableStateOf(initialSettings.enableReminder24h) }
    var token by remember { mutableStateOf(initialSettings.telegramToken) }
    var chatId by remember { mutableStateOf(initialSettings.telegramChatId) }
    var mainThreadId by remember { mutableStateOf(initialSettings.telegramMainThreadId) }
    var errorThreadId by remember { mutableStateOf(initialSettings.telegramErrorThreadId) }
    var feedback by remember { mutableStateOf("") }

    fun buildUpdated() = initialSettings.copy(
        userLabel = userLabel.ifBlank { "Jogador" },
        autoSwapCs2Nick = autoSwapNick,
        enableReminder24h = reminder24h,
        telegramToken = token.trim(),
        telegramChatId = chatId.trim(),
        telegramMainThreadId = mainThreadId.trim(),
        telegramErrorThreadId = errorThreadId.trim()
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Configurações", fontSize = 22.sp, fontWeight = FontWeight.Bold)

        OutlinedTextField(
            value = userLabel,
            onValueChange = { userLabel = it },
            label = { Text("Nome do perfil (exibido nos relatórios)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Trocar e restaurar nick 'SKINS' na Steam", fontWeight = FontWeight.Medium)
                Text("Adiciona SKINS para abrir a CS2 Case e volta o original.", fontSize = 12.sp, color = Color(0xFF8B949E))
            }
            Switch(checked = autoSwapNick, onCheckedChange = { autoSwapNick = it })
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Notificação diária (24h)", fontWeight = FontWeight.Medium)
                Text("Avisa no celular quando as caixas liberarem.", fontSize = 12.sp, color = Color(0xFF8B949E))
            }
            Switch(checked = reminder24h, onCheckedChange = { reminder24h = it })
        }

        Spacer(Modifier.height(4.dp))
        Text("Notificações Telegram (Opcional)", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)

        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Telegram Bot Token") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = chatId,
            onValueChange = { chatId = it },
            label = { Text("Chat ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = mainThreadId,
                onValueChange = { mainThreadId = it },
                label = { Text("Tópico Principal") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = errorThreadId,
                onValueChange = { errorThreadId = it },
                label = { Text("Tópico de Erros") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    onSave(buildUpdated())
                    feedback = "✅ Configurações salvas!"
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Salvar")
            }
            OutlinedButton(
                onClick = {
                    val updated = buildUpdated()
                    onSave(updated)
                    feedback = "Enviando teste..."
                    onTestTelegram(updated) { msg -> feedback = msg }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Testar Telegram")
            }
        }

        if (feedback.isNotBlank()) {
            Text(feedback, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Bot Skins v${BuildConfig.VERSION_NAME} • Atualização automática via GitHub Releases",
            fontSize = 11.sp,
            color = Color(0xFF6E7681)
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(1L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return String.format(Locale.getDefault(), "%02dh%02dm", h, m)
}
