@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package ru.school.timetable.ui.screens

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.school.timetable.R
import ru.school.timetable.calendar.CalendarSync
import ru.school.timetable.data.prefs.AccentChoice
import ru.school.timetable.data.prefs.SignalMode
import ru.school.timetable.data.prefs.ThemeMode
import ru.school.timetable.domain.model.ScheduleProfile
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.AccentDot
import ru.school.timetable.ui.components.LabeledSwitch
import ru.school.timetable.ui.components.LanguageChoices
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.StateCheck
import ru.school.timetable.ui.components.batteryOptimizationIgnored
import ru.school.timetable.ui.components.openBatteryOptimizationSettings
import ru.school.timetable.ui.components.dndAccessIntent
import ru.school.timetable.ui.components.rememberSystemState
import java.util.Locale
import kotlin.math.roundToInt

private val offsetChoices = listOf(1, 2, 3, 5, 10)

/** 0 — sentinel «Всегда» в AppSettings.timerPreviewMinutes. */
private val timerPreviewChoices = listOf(30, 60, 120, 0)
private val profileColors = listOf(
    0xFF2E5BFF.toInt(),
    0xFF00796B.toInt(),
    0xFFB45309.toInt(),
    0xFFC2185B.toInt(),
    0xFF6750A4.toInt(),
    0xFF00695C.toInt(),
)

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
    onOpenExceptions: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenTeachers: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenWeekTemplates: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editingProfile by remember { mutableStateOf<ScheduleProfile?>(null) }
    var deletingProfile by remember { mutableStateOf<ScheduleProfile?>(null) }

    val dndGranted = rememberSystemState {
        context.getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true
    }
    val batteryIgnored = rememberSystemState { batteryOptimizationIgnored(context) }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            viewModel.updateRingtone(uri?.toString())
        }
    }

    val exportToCalendar: () -> Unit = {
        val snapshot = timetable
        if (snapshot == null) {
            showMessage(context.getString(R.string.message_calendar_failed))
        } else {
            scope.launch {
                val created = runCatching {
                    withContext(Dispatchers.IO) { CalendarSync.export(context, snapshot) }
                }.getOrNull()
                showMessage(
                    if (created != null) {
                        context.getString(R.string.message_calendar_exported, created)
                    } else {
                        context.getString(R.string.message_calendar_failed)
                    },
                )
            }
        }
    }
    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.all { it }) {
            exportToCalendar()
        } else {
            showMessage(context.getString(R.string.message_calendar_denied))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.settings_appearance)) {
            Text(
                text = stringResource(R.string.language_title),
                style = MaterialTheme.typography.bodyLarge,
            )
            LanguageChoices(
                selected = settings.language,
                onSelect = viewModel::updateLanguage,
            )
            Text(
                text = stringResource(R.string.settings_theme),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeMode.values().forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { viewModel.updateThemeMode(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                                    ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                    ThemeMode.DARK -> stringResource(R.string.theme_dark)
                                },
                            )
                        },
                    )
                }
            }
            LabeledSwitch(
                title = stringResource(R.string.settings_amoled),
                subtitle = stringResource(R.string.settings_amoled_desc),
                checked = settings.amoledBlack,
                onCheckedChange = viewModel::updateAmoled,
            )
            Text(
                text = stringResource(R.string.settings_accent),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AccentChoice.values().forEach { accent ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.updateAccent(accent) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier.height(42.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            AccentDot(
                                color = accentPreview(accent),
                                selected = settings.accent == accent,
                            )
                        }
                        Text(
                            text = stringResource(accentLabel(accent)),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.sp,
                            ),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }

        SectionCard(title = stringResource(R.string.settings_schedule)) {
            LabeledSwitch(
                title = stringResource(R.string.settings_minute_step),
                subtitle = stringResource(R.string.settings_minute_step_desc),
                checked = settings.minuteStepFive,
                onCheckedChange = viewModel::updateMinuteStepFive,
            )
            LabeledSwitch(
                title = stringResource(R.string.settings_minute_fallback),
                subtitle = stringResource(R.string.settings_minute_fallback_desc),
                checked = settings.useMinuteFallback,
                onCheckedChange = viewModel::updateMinuteFallback,
            )
            Text(
                text = stringResource(R.string.settings_shift),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Shift.values().forEach { shift ->
                    FilterChip(
                        selected = timetable?.activeShift == shift,
                        onClick = { viewModel.setActiveShift(shift) },
                        label = {
                            Text(
                                when (shift) {
                                    Shift.FIRST -> stringResource(R.string.shift_first)
                                    Shift.SECOND -> stringResource(R.string.shift_second)
                                },
                            )
                        },
                    )
                }
            }
            LabeledSwitch(
                title = stringResource(R.string.settings_alternating_weeks),
                subtitle = stringResource(R.string.settings_alternating_weeks_desc),
                checked = timetable?.alternatingWeeksEnabled == true,
                onCheckedChange = viewModel::setAlternatingWeeks,
            )
            var padding by remember(settings.windowPaddingMinutes) {
                mutableFloatStateOf(settings.windowPaddingMinutes.toFloat())
            }
            Text(
                text = stringResource(
                    R.string.settings_window_padding,
                    padding.roundToInt(),
                    settings.effectiveWindowPaddingMinutes,
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.settings_window_padding_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = padding,
                onValueChange = { padding = it },
                valueRange = 5f..60f,
                steps = 10,
                onValueChangeFinished = {
                    viewModel.updateWindowPadding(padding.roundToInt())
                },
            )

            Text(
                text = stringResource(R.string.settings_timer_preview),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.settings_timer_preview_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                timerPreviewChoices.forEach { minutes ->
                    FilterChip(
                        selected = settings.timerPreviewMinutes == minutes,
                        onClick = { viewModel.updateTimerPreview(minutes) },
                        label = {
                            Text(
                                when (minutes) {
                                    30 -> stringResource(R.string.timer_preview_30)
                                    60 -> stringResource(R.string.timer_preview_60)
                                    120 -> stringResource(R.string.timer_preview_120)
                                    else -> stringResource(R.string.timer_preview_always)
                                },
                            )
                        },
                    )
                }
            }
        }

        SectionCard(title = stringResource(R.string.settings_profiles)) {
            Text(
                text = stringResource(R.string.settings_profiles_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            profiles.forEach { profile ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setActiveProfile(profile.id) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(Color(profile.colorArgb), CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (profile.id == timetable?.profileId) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (profile.id == timetable?.profileId) {
                        Text("✓", color = MaterialTheme.colorScheme.primary)
                    }
                    TextButton(onClick = { editingProfile = profile }) {
                        Text(stringResource(R.string.action_edit))
                    }
                    if (profiles.size > 1) {
                        TextButton(onClick = { deletingProfile = profile }) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    editingProfile = ScheduleProfile(
                        id = "",
                        name = "",
                        colorArgb = profileColors.first(),
                        sortOrder = profiles.size,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.profile_add))
            }
        }

        SectionCard(title = stringResource(R.string.homework_title)) {
            LabeledSwitch(
                title = stringResource(R.string.settings_homework_reminders),
                subtitle = stringResource(R.string.settings_homework_reminders_desc),
                checked = settings.homeworkRemindersEnabled,
                onCheckedChange = viewModel::updateHomeworkReminders,
            )
            if (settings.homeworkRemindersEnabled) {
                LabeledSwitch(
                    title = stringResource(R.string.settings_homework_parallel_reminders),
                    subtitle = stringResource(R.string.settings_homework_parallel_reminders_desc),
                    checked = settings.parallelHomeworkRemindersEnabled,
                    onCheckedChange = viewModel::updateParallelHomeworkReminders,
                )
                Text(
                    text = stringResource(R.string.settings_homework_reminder_time),
                    style = MaterialTheme.typography.bodyLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(16, 17, 18, 19, 20).forEach { hour ->
                        FilterChip(
                            selected = settings.homeworkReminderMinutes == hour * 60,
                            onClick = { viewModel.updateHomeworkReminderMinutes(hour * 60) },
                            label = {
                                Text(String.format(Locale.getDefault(), "%02d:00", hour))
                            },
                        )
                    }
                }
            }
        }

        SectionCard(title = stringResource(R.string.settings_signals)) {
            Text(
                text = stringResource(R.string.settings_signal_mode),
                style = MaterialTheme.typography.bodyLarge,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SignalMode.values().forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = settings.signalMode == mode,
                                onClick = { viewModel.updateSignalMode(mode) },
                                role = Role.RadioButton,
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.signalMode == mode,
                            onClick = null,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = when (mode) {
                                SignalMode.SOUND_AND_VIBRATION ->
                                    stringResource(R.string.signal_mode_full)
                                SignalMode.VIBRATION_ONLY ->
                                    stringResource(R.string.signal_mode_vibration)
                                SignalMode.SILENT ->
                                    stringResource(R.string.signal_mode_silent)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_ringtone),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = ringtoneTitle(context, settings.ringtoneUri),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        val existing = settings.ringtoneUri?.let(Uri::parse)
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(
                                RingtoneManager.EXTRA_RINGTONE_TYPE,
                                RingtoneManager.TYPE_ALARM,
                            )
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                        }
                        runCatching { ringtoneLauncher.launch(intent) }
                    },
                ) {
                    Text(stringResource(R.string.settings_ringtone_pick))
                }
            }

            LabeledSwitch(
                title = stringResource(R.string.settings_vibration),
                checked = settings.vibrationEnabled,
                onCheckedChange = viewModel::updateVibration,
            )
            LabeledSwitch(
                title = stringResource(R.string.settings_ramp),
                subtitle = stringResource(R.string.settings_ramp_desc),
                checked = settings.rampVolume,
                onCheckedChange = viewModel::updateRampVolume,
            )
            var duration by remember(settings.signalDurationSeconds) {
                mutableFloatStateOf(settings.signalDurationSeconds.toFloat())
            }
            Text(
                text = stringResource(R.string.settings_duration, duration.roundToInt()),
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = duration,
                onValueChange = { duration = it },
                valueRange = 1f..10f,
                steps = 8,
                onValueChangeFinished = {
                    viewModel.updateSignalDuration(duration.roundToInt())
                },
            )
            LabeledSwitch(
                title = stringResource(R.string.settings_ignore_dnd),
                subtitle = if (dndGranted) {
                    stringResource(R.string.settings_ignore_dnd_desc)
                } else {
                    stringResource(R.string.settings_ignore_dnd_no_access)
                },
                checked = settings.ignoreDnd && dndGranted,
                onCheckedChange = { checked ->
                    if (dndGranted) viewModel.updateIgnoreDnd(checked)
                },
                enabled = dndGranted,
            )
            if (!dndGranted) {
                OutlinedButton(
                    onClick = { runCatching { context.startActivity(dndAccessIntent(context)) } },
                ) {
                    Text(stringResource(R.string.settings_dnd_access))
                }
            }
        }

        SectionCard(title = stringResource(R.string.settings_offsets_title)) {
            Text(
                text = stringResource(R.string.settings_offsets_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OffsetRow(
                title = stringResource(R.string.settings_lesson_end_offsets),
                selected = settings.lessonEndOffsets,
                onChange = viewModel::updateLessonEndOffsets,
            )
            OffsetRow(
                title = stringResource(R.string.settings_lesson_start_offsets),
                selected = settings.lessonStartOffsets,
                onChange = viewModel::updateLessonStartOffsets,
            )
            OffsetRow(
                title = stringResource(R.string.settings_break_start_offsets),
                selected = settings.breakStartOffsets,
                onChange = viewModel::updateBreakStartOffsets,
            )
            OffsetRow(
                title = stringResource(R.string.settings_break_end_offsets),
                selected = settings.breakEndOffsets,
                onChange = viewModel::updateBreakEndOffsets,
            )
            Text(
                text = stringResource(
                    R.string.settings_offsets_count,
                    settings.signalRules.size,
                    settings.signalRules.size * 7,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (settings.signalRules.size >= 16) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = stringResource(R.string.settings_offsets_same_moment),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = stringResource(R.string.settings_tools)) {
            OutlinedButton(
                onClick = onOpenTeachers,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_teachers))
            }
            OutlinedButton(
                onClick = onOpenNotes,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_notes))
            }
            OutlinedButton(
                onClick = onOpenAnalytics,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_analytics))
            }
            OutlinedButton(
                onClick = onOpenImport,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_import_text))
            }
            OutlinedButton(
                onClick = onOpenWeekTemplates,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_week_templates))
            }
            Text(
                text = stringResource(R.string.settings_calendar),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.settings_calendar_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = {
                    if (CalendarSync.hasPermission(context)) {
                        exportToCalendar()
                    } else {
                        calendarPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_CALENDAR,
                                Manifest.permission.WRITE_CALENDAR,
                            ),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_calendar_export))
            }
        }

        SectionCard(title = stringResource(R.string.settings_more)) {
            // Если прошивка не обновляет системный флаг, но пользователь уже
            // подтвердил исключение, не оставляем карточку вечно красной.
            val batteryConfirmed = settings.batteryOptimizationConfirmed
            StateCheck(
                title = stringResource(R.string.battery_title),
                ok = batteryIgnored || batteryConfirmed,
                detail = stringResource(
                    when {
                        batteryIgnored -> R.string.battery_granted
                        batteryConfirmed -> R.string.battery_confirmed_system_off
                        else -> R.string.battery_text
                    },
                ),
            )
            if (!batteryIgnored) {
                OutlinedButton(
                    onClick = {
                        viewModel.updateBatteryOptimizationConfirmed(true)
                        openBatteryOptimizationSettings(context)
                    },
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
            OutlinedButton(onClick = onOpenExceptions, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.settings_exceptions))
            }
            OutlinedButton(onClick = onOpenDiagnostics, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.settings_diagnostics))
            }
        }

        SectionCard(title = stringResource(R.string.settings_about)) {
            Text(
                text = stringResource(R.string.settings_about_text),
                style = MaterialTheme.typography.bodyMedium,
            )
            val version = remember {
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull().orEmpty()
            }
            Text(
                text = stringResource(R.string.settings_version, version),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.settings_wakeup_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(16.dp))
    }

    editingProfile?.let { profile ->
        ProfileDialog(
            initial = profile,
            onDismiss = { editingProfile = null },
            onSave = { updated ->
                if (updated.id.isBlank()) {
                    viewModel.createProfile(updated.name, updated.colorArgb)
                } else {
                    viewModel.updateProfile(updated)
                }
                editingProfile = null
            },
        )
    }

    deletingProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { deletingProfile = null },
            title = { Text(stringResource(R.string.profile_delete_title)) },
            text = { Text(stringResource(R.string.profile_delete_text, profile.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteProfile(profile.id) { deleted ->
                            if (!deleted) showMessage(context.getString(R.string.profile_cannot_delete))
                        }
                        deletingProfile = null
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProfile = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ProfileDialog(
    initial: ScheduleProfile,
    onDismiss: () -> Unit,
    onSave: (ScheduleProfile) -> Unit,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var color by remember(initial.id) { mutableIntStateOf(initial.colorArgb) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial.id.isBlank()) R.string.profile_add else R.string.profile_edit,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.profile_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.profile_color),
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    profileColors.forEach { value ->
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(Color(value), CircleShape)
                                .clickable { color = value },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (value == color) {
                                Text("✓", color = Color.White)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            colorArgb = color,
                        ),
                    )
                },
                enabled = name.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
@Composable
private fun OffsetRow(
    title: String,
    selected: Set<Int>,
    onChange: (Set<Int>) -> Unit,
) {
    Text(text = title, style = MaterialTheme.typography.bodyLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        offsetChoices.forEach { offset ->
            FilterChip(
                selected = offset in selected,
                onClick = {
                    onChange(if (offset in selected) selected - offset else selected + offset)
                },
                label = { Text("$offset") },
            )
        }
    }
}

private fun accentPreview(accent: AccentChoice): Color = when (accent) {
    AccentChoice.BLUE -> Color(0xFF2E5BFF)
    AccentChoice.TEAL -> Color(0xFF00796B)
    AccentChoice.PURPLE -> Color(0xFF6750A4)
    AccentChoice.ORANGE -> Color(0xFFB45309)
    AccentChoice.ROSE -> Color(0xFFC2185B)
}

private fun accentLabel(accent: AccentChoice): Int = when (accent) {
    AccentChoice.BLUE -> R.string.accent_blue
    AccentChoice.TEAL -> R.string.accent_teal
    AccentChoice.PURPLE -> R.string.accent_purple
    AccentChoice.ORANGE -> R.string.accent_orange
    AccentChoice.ROSE -> R.string.accent_rose
}

private fun ringtoneTitle(context: Context, rawUri: String?): String {
    if (rawUri == null) return context.getString(R.string.settings_ringtone_default)
    val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return rawUri
    return runCatching {
        RingtoneManager.getRingtone(context, uri)?.getTitle(context)
    }.getOrNull() ?: context.getString(R.string.settings_ringtone_selected)
}
