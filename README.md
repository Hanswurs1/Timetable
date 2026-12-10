# Расписание

Офлайн-приложение для Android: личное школьное расписание и живое уведомление
на экране блокировки с обратным отсчётом до конца текущего урока или перемены.
Приложение не использует сеть, не содержит рекламы и не отправляет данные
наружу.

- Package: `ru.school.timetable`
- minSdk: 26 (Android 8.0)
- compileSdk / targetSdk: 36
- Языки: русский (основной), английский (values-en)
- Сборка: Kotlin 2.2.10, AGP 8.13.2, Gradle 8.13, JDK 21 (source/target 17)

## 1. Возможности

- Живое уведомление на экране блокировки: фаза дня, номер урока, кабинет,
  название, позиция «3 из 7», системный `Chronometer` с обратным отсчётом.
- Полная state machine: `BEFORE_SCHOOL`, `LESSON`, `BREAK`, `AFTER_SCHOOL`,
  `DAY_OFF`, `HOLIDAY`.
- Редактор недельного расписания: уроки, кабинеты, время начала/конца, смена,
  чётность недели A/B, копирование дня, сдвиг дня, шаблоны.
- Выходные по дням недели, каникулы диапазонами дат, исключения на конкретную
  дату: выходной, отмена выбранных уроков, собственный набор уроков.
- Чередование недель A/B с якорем на понедельник.
- Звуковые предупреждения до начала/после конца урока и на переменах; смещения
  задаются в минутах, правила ограничены 16 слотами.
- Быстрые действия из уведомления: «Сделать выходным», «Отменить урок»,
  «Открыть расписание».
- Резервный режим минутного обновления (по умолчанию выключен).
- Тёмная/светлая тема, системная тема, AMOLED-чёрный, акценты.
- Экспорт и импорт резервной копии в JSON (schema v1, строгая валидация).
- Диагностика: разрешения, следующий alarm, активное окно, сигналы, оценка
  пробуждений, ручная проверка звука, экспорт/импорт.
- Onboarding с настройкой первого урока, длительности урока и перемены.

## 2. Архитектура

```
app/src/main/java/ru/school/timetable/
├── MainActivity.kt                 single Activity, Compose
├── TimetableApp.kt                 Application + ручной AppContainer (DI)
├── domain/
│   ├── ScheduleEngine.kt           чистое ядро: stateAt / nextTransition /
│   │                               nextActiveWindow / nextNotificationBoundary /
│   │                               nextSignalOccurrence
│   └── model/Models.kt             Lesson, DayState, Phase, ActiveWindow, ...
├── data/
│   ├── TimetableRepository.kt      Room + бизнес-операции редактора
│   ├── ScheduleBackup.kt           kotlinx-serialization JSON backup
│   ├── local/                      Entity, DAO, RoomDatabase
│   └── prefs/                      AppSettings, DataStore SettingsRepository
├── core/AppSnapshot.kt             снимок timetable + settings для планировщика
├── alarm/
│   ├── AlarmScheduler.kt           единственный владелец exact alarm'ов
│   ├── AlarmReceiver.kt            приём boundary/signal/fallback
│   ├── NotificationActionReceiver.kt
│   └── SystemEventReceiver.kt      BOOT / TIME_SET / TIMEZONE / DATE_CHANGED
├── notifications/
│   ├── NotificationChannels.kt     silent IMPORTANCE_HIGH канал
│   ├── LiveNotificationFactory.kt  Chronometer, actions, public lock screen
│   ├── NotificationPublisher.kt
│   └── NotificationContract.kt
├── service/
│   ├── TimetableService.kt         FGS только внутри активного окна
│   └── SignalPlayer.kt             звук/вибрация не более 10 секунд
└── ui/
    ├── AppRoot.kt                  навигация, snackbar, lifecycle
    ├── MainViewModel.kt            действия UI, reconciliation FGS
    ├── screens/                    Home, Editor, Settings, Exceptions,
    │                               Diagnostics, Onboarding
    ├── components/                 общие Compose-компоненты и permissions
    └── theme/                      Material 3, цвета, темы
```

Модель данных: Room (`weekdays`, `lessons`, `holidays`, `date_overrides`,
`templates`) + DataStore Preferences для пользовательских настроек.
DI ручной: `AppContainer` в `TimetableApp`; Hilt не используется намеренно.

## 3. Энергетический контракт

Это главное ограничение приложения, а не «пожелание».

- В уведомлении тикает системный `Notification.Chronometer`; процесс не
  просыпается каждую секунду. В UI секундный таймер работает только в
  состоянии `RESUMED` через `repeatOnLifecycle`.
- На границу сегмента существует ровно один `PendingIntent`
  (`ACTION_BOUNDARY`, requestCode 100). На каждое включённое правило
  предупреждения — ровно один `PendingIntent` (`ACTION_SIGNAL`, requestCode
  200 + slot). Все операции идемпотентны: `cancel` по стабильному requestCode,
  затем постановка заново.
- Планировщик не создаёт цепочку «каждую минуту». Один boundary-alarm
  переставляет следующий boundary на новом сегменте.
- FGS `TimetableService` стартует только внутри активного окна учебного дня
  (начало первого урока минус padding, конец последнего урока плюс padding).
  На выходных, каникулах, в дату-исключении и ночью сервис не работает.
  Любое изменение данных сверяет окно и немедленно останавливает старый FGS,
  если день стал выходным.
- `specialUse` FGS, без `dataSync`: сервис живёт часами, а не «синхронизирует
  данные».
- `PARTIAL_WAKE_LOCK` берётся только на проигрывание сигнала и имеет жёсткий
  timeout 10 секунд. Других wake lock'ов нет.
- Звук и вибрация ограничены `effectiveSignalDurationSeconds` (1–10 секунд).
- По умолчанию: 7 уроков × 45 минут, перемена 10 минут, первый урок 08:00,
  два правила «за 1 минуту до начала» и «за 1 минуту до конца». Верхняя оценка
  пробуждений: `7 × (2 + 2) + 2 = 30` в учебный день, что укладывается в
  бюджет 40. Диагностика предупреждает, если оценка превышает 40.
- Минутный fallback — только резервный режим для проблемных прошивок. Он
  намеренно выключен: при включении число пробуждений превышает бюджет, и
  приложение показывает предупреждение.

## 4. Уведомление на экране блокировки

`LiveNotificationFactory` использует:

- `setUsesChronometer(true)`, `setWhen(segmentEnd)`,
  `setChronometerCountDown(true)`;
- `setOngoing(true)`, `setOnlyAlertOnce(true)`, `setSound(null)`,
  `setVibrate(null)`, `setDefaults(0)`;
- `VISIBILITY_PUBLIC`, `CATEGORY_STOPWATCH`, `FOREGROUND_SERVICE_IMMEDIATE`
  (API 31+);
- монохромную векторную иконку `ic_notification`;
- silent-канал `lesson_live_v1` с `IMPORTANCE_HIGH` (важно для локскрина), но
  без звука и вибрации: звук звонка — отдельный `SignalPlayer`.

Уведомление пересобирается на каждой границе сегмента, а не по таймеру.
На API 26–30 `CATEGORY_STOPWATCH` — строковая константа, поэтому безопасна
несмотря на `InlinedApi`.

## 5. Разрешения и деградация

| Разрешение | Зачем | Если нет |
|---|---|---|
| `POST_NOTIFICATIONS` | показ живого уведомления | FGS работает, но уведомление скрыто; Home/Diagnostics показывают карточку |
| `SCHEDULE_EXACT_ALARM` | точные границы и звонки | `setAndAllowWhileIdle`; будильник может задержаться, диагностика показывает статус |
| `RECEIVE_BOOT_COMPLETED` | перепланирование после перезагрузки | alarms теряются после reboot до запуска приложения |
| `WAKE_LOCK` | короткий сигнал | без него сигнал может не доиграть при засыпании |
| `VIBRATE` | вибрация | только звук |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | живой отсчёт | FGS невозможен |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | диалог исключения из оптимизации | кнопка ведёт в системные настройки; OEM может убивать процесс |

`USE_EXACT_ALARM` намеренно **не** объявляется: это разрешение по политике
Google Play доступно только приложениям-будильникам/календарям. Для школьного
расписания используется `SCHEDULE_EXACT_ALARM` с явным экраном разрешения и
безопасным fallback. Если публикуете в Play, проверьте также политику
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.

## 6. Сборка и тесты

Требования: JDK 21, Android SDK Platform 36, build-tools 36.x. Gradle wrapper
входит в проект.

```bat
cd Timetable
set JAVA_HOME=C:\path\to\jdk-21
gradlew.bat :app:assembleDebug
gradlew.bat :app:testDebugUnitTest
gradlew.bat :app:lintDebug
gradlew.bat :app:assembleRelease
```

`local.properties`:

```properties
sdk.dir=D\:\\Dev\\android\\sdk
```

Для release нужен собственный keystore; `assembleRelease` без него создаёт
unsigned APK. Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

Результат проверки в этом окружении:

- `:app:assembleDebug` — успешно;
- `:app:testDebugUnitTest` — 31 тест, 0 падений;
- `:app:lintDebug` — 0 errors (предупреждения о версиях зависимостей и
  API-атрибутах, не блокирующие сборку);
- `:app:assembleRelease` — успешно.

### Особенность пути с кириллицей

Если путь к проекту содержит не-ASCII символы, Gradle worker на Windows может
испортить classpath unit-тестов (`ClassNotFoundException`). В проекте включён
`android.overridePathCheck=true`, сборка APK работает. Для запуска unit-тестов
в таком окружении проект проверялся в ASCII-копии (`C:\Users\Admin\Documents\
TimetableBuild`). На обычном ASCII-пути `gradlew.bat :app:testDebugUnitTest`
работает напрямую.

## 7. Приёмочные команды (adb)

Установка и разрешения:

```bat
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell pm grant ru.school.timetable android.permission.POST_NOTIFICATIONS
adb shell appops set ru.school.timetable SCHEDULE_EXACT_ALARM allow
adb shell dumpsys deviceidle whitelist | findstr ru.school.timetable
```

Проверка alarm'ов и FGS:

```bat
adb shell dumpsys alarm | findstr ru.school.timetable
adb shell dumpsys activity services ru.school.timetable
adb shell dumpsys notification --noredact | findstr ru.school.timetable
```

Ожидаемо в учебном окне: один boundary-alarm на ближайшую границу, по одному
signal-alarm на каждое правило, запущен `TimetableService`. После конца окна
FGS и живое уведомление должны исчезнуть; следующий alarm — на начало
следующего учебного дня.

Проверка уведомления:

1. Открыть приложение, пройти onboarding, оставить уроки на сегодня.
2. Заблокировать экран. Уведомление должно быть видно, идти обратный отсчёт.
3. Разблокировать, открыть Diagnostics: статус exact/notifications/battery,
   следующая граница, список сигналов.
4. Нажать «Проверить сигнал» — звук/вибрация не длиннее 10 секунд.
5. Из уведомления нажать «Сделать выходным» — FGS и уведомление должны
   исчезнуть, alarms перепланироваться на следующий учебный день.

Перезагрузка и время:

```bat
adb reboot
adb shell dumpsys alarm | findstr ru.school.timetable
```

Смена часового пояса (на эмуляторе/с root):

```bat
adb shell setprop persist.sys.timezone Europe/Moscow
adb shell am broadcast -a android.intent.action.TIMEZONE_CHANGED
```

Проверка энергобюджета:

```bat
adb shell dumpsys deviceidle
adb shell dumpsys alarm | findstr ru.school.timetable
```

Для точного подсчёта используйте `dumpsys alarm` до/после учебного дня:
число срабатываний boundary + signal не должно превышать 40 при настройках по
умолчанию. В Diagnostics показана верхняя оценка.

## 8. Покрытие требований

Ниже — сквозная матрица для приёмки. Формулировки сгруппированы по смыслу ТЗ.

| ID | Требование | Реализация |
|---|---|---|
| FR-1 | Живое уведомление с обратным отсчётом на локскрине | `LiveNotificationFactory`, Chronometer |
| FR-2 | Перестроение уведомления на границах без фонового таймера | `AlarmScheduler`, `TimetableService` |
| FR-3 | Фазы дня и переходы | `ScheduleEngine.stateAt/nextTransition` |
| FR-4 | Недельное расписание и редактор | `TimetableRepository`, `EditorScreen` |
| FR-5 | Выходные по дням | `DaySchedule.isDayOff`, `Settings/Editor` |
| FR-6 | Каникулы | `HolidayRange`, `ExceptionsScreen` |
| FR-7 | Исключения на дату | `DateOverride` (DAY_OFF / CANCEL_LESSONS / CUSTOM_DAY) |
| FR-8 | Чётность A/B и смены | `WeekParity`, `Shift`, `ScheduleEngine` |
| FR-9 | Звуковые предупреждения | `AppSettings.signalRules`, `SignalPlayer` |
| FR-10 | Действия из уведомления | `NotificationActionReceiver` |
| FR-11 | Onboarding и дефолты | `OnboardingScreen`, `resetOnboardingSchedule` |
| FR-12 | Настройки внешнего вида | `SettingsScreen`, `TimetableTheme` |
| FR-13 | Резервные копии | `ScheduleCodec`, export/import в Diagnostics |
| FR-14 | Диагностика | `DiagnosticsScreen` |
| FR-15 | RU/EN, офлайн | `values/strings.xml`, `values-en/strings.xml`, нет INTERNET |
| NFR-1 | ≤ 40 пробуждений в день | один boundary + rules; дефолт 30; предупреждение >40 |
| NFR-2 | FGS только в активном окне | проверка `ActiveWindow.contains` + reconcile |
| NFR-3 | Системный Chronometer, без per-second фона | `setUsesChronometer`, lifecycle-aware UI |
| NFR-4 | Exact alarms + fallback | `SCHEDULE_EXACT_ALARM`, `setAndAllowWhileIdle` |
| NFR-5 | Wake lock ≤ 10 секунд | timeout 10 000 мс в сервисе и тесте |
| NFR-6 | Boot / time / timezone | `SystemEventReceiver` только перепланирует |
| NFR-7 | Приватность и отсутствие сети | нет `INTERNET`, все данные локальны |

## 9. Граничные случаи

| Случай | Поведение |
|---|---|
| Полночь | состояние выводится из `Instant`; boundary только на окно, не на 00:00 |
| Пустой день | `DAY_OFF` / `EMPTY_SCHEDULE`, окно не создаётся |
| Смежные уроки без перемены | переход `LESSON → LESSON`, отдельного `BREAK` нет |
| Пересечение уроков | ядро обрезает пересечение, редактор не даёт сохранить конфликт |
| Урок кончается в 24:00 | конец сегмента — следующие 00:00, а не 23:00 |
| Отмена всех уроков | дата становится выходным, FGS останавливается |
| Каникулы и исключение | исключение имеет приоритет над каникулами |
| Выходные | окно пропускается, следующий старт — понедельник |
| Неделя A/B до якоря | отрицательная разница недель корректно приводится к parity |
| Переход на летнее время | время урока считается в `ZoneId`, а не в UTC-смещении |
| Долгие каникулы | boundary на первое учебное окно; сигналы пересоздаются при старте |
| Нет школы в горизонте 400 дней | окон и alarm'ов нет, диагностика показывает «нет» |
| Нет разрешения exact | inexact fallback, статус в Diagnostics |
| Нет POST_NOTIFICATIONS | FGS без видимого уведомления, карточка разрешения |
| DND | по умолчанию сигнал не играет; обход только с policy access и явным согласием |
| Force-stop | Android отменяет alarms; после запуска приложение планирует заново |

## 10. Ограничения

- `SCHEDULE_EXACT_ALARM` может быть отозван пользователем или политикой
  прошивки; тогда точность падает до inexact.
- Force-stop и некоторые OEM-агрегаторы (Xiaomi, Huawei, Samsung) убивают
  процесс и отменяют alarms. Рекомендуется исключение из оптимизации батареи.
- Нет облачной синхронизации, аккаунтов, виджета, Wear OS и нескольких
  активных смен одновременно.
- Минутный fallback намеренно нарушает бюджет 40 пробуждений; это аварийный
  режим, а не основной.
- Unit-тесты JVM покрывают ядро, настройки, кодек и репозиторные правила.
  Инструментальных UI-тестов и тестов на реальном устройстве в этом окружении
  нет; приёмка выполняется командами adb выше.
- Для Play Store требуется отдельная проверка политик `SCHEDULE_EXACT_ALARM` и
  `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; для сайдлоада ограничений меньше.

## 11. Финальный чек-лист

- [x] `:app:assembleDebug` проходит.
- [x] `:app:testDebugUnitTest` — 31 тест, 0 failures.
- [x] `:app:lintDebug` — 0 errors.
- [x] `:app:assembleRelease` собирается (unsigned).
- [x] Один boundary-PendingIntent + по одному signal-PendingIntent на правило.
- [x] FGS стартует только в активном окне и останавливается при его закрытии.
- [x] System Chronometer, без per-second уведомлений.
- [x] `PARTIAL_WAKE_LOCK` ≤ 10 секунд.
- [x] Silent high-importance канал, `VISIBILITY_PUBLIC`, `CATEGORY_STOPWATCH`.
- [x] POST_NOTIFICATIONS и exact-alarm деградация.
- [x] BOOT/TIME_SET/TIMEZONE/DATE_CHANGED только перепланируют.
- [x] Действия уведомления меняют данные и пересобирают план.
- [x] RU/EN строки, английские идентификаторы и пакеты.
- [x] Нет `INTERNET`, нет сетевого кода.
- [x] Diagnosis показывает план, окно, сигналы и оценку пробуждений.
