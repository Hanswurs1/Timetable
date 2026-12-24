package ru.school.timetable.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.R
import ru.school.timetable.core.localDateAt
import ru.school.timetable.domain.ScheduleEngine
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.WeekParity
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.components.SectionCard
import ru.school.timetable.ui.components.rememberNow
import java.time.DayOfWeek

@Composable
fun AnalyticsScreen(viewModel: MainViewModel) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val homework by viewModel.homework.collectAsStateWithLifecycle()
    val weekdays = stringArrayResource(R.array.weekdays_short)
    val snapshot = timetable ?: return
    val engine = remember(snapshot) { ScheduleEngine(snapshot) }
    val now by rememberNow(viewModel.timeProvider)
    val zone = remember(viewModel) { viewModel.timeProvider.zone() }
    val today = remember(now, zone) { localDateAt(now, zone) }
    val parity = engine.parityFor(today)

    val days = remember(snapshot, parity) {
        DayOfWeek.values().mapNotNull { day ->
            val schedule: DaySchedule = snapshot.day(day)
            if (schedule.isDayOff) return@mapNotNull null
            val lessons = schedule.lessons.filter { lesson ->
                lesson.shift == snapshot.activeShift &&
                    (lesson.parity == WeekParity.EVERY || lesson.parity == parity)
            }
            day to lessons
        }
    }
    val totalMinutes = days.sumOf { (_, lessons) -> lessons.sumOf { it.durationMinutes } }
    val busiest = days.maxByOrNull { (_, lessons) -> lessons.sumOf { it.durationMinutes } }
    val maxMinutes = days.maxOfOrNull { (_, lessons) -> lessons.sumOf { it.durationMinutes } }
        ?.coerceAtLeast(1) ?: 1
    val pendingHomework = homework.count { !it.done }
    val doneHomework = homework.size - pendingHomework

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.analytics_week_title)) {
            if (totalMinutes == 0) {
                Text(
                    text = stringResource(R.string.analytics_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.home_week_parity,
                        when (parity) {
                            WeekParity.A -> stringResource(R.string.parity_a)
                            WeekParity.B -> stringResource(R.string.parity_b)
                            WeekParity.EVERY -> stringResource(R.string.week_parity_every)
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    days.forEach { (day, lessons) ->
                        val minutes = lessons.sumOf { it.durationMinutes }
                        val barHeight = if (minutes == 0) 2.dp
                        else (120f * minutes / maxMinutes).dp.coerceAtLeast(6.dp)
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Text(
                                text = lessons.size.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(barHeight)
                                    .background(
                                        if (minutes == 0) {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
                                    ),
                            )
                            Text(
                                text = weekdays.getOrElse(day.value - 1) { day.name.take(2) },
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(
                        R.string.analytics_weekly_hours,
                        stringResource(
                            R.string.analytics_hours,
                            totalMinutes / 60,
                            totalMinutes % 60,
                        ),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (busiest != null && busiest.second.isNotEmpty()) {
                    Text(
                        text = stringResource(
                            R.string.analytics_busiest_day,
                            weekdays.getOrElse(busiest.first.value - 1) { busiest.first.name },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        SectionCard(title = stringResource(R.string.analytics_homework_title)) {
            Text(
                text = stringResource(R.string.analytics_homework_stats, doneHomework, pendingHomework),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}
