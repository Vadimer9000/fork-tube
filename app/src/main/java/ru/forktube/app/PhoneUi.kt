package ru.forktube.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeSettings
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.UiMode
import ru.forktube.core.VideoPlatform

@Composable
fun PhoneBottomBar(
    adBlockActive: Boolean,
    blockedCount: Long,
    onHome: () -> Unit,
    onShorts: () -> Unit,
    onSearch: () -> Unit,
    onSubscriptions: () -> Unit,
    onMenu: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ForkTubeColors.Surface)
    ) {
        HorizontalDivider(color = ForkTubeColors.BorderSubtle, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(58.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(Icons.Rounded.Home, "Главная", Modifier.weight(1f), onHome)
            NavItem(Icons.Rounded.PlayArrow, "Shorts", Modifier.weight(1f), onShorts)
            NavItem(Icons.Rounded.Search, "Поиск", Modifier.weight(1f), onSearch)
            NavItem(Icons.Rounded.Subscriptions, "Подписки", Modifier.weight(1f), onSubscriptions)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(onClick = onMenu),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = "Меню",
                            tint = if (adBlockActive) accent else ForkTubeColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        if (blockedCount > 0) {
                            Text(
                                text = if (blockedCount > 999) "999+" else blockedCount.toString(),
                                color = ForkTubeColors.TextPrimary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Text(
                        text = "Меню",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (adBlockActive) ForkTubeColors.TextPrimary else ForkTubeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = ForkTubeColors.TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ForkTubeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PhoneSearchOverlay(
    platform: VideoPlatform,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val accent = LocalPlatformAccent.current

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(onClick = onDismiss)
    ) {
        Surface(
            color = ForkTubeColors.Surface,
            shape = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp),
            border = BorderStroke(1.dp, ForkTubeColors.Border),
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .clickable(enabled = false) {}
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            "Поиск в ${platform.displayName}",
                            color = ForkTubeColors.TextMuted
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (query.isNotBlank()) onSubmit(query)
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = ForkTubeColors.Border,
                        focusedTextColor = ForkTubeColors.TextPrimary,
                        unfocusedTextColor = ForkTubeColors.TextPrimary,
                        cursorColor = accent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                )
                IconButton(onClick = { if (query.isNotBlank()) onSubmit(query) }) {
                    Icon(Icons.Rounded.Search, "Искать", tint = accent)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Закрыть", tint = ForkTubeColors.TextSecondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneSettingsSheet(
    settings: ForkTubeSettings,
    blockedCount: Long,
    signedIn: Boolean,
    canPip: Boolean,
    onToggle: ((ForkTubeSettings) -> ForkTubeSettings) -> Unit,
    onSwitchPlatform: (VideoPlatform) -> Unit,
    onSwitchUiMode: (UiMode) -> Unit,
    onOpenLibrary: () -> Unit,
    onReload: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onResetAdCounter: () -> Unit,
    onPip: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = LocalPlatformAccent.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ForkTubeColors.Surface,
        contentColor = ForkTubeColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ForkTube",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    settings.platform.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
            }

            // Account card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ForkTubeColors.SurfaceElevated,
                border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.AccountCircle,
                        contentDescription = null,
                        tint = if (signedIn) accent else ForkTubeColors.TextSecondary,
                        modifier = Modifier.size(30.dp)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text(
                            if (signedIn) "Аккаунт подключён" else "Гостевой режим",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            if (signedIn) "Сессия ${settings.platform.displayName} сохранена" else "Войдите для подписок и истории",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForkTubeColors.TextSecondary
                        )
                    }
                    TextButton(
                        onClick = if (signedIn) onSignOut else onSignIn,
                        colors = ButtonDefaults.textButtonColors(contentColor = accent)
                    ) {
                        Text(if (signedIn) "Выйти" else "Войти")
                    }
                }
            }

            // Platform switcher
            SheetSection("Платформа") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SegmentOption(
                        label = "YouTube",
                        selected = settings.platform == VideoPlatform.YOUTUBE,
                        accent = ForkTubeColors.YouTubeAccent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSwitchPlatform(VideoPlatform.YOUTUBE) }
                    )
                    SegmentOption(
                        label = "RuTube",
                        selected = settings.platform == VideoPlatform.RUTUBE,
                        accent = ForkTubeColors.RuTubeAccent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSwitchPlatform(VideoPlatform.RUTUBE) }
                    )
                }
            }

            // Interface switcher
            SheetSection("Версия интерфейса") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SegmentOption(
                        label = "Телефон",
                        icon = Icons.Rounded.Smartphone,
                        selected = settings.uiMode == UiMode.PHONE,
                        accent = accent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSwitchUiMode(UiMode.PHONE) }
                    )
                    SegmentOption(
                        label = "Android TV",
                        icon = Icons.Rounded.Tv,
                        selected = settings.uiMode == UiMode.TV,
                        accent = accent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSwitchUiMode(UiMode.TV) }
                    )
                }
            }

            // Quick actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickActionButton(
                    icon = Icons.Rounded.VideoLibrary,
                    label = "Моё",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenLibrary
                )
                if (canPip) {
                    QuickActionButton(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        label = "В окне",
                        modifier = Modifier.weight(1f),
                        onClick = onPip
                    )
                }
                QuickActionButton(
                    icon = Icons.Rounded.Refresh,
                    label = "Обновить",
                    modifier = Modifier.weight(1f),
                    onClick = onReload
                )
            }

            // Playback speed
            SheetSection("Скорость воспроизведения") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0.75f to "0.75×", 1.0f to "1×", 1.25f to "1.25×", 1.5f to "1.5×", 2.0f to "2×").forEach { (spd, label) ->
                        val active = kotlin.math.abs(settings.playbackSpeed - spd) < 0.05f
                        SegmentOption(
                            label = label,
                            selected = active,
                            accent = accent,
                            modifier = Modifier.weight(1f),
                            onClick = { onSetSpeed(spd) }
                        )
                    }
                }
            }

            // Filters & Playback settings
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ForkTubeColors.SurfaceElevated,
                border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    ToggleRow(
                        title = "AdBlock",
                        subtitle = "Заблокировано: $blockedCount",
                        checked = settings.adBlockEnabled,
                        accent = accent,
                        actionLabel = if (blockedCount > 0) "Сброс" else null,
                        onAction = onResetAdCounter
                    ) { onToggle { s -> s.copy(adBlockEnabled = it) } }

                    HorizontalDivider(color = ForkTubeColors.BorderSubtle)

                    ToggleRow(
                        title = "Фоновое воспроизведение",
                        subtitle = "Аудио работает при выключенном экране",
                        checked = settings.backgroundPlayEnabled,
                        accent = accent
                    ) { onToggle { s -> s.copy(backgroundPlayEnabled = it) } }

                    if (settings.platform == VideoPlatform.YOUTUBE) {
                        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        ToggleRow(
                            title = "SponsorBlock",
                            subtitle = "Автопропуск спонсорских сегментов",
                            checked = settings.sponsorBlockEnabled,
                            accent = accent
                        ) { onToggle { s -> s.copy(sponsorBlockEnabled = it) } }

                        if (settings.sponsorBlockEnabled) {
                            ToggleRow("Самореклама", null, settings.skipSelfPromo, accent) {
                                onToggle { s -> s.copy(skipSelfPromo = it) }
                            }
                            ToggleRow("Интро", null, settings.skipIntro, accent) {
                                onToggle { s -> s.copy(skipIntro = it) }
                            }
                            ToggleRow("Аутро", null, settings.skipOutro, accent) {
                                onToggle { s -> s.copy(skipOutro = it) }
                            }
                            ToggleRow("Интерактивные вставки", null, settings.skipInteraction, accent) {
                                onToggle { s -> s.copy(skipInteraction = it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = ForkTubeColors.TextSecondary
        )
        content()
    }
}

@Composable
private fun SegmentOption(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (selected) accent else ForkTubeColors.Border),
        modifier = modifier.height(40.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (selected) accent else ForkTubeColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) ForkTubeColors.TextPrimary else ForkTubeColors.TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickActionButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = ForkTubeColors.SurfaceElevated,
        border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle),
        modifier = modifier.height(44.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    accent: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                    if (actionLabel != null && onAction != null) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(onClick = onAction)
                        )
                    }
                }
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accent,
                uncheckedThumbColor = ForkTubeColors.TextSecondary,
                uncheckedTrackColor = ForkTubeColors.Surface
            )
        )
    }
}
