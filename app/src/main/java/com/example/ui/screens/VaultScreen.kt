package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.VaultAccountEntity
import com.example.engine.TotpHelper
import com.example.ui.components.GlassCard
import com.example.ui.components.GlossyIconBadge
import com.example.ui.components.GlowingStatusPill
import com.example.ui.components.TotpCountdownRing
import com.example.ui.components.iosPressScale
import com.example.ui.theme.DeepSpaceSurfaceAlt
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.GlassInputFill
import com.example.ui.theme.NeonCrimson
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.NeonOrange
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.NeonPurpleBright
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun VaultScreen(
    accounts: List<VaultAccountEntity>,
    onExportXlsx: () -> Unit,
    onShareXlsx: () -> Unit,
    onDeleteAccount: (Long) -> Unit,
    onDeleteAll: () -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val remainingSeconds = TotpHelper.remainingSeconds(timestampMs = nowMs)
    val filtered = remember(accounts, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) accounts
        else accounts.filter { acc ->
            acc.phone.lowercase().contains(q) ||
                acc.email.lowercase().contains(q) ||
                acc.initialGmail.lowercase().contains(q) ||
                acc.username.lowercase().contains(q) ||
                acc.country.lowercase().contains(q)
        }
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            containerColor = DeepSpaceSurfaceAlt,
            title = { Text("Clear entire Vault?", color = TextPrimary) },
            text = {
                Text(
                    "This removes all ${accounts.size} saved accounts from the local Vault database. Export XLSX first if you need a backup.",
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAllDialog = false
                        onDeleteAll()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = NeonCrimson),
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 14.dp)
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header stats & XLSX export actions
        GlassCard(
            cornerRadius = 22.dp,
            glowColor = NeonPurple,
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlossyIconBadge(
                            icon = Icons.Rounded.Shield,
                            contentDescription = "Credential Vault",
                            startColor = NeonPurpleBright,
                            endColor = NeonOrange,
                            size = 38.dp,
                            cornerRadius = 12.dp,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Credential Vault",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                            )
                            Text(
                                text = "Offline Room DB · Live RFC 6238 TOTP",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                    }
                    GlowingStatusPill(
                        label = "${accounts.size} SAVED",
                        accentColor = NeonCyan,
                        isPulsing = false,
                    )
                }

                // Actions row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VaultActionPill(
                        text = "Export XLSX",
                        icon = Icons.Rounded.Download,
                        color = NeonEmerald,
                        onClick = onExportXlsx,
                        testTag = "vault_export_xlsx",
                        modifier = Modifier.weight(1f),
                    )
                    VaultActionPill(
                        text = "Share",
                        icon = Icons.Rounded.Share,
                        color = NeonCyan,
                        onClick = onShareXlsx,
                        testTag = "vault_share_xlsx",
                        modifier = Modifier.weight(0.85f),
                    )
                    VaultActionPill(
                        text = "Clear",
                        icon = Icons.Rounded.DeleteSweep,
                        color = NeonCrimson,
                        enabled = accounts.isNotEmpty(),
                        onClick = { showDeleteAllDialog = true },
                        testTag = "vault_clear_all",
                        modifier = Modifier.weight(0.75f),
                    )
                }
            }
        }

        // Search pill bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(GlassInputFill)
                .border(1.dp, GlassBorderSubtle, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Search vault",
                tint = TextMuted,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = "Search phone, email, username, country...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
                        fontSize = 14.sp,
                        color = TextPrimary,
                    ),
                    cursorBrush = SolidColor(NeonCyan),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_search_input"),
                )
            }
        }

        if (filtered.isEmpty()) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(28.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GlossyIconBadge(
                        icon = Icons.Rounded.Shield,
                        contentDescription = null,
                        startColor = NeonPurple.copy(alpha = 0.7f),
                        endColor = NeonCyan.copy(alpha = 0.7f),
                        size = 54.dp,
                        cornerRadius = 18.dp,
                        iconSize = 26.dp,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = if (accounts.isEmpty()) "No saved accounts yet" else "No matching accounts",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (accounts.isEmpty()) {
                            "Completed automation cycles automatically save phone, password, 2FA key, and emails here and export meta_vault.xlsx."
                        } else {
                            "Try searching with a different phone number, email, or country code."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(filtered, key = { _, item -> item.id }) { idx, account ->
                    VaultAccountCard(
                        index = idx + 1,
                        account = account,
                        nowMs = nowMs,
                        remainingSeconds = remainingSeconds,
                        onCopy = { label, text ->
                            copyToClipboard(context, label, text)
                            onCopied("$label copied")
                        },
                        onDelete = { onDeleteAccount(account.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultAccountCard(
    index: Int,
    account: VaultAccountEntity,
    nowMs: Long,
    remainingSeconds: Int,
    onCopy: (String, String) -> Unit,
    onDelete: () -> Unit,
) {
    var revealPassword by remember { mutableStateOf(false) }
    val totpCode = remember(account.twoFaKey, nowMs / 30000L) {
        runCatching { TotpHelper.generateTotpCode(account.twoFaKey, timestampMs = nowMs) }
            .getOrDefault("------")
    }
    val formattedTotp = if (totpCode.length == 6) "${totpCode.substring(0, 3)} ${totpCode.substring(3)}" else totpCode

    GlassCard(
        cornerRadius = 20.dp,
        borderAccent = NeonPurpleBright,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Top row: #index, phone, country, tab badge, delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Brush.horizontalGradient(listOf(NeonPurple, NeonOrange)))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "#$index",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = account.phone,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(NeonCyan.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "${account.country} · ${account.tabLabel}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = NeonCyan,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable(onClick = onDelete)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete account",
                        tint = NeonCrimson.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Live TOTP Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(NeonCyan.copy(alpha = 0.08f))
                    .border(1.dp, NeonCyan.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                    .clickable { onCopy("TOTP code", totpCode) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TotpCountdownRing(remainingSeconds = remainingSeconds, size = 34.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "LIVE 2FA CODE",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = TextMuted,
                        )
                        Text(
                            text = formattedTotp,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                                letterSpacing = 1.6.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = NeonCyan,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy TOTP code",
                    tint = NeonCyan,
                    modifier = Modifier.size(18.dp),
                )
            }

            // Credential lines
            CredentialRow(
                label = "Password",
                value = if (revealPassword) account.password else "•".repeat(account.password.length.coerceIn(6, 14)),
                trailingIcon = if (revealPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                onTrailingClick = { revealPassword = !revealPassword },
                onCopy = { onCopy("Password", account.password) },
            )
            CredentialRow(
                label = "2FA Key",
                value = account.twoFaKey,
                onCopy = { onCopy("2FA Key", account.twoFaKey) },
            )
            if (account.username.isNotBlank()) {
                CredentialRow(
                    label = "Username",
                    value = account.username,
                    onCopy = { onCopy("Username", account.username) },
                )
            }
            if (account.email.isNotBlank()) {
                CredentialRow(
                    label = "Temp Mail",
                    value = account.email,
                    onCopy = { onCopy("Temp Mail", account.email) },
                )
            }

            // Quick copy chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CopyMiniChip("Copy Phone") { onCopy("Phone", account.phone) }
                CopyMiniChip("Copy 2FA") { onCopy("2FA Key", account.twoFaKey) }
                CopyMiniChip("Copy All") {
                    val row = listOf(
                        account.phone,
                        account.password,
                        account.twoFaKey,
                        account.initialGmail,
                        account.email,
                        account.username,
                        account.country,
                    ).joinToString(" | ")
                    onCopy("Account row", row)
                }
            }
        }
    }
}

@Composable
private fun CredentialRow(
    label: String,
    value: String,
    onCopy: () -> Unit,
    trailingIcon: ImageVector? = null,
    onTrailingClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onCopy)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.width(68.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingIcon != null && onTrailingClick != null) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onTrailingClick)
                    .padding(4.dp),
            ) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = "Toggle visibility",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun CopyMiniChip(label: String, onClick: () -> Unit) {
    val shape = CircleShape
    Row(
        modifier = Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(0.8.dp, GlassBorderSubtle, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = label,
            tint = NeonPurpleBright,
            modifier = Modifier.size(12.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = TextSecondary,
        )
    }
}

@Composable
private fun VaultActionPill(
    text: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    testTag: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .height(40.dp)
            .iosPressScale(interactionSource, pressedScale = 0.94f)
            .clip(shape)
            .background(color.copy(alpha = if (enabled) 0.16f else 0.06f))
            .border(1.dp, color.copy(alpha = if (enabled) 0.55f else 0.18f), shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = color),
                onClick = onClick,
            )
            .padding(horizontal = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = text,
            tint = if (enabled) color else TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            ),
            color = if (enabled) TextPrimary else TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
