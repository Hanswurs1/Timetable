package ru.school.timetable.domain

import ru.school.timetable.domain.model.ActiveWindow
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.UpcomingLesson
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Чистое объединение активного расписания и выбранных пользователем
 * параллельных расписаний («Показывать вместе»).
 *
 * - Активное окно — объединение окон каждого профиля: начало каждого окна
 *   сдвинуто на общий padding, конец — ровно последний урок профиля. Разрывы
 *   между окнами сохраняются: после уроков основного расписания FGS
 *   останавливается, даже если второе расписание начнётся позже, и снова
 *   стартует за padding до его первого урока.
 * - Отображаемое состояние: приоритет у активного профиля, если в нём сейчас
 *   идёт урок или перемена; иначе берётся идущий урок/перемена параллельного
 *   профиля, затем ближайший будущий урок (BEFORE_SCHOOL) среди всех профилей.
 * - Сигналы (звонки) по-прежнему принадлежат только активному профилю; здесь
 *   их нет.
 */
class CombinedScheduleEngine(
    primary: Timetable,
    parallel: List<Timetable>,
) {
    private val primaryEngine = ScheduleEngine(primary)
    private val engines: List<ScheduleEngine> = buildList {
        add(primaryEngine)
        parallel.forEach { timetable ->
            if (timetable.profileId != primary.profileId) add(ScheduleEngine(timetable))
        }
    }

    data class ProfileState(
        val state: DayState,
        val profileId: String,
    )

    fun stateAt(instant: Instant, zone: ZoneId): ProfileState {
        val states = engines.map { engine -> engine to engine.stateAt(instant, zone) }

        states.firstOrNull { (_, state) ->
            state.phase == Phase.LESSON || state.phase == Phase.BREAK
        }?.let { (engine, state) ->
            return ProfileState(state, engine.profileId())
        }

        states
            .filter { (_, state) -> state.phase == Phase.BEFORE_SCHOOL }
            .minByOrNull { (_, state) -> state.segmentEnd }
            ?.let { (engine, state) ->
                return ProfileState(state, engine.profileId())
            }

        val (primary, primaryState) = states.first()
        return ProfileState(primaryState, primary.profileId())
    }

    fun nextActiveWindow(
        after: Instant,
        zone: ZoneId,
        paddingMinutes: Int,
        horizonDays: Int = 400,
    ): ActiveWindow? {
        val padding = paddingMinutes.coerceAtLeast(0)
        var date = after.atZone(zone).toLocalDate()
        repeat(horizonDays) {
            val intervals = engines
                .mapNotNull { engine -> engine.activeWindowFor(date, zone, padding) }
                .sortedBy { it.start }

            var merged: Pair<Instant, Instant>? = null
            for (interval in intervals) {
                val current = merged
                if (current == null) {
                    merged = interval.start to interval.end
                } else if (!interval.start.isAfter(current.second)) {
                    if (interval.end.isAfter(current.second)) {
                        merged = current.first to interval.end
                    }
                } else {
                    if (after.isBefore(current.second)) {
                        return ActiveWindow(date, current.first, current.second)
                    }
                    merged = interval.start to interval.end
                }
            }
            merged?.let { (start, end) ->
                if (after.isBefore(end)) return ActiveWindow(date, start, end)
            }
            date = date.plusDays(1)
        }
        return null
    }

    fun nextSchoolLesson(after: Instant, zone: ZoneId): UpcomingLesson? =
        engines.mapNotNull { engine -> engine.nextSchoolLesson(after, zone) }
            .minByOrNull { lesson -> lesson.start }

    fun nextNotificationBoundary(
        after: Instant,
        zone: ZoneId,
        paddingMinutes: Int,
    ): Instant? {
        val window = nextActiveWindow(after, zone, paddingMinutes) ?: return null
        if (after.isBefore(window.start)) return window.start

        var candidate = window.end
        for (engine in engines) {
            val state = engine.stateAt(after, zone)
            val next = when (state.phase) {
                Phase.BEFORE_SCHOOL, Phase.LESSON, Phase.BREAK -> state.segmentEnd
                Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> null
            }
            if (next != null && next.isAfter(after) && next.isBefore(candidate)) {
                candidate = next
            }
        }
        return candidate
    }

    private fun ScheduleEngine.profileId(): String = timetableSnapshot().profileId
}
