package ru.school.timetable.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.BulletText
import ru.school.timetable.ui.components.LanguageChoices
import ru.school.timetable.ui.components.PermissionCard
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.TimeButton
import ru.school.timetable.ui.components.TimePickerDialog
import ru.school.timetable.ui.components.exactAlarmSettingsIntent
import ru.school.timetable.ui.components.exactAlarmsGranted
import ru.school.timetable.ui.components.notificationSettingsIntent
import ru.school.timetable.ui.components.notificationsGranted
import ru.school.timetable.ui.components.rememberSystemState

@Composable
fun OnboardingScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var firstLessonMinute by rememberSaveable { mutableIntStateOf(8 * 60) }
    var lessonDuration by rememberSaveable { mutableIntStateOf(45) }
    var breakDuration by rememberSaveable { mutableIntStateOf(10) }
    var showTimePicker by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var notificationDenied by rememberSaveable { mutableStateOf(false) }

    val notificationGranted = rememberSystemState { notificationsGranted(context) }
    val exactGranted = rememberSystemState { exactAlarmsGranted(context) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationDenied = !granted
    }

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .align(Alignment.CenterHorizontally),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(36.dp),
                )
            }
            Text(
                text = stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.onboarding_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            SectionCard(title = stringResource(R.string.language_title)) {
                LanguageChoices(
                    selected = settings.language,
                    onSelect = viewModel::updateLanguage,
                )
            }

            SectionCard(title = stringResource(R.string.onboarding_how_title)) {
                BulletText(stringResource(R.string.onboarding_point_1))
                BulletText(stringResource(R.string.onboarding_point_2))
                BulletText(stringResource(R.string.onboarding_point_3))
            }

            SectionCard(title = stringResource(R.string.onboarding_setup_title)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_first_lesson),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    TimeButton(
                        label = stringResource(R.string.editor_start),
                        minuteOfDay = firstLessonMinute,
                        onClick = { showTimePicker = true },
                    )
                }
                Stepper(
                    title = stringResource(R.string.onboarding_lesson_duration),
                    suffix = stringResource(R.string.onboarding_minutes, lessonDuration),
                    onMinus = { lessonDuration = (lessonDuration - 5).coerceAtLeast(20) },
                    onPlus = { lessonDuration = (lessonDuration + 5).coerceAtMost(120) },
                )
                Stepper(
                    title = stringResource(R.string.onboarding_break_duration),
                    suffix = stringResource(R.string.onboarding_minutes, breakDuration),
                    onMinus = { breakDuration = (breakDuration - 5).coerceAtLeast(0) },
                    onPlus = { breakDuration = (breakDuration + 5).coerceAtMost(60) },
                )
                Text(
                    text = stringResource(R.string.onboarding_setup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = stringResource(R.string.onboarding_permissions_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            PermissionCard(
                title = stringResource(R.string.permission_notifications_title),
                description = stringResource(R.string.permission_notifications_text),
                granted = notificationGranted,
                actionLabel = stringResource(R.string.permission_notifications_action),
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching { context.startActivity(notificationSettingsIntent(context)) }
                    }
                },
            )
            if (!notificationGranted) {
                TextButton(
                    onClick = {
                        runCatching { context.startActivity(notificationSettingsIntent(context)) }
                    },
                ) {
                    Text(stringResource(R.string.permission_notifications_settings))
                }
            }
            if (notificationDenied && !notificationGranted) {
                Text(
                    text = stringResource(R.string.onboarding_notifications_denied_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PermissionCard(
                title = stringResource(R.string.permission_exact_title),
                description = stringResource(R.string.permission_exact_text),
                granted = exactGranted,
                actionLabel = stringResource(R.string.permission_exact_action),
                onAction = {
                    exactAlarmSettingsIntent(context)?.let {
                        runCatching { context.startActivity(it) }
                    }
                },
            )
            Text(
                text = stringResource(R.string.onboarding_permissions_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = {
                    saving = true
                    viewModel.completeOnboarding(
                        firstLessonMinute = firstLessonMinute,
                        lessonDurationMinutes = lessonDuration,
                        breakDurationMinutes = breakDuration,
                        onComplete = { saving = false },
                    )
                },
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(stringResource(R.string.onboarding_start))
            }
            Text(
                text = stringResource(R.string.onboarding_offline_note),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showTimePicker) {
        TimePickerDialog(
            initialMinuteOfDay = firstLessonMinute,
            minuteStep = 5,
            onDismiss = { showTimePicker = false },
            onConfirm = {
                firstLessonMinute = it
                showTimePicker = false
            },
        )
    }
}

@Composable
private fun Stepper(
    title: String,
    suffix: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onMinus) { Text("−") }
        Text(
            text = suffix,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(88.dp),
        )
        TextButton(onClick = onPlus) { Text("+") }
    }
}
