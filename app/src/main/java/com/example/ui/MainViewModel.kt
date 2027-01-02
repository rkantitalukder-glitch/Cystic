package com.example.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.AppPreferences
import com.example.data.SelfieRepository
import com.example.data.VaultAccountEntity
import com.example.data.VaultRepository
import com.example.engine.AutomationManager
import com.example.engine.XlsxExporter
import com.example.model.AppSettings
import com.example.model.Country2Fa
import com.example.model.DockTab
import com.example.model.LogEntry
import com.example.model.SelfiePhotoState
import com.example.model.TabUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val database = AppDatabase.getInstance(appContext)
    private val vaultRepository = VaultRepository(database.vaultDao())
    val selfieRepository = SelfieRepository(appContext)
    private val preferences = AppPreferences(appContext)

    val automationManager = AutomationManager(
        context = appContext,
        preferences = preferences,
        vaultRepository = vaultRepository,
        selfieRepository = selfieRepository,
    )

    val settings: StateFlow<AppSettings> = preferences.settings

    val vaultAccounts: StateFlow<List<VaultAccountEntity>> = vaultRepository.accounts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val selfieState: StateFlow<SelfiePhotoState> = selfieRepository.state

    private val _selfiePreviewBitmap = MutableStateFlow<Bitmap?>(null)
    val selfiePreviewBitmap: StateFlow<Bitmap?> = _selfiePreviewBitmap.asStateFlow()

    val globalLogs: StateFlow<List<LogEntry>> = automationManager.globalLogs

    private val _selectedDockTab = MutableStateFlow(DockTab.Browser)
    val selectedDockTab: StateFlow<DockTab> = _selectedDockTab.asStateFlow()

    private val _zoomedTabIndex = MutableStateFlow<Int?>(null)
    val zoomedTabIndex: StateFlow<Int?> = _zoomedTabIndex.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    val tabStates: StateFlow<List<TabUiState>> = combine(
        automationManager.engines[0].state,
        automationManager.engines[1].state,
        automationManager.engines[2].state,
        automationManager.engines[3].state,
    ) { t0, t1, t2, t3 ->
        listOf(t0, t1, t2, t3)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = automationManager.engines.map { it.state.value },
    )

    val isMultiProfileSupported: Boolean
        get() = automationManager.controllers.firstOrNull()?.isMultiProfileSupported ?: false

    init {
        refreshSelfiePreview()
        viewModelScope.launch {
            automationManager.lastExportStatus.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _toastMessage.value = msg
                    automationManager.clearExportStatus()
                }
            }
        }
    }

    private fun refreshSelfiePreview() {
        viewModelScope.launch {
            _selfiePreviewBitmap.value = selfieRepository.loadPreviewBitmap(maxDim = 512)
        }
    }

    fun selectDockTab(tab: DockTab) {
        if (tab != DockTab.Browser) {
            _zoomedTabIndex.value = null
        }
        _selectedDockTab.value = tab
    }

    fun zoomTab(index: Int?) {
        _zoomedTabIndex.value = index
    }

    fun setPassword(password: String) {
        preferences.setPassword(password)
    }

    fun setCountry(country: Country2Fa) {
        preferences.setCountry(country)
    }

    fun setBlockMedia(enabled: Boolean) {
        preferences.setBlockMedia(enabled)
    }

    fun setAutoExportXlsx(enabled: Boolean) {
        preferences.setAutoExportXlsx(enabled)
    }

    fun setDesktopUa(enabled: Boolean) {
        automationManager.setDesktopUa(enabled)
    }

    fun setKeepScreenOn(enabled: Boolean) {
        preferences.setKeepScreenOn(enabled)
        _toastMessage.value = if (enabled) {
            "Always Screen On enabled"
        } else {
            "Always Screen On disabled"
        }
    }

    fun startAll() {
        val pw = settings.value.password
        if (pw.length < 6) {
            _toastMessage.value = "Enter a password (min 6 characters) first"
            return
        }
        automationManager.startAll()
    }

    fun stopAll() {
        automationManager.stopAll()
    }

    fun toggleTab(index: Int) {
        val current = tabStates.value.getOrNull(index) ?: return
        if (!current.isRunning && settings.value.password.length < 6) {
            _toastMessage.value = "Enter a password (min 6 characters) first"
            return
        }
        automationManager.toggleTab(index)
    }

    fun wipeTab(index: Int) {
        automationManager.wipeTab(index)
        _toastMessage.value = "T${index + 1} profile wiped cleanly"
    }

    fun updateSelfieFromUri(uri: Uri) {
        viewModelScope.launch {
            selfieRepository.saveCustomPhotoFromUri(uri)
                .onSuccess {
                    refreshSelfiePreview()
                    _toastMessage.value = "Verification selfie updated"
                }
                .onFailure { err ->
                    _toastMessage.value = err.message ?: "Failed to update selfie photo"
                }
        }
    }

    fun resetSelfieToDefault() {
        viewModelScope.launch {
            selfieRepository.resetToDefault()
            refreshSelfiePreview()
            _toastMessage.value = "Reset to default selfie photo"
        }
    }

    fun deleteVaultAccount(id: Long) {
        viewModelScope.launch {
            vaultRepository.deleteById(id)
            _toastMessage.value = "Account removed from vault"
        }
    }

    fun deleteAllVaultAccounts() {
        viewModelScope.launch {
            vaultRepository.deleteAll()
            _toastMessage.value = "Vault cleared"
        }
    }

    fun exportXlsx() {
        viewModelScope.launch {
            val all = vaultRepository.getAllChronological()
            if (all.isEmpty()) {
                _toastMessage.value = "Vault is empty — nothing to export"
                return@launch
            }
            XlsxExporter.exportToDownloads(appContext, all)
                .onSuccess { path ->
                    _toastMessage.value = "Exported ${all.size} accounts to $path"
                }
                .onFailure { err ->
                    _toastMessage.value = err.message ?: "XLSX export failed"
                }
        }
    }

    fun shareXlsx(onShareIntent: (Intent) -> Unit) {
        viewModelScope.launch {
            val all = vaultRepository.getAllChronological()
            if (all.isEmpty()) {
                _toastMessage.value = "Vault is empty — nothing to share"
                return@launch
            }
            runCatching {
                XlsxExporter.createShareIntent(appContext, all)
            }.onSuccess { intent ->
                onShareIntent(intent)
            }.onFailure { err ->
                _toastMessage.value = err.message ?: "Could not prepare share file"
            }
        }
    }

    fun clearLogs() {
        automationManager.clearGlobalLogs()
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showMessage(msg: String) {
        _toastMessage.value = msg
    }

    override fun onCleared() {
        automationManager.destroy()
        super.onCleared()
    }
}
