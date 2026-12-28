package com.iltonnet.botskins.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.util.Locale

val Fundo = Color(0xFF12141A)
val Superficie = Color(0xFF1B1F29)
val Contorno = Color(0xFF2C3240)
val Ambar = Color(0xFFFFB02E)
val Pronto = Color(0xFF5BE38F)
val Texto = Color(0xFFF2F4F8)
val TextoFraco = Color(0xFFA7AFC0)

val CorteCta = CutCornerShape(topEnd = 14.dp, bottomStart = 14.dp)

enum class Raridade(val label: String, val cor: Color) {
    Consumidor("Consumidor", Color(0xFFB0C3D9)),
    Industrial("Industrial", Color(0xFF5E98D9)),
    Militar("Militar", Color(0xFF4B69FF)),
    Restrita("Restrita", Color(0xFF8847FF)),
    Secreta("Secreta", Color(0xFFD32CE6)),
    Oculta("Oculta", Color(0xFFEB4B4B)),
    Ouro("Ouro", Color(0xFFE4AE39));

    companion object {
        fun fromText(raw: String?): Raridade {
            val s = (raw ?: "").lowercase()
            return when {
                s.contains("gold") || s.contains("ouro") || s.contains("contraband") || s.contains("extraordinary") -> Ouro
                s.contains("covert") || s.contains("oculta") || s.contains("red") -> Oculta
                s.contains("classified") || s.contains("secreta") || s.contains("pink") -> Secreta
                s.contains("restricted") || s.contains("restrita") || s.contains("purple") -> Restrita
                s.contains("mil-spec") || s.contains("militar") || s.contains("blue") -> Militar
                s.contains("industrial") || s.contains("light-blue") -> Industrial
                else -> Consumidor
            }
        }
    }
}

data class WearRange(
    val shortCode: String,
    val label: String,
    val min: Float,
    val max: Float
)

fun parseWearRange(wearText: String?): WearRange? {
    val s = (wearText ?: "").lowercase()
    return when {
        s.contains("factory new") || s == "fn" -> WearRange("FN", "Factory New", 0.00f, 0.07f)
        s.contains("minimal wear") || s == "mw" -> WearRange("MW", "Minimal Wear", 0.07f, 0.15f)
        s.contains("field-tested") || s.contains("field tested") || s == "ft" -> WearRange("FT", "Field-Tested", 0.15f, 0.38f)
        s.contains("well-worn") || s.contains("well worn") || s == "ww" -> WearRange("WW", "Well-Worn", 0.38f, 0.45f)
        s.contains("battle-scarred") || s.contains("battle scarred") || s == "bs" -> WearRange("BS", "Battle-Scarred", 0.45f, 1.00f)
        else -> null
    }
}

@Composable
fun BotSkinsTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Ambar,
        onPrimary = Color(0xFF14100A),
        secondary = Pronto,
        onSecondary = Color(0xFF0A1A10),
        background = Fundo,
        onBackground = Texto,
        surface = Superficie,
        onSurface = Texto,
        surfaceVariant = Superficie,
        onSurfaceVariant = TextoFraco,
        surfaceContainer = Superficie,
        surfaceContainerHigh = Superficie,
        outline = Contorno
    ),
    shapes = Shapes(medium = RoundedCornerShape(14.dp)),
    content = content
)

@Composable
fun BotaoColetar(
    coletando: Boolean,
    prontas: Int,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp),
        enabled = !coletando && prontas > 0,
        shape = CorteCta,
        colors = ButtonDefaults.buttonColors(
            containerColor = Ambar,
            contentColor = Color(0xFF14100A),
            disabledContainerColor = Color(0xFF2C3240),
            disabledContentColor = TextoFraco
        )
    ) {
        if (coletando) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = Ambar
            )
            Spacer(Modifier.width(10.dp))
            Text("Coletando…", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        } else {
            val label = if (prontas > 0) "Coletar agora ($prontas prontas)" else "Todas em cooldown (24h)"
            Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun BarraFloat(
    desgaste: String,
    floatValue: Double?,
    modifier: Modifier = Modifier
) {
    val range = parseWearRange(desgaste)
    val markerFraction = when {
        floatValue != null -> floatValue.toFloat().coerceIn(0f, 1f)
        range != null -> ((range.min + range.max) / 2f).coerceIn(0f, 1f)
        else -> null
    }

    val floatLabel = when {
        floatValue != null && range != null ->
            "${range.shortCode} • Float ${String.format(Locale.US, "%.4f", floatValue)}"
        floatValue != null ->
            "Float ${String.format(Locale.US, "%.4f", floatValue)}"
        range != null ->
            "${range.shortCode} • ${String.format(Locale.US, "%.2f", range.min)}–${String.format(Locale.US, "%.2f", range.max)}"
        else -> desgaste.ifBlank { "Desgaste n/d" }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = floatLabel,
            fontSize = 11.sp,
            color = TextoFraco,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val barWidth = maxWidth
            // Faixas proporcionais oficiais de Float do CS2: FN 7%, MW 8%, FT 23%, WW 7%, BS 55%
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
            ) {
                Box(Modifier.weight(0.07f).fillMaxHeight().background(Color(0xFF39D353)))
                Box(Modifier.weight(0.08f).fillMaxHeight().background(Color(0xFF9BE9A8)))
                Box(Modifier.weight(0.23f).fillMaxHeight().background(Color(0xFFFFD60A)))
                Box(Modifier.weight(0.07f).fillMaxHeight().background(Color(0xFFFF8C42)))
                Box(Modifier.weight(0.55f).fillMaxHeight().background(Color(0xFFEB4B4B)))
            }
            if (markerFraction != null) {
                val xOffset = (barWidth - 6.dp) * markerFraction
                Box(
                    modifier = Modifier
                        .offset(x = xOffset)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Texto)
                )
            }
        }
    }
}

@Composable
fun CardSkin(
    nome: String,
    imagem: String?,
    desgaste: String,
    raridade: Raridade,
    floatValue: Double?,
    origem: String,
    data: String,
    valor: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Superficie),
        border = BorderStroke(1.dp, Contorno)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Fundo),
                contentAlignment = Alignment.Center
            ) {
                if (!imagem.isNullOrBlank()) {
                    AsyncImage(
                        model = imagem,
                        contentDescription = nome,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                            .padding(4.dp)
                    )
                } else {
                    Text("🔫", fontSize = 28.sp)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(raridade.cor)
            )

            Text(
                text = nome,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = Texto,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            BarraFloat(desgaste = desgaste, floatValue = floatValue)

            Text(
                text = valor,
                color = Ambar,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )

            Text(
                text = "$origem • $data",
                color = TextoFraco,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
