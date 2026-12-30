package com.iltonnet.botskins

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.iltonnet.botskins.automation.ReminderWorker
import com.iltonnet.botskins.automation.WebViewAutomationEngine
import com.iltonnet.botskins.data.AppSettings
import com.iltonnet.botskins.data.AppUpdateInfo
import com.iltonnet.botskins.data.AuthResult
import com.iltonnet.botskins.data.ErrorLogStore
import com.iltonnet.botskins.data.LocalStore
import com.iltonnet.botskins.data.SiteId
import com.iltonnet.botskins.data.SkinReward
import com.iltonnet.botskins.data.SupabaseClient
import com.iltonnet.botskins.data.UpdateChecker
import com.iltonnet.botskins.data.UserSession
import com.iltonnet.botskins.ui.AdminScreen
import com.iltonnet.botskins.ui.Ambar
import com.iltonnet.botskins.ui.AuthScreen
import com.iltonnet.botskins.ui.BiometricLockScreen
import com.iltonnet.botskins.ui.BotSkinsTheme
import com.iltonnet.botskins.ui.BotaoColetar
import com.iltonnet.botskins.ui.CardSkin
import com.iltonnet.botskins.ui.Contorno
import com.iltonnet.botskins.ui.ErrorLogsDialog
import com.iltonnet.botskins.ui.Fundo
import com.iltonnet.botskins.ui.PendingApprovalScreen
import com.iltonnet.botskins.ui.Pronto
import com.iltonnet.botskins.ui.Raridade
import com.iltonnet.botskins.ui.ReportBugDialog
import com.iltonnet.botskins.ui.Superficie
import com.iltonnet.botskins.ui.Texto
import com.iltonnet.botskins.ui.TextoFraco
import com.iltonnet.botskins.ui.canUseDeviceAuth
import com.iltonnet.botskins.ui.launchBiometricAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : FragmentActivity() {

    private var autoCollectTrigger = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderWorker.ensureChannel(this)
        if (intent?.getBooleanExtra(ReminderWorker.EXTRA_AUTO_COLLECT, false) == true) {
            autoCollectTrigger.value = true
        }

        setContent {
            BotSkinsTheme {
                BotSkinsApp(
                    activity = this,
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
    activity: FragmentActivity,
    autoCollectRequested: Boolean,
    onAutoCollectConsumed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { LocalStore(context) }
    val errorLogs = remember { ErrorLogStore(context) }
    val supabase = remember { SupabaseClient(context) }
    val updateChecker = remember { UpdateChecker() }
    val engine = remember { WebViewAutomationEngine(store, errorLogs) }

    var userSession by remember { mutableStateOf(supabase.getSavedSession()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(store.getSettings()) }
    var isBiometricUnlocked by remember { mutableStateOf(!settings.enableBiometricLock) }
    var biometricError by remember { mutableStateOf("") }
    var rewards by remember { mutableStateOf(store.getRewards()) }
    var isCollecting by remember { mutableStateOf(false) }
    var ticker by remember { mutableIntStateOf(0) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var showReportDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    val liveLogs = remember { mutableStateListOf<String>() }

    // Permissão de notificação, verificação automática de atualização e validação de sessão Supabase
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
        launch {
            val saved = userSession
            if (saved != null && supabase.isConfigured()) {
                val res = supabase.refreshAndCheckAccess(saved)
                if (res is AuthResult.Success) {
                    userSession = res.session
                }
            }
        }
        while (true) {
            delay(30_000L)
            ticker++
        }
    }

    // Pop-up automático se houver versão mais nova no GitHub Releases (download + instalação direto no app)
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var updateStatusMsg by remember { mutableStateOf("") }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }

    availableUpdate?.let { update ->
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) availableUpdate = null },
            containerColor = Superficie,
            title = { Text("🚀 Nova atualização (${update.latestVersion})", color = Texto, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(update.releaseNotes, fontSize = 13.sp, color = Texto)
                    if (isDownloadingUpdate) {
                        Text(
                            "Baixando atualização... $downloadProgress%",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Ambar
                        )
                        LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = Ambar
                        )
                    } else if (updateStatusMsg.isNotBlank()) {
                        Text(updateStatusMsg, fontSize = 12.sp, color = Ambar)
                    } else {
                        Text(
                            "O download e a instalação acontecem direto por aqui, mantendo seus logins, histórico e Telegram.",
                            fontSize = 12.sp,
                            color = TextoFraco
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
                        Text("Agora não", color = TextoFraco)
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

    fun startSyncCooldowns() {
        if (isCollecting) return
        isCollecting = true
        liveLogs.clear()
        liveLogs.add("🔄 Verificando tempo real restante nos sites...")
        scope.launch {
            try {
                engine.syncCooldowns(sharedWebView, settings) { msg ->
                    liveLogs.add(msg)
                }
                ticker++
                if (settings.enableReminder24h) {
                    val delayMs = store.getNextAvailableDelayMs(settings)
                    ReminderWorker.scheduleNext(context, delayMs)
                }
            } catch (e: Exception) {
                liveLogs.add("❌ Erro ao sincronizar: ${e.message}")
            } finally {
                isCollecting = false
            }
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
                errorLogs.addLog("APP / COLETA", e.message ?: "Erro desconhecido")
            } finally {
                isCollecting = false
            }
        }
    }

    LaunchedEffect(autoCollectRequested) {
        if (autoCollectRequested && (!supabase.isConfigured() || userSession?.isActive == true)) {
            selectedTab = 0
            onAutoCollectConsumed()
            delay(800L)
            startCollection()
        }
    }

    // Controle de acesso via Supabase (quando configurado no build)
    if (supabase.isConfigured()) {
        val currentSession = userSession
        if (currentSession == null) {
            AuthScreen(
                supabase = supabase,
                onAuthenticated = { logged ->
                    userSession = logged
                    if (logged.displayName.isNotBlank()) {
                        settings = settings.copy(userLabel = logged.displayName)
                        store.saveSettings(settings)
                    }
                }
            )
            return
        }
        if (!currentSession.isActive) {
            PendingApprovalScreen(
                session = currentSession,
                supabase = supabase,
                onUpdated = { updated -> userSession = updated },
                onLogout = {
                    supabase.clearSession()
                    userSession = null
                }
            )
            return
        }
        if (settings.enableBiometricLock && !isBiometricUnlocked && canUseDeviceAuth(activity)) {
            BiometricLockScreen(
                email = currentSession.email,
                errorMsg = biometricError,
                onUnlockClick = {
                    biometricError = ""
                    launchBiometricAuth(
                        activity = activity,
                        onSuccess = { isBiometricUnlocked = true },
                        onError = { err -> biometricError = err }
                    )
                },
                onSwitchAccount = {
                    supabase.clearSession()
                    userSession = null
                    isBiometricUnlocked = true
                }
            )
            return
        }
    }

    if (showReportDialog) {
        ReportBugDialog(
            session = userSession,
            supabase = supabase,
            errorLogs = errorLogs,
            onDismiss = { showReportDialog = false }
        )
    }

    if (showLogsDialog) {
        ErrorLogsDialog(
            logs = errorLogs.getLogs(),
            onClear = {
                errorLogs.clearLogs()
                showLogsDialog = false
            },
            onDismiss = { showLogsDialog = false }
        )
    }

    Scaffold(
        containerColor = Fundo,
        bottomBar = {
            NavigationBar(containerColor = Superficie) {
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
                    icon = { Icon(Icons.Default.History, contentDescription = "Inventário") },
                    label = { Text("Inventário") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Ajustes") },
                    label = { Text("Ajustes") }
                )
                if (userSession?.isAdmin == true) {
                    NavigationBarItem(
                        selected = selectedTab == 4,
                        onClick = { selectedTab = 4 },
                        icon = { Icon(Icons.Default.AdminPanelSettings, contentDescription = "Admin") },
                        label = { Text("Admin") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Fundo)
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
                    onSyncCooldowns = { startSyncCooldowns() },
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

                1 -> LoginBrowserScreen()

                2 -> HistoryScreen(rewards = rewards)

                3 -> SettingsScreen(
                    initialSettings = settings,
                    session = userSession,
                    biometricAvailable = canUseDeviceAuth(activity),
                    errorLogsCount = errorLogs.getLogs().size,
                    onSave = { updated ->
                        settings = updated
                        store.saveSettings(updated)
                        if (updated.enableReminder24h) {
                            ReminderWorker.scheduleNext(context, store.getNextAvailableDelayMs(updated))
                        } else {
                            ReminderWorker.cancel(context)
                        }
                    },
                    onOpenReport = { showReportDialog = true },
                    onOpenLogs = { showLogsDialog = true },
                    onLogout = {
                        supabase.clearSession()
                        userSession = null
                    }
                )

                4 -> {
                    val adminSession = userSession
                    if (adminSession != null && adminSession.isAdmin) {
                        AdminScreen(session = adminSession, supabase = supabase)
                    }
                }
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
    onSyncCooldowns: () -> Unit,
    onToggleSite: (SiteId, Boolean) -> Unit,
    onResetCooldown: (SiteId) -> Unit
) {
    val _tick = ticker
    val totalValue = remember(rewards) { rewards.sumOf { it.valueFloat ?: 0.0 } }
    val readyCount = SiteId.entries.count { settings.isSiteEnabled(it) && store.canCollectNow(it) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "BOT SKINS",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Texto,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Coleta diária CS2 • ${settings.userLabel}",
                        fontSize = 12.sp,
                        color = TextoFraco
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Superficie)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        fontSize = 11.sp,
                        color = Ambar,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Superficie),
                border = BorderStroke(1.dp, Contorno),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Skins coletadas", fontSize = 12.sp, color = TextoFraco)
                        Text("${rewards.size}", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Texto)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Valor acumulado", fontSize = 12.sp, color = TextoFraco)
                        Text(
                            text = "R$ ${String.format(Locale.US, "%.2f", totalValue)}",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = Ambar
                        )
                    }
                }
            }
        }

        item {
            BotaoColetar(
                coletando = isCollecting,
                prontas = readyCount,
                onClick = onStartCollect
            )
            if (isCollecting) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = Ambar,
                    trackColor = Contorno
                )
            }
        }

        if (isCollecting) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Superficie),
                    border = BorderStroke(1.dp, Contorno),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Navegador ao vivo", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Texto)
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
                    colors = CardDefaults.cardColors(containerColor = Superficie),
                    border = BorderStroke(1.dp, Contorno),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Atividade recente", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Ambar)
                        liveLogs.takeLast(6).forEach { line ->
                            Text(line, fontSize = 12.sp, color = Texto)
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Caixas configuradas (24h)",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = Texto
                )
                TextButton(
                    onClick = onSyncCooldowns,
                    enabled = !isCollecting
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = Ambar, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sincronizar", fontSize = 12.sp, color = Ambar)
                }
            }
        }

        items(SiteId.entries) { site ->
            val remMs = store.getRemainingCooldownMs(site)
            val enabled = settings.isSiteEnabled(site)
            val isReady = enabled && remMs == 0L

            Card(
                colors = CardDefaults.cardColors(containerColor = Superficie),
                border = BorderStroke(1.dp, if (isReady) Pronto.copy(alpha = 0.45f) else Contorno),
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
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        !enabled -> Contorno
                                        isReady -> Pronto
                                        else -> Ambar
                                    }
                                )
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(site.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Texto)
                            val statusText = when {
                                !enabled -> "Desativado"
                                isReady -> "Pronta para coletar"
                                else -> "Faltam ${formatDuration(remMs)}"
                            }
                            Text(
                                text = statusText,
                                fontSize = 12.sp,
                                color = if (isReady) Pronto else TextoFraco
                            )
                        }
                    }
                    if (remMs > 0L) {
                        IconButton(onClick = { onResetCooldown(site) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Resetar cooldown", tint = TextoFraco)
                        }
                    }
                    Switch(checked = enabled, onCheckedChange = { onToggleSite(site, it) })
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginBrowserScreen() {
    val context = LocalContext.current
    val quickLinks = remember {
        listOf(
            "Steam" to "https://steamcommunity.com/login/home/",
            "CSGO-SKINS" to "https://csgo-skins.com/case/daily-case",
            "CS2 Case" to "https://csgo-skins.com/case/cs2-case",
            "Skin.Club" to "https://skin.club/pt/cases/open/lvl-3",
            "Key-Drop" to "https://key-drop.com/pt/daily-case/level/0"
        )
    }
    var selectedLink by remember { mutableStateOf(quickLinks[1].first) }
    var loadProgress by remember { mutableIntStateOf(0) }
    val webViewsMap = remember { mutableMapOf<String, WebView>() }

    fun getOrCreateWebView(label: String, url: String): WebView {
        return webViewsMap.getOrPut(label) {
            WebView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    cacheMode = WebSettings.LOAD_DEFAULT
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
                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        super.onPageFinished(view, finishedUrl)
                        CookieManager.getInstance().flush()
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        if (selectedLink == label) {
                            loadProgress = newProgress
                        }
                    }
                }
                loadUrl(url)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Fundo)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(quickLinks) { (label, _) ->
                    FilterChip(
                        selected = selectedLink == label,
                        onClick = {
                            if (selectedLink != label) {
                                selectedLink = label
                                loadProgress = webViewsMap[label]?.progress ?: 10
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }
            IconButton(
                onClick = {
                    val currentWv = webViewsMap[selectedLink]
                    if (currentWv != null) {
                        loadProgress = 10
                        currentWv.stopLoading()
                        currentWv.reload()
                    }
                }
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Recarregar página", tint = TextoFraco)
            }
        }

        if (loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = Ambar,
                trackColor = Contorno
            )
        }

        AndroidView(
            factory = { ctx -> FrameLayout(ctx) },
            update = { container ->
                val targetUrl = quickLinks.first { it.first == selectedLink }.second
                val activeWv = getOrCreateWebView(selectedLink, targetUrl)
                if (activeWv.parent == null) {
                    container.addView(activeWv)
                }
                for ((label, wv) in webViewsMap) {
                    if (label == selectedLink) {
                        if (wv.visibility != View.VISIBLE) {
                            wv.visibility = View.VISIBLE
                            wv.onResume()
                        }
                    } else if (wv.visibility != View.GONE) {
                        wv.visibility = View.GONE
                        wv.onPause()
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
private fun HistoryScreen(rewards: List<SkinReward>) {
    val dateFmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    var selectedSiteFilter by remember { mutableStateOf("Todos") }
    val sites = remember(rewards) {
        listOf("Todos") + rewards.map { it.siteName }.distinct()
    }
    val filtered = remember(rewards, selectedSiteFilter) {
        if (selectedSiteFilter == "Todos") rewards
        else rewards.filter { it.siteName == selectedSiteFilter }
    }

    if (rewards.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("🔫", fontSize = 36.sp)
                Text("Nenhuma skin coletada ainda", color = Texto, fontWeight = FontWeight.SemiBold)
                Text("Toque em 'Coletar agora' na aba Início.", color = TextoFraco, fontSize = 13.sp)
            }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(2) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Inventário (${filtered.size})",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Texto
                )
                if (sites.size > 2) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(sites) { site ->
                            FilterChip(
                                selected = selectedSiteFilter == site,
                                onClick = { selectedSiteFilter = site },
                                label = { Text(site, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        }

        items(filtered) { reward ->
            val shortOrigin = reward.siteName
                .replace("CSGO-SKINS ", "")
                .replace("(", "")
                .replace(")", "")
            CardSkin(
                nome = reward.fullName,
                imagem = reward.imageUrl,
                desgaste = reward.rarity,
                raridade = Raridade.fromText(reward.rarityTier),
                floatValue = reward.floatValue,
                origem = shortOrigin,
                data = dateFmt.format(Date(reward.timestampMs)),
                valor = reward.valueDisplay
            )
        }
    }
}

@Composable
private fun SettingsScreen(
    initialSettings: AppSettings,
    session: UserSession?,
    biometricAvailable: Boolean,
    errorLogsCount: Int,
    onSave: (AppSettings) -> Unit,
    onOpenReport: () -> Unit,
    onOpenLogs: () -> Unit,
    onLogout: () -> Unit
) {
    var userLabel by remember { mutableStateOf(initialSettings.userLabel) }
    var autoSwapNick by remember { mutableStateOf(initialSettings.autoSwapCs2Nick) }
    var reminder24h by remember { mutableStateOf(initialSettings.enableReminder24h) }
    var biometricLock by remember { mutableStateOf(initialSettings.enableBiometricLock) }
    var feedback by remember { mutableStateOf("") }

    fun buildUpdated() = initialSettings.copy(
        userLabel = userLabel.ifBlank { "Jogador" },
        autoSwapCs2Nick = autoSwapNick,
        enableReminder24h = reminder24h,
        enableBiometricLock = biometricLock
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Ajustes", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Texto)

        if (session != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Superficie),
                border = BorderStroke(1.dp, Contorno),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Conta", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Ambar)
                    Text(session.email, fontWeight = FontWeight.Medium, color = Texto)
                    Text(
                        "Status: Ativo • Plano: ${session.plan}" + if (session.isAdmin) " • ADMIN" else "",
                        fontSize = 12.sp,
                        color = if (session.isAdmin) Ambar else Pronto
                    )
                    if (biometricAvailable) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Desbloqueio por Digital / Facial / PIN", fontWeight = FontWeight.Medium, color = Texto)
                                Text("Pede a biometria ou senha do celular ao abrir o app.", fontSize = 12.sp, color = TextoFraco)
                            }
                            Switch(
                                checked = biometricLock,
                                onCheckedChange = {
                                    biometricLock = it
                                    onSave(buildUpdated().copy(enableBiometricLock = it))
                                }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onLogout,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Sair da conta", color = TextoFraco)
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Superficie),
            border = BorderStroke(1.dp, Contorno),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Perfil & Automação", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Ambar)

                OutlinedTextField(
                    value = userLabel,
                    onValueChange = { userLabel = it },
                    label = { Text("Nome do perfil") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Trocar e restaurar nick 'SKINS'", fontWeight = FontWeight.Medium, color = Texto)
                        Text("Adiciona SKINS para abrir a CS2 Case e volta o original.", fontSize = 12.sp, color = TextoFraco)
                    }
                    Switch(checked = autoSwapNick, onCheckedChange = { autoSwapNick = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Lembrete diário (24h)", fontWeight = FontWeight.Medium, color = Texto)
                        Text("Avisa no celular quando as caixas liberarem.", fontSize = 12.sp, color = TextoFraco)
                    }
                    Switch(checked = reminder24h, onCheckedChange = { reminder24h = it })
                }

                Button(
                    onClick = {
                        onSave(buildUpdated())
                        feedback = "✅ Configurações salvas!"
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Salvar alterações", fontWeight = FontWeight.Bold)
                }

                if (feedback.isNotBlank()) {
                    Text(feedback, fontSize = 13.sp, color = Pronto)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Superficie),
            border = BorderStroke(1.dp, Contorno),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Suporte & Report de Erros", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Ambar)
                Text(
                    "Encontrou alguma falha em algum site ou na coleta? Envie um report com os logs automáticos para análise.",
                    fontSize = 12.sp,
                    color = TextoFraco
                )
                Button(
                    onClick = onOpenReport,
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Reportar um problema", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onOpenLogs,
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Ver Log de Erros ($errorLogsCount)")
                }
            }
        }

        Text(
            text = "Bot Skins v${BuildConfig.VERSION_NAME} • Atualização automática in-app",
            fontSize = 11.sp,
            color = TextoFraco
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(1L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return String.format(Locale.getDefault(), "%02dh%02dm", h, m)
}
