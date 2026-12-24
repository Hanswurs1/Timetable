package ru.school.timetable.alarm

import ru.school.timetable.core.EnergyContract

object AlarmContract {
    const val ACTION_BOUNDARY = "ru.school.timetable.alarm.BOUNDARY"
    const val ACTION_SIGNAL = "ru.school.timetable.alarm.SIGNAL"
    const val ACTION_MINUTE_FALLBACK = "ru.school.timetable.alarm.MINUTE_FALLBACK"

    const val EXTRA_SIGNAL_KIND = "signal_kind"
    const val EXTRA_SIGNAL_OFFSET = "signal_offset"

    const val BOUNDARY_REQUEST = 100
    const val SIGNAL_REQUEST_BASE = 200
    const val MAX_SIGNAL_RULES = EnergyContract.MAX_SIGNAL_RULES
    const val FALLBACK_REQUEST = 300
}
