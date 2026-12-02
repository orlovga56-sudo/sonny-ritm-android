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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.DeepNavy
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.PrimaryButton
import ru.sonnyritm.app.core.design.Sky
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet

@Composable
fun WelcomeScreen(onStart: () -> Unit) {
    AppBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Violet.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Bedtime, null, tint = Violet, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.size(10.dp))
                Text("СОННЫЙ РИТМ", style = MaterialTheme.typography.labelMedium, color = TextSecondary, fontWeight = FontWeight.Bold)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(240.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(Violet.copy(alpha = 0.30f), Sky.copy(alpha = 0.10f), Color.Transparent)
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(190.dp)) {
                        drawCircle(
                            color = Color(0xFFC4B5FD).copy(alpha = 0.16f),
                            radius = size.minDimension * 0.44f,
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFC4B5FD), Color(0xFF7C6FD0)),
                                center = Offset(size.width * 0.38f, size.height * 0.35f),
                                radius = size.minDimension * 0.36f,
                            ),
                            radius = size.minDimension * 0.26f,
                            center = Offset(size.width * 0.42f, size.height * 0.40f),
                        )
                        drawCircle(
                            color = Color(0xFF0B1026),
                            radius = size.minDimension * 0.23f,
                            center = Offset(size.width * 0.55f, size.height * 0.33f),
                        )
                        drawCircle(
                            brush = Brush.radialGradient(listOf(Orange, Orange.copy(alpha = 0f))),
                            radius = size.minDimension * 0.14f,
                            center = Offset(size.width * 0.72f, size.height * 0.68f),
                        )
                        drawCircle(
                            color = Orange,
                            radius = size.minDimension * 0.075f,
                            center = Offset(size.width * 0.72f, size.height * 0.68f),
                        )
                    }
                }
                Spacer(Modifier.height(30.dp))
                Text(
                    "Сонный Ритм",
                    style = MaterialTheme.typography.displayLarge,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Просыпайся мягче.\nНачинай день лучше.",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(26.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        FeatureRow(Icons.Rounded.QueryStats, "Автоматическая оценка", "По событиям экрана, без ручной кнопки каждую ночь")
                        FeatureRow(Icons.Rounded.Alarm, "Надёжный будильник", "AlarmManager, повтор, рассвет и постепенная громкость")
                        FeatureRow(Icons.Rounded.AutoAwesome, "Бережные рекомендации", "Без медицинских обещаний и без слежки")
                    }
                }
            }

            Column {
                PrimaryButton(
                    text = "Начать",
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.ArrowForward,
                    onClick = onStart,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Данные остаются на устройстве. Доступ к статистике использования предоставляется вами в настройках Android.",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun FeatureRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Violet.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Violet, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.size(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
    }
}
