package ru.sonnyritm.app.presentation.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.Accent
import ru.sonnyritm.app.core.design.AccentText
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.CardNavy
import ru.sonnyritm.app.core.design.CardNavyLight
import ru.sonnyritm.app.core.design.Outline
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.TextMuted
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary

@Composable
fun WelcomeScreen(onStart: () -> Unit) {
    AppBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                "Сонный ритм",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary,
            )
            Spacer(Modifier.height(32.dp))
            SleepWindowIllustration(modifier = Modifier.fillMaxWidth().height(220.dp))
            Spacer(Modifier.height(32.dp))
            Text(
                "Режим сна,\nкоторый держится",
                style = MaterialTheme.typography.displayMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Отслеживайте сон, ставьте мягкий будильник и смотрите, как меняется ваш ритм изо дня в день.",
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
            )
            Spacer(Modifier.height(32.dp))
            FeatureRow(Icons.Rounded.QueryStats, "Автоматический учёт сна по экрану телефона")
            Spacer(Modifier.height(12.dp))
            FeatureRow(Icons.Rounded.Alarm, "Будильник в выбранное время и мягкое пробуждение")
            Spacer(Modifier.height(12.dp))
            FeatureRow(Icons.Rounded.Bedtime, "Понятная история и статистика по ночам")
            Spacer(Modifier.height(12.dp))
            FeatureRow(Icons.Rounded.AutoAwesome, "Спокойные рекомендации по режиму")
            Spacer(Modifier.height(36.dp))
            PrimaryButton("Начать", Modifier.fillMaxWidth(), onClick = onStart)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SleepWindowIllustration(modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(CardNavy)
    ) {
        Canvas(Modifier.fillMaxSize().padding(24.dp)) {
            val w = size.width
            val h = size.height
            val trackLeft = w * 0.12f
            val trackRight = w * 0.88f
            val trackW = trackRight - trackLeft
            val midY = h * 0.52f

            // Night window track
            drawRoundRect(
                color = CardNavyLight,
                topLeft = Offset(trackLeft, midY - 18.dp.toPx()),
                size = Size(trackW, 36.dp.toPx()),
                cornerRadius = CornerRadius(18.dp.toPx()),
            )
            // Sleep window (23:00 -> 07:00 representation)
            val windowLeft = trackLeft + trackW * 0.08f
            val windowRight = trackLeft + trackW * 0.72f
            drawRoundRect(
                color = Accent.copy(alpha = 0.18f),
                topLeft = Offset(windowLeft, midY - 18.dp.toPx()),
                size = Size(windowRight - windowLeft, 36.dp.toPx()),
                cornerRadius = CornerRadius(18.dp.toPx()),
            )
            drawRoundRect(
                color = Accent.copy(alpha = 0.55f),
                topLeft = Offset(windowLeft, midY - 18.dp.toPx()),
                size = Size(windowRight - windowLeft, 36.dp.toPx()),
                cornerRadius = CornerRadius(18.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
            // Bedtime marker
            drawCircle(color = AccentText, radius = 5.dp.toPx(), center = Offset(windowLeft, midY))
            // Wake marker
            drawCircle(color = Accent, radius = 6.dp.toPx(), center = Offset(windowRight, midY))
            drawCircle(color = Color(0xFF1A1714), radius = 2.5.dp.toPx(), center = Offset(windowRight, midY))

            // Labels positions
            drawLine(
                color = Outline,
                start = Offset(trackLeft, midY + 34.dp.toPx()),
                end = Offset(trackRight, midY + 34.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        // Overlay labels
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 32.dp).align(Alignment.BottomCenter).padding(bottom = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("23:00", style = MaterialTheme.typography.labelMedium, color = TextMuted)
            Text("окно сна", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Text("07:00", style = MaterialTheme.typography.labelMedium, color = TextMuted)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp).align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(AccentText))
            Spacer(Modifier.width(8.dp))
            Text("Отбой", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Spacer(Modifier.width(16.dp))
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(Accent))
            Spacer(Modifier.width(8.dp))
            Text("Подъём", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        }
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(CardNavyLight),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
    }
}
