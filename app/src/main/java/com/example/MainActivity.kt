package com.example

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.DockTab
import com.example.ui.MainViewModel
import com.example.ui.components.DeepSpaceBackground
import com.example.ui.components.FloatingDock
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.ExtensionsScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.theme.DeepSpaceSurfaceAlt
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonPurpleBright
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MetaAutoProRoot()
            }
        }
    }
}

@Composable
private fun MetaAutoProRoot(
    viewModel: MainViewModel = viewModel(),
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tabStates by viewModel.tabStates.collectAsStateWithLifecycle()
    val vaultAccounts by viewModel.vaultAccounts.collectAsStateWithLifecycle()
    val selfieState by viewModel.selfieState.collectAsStateWithLifecycle()
    val selfieBitmap by viewModel.selfiePreviewBitmap.collectAsStateWithLifecycle()
    val globalLogs by viewModel.globalLogs.collectAsStateWithLifecycle()
    val selectedDockTab by viewModel.selectedDockTab.collectAsStateWithLifecycle()
    val zoomedTabIndex by viewModel.zoomedTabIndex.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2600L)
            viewModel.clearToast()
        }
    }

    DisposableEffect(context, settings.keepScreenOn) {
        val window = (context as? Activity)?.window
        if (settings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Back from Vault or Extensions returns cleanly to Browser
    BackHandler(enabled = selectedDockTab != DockTab.Browser) {
        viewModel.selectDockTab(DockTab.Browser)
    }

    val runningCount = tabStates.count { it.isRunning }

    DeepSpaceBackground(modifier = Modifier.fillMaxSize()) {
        // Keep BrowserScreen mounted at all times so the 4 isolated WebViews stay alive
        // and continue running smoothly while viewing Vault or Extensions.
        val showBrowser = selectedDockTab == DockTab.Browser
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(if (showBrowser) 1f else 0f)
                .graphicsLayer {
                    alpha = if (showBrowser) 1f else 0f
                },
        ) {
            BrowserScreen(
                settings = settings,
                tabStates = tabStates,
                controllers = viewModel.automationManager.controllers,
                zoomedTabIndex = zoomedTabIndex,
                onPasswordChange = viewModel::setPassword,
                onCountrySelect = viewModel::setCountry,
                onKeepScreenOnToggle = { viewModel.setKeepScreenOn(!settings.keepScreenOn) },
                onStartAll = viewModel::startAll,
                onStopAll = viewModel::stopAll,
                onToggleTab = viewModel::toggleTab,
                onWipeTab = viewModel::wipeTab,
                onZoomTab = viewModel::zoomTab,
            )
            // Intercept touch on hidden BrowserScreen
            if (!showBrowser) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent()
                                }
                            }
                        }
                )
            }
        }

        // Secondary screens layered cleanly on top
        AnimatedVisibility(
            visible = selectedDockTab == DockTab.Vault,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.zIndex(2f),
        ) {
            VaultScreen(
                accounts = vaultAccounts,
                onExportXlsx = viewModel::exportXlsx,
                onShareXlsx = {
                    viewModel.shareXlsx { intent ->
                        context.startActivity(Intent.createChooser(intent, "Share meta_vault.xlsx"))
                    }
                },
                onDeleteAccount = viewModel::deleteVaultAccount,
                onDeleteAll = viewModel::deleteAllVaultAccounts,
                onCopied = viewModel::showMessage,
            )
        }

        AnimatedVisibility(
            visible = selectedDockTab == DockTab.Extensions,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.zIndex(2f),
        ) {
            ExtensionsScreen(
                settings = settings,
                selfieState = selfieState,
                selfieBitmap = selfieBitmap,
                tabStates = tabStates,
                globalLogs = globalLogs,
                isMultiProfileSupported = viewModel.isMultiProfileSupported,
                onPickSelfie = viewModel::updateSelfieFromUri,
                onResetSelfie = viewModel::resetSelfieToDefault,
                onBlockMediaChange = viewModel::setBlockMedia,
                onAutoExportChange = viewModel::setAutoExportXlsx,
                onDesktopUaChange = viewModel::setDesktopUa,
                onClearLogs = viewModel::clearLogs,
            )
        }

        // Floating glass toast feedback pill above the dock
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(tween(160)) + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut(tween(160)) + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(4f)
                .navigationBarsPadding()
                .padding(bottom = if (zoomedTabIndex != null) 72.dp else 100.dp, start = 20.dp, end = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(DeepSpaceSurfaceAlt.copy(alpha = 0.94f))
                    .border(
                        1.dp,
                        Brush.horizontalGradient(listOf(NeonCyan.copy(alpha = 0.7f), NeonPurpleBright.copy(alpha = 0.7f))),
                        RoundedCornerShape(16.dp),
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = toastMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Floating Dock (hidden only while a tab is zoomed fullscreen)
        AnimatedVisibility(
            visible = zoomedTabIndex == null,
            enter = fadeIn(tween(180)) + slideInVertically(initialOffsetY = { it }),
            exit = fadeOut(tween(140)) + slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(3f),
        ) {
            FloatingDock(
                selectedTab = selectedDockTab,
                vaultCount = vaultAccounts.size,
                runningCount = runningCount,
                onSelectTab = viewModel::selectDockTab,
            )
        }
    }
}
