package ru.school.timetable.alarm

import ru.school.timetable.data.ReminderProfileHomework
import java.time.LocalDate

data class HomeworkReminderContent(
    val dueToday: Int,
    val dueTomorrow: Int,
    val lines: List<String>,
    val profileCounters: List<String>,
    val showProfileNames: Boolean,
)

/**
 * Порядок профилей в напоминании: активный всегда первый, дополнительные — по
 * sortOrder. При выключенном переключателе дополнительные не учитываются.
 */
fun orderedReminderProfiles(
    profiles: List<ReminderProfileHomework>,
    includeParallel: Boolean,
): List<ReminderProfileHomework> {
    val active = profiles.filter { it.isActive }
    if (!includeParallel) return active
    val parallel = profiles
        .filterNot { it.isActive }
        .sortedBy { it.sortOrder }
    return active + parallel
}

/**
 * Чистая сборка содержимого ежедневного напоминания без Context: строки и
 * счётчики форматируются переданными функциями (в receiver — localized()).
 * Если заданий нет, возвращает null. При одном профиле с заданиями имена не
 * показываются; при нескольких — имя профиля становится префиксом строк и
 * добавляет компактные счётчики по профилям.
 */
fun buildHomeworkReminderContent(
    profiles: List<ReminderProfileHomework>,
    today: LocalDate,
    includeParallel: Boolean,
    formatLine: (profileName: String?, subject: String, title: String) -> String,
    formatProfileCounter: (profileName: String, dueToday: Int, dueTomorrow: Int) -> String,
    maxLines: Int = 6,
): HomeworkReminderContent? {
    val tomorrow = today.plusDays(1)
    val groups = orderedReminderProfiles(profiles, includeParallel).mapNotNull { profile ->
        val relevant = profile.homework
            .filter { !it.done && (it.dueDate == today || it.dueDate == tomorrow) }
            .sortedWith(compareBy({ it.dueDate }, { it.subject }, { it.title }))
        if (relevant.isEmpty()) null else profile to relevant
    }
    if (groups.isEmpty()) return null

    val showProfileNames = groups.size > 1
    val dueToday = groups.sumOf { (_, items) -> items.count { it.dueDate == today } }
    val dueTomorrow = groups.sumOf { (_, items) -> items.count { it.dueDate == tomorrow } }
    val lines = groups
        .flatMap { (profile, items) ->
            items.map { item ->
                formatLine(
                    profile.profileName.takeIf { showProfileNames },
                    item.subject,
                    item.title,
                )
            }
        }
        .take(maxLines.coerceAtLeast(0))
    val profileCounters = if (showProfileNames) {
        groups.map { (profile, items) ->
            formatProfileCounter(
                profile.profileName,
                items.count { it.dueDate == today },
                items.count { it.dueDate == tomorrow },
            )
        }
    } else {
        emptyList()
    }
    return HomeworkReminderContent(
        dueToday = dueToday,
        dueTomorrow = dueTomorrow,
        lines = lines,
        profileCounters = profileCounters,
        showProfileNames = showProfileNames,
    )
}
