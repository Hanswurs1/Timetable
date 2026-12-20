@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ru.school.timetable.ui.screens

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.domain.model.Teacher
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.SectionCard

@Composable
fun TeachersScreen(
    viewModel: MainViewModel,
    showMessage: (String) -> Unit,
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val teachers by viewModel.teachers.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Teacher?>(null) }
    var deleting by remember { mutableStateOf<Teacher?>(null) }
    val msgSaved = stringResource(R.string.message_teacher_saved)
    val msgDeleted = stringResource(R.string.message_teacher_deleted)

    val subjects = remember(timetable, teachers) {
        (
            timetable?.days?.values.orEmpty()
                .flatMap { it.lessons }
                .map { it.title.trim() }
                .filter { it.isNotBlank() } +
                teachers.map { it.subject }
            )
            .distinct()
            .sorted()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.teacher_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = { editing = Teacher(subject = "", name = "") },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.teacher_add))
        }
        if (subjects.isEmpty()) {
            Text(
                text = stringResource(R.string.teachers_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            subjects.forEach { subject ->
                val teacher = teachers.firstOrNull {
                    it.subject.equals(subject, ignoreCase = true)
                }
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = subject,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (teacher == null || teacher.name.isBlank()) {
                                Text(
                                    text = "—",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    text = teacher.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                val details = listOfNotNull(
                                    teacher.contact.takeIf { it.isNotBlank() },
                                    teacher.room.takeIf { it.isNotBlank() }
                                        ?.let { stringResource(R.string.editor_room_short, it) },
                                ).joinToString(" · ")
                                if (details.isNotBlank()) {
                                    Text(
                                        text = details,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = {
                                editing = teacher ?: Teacher(subject = subject, name = "")
                            },
                        ) {
                            Text(stringResource(R.string.action_edit))
                        }
                        if (teacher != null) {
                            TextButton(onClick = { deleting = teacher }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    editing?.let { teacher ->
        TeacherDialog(
            initial = teacher,
            subjects = subjects,
            onDismiss = { editing = null },
            onSave = { updated ->
                viewModel.saveTeacher(updated)
                editing = null
                showMessage(msgSaved)
            },
        )
    }

    deleting?.let { teacher ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.teacher_delete_title)) },
            text = { Text(stringResource(R.string.teacher_delete_text, teacher.subject)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteTeacher(teacher.subject)
                        deleting = null
                        showMessage(msgDeleted)
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun TeacherDialog(
    initial: Teacher,
    subjects: List<String>,
    onDismiss: () -> Unit,
    onSave: (Teacher) -> Unit,
) {
    var subject by remember(initial.subject) { mutableStateOf(initial.subject) }
    var name by remember(initial) { mutableStateOf(initial.name) }
    var contact by remember(initial) { mutableStateOf(initial.contact) }
    var room by remember(initial) { mutableStateOf(initial.room) }
    val isNew = initial.subject.isBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isNew) R.string.teacher_add else R.string.teacher_edit,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it.take(80) },
                    label = { Text(stringResource(R.string.teacher_subject)) },
                    singleLine = true,
                    enabled = isNew,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isNew && subjects.isNotEmpty()) {
                    Text(
                        text = subjects.joinToString(" · ").take(240),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text(stringResource(R.string.teacher_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = contact,
                    onValueChange = { contact = it.take(120) },
                    label = { Text(stringResource(R.string.teacher_contact)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it.take(20) },
                    label = { Text(stringResource(R.string.teacher_room)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            subject = subject.trim(),
                            name = name.trim(),
                            contact = contact.trim(),
                            room = room.trim(),
                        ),
                    )
                },
                enabled = subject.isNotBlank(),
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
