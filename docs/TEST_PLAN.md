# План и контракт тестов §0

Этот файл фиксирует, какие инварианты энергетического контракта §0 и
хранилища проверяются автоматически, а какие требуют устройства/эмулятора.

## 1. Unit-контракты §0 (JVM, без Android)

Запуск:

```powershell
.\gradlew.bat :app:testDebugUnitTest --console=plain
```

| Тест | Что проверяет |
|---|---|
| `contract/EnergyContractTest` | Потолок wake lock 10 с, длительность сигнала 1..10 с, ожидание receiver→сервис ≤ 400 мс, троттлинг unlock/подъёма FGS 60 с, watchdog 30 с и тик часов 1 с, лимит 16 signal-правил, минутный fallback выключен по умолчанию. |
| `contract/BackgroundLoopContractTest` | В продакшн-коде нет `Timer`/`Handler`/`ScheduledExecutorService`/`postDelayed`/`setRepeating`/`Thread.sleep`; `delay()` и `while (true)` есть только в UI-тикерах (`Common.kt`, `HomeScreen.kt`) строго внутри `repeatOnLifecycle(RESUMED)` и в ограниченном проигрывании сигнала (`SignalPlayer.kt`, не дольше 10 с); все `wakeLock.acquire(...)` имеют конечный таймаут из `EnergyContract`; напоминание о ДЗ использует только `setAndAllowWhileIdle` без точных/повторяющихся alarm'ов. |
| `contract/FgsWindowContractTest` | На реальном `ScheduleEngine`: FGS разрешён только в `[window.start, window.end)`, старт включительно, конец исключительно; ночью, на выходных, в каникулы и при отсутствии учебных дней сервис останавливается; границы считаются в переданном часовом поясе. |
| `service/LiveServicePolicyTest` | Чистая политика `RAISE/STOP/WAIT`, троттлинг 60 с, устойчивость к переводу часов назад и границы `isThrottled`. |
| `alarm/AlarmPlanTest`, `alarm/HomeworkReminderScheduleTest`, `core/TimeProviderTest` | Дедупликация сигналов на одну границу, расчёт ежедневного напоминания, переход даты через полночь в заданном поясе. |

Константы бюджета собраны в `core/EnergyContract.kt` и используются
продакшн-кодом (`ServiceSupervisor`, `TimetableService`, `AlarmReceiver`,
`MainViewModel`, `Common.kt`, `HomeScreen.kt`, `AppSettings`, `AlarmContract`).

## 2. Room-миграции 1→5 (androidTest)

Файл: `app/src/androidTest/java/ru/school/timetable/data/local/TimetableMigrationTest.kt`.

Подключены `androidx.test.ext:junit`, `androidx.test:runner`,
`androidx.room:room-testing`; схемы `app/schemas` добавлены в assets
`androidTest`, поэтому `MigrationTestHelper` валидирует итоговую схему Room.

Проверяется:

- каждая ступень `1→2`, `2→3`, `3→4`, `4→5` валидируется по экспортированной
  схеме (`runMigrationsAndValidate`);
- полный переход `1→5` на заполненной базе v1 сохраняет уроки, звонки,
  выходные, каникулы, исключения, шаблоны и метаданные, добавляет профиль
  `main` и пустые таблицы `homework`, `notes`, `teachers`, `week_templates`.

Запуск на устройстве/эмуляторе:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest --console=plain
```

В текущем окружении нет подключённого устройства/эмулятора, поэтому тест
проверен компиляцией и сборкой test APK:

```powershell
.\gradlew.bat :app:compileDebugAndroidTestKotlin :app:assembleDebugAndroidTest --console=plain
```

## 3. Что остаётся проверить вручную на устройстве

- Реальный уход FGS в фон/остановку на границе окна и на каникулах.
- Отсутствие wake lock'ов дольше 10 с и фоновых циклов в `dumpsys power` /
  `adb shell dumpsys activity services ru.school.timetable`.
- Поведение на агрессивных OEM (ColorOS/MIUI/HyperOS/OneUI) при запрете
  foreground-старта: перепланирование без immediate-петли.
- Уведомление с `Chronometer` не создаёт per-second сервисных тиков.

## 4. Ограничения

- В unit-тестах нет Robolectric/Mockito, поэтому проверки §0 на уровне
  Android-API (реальные `AlarmManager`, `PowerManager.WakeLock`, `BroadcastReceiver`)
  заменены чистыми контрактами, константами и статической проверкой исходников.
- Инструментальные тесты Room требуют устройства/эмулятора и в данном прогоне
  не исполнялись.
