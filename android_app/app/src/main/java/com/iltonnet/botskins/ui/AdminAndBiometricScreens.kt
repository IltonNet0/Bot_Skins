package com.iltonnet.botskins.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.iltonnet.botskins.data.AdminBugReportItem
import com.iltonnet.botskins.data.AdminProfileItem
import com.iltonnet.botskins.data.SupabaseClient
import com.iltonnet.botskins.data.UserSession
import kotlinx.coroutines.launch

fun canUseDeviceAuth(activity: FragmentActivity): Boolean {
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val res = BiometricManager.from(activity).canAuthenticate(authenticators)
    return res == BiometricManager.BIOMETRIC_SUCCESS
}

fun launchBiometricAuth(
    activity: FragmentActivity,
    title: String = "Desbloquear Bot Skins",
    subtitle: String = "Use sua digital, reconhecimento facial ou senha do celular",
    onSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                ) {
                    onError(errString.toString())
                }
            }

            override fun onAuthenticationFailed() {
                onError("Biometria não reconhecida. Tente novamente.")
            }
        }
    )

    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(authenticators)
        .build()

    try {
        prompt.authenticate(info)
    } catch (e: Exception) {
        onError(e.message ?: "Não foi possível iniciar a biometria.")
    }
}

@Composable
fun BiometricLockScreen(
    email: String,
    errorMsg: String,
    onUnlockClick: () -> Unit,
    onSwitchAccount: () -> Unit
) {
    LaunchedEffect(Unit) {
        onUnlockClick()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Fundo)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Superficie),
            border = BorderStroke(1.dp, Contorno),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Fingerprint,
                    contentDescription = "Biometria",
                    tint = Ambar,
                    modifier = Modifier.size(64.dp)
                )
                Text("Bot Skins bloqueado", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Texto)
                Text(
                    text = "Conta: $email\nUse sua digital, rosto ou senha do celular para entrar.",
                    fontSize = 13.sp,
                    color = TextoFraco,
                    textAlign = TextAlign.Center
                )
                if (errorMsg.isNotBlank()) {
                    Text(errorMsg, fontSize = 12.sp, color = Color(0xFFEB4B4B), textAlign = TextAlign.Center)
                }
                Button(
                    onClick = onUnlockClick,
                    shape = CorteCta,
                    colors = ButtonDefaults.buttonColors(containerColor = Ambar, contentColor = Color(0xFF14100A)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Desbloquear agora", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                TextButton(onClick = onSwitchAccount) {
                    Text("Sair / entrar com outro e-mail", color = TextoFraco)
                }
            }
        }
    }
}

@Composable
fun AdminScreen(
    session: UserSession,
    supabase: SupabaseClient
) {
    val scope = rememberCoroutineScope()
    var subTab by remember { mutableIntStateOf(0) } // 0 = Usuários, 1 = Reports
    var loading by remember { mutableStateOf(true) }
    var profiles by remember { mutableStateOf<List<AdminProfileItem>>(emptyList()) }
    var reports by remember { mutableStateOf<List<AdminBugReportItem>>(emptyList()) }
    var statusBanner by remember { mutableStateOf("") }

    fun reloadAll() {
        loading = true
        statusBanner = ""
        scope.launch {
            profiles = supabase.fetchAllProfiles(session)
            reports = supabase.fetchAllBugReports(session)
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        reloadAll()
    }

    val pendingUsers = profiles.count { !it.isActive }
    val openReports = reports.count { it.status.equals("aberto", ignoreCase = true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Fundo)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Painel Admin", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Texto)
                Text("Controle de acessos e reports", fontSize = 12.sp, color = TextoFraco)
            }
            IconButton(onClick = { reloadAll() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Atualizar", tint = Ambar)
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = {
                    val badge = if (pendingUsers > 0) " • $pendingUsers pend." else ""
                    Text("Usuários (${profiles.size}$badge)")
                }
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = {
                    val badge = if (openReports > 0) " • $openReports abertos" else ""
                    Text("Reports (${reports.size}$badge)")
                }
            )
        }

        if (statusBanner.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(statusBanner, fontSize = 12.sp, color = Pronto)
        }

        Spacer(Modifier.height(10.dp))

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Ambar)
            }
            return
        }

        if (subTab == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (profiles.isEmpty()) {
                    item {
                        Text("Nenhum usuário encontrado.", color = TextoFraco, fontSize = 13.sp)
                    }
                }
                items(profiles, key = { it.id }) { p ->
                    val isSelf = p.id == session.userId
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Superficie),
                        border = BorderStroke(1.dp, if (p.isActive) Pronto.copy(alpha = 0.4f) else Ambar.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(p.displayName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Texto)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (p.role == "admin") Ambar.copy(alpha = 0.2f) else Fundo)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = p.role.uppercase(),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (p.role == "admin") Ambar else TextoFraco
                                        )
                                    }
                                }
                                Text(p.email, fontSize = 12.sp, color = TextoFraco)
                                Text(
                                    "v${p.appVersion} • ${p.deviceModel}",
                                    fontSize = 11.sp,
                                    color = TextoFraco
                                )
                                Text(
                                    if (p.isActive) "🟢 Acesso liberado" else "🟡 Aguardando liberação",
                                    fontSize = 11.sp,
                                    color = if (p.isActive) Pronto else Ambar
                                )
                            }

                            Switch(
                                checked = p.isActive,
                                enabled = !isSelf,
                                onCheckedChange = { newVal ->
                                    scope.launch {
                                        val ok = supabase.setUserActive(session, p.id, newVal)
                                        if (ok) {
                                            profiles = profiles.map { if (it.id == p.id) it.copy(isActive = newVal) else it }
                                            statusBanner = if (newVal) "✅ Acesso liberado para ${p.email}" else "⛔ Acesso bloqueado para ${p.email}"
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (reports.isEmpty()) {
                    item {
                        Text("Nenhum report recebido ainda.", color = TextoFraco, fontSize = 13.sp)
                    }
                }
                items(reports, key = { it.id }) { r ->
                    var showLogs by remember(r.id) { mutableStateOf(false) }
                    val isOpen = r.status.equals("aberto", ignoreCase = true)

                    Card(
                        colors = CardDefaults.cardColors(containerColor = Superficie),
                        border = BorderStroke(1.dp, if (isOpen) Ambar.copy(alpha = 0.5f) else Contorno),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "#${r.id} • ${r.site}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = Ambar
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isOpen) Color(0x33EB4B4B) else Color(0x335BE38F))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = r.status.uppercase(),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isOpen) Color(0xFFEB4B4B) else Pronto
                                    )
                                }
                            }

                            Text("Usuário: ${r.userEmail} • v${r.appVersion}", fontSize = 11.sp, color = TextoFraco)
                            Text(r.deviceInfo, fontSize = 11.sp, color = TextoFraco)
                            Text(r.description, fontSize = 13.sp, color = Texto)

                            if (r.logs.isNotBlank()) {
                                TextButton(onClick = { showLogs = !showLogs }) {
                                    Text(if (showLogs) "Ocultar logs" else "Ver logs anexados", color = Ambar, fontSize = 12.sp)
                                }
                                if (showLogs) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Fundo)
                                            .padding(10.dp)
                                    ) {
                                        Text(r.logs.take(1200), fontSize = 11.sp, color = TextoFraco)
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    val nextStatus = if (isOpen) "resolvido" else "aberto"
                                    scope.launch {
                                        val ok = supabase.updateBugReportStatus(session, r.id, nextStatus)
                                        if (ok) {
                                            reports = reports.map { if (it.id == r.id) it.copy(status = nextStatus) else it }
                                            statusBanner = "✅ Report #${r.id} marcado como $nextStatus."
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Text(if (isOpen) "Marcar como Resolvido" else "Reabrir report", color = Texto)
                            }
                        }
                    }
                }
            }
        }
    }
}
