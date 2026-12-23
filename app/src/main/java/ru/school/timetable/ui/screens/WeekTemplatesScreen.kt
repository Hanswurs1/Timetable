package ru.school.timetable.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.domain.model.WeekTemplate
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.SectionCard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Шаблоны недель: снимок уроков/звонков/выходных активного профиля для
 * быстрой смены расписания. Никаких alarm'ов и фоновой работы — только
 * чтение/запись Room; расписание и план пересобираются существующим
 * collector'ом в MainViewModel.
 */
@Composable
fun WeekTemplatesScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val templates by viewModel.weekTemplates.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    }
    val createdAtFormatter = remember {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    }
    val zone = remember { ZoneId.systemDefault() }

    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var saveName by rememberSaveable { mutableStateOf("") }
    var templateToApply by remember { mutableStateOf<WeekTemplate?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.week_templates_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                saveName = dateFormatter.format(LocalDate.now())
                showSaveDialog = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.week_templates_save))
        }

        if (templates.isEmpty()) {
            Text(
                text = stringResource(R.string.week_templates_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        templates.forEach { template ->
            SectionCard {
                Text(
                    text = template.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(
                        R.string.week_templates_created,
                        createdAtFormatter.format(
                            Instant.ofEpochMilli(template.createdAtEpochMillis).atZone(zone),
                        ),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { templateToApply = template },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.week_templates_apply))
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            viewModel.deleteWeekTemplate(template.id) { success ->
                                if (success) {
                                    showMessage(
                                        context.getString(R.string.week_templates_deleted, template.name),
                                    )
                                }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.week_templates_delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text(stringResource(R.string.week_templates_save_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = saveName,
                    onValueChange = { saveName = it.take(60) },
                    label = { Text(stringResource(R.string.week_templates_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = saveName.trim()
                        showSaveDialog = false
                        if (name.isNotEmpty()) {
                            viewModel.saveWeekTemplate(name) { success ->
                                if (success) {
                                    showMessage(
                                        context.getString(R.string.week_templates_saved, name),
                                    )
                                }
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    templateToApply?.let { template ->
        AlertDialog(
            onDismissRequest = { templateToApply = null },
            title = { Text(stringResource(R.string.week_templates_apply_confirm_title)) },
            text = { Text(stringResource(R.string.week_templates_apply_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        templateToApply = null
                        viewModel.applyWeekTemplate(template.id) { success ->
                            if (success) {
                                showMessage(
                                    context.getString(R.string.week_templates_applied, template.name),
                                )
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.week_templates_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { templateToApply = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
