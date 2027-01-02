package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.IsolatedWebViewController
import com.example.model.AppSettings
import com.example.model.AutomationSteps
import com.example.model.Country2Fa
import com.example.model.TabRunStatus
import com.example.model.TabUiState
import com.example.ui.components.GlassCard
import com.example.ui.components.GlossyIconBadge
import com.example.ui.components.GlowingStatusPill
import com.example.ui.components.NeonGradientButton
import com.example.ui.components.ScaledWebViewHost
import com.example.ui.components.iosPressScale
import com.example.ui.components.tabAccentColor
import com.example.ui.theme.DeepSpaceBg
import com.example.ui.theme.GlassBorderLight
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.GlassFillStrong
import com.example.ui.theme.GlassInputFill
import com.example.ui.theme.NeonAmber
import com.example.ui.theme.NeonCrimson
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.NeonOrange
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.NeonPurpleBright
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun BrowserScreen(
    settings: AppSettings,
    tabStates: List<TabUiState>,
    controllers: List<IsolatedWebViewController>,
    zoomedTabIndex: Int?,
    onPasswordChange: (String) -> Unit,
    onCountrySelect: (Country2Fa) -> Unit,
    onKeepScreenOnToggle: () -> Unit,
    onStartAll: () -> Unit,
    onStopAll: () -> Unit,
    onToggleTab: (Int) -> Unit,
    onWipeTab: (Int) -> Unit,
    onZoomTab: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val anyRunning = tabStates.any { it.isRunning }
    val anyError = tabStates.any { it.status == TabRunStatus.Error }
    val anyCooldown = tabStates.any { it.status == TabRunStatus.Cooldown }
    var showCountryPicker by remember { mutableStateOf(false) }

    // Fast staggered WebView mounting right after frame 1 so startup stays 60fps
    var mountedTabs by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        for (count in 1..4) {
            delay(if (count == 1) 80L else 60L)
            mountedTabs = count
        }
    }

    val (globalLabel, globalColor, globalPulse) = when {
        anyRunning -> Triple("RUNNING", NeonEmerald, true)
        anyError -> Triple("ERROR", NeonCrimson, true)
        anyCooldown -> Triple("COOLDOWN", NeonAmber, true)
        else -> Triple("READY", NeonCyan, false)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp)
                .padding(top = 6.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // --- TOP CONTROL PANEL (collapses when running so tabs expand) ---
            GlassCard(
                cornerRadius = if (anyRunning) 18.dp else 22.dp,
                contentPadding = PaddingValues(
                    horizontal = if (anyRunning) 10.dp else 14.dp,
                    vertical = if (anyRunning) 8.dp else 12.dp,
                ),
                glowColor = if (anyRunning) NeonEmerald else NeonPurple,
                borderAccent = if (anyRunning) NeonCyan else null,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(if (anyRunning) 0.dp else 9.dp)) {
                    AnimatedVisibility(
                        visible = !anyRunning,
                        enter = expandVertically(tween(240)) + fadeIn(tween(200)),
                        exit = shrinkVertically(tween(240)) + fadeOut(tween(150)),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            // Header row: gradient title + Always Screen On toggle + glowing READY pill
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    GlossyIconBadge(
                                        icon = Icons.Rounded.AutoAwesome,
                                        contentDescription = "Meta Auto Pro",
                                        startColor = NeonPurple,
                                        endColor = NeonOrange,
                                        size = 30.dp,
                                        cornerRadius = 10.dp,
                                        iconSize = 16.dp,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "META AUTO PRO",
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp,
                                            brush = Brush.horizontalGradient(
                                                listOf(NeonCyan, NeonPurpleBright, NeonOrange)
                                            ),
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    KeepScreenOnButton(
                                        enabled = settings.keepScreenOn,
                                        onClick = onKeepScreenOnToggle,
                                    )
                                    GlowingStatusPill(
                                        label = globalLabel,
                                        accentColor = globalColor,
                                        isPulsing = globalPulse,
                                        modifier = Modifier.testTag("global_status_pill"),
                                    )
                                }
                            }

                            // Glossy rounded password input
                            GlassPasswordField(
                                password = settings.password,
                                onPasswordChange = onPasswordChange,
                            )

                            // T1-T4 quick status chips
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                tabStates.forEachIndexed { idx, tab ->
                                    TabStatusChip(
                                        tab = tab,
                                        accent = tabAccentColor(idx),
                                        onClick = { onZoomTab(idx) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            // Country selector chips (keeps default US/CA/BD/JP row + active custom country + All picker)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val quickCountries = remember(settings.selectedCountry) {
                                    val defaults = Country2Fa.QUICK_DEFAULTS
                                    if (defaults.any { it.code == settings.selectedCountry.code }) {
                                        defaults
                                    } else {
                                        listOf(settings.selectedCountry) + defaults
                                    }
                                }
                                quickCountries.forEach { country ->
                                    val selected = settings.selectedCountry.code == country.code
                                    CountryChip(
                                        country = country,
                                        selected = selected,
                                        onClick = { onCountrySelect(country) },
                                    )
                                }
                                AllCountriesChip(onClick = { showCountryPicker = true })
                            }
                        }
                    }

                    // Primary Start / Stop row (compact bar when running; keeps Always Screen On toggle reachable)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NeonGradientButton(
                            text = if (anyRunning) "Stop Automation" else "Start Automation",
                            icon = if (anyRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            isRunning = anyRunning,
                            onClick = { if (anyRunning) onStopAll() else onStartAll() },
                            modifier = Modifier.weight(1f),
                            height = if (anyRunning) 46.dp else 48.dp,
                            cornerRadius = 15.dp,
                            testTag = "start_automation_button",
                        )
                        if (anyRunning) {
                            KeepScreenOnButton(
                                enabled = settings.keepScreenOn,
                                onClick = onKeepScreenOnToggle,
                            )
                        }
                    }
                }
            }

            // --- 2x2 LIVE ISOLATED WEBVIEW GRID ---
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TabGridCard(
                        tabState = tabStates[0],
                        controller = controllers[0],
                        accent = tabAccentColor(0),
                        isZoomedOut = zoomedTabIndex == 0,
                        allowWebViewMount = mountedTabs >= 1 || tabStates[0].isRunning,
                        onToggleRun = { onToggleTab(0) },
                        onWipe = { onWipeTab(0) },
                        onZoom = { onZoomTab(0) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    TabGridCard(
                        tabState = tabStates[1],
                        controller = controllers[1],
                        accent = tabAccentColor(1),
                        isZoomedOut = zoomedTabIndex == 1,
                        allowWebViewMount = mountedTabs >= 2 || tabStates[1].isRunning,
                        onToggleRun = { onToggleTab(1) },
                        onWipe = { onWipeTab(1) },
                        onZoom = { onZoomTab(1) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TabGridCard(
                        tabState = tabStates[2],
                        controller = controllers[2],
                        accent = tabAccentColor(2),
                        isZoomedOut = zoomedTabIndex == 2,
                        allowWebViewMount = mountedTabs >= 3 || tabStates[2].isRunning,
                        onToggleRun = { onToggleTab(2) },
                        onWipe = { onWipeTab(2) },
                        onZoom = { onZoomTab(2) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    TabGridCard(
                        tabState = tabStates[3],
                        controller = controllers[3],
                        accent = tabAccentColor(3),
                        isZoomedOut = zoomedTabIndex == 3,
                        allowWebViewMount = mountedTabs >= 4 || tabStates[3].isRunning,
                        onToggleRun = { onToggleTab(3) },
                        onWipe = { onWipeTab(3) },
                        onZoom = { onZoomTab(3) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        // --- FULLSCREEN ZOOM OVERLAY ---
        AnimatedVisibility(
            visible = zoomedTabIndex != null,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(200)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.94f, animationSpec = tween(160)),
        ) {
            val zIdx = zoomedTabIndex ?: return@AnimatedVisibility
            BackHandler { onZoomTab(null) }
            ZoomedTabOverlay(
                tabState = tabStates[zIdx],
                controller = controllers[zIdx],
                accent = tabAccentColor(zIdx),
                onToggleRun = { onToggleTab(zIdx) },
                onWipe = { onWipeTab(zIdx) },
                onClose = { onZoomTab(null) },
            )
        }

        if (showCountryPicker) {
            CountryPickerDialog(
                selected = settings.selectedCountry,
                onSelect = { country ->
                    onCountrySelect(country)
                    showCountryPicker = false
                },
                onDismiss = { showCountryPicker = false },
            )
        }
    }
}

@Composable
private fun KeepScreenOnButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = CircleShape
    val accent = if (enabled) NeonAmber else TextMuted
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .iosPressScale(interactionSource, pressedScale = 0.9f)
            .clip(shape)
            .background(
                if (enabled) NeonAmber.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f)
            )
            .border(
                width = 1.dp,
                color = if (enabled) NeonAmber.copy(alpha = 0.85f) else GlassBorderSubtle,
                shape = shape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = accent),
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag("keep_screen_on_button"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (enabled) Icons.Rounded.WbSunny else Icons.Rounded.Bedtime,
            contentDescription = if (enabled) "Always Screen On: ON" else "Always Screen On: OFF",
            tint = if (enabled) NeonAmber else TextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun GlassPasswordField(
    password: String,
    onPasswordChange: (String) -> Unit,
) {
    var showPassword by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val borderBrush = if (isFocused) {
        Brush.horizontalGradient(listOf(NeonCyan, NeonPurpleBright, NeonOrange))
    } else {
        Brush.horizontalGradient(listOf(GlassBorderLight, GlassBorderSubtle))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(GlassInputFill)
            .border(if (isFocused) 1.5.dp else 1.dp, borderBrush, shape)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = "Account password",
            tint = if (isFocused) NeonCyan else TextMuted,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (password.isEmpty()) {
                Text(
                    text = "Account password (min 6 chars)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = password,
                onValueChange = onPasswordChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
                    fontSize = 14.sp,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(NeonCyan),
                visualTransformation = if (showPassword) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isFocused = it.isFocused }
                    .testTag("password_input"),
            )
        }
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(onClick = { showPassword = !showPassword })
                .padding(8.dp)
                .testTag("toggle_password_visibility"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = if (showPassword) "Hide password" else "Show password",
                tint = TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun TabStatusChip(
    tab: TabUiState,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val statusColor = statusColorFor(tab.status, accent)
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .iosPressScale(interactionSource, pressedScale = 0.94f)
            .clip(shape)
            .background(
                if (tab.isRunning) statusColor.copy(alpha = 0.16f)
                else Color.White.copy(alpha = 0.06f)
            )
            .border(
                width = 1.dp,
                color = if (tab.isRunning) statusColor.copy(alpha = 0.65f) else GlassBorderSubtle,
                shape = shape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = statusColor),
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .testTag("chip_${tab.label.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (tab.isRunning) statusColor else TextMuted.copy(alpha = 0.7f))
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = tab.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                ),
                color = if (tab.isRunning) TextPrimary else TextSecondary,
                maxLines = 1,
            )
            if (tab.taskCount > 0) {
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "·${tab.taskCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                    ),
                    color = NeonEmerald,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = if (tab.isRunning) tab.currentStep else "idle",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
            color = if (tab.isRunning) statusColor else TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CountryChip(
    country: Country2Fa,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = CircleShape
    Row(
        modifier = Modifier
            .iosPressScale(interactionSource, pressedScale = 0.94f)
            .clip(shape)
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(NeonPurple.copy(alpha = 0.45f), NeonCyan.copy(alpha = 0.30f)))
                } else {
                    Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.04f)))
                }
            )
            .border(
                width = 1.dp,
                color = if (selected) NeonCyan.copy(alpha = 0.75f) else GlassBorderSubtle,
                shape = shape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = NeonCyan),
                onClick = onClick,
            )
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .testTag("country_${country.code.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = country.flag, fontSize = 12.sp)
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = country.chipLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 11.sp,
            ),
            color = if (selected) TextPrimary else TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun AllCountriesChip(onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = CircleShape
    Row(
        modifier = Modifier
            .iosPressScale(interactionSource, pressedScale = 0.94f)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(NeonPurple.copy(alpha = 0.22f), NeonOrange.copy(alpha = 0.16f))
                )
            )
            .border(
                width = 1.dp,
                color = NeonPurpleBright.copy(alpha = 0.55f),
                shape = shape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = NeonCyan),
                onClick = onClick,
            )
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .testTag("country_all_picker"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Public,
            contentDescription = "Select any country",
            tint = NeonCyan,
            modifier = Modifier.size(13.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "All (${Country2Fa.entries.size})",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
            ),
            color = TextPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun CountryPickerDialog(
    selected: Country2Fa,
    onSelect: (Country2Fa) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            Country2Fa.entries
        } else {
            Country2Fa.entries.filter { c ->
                c.displayName.lowercase().contains(q) ||
                    c.code.lowercase().contains(q) ||
                    c.dialCode.contains(q) ||
                    c.dialCode.removePrefix("+").contains(q)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 28.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(DeepSpaceBg)
                .border(1.2.dp, GlassBorderLight, RoundedCornerShape(24.dp))
                .padding(14.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.76f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = NeonCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Select Country (${filtered.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                            .padding(8.dp)
                            .testTag("close_country_picker"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close country picker",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Search field matching glass styling
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GlassInputFill)
                        .border(1.dp, GlassBorderSubtle, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search country",
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Search country name, code or +dial",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = MaterialTheme.typography.bodyMedium.fontFamily,
                                fontSize = 13.sp,
                                color = TextPrimary,
                            ),
                            cursorBrush = SolidColor(NeonCyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("country_search_input"),
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(filtered, key = { it.code }) { country ->
                        val isSelected = country.code == selected.code
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) NeonCyan.copy(alpha = 0.16f)
                                    else Color.White.copy(alpha = 0.04f)
                                )
                                .border(
                                    width = 0.8.dp,
                                    color = if (isSelected) NeonCyan.copy(alpha = 0.7f) else GlassBorderSubtle,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { onSelect(country) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("country_option_${country.code.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = country.flag, fontSize = 16.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = country.displayName,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${country.code} · ${country.dialCode}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) NeonCyan else TextMuted,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = NeonCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabGridCard(
    tabState: TabUiState,
    controller: IsolatedWebViewController,
    accent: Color,
    isZoomedOut: Boolean,
    allowWebViewMount: Boolean,
    onToggleRun: () -> Unit,
    onWipe: () -> Unit,
    onZoom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = statusColorFor(tabState.status, accent)
    val shape = RoundedCornerShape(20.dp)
    val hasActivePage = remember(tabState.currentUrl) {
        tabState.currentUrl.isNotBlank() && tabState.currentUrl != "about:blank"
    }
    val roundedProgress = remember(tabState.pageProgress) {
        ((tabState.pageProgress + 4) / 5 * 5).coerceIn(5, 100) / 100f
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xD9101522),
                        Color(0xE80A0D14),
                    )
                )
            )
            .border(
                width = if (tabState.isRunning) 1.3.dp else 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        (if (tabState.isRunning) statusColor else accent).copy(alpha = 0.65f),
                        GlassBorderLight.copy(alpha = 0.25f),
                        accent.copy(alpha = 0.22f),
                    )
                ),
                shape = shape,
            )
            .testTag("card_${tabState.label.lowercase()}"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Glossy compact header bar: T1 badge + Run / Wipe / Zoom
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.05f))
                    .border(
                        width = 0.5.dp,
                        color = GlassBorderSubtle,
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (tabState.isRunning) statusColor else accent.copy(alpha = 0.7f))
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = tabState.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniGlassActionButton(
                        icon = if (tabState.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = if (tabState.isRunning) "Stop ${tabState.label}" else "Run ${tabState.label}",
                        tint = if (tabState.isRunning) NeonCrimson else NeonEmerald,
                        onClick = onToggleRun,
                        testTag = "run_${tabState.label.lowercase()}",
                    )
                    MiniGlassActionButton(
                        icon = Icons.Rounded.DeleteSweep,
                        contentDescription = "Wipe ${tabState.label}",
                        tint = NeonOrange,
                        onClick = onWipe,
                        testTag = "wipe_${tabState.label.lowercase()}",
                    )
                    MiniGlassActionButton(
                        icon = Icons.Rounded.OpenInFull,
                        contentDescription = "Zoom ${tabState.label}",
                        tint = NeonCyan,
                        onClick = onZoom,
                        testTag = "zoom_${tabState.label.lowercase()}",
                    )
                }
            }

            if (tabState.isPageLoading) {
                LinearProgressIndicator(
                    progress = { roundedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = accent,
                    trackColor = Color.Transparent,
                )
            }

            // Live WebView body — shown immediately (zero blocking loading veil)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(DeepSpaceBg),
                contentAlignment = Alignment.Center,
            ) {
                val showLiveWebView = tabState.isRunning || hasActivePage

                if (!isZoomedOut && allowWebViewMount) {
                    val targetAlpha = if (showLiveWebView) 1f else 0f
                    AndroidView(
                        factory = { ctx ->
                            ScaledWebViewHost(ctx).also { host ->
                                host.attachWebView(
                                    webView = controller.getOrCreateWebView(),
                                    compact = true,
                                    alpha = targetAlpha,
                                )
                            }
                        },
                        update = { host ->
                            host.attachWebView(
                                webView = controller.getOrCreateWebView(),
                                compact = true,
                                alpha = targetAlpha,
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (isZoomedOut) {
                    Text(
                        text = "${tabState.label} open in Zoom",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(12.dp),
                    )
                }

                // Idle Glassmorphism overlay: "T1 Ready to automate" (only when idle & empty)
                if (!tabState.isRunning && !hasActivePage && !isZoomedOut) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        accent.copy(alpha = 0.14f),
                                        DeepSpaceBg.copy(alpha = 0.92f),
                                    )
                                )
                            )
                            .clickable(onClick = onZoom)
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        GlossyIconBadge(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = "${tabState.label} Ready",
                            startColor = accent,
                            endColor = NeonPurple,
                            size = 34.dp,
                            cornerRadius = 11.dp,
                            iconSize = 17.dp,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${tabState.label} Ready to automate",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                            ),
                            color = TextPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (tabState.isMultiProfileIsolated) "Isolated profile" else "Session sandbox",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = TextMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniGlassActionButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    testTag: String,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .iosPressScale(interactionSource, pressedScale = 0.86f)
            .clip(shape)
            .background(tint.copy(alpha = 0.16f))
            .border(0.8.dp, tint.copy(alpha = 0.45f), shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = tint),
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun ZoomedTabOverlay(
    tabState: TabUiState,
    controller: IsolatedWebViewController,
    accent: Color,
    onToggleRun: () -> Unit,
    onWipe: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val statusColor = statusColorFor(tabState.status, accent)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepSpaceBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Fullscreen toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(GlassFillStrong)
                .border(0.5.dp, GlassBorderSubtle)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MiniGlassActionButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = TextSecondary,
                onClick = { scope.launch { controller.goBack() } },
                testTag = "zoom_back",
            )
            MiniGlassActionButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = "Reload",
                tint = TextSecondary,
                onClick = { scope.launch { controller.reload() } },
                testTag = "zoom_reload",
            )
            MiniGlassActionButton(
                icon = Icons.Rounded.Home,
                contentDescription = "Open meta.ai",
                tint = accent,
                onClick = { scope.launch { controller.loadUrl("https://www.meta.ai/") } },
                testTag = "zoom_home",
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GlassInputFill)
                    .border(0.8.dp, GlassBorderSubtle, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "${tabState.label} · ${tabState.currentUrl.ifBlank { "about:blank" }}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            MiniGlassActionButton(
                icon = if (tabState.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = if (tabState.isRunning) "Stop" else "Run",
                tint = if (tabState.isRunning) NeonCrimson else NeonEmerald,
                onClick = onToggleRun,
                testTag = "zoom_run",
            )
            MiniGlassActionButton(
                icon = Icons.Rounded.DeleteSweep,
                contentDescription = "Wipe session",
                tint = NeonOrange,
                onClick = onWipe,
                testTag = "zoom_wipe",
            )
            MiniGlassActionButton(
                icon = Icons.Rounded.CloseFullscreen,
                contentDescription = "Close Zoom",
                tint = NeonCyan,
                onClick = onClose,
                testTag = "zoom_close",
            )
        }

        if (tabState.isPageLoading) {
            LinearProgressIndicator(
                progress = { (tabState.pageProgress / 100f).coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = accent,
                trackColor = Color.Transparent,
            )
        }

        // Fullscreen live WebView at crisp 1:1 native scale
        AndroidView(
            factory = { ctx ->
                ScaledWebViewHost(ctx).also { host ->
                    val wv = controller.getOrCreateWebView()
                    ScaledWebViewHost.resetScaleForFullscreen(wv)
                    host.attachWebView(webView = wv, compact = false, alpha = 1f)
                }
            },
            update = { host ->
                val wv = controller.getOrCreateWebView()
                ScaledWebViewHost.resetScaleForFullscreen(wv)
                host.attachWebView(webView = wv, compact = false, alpha = 1f)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )

        // Bottom live log strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GlassFillStrong)
                .border(0.5.dp, statusColor.copy(alpha = 0.4f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${tabState.label} · ${AutomationSteps.friendlyLabel(tabState.currentStep)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Cycle #${tabState.taskCount + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
            tabState.logs.takeLast(2).forEach { entry ->
                Text(
                    text = "[${entry.timestamp}] ${entry.message}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (entry.isError) NeonCrimson else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun statusColorFor(status: TabRunStatus, fallback: Color): Color = when (status) {
    TabRunStatus.Ready -> fallback
    TabRunStatus.Running -> NeonEmerald
    TabRunStatus.WaitingCaptcha -> NeonAmber
    TabRunStatus.UploadingSelfie -> NeonCyan
    TabRunStatus.Cooldown -> NeonAmber
    TabRunStatus.Saved -> NeonEmerald
    TabRunStatus.Error -> NeonCrimson
}
