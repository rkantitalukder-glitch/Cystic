package com.example.engine

import android.content.Context
import android.net.Uri
import android.webkit.ValueCallback
import androidx.core.content.FileProvider
import com.example.data.AppPreferences
import com.example.data.SelfieRepository
import com.example.data.VaultAccountEntity
import com.example.data.VaultRepository
import com.example.model.LogEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates the 4 completely isolated browser tabs (T1, T2, T3, T4):
 * - Each tab has its own IsolatedWebViewController (separate WebView profile)
 * - Each tab has its own MaildropClient (isolated maildrop.cc mailbox)
 * - Each tab has its own TabAutomationEngine coroutine & context
 */
class AutomationManager(
    private val context: Context,
    private val preferences: AppPreferences,
    private val vaultRepository: VaultRepository,
    val selfieRepository: SelfieRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _globalLogs = MutableStateFlow<List<LogEntry>>(emptyList())
    val globalLogs: StateFlow<List<LogEntry>> = _globalLogs.asStateFlow()

    private val _lastExportStatus = MutableStateFlow<String?>(null)
    val lastExportStatus: StateFlow<String?> = _lastExportStatus.asStateFlow()

    val controllers: List<IsolatedWebViewController>
    val engines: List<TabAutomationEngine>

    init {
        PhoneAndIdentityGenerator.attachHistory(
            initialGmails = preferences.getUsedGmails(),
            initialTempMails = preferences.getUsedTempMails(),
            persistGmails = { preferences.saveUsedGmails(it) },
            persistTempMails = { preferences.saveUsedTempMails(it) },
        )

        val tempControllers = mutableListOf<IsolatedWebViewController>()
        val tempEngines = mutableListOf<TabAutomationEngine>()

        for (idx in 0..3) {
            val label = "T${idx + 1}"
            val mailClient = MaildropClient(label)
            lateinit var engineRef: TabAutomationEngine

            val controller = IsolatedWebViewController(
                context = context,
                tabIndex = idx,
                tabLabel = label,
                selfieRepository = selfieRepository,
                blockMediaProvider = { preferences.settings.value.blockMedia },
                desktopUaProvider = { preferences.settings.value.desktopUserAgent },
                onUrlChanged = { url -> engineRef.onUrlUpdated(url) },
                onProgressChanged = { progress, loading -> engineRef.onProgressUpdated(progress, loading) },
                onFileChooserRequested = { callback -> fulfillFileChooserWithActiveSelfie(callback) },
                onErrorReceived = { msg -> engineRef.onWebViewError(msg) },
                onInfoReceived = { msg -> engineRef.onWebViewInfo(msg) },
                onContentReadyChanged = { ready -> engineRef.onContentReadyUpdated(ready) },
            )

            engineRef = TabAutomationEngine(
                tabIndex = idx,
                tabLabel = label,
                scope = scope,
                controller = controller,
                mailClient = mailClient,
                selfieRepository = selfieRepository,
                passwordProvider = { preferences.settings.value.password },
                countryProvider = { preferences.settings.value.selectedCountry },
                onAccountSaved = { entity -> handleAccountSaved(entity) },
                onGlobalLog = { entry -> appendGlobalLog(entry) },
            )

            tempControllers.add(controller)
            tempEngines.add(engineRef)
        }

        controllers = tempControllers
        engines = tempEngines
    }

    private fun fulfillFileChooserWithActiveSelfie(callback: ValueCallback<Array<Uri>>) {
        scope.launch {
            runCatching {
                val file = selfieRepository.getActiveSelfieFileForChooser()
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                callback.onReceiveValue(arrayOf(uri))
            }.onFailure {
                callback.onReceiveValue(null)
            }
        }
    }

    private suspend fun handleAccountSaved(entity: VaultAccountEntity) {
        val all = vaultRepository.saveAccount(entity)
        if (preferences.settings.value.autoExportXlsx) {
            val res = XlsxExporter.exportToDownloads(context, all)
            res.onSuccess { path ->
                _lastExportStatus.value = "Auto-saved $path (${all.size} accounts)"
            }
        }
    }

    private fun appendGlobalLog(entry: LogEntry) {
        _globalLogs.update { cur -> (cur + entry).takeLast(200) }
    }

    fun clearGlobalLogs() {
        _globalLogs.value = emptyList()
    }

    fun clearExportStatus() {
        _lastExportStatus.value = null
    }

    fun startAll() {
        engines.forEachIndexed { idx, engine ->
            if (!engine.state.value.isRunning) {
                scope.launch {
                    // Stagger T2-T4 starts so 4 tabs don't hit Meta's email endpoint at the exact same instant
                    if (idx > 0) kotlinx.coroutines.delay(idx * 1400L)
                    engine.start()
                }
            }
        }
    }

    fun stopAll() {
        engines.forEach { it.stop() }
    }

    fun toggleTab(index: Int) {
        val engine = engines.getOrNull(index) ?: return
        if (engine.state.value.isRunning) engine.stop() else engine.start()
    }

    fun wipeTab(index: Int) {
        engines.getOrNull(index)?.wipeManual()
    }

    fun setDesktopUa(enabled: Boolean) {
        preferences.setDesktopUserAgent(enabled)
        scope.launch {
            controllers.forEach { it.refreshUserAgent(enabled) }
        }
    }

    fun destroy() {
        engines.forEach { it.stop() }
        controllers.forEach { it.destroy() }
        scope.cancel()
    }
}
