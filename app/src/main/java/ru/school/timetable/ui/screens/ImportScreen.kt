@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package ru.school.timetable.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import ru.school.timetable.R
import ru.school.timetable.domain.import.TimetableTextParser
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.formatMinuteOfDay
import java.time.DayOfWeek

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
    val weekdays = stringArrayResource(R.array.weekdays_full)
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.import_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(20_000) },
            label = { Text(stringResource(R.string.import_text_label)) },
            minLines = 6,
            maxLines = 14,
            modifier = Modifier.fillMaxWidth(),
        )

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
            text = stringResource(R.string.import_replace_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                viewModel.importTextSchedule(parsed.lessonsByDay()) { count ->
                    showMessage(
                        if (count > 0) {
                            context.getString(R.string.import_saved, count)
                        } else {
                            context.getString(R.string.import_nothing)
                        },
                    )
                }
            },
            enabled = parsed.lessons.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.import_save))
        }

        // Предупреждение о полной замене уже показано выше; кнопка выключена,
        // пока парсер не нашёл ни одной валидной строки.
    }
}

private fun TimetableTextParser.IssueReason.stringRes(): Int = when (this) {
    TimetableTextParser.IssueReason.UNPARSED -> R.string.import_issue_unparsed
    TimetableTextParser.IssueReason.INVALID_TIME -> R.string.import_issue_time
    TimetableTextParser.IssueReason.DUPLICATE_NUMBER -> R.string.import_issue_duplicate
    TimetableTextParser.IssueReason.EMPTY_TITLE -> R.string.import_issue_title
}
