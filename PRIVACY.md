# Политика конфиденциальности приложения «Расписание»

**Дата последнего обновления:** 26 декабря 2026 г.

Настоящая Политика конфиденциальности (далее — «Политика») описывает, как
мобильное приложение «Расписание» (английское название — Timetable, package
`ru.school.timetable`, далее — «Приложение») обрабатывает и хранит информацию
пользователя. Приложение предназначено для работы полностью офлайн и не
собирает персональные данные.

## 1. Общие положения

1.1. Приложение работает на 100% офлайн: оно не имеет серверной части и не
взаимодействует с серверами разработчика или третьих лиц.

1.2. Приложение не запрашивает и не объявляет разрешение
`android.permission.INTERNET`. В Приложении отсутствуют сетевые запросы,
загрузка контента, синхронизация с облаком, отправка статистики и любые иные
сетевые функции. Благодаря отсутствию разрешения `INTERNET` передача данных за
пределы устройства на уровне операционной системы Android технически
невозможна.

1.3. В Приложении нет рекламы, рекламных идентификаторов, трекеров, систем
аналитики и телеметрии, сервисов crash-репортинга, а также регистрации или
учётной записи. Для работы Приложения не требуется вводить имя, номер
телефона, адрес электронной почты или иные идентификаторы личности.

1.4. Разработчик не получает доступа к расписанию и другим данным,
хранящимся в Приложении на устройстве пользователя. Единственным каналом
обратной связи с разработчиком является публичная страница GitHub Issues,
которую пользователь может открыть по собственному желанию во внешнем
браузере или приложении (см. раздел 8).

## 2. Какие данные хранятся на устройстве

2.1. В Приложении хранятся только те данные, которые пользователь создаёт или
изменяет сам, а также локальные настройки и служебные отметки Приложения:

- расписания (профили), уроки, кабинеты, смены, чередование недель A/B;
- время звонков, выходные по дням недели, каникулы и исключения на конкретные
  даты (разовые замены, отмены уроков, собственные наборы уроков);
- шаблоны недель;
- домашние задания, заметки по урокам и словарь преподавателей (включая
  введённые пользователем имена и контакты преподавателей);
- пользовательские настройки (язык интерфейса, тема оформления, звук и правила
  предупреждений, параметры напоминаний, длительность урока и перемены и др.);
- локальные служебные отметки (например, время последнего пробуждения
  будильника и статус разрешений, используемые для диагностики и
  планирования).

2.2. Все перечисленные данные хранятся исключительно локально на устройстве
пользователя: в локальной базе данных SQLite (библиотека Room), локальном
хранилище настроек DataStore/SharedPreferences и локальных служебных файлах
Приложения. Приложение не передаёт эти данные разработчику или третьим лицам.

2.3. Приложение не запрашивает и не собирает данные о местоположении,
контакты, списки звонков, SMS, фотографии, видео, файлы устройства,
идентификаторы устройства или рекламные идентификаторы. Доступ к календарю и
камере используется только по явной инициативе пользователя в описанных ниже
целях (раздел 4).

2.4. В Приложении отключены облачное резервное копирование Android и перенос
данных между устройствами (`android:allowBackup="false"` и правила извлечения
данных исключают все домены данных), поэтому данные Приложения не копируются
автоматически в облако или на другое устройство.

## 3. Обработка, передача и раскрытие данных

3.1. Приложение не осуществляет сбор, передачу, продажу, аренду или иное
раскрытие персональных данных разработчику или третьим лицам. В Приложении
отсутствуют сторонние SDK рекламы, аналитики, трекеров и социальных сетей.

3.2. Уведомления, живой обратный отсчёт, виджет главного экрана, напоминания о
домашних заданиях и звуковые предупреждения формируются и обрабатываются
локально на устройстве. Уведомления показываются только в системе Android на
этом же устройстве.

3.3. Экспорт расписания в календарь устройства выполняется только по нажатию
пользователя и записывает события только в локальный календарь, выбранный
пользователем. Содержимое календаря не передаётся разработчику.

3.4. Если пользователь сам экспортирует резервную копию (JSON-файл) или
использует системную функцию «Поделиться»/QR-код, соответствующий файл или
код передаётся в выбранное пользователем приложение или сохраняется в
указанное пользователем место. Разработчик не получает копию этих данных и не
контролирует дальнейшее обращение с ними третьих приложений; на такие
действия распространяется политика конфиденциальности выбранного третьего
сервиса. QR-код расписания содержит только уроки активной смены, время
звонков и отметки выходных дней; он не содержит домашние задания, заметки,
контакты преподавателей и настройки.

## 4. Разрешения и их назначение

Ниже перечислены разрешения, объявленные в `AndroidManifest.xml` Приложения.
Разрешения не используются для сбора данных, рекламы или передачи информации
третьим лицам.

| Разрешение | Назначение и порядок использования |
|---|---|
| `POST_NOTIFICATIONS` | Показ локального живого уведомления с обратным отсчётом до конца урока или перемены (в том числе на экране блокировки) и локальных напоминаний о домашних заданиях. На Android 13+ запрашивается при первом включении уведомлений/напоминаний. Если пользователь запретит уведомления, Приложение продолжит работать, но не сможет показывать уведомления и напоминания. |
| `SCHEDULE_EXACT_ALARM` | Специальный доступ к точным будильникам Android для своевременного срабатывания звуковых предупреждений и обновления состояния/уведомления на границах уроков и перемен. Запрашивается через системный экран настроек, когда это необходимо. Если доступ запрещён, Приложение переходит на неточное планирование и отображает статус в разделе диагностики. Приложение не использует разрешение `USE_EXACT_ALARM`. |
| `FOREGROUND_SERVICE` | Запуск локального foreground-сервиса для поддержания актуального обратного отсчёта и обработки границ уроков в течение активного учебного дня. Сервис не выполняет сетевых операций. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Тип foreground-сервиса `specialUse` (Android 14+), соответствующий назначению «живой обратный отсчёт урока на экране блокировки и точное воспроизведение школьных звонков; сервис работает только внутри заданного окна учебного дня и полностью офлайн». Сервис запускается только в активное время учебного дня и останавливается ночью, на выходных, на каникулах и в исключениях. |
| `RECEIVE_BOOT_COMPLETED` | Восстановление и перепланирование локальных будильников после перезагрузки устройства, обновления Приложения, изменения системного времени/часового пояса/даты, подключения питания и изменения статуса точных будильников. Не используется для фоновой сетевой активности. |
| `WAKE_LOCK` | Кратковременное удержание процессора во время воспроизведения звукового предупреждения на границе урока или перемены, чтобы сигнал сработал вовремя в спящем режиме. Удержание ограничено по времени (не более 10 секунд на сигнал); постоянный wake lock не используется. |
| `VIBRATE` | Вибрация при звуковых предупреждениях и уведомлениях на границах уроков и перемен, если она включена пользователем или системой. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Запрос у системы Android исключения Приложения из оптимизации батареи для своевременного срабатывания будильников и сигналов в спящем режиме (Doze). Запрос инициируется пользователем нажатием соответствующей кнопки в настройках/диагностике Приложения и открывает системный диалог/настройки. Приложение не выполняет фоновую работу вне активного учебного окна и не использует это разрешение для сбора данных. |
| `READ_CALENDAR`, `WRITE_CALENDAR` | Запрашиваются только по инициативе пользователя при нажатии кнопки экспорта расписания в локальный календарь устройства. Используются для проверки доступности календаря и добавления событий ближайших двух недель в выбранный пользователем локальный календарь. Приложение не сканирует календарь в иных целях и не передаёт его содержимое куда-либо. При отказе в разрешении экспорт в календарь недоступен, остальные функции продолжают работать. |
| `CAMERA` | Запрашивается только в момент нажатия пользователем кнопки «Сканировать QR-код» и используется исключительно для предпросмотра камеры и распознавания QR-кода расписания на устройстве (CameraX + ZXing). Фото и видео не сохраняются, не записываются и никуда не отправляются. Камера немедленно освобождается после успешного распознавания, закрытия сканера или ухода с экрана. При отказе в разрешении сканирование QR недоступно, остальные функции работают. Разрешение необязательно для установки: объявлено `android.hardware.camera` с `required="false"`. |

4.1. Техническое примечание для проверяющих. В итоговом манифесте APK может
присутствовать служебное разрешение `android.permission.ACCESS_NETWORK_STATE`,
которое транзитивно добавляется библиотекой AndroidX WorkManager (используется
библиотекой Glance для локального обновления виджета главного экрана), а также
внутреннее разрешение уровня `signature` для защиты динамических receiver'ов
AndroidX. Эти разрешения не предоставляют доступ к интернету и не используются
Приложением для передачи данных. Разрешение `android.permission.INTERNET` в
Приложении отсутствует.

4.2. Пользователь может в любой момент отозвать выданные разрешения в
системных настройках Android (Настройки → Приложения → Расписание →
Разрешения) или отключить соответствующие функции в настройках Приложения.
Отзыв разрешения влияет только на связанную с ним локальную функцию.

## 5. Удаление данных

5.1. Все пользовательские данные хранятся в приватном хранилище Приложения на
устройстве. Полное удаление данных выполняется одним из способов:

- **Очистка данных в настройках Android:** Настройки → Приложения →
  Расписание → Хранилище и кэш → «Очистить хранилище» / «Стереть данные».
  После этого все сохранённые в Приложении расписания, звонки, домашние
  задания, заметки, преподаватели, настройки и служебные данные удаляются.
- **Удаление Приложения:** при деинсталляции Приложения операционная система
  удаляет все его локальные данные (базу данных SQLite/Room, настройки
  DataStore/SharedPreferences, файлы и данные виджета).

5.2. Отдельные записи (уроки, профили, заметки, домашние задания и т. п.)
можно также удалять или изменять внутри Приложения.

5.3. В Приложении нет серверных данных и учётной записи, поэтому разработчику
не требуется удалять какие-либо данные на серверах — их не существует.

5.4. Файлы резервных копий JSON, сохранённые или переданные пользователем,
события, экспортированные в календарь устройства, и копии, отправленные через
системную функцию «Поделиться», находятся вне приватного хранилища Приложения.
Пользователь удаляет их самостоятельно средствами устройства, календаря или
выбранного приложения. После удаления Приложения восстановить данные можно
только из сделанной пользователем резервной копии (при её наличии).

## 6. Безопасность

6.1. Приложение не имеет доступа к сети, не содержит сетевого кода и хранит
данные в изолированном приватном хранилище Android. Автоматическое облачное
резервное копирование отключено. Эти меры снижают риск передачи данных за
пределы устройства.

6.2. Безопасность данных на самом устройстве также зависит от блокировки
устройства и настроек операционной системы. Пользователь несёт
ответственность за сохранность созданных им экспортированных файлов, QR-кодов
и записей в общем календаре устройства.

## 7. Изменения Политики

7.1. Разработчик может обновлять настоящую Политику при изменении
функциональности Приложения. Актуальная редакция публикуется в этом файле в
репозитории Приложения с указанием даты последнего обновления. Существенные
изменения отражаются в новой редакции Политики до или вместе с выпуском
соответствующей версии Приложения.

## 8. Контакты

По вопросам конфиденциальности и работы Приложения можно связаться с
разработчиком через GitHub Issues репозитория:

**https://github.com/Hanswurs1/Timetable/issues**

Обращения являются публичными; не указывайте в них личные данные, которые не
хотите раскрывать.

---

# Privacy Policy of the "Timetable" App

**Last updated:** December 26, 2026

This Privacy Policy (the "Policy") describes how the mobile application
"Timetable" (Russian name — «Расписание», package `ru.school.timetable`,
the "App") handles and stores user information. The App is designed to operate
fully offline and does not collect personal data.

## 1. General Provisions

1.1. The App operates 100% offline: it has no server backend and does not
communicate with servers of the developer or any third parties.

1.2. The App does not request or declare the `android.permission.INTERNET`
permission. The App contains no network requests, content downloads, cloud
synchronization, analytics uploads, or any other network features. Because
the `INTERNET` permission is absent, data transfer outside the device is
technically impossible at the Android operating system level.

1.3. The App contains no advertising, advertising identifiers, trackers,
analytics or telemetry systems, crash-reporting services, registration, or
user accounts. No name, phone number, email address, or other personal
identifier is required to use the App.

1.4. The developer has no access to the timetable and other data stored in
the App on the user's device. The only feedback channel to the developer is
the public GitHub Issues page, which the user may open at their own
discretion in an external browser or application (see Section 8).

## 2. Data Stored on the Device

2.1. The App stores only data that the user creates or edits themselves,
along with local settings and service flags of the App:

- timetables (profiles), lessons, classrooms, shifts, and A/B week alternation;
- bell times, days off by day of the week, holidays, and date-specific
  exceptions (one-off overrides, canceled lessons, custom lesson sets);
- week templates;
- homework, lesson notes, and the teacher directory (including teacher
  names and contacts entered by the user);
- user settings (interface language, theme, sound and warning rules,
  reminder settings, lesson and break durations, etc.);
- local service flags (for example, the last alarm wake-up time and
  permission status used for diagnostics and scheduling).

2.2. All of the above data is stored exclusively locally on the user's device:
in a local SQLite database (Room library), local DataStore/SharedPreferences
settings storage, and local App service files. The App does not transmit
this data to the developer or third parties.

2.3. The App does not request or collect location data, contacts, call logs,
SMS, photos, videos, device files, device identifiers, or advertising
identifiers. Access to the calendar and camera is used only at the user's
explicit initiative for the purposes described below (Section 4).

2.4. Android cloud backup and device-to-device data transfer are disabled in
the App (`android:allowBackup="false"` and data extraction rules exclude all
data domains), so App data is not automatically copied to the cloud or to
another device.

## 3. Processing, Transfer, and Disclosure of Data

3.1. The App does not collect, transfer, sell, rent, or otherwise disclose
personal data to the developer or third parties. The App contains no
third-party advertising, analytics, tracking, or social network SDKs.

3.2. Notifications, the live countdown, the home screen widget, homework
reminders, and sound alerts are generated and processed locally on the
device. Notifications are displayed only by the Android system on the same
device.

3.3. Exporting the timetable to the device calendar is performed only when
the user taps the export button and writes events only to the local calendar
selected by the user. Calendar contents are not transmitted to the developer.

3.4. If the user exports a backup (JSON file) or uses the system Share
feature or a QR code, the corresponding file or code is passed to an
application chosen by the user or saved to a location chosen by the user.
The developer does not receive a copy of this data and does not control how
third-party applications handle it; the privacy policy of the selected
third-party service applies to such actions. The timetable QR code contains
only the lessons of the active shift, bell times, and weekend flags; it does
not contain homework, notes, teacher contacts, or settings.

## 4. Permissions and Their Purpose

Below are the permissions declared in the App's `AndroidManifest.xml`. These
permissions are not used for data collection, advertising, or transferring
information to third parties.

| Permission | Purpose and Usage |
|---|---|
| `POST_NOTIFICATIONS` | Displays the local live notification with a countdown to the end of a lesson or break (including on the lock screen) and local homework reminders. On Android 13+, it is requested when notifications/reminders are first enabled. If the user denies notifications, the App keeps working but cannot show notifications or reminders. |
| `SCHEDULE_EXACT_ALARM` | Special access to Android exact alarms so that sound warnings fire on time and the state/notification updates at lesson and break boundaries. It is requested through the system settings screen when needed. If access is denied, the App falls back to inexact scheduling and shows the status in diagnostics. The App does not use the `USE_EXACT_ALARM` permission. |
| `FOREGROUND_SERVICE` | Runs the local foreground service that keeps the countdown up to date and handles lesson and break boundaries during the active school day. The service performs no network operations. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | The `specialUse` foreground service type (Android 14+), matching the declared purpose: "Live lesson countdown on the lock screen and exact local school bell playback. Fully offline; the service is active only during the configured school-day window." The service starts only within the active school-day window and stops at night, on weekends, on holidays, and on exceptions. |
| `RECEIVE_BOOT_COMPLETED` | Restores and reschedules local alarms after device reboot, App update, system time/time zone/date change, power connection, and exact-alarm permission state changes. It is not used for background network activity. |
| `WAKE_LOCK` | Briefly keeps the CPU awake while playing a sound warning at a lesson or break boundary so the signal fires on time in sleep mode. The hold is time-limited (at most 10 seconds per signal); no permanent wake lock is used. |
| `VIBRATE` | Vibrates for sound warnings and notifications at lesson and break boundaries when enabled by the user or the system. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Asks the Android system to exempt the App from battery optimization so that alarms and signals fire on time in sleep mode (Doze). The request is initiated by the user tapping the corresponding button in the App's settings/diagnostics and opens the system dialog/settings. The App does not perform background work outside the active school-day window and does not use this permission to collect data. |
| `READ_CALENDAR`, `WRITE_CALENDAR` | Requested only at the user's initiative when tapping the export timetable to the device's local calendar button. Used to check calendar availability and add events for the next two weeks to the local calendar selected by the user. The App does not scan the calendar for any other purpose and does not transmit its contents anywhere. If permission is denied, calendar export is unavailable while other features keep working. |
| `CAMERA` | Requested only when the user taps the "Scan QR code" button and used exclusively for camera preview and on-device timetable QR code recognition (CameraX + ZXing). Photos and videos are not saved, recorded, or transmitted anywhere. The camera is released immediately after a successful scan, closing the scanner, or leaving the screen. If permission is denied, QR scanning is unavailable while other features keep working. The permission is not required for installation: `android.hardware.camera` is declared with `required="false"`. |

4.1. Technical note for reviewers. The final APK manifest may contain the
`android.permission.ACCESS_NETWORK_STATE` service permission added
transitively by the AndroidX WorkManager library (used by Glance for local
home screen widget updates), as well as an internal `signature`-level
permission protecting AndroidX dynamic receivers. These permissions do not
grant internet access and are not used by the App to transmit data.
The `android.permission.INTERNET` permission is absent from the App.

4.2. The user can revoke granted permissions at any time in Android system
settings (Settings → Apps → Timetable → Permissions) or disable the related
features in the App settings. Revoking a permission affects only the related
local feature.

## 5. Data Deletion

5.1. All user data is stored in the App's private storage on the device. All
data can be deleted in one of the following ways:

- **Clear data in Android settings:** Settings → Apps → Timetable →
  Storage & cache → "Clear storage" / "Delete data". This removes all
  timetables, bells, homework, notes, teachers, settings, and service data
  saved in the App.
- **Uninstall the App:** when the App is uninstalled, the operating system
  deletes all of its local data (SQLite/Room database, DataStore/
  SharedPreferences settings, files, and widget data).

5.2. Individual records (lessons, profiles, notes, homework, etc.) can also
be deleted or edited within the App.

5.3. The App has no server-side data or account, so the developer has no
server data to delete — none exists.

5.4. JSON backup files saved or transferred by the user, events exported to
the device calendar, and copies sent via the system Share feature reside
outside the App's private storage. The user deletes them independently using
device, calendar, or selected application tools. After uninstalling the App,
data can be restored only from a backup made by the user (if any).

## 6. Security

6.1. The App has no network access, contains no network code, and stores
data in Android's isolated private storage. Automatic cloud backup is
disabled. These measures reduce the risk of data leaving the device.

6.2. Data security on the device itself also depends on device lock and
operating system settings. The user is responsible for the safekeeping of
any exported files, QR codes, and device calendar entries they create.

## 7. Changes to the Policy

7.1. The developer may update this Policy when the App's functionality
changes. The current version is published in this file in the App's
repository with the "Last updated" date. Material changes are reflected in a
new version of the Policy before or together with the release of the
corresponding App version.

## 8. Contact

For privacy or App-related questions, contact the developer via GitHub
Issues of the repository:

**https://github.com/Hanswurs1/Timetable/issues**

Issues are public; please do not include personal data you do not want to
disclose.
