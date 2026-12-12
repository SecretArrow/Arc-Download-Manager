@file:OptIn(ExperimentalMaterial3Api::class)

package com.arc.downloadmanager.ui.settings

import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arc.downloadmanager.BuildConfig
import com.arc.downloadmanager.R
import com.arc.downloadmanager.data.settings.AppIconStyle
import com.arc.downloadmanager.data.settings.ListStyle
import com.arc.downloadmanager.data.settings.OverwritePolicy
import com.arc.downloadmanager.data.settings.ThemeMode
import com.arc.downloadmanager.data.update.UpdateInfo
import com.arc.downloadmanager.engine.ScheduleWindow
import com.arc.downloadmanager.ui.components.showBiometricPrompt
import com.arc.downloadmanager.ui.theme.ArcHeroBrush
import kotlinx.coroutines.launch

private const val ABOUT_GITHUB_URL = "https://github.com/SecretArrow/Arc-Download-Manager"
private const val EXPORT_FILENAME = "arc-tasks.json"

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showStartPicker by rememberSaveable { mutableStateOf(false) }
    var showEndPicker by rememberSaveable { mutableStateOf(false) }
    val updateInfo by viewModel.updateInfo.collectAsStateWithLifecycle()
    val updateChecking by viewModel.checking.collectAsStateWithLifecycle()
    val updateDismissed by viewModel.updateDismissed.collectAsStateWithLifecycle()
    val upToDateTick by viewModel.upToDateTick.collectAsStateWithLifecycle()
    val updateQueued by viewModel.updateQueued.collectAsStateWithLifecycle()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsStateWithLifecycle()

    // Re-check the notification permission whenever the screen resumes (the banner's
    // deep link opens system settings; the state must refresh when the user returns).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshNotificationPermission()
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // One-shot "you're up to date" toast after a manual update check.
    LaunchedEffect(upToDateTick) {
        if (upToDateTick > 0) {
            Toast.makeText(context, R.string.update_up_to_date, Toast.LENGTH_SHORT).show()
        }
    }

    val folderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        it,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                viewModel.setDefaultDestination(it.toString())
            }
        }

    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let { target ->
                scope.launch {
                    val outcome =
                        runCatching {
                            val export = viewModel.exportTasks()
                            context.contentResolver.openOutputStream(target)?.use { out ->
                                out.write(export.json.toByteArray(Charsets.UTF_8))
                            } ?: error("No output stream for $target")
                            export.count
                        }
                    outcome
                        .onSuccess { count ->
                            Toast.makeText(context, context.getString(R.string.backup_exported, count), Toast.LENGTH_SHORT).show()
                        }
                        .onFailure {
                            Toast.makeText(context, context.getString(R.string.backup_failed), Toast.LENGTH_SHORT).show()
                        }
                }
            }
        }

    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { target ->
                scope.launch {
                    val outcome =
                        runCatching {
                            val text =
                                context.contentResolver.openInputStream(target)?.use { input ->
                                    input.readBytes().toString(Charsets.UTF_8)
                                } ?: error("No input stream for $target")
                            viewModel.importTasks(text)
                        }
                    outcome
                        .onSuccess { result ->
                            Toast.makeText(
                                context,
                                context.getString(R.string.backup_imported, result.added, result.skipped),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        .onFailure {
                            Toast.makeText(context, context.getString(R.string.backup_failed), Toast.LENGTH_SHORT).show()
                        }
                }
            }
        }

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_settings)) }) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
        ) {
            SettingsSection(stringResource(R.string.settings_downloads), icon = Icons.Filled.Download) {
                NumberRow(
                    label = stringResource(R.string.settings_max_concurrent),
                    value = settings.maxConcurrentFiles,
                    range = 1f..10f,
                    onCommit = viewModel::setMaxConcurrent,
                )
                NumberRow(
                    label = stringResource(R.string.settings_max_segments),
                    value = settings.maxSegmentsPerFile,
                    range = 1f..16f,
                    onCommit = viewModel::setMaxSegments,
                )
                SwitchRow(stringResource(R.string.settings_auto_segments), settings.autoDetectSegments, viewModel::setAutoSegments)
                SwitchRow(stringResource(R.string.settings_wifi_only), settings.wifiOnly, viewModel::setWifiOnly)
                SwitchRow(stringResource(R.string.settings_auto_resume), settings.autoResume, viewModel::setAutoResume)
                SwitchRow(stringResource(R.string.settings_auto_retry), settings.autoRetry, viewModel::setAutoRetry)
                Text(
                    stringResource(R.string.settings_auto_retry_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NumberRow(
                    label = stringResource(R.string.settings_retries),
                    value = settings.retryAttempts,
                    range = 0f..20f,
                    onCommit = viewModel::setRetries,
                )
                SwitchRow(stringResource(R.string.settings_notify_complete), settings.notifyCompletion, viewModel::setNotifyCompletion)
                SwitchRow(stringResource(R.string.settings_notify_failure), settings.notifyFailure, viewModel::setNotifyFailure)
                if (!notificationsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Spacer(Modifier.height(8.dp))
                    NotificationsOffBanner(
                        onOpenSettings = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                )
                            }
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.settings_overwrite_policy),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(
                        OverwritePolicy.RENAME to R.string.settings_overwrite_rename,
                        OverwritePolicy.SKIP to R.string.settings_overwrite_skip,
                        OverwritePolicy.REPLACE to R.string.settings_overwrite_replace,
                    ).forEachIndexed { index, (policy, label) ->
                        SegmentedButton(
                            selected = settings.overwritePolicy == policy,
                            onClick = { viewModel.setOverwritePolicy(policy) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = 3),
                        ) { Text(stringResource(label)) }
                    }
                }
                Text(
                    stringResource(R.string.settings_auto_rename_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.settings_default_destination),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                        Text(stringResource(R.string.action_choose_folder))
                    }
                }
            }

            SettingsSection(stringResource(R.string.settings_network), icon = Icons.Filled.Wifi) {
                NumberRow(
                    label = stringResource(R.string.settings_bandwidth_limit),
                    value = settings.bandwidthLimitKBps.toInt(),
                    range = 0f..10240f,
                    steps = 20,
                    onCommit = { viewModel.setBandwidthLimit(it.toLong()) },
                )
                NumberRow(
                    label = stringResource(R.string.netlimit_cellular_title),
                    value = settings.cellularLimitKBps.toInt(),
                    range = 0f..10240f,
                    steps = 20,
                    onCommit = { viewModel.setCellularLimitKBps(it.toLong()) },
                    zeroLabel = stringResource(R.string.netlimit_unlimited),
                )
                Text(
                    stringResource(R.string.netlimit_cellular_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Scheduled downloads ("night quota"): gate automatic starts to a time window.
                SwitchRow(stringResource(R.string.settings_schedule), settings.scheduleEnabled, viewModel::setScheduleEnabled)
                Text(
                    stringResource(R.string.settings_schedule_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TimeRow(
                    label = stringResource(R.string.settings_schedule_start),
                    value = ScheduleWindow.formatMinute(settings.scheduleStartMin),
                    onClick = { showStartPicker = true },
                )
                TimeRow(
                    label = stringResource(R.string.settings_schedule_end),
                    value = ScheduleWindow.formatMinute(settings.scheduleEndMin),
                    onClick = { showEndPicker = true },
                )

                NumberRow(
                    label = stringResource(R.string.settings_connect_timeout),
                    value = settings.connectTimeoutSec,
                    range = 5f..120f,
                    onCommit = viewModel::setConnectTimeout,
                )
                NumberRow(
                    label = stringResource(R.string.settings_read_timeout),
                    value = settings.readTimeoutSec,
                    range = 5f..600f,
                    onCommit = viewModel::setReadTimeout,
                )
            }

            if (showStartPicker) {
                ScheduleTimePicker(
                    initialMinute = settings.scheduleStartMin,
                    onConfirm = {
                        viewModel.setScheduleStart(it)
                        showStartPicker = false
                    },
                    onDismiss = { showStartPicker = false },
                )
            }
            if (showEndPicker) {
                ScheduleTimePicker(
                    initialMinute = settings.scheduleEndMin,
                    onConfirm = {
                        viewModel.setScheduleEnd(it)
                        showEndPicker = false
                    },
                    onDismiss = { showEndPicker = false },
                )
            }

            SettingsSection(stringResource(R.string.settings_storage), icon = Icons.Filled.Storage) {
                NumberRow(
                    label = stringResource(R.string.settings_min_free_space),
                    value = settings.minFreeSpaceMB.toInt(),
                    range = 50f..4096f,
                    onCommit = { viewModel.setMinFreeSpace(it.toLong()) },
                )
                SwitchRow(stringResource(R.string.settings_sha256_after), settings.computeSha256, viewModel::setComputeSha256)
            }

            SettingsSection(stringResource(R.string.settings_appearance), icon = Icons.Filled.Palette) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(
                        ThemeMode.SYSTEM to R.string.settings_theme_system,
                        ThemeMode.LIGHT to R.string.settings_theme_light,
                        ThemeMode.DARK to R.string.settings_theme_dark,
                    ).forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = settings.theme == mode,
                            onClick = { viewModel.setTheme(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = 3),
                        ) { Text(stringResource(label)) }
                    }
                }
                SwitchRow(stringResource(R.string.settings_dynamic_color), settings.dynamicColor, viewModel::setDynamicColor)
                Text(
                    text = stringResource(R.string.settings_list_style),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Same label-to-content gap as the app-icon row below.
                Spacer(Modifier.height(8.dp))
                val listStyles =
                    listOf(
                        ListStyle.DETAILED to R.string.view_detailed,
                        ListStyle.COMPACT to R.string.view_compact,
                        ListStyle.MINIMAL to R.string.view_minimal,
                    )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listStyles.forEachIndexed { index, (style, label) ->
                        SegmentedButton(
                            selected = settings.listStyle == style,
                            onClick = { viewModel.setListStyle(style) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = listStyles.size),
                        ) { Text(stringResource(label)) }
                    }
                }
                AppIconRow(selected = settings.appIcon, onSelect = viewModel::setAppIcon)
                SwitchRow(stringResource(R.string.settings_animations), settings.animations, viewModel::setAnimations)
            }

            SettingsSection(stringResource(R.string.settings_security), icon = Icons.Filled.Lock) {
                SwitchRow(
                    label = stringResource(R.string.settings_app_lock),
                    checked = settings.appLock,
                    onChange = { enable ->
                        if (enable) {
                            // Verify BEFORE persisting: app lock turns on only after a
                            // successful authentication, so a cancelled/failed prompt
                            // can never leave the user locked out on the next launch.
                            val activity = context as? FragmentActivity
                            if (activity != null) {
                                // runCatching guards odd OEM window states; a `false`
                                // return means no usable authenticator (no hardware /
                                // nothing enrolled) — both cases simply keep it off.
                                runCatching {
                                    showBiometricPrompt(
                                        activity,
                                        onSuccess = { viewModel.setAppLock(true) },
                                        onError = { _, _ ->
                                            // cancelled or failed → keep off
                                        },
                                    )
                                }
                            }
                        } else {
                            // Disabling needs no verification.
                            viewModel.setAppLock(false)
                        }
                    },
                )
                Text(
                    stringResource(R.string.settings_app_lock_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsSection(stringResource(R.string.settings_advanced), icon = Icons.Filled.Tune) {
                BackupRow(
                    icon = Icons.Filled.UploadFile,
                    label = stringResource(R.string.backup_export),
                    onClick = { exportLauncher.launch(EXPORT_FILENAME) },
                )
                BackupRow(
                    icon = Icons.Filled.FileOpen,
                    label = stringResource(R.string.backup_import),
                    onClick = { importLauncher.launch(arrayOf("application/json")) },
                )
                TextButton(onClick = viewModel::reset) { Text(stringResource(R.string.settings_reset)) }
            }

            AboutCard(
                version = BuildConfig.VERSION_NAME,
                updateInfo = updateInfo,
                updateDismissed = updateDismissed,
                checking = updateChecking,
                updateQueued = updateQueued,
                onCheckNow = viewModel::checkNow,
                onDismissUpdate = viewModel::dismissUpdate,
                onDownloadUpdate = viewModel::downloadUpdate,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun AboutCard(
    version: String,
    updateInfo: UpdateInfo?,
    updateDismissed: Boolean,
    checking: Boolean,
    updateQueued: Boolean,
    onCheckNow: () -> Unit,
    onDismissUpdate: () -> Unit,
    onDownloadUpdate: (String) -> Unit,
) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(ArcHeroBrush),
            ) {
                // Decorative translucent circles on the gradient band.
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 28.dp, y = (-34).dp)
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f)),
                )
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .offset(x = (-20).dp, y = 24.dp)
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f)),
                )
                // Logo badge overlapping the band edge — white disc + brand-tinted mark,
                // visible in both themes (the raw vector strokes are white).
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .offset(y = 28.dp)
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(androidx.compose.ui.graphics.Color.White)
                            .border(
                                width = 2.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                shape = CircleShape,
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_logo),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Spacer(Modifier.height(36.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(8.dp))
                // Developer credit pill — "Developed by Maragung".
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.about_developed_by, stringResource(R.string.about_developer)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.settings_version, version),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(ABOUT_GITHUB_URL)),
                            )
                        }
                    },
                ) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.about_open_github))
                }
                Spacer(Modifier.height(12.dp))
                // Update banner — only when a newer GitHub release is published and not dismissed.
                updateInfo?.takeIf { !updateDismissed }?.let { info ->
                    UpdateBanner(
                        info = info,
                        queued = updateQueued,
                        onOpen = { url ->
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)),
                                )
                            }
                        },
                        onDownload = onDownloadUpdate,
                        onDismiss = onDismissUpdate,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                TextButton(onClick = onCheckNow, enabled = !checking) {
                    if (checking) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    } else {
                        Icon(Icons.Filled.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(stringResource(R.string.update_check))
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun UpdateBanner(
    info: UpdateInfo,
    queued: Boolean,
    onOpen: (String) -> Unit,
    onDownload: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(info.url) }
                    .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.SystemUpdateAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.update_available, info.tag),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    if (queued) stringResource(R.string.update_queued) else stringResource(R.string.update_open_release),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (!queued) {
                TextButton(onClick = { onDownload(info.tag) }) {
                    Text(
                        stringResource(R.string.update_download_apk),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun BackupRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** "Notifications are turned off" warning with a deep link into the system settings. */
@Composable
private fun NotificationsOffBanner(onOpenSettings: () -> Unit) {
    androidx.compose.material3.Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.NotificationsOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.settings_notifications_off),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.settings_notifications_off_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onOpenSettings) {
                Text(stringResource(R.string.settings_notifications_open))
            }
        }
    }
}

/**
 * Preview gradients for the launcher-icon variants. Keep in sync with the
 * drawable/ic_launcher_bg_*.xml resources used by the manifest activity-aliases.
 */
private fun iconPreviewBrush(style: AppIconStyle): Brush =
    Brush.linearGradient(
        when (style) {
            AppIconStyle.ORBIT -> listOf(Color(0xFF312E81), Color(0xFF6D28D9), Color(0xFFDB2777))
            AppIconStyle.NEBULA -> listOf(Color(0xFF1E293B), Color(0xFF312E81), Color(0xFF7C3AED))
            AppIconStyle.OCEAN -> listOf(Color(0xFF082F49), Color(0xFF0369A1), Color(0xFF22D3EE))
            AppIconStyle.SUNSET -> listOf(Color(0xFF831843), Color(0xFFDB2777), Color(0xFFF0A159))
            AppIconStyle.EMERALD -> listOf(Color(0xFF022C22), Color(0xFF047857), Color(0xFF34D399))
            AppIconStyle.GRAPHITE -> listOf(Color(0xFF0B0B12), Color(0xFF26263A), Color(0xFF3F3F5C))
        },
    )

private fun iconStyleLabel(style: AppIconStyle): Int =
    when (style) {
        AppIconStyle.ORBIT -> R.string.icon_style_orbit
        AppIconStyle.NEBULA -> R.string.icon_style_nebula
        AppIconStyle.OCEAN -> R.string.icon_style_ocean
        AppIconStyle.SUNSET -> R.string.icon_style_sunset
        AppIconStyle.EMERALD -> R.string.icon_style_emerald
        AppIconStyle.GRAPHITE -> R.string.icon_style_graphite
    }

/** Launcher-icon style picker: a horizontally scrolling row of live previews. */
@Composable
private fun AppIconRow(
    selected: AppIconStyle,
    onSelect: (AppIconStyle) -> Unit,
) {
    Column {
        Text(
            text = stringResource(R.string.settings_app_icon),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIconStyle.entries.forEach { style ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val isSelected = selected == style
                    Box(
                        modifier =
                            Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(iconPreviewBrush(style))
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color =
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable { onSelect(style) },
                        contentAlignment = Alignment.Center,
                    ) {
                        // The shared white "Arc Orbit" foreground scales exactly like the
                        // real adaptive icon (mark inside the 108dp canvas safe zone).
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = stringResource(iconStyleLabel(style)),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(iconStyleLabel(style)),
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier =
                        Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TimeRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onClick) { Text(value) }
    }
}

/** Material3 time picker dialog for the schedule window boundaries (always 24 h "HH:mm"). */
@Composable
private fun ScheduleTimePicker(
    initialMinute: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val clamped = ScheduleWindow.clamp(initialMinute)
    val state =
        rememberTimePickerState(
            initialHour = clamped / 60,
            initialMinute = clamped % 60,
            is24Hour = true,
        )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        text = { TimePicker(state = state) },
    )
}

@Composable
private fun NumberRow(
    label: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onCommit: (Int) -> Unit,
    zeroLabel: String? = null,
) {
    var sliderValue by rememberSaveable(value) { mutableStateOf(value.toFloat()) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                zeroLabel?.takeIf { sliderValue.toInt() == 0 } ?: "${sliderValue.toInt()}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Slider(
            value = sliderValue,
            onValueChange = { sliderValue = it },
            onValueChangeFinished = { onCommit(sliderValue.toInt()) },
            valueRange = range,
            steps = steps,
        )
    }
}
