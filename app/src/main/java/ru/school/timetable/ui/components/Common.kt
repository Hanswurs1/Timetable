package ru.school.timetable.ui.components

import android.widget.NumberPicker
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import ru.school.timetable.R
import ru.school.timetable.core.EnergyContract
import ru.school.timetable.core.TimeProvider
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Тикает только пока экран RESUMED. В фоне и тем более в уведомлении никаких
 * per-second циклов нет — там работает системный Chronometer. Время берётся
 * из переданного TimeProvider, поэтому в тестах/на границе суток экран видит
 * фиксированный/управляемый момент.
 */
@Composable
fun rememberNow(timeProvider: TimeProvider): State<Instant> {
    val now = remember(timeProvider) { mutableStateOf(timeProvider.now()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, timeProvider) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now.value = timeProvider.now()
                delay(EnergyContract.UI_CLOCK_TICK_MS)
            }
        }
    }
    return now
}

fun formatClock(instant: Instant, zone: ZoneId): String {
    val time: LocalTime = instant.atZone(zone).toLocalTime()
    return String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)
}

fun formatMinuteOfDay(minuteOfDay: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)

@Composable
fun countdownText(now: Instant, end: Instant): String {
    val total = Duration.between(now, end).seconds.coerceAtLeast(0)
    val days = total / 86_400
    val hours = (total % 86_400) / 3_600
    val minutes = (total % 3_600) / 60
    val seconds = total % 60
    return when {
        days > 0 -> stringResource(R.string.countdown_days, days) + " " +
            String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
        hours > 0 -> String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        else -> String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            content()
        }
    }
}

@Composable
fun LabeledSwitch(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
fun PermissionCard(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (granted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (granted) Icons.Default.Check else Icons.Default.Info,
                    contentDescription = null,
                    tint = if (granted) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (granted) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
            )
            if (!granted) {
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun AccentDot(color: Color, selected: Boolean) {
    Box(
        modifier = Modifier
            .size(if (selected) 38.dp else 30.dp)
            .background(color, CircleShape),
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(20.dp),
            )
        }
    }
}

@Composable
fun TimeButton(
    label: String,
    minuteOfDay: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(onClick = onClick, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = label, style = MaterialTheme.typography.labelSmall)
            Text(
                text = formatMinuteOfDay(minuteOfDay),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * Настоящий системный wheel-picker. Compose-аналог пришлось бы писать вручную,
 * а NumberPicker уже даёт инерцию, центровку и haptic feedback на всех OEM.
 */
@Composable
fun WheelTimePicker(
    hour: Int,
    minute: Int,
    minuteStep: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
    allowEndOfDay: Boolean = false,
) {
    val step = minuteStep.coerceIn(1, 30)
    val minutes = remember(step) { (0 until 60 step step).toList() }
    val hours = remember(allowEndOfDay) { (0..if (allowEndOfDay) 24 else 23).toList() }
    val safeHour = hour.coerceIn(0, hours.last())
    val endOfDay = allowEndOfDay && safeHour == 24
    val safeMinute = if (endOfDay) 0 else minute
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Wheel(
            values = hours,
            selected = safeHour,
            onChange = onHourChange,
            unit = stringResource(R.string.unit_hours_short),
        )
        Text(
            text = ":",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Wheel(
            values = minutes,
            selected = (safeMinute - safeMinute % step)
                .coerceIn(minutes.first(), minutes.last()),
            onChange = onMinuteChange,
            unit = stringResource(R.string.unit_minutes_short),
            formatter = { String.format(Locale.ROOT, "%02d", it) },
            enabled = !endOfDay,
        )
    }
}

@Composable
private fun Wheel(
    values: List<Int>,
    selected: Int,
    onChange: (Int) -> Unit,
    unit: String,
    formatter: (Int) -> String = { it.toString() },
    enabled: Boolean = true,
) {
    val valuesState = rememberUpdatedState(values)
    val changeState = rememberUpdatedState(onChange)
    val enabledState = rememberUpdatedState(enabled)
    val selectedIndex = values.indexOf(selected).coerceAtLeast(0)
    val labels = remember(values) { values.map(formatter).toTypedArray() }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView(
            modifier = Modifier
                .width(92.dp)
                .height(156.dp),
            factory = { context ->
                NumberPicker(context).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    minValue = 0
                    maxValue = labels.lastIndex.coerceAtLeast(0)
                    displayedValues = labels
                    wrapSelectorWheel = true
                    descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
                    value = selectedIndex
                    isEnabled = enabled
                    alpha = if (enabled) 1f else 0.38f
                    setOnValueChangedListener { _, _, newValue ->
                        if (enabledState.value) {
                            valuesState.value.getOrNull(newValue)?.let(changeState.value)
                        }
                    }
                }
            },
            update = { picker ->
                if (picker.maxValue != labels.lastIndex) {
                    picker.displayedValues = labels
                    picker.maxValue = labels.lastIndex
                }
                val safeIndex = values.indexOf(selected).coerceAtLeast(0)
                if (picker.value != safeIndex) {
                    picker.value = safeIndex
                }
                if (picker.isEnabled != enabled) {
                    picker.isEnabled = enabled
                }
                val targetAlpha = if (enabled) 1f else 0.38f
                if (picker.alpha != targetAlpha) {
                    picker.alpha = targetAlpha
                }
            },
        )
        Text(
            text = unit,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun TimePickerDialog(
    initialMinuteOfDay: Int,
    minuteStep: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    allowEndOfDay: Boolean = false,
) {
    val safeInitial = initialMinuteOfDay.coerceIn(0, if (allowEndOfDay) 1440 else 1439)
    var hour by remember { mutableIntStateOf(safeInitial / 60) }
    var minute by remember { mutableIntStateOf(safeInitial % 60) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.time_picker_title)) },
        text = {
            WheelTimePicker(
                hour = hour,
                minute = minute,
                minuteStep = minuteStep,
                onHourChange = { newHour ->
                    hour = newHour.coerceIn(0, if (allowEndOfDay) 24 else 23)
                    if (hour == 24) minute = 0
                },
                onMinuteChange = { newMinute ->
                    if (hour != 24) minute = newMinute
                },
                allowEndOfDay = allowEndOfDay,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(if (hour == 24) 24 * 60 else hour * 60 + minute)
                },
            ) {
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
fun BulletText(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(5.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
        )
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun StateCheck(
    title: String,
    ok: Boolean,
    detail: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (ok) Icons.Default.Check else Icons.Default.Info,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
