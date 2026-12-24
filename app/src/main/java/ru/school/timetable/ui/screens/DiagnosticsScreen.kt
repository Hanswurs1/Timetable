package ru.school.timetable.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.core.AppLog
import ru.school.timetable.domain.model.SignalKind
import ru.school.timetable.service.ServiceSupervisor
import ru.school.timetable.ui.DiagnosticsUiData
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.StateCheck
import ru.school.timetable.ui.components.batteryOptimizationIgnored
import ru.school.timetable.ui.components.exactAlarmSettingsIntent
import ru.school.timetable.ui.components.exactAlarmsGranted
import ru.school.timetable.ui.components.formatClock
import ru.school.timetable.ui.components.notificationSettingsIntent
import ru.school.timetable.ui.components.notificationsGranted
import ru.school.timetable.ui.components.rememberSystemState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = remember(viewModel) { viewModel.timeProvider.zone() }
    val dateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(Locale.getDefault())
    }
    val notificationGranted = rememberSystemState { notificationsGranted(context) }
    val exactGranted = rememberSystemState { exactAlarmsGranted(context) }
    val batteryIgnored = rememberSystemState { batteryOptimizationIgnored(context) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var refreshTick by remember { mutableIntStateOf(0) }
    val serviceDiagPrefs = remember(context) {
        context.getSharedPreferences(ServiceSupervisor.DIAG_PREFS, Context.MODE_PRIVATE)
    }
    val lastWakeupMs = remember(refreshTick) {
        serviceDiagPrefs.getLong(ServiceSupervisor.KEY_LAST_WAKEUP_MS, 0L)
            .takeIf { it > 0L }
    }
    val lastWakeupAction = remember(refreshTick) {
        serviceDiagPrefs.getString(ServiceSupervisor.KEY_LAST_WAKEUP_ACTION, null)
    }
    val logEntries = remember(refreshTick) {
        AppLog.entries().takeLast(LOG_VISIBLE_ENTRIES).reversed()
    }
    var data by remember { mutableStateOf<DiagnosticsUiData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var testing by remember { mutableStateOf(false) }

    val msgSignalPlayed = stringResource(R.string.message_test_signal_played)
    val msgSignalSkipped = stringResource(R.string.message_test_signal_skipped)
    val msgExported = stringResource(R.string.message_exported)
    val msgExportFailed = stringResource(R.string.message_export_failed)
    val msgImported = stringResource(R.string.message_imported)
    val msgImportFailed = stringResource(R.string.message_import_failed)
    val msgShareFailed = stringResource(R.string.message_share_failed)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshTick++ }

    LaunchedEffect(refreshTick) {
        loading = true
        data = runCatching { viewModel.buildDiagnostics() }.getOrNull()
        loading = false
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = viewModel.exportBackup()
            result.onSuccess { text ->
                val written = runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(text.toByteArray(Charsets.UTF_8))
                        } ?: error("No output stream")
                    }
                }.isSuccess
                showMessage(if (written) msgExported else msgExportFailed)
                if (written) refreshTick++
            }.onFailure {
                showMessage(msgExportFailed)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val raw = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }
            }.getOrNull()
            if (raw.isNullOrBlank()) {
                showMessage(msgImportFailed)
                return@launch
            }
            val result = viewModel.importBackup(raw.take(5_000_000))
            if (result.isSuccess) {
                showMessage(msgImported)
                refreshTick++
            } else {
                showMessage(msgImportFailed)
            }
        }
    }

    val shareBackup: () -> Unit = {
        scope.launch {
            viewModel.exportBackup().onSuccess { text ->
                val shared = runCatching {
                    val uri = withContext(Dispatchers.IO) {
                        val directory = File(context.cacheDir, "share").apply { mkdirs() }
                        val file = File(directory, "timetable-backup.json")
                        file.writeText(text, Charsets.UTF_8)
                        FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file,
                        )
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.app_name))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(
                            send,
                            context.getString(R.string.share_chooser_title),
                        ),
                    )
                }
                if (shared.isFailure) showMessage(msgShareFailed)
            }.onFailure { showMessage(msgShareFailed) }
        }
    }

    val shareLog: () -> Unit = {
        scope.launch {
            val shared = runCatching {
                val uri = withContext(Dispatchers.IO) {
                    val directory = File(context.cacheDir, "share").apply { mkdirs() }
                    val file = File(directory, "timetable-log.txt")
                    file.writeText(AppLog.exportText(), Charsets.UTF_8)
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.app_name))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(
                    Intent.createChooser(
                        send,
                        context.getString(R.string.diagnostics_log_share_chooser),
                    ),
                )
            }
            if (shared.isFailure) showMessage(msgShareFailed)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.diagnostics_permissions)) {
            StateCheck(
                title = stringResource(R.string.diagnostics_notifications),
                ok = notificationGranted,
                detail = stringResource(
                    if (notificationGranted) R.string.diagnostics_granted
                    else R.string.diagnostics_denied,
                ),
            )
            if (!notificationGranted) {
                OutlinedButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            runCatching { context.startActivity(notificationSettingsIntent(context)) }
                        }
                    },
                ) {
                    Text(stringResource(R.string.permission_notifications_action))
                }
            }
            StateCheck(
                title = stringResource(R.string.diagnostics_exact),
                ok = exactGranted,
                detail = stringResource(
                    if (exactGranted) R.string.diagnostics_exact_yes
                    else R.string.diagnostics_exact_no,
                ),
            )
            if (!exactGranted) {
                OutlinedButton(
                    onClick = {
                        exactAlarmSettingsIntent(context)?.let {
                            runCatching { context.startActivity(it) }
                        }
                    },
                ) {
                    Text(stringResource(R.string.permission_exact_action))
                }
            }
            // Диагностика показывает честный системный статус. Если пользователь
            // уже подтвердил исключение вручную, а прошивка (ColorOS/MIUI) флаг не
            // обновила, объясняем это и не блокируем бесконечным предупреждением:
            // компактная кнопка повторного открытия настроек остаётся доступной.
            val batteryConfirmed = settings.batteryOptimizationConfirmed
            StateCheck(
                title = stringResource(R.string.diagnostics_battery),
                ok = batteryIgnored,
                detail = stringResource(
                    when {
                        batteryIgnored -> R.string.diagnostics_battery_ok
                        batteryConfirmed -> R.string.diagnostics_battery_confirmed
                        else -> R.string.diagnostics_battery_no
                    },
                ),
            )
            if (viewModel.isAggressiveOem() && !batteryIgnored) {
                Text(
                    text = stringResource(R.string.diagnostics_oem_battery_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (batteryConfirmed && !batteryIgnored) {
                Text(
                    text = stringResource(R.string.diagnostics_battery_confirmed_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!batteryIgnored) {
                OutlinedButton(
                    onClick = { viewModel.openBatteryOptimizationSettings(context) },
                ) {
                    Text(
                        stringResource(
                            if (batteryConfirmed) {
                                R.string.battery_action_reopen
                            } else {
                                R.string.battery_action
                            },
                        ),
                    )
                }
            }
            // Отдельный OEM-тумблер: автозапуск и «без ограничений» для фоновой
            // работы на ColorOS/MIUI/HyperOS/OneUI живут в карточке приложения,
            // а не в системном диалоге исключения из оптимизации.
            OutlinedButton(
                onClick = { viewModel.openApplicationDetailsSettings(context) },
            ) {
                Text(stringResource(R.string.battery_app_details_action))
            }
        }

        SectionCard(title = stringResource(R.string.diagnostics_alarms)) {
            if (loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.height(24.dp))
                    Text(stringResource(R.string.diagnostics_loading))
                }
            } else {
                val snapshot = data
                if (snapshot == null) {
                    Text(
                        text = stringResource(R.string.diagnostics_load_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    DiagnosticLine(
                        label = stringResource(R.string.diagnostics_exact),
                        value = stringResource(
                            if (snapshot.plan.exactAllowed) R.string.diagnostics_exact_yes
                            else R.string.diagnostics_exact_no,
                        ),
                    )
                    DiagnosticLine(
                        label = stringResource(R.string.diagnostics_next_boundary),
                        value = snapshot.plan.boundaryAt?.let {
                            formatDateTime(it, dateFormatter, zone)
                        } ?: stringResource(R.string.diagnostics_none),
                    )
                    val window = snapshot.plan.activeWindow
                    DiagnosticLine(
                        label = stringResource(R.string.diagnostics_window),
                        value = if (window == null) {
                            stringResource(R.string.diagnostics_none)
                        } else {
                            "${formatDateTime(window.start, dateFormatter, zone)} – " +
                                formatDateTime(window.end, dateFormatter, zone)
                        },
                    )
                    DiagnosticLine(
                        label = stringResource(R.string.diagnostics_signal_count),
                        value = snapshot.plan.signals.size.toString(),
                    )
                    DiagnosticLine(
                        label = stringResource(R.string.diagnostics_wakeups),
                        value = stringResource(
                            R.string.diagnostics_wakeups_value,
                            snapshot.estimatedWakeupsPerDay,
                            snapshot.lessonCount,
                        ),
                    )
                    if (snapshot.estimatedWakeupsPerDay > 40) {
                        Text(
                            text = stringResource(R.string.diagnostics_wakeups_excess),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val sortedSignals = snapshot.plan.signals.sortedBy { it.occurrence.time }
                    if (sortedSignals.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.diagnostics_signals_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        sortedSignals.forEach { planned ->
                            val kind = when (planned.rule.kind) {
                                SignalKind.LESSON_END -> stringResource(R.string.signal_lesson_end)
                                SignalKind.LESSON_START -> stringResource(R.string.signal_lesson_start)
                                SignalKind.BREAK_START -> stringResource(R.string.signal_break_start)
                                SignalKind.BREAK_END -> stringResource(R.string.signal_break_end)
                            }
                            DiagnosticLine(
                                label = stringResource(
                                    R.string.diagnostics_signal_label,
                                    kind,
                                    planned.rule.offsetMinutes,
                                ),
                                value = formatDateTime(
                                    planned.occurrence.time,
                                    dateFormatter,
                                    zone,
                                ),
                            )
                        }
                    }
                    TextButton(onClick = { refreshTick++ }) {
                        Text(stringResource(R.string.action_refresh))
                    }
                }
            }
            val lastWakeupText = lastWakeupMs?.let { millis ->
                stringResource(
                    R.string.diagnostics_last_wakeup_value,
                    formatDateTime(Instant.ofEpochMilli(millis), dateFormatter, zone),
                    lastWakeupAction.orEmpty(),
                )
            } ?: stringResource(R.string.diagnostics_last_wakeup_none)
            DiagnosticStackedLine(
                label = stringResource(R.string.diagnostics_last_wakeup),
                value = lastWakeupText,
            )
        }

        SectionCard(title = stringResource(R.string.diagnostics_energy)) {
            Text(
                text = stringResource(R.string.diagnostics_energy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.diagnostics_fgs_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    scope.launch {
                        testing = true
                        val played = runCatching { viewModel.playTestSignal() }.getOrDefault(false)
                        testing = false
                        showMessage(if (played) msgSignalPlayed else msgSignalSkipped)
                    }
                },
                enabled = !testing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (testing) stringResource(R.string.diagnostics_testing)
                    else stringResource(R.string.diagnostics_test_signal),
                )
            }
        }

        SectionCard(title = stringResource(R.string.diagnostics_backup)) {
            Text(
                text = stringResource(R.string.diagnostics_backup_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        exportLauncher.launch("timetable-backup.json")
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.diagnostics_export))
                }
                OutlinedButton(
                    onClick = {
                        importLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.diagnostics_import))
                }
            }
            Text(
                text = stringResource(R.string.diagnostics_import_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = shareBackup,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.diagnostics_share))
            }
        }

        SectionCard(title = stringResource(R.string.diagnostics_log)) {
            Text(
                text = stringResource(R.string.diagnostics_log_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (logEntries.isEmpty()) {
                Text(
                    text = stringResource(R.string.diagnostics_log_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                logEntries.forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${formatLogTime(entry.timeMillis, zone)} · " +
                                "${entry.level.name} · ${entry.tag}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = entry.message,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(onClick = { refreshTick++ }) {
                    Text(stringResource(R.string.action_refresh))
                }
                OutlinedButton(
                    onClick = shareLog,
                    enabled = logEntries.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.diagnostics_log_share))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DiagnosticStackedLine(label: String, value: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun formatDateTime(
    instant: Instant,
    formatter: DateTimeFormatter,
    zone: ZoneId,
): String {
    val date = instant.atZone(zone).toLocalDate()
    return "${date.format(formatter)} ${formatClock(instant, zone)}"
}

private fun formatLogTime(millis: Long, zone: ZoneId): String {
    val formatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    return Instant.ofEpochMilli(millis)
        .atZone(zone)
        .toLocalTime()
        .format(formatter)
}

private const val LOG_VISIBLE_ENTRIES = 50
