package ru.sonnyritm.app.presentation.home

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ru.sonnyritm.app.core.design.AppBackground
import ru.sonnyritm.app.core.design.EmptyState
import ru.sonnyritm.app.core.design.GlassCard
import ru.sonnyritm.app.core.design.AccentText
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.Sky
import ru.sonnyritm.app.core.design.Success
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.domain.model.Recommendation

@Composable
fun RecommendationsScreen(recommendations: List<Recommendation>, onBack: () -> Unit) {
    AppBackground {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.statusBarsPadding().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Назад", tint = TextPrimary) }
                    Column {
                        Text("Рекомендации", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                        Text("Персональные ориентиры", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(
                        "Это не медицинские рекомендации и не прогноз. Они основаны только на ваших записях и общих принципах гигиены сна.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
            if (recommendations.isEmpty()) {
                item {
                    EmptyState(
                        "Пока нечего рекомендовать",
                        "Соберите несколько ночей, чтобы увидеть персональные ориентиры.",
                        Icons.Rounded.AutoAwesome,
                    )
                }
            } else {
                items(recommendations) { rec ->
                    RecommendationCard(rec)
                }
            }
            item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
        }
    }
}

@Composable
private fun RecommendationCard(rec: Recommendation) {
    val icon = when (rec.kind) {
        Recommendation.Kind.RHYTHM -> Icons.Rounded.Bedtime
        Recommendation.Kind.SCREEN -> Icons.Rounded.PhoneAndroid
        Recommendation.Kind.EVENING -> Icons.Rounded.LightMode
        Recommendation.Kind.MORNING -> Icons.Rounded.AutoAwesome
        Recommendation.Kind.COMFORT -> Icons.Rounded.Thermostat
    }
    val color = when (rec.kind) {
        Recommendation.Kind.RHYTHM -> Violet
        Recommendation.Kind.SCREEN -> Sky
        Recommendation.Kind.EVENING -> Orange
        Recommendation.Kind.MORNING -> AccentText
        Recommendation.Kind.COMFORT -> Success
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.size(12.dp))
            Column {
                Text(rec.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(rec.body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
    }
}
