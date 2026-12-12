package com.arc.downloadmanager.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arc.downloadmanager.data.repository.DownloadRepository
import com.arc.downloadmanager.data.repository.ExportResult
import com.arc.downloadmanager.data.repository.ImportResult
import com.arc.downloadmanager.data.repository.TaskBackup
import com.arc.downloadmanager.data.settings.AppIconStyle
import com.arc.downloadmanager.data.settings.EngineSettings
import com.arc.downloadmanager.data.settings.ListStyle
import com.arc.downloadmanager.data.settings.OverwritePolicy
import com.arc.downloadmanager.data.settings.SettingsRepository
import com.arc.downloadmanager.data.settings.ThemeMode
import com.arc.downloadmanager.data.update.UpdateChecker
import com.arc.downloadmanager.data.update.UpdateInfo
import com.arc.downloadmanager.service.NotificationHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val updateChecker: UpdateChecker,
        private val taskBackup: TaskBackup,
        private val downloadRepository: DownloadRepository,
        private val notificationsHelper: NotificationHelper,
    ) : ViewModel() {
        val settings: StateFlow<EngineSettings> =
            settingsRepository.settings
                .stateIn(viewModelScope, SharingStarted.Eagerly, EngineSettings())

        // Update checker (GitHub releases)
        private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
        val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

        private val _checking = MutableStateFlow(false)
        val checking: StateFlow<Boolean> = _checking.asStateFlow()

        private val _updateDismissed = MutableStateFlow(false)
        val updateDismissed: StateFlow<Boolean> = _updateDismissed.asStateFlow()

        /** One-shot tick: incremented after a manual check that found nothing newer. */
        private val _upToDateTick = MutableStateFlow(0)
        val upToDateTick: StateFlow<Int> = _upToDateTick.asStateFlow()

        init {
            refreshUpdate(manual = false)
        }

        fun checkNow() = refreshUpdate(manual = true)

        fun dismissUpdate() {
            _updateDismissed.value = true
        }

        /** True right after the update APK has been queued as a regular download. */
        private val _updateQueued = MutableStateFlow(false)
        val updateQueued: StateFlow<Boolean> = _updateQueued.asStateFlow()

        /** Mirrors the POST_NOTIFICATIONS grant so Settings can show a repair banner. */
        private val _notificationsEnabled = MutableStateFlow(true)
        val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

        fun refreshNotificationPermission() {
            _notificationsEnabled.value = notificationsHelper.canNotify()
        }

        /**
         * Enqueues the latest release APK as a regular download via the engine, using the
         * permanent "latest" URL (redirects to the newest universal APK asset). The engine's
         * tested GitHub release flow (302 -> CDN re-resolve) handles the redirect chain.
         */
        fun downloadUpdate(tag: String) {
            if (_updateQueued.value) return
            viewModelScope.launch {
                val request =
                    com.arc.downloadmanager.domain.model.DownloadRequest(
                        url = "https://github.com/SecretArrow/Arc-Download-Manager/releases/latest/download/app-universal-release.apk",
                        filename = "Arc-$tag.apk",
                        source = com.arc.downloadmanager.domain.model.DownloadSource.MANUAL,
                    )
                val result = runCatching { downloadRepository.add(request) }
                when (result.getOrNull()) {
                    is com.arc.downloadmanager.data.repository.AddResult.Started,
                    is com.arc.downloadmanager.data.repository.AddResult.Duplicate,
                    -> _updateQueued.value = true
                    else -> Unit
                }
            }
        }

        private fun refreshUpdate(manual: Boolean) {
            if (_checking.value) return
            viewModelScope.launch {
                _checking.value = true
                val info = runCatching { updateChecker.check() }.getOrNull()
                _updateInfo.value = info
                _checking.value = false
                if (manual) {
                    _updateDismissed.value = false
                    if (info == null) _upToDateTick.value += 1
                }
            }
        }

        // Task list backup pass-throughs (UI calls these in its own scope).
        suspend fun exportTasks(): ExportResult = taskBackup.export()

        suspend fun importTasks(text: String): ImportResult = taskBackup.importJson(text)

        fun setMaxConcurrent(value: Int) = launch { settingsRepository.setMaxConcurrentFiles(value) }

        fun setMaxSegments(value: Int) = launch { settingsRepository.setMaxSegmentsPerFile(value) }

        fun setAutoSegments(value: Boolean) = launch { settingsRepository.setAutoDetectSegments(value) }

        fun setWifiOnly(value: Boolean) = launch { settingsRepository.setWifiOnly(value) }

        fun setAutoResume(value: Boolean) = launch { settingsRepository.setAutoResume(value) }

        fun setAutoRetry(value: Boolean) = launch { settingsRepository.setAutoRetry(value) }

        fun setNotifyCompletion(value: Boolean) = launch { settingsRepository.setNotifyCompletion(value) }

        fun setNotifyFailure(value: Boolean) = launch { settingsRepository.setNotifyFailure(value) }

        fun setRetries(value: Int) = launch { settingsRepository.setRetryAttempts(value) }

        fun setConnectTimeout(value: Int) = launch { settingsRepository.setConnectTimeout(value) }

        fun setReadTimeout(value: Int) = launch { settingsRepository.setReadTimeout(value) }

        fun setBandwidthLimit(kbps: Long) = launch { settingsRepository.setBandwidthLimit(kbps) }

        fun setCellularLimitKBps(kbps: Long) = launch { settingsRepository.setCellularLimitKBps(kbps) }

        fun setScheduleEnabled(value: Boolean) = launch { settingsRepository.setScheduleEnabled(value) }

        fun setScheduleStart(minute: Int) = launch { settingsRepository.setScheduleStart(minute) }

        fun setScheduleEnd(minute: Int) = launch { settingsRepository.setScheduleEnd(minute) }

        fun setMinFreeSpace(mb: Long) = launch { settingsRepository.setMinFreeSpace(mb) }

        fun setOverwritePolicy(policy: OverwritePolicy) = launch { settingsRepository.setOverwritePolicy(policy) }

        fun setTheme(mode: ThemeMode) = launch { settingsRepository.setTheme(mode) }

        fun setDynamicColor(value: Boolean) = launch { settingsRepository.setDynamicColor(value) }

        fun setListStyle(value: ListStyle) = launch { settingsRepository.setListStyle(value) }

        fun setAppIcon(value: AppIconStyle) = launch { settingsRepository.setAppIcon(value) }

        fun setAnimations(value: Boolean) = launch { settingsRepository.setAnimations(value) }

        fun setDesktopDefault(value: Boolean) = launch { settingsRepository.setDesktopModeDefault(value) }

        fun setPrivateDefault(value: Boolean) = launch { settingsRepository.setPrivateByDefault(value) }

        fun setComputeSha256(value: Boolean) = launch { settingsRepository.setComputeSha256(value) }

        // Called with true only AFTER a successful biometric/device-credential
        // verification in the UI layer; false persists immediately.
        fun setAppLock(value: Boolean) = launch { settingsRepository.setAppLock(value) }

        fun setDefaultDestination(uri: String?) = launch { settingsRepository.setDefaultDestination(uri) }

        fun reset() =
            launch {
                settingsRepository.setTheme(ThemeMode.SYSTEM)
                settingsRepository.setDynamicColor(true)
                settingsRepository.setListStyle(ListStyle.DETAILED)
                settingsRepository.setAppIcon(AppIconStyle.ORBIT)
                settingsRepository.setMaxConcurrentFiles(3)
                settingsRepository.setMaxSegmentsPerFile(4)
                settingsRepository.setRetryAttempts(5)
                settingsRepository.setAutoRetry(true)
                settingsRepository.setWifiOnly(false)
                settingsRepository.setBandwidthLimit(0)
                settingsRepository.setCellularLimitKBps(0)
                settingsRepository.setScheduleEnabled(false)
                settingsRepository.setScheduleStart(1320)
                settingsRepository.setScheduleEnd(360)
                settingsRepository.setDefaultDestination(null)
            }

        private fun launch(block: suspend () -> Unit) {
            viewModelScope.launch { block() }
        }
    }
