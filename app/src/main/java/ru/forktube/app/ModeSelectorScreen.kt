package ru.forktube.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.VideoPlatform
import ru.forktube.core.UiMode

/**
 * Clean first-launch mode & platform picker.
 * Works identically with touch and Android TV D-pad remote controls.
 */
@Composable
fun ModeSelectorScreen(
    detectedTv: Boolean,
    initialPlatform: VideoPlatform,
    onConfirm: (UiMode, VideoPlatform) -> Unit
) {
    var selectedMode by remember { mutableStateOf(if (detectedTv) UiMode.TV else UiMode.PHONE) }
    var selectedPlatform by remember { mutableStateOf(initialPlatform) }
    val primaryFocus = remember { FocusRequester() }
    val accent = ForkTubeColors.accentFor(selectedPlatform)

    LaunchedEffect(Unit) {
        runCatching { primaryFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ForkTubeColors.Background)
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "ForkTube",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = ForkTubeColors.TextPrimary
                )
                Text(
                    text = "Выберите интерфейс и платформу. Поменять можно позже в настройках.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForkTubeColors.TextSecondary
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Интерфейс")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ModeCard(
                        title = "Телефон",
                        subtitle = "Тач-управление, фон и PiP",
                        icon = Icons.Rounded.Smartphone,
                        selected = selectedMode == UiMode.PHONE,
                        accent = accent,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (!detectedTv) Modifier.focusRequester(primaryFocus) else Modifier),
                        onClick = { selectedMode = UiMode.PHONE }
                    )
                    ModeCard(
                        title = "Android TV",
                        subtitle = "Под пульт и большой экран",
                        icon = Icons.Rounded.Tv,
                        selected = selectedMode == UiMode.TV,
                        accent = accent,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (detectedTv) Modifier.focusRequester(primaryFocus) else Modifier),
                        onClick = { selectedMode = UiMode.TV }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Платформа")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PlatformChoiceCard(
                        title = "YouTube",
                        subtitle = "AdBlock + SponsorBlock",
                        selected = selectedPlatform == VideoPlatform.YOUTUBE,
                        accent = ForkTubeColors.YouTubeAccent,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedPlatform = VideoPlatform.YOUTUBE }
                    )
                    PlatformChoiceCard(
                        title = "RuTube",
                        subtitle = "AdBlock, поиск, каналы",
                        selected = selectedPlatform == VideoPlatform.RUTUBE,
                        accent = ForkTubeColors.RuTubeAccent,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedPlatform = VideoPlatform.RUTUBE }
                    )
                }
            }

            var btnFocused by remember { mutableStateOf(false) }
            Button(
                onClick = { onConfirm(selectedMode, selectedPlatform) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = Color.White
                ),
                border = if (btnFocused) BorderStroke(2.dp, Color.White) else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .onFocusChanged { btnFocused = it.isFocused }
            ) {
                Text(
                    text = "Продолжить",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = ForkTubeColors.TextSecondary
    )
}

@Composable
private fun ModeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        focused -> Color.White
        selected -> accent
        else -> ForkTubeColors.Border
    }
    val bgColor = when {
        focused -> ForkTubeColors.SurfaceFocused
        selected -> ForkTubeColors.SurfaceElevated
        else -> ForkTubeColors.Surface
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(if (focused || selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (selected) accent else ForkTubeColors.TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = ForkTubeColors.TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = ForkTubeColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun PlatformChoiceCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        focused -> Color.White
        selected -> accent
        else -> ForkTubeColors.Border
    }
    val bgColor = when {
        focused -> ForkTubeColors.SurfaceFocused
        selected -> ForkTubeColors.SurfaceElevated
        else -> ForkTubeColors.Surface
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(if (focused || selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(accent, RoundedCornerShape(2.dp))
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = ForkTubeColors.TextPrimary
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ForkTubeColors.TextSecondary
            )
        }
    }
}
