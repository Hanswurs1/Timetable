package ru.school.timetable.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import ru.school.timetable.R
import ru.school.timetable.data.ProfileTimetable
import ru.school.timetable.domain.CombinedScheduleEngine
import ru.school.timetable.domain.ScheduleEngine
import ru.school.timetable.domain.model.DayKind
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.OffReason
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.ScheduleProfile
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.WeekParity
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.PermissionCard
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.countdownText
import ru.school.timetable.ui.components.exactAlarmSettingsIntent
import ru.school.timetable.ui.components.exactAlarmsGranted
import ru.school.timetable.ui.components.formatClock
import ru.school.timetable.ui.components.formatMinuteOfDay
import ru.school.timetable.ui.components.notificationSettingsIntent
import ru.school.timetable.ui.components.notificationsGranted
import ru.school.timetable.ui.components.rememberNow
import ru.school.timetable.ui.components.rememberSystemState
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Период сверки живого сервиса с окном, пока главная видна. */
private const val WATCHDOG_INTERVAL_MS = 30_000L

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onOpenEditor: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHomework: () -> Unit,
    onOpenAnalytics: () -> Unit,
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val allTimetables by viewModel.allTimetables.collectAsStateWithLifecycle()
    val homework by viewModel.homework.collectAsStateWithLifecycle()
    val now by rememberNow()

    // Watchdog живого уведомления: раз в 30 секунд сверяем FGS с актуальным
    // окном (например, после убийства сервиса OEM'ом). Работает только пока
    // главная видна (RESUMED); в фоне цикл останавливается — по §0 никаких
    // фоновых циклов.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(WATCHDOG_INTERVAL_MS)
                viewModel.ensureLiveService()
            }
        }
    }

    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val fullDateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault())
    }
    val snapshot = timetable ?: return
    val parallelProfiles = remember(allTimetables, snapshot.profileId, settings.parallelProfileIds) {
        allTimetables.filter { entry ->
            entry.profile.id != snapshot.profileId &&
                entry.profile.id in settings.parallelProfileIds
        }
    }
    val engine = remember(snapshot) { ScheduleEngine(snapshot) }
    val primaryState = remember(engine, now) { engine.stateAt(now, zone) }
    val combinedEngine = remember(snapshot, parallelProfiles) {
        CombinedScheduleEngine(snapshot, parallelProfiles.map { it.timetable })
    }
    val state = remember(combinedEngine, now) { combinedEngine.stateAt(now, zone).state }
    var showParallelDialog by rememberSaveable { mutableStateOf(false) }

    val notificationGranted = rememberSystemState { notificationsGranted(context) }
    val exactGranted = rememberSystemState { exactAlarmsGranted(context) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val weekdays = stringArrayResource(R.array.weekdays_short)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = state.date.format(fullDateFormatter),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ProfileSwitcher(
            profiles = profiles,
            activeProfileId = snapshot.profileId,
            parallelCount = parallelProfiles.size,
            onSelect = viewModel::setActiveProfile,
            onEditParallel = { showParallelDialog = true },
        )

        HeroCard(
            state = state,
            now = now,
            timerPreviewMinutes = settings.timerPreviewMinutes,
        )

        HomeworkSummaryCard(
            homework = homework,
            today = state.date,
            onOpenHomework = onOpenHomework,
            onOpenAnalytics = onOpenAnalytics,
        )

        if (!notificationGranted || !exactGranted) {
            Text(
                text = stringResource(R.string.home_permissions_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (!notificationGranted) {
            PermissionCard(
                title = stringResource(R.string.permission_notifications_title),
                description = stringResource(R.string.permission_notifications_home),
                granted = false,
                actionLabel = stringResource(R.string.permission_notifications_action),
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching { context.startActivity(notificationSettingsIntent(context)) }
                    }
                },
            )
            TextButton(
                onClick = {
                    runCatching { context.startActivity(notificationSettingsIntent(context)) }
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.permission_notifications_settings))
            }
        }
        if (!exactGranted) {
            PermissionCard(
                title = stringResource(R.string.permission_exact_title),
                description = stringResource(R.string.permission_exact_home),
                granted = false,
                actionLabel = stringResource(R.string.permission_exact_action),
                onAction = {
                    exactAlarmSettingsIntent(context)?.let {
                        runCatching { context.startActivity(it) }
                    }
                },
            )
        }

        TodayScheduleCard(state = primaryState, weekdays = weekdays)

        parallelProfiles.forEach { entry ->
            ParallelProfileCard(
                profile = entry.profile,
                timetable = entry.timetable,
                now = now,
                zone = zone,
                timerPreviewMinutes = settings.timerPreviewMinutes,
            )
        }

        WeekPagerCard(
            timetable = snapshot,
            allTimetables = allTimetables,
            today = state.date,
        )

        if (primaryState.kind != DayKind.SCHOOL_DAY || primaryState.phase == Phase.AFTER_SCHOOL) {
            NextSchoolCard(state = primaryState, weekdays = weekdays)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(onClick = onOpenEditor, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.home_edit_schedule))
            }
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.home_settings))
            }
        }

        if (settings.useMinuteFallback) {
            Text(
                text = stringResource(R.string.home_minute_fallback_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    if (showParallelDialog) {
        ParallelProfilesDialog(
            profiles = profiles,
            activeProfileId = snapshot.profileId,
            selectedIds = settings.parallelProfileIds,
            onDismiss = { showParallelDialog = false },
            onConfirm = { ids ->
                viewModel.updateParallelProfiles(ids)
                showParallelDialog = false
            },
        )
    }
}

@Composable
private fun HeroCard(state: DayState, now: Instant, timerPreviewMinutes: Int) {
    val accentColor = when (state.phase) {
        Phase.LESSON -> MaterialTheme.colorScheme.primaryContainer
        Phase.BREAK -> MaterialTheme.colorScheme.secondaryContainer
        Phase.BEFORE_SCHOOL -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = accentColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = phaseLabel(state),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            val timerTarget = when (state.phase) {
                // Урок и перемена — активные сегменты: таймер виден всегда.
                Phase.LESSON, Phase.BREAK -> state.segmentEnd.takeIf { it.isAfter(now) }

                // До первого звонка показываем отсчёт только в выбранном окне.
                Phase.BEFORE_SCHOOL -> state.segmentEnd.takeIf {
                    it.isAfter(now) && timerIsVisible(now, it, timerPreviewMinutes)
                }

                // После уроков, в выходной и на каникулах обратный отсчёт до
                // следующего учебного дня не показываем — таймер скрыт.
                Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> null
            }

            if (timerTarget != null) {
                Text(
                    text = countdownText(now, timerTarget),
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Text(
                    text = countdownLabel(state),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = placeholderText(state),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (state.phase == Phase.LESSON) {
                val lesson = state.lesson
                if (lesson != null) {
                    LessonTimingText(lesson = lesson)
                    LinearProgressIndicator(
                        progress = {
                            val total = (state.segmentEnd.toEpochMilli() - state.segmentStart.toEpochMilli())
                                .coerceAtLeast(1L)
                            val elapsed = (now.toEpochMilli() - state.segmentStart.toEpochMilli())
                                .coerceIn(0L, total)
                            elapsed.toFloat() / total.toFloat()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (state.phase == Phase.BREAK) {
                val next = state.nextLesson
                if (next != null) {
                    Text(
                        text = stringResource(R.string.home_next_lesson, next.number, timeRange(next)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else if (state.phase == Phase.BEFORE_SCHOOL) {
                val next = state.nextLesson
                if (next != null) {
                    Text(
                        text = stringResource(R.string.home_first_lesson, timeRange(next)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }

            val segmentTime = when (state.phase) {
                Phase.LESSON, Phase.BREAK, Phase.BEFORE_SCHOOL ->
                    String.format(
                        Locale.getDefault(),
                        "%s – %s",
                        formatClock(state.segmentStart),
                        formatClock(state.segmentEnd),
                    )

                else -> null
            }
            if (segmentTime != null && state.phase != Phase.LESSON) {
                Text(
                    text = segmentTime,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun phaseLabel(state: DayState): String = when (state.phase) {
    Phase.BEFORE_SCHOOL -> stringResource(R.string.phase_before_school)
    Phase.LESSON -> {
        val lesson = state.lesson
        if (lesson?.title.isNullOrBlank()) {
            stringResource(R.string.phase_lesson_number, lesson?.number ?: 0)
        } else {
            stringResource(R.string.phase_lesson_named, lesson?.number ?: 0, lesson?.title.orEmpty())
        }
    }

    Phase.BREAK -> {
        val minutes = ((state.segmentEnd.toEpochMilli() - state.segmentStart.toEpochMilli()) / 60_000L)
            .toInt()
            .coerceAtLeast(1)
        stringResource(R.string.phase_break, minutes)
    }

    Phase.AFTER_SCHOOL -> stringResource(R.string.phase_after_school)
    Phase.DAY_OFF -> when (state.offReason) {
        OffReason.HOLIDAY -> state.holidayTitle?.let {
            stringResource(R.string.phase_holiday_named, it)
        } ?: stringResource(R.string.phase_holiday)

        OffReason.WEEKEND -> stringResource(R.string.phase_weekend)
        OffReason.DATE_EXCEPTION -> stringResource(R.string.phase_exception)
        OffReason.EMPTY_SCHEDULE, null -> stringResource(R.string.phase_no_lessons)
    }

    Phase.HOLIDAY -> state.holidayTitle?.let {
        stringResource(R.string.phase_holiday_named, it)
    } ?: stringResource(R.string.phase_holiday)
}

@Composable
private fun countdownLabel(state: DayState): String = when (state.phase) {
    Phase.BEFORE_SCHOOL -> stringResource(R.string.countdown_before_school)
    Phase.LESSON -> stringResource(R.string.countdown_lesson)
    Phase.BREAK -> stringResource(R.string.countdown_break)
    Phase.AFTER_SCHOOL -> stringResource(R.string.countdown_next_school)
    Phase.DAY_OFF, Phase.HOLIDAY -> stringResource(R.string.countdown_next_school)
}

/** 0 минут — «всегда»; иначе отсчёт появляется за N минут до цели. */
private fun timerIsVisible(now: Instant, target: Instant, previewMinutes: Int): Boolean =
    previewMinutes <= 0 || !now.isBefore(target.minusSeconds(previewMinutes * 60L))

@Composable
private fun placeholderText(state: DayState): String = when (state.phase) {
    Phase.AFTER_SCHOOL -> stringResource(R.string.home_placeholder_after_school)
    Phase.BEFORE_SCHOOL -> stringResource(
        R.string.home_placeholder_before_school,
        formatClock(state.segmentEnd),
    )

    Phase.DAY_OFF, Phase.HOLIDAY -> stringResource(R.string.home_placeholder_rest)
    else -> stringResource(R.string.home_no_countdown)
}

@Composable
private fun LessonTimingText(lesson: Lesson) {
    // Номер и название урока уже показаны в phaseLabel, здесь только время и кабинет.
    val roomSuffix = if (lesson.room.isNotBlank()) {
        " · " + stringResource(R.string.editor_room_short, lesson.room)
    } else {
        ""
    }
    Text(
        text = timeRange(lesson) + roomSuffix,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TodayScheduleCard(state: DayState, weekdays: Array<String>) {
    SectionCard(title = stringResource(R.string.home_today_title)) {
        if (state.lessons.isEmpty()) {
            Text(
                text = when (state.offReason) {
                    OffReason.WEEKEND -> stringResource(R.string.home_reason_weekend)
                    OffReason.HOLIDAY -> stringResource(R.string.home_reason_holiday)
                    OffReason.DATE_EXCEPTION -> stringResource(R.string.home_reason_exception)
                    OffReason.EMPTY_SCHEDULE, null -> stringResource(R.string.home_reason_empty)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.lessons.forEachIndexed { index, lesson ->
                val isCurrent = state.phase == Phase.LESSON && state.lessonIndex == index
                LessonRow(
                    lesson = lesson,
                    isCurrent = isCurrent,
                    isPast = state.phase == Phase.AFTER_SCHOOL || (state.lessonIndex ?: -1) > index,
                )
            }
        }
        Text(
            text = stringResource(
                R.string.home_day_summary,
                weekdays.getOrElse(state.date.dayOfWeek.value - 1) { "" },
                state.totalLessons,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LessonRow(lesson: Lesson, isCurrent: Boolean, isPast: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = lesson.number.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            val title = if (lesson.title.isBlank()) {
                stringResource(R.string.lesson_plain, lesson.number)
            } else {
                lesson.title
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isPast) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            if (lesson.teacherName.isNotBlank()) {
                Text(
                    text = lesson.teacherName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (lesson.room.isNotBlank()) {
                Text(
                    text = stringResource(R.string.editor_room_short, lesson.room),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = "${formatMinuteOfDay(lesson.startMinute)}\n${formatMinuteOfDay(lesson.endMinute)}",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.End,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NextSchoolCard(state: DayState, weekdays: Array<String>) {
    val date = state.nextLessonDate ?: return
    val start = state.nextSchoolStart ?: return
    val lesson = state.nextLesson
    val dateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    }
    SectionCard(title = stringResource(R.string.home_next_school_title)) {
        Text(
            text = stringResource(
                R.string.home_next_school_date,
                weekdays.getOrElse(date.dayOfWeek.value - 1) { "" },
                date.format(dateFormatter),
                formatClock(start),
            ),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (lesson != null) {
            Text(
                text = if (lesson.title.isBlank()) {
                    stringResource(R.string.home_next_school_lesson_plain, lesson.number)
                } else {
                    stringResource(R.string.home_next_school_lesson, lesson.number, lesson.title)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun timeRange(lesson: Lesson): String =
    "${formatMinuteOfDay(lesson.startMinute)}–${formatMinuteOfDay(lesson.endMinute)}"

@Composable
private fun ProfileSwitcher(
    profiles: List<ScheduleProfile>,
    activeProfileId: String,
    parallelCount: Int,
    onSelect: (String) -> Unit,
    onEditParallel: () -> Unit,
) {
    if (profiles.size <= 1) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            profiles.forEach { profile ->
                FilterChip(
                    selected = profile.id == activeProfileId,
                    onClick = { onSelect(profile.id) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .background(Color(profile.colorArgb), CircleShape),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onEditParallel) {
                Text(
                    if (parallelCount == 0) {
                        stringResource(R.string.home_parallel_manage)
                    } else {
                        stringResource(R.string.home_parallel_manage_count, parallelCount)
                    },
                )
            }
        }
    }
}

@Composable
private fun ParallelProfilesDialog(
    profiles: List<ScheduleProfile>,
    activeProfileId: String,
    selectedIds: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var draft by remember(selectedIds, activeProfileId) {
        mutableStateOf(selectedIds - activeProfileId)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_parallel_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_parallel_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                profiles.forEach { profile ->
                    val isActive = profile.id == activeProfileId
                    val checked = isActive || profile.id in draft
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isActive) {
                                draft = if (checked) draft - profile.id else draft + profile.id
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = !isActive,
                            onCheckedChange = { value ->
                                draft = if (value) draft + profile.id else draft - profile.id
                            },
                        )
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(Color(profile.colorArgb), CircleShape),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (isActive) {
                            Text(
                                text = stringResource(R.string.home_parallel_active),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(draft - activeProfileId) }) {
                Text(stringResource(R.string.action_done))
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
private fun ParallelProfileCard(
    profile: ScheduleProfile,
    timetable: Timetable,
    now: Instant,
    zone: ZoneId,
    timerPreviewMinutes: Int,
) {
    val engine = remember(timetable) { ScheduleEngine(timetable) }
    val state = remember(engine, now) { engine.stateAt(now, zone) }
    val timerTarget = when (state.phase) {
        Phase.LESSON, Phase.BREAK ->
            state.segmentEnd.takeIf { it.isAfter(now) }

        Phase.BEFORE_SCHOOL -> state.segmentEnd.takeIf {
            it.isAfter(now) && timerIsVisible(now, it, timerPreviewMinutes)
        }

        else -> null
    }
    val statusColor = when (state.phase) {
        Phase.LESSON, Phase.BREAK, Phase.BEFORE_SCHOOL -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(Color(profile.colorArgb), CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = phaseLabel(state),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (timerTarget != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = countdownText(now, timerTarget),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }
            if (timerTarget != null) {
                Text(
                    text = countdownLabel(state),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.lessons.isEmpty()) {
                Text(
                    text = when (state.offReason) {
                        OffReason.WEEKEND -> stringResource(R.string.home_reason_weekend)
                        OffReason.HOLIDAY -> stringResource(R.string.home_reason_holiday)
                        OffReason.DATE_EXCEPTION -> stringResource(R.string.home_reason_exception)
                        OffReason.EMPTY_SCHEDULE, null -> stringResource(R.string.home_reason_empty)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.lessons.forEachIndexed { index, lesson ->
                    CompactLessonRow(
                        lesson = lesson,
                        isCurrent = state.phase == Phase.LESSON && state.lessonIndex == index,
                        isPast = state.phase == Phase.AFTER_SCHOOL ||
                            (state.lessonIndex ?: -1) > index,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactLessonRow(lesson: Lesson, isCurrent: Boolean, isPast: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                },
                shape = MaterialTheme.shapes.small,
            )
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = lesson.number.toString(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (isCurrent) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.width(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (lesson.title.isBlank()) {
                    stringResource(R.string.lesson_plain, lesson.number)
                } else {
                    lesson.title
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isPast) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val details = listOfNotNull(
                lesson.room.takeIf(String::isNotBlank)
                    ?.let { stringResource(R.string.editor_room_short, it) },
                lesson.teacherName.takeIf(String::isNotBlank),
            ).joinToString(" · ")
            if (details.isNotEmpty()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "${formatMinuteOfDay(lesson.startMinute)}\n${formatMinuteOfDay(lesson.endMinute)}",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.End,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HomeworkSummaryCard(
    homework: List<Homework>,
    today: LocalDate,
    onOpenHomework: () -> Unit,
    onOpenAnalytics: () -> Unit,
) {
    val (dueToday, dueTomorrow, overdue) = remember(homework, today) {
        Triple(
            homework.count { !it.done && it.dueDate == today },
            homework.count { !it.done && it.dueDate == today.plusDays(1) },
            homework.count { it.isOverdue(today) },
        )
    }
    SectionCard(title = stringResource(R.string.home_homework_title)) {
        if (dueToday == 0 && dueTomorrow == 0 && overdue == 0) {
            Text(
                text = stringResource(R.string.home_homework_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (dueToday > 0) {
                Text(
                    text = stringResource(R.string.home_homework_due_today, dueToday),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (dueTomorrow > 0) {
                Text(
                    text = stringResource(R.string.home_homework_due_tomorrow, dueTomorrow),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (overdue > 0) {
                Text(
                    text = stringResource(R.string.home_homework_overdue, overdue),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onOpenHomework, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.home_homework_open))
            }
            OutlinedButton(onClick = onOpenAnalytics, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.home_analytics_open))
            }
        }
    }
}

@Composable
private fun WeekPagerCard(
    timetable: Timetable,
    allTimetables: List<ProfileTimetable>,
    today: LocalDate,
) {
    var combined by rememberSaveable { mutableStateOf(false) }
    val pagerState = rememberPagerState(initialPage = 1) { 3 }
    val monday = remember(today) {
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
    val weekdays = stringArrayResource(R.array.weekdays_short)
    val shortDateFormatter = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(Locale.getDefault())
    }
    val engine = remember(timetable) { ScheduleEngine(timetable) }
    val combinedEngines = remember(allTimetables) {
        allTimetables.map { entry ->
            Triple(entry.profile, entry.timetable, ScheduleEngine(entry.timetable))
        }
    }
    val pageWeekStart = monday.plusWeeks((pagerState.currentPage - 1).toLong())
    val parity = engine.parityFor(pageWeekStart)
    val parityText = when (parity) {
        WeekParity.A -> stringResource(R.string.parity_a)
        WeekParity.B -> stringResource(R.string.parity_b)
        WeekParity.EVERY -> stringResource(R.string.week_parity_every)
    }

    SectionCard(title = stringResource(R.string.home_week_title)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.home_week_parity, parityText),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = combined,
                onClick = { combined = !combined },
                label = { Text(stringResource(R.string.home_week_combined)) },
            )
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
        ) { page ->
            val weekStart = monday.plusWeeks((page - 1).toLong())
            val weekEnd = weekStart.plusDays(6)
            val byDate = remember(weekStart, combined, engine, combinedEngines) {
                (0..6).map { offset ->
                    val date = weekStart.plusDays(offset.toLong())
                    val lessons = if (!combined) {
                        engine.effectiveDay(date).lessons
                            .filter { it.shift == timetable.activeShift }
                            .map { it to null }
                    } else {
                        combinedEngines.flatMap { (profile, profileTimetable, profileEngine) ->
                            profileEngine.effectiveDay(date).lessons
                                .filter { it.shift == profileTimetable.activeShift }
                                .map { it to profile }
                        }
                    }
                    date to lessons
                }.filter { it.second.isNotEmpty() }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.home_week_range,
                        weekStart.format(shortDateFormatter),
                        weekEnd.format(shortDateFormatter),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (byDate.isEmpty()) {
                    Text(
                        text = stringResource(R.string.home_week_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                byDate.forEach { (date, lessons) ->
                    Text(
                        text = weekdays.getOrElse(date.dayOfWeek.value - 1) { "" } +
                            " · " + date.dayOfMonth,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    lessons.forEach { (lesson, profile) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (profile != null) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 4.dp, height = 18.dp)
                                        .background(Color(profile.colorArgb), CircleShape),
                                )
                            }
                            Text(
                                text = formatMinuteOfDay(lesson.startMinute),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (lesson.title.isBlank()) {
                                    stringResource(R.string.lesson_plain, lesson.number)
                                } else {
                                    lesson.title
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (lesson.room.isNotBlank()) {
                                Text(
                                    text = lesson.room,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
