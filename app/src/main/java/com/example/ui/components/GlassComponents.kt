package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.DockTab
import com.example.ui.theme.DeepSpaceBg
import com.example.ui.theme.GlassBorderLight
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.GlassFill
import com.example.ui.theme.GlassFillStrong
import com.example.ui.theme.NeonCrimson
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.NeonOrange
import com.example.ui.theme.NeonOrangeBright
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.NeonPurpleBright
import com.example.ui.theme.TabColor1
import com.example.ui.theme.TabColor2
import com.example.ui.theme.TabColor3
import com.example.ui.theme.TabColor4
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

fun tabAccentColor(index: Int): Color = when (index) {
    0 -> TabColor1
    1 -> TabColor2
    2 -> TabColor3
    else -> TabColor4
}

/**
 * iOS-style tactile spring scale-down on press.
 */
fun Modifier.iosPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.95f,
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "iosPressScale",
    )
    this.scale(scale)
}

/**
 * Deep Space Dark canvas with soft drifting neon ambient halos behind Glassmorphism cards.
 */
@Composable
fun DeepSpaceBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val infinite = rememberInfiniteTransition(label = "ambientGlow")
    val drift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ambientDrift",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepSpaceBg),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Neon Purple halo top-left
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonPurple.copy(alpha = 0.28f),
                        NeonPurple.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.14f + 0.06f * drift), h * (0.09f + 0.03f * drift)),
                    radius = w * 0.78f,
                ),
                radius = w * 0.78f,
                center = Offset(w * (0.14f + 0.06f * drift), h * (0.09f + 0.03f * drift)),
            )

            // Neon Orange halo top-right
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonOrange.copy(alpha = 0.18f),
                        NeonOrange.copy(alpha = 0.04f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.90f - 0.05f * drift), h * (0.16f + 0.04f * drift)),
                    radius = w * 0.62f,
                ),
                radius = w * 0.62f,
                center = Offset(w * (0.90f - 0.05f * drift), h * (0.16f + 0.04f * drift)),
            )

            // Neon Cyan halo mid/lower
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonCyan.copy(alpha = 0.18f),
                        NeonCyan.copy(alpha = 0.04f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.22f + 0.10f * drift), h * (0.64f - 0.06f * drift)),
                    radius = w * 0.75f,
                ),
                radius = w * 0.75f,
                center = Offset(w * (0.22f + 0.10f * drift), h * (0.64f - 0.06f * drift)),
            )

            // Neon Purple halo bottom-right
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonPurpleBright.copy(alpha = 0.22f),
                        NeonPurple.copy(alpha = 0.04f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.86f - 0.08f * drift), h * (0.90f - 0.03f * drift)),
                    radius = w * 0.72f,
                ),
                radius = w * 0.72f,
                center = Offset(w * (0.86f - 0.08f * drift), h * (0.90f - 0.03f * drift)),
            )
        }
        content()
    }
}

/**
 * Translucent iOS-style Glassmorphism container with 1dp specular border and subtle neon halo.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    fillColor: Color = GlassFill,
    borderAccent: Color? = null,
    glowColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = remember(borderAccent) {
        if (borderAccent != null) {
            Brush.linearGradient(
                colors = listOf(
                    borderAccent.copy(alpha = 0.65f),
                    GlassBorderLight.copy(alpha = 0.35f),
                    borderAccent.copy(alpha = 0.30f),
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    GlassBorderLight,
                    GlassBorderSubtle,
                    Color.White.copy(alpha = 0.12f),
                )
            )
        }
    }

    Box(
        modifier = modifier
            .then(
                if (glowColor != null) {
                    Modifier.drawBehind {
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    glowColor.copy(alpha = 0.20f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, size.height / 2f),
                                radius = maxOf(size.width, size.height) * 0.72f,
                            ),
                            cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx()),
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        fillColor.copy(alpha = (fillColor.alpha + 0.08f).coerceAtMost(0.95f)),
                        fillColor,
                    )
                )
            )
            .border(width = 1.dp, brush = borderBrush, shape = shape),
    ) {
        // Subtle top glass specular highlight strip
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.08f),
                            Color.Transparent,
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

/**
 * Large Purple → Orange neon gradient button with ripple, press scale, and pulsing glow.
 */
@Composable
fun NeonGradientButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isRunning: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 50.dp,
    cornerRadius: Dp = 18.dp,
    testTag: String = "neon_gradient_button",
) {
    val interactionSource = remember { MutableInteractionSource() }
    val infinite = rememberInfiniteTransition(label = "btnGlow")
    val pulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "btnPulse",
    )

    val startColor by animateColorAsState(
        targetValue = if (isRunning) NeonCrimson else NeonPurple,
        animationSpec = tween(260),
        label = "btnStart",
    )
    val endColor by animateColorAsState(
        targetValue = if (isRunning) NeonOrangeBright else NeonOrange,
        animationSpec = tween(260),
        label = "btnEnd",
    )

    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .height(height)
            .iosPressScale(interactionSource, pressedScale = 0.96f)
            .drawBehind {
                if (enabled) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                startColor.copy(alpha = 0.42f * pulse),
                                endColor.copy(alpha = 0.42f * pulse),
                            )
                        ),
                        topLeft = Offset(-4f, 4f),
                        size = size.copy(width = size.width + 8f, height = size.height + 6f),
                        cornerRadius = CornerRadius(cornerRadius.toPx() + 4f, cornerRadius.toPx() + 4f),
                    )
                }
            }
            .shadow(
                elevation = if (enabled) 12.dp else 0.dp,
                shape = shape,
                ambientColor = startColor,
                spotColor = endColor,
            )
            .clip(shape)
            .background(
                brush = Brush.horizontalGradient(
                    colors = if (enabled) {
                        listOf(startColor, endColor)
                    } else {
                        listOf(startColor.copy(alpha = 0.35f), endColor.copy(alpha = 0.35f))
                    }
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.48f),
                        Color.White.copy(alpha = 0.12f),
                    )
                ),
                shape = shape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                onClick = onClick,
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        // Glossy top sheen for iOS 3D polish
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height * 0.48f)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.24f),
                            Color.Transparent,
                        )
                    )
                )
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 18.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = text,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.3.sp,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Glowing iOS pill status badge (e.g. READY, RUNNING, ERROR, COOLDOWN).
 */
@Composable
fun GlowingStatusPill(
    label: String,
    accentColor: Color,
    isPulsing: Boolean,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "statusPulse")
    val dotAlpha by infinite.animateFloat(
        initialValue = if (isPulsing) 0.35f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "statusDotAlpha",
    )

    val shape = CircleShape
    Row(
        modifier = modifier
            .clip(shape)
            .background(accentColor.copy(alpha = 0.16f))
            .border(1.dp, accentColor.copy(alpha = 0.58f), shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .alpha(dotAlpha)
                .clip(CircleShape)
                .background(accentColor)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
            ),
            color = accentColor,
            maxLines = 1,
        )
    }
}

/**
 * Rounded 3D glossy iOS-style icon badge.
 */
@Composable
fun GlossyIconBadge(
    icon: ImageVector,
    contentDescription: String?,
    startColor: Color,
    endColor: Color,
    size: Dp = 36.dp,
    cornerRadius: Dp = 12.dp,
    iconSize: Dp = 19.dp,
    modifier: Modifier = Modifier,
) {
    val shape: Shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .shadow(8.dp, shape, ambientColor = startColor, spotColor = endColor)
            .clip(shape)
            .background(Brush.linearGradient(listOf(startColor, endColor)))
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.1f))
                ),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(size * 0.45f)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.28f), Color.Transparent)
                    )
                )
        )
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Compact circular countdown ring for TOTP 30-second period.
 */
@Composable
fun TotpCountdownRing(
    remainingSeconds: Int,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    periodSeconds: Int = 30,
) {
    val progress = (remainingSeconds.toFloat() / periodSeconds.toFloat()).coerceIn(0f, 1f)
    val ringColor by animateColorAsState(
        targetValue = when {
            remainingSeconds <= 5 -> NeonCrimson
            remainingSeconds <= 10 -> NeonOrange
            else -> NeonCyan
        },
        animationSpec = tween(250),
        label = "totpColor",
    )

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            drawArc(
                color = ringColor.copy(alpha = 0.18f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke),
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                style = Stroke(width = stroke),
            )
        }
        Text(
            text = "${remainingSeconds}s",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
            ),
            color = ringColor,
        )
    }
}

/**
 * Mac/iOS-style Floating Dock with elevated active icon and neon gradient dot.
 */
@Composable
fun FloatingDock(
    selectedTab: DockTab,
    vaultCount: Int,
    runningCount: Int,
    onSelectTab: (DockTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dockShape = RoundedCornerShape(30.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .shadow(
                    elevation = 22.dp,
                    shape = dockShape,
                    ambientColor = NeonPurple.copy(alpha = 0.5f),
                    spotColor = NeonCyan.copy(alpha = 0.4f),
                )
                .clip(dockShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            GlassFillStrong.copy(alpha = 0.94f),
                            DeepSpaceBg.copy(alpha = 0.92f),
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.30f),
                            NeonPurple.copy(alpha = 0.32f),
                            NeonCyan.copy(alpha = 0.25f),
                        )
                    ),
                    shape = dockShape,
                )
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockItem(
                label = "Browser",
                icon = if (selectedTab == DockTab.Browser) Icons.Rounded.GridView else Icons.Outlined.GridView,
                selected = selectedTab == DockTab.Browser,
                badgeCount = runningCount,
                badgeColor = NeonEmerald,
                accentGradient = listOf(NeonCyan, NeonPurpleBright),
                testTag = "dock_browser",
                onClick = { onSelectTab(DockTab.Browser) },
            )
            DockItem(
                label = "Vault",
                icon = if (selectedTab == DockTab.Vault) Icons.Rounded.Shield else Icons.Outlined.Shield,
                selected = selectedTab == DockTab.Vault,
                badgeCount = vaultCount,
                badgeColor = NeonOrange,
                accentGradient = listOf(NeonPurpleBright, NeonOrange),
                testTag = "dock_vault",
                onClick = { onSelectTab(DockTab.Vault) },
            )
            DockItem(
                label = "Extensions",
                icon = if (selectedTab == DockTab.Extensions) Icons.Rounded.Extension else Icons.Outlined.Extension,
                selected = selectedTab == DockTab.Extensions,
                badgeCount = 0,
                badgeColor = NeonCyan,
                accentGradient = listOf(NeonOrange, NeonCyan),
                testTag = "dock_extensions",
                onClick = { onSelectTab(DockTab.Extensions) },
            )
        }
    }
}

@Composable
private fun DockItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    badgeColor: Color,
    accentGradient: List<Color>,
    testTag: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val elevationY by animateDpAsState(
        targetValue = if (selected) (-6).dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "dockLift",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 0.96f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "dockScale",
    )

    Column(
        modifier = Modifier
            .iosPressScale(interactionSource, pressedScale = 0.90f)
            .clip(RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 36.dp, color = NeonCyan),
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .offset(y = elevationY)
                .scale(iconScale),
            contentAlignment = Alignment.TopEnd,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .shadow(12.dp, RoundedCornerShape(15.dp), ambientColor = accentGradient.first(), spotColor = accentGradient.last())
                        .clip(RoundedCornerShape(15.dp))
                        .background(Brush.linearGradient(accentGradient))
                        .border(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.10f))
                            ),
                            RoundedCornerShape(15.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.25f), Color.Transparent)
                                )
                            )
                    )
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(Color.White.copy(alpha = 0.05f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = TextMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .offset(x = 5.dp, y = (-4).dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                        .border(1.dp, DeepSpaceBg, CircleShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = DeepSpaceBg,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 10.sp,
            ),
            color = if (selected) TextPrimary else TextMuted,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 20.dp else 4.dp)
                .height(3.dp)
                .alpha(if (selected) 1f else 0f)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(NeonPurpleBright, NeonOrange, NeonCyan))),
        )
    }
}
