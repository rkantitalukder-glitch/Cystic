package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AppSettings
import com.example.model.AutomationSteps
import com.example.model.LogEntry
import com.example.model.SelfiePhotoState
import com.example.model.TabUiState
import com.example.ui.components.GlassCard
import com.example.ui.components.GlossyIconBadge
import com.example.ui.components.GlowingStatusPill
import com.example.ui.components.NeonGradientButton
import com.example.ui.components.iosPressScale
import com.example.ui.components.tabAccentColor
import com.example.ui.theme.DeepSpaceBg
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonCrimson
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.NeonOrange
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.NeonPurpleBright
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ExtensionsScreen(
    settings: AppSettings,
    selfieState: SelfiePhotoState,
    selfieBitmap: Bitmap?,
    tabStates: List<TabUiState>,
    globalLogs: List<LogEntry>,
    isMultiProfileSupported: Boolean,
    onPickSelfie: (Uri) -> Unit,
    onResetSelfie: () -> Unit,
    onBlockMediaChange: (Boolean) -> Unit,
    onAutoExportChange: (Boolean) -> Unit,
    onDesktopUaChange: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Zero-permission Android Photo Picker (Google Play policy compliant)
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickSelfie(uri)
        }
    }

    var showStepsList by remember { mutableStateOf(false) }
    var logFilter by remember { mutableStateOf("ALL") }

    val filteredLogs = remember(globalLogs, logFilter) {
        val list = if (logFilter == "ALL") globalLogs else globalLogs.filter { it.tabLabel == logFilter }
        list.takeLast(80).reversed()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
            .padding(top = 8.dp, bottom = 110.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Screen Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlossyIconBadge(
                    icon = Icons.Rounded.Extension,
                    contentDescription = "Extensions & Engine",
                    startColor = NeonOrange,
                    endColor = NeonCyan,
                    size = 38.dp,
                    cornerRadius = 12.dp,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Extensions & Engine",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Meta AI Auto Task v2.0.7 · 29 Steps",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
            GlowingStatusPill(
                label = if (isMultiProfileSupported) "MULTI-PROFILE" else "SANDBOX",
                accentColor = if (isMultiProfileSupported) NeonEmerald else NeonCyan,
                isPulsing = false,
            )
        }

        // --- VERIFICATION SELFIE PHOTO CARD ---
        GlassCard(
            cornerRadius = 22.dp,
            borderAccent = NeonCyan,
            glowColor = NeonCyan,
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = "Selfie photo",
                            tint = NeonCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Verification Selfie Photo",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                    }
                    GlowingStatusPill(
                        label = if (selfieState.isCustom) "CUSTOM" else "DEFAULT",
                        accentColor = if (selfieState.isCustom) NeonOrange else NeonEmerald,
                        isPulsing = false,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Selfie preview thumbnail
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(DeepSpaceBg)
                            .border(
                                1.5.dp,
                                Brush.linearGradient(listOf(NeonCyan, NeonPurpleBright, NeonOrange)),
                                RoundedCornerShape(18.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selfieBitmap != null) {
                            Image(
                                bitmap = selfieBitmap.asImageBitmap(),
                                contentDescription = "Active verification selfie",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (selfieState.isCustom) {
                                "Using your selected photo for automatic Meta selfie verification."
                            } else {
                                "Using the built-in default selfie photo. Tap Change Photo to swap it anytime."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        val kb = (selfieState.sizeBytes / 1024L).coerceAtLeast(1L)
                        Text(
                            text = "JPEG · ${kb} KB · Ready for auto-upload",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NeonGradientButton(
                        text = "Change Photo",
                        icon = Icons.Rounded.PhotoLibrary,
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        height = 44.dp,
                        cornerRadius = 14.dp,
                        testTag = "change_selfie_button",
                        modifier = Modifier.weight(1f),
                    )
                    if (selfieState.isCustom) {
                        val interactionSource = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .height(44.dp)
                                .iosPressScale(interactionSource, 0.94f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, GlassBorderSubtle, RoundedCornerShape(14.dp))
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = ripple(color = NeonOrange),
                                    onClick = onResetSelfie,
                                )
                                .padding(horizontal = 12.dp)
                                .testTag("reset_selfie_button"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset default selfie",
                                tint = NeonOrange,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Reset",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                            )
                        }
                    }
                }
            }
        }

        // --- ENGINE SETTINGS TOGGLES ---
        GlassCard(
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Engine settings",
                        tint = NeonPurpleBright,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Engine Controls",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                }

                SettingSwitchRow(
                    title = "Block heavy media (*.mp4, *.webm, *.mp3)",
                    subtitle = "Saves bandwidth and speeds up 4 parallel tabs",
                    checked = settings.blockMedia,
                    onCheckedChange = onBlockMediaChange,
                    testTag = "toggle_block_media",
                )
                SettingSwitchRow(
                    title = "Auto-export meta_vault.xlsx",
                    subtitle = "Saves updated spreadsheet to Downloads after every cycle",
                    checked = settings.autoExportXlsx,
                    onCheckedChange = onAutoExportChange,
                    testTag = "toggle_auto_export",
                )
                SettingSwitchRow(
                    title = "Desktop User-Agent mode",
                    subtitle = "Switch between mobile and desktop Chrome UA",
                    checked = settings.desktopUserAgent,
                    onCheckedChange = onDesktopUaChange,
                    testTag = "toggle_desktop_ua",
                )
            }
        }

        // --- ISOLATION STATUS + 29-STEP CHECKLIST ---
        GlassCard(
            cornerRadius = 22.dp,
            borderAccent = NeonPurpleBright,
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = "Profile isolation",
                        tint = NeonEmerald,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Isolated Tab Sessions (T1–T4)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                }

                Text(
                    text = "Each tab uses its own WebView profile and its own isolated Maildrop mailbox so cookies, storage, and OTP codes never collide.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                tabStates.forEachIndexed { idx, tab ->
                    val accent = tabAccentColor(idx)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.04f))
                            .border(0.8.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${tab.label} · ${AutomationSteps.friendlyLabel(tab.currentStep)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = tab.tempMail.ifBlank { tab.initialGmail.ifBlank { "No active email yet" } },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${tab.taskCount} done",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonEmerald,
                        )
                    }
                }

                // Expandable 29-step checklist
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(NeonPurple.copy(alpha = 0.14f))
                        .border(0.8.dp, NeonPurpleBright.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .clickable { showStepsList = !showStepsList }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("toggle_steps_list"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "View All 29 Automation Steps",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                    )
                    Icon(
                        imageVector = if (showStepsList) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = NeonPurpleBright,
                    )
                }

                AnimatedVisibility(visible = showStepsList) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AutomationSteps.ALL.forEachIndexed { idx, step ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${(idx + 1).toString().padStart(2, '0')}.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NeonCyan,
                                    modifier = Modifier.width(26.dp),
                                )
                                Text(
                                    text = AutomationSteps.friendlyLabel(step),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = step,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- LIVE ENGINE LOGS TERMINAL ---
        GlassCard(
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = "Live Logs",
                            tint = NeonOrange,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Live Engine Logs",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .clickable(onClick = onClearLogs)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("clear_logs_button"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Clear logs",
                            tint = TextSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                }

                // Filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("ALL", "T1", "T2", "T3", "T4").forEach { filter ->
                        val selected = logFilter == filter
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) NeonCyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                .border(
                                    1.dp,
                                    if (selected) NeonCyan.copy(alpha = 0.7f) else GlassBorderSubtle,
                                    CircleShape,
                                )
                                .clickable { logFilter = filter }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = filter,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) NeonCyan else TextSecondary,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xD905070B))
                        .border(1.dp, GlassBorderSubtle, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (filteredLogs.isEmpty()) {
                        Text(
                            text = "> Waiting for automation logs...",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = TextMuted,
                        )
                    } else {
                        filteredLogs.take(30).forEach { entry ->
                            val color = when {
                                entry.isError -> NeonCrimson
                                entry.tabLabel == "T1" -> NeonCyan
                                entry.tabLabel == "T2" -> NeonPurpleBright
                                entry.tabLabel == "T3" -> NeonOrange
                                else -> NeonEmerald
                            }
                            Text(
                                text = "[${entry.timestamp}] ${entry.tabLabel} · ${entry.message}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                color = color.copy(alpha = 0.92f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = NeonPurpleBright,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
                uncheckedBorderColor = GlassBorderSubtle,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}
