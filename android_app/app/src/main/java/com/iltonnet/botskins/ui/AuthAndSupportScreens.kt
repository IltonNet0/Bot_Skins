package com.iltonnet.botskins.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iltonnet.botskins.BuildConfig
import com.iltonnet.botskins.data.AuthResult
import com.iltonnet.botskins.data.ErrorLogEntry
import com.iltonnet.botskins.data.ErrorLogStore
import com.iltonnet.botskins.data.SupabaseClient
import com.iltonnet.botskins.data.UserSession
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AuthScreen(
    supabase: SupabaseClient,
    onAuthenticated: (UserSession) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isSignUp by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Fundo)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Superficie),
            border = BorderStroke(1.dp, Contorno),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "BOT SKINS",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Ambar,
                    letterSpacing = 1.5.sp
                )
                Text(
                    text = if (isSignUp) "Crie sua conta para solicitar acesso" else "Entre na sua conta para continuar",
                    fontSize = 13.sp,
                    color = TextoFraco,
                    textAlign = TextAlign.Center
                )

                if (isSignUp) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("Seu nome ou nick") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("E-mail") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Senha (mín. 6 caracteres)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (errorMsg.isNotBlank()) {
                    Text(errorMsg, fontSize = 12.sp, color = Color(0xFFEB4B4B), textAlign = TextAlign.Center)
                }

                Button(
                    enabled = !isLoading && email.isNotBlank() && password.length >= 6,
                    onClick = {
                        isLoading = true
                        errorMsg = ""
                        scope.launch {
                            val res = if (isSignUp) {
                                supabase.signUp(email, password, displayName)
                            } else {
                                supabase.signIn(email, password)
                            }
                            isLoading = false
                            when (res) {
                                is AuthResult.Success -> onAuthenticated(res.session)
                                is AuthResult.Error -> errorMsg = res.message
                            }
                        }
                    },
                    shape = CorteCta,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Ambar,
                        contentColor = Color(0xFF14100A)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color(0xFF14100A))
                        Spacer(Modifier.width(8.dp))
                        Text("Aguarde...", fontWeight = FontWeight.Bold)
                    } else {
                        Text(if (isSignUp) "Criar conta" else "Entrar", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }

                TextButton(
                    onClick = {
                        isSignUp = !isSignUp
                        errorMsg = ""
                    }
                ) {
                    Text(
                        text = if (isSignUp) "Já tenho conta — Entrar" else "Não tem conta? Criar agora",
                        color = TextoFraco
                    )
                }

                Text("v${BuildConfig.VERSION_NAME}", fontSize = 11.sp, color = Contorno)
            }
        }
    }
}

@Composable
fun PendingApprovalScreen(
    session: UserSession,
    supabase: SupabaseClient,
    onUpdated: (UserSession) -> Unit,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Fundo)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Superficie),
            border = BorderStroke(1.dp, Contorno),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("⏳", fontSize = 40.sp)
                Text(
                    text = "Acesso aguardando liberação",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Texto,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Sua conta (${session.email}) foi registrada! Assim que o administrador liberar seu acesso, toque em 'Verificar liberação'.",
                    fontSize = 13.sp,
                    color = TextoFraco,
                    textAlign = TextAlign.Center
                )

                if (statusMsg.isNotBlank()) {
                    Text(statusMsg, fontSize = 12.sp, color = Ambar, textAlign = TextAlign.Center)
                }

                Button(
                    enabled = !checking,
                    onClick = {
                        checking = true
                        statusMsg = ""
                        scope.launch {
                            val res = supabase.refreshAndCheckAccess(session)
                            checking = false
                            when (res) {
                                is AuthResult.Success -> {
                                    onUpdated(res.session)
                                    if (!res.session.isActive) {
                                        statusMsg = "Ainda aguardando aprovação do administrador."
                                    }
                                }
                                is AuthResult.Error -> statusMsg = res.message
                            }
                        }
                    },
                    shape = CorteCta,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    if (checking) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF14100A))
                        Spacer(Modifier.width(8.dp))
                        Text("Verificando...")
                    } else {
                        Text("Verificar liberação", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedButton(
                    onClick = onLogout,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Sair da conta", color = TextoFraco)
                }
            }
        }
    }
}

@Composable
fun ReportBugDialog(
    session: UserSession?,
    supabase: SupabaseClient,
    errorLogs: ErrorLogStore,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val siteOptions = listOf("Geral", "CSGO-SKINS (Daily)", "CSGO-SKINS (CS2)", "Skin.Club", "Key-Drop", "Steam")
    var selectedSite by remember { mutableStateOf(siteOptions.first()) }
    var description by remember { mutableStateOf("") }
    var attachLogs by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        containerColor = Superficie,
        title = { Text("🛠️ Reportar um problema", color = Texto, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Onde ocorreu o problema?", fontSize = 12.sp, color = TextoFraco)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(siteOptions) { opt ->
                        FilterChip(
                            selected = selectedSite == opt,
                            onClick = { selectedSite = opt },
                            label = { Text(opt, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descreva o que aconteceu") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = attachLogs, onCheckedChange = { attachLogs = it })
                    Text(
                        "Anexar logs automáticos (${errorLogs.getLogs().size} registro(s))",
                        fontSize = 12.sp,
                        color = Texto
                    )
                }

                if (feedback.isNotBlank()) {
                    Text(feedback, fontSize = 12.sp, color = if (feedback.startsWith("✅")) Pronto else Ambar)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !sending && description.trim().length >= 5 && session != null,
                onClick = {
                    val user = session ?: return@Button
                    sending = true
                    feedback = ""
                    scope.launch {
                        val logsText = if (attachLogs) errorLogs.formatForReport() else null
                        val (ok, msg) = supabase.sendBugReport(user, selectedSite, description, logsText)
                        sending = false
                        feedback = msg
                        if (ok) {
                            description = ""
                        }
                    }
                }
            ) {
                Text(if (sending) "Enviando..." else "Enviar Report", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !sending) {
                Text("Fechar", color = TextoFraco)
            }
        }
    )
}

@Composable
fun ErrorLogsDialog(
    logs: List<ErrorLogEntry>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Superficie,
        title = { Text("📋 Log de Erros (${logs.size})", color = Texto, fontWeight = FontWeight.Bold) },
        text = {
            if (logs.isEmpty()) {
                Text("Nenhum erro registrado no aparelho.", color = TextoFraco, fontSize = 13.sp)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(logs) { entry ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Fundo),
                            border = BorderStroke(1.dp, Contorno),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "${entry.source} • ${fmt.format(Date(entry.timestampMs))}",
                                    fontSize = 11.sp,
                                    color = Ambar,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(entry.message, fontSize = 12.sp, color = Texto)
                                if (!entry.details.isNullOrBlank()) {
                                    Text(entry.details.take(180), fontSize = 11.sp, color = TextoFraco)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = Ambar)
            }
        },
        dismissButton = {
            if (logs.isNotEmpty()) {
                TextButton(onClick = onClear) {
                    Text("Limpar logs", color = TextoFraco)
                }
            }
        }
    )
}
