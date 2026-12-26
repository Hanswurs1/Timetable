@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package ru.school.timetable.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import ru.school.timetable.R
import ru.school.timetable.data.WeekTemplatePayload
import ru.school.timetable.domain.import.TimetableTextParser
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.QrScannerDialog
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.formatMinuteOfDay
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Куда применять импортированные уроки: в неделю или на одну дату. */
private enum class ImportTarget { WEEK, DATE }

/** Файл docs/CHATBOT_PROMPT.md, упакованный в assets через sourceSets main. */
private const val CHATBOT_PROMPT_ASSET = "CHATBOT_PROMPT.md"

@Composable
fun ImportScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val parser = remember { TimetableTextParser() }
    var text by rememberSaveable { mutableStateOf("") }
    var defaultDayName by rememberSaveable { mutableStateOf(DayOfWeek.MONDAY.name) }
    val defaultDay = remember(defaultDayName) {
        runCatching { DayOfWeek.valueOf(defaultDayName) }.getOrDefault(DayOfWeek.MONDAY)
    }
    val parsed = remember(text, defaultDay) { parser.parse(text, defaultDay) }
    var targetName by rememberSaveable { mutableStateOf(ImportTarget.WEEK.name) }
    val target = runCatching { ImportTarget.valueOf(targetName) }.getOrDefault(ImportTarget.WEEK)
    var dateEpochDay by rememberSaveable {
        mutableStateOf(viewModel.timeProvider.today().toEpochDay())
    }
    val selectedDate = remember(dateEpochDay) { LocalDate.ofEpochDay(dateEpochDay) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val dateFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val weekdays = stringArrayResource(R.array.weekdays_full)
    val context = LocalContext.current

    var showScanner by rememberSaveable { mutableStateOf(false) }
    var scannedPayload by remember { mutableStateOf<WeekTemplatePayload?>(null) }
    var showCameraPermissionDialog by rememberSaveable { mutableStateOf(false) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            showScanner = true
        } else {
            showCameraPermissionDialog = true
        }
    }
    val startQrScanner: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            showScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    val copyChatbotPrompt: () -> Unit = {
        val copied = runCatching {
            val prompt = context.assets.open(CHATBOT_PROMPT_ASSET)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            val clipboard = context.getSystemService(ClipboardManager::class.java)
                ?: error("Clipboard service is unavailable")
            clipboard.setPrimaryClip(
                ClipData.newPlainText(
                    context.getString(R.string.import_copy_prompt),
                    prompt,
                ),
            )
        }.isSuccess
        showMessage(
            context.getString(
                if (copied) R.string.import_prompt_copied else R.string.message_copy_failed,
            ),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard(title = stringResource(R.string.qr_exchange_title)) {
            Text(
                text = stringResource(R.string.qr_scan_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = startQrScanner,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.qr_scan_button))
            }
        }
        Text(
            text = stringResource(R.string.import_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = copyChatbotPrompt,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.import_copy_prompt))
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(20_000) },
            label = { Text(stringResource(R.string.import_text_label)) },
            minLines = 6,
            maxLines = 14,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = stringResource(R.string.import_target),
            style = MaterialTheme.typography.bodyLarge,
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ImportTarget.entries.forEachIndexed { index, item ->
                SegmentedButton(
                    selected = target == item,
                    onClick = { targetName = item.name },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = ImportTarget.entries.size,
                    ),
                ) {
                    Text(
                        stringResource(
                            if (item == ImportTarget.WEEK) {
                                R.string.import_mode_week
                            } else {
                                R.string.import_mode_date
                            },
                        ),
                    )
                }
            }
        }
        if (target == ImportTarget.DATE) {
            OutlinedButton(
                onClick = { showDatePicker = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(
                        R.string.import_date_value,
                        dateFormatter.format(selectedDate),
                    ),
                )
            }
        }

        Text(
            text = stringResource(R.string.import_day),
            style = MaterialTheme.typography.bodyLarge,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DayOfWeek.values().forEach { day ->
                FilterChip(
                    selected = defaultDay == day,
                    onClick = { defaultDayName = day.name },
                    label = { Text(weekdays[day.value - 1]) },
                )
            }
        }

        SectionCard {
            Text(
                text = stringResource(R.string.import_preview_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (parsed.lessons.isEmpty()) {
                Text(
                    text = stringResource(R.string.import_preview_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                parsed.lessons.forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.import_preview_day_line,
                                weekdays[entry.dayOfWeek.value - 1],
                                entry.lesson.number,
                                entry.lesson.title,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${formatMinuteOfDay(entry.lesson.startMinute)}–" +
                                formatMinuteOfDay(entry.lesson.endMinute),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (parsed.issues.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                parsed.issues.take(20).forEach { issue ->
                    Text(
                        text = stringResource(
                            R.string.import_issue_line,
                            issue.lineNumber,
                            stringResource(issue.reason.stringRes()),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Text(
            text = stringResource(
                if (target == ImportTarget.WEEK) {
                    R.string.import_replace_warning
                } else {
                    R.string.import_replace_warning_date
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                val lessonsByDay = parsed.lessonsByDay()
                val onResult: (Int) -> Unit = { count ->
                    showMessage(
                        when {
                            count <= 0 -> context.getString(R.string.import_nothing)
                            target == ImportTarget.DATE -> context.getString(
                                R.string.import_saved_for_date,
                                dateFormatter.format(selectedDate),
                                count,
                            )
                            else -> context.getString(R.string.import_saved, count)
                        },
                    )
                }
                if (target == ImportTarget.DATE) {
                    viewModel.importTextScheduleForDate(selectedDate, lessonsByDay, onResult)
                } else {
                    viewModel.importTextSchedule(lessonsByDay, onResult)
                }
            },
            enabled = parsed.lessons.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.import_save))
        }

        if (showDatePicker) {
            val datePickerState = rememberDatePickerState(
                initialSelectedDateMillis = selectedDate
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli(),
            )
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(
                        onClick = {
                            datePickerState.selectedDateMillis?.let { millis ->
                                dateEpochDay = Instant.ofEpochMilli(millis)
                                    .atZone(ZoneOffset.UTC)
                                    .toLocalDate()
                                    .toEpochDay()
                            }
                            showDatePicker = false
                        },
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePicker = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            ) {
                DatePicker(state = datePickerState)
            }
        }

        // Предупреждение о полной замене уже показано выше; кнопка выключена,
        // пока парсер не нашёл ни одной валидной строки.
    }

    if (showScanner) {
        QrScannerDialog(
            onDismiss = { showScanner = false },
            onScanned = { payload ->
                // Сначала закрываем сканер: диалог уходит из композиции и
                // немедленно освобождает камеру, затем показываем предпросмотр.
                showScanner = false
                scannedPayload = payload
            },
        )
    }

    if (showCameraPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showCameraPermissionDialog = false },
            title = { Text(stringResource(R.string.qr_camera_permission_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.qr_camera_permission_explanation))
                    Text(
                        text = stringResource(R.string.qr_camera_permission_denied),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCameraPermissionDialog = false
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                ) {
                    Text(stringResource(R.string.qr_permission_allow))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCameraPermissionDialog = false
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        val opened = runCatching { context.startActivity(intent) }.isSuccess
                        if (!opened) {
                            showMessage(context.getString(R.string.qr_permission_settings_failed))
                        }
                    },
                ) {
                    Text(stringResource(R.string.qr_permission_open_settings))
                }
            },
        )
    }

    scannedPayload?.let { payload ->
        QrImportPreviewDialog(
            payload = payload,
            onDismiss = { scannedPayload = null },
            onImport = {
                viewModel.applyQrSchedule(payload) { success ->
                    if (success) scannedPayload = null
                    showMessage(
                        context.getString(
                            if (success) R.string.qr_import_success else R.string.qr_import_failed,
                        ),
                    )
                }
            },
        )
    }
}

@Composable
private fun QrImportPreviewDialog(
    payload: WeekTemplatePayload,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
) {
    val weekdaysFull = stringArrayResource(R.array.weekdays_full)
    val lessons = remember(payload) {
        payload.lessons.sortedWith(
            compareBy(
                { it.dayOfWeek },
                { it.lesson.number },
                { it.lesson.startMinute },
                { it.lesson.title },
            ),
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.qr_preview_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.qr_preview_count, lessons.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (lessons.isEmpty()) {
                    Text(
                        text = stringResource(R.string.qr_preview_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    lessons.forEach { entry ->
                        val lesson = entry.lesson
                        val dayName = weekdaysFull.getOrElse(entry.dayOfWeek - 1) {
                            entry.dayOfWeek.toString()
                        }
                        val title = if (lesson.title.isBlank()) {
                            stringResource(R.string.lesson_plain, lesson.number)
                        } else {
                            lesson.title
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(
                                    R.string.import_preview_day_line,
                                    dayName,
                                    lesson.number,
                                    title,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(
                                    R.string.qr_preview_lesson,
                                    lesson.room.ifBlank { "—" },
                                    formatMinuteOfDay(lesson.startMinute),
                                    formatMinuteOfDay(lesson.endMinute),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.qr_preview_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onImport,
                enabled = lessons.isNotEmpty(),
            ) {
                Text(stringResource(R.string.qr_import_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

private fun TimetableTextParser.IssueReason.stringRes(): Int = when (this) {
    TimetableTextParser.IssueReason.UNPARSED -> R.string.import_issue_unparsed
    TimetableTextParser.IssueReason.INVALID_TIME -> R.string.import_issue_time
    TimetableTextParser.IssueReason.DUPLICATE_NUMBER -> R.string.import_issue_duplicate
    TimetableTextParser.IssueReason.EMPTY_TITLE -> R.string.import_issue_title
}
