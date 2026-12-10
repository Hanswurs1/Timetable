@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ru.school.timetable.ui.screens

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.data.prefs.AccentChoice
import ru.school.timetable.data.prefs.SignalMode
import ru.school.timetable.data.prefs.ThemeMode
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.AccentDot
import ru.school.timetable.ui.components.LabeledSwitch
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.StateCheck
import ru.school.timetable.ui.components.batteryOptimizationIgnored
import ru.school.timetable.ui.components.batteryOptimizationIntent
import ru.school.timetable.ui.components.dndAccessIntent
import ru.school.timetable.ui.components.rememberSystemState
import kotlin.math.roundToInt

private val offsetChoices = listOf(1, 2, 3, 5, 10)

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onOpenExceptions: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val context = LocalContext.current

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.settings_appearance)) {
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
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                AccentChoice.values().forEach { accent ->
                    Box(
                        modifier = Modifier
                            .clickable { viewModel.updateAccent(accent) }
                            .padding(2.dp),
                    ) {
                        AccentDot(
                            color = accentPreview(accent),
                            selected = settings.accent == accent,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AccentChoice.values().forEach { accent ->
                    TextButton(onClick = { viewModel.updateAccent(accent) }) {
                        Text(
                            text = stringResource(accentLabel(accent)),
                            style = MaterialTheme.typography.labelSmall,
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
        }

        SectionCard(title = stringResource(R.string.settings_signals)) {
            Text(
                text = stringResource(R.string.settings_signal_mode),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SignalMode.values().forEach { mode ->
                    FilterChip(
                        selected = settings.signalMode == mode,
                        onClick = { viewModel.updateSignalMode(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    SignalMode.SOUND_AND_VIBRATION ->
                                        stringResource(R.string.signal_mode_full)
                                    SignalMode.VIBRATION_ONLY ->
                                        stringResource(R.string.signal_mode_vibration)
                                    SignalMode.SILENT ->
                                        stringResource(R.string.signal_mode_silent)
                                },
                            )
                        },
                    )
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
        }

        SectionCard(title = stringResource(R.string.settings_more)) {
            StateCheck(
                title = stringResource(R.string.battery_title),
                ok = batteryIgnored,
                detail = if (batteryIgnored) {
                    stringResource(R.string.battery_granted)
                } else {
                    stringResource(R.string.battery_text)
                },
            )
            if (!batteryIgnored) {
                OutlinedButton(
                    onClick = {
                        runCatching { context.startActivity(batteryOptimizationIntent(context)) }
                    },
                ) {
                    Text(stringResource(R.string.battery_action))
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

private fun ringtoneTitle(context: android.content.Context, rawUri: String?): String {
    if (rawUri == null) return context.getString(R.string.settings_ringtone_default)
    val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return rawUri
    return runCatching {
        RingtoneManager.getRingtone(context, uri)?.getTitle(context)
    }.getOrNull() ?: context.getString(R.string.settings_ringtone_selected)
}
