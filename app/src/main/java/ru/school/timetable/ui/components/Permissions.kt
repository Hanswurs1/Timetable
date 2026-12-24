package ru.school.timetable.ui.components

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale

/** Пересчитывает системный флаг при каждом возвращении экрана на передний план. */
@Composable
fun rememberSystemState(check: () -> Boolean): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentCheck by rememberUpdatedState(check)
    var value by remember { mutableStateOf(currentCheck()) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                value = currentCheck()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return value
}

fun notificationsGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

fun exactAlarmsGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val manager = context.getSystemService(AlarmManager::class.java) ?: return false
    return runCatching { manager.canScheduleExactAlarms() }.getOrDefault(false)
}

fun batteryOptimizationIgnored(context: Context): Boolean {
    val manager = context.getSystemService(PowerManager::class.java) ?: return true
    return manager.isIgnoringBatteryOptimizations(context.packageName)
}

fun exactAlarmSettingsIntent(context: Context): Intent? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    } else {
        null
    }

fun batteryOptimizationIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}"),
    )

private val AGGRESSIVE_OEM_BRANDS = setOf(
    "oppo",
    "realme",
    "oneplus",
    "xiaomi",
    "redmi",
    "poco",
    "vivo",
    "iqoo",
    "huawei",
    "honor",
)

/**
 * Определяет OEM-прошивки, на которых прямой запрос исключения из Doze
 * молча закрывается без показа диалога, хотя startActivity() формально
 * succeeds. Сравниваем и MANUFACTURER, и BRAND: у части устройств бренд
 * (Redmi/Poco/iQOO) отличается от производителя (Xiaomi/Vivo).
 */
fun isAggressiveOem(): Boolean {
    val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
    val brand = Build.BRAND.orEmpty().lowercase(Locale.ROOT)
    return manufacturer in AGGRESSIVE_OEM_BRANDS || brand in AGGRESSIVE_OEM_BRANDS
}

/**
 * Открывает системные настройки батареи с деградацией по цепочке.
 * На чистых Android/Pixel/Samsung первым идёт системный диалог Doze (именно
 * он меняет PowerManager.isIgnoringBatteryOptimizations), затем список
 * оптимизации и карточка приложения. На агрессивных OEM (ColorOS, MIUI/HyperOS,
 * Funtouch, EMUI) прямой запрос молча закрывается без UI, поэтому первыми
 * открываем список оптимизации и карточку приложения — там находятся реальные
 * OEM-тумблеры «Не экономить / Автозапуск».
 * Возвращает true, если экран настроек удалось открыть.
 *
 * Вызывать только из UI (Activity-контекст); вызывающая сторона сохраняет
 * подтверждение пользователя независимо от результата — важна сама попытка
 * зайти в настройки и выдать разрешение.
 */
fun openBatteryOptimizationSettings(context: Context): Boolean {
    val intents = if (isAggressiveOem()) {
        listOf(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            applicationDetailsIntent(context),
            batteryOptimizationIntent(context),
        )
    } else {
        listOf(
            batteryOptimizationIntent(context),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            applicationDetailsIntent(context),
        )
    }
    return intents.any { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }
}

/** Прямая ссылка на карточку приложения — для OEM-тумблеров автозапуска и фона. */
fun openApplicationDetailsSettings(context: Context): Boolean =
    runCatching { context.startActivity(applicationDetailsIntent(context)) }.isSuccess

private fun applicationDetailsIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}"),
    )

fun notificationSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }

fun dndAccessIntent(context: Context): Intent =
    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
