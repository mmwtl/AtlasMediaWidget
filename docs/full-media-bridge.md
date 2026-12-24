# [RU] Спецификация Media Bridge между AtlasMediaApi и клиентами
# [EN] Media Bridge Specification between AtlasMediaApi and Clients

---

## 1. Назначение и разделение ответственности / Purpose & Responsibilities

### [RU]
`Media Bridge` — это версионированный IPC-контракт (`protocol v1`) на базе Android `Messenger`, связывающий медиабэкенд `AtlasMediaApi` и UI-клиенты (прежде всего `AtlasMediaWidget`).

- **AtlasMediaApi (Бэкенд)**: агрегирует источники OneOS (Radio, Bluetooth, USB, CPAA/CarPlay) и стандартные `MediaSession` Android-плееров; выбирает активную сессию; выполняет команды; нормализует метаданные и обложки; выдаёт временные права чтения на `FileProvider` URI.
- **AtlasMediaWidget (Клиент)**: принимает атомарный `MediaSnapshot`; локально интерполирует позицию воспроизведения без ежесекундного опроса Binder; отображает обложку и элементы управления согласно маске `capabilities`; автоматически переподключается при сбоях.

Исходный код контракта расположен в модуле `:media-core` ([`MediaBridgeContract.kt`](../media-core/src/main/kotlin/com/mmwtl/atlasmediaapi/core/MediaBridgeContract.kt)).

### [EN]
`Media Bridge` is a versioned Android `Messenger` IPC contract (`protocol v1`) connecting the `AtlasMediaApi` backend and UI clients (primarily `AtlasMediaWidget`).

- **AtlasMediaApi (Backend)**: Aggregates OneOS hardware sources (Radio, Bluetooth, USB, CPAA/CarPlay) and standard Android `MediaSession` instances; arbitrates active sessions; routes commands; normalizes metadata and artwork; manages temporary `FileProvider` URI grants.
- **AtlasMediaWidget (Client)**: Consumes atomic `MediaSnapshot` bundles; locally extrapolates progress without per-second IPC polling; renders UI and playback controls matching the capability bitmask; handles automatic reconnection upon Binder death.

The source of truth for the contract is maintained in `:media-core` ([`MediaBridgeContract.kt`](../media-core/src/main/kotlin/com/mmwtl/atlasmediaapi/core/MediaBridgeContract.kt)).

---

## 2. Точки подключения (Endpoints) / Connection Endpoints

### [RU]
Взаимодействие выполняется через explicit Intent для привязки к службе (`bindService`):

| Режим | Пакет (`Package`) | Компонент (`Component`) | Процесс | Экспортирован (`Exported`) | Authority FileProvider |
|---|---|---|---|---|---|
| **Встроенный (`integrated`)** | `com.mmwtl.atlasmediawidget` | `com.mmwtl.atlasmediawidget/com.mmwtl.atlasmediaapi.media.bridge.MediaBridgeService` | `:media` | `false` (приватный) | `com.mmwtl.atlasmediawidget.fileprovider` |

- **Action**: `com.mmwtl.atlasmediaapi.media.BIND`
- **Версия протокола**: `1` (`MIN_PROTOCOL_VERSION = 1`, `MAX_PROTOCOL_VERSION = 1`).

### [EN]
Binding is established via explicit Intent (`bindService`):

| Mode | Package | Component | Process | Exported | FileProvider Authority |
|---|---|---|---|---|---|
| **Integrated (`integrated`)** | `com.mmwtl.atlasmediawidget` | `com.mmwtl.atlasmediawidget/com.mmwtl.atlasmediaapi.media.bridge.MediaBridgeService` | `:media` | `false` (private) | `com.mmwtl.atlasmediawidget.fileprovider` |

- **Action**: `com.mmwtl.atlasmediaapi.media.BIND`
- **Protocol Version**: `1` (`MIN_PROTOCOL_VERSION = 1`, `MAX_PROTOCOL_VERSION = 1`).

> **Историческая справка / Historical:** до удаления standalone `:api-app` существовал отдельный
> открытый endpoint `com.mmwtl.atlasmediaapi/.../MediaBridgeService` в процессе `:main`.
> Он больше не собирается и не является поддерживаемой точкой подключения.

---

## 3. Сообщения протокола / Protocol Messages

### Клиент → Сервис (Client → Service)

| `Message.what` | Имя / Name | Описание / Description | Поля / Fields |
|---:|---|---|---|
| `1` | `REGISTER` | Регистрация клиента для получения обновлений / Register client for live snapshots | `protocolVersion` (int), optional `requestId` (String), `replyTo` (Messenger), optional `uiScaleTenths` (int) |
| `2` | `UNREGISTER` | Отписка клиента и отзыв выданных URI / Unregister client and revoke URI grants | `protocolVersion` (int), `replyTo` (Messenger) |
| `3` | `GET_SNAPSHOT` | Разовый запрос текущего снимка / One-shot request for current snapshot | `protocolVersion` (int), optional `requestId` (String), `replyTo` (Messenger) |
| `4` | `COMMAND` | Отправка команды воспроизведения или источника / Dispatch playback or source command | `protocolVersion` (int), `requestId` (String), `command` (String), payload, `replyTo` (Messenger) |
| `5` | `GET_RADIO_STATIONS` | Запрос сохранённых и избранных станций / Request saved and favorite radio stations | `protocolVersion`, `requestId`, `replyTo`, optional `radioCityFavorites` (boolean, default false) |
| `6` | `GET_SETTINGS` | Снимок медианастроек / Media settings snapshot | `protocolVersion`, `requestId`, `replyTo` |
| `7` | `UPDATE_SETTINGS` | Обновить параметры / Update settings | `protocolVersion`, optional `expectedRevision`, поля настроек в плоском Bundle / flat settings fields, `requestId`, `replyTo` |
| `8` | `EXPORT_MEDIA_BACKUP` | Экспорт настроек без радио / Export settings without radio | `protocolVersion`, `fileDescriptor` (write PFD), `requestId`, `replyTo` |
| `9` | `PREPARE_MEDIA_IMPORT` | Проверить и подготовить настройки / Validate and stage settings | `protocolVersion`, `operationId` (UUID), `fileDescriptor` (read PFD), `requestId`, `replyTo` |
| `10` | `COMMIT_MEDIA_IMPORT` | Применить подготовленные настройки / Apply staged settings | `protocolVersion`, `operationId`, `stagingToken`, `requestId`, `replyTo` |
| `11` | `GET_IMPORT_STATUS` | Статус операции / Operation status | `protocolVersion`, `operationId`, `requestId`, `replyTo` |
| `12` | `ABORT_MEDIA_IMPORT` | Удалить подготовленный импорт / Discard staged import | `protocolVersion`, `operationId`, `requestId`, `replyTo` |
| `13` | `RESTORE_DEFAULT_CATALOG` | Сделать активным встроенный каталог (импортированные сохраняются) / Activate the builtin catalog, keeping imported ones | `protocolVersion`, `requestId`, `replyTo` |
| `14` | `EXPORT_RADIO_CATALOG` | Экспорт каталога / Export a radio catalog | `protocolVersion`, `fileDescriptor` (write PFD), optional `catalogId` (по умолчанию активный / active by default), `requestId`, `replyTo` |
| `15` | `IMPORT_RADIO_CATALOG` | Добавить каталог или набор, заменить каталог / Add a catalog or pack, replace a catalog | `protocolVersion`, `fileDescriptor` (read PFD), optional `catalogName`, optional `catalogId` (заменяемый / to replace), `requestId`, `replyTo` |
| `16` | `MANAGE_RADIO_CATALOG` | Включить, переименовать или удалить каталог / Activate, rename or delete a catalog | `protocolVersion`, `catalogAction` (`ACTIVATE`/`RENAME`/`DELETE`), `catalogId`, `catalogCityKey` для набора / for a pack, `catalogName` для / for `RENAME`, `requestId`, `replyTo` |
| `17` | `GET_RADIO_PACK_CITIES` | Города набора / Cities of a pack | `protocolVersion`, `catalogId`, `fileDescriptor` (write PFD), `requestId`, `replyTo` |
| `18` | `SET_RADIO_FAVORITE` | Добавить или убрать станцию из избранного Atlas / Set Atlas favorite membership | `protocolVersion`, `requestId`, `replyTo`, `radioFavoritesScope`, `radioBand`, `radioFrequencyKHz`, `radioFavorite` |

### Сервис → Клиент (Service → Client)

| `Message.what` | Имя / Name | Описание / Description | Поля / Fields |
|---:|---|---|---|
| `100` | `REGISTERED` | Подтверждение успешной регистрации / Successful registration ACK | `protocolVersion`, `status` (0=OK), optional `requestId` |
| `101` | `SNAPSHOT` | Атомарный снимок медиасостояния / Atomic media state snapshot | Flat Bundle со всеми полями снимка (см. ниже) |
| `102` | `COMMAND_RESULT` | Асинхронный результат выполнения команды / Command execution result | `protocolVersion`, `requestId`, `status`, `message`, `generation` |
| `103` | `ERROR` | Ошибка протокола или неподдерживаемая версия / Protocol error or version mismatch | `protocolVersion`, `status`, `message`, optional `requestId` |
| `104` | `RADIO_STATIONS` | Списки радиостанций с обложками / Station lists with artwork | `protocolVersion`, `requestId`, `generation`, `radioSavedStations`, `radioFavoriteStations`, `radioFavoritesScope` |
| `105` | `SETTINGS` | Снимок настроек / Settings snapshot | `protocolVersion`, `status`, `requestId`, плоские поля снимка / flat snapshot, `settingsRevision` |
| `106` | `SETTINGS_UPDATED` | Настройки сохранены / Settings saved | `protocolVersion`, `status`, `requestId`, flat snapshot with `settingsRevision` |
| `107` | `MEDIA_BACKUP_EXPORTED` | ZIP записан в дескриптор клиента / Client file written | `protocolVersion`, `status`, `requestId` |
| `108` | `MEDIA_IMPORT_PREPARED` | Настройки проверены / Settings staged | `protocolVersion`, `status`, `requestId`, `operationId`, `stagingToken`, `catalogType`, `catalogStationCount`, `importPreview` (warnings) |
| `109` | `MEDIA_IMPORT_COMMITTED` | Настройки применены / Settings applied | `protocolVersion`, `status`, `requestId`, `operationId`, flat snapshot with `settingsRevision` |
| `110` | `MEDIA_IMPORT_STATUS` | Статус операции / Operation state | `protocolVersion`, `status`, `requestId`, `operationId`, `importStatus` |
| `111` | `MEDIA_IMPORT_ABORTED` | Отмена обработана / Abort handled | `protocolVersion`, `status`, `requestId`, `operationId` |
| `112` | `DEFAULT_CATALOG_RESTORED` | Встроенный каталог восстановлен / Builtin catalog restored | `protocolVersion`, `status`, `requestId`, flat snapshot with `settingsRevision` |
| `114` | `RADIO_CATALOG_EXPORTED` | Радио ZIP записан / Radio ZIP written | `protocolVersion`, `status`, `requestId`, `catalogStationCount` |
| `115` | `RADIO_CATALOG_IMPORTED` | Каталог или набор загружен / Catalog or pack loaded | `protocolVersion`, `status`, `requestId`, `catalogStationCount`, `catalogId`, `catalogName`, `catalogPackId`, `catalogPackName`, `catalogCount`, `settingsRevision` |
| `116` | `RADIO_CATALOG_MANAGED` | Каталог включён, переименован или удалён / Catalog activated, renamed or deleted | `protocolVersion`, `status`, `requestId`, flat snapshot with `settingsRevision` |
| `117` | `RADIO_PACK_CITIES` | JSON городов записан / City JSON written | `protocolVersion`, `status`, `requestId`, `catalogCount` |
| `118` | `RADIO_FAVORITES_SCOPE_CHANGED` | Сменился активный каталог или город / The active catalog or city changed | `protocolVersion` |

`SET_RADIO_FAVORITE` возвращает `RADIO_STATIONS` с текущим списком Atlas. Правка применяется,
если `radioFavoritesScope` из предыдущего ответа совпадает с текущим. Избранное Atlas
доступно для FM/AM. Настройка источника входит в копию настроек, списки Atlas хранятся на устройстве.

`SET_RADIO_FAVORITE` returns the current Atlas list as `RADIO_STATIONS`. It applies the edit
when the `radioFavoritesScope` from the last reply still matches. Atlas favorites support FM/AM.
Settings backups include the source selection. Atlas lists are stored on the device.

---

## 4. Коды статусов / Status Codes

| Код / Code | Имя / Constant | Описание / Description |
|---:|---|---|
| `0` | `OK` | Успешно / Success |
| `1` | `INVALID_REQUEST` | Некорректный или повреждённый запрос / Malformed or invalid payload |
| `2` | `UNSUPPORTED_VERSION` | Версия протокола не поддерживается / Unsupported protocol version |
| `3` | `UNAUTHORIZED` | Нет прав доступа / Unauthorized caller |
| `4` | `UNKNOWN_COMMAND` | Неизвестная команда / Unknown command verb |
| `5` | `BACKEND_UNAVAILABLE` | Сервисы OneOS и сессии недоступны / Backend hardware or session unavailable |
| `6` | `NOT_SUPPORTED` | Действие не поддерживается источником / Action not supported by active source |
| `7` | `FAILED` | Сбой выполнения команды / Command execution failed |
| `8` | `NOT_REGISTERED` | Клиент не выполнил предварительный `REGISTER` / Client not registered |
| `9` | `VALIDATION_ERROR` | Недопустимые диапазоны или форматы данных / Invalid configuration or data ranges |
| `10` | `CONFLICT` | Конфликт версий настроек (устаревшая ревизия) / Settings revision conflict |
| `11` | `IO_ERROR` | Ошибка ввода-вывода при передаче или сохранении файлов / I/O error during file streaming or storage |

---

## 5. Поля MediaSnapshot Bundle / MediaSnapshot Bundle Fields

`SNAPSHOT` передаётся в виде плоского `Bundle`:

| Поле / Key | Тип / Type | Описание / Description |
|---|---|---|
| `protocolVersion` | `int` | Версия протокола (`1`) |
| `generation` | `long` | Монотонно возрастающий счетчик состояния для защиты от race conditions |
| `timestamp` | `long` | Время публикации снимка (`System.currentTimeMillis()`) |
| `backendConnected` | `boolean` | `true`, если сервис OneOS MediaCenter доступен |
| `backendErrorCode` | `int` | Код ошибки бэкенда (`0` — ок, `1` — подключение, `2` — отключен) |
| `backendErrorMessage` | `String` | Описание ошибки бэкенда |
| `audioSource` | `String` | Активный источник: `UNKNOWN`, `USB`, `BT`, `RADIO`, `ONLINE`, `OTHER`, `YUNTING`, `CPAA` |
| `appSource` | `String` | Вендорный идентификатор источника |
| `sources` | `ArrayList<Bundle>` | Список доступных источников (`id`, `connected`, `available`, `selected`, `capabilities`) |
| `ownerPackage` | `String` | Имя пакета активного приложения/плеера |
| `ownerApp` | `String` | Читаемое название приложения или источника |
| `mediaId` | `String` | Идентификатор трека |
| `title` | `String` | Название трека или радиостанции |
| `artist` | `String` | Исполнитель или диапазон/частота радио |
| `album` | `String` | Название альбома |
| `duration` | `long` | Длительность трека в мс (`-1`, если неизвестна) |
| `position` | `long` | Позиция воспроизведения в мс на момент `updateElapsedRealtime` |
| `updateElapsedRealtime` | `long` | Временная метка `SystemClock.elapsedRealtime()` снятия позиции |
| `speed` | `float` | Скорость воспроизведения (`1.0f` при нормальном воспроизведении) |
| `playbackState` | `int` | Код состояния: `0` (None), `1` (Stopped), `2` (Paused), `3` (Playing), `4` (FastForward), `5` (Rewind), `6` (Buffering), `7` (Error) |
| `capabilities` | `int` | Битовая маска доступных действий источника |
| `artworkUri` | `String` | `FileProvider` URI обложки (`content://...`) |
| `artworkRevision` | `long` | Монотонный счетчик ревизии обложки |
| `customActions` | `ArrayList<Bundle>` | Кнопки `PlaybackState.CustomAction` активной Android-сессии (до 8): `customActionId`, `customActionName`, `customActionIcon` (ресурс в пакете плеера), `customActionPackage`. Пусто для штатных источников и при смене владельца |

Для выбора проекции `SET_SOURCE` принимает `CARPLAY` (штатный CPAA) и `ANDROID_AUTO`
(ONLINE с медиасессией Open Headunit). Старое значение `CPAA` выбирает проекцию только
при единственном доступном варианте. В снимке v1 сохраняется `audioSource=CPAA`.
Владелец `com.autolink.carplay` обозначает CarPlay, пакет OHU обозначает Android Auto.
Без подтверждения владельца карточка показывает «Проекция». Подключение само по себе
не меняет источник и не подтверждает воспроизведение. В `media/state` поле `source`
содержит CarPlay, Android Auto или CPAA, поле `packageName` для OHU сохраняет пакет.
На G636 статус сессии CarPlay читается как в AtlasLauncher (транзакция 17, активна при 2).
Это свойство конкретной прошивки.

---

## 6. Маска возможностей и команды / Capabilities & Commands

### Битовая маска возможностей (`capabilities`):
- `0x01` (`PLAY`) — возможность начать воспроизведение
- `0x02` (`PAUSE`) — возможность поставить на паузу
- `0x04` (`TOGGLE`) — переключение play/pause
- `0x08` (`NEXT`) — следующий трек или поиск следующей станции
- `0x10` (`PREVIOUS`) — предыдущий трек или поиск предыдущей станции
- `0x20` (`SEEK_TO`) — перемотка по таймлайну (требует аргумент `position: Long >= 0`)
- `0x40` (`SET_SOURCE`) — переключение источника (`source: String`, `autoplay: Boolean`).
  Необязательный `playerPackage: String` (только с `source = ONLINE`, корректное имя пакета до
  128 символов, иначе `INVALID_REQUEST`) переключает Online на это Android-приложение: сервис
  при необходимости запрашивает у OneOS ONLINE без автозапуска, запоминает плеер как последний
  Online-плеер и запускает его теми же путями, что и плеер по умолчанию (сессия, MediaBrowser,
  кнопка MEDIA_PLAY, окно приложения). Плеер, который играл до этого, ставится на паузу только
  после того, как новый подтвердил воспроизведение. Неустановленный пакет даёт `FAILED`.
  С `autoplay = false` плеер без сессии с треком готовится без воспроизведения (см. ниже).
- `0x80` (`TUNE_RADIO`) — прямая настройка частоты радио (`radioFrequencyKHz: Int`, `radioBand: String`)

Команда `CUSTOM_ACTION` (`customAction: String`) не входит в маску: она доступна, пока действие
есть в `customActions`. Сервис отправляет его через `TransportControls.sendCustomAction` той
сессии, которая сейчас его публикует, иначе отвечает `NOT_SUPPORTED`. Смысл действия (лайк,
перемешивание и т. п.) определяет плеер; Bridge и клиент его не интерпретируют.

### Подготовка Online-плеера без воспроизведения / Preparing an Online player without playback

[RU] Когда Online-плеер явно выбран, но играть не должен — запуск с источником по умолчанию ONLINE
без автовоспроизведения или плитка плеера с `autoplay = false`, — сервис сначала не открывает окно
плеера, а подключается к его `MediaBrowserService`. При источнике по умолчанию «Отключено» плееры
при старте не готовятся и не запускаются:

1. сначала с подсказкой `BrowserRoot.EXTRA_RECENT` (возобновление медиа Android 11); если сервис
   отказывает в подключении, повторно без подсказок;
2. если в сессии нет трека и звонка нет, вызывается `TransportControls.prepare()` и ожидается
   трек (до 4 с); плеер, который при этом заиграл, ставится на паузу;
3. если трека всё ещё нет, а сервис вернул `EXTRA_RECENT` в extras корня, первый воспроизводимый
   элемент корня (название, подзаголовок, иконка) служит метаданными, пока сессия не опубликует
   свои.

Сессия добавляется в `MediaSessionObserver` как подготовленная и участвует в выборе карточки и
команд, пока её пакет не опубликует активную сессию или сессия не будет уничтожена. Подготовленная
сессия без состояния или без действия play показывается остановленной с `PLAY`: кнопка отправляет
ей `MEDIA_PLAY`. Соединение с браузером удерживается отдельно от соединения, через которое играет
другой плеер. Если при запуске браузера нет, он не подключается или трек так и не появился, сервис,
как раньше, открывает окно плеера (с автосворачиванием по настройке): некоторые плееры загружают
последний трек только вместе со своим окном. Плитка плеера окно не открывает.

Факты Android API: `EXTRA_RECENT`, `prepare()` и токен сессии из `MediaBrowser`. Окно другого
приложения из фона открывается только при выданном виджету «поверх других окон» и не раньше чем
через 5 с после нажатия HOME (защита переключения приложений Android).

Эмулятор Android 11, холодный старт без автовоспроизведения (2026-11-10):

| Плеер | Браузер | Трек без окна | Итог |
|---|---|---|---|
| Murglar | подключается | да, после `prepare()` | трек на паузе, окно не открывается |
| AIMP | подключается | нет, сессия пустая | окно открывается и сворачивается, трек на паузе |
| VLC | подключается | нет | окно открывается, трека нет и после него |
| Яндекс Музыка, YT Music | отказ (без входа в аккаунт) | — | окно открывается |

Корень `EXTRA_RECENT` нам не отдал ни один из них. Не проверено на ГУ: плееры с входом в аккаунт,
доступ к иконке по `content://` и меняет ли подготовка источник OneOS.

[EN] When an Online player is chosen explicitly but must not play (startup with ONLINE as the
default source and autoplay off, a player tile with `autoplay = false`; with no default source
players are left alone at startup), the service connects to the player's `MediaBrowserService`
instead of opening its activity: first with the `BrowserRoot.EXTRA_RECENT` hint (Android 11 media
resumption), again without hints if the service refuses; then, without a track and without a
call, it sends `prepare()` and waits up to 4 s (a player that starts playing is paused again);
otherwise, when the root echoes `EXTRA_RECENT`, the first playable child stands in for the
metadata until the session publishes its own. `MediaSessionObserver` keeps the session as prepared
until its package publishes an active session or the session is destroyed; without a state or
play action it is shown stopped with `PLAY` and receives `MEDIA_PLAY`. When no browser is reachable
or no track appears, startup still opens the player's activity (minimized by the setting): some
players load their last track only with their activity; a player tile does not open it. On the
Android 11 emulator Murglar showed its track through `prepare()`, AIMP only after its activity
opened, VLC not at all; Yandex Music and YT Music (not signed in) refused the browser, and none
returned an `EXTRA_RECENT` root. Signed-in players, `content://` icon access and OneOS source
effects are not verified on the head unit.

### Локальный расчет прогресса (Local Progress Estimation):
Вместо ежесекундного Binder-опроса клиент вычисляет прогресс локально, если `playbackState == 3` (`PLAYING`):
```java
long elapsed = SystemClock.elapsedRealtime() - updateElapsedRealtime;
long estimatedPosition = position + (long)(elapsed * speed);
if (duration > 0) estimatedPosition = Math.min(estimatedPosition, duration);
```

---

## 7. Передача обложек / Artwork Sharing

1. Бэкенд сжимает изображение до максимального разрешения 512×512 px и сохраняет во внутреннем кэше.
2. URI обложки (`artworkUri`) формируется через `FileProvider` (`${applicationId}.fileprovider`).
3. При отправке клиенту бэкенд вызывает `context.grantUriPermission(...)` для пакета клиента с флагом `Intent.FLAG_GRANT_READ_URI_PERMISSION`.
4. Клиент связывает загрузку обложки с `artworkRevision` и `generation`, предотвращая наложение устаревших асинхронных ответов.
5. При отписке клиента (`UNREGISTER`) или Binder death все выданные URI permissions автоматически отзываются (`context.revokeUriPermission(...)`).

---

## 8. Настройки и резервное копирование по IPC / IPC Settings & Backup

### [RU] Авторизация и передача файлов

В integrated сервис не экспортирован. Настройки и файловые операции допускают
`message.sendingUid == Process.myUid()` либо пакет приложения среди пакетов UID.

Клиент открывает файл и передаёт `fileDescriptor`: write-PFD при экспорте,
read-PFD при импорте. Сервис обрабатывает поток в IO и закрывает свой дескриптор;
клиент закрывает свою копию после отправки. Ответ экспорта подтверждает запись,
не возвращает pipe. Все ответы содержат `protocolVersion`.

### [RU] Раздельный перенос и восстановление

- Настройки: ZIP `manifest.json` + `media.json`; Widget добавляет `widget.json`.
  Радио экспортируется отдельно в прежнем ZIP `stations.csv` + `covers/`.
- `PREPARE_MEDIA_IMPORT` проверяет архив и сохраняет его в
  `staging_media_import_<operationId>` с AtomicFile-метаданными и токеном.
  `catalogMode`/`radio/` читаются только для совместимости и проверки старых полных
  копий; их наличие не меняет текущий каталог.
- `COMMIT_MEDIA_IMPORT` полностью заменяет переносимые медиапараметры, сбрасывая
  отсутствующие поля к стандартным значениям. Радио и производный масштаб API
  не меняются. Масштаб Widget переносится только через `widget.json` и передаётся
  API при регистрации.
- `GET_IMPORT_STATUS`: `IDLE`, `PREPARED`, `COMMITTING`, `COMMITTED`, `FAILED`.
  `COMMITTING` повторно завершает сохранённую операцию. Abort не откатывает начатый
  commit. Widget хранит отдельный журнал для согласования своей части импорта.
- `IMPORT_RADIO_CATALOG` валидирует архив целиком до изменений. Архив с `pack.json`
  загружается как набор (docs/radio-catalog.md, раздел 3a) одной записью каталога;
  набор с тем же `id` обновляется на месте, выбранный город сохраняется по ключу,
  новый набор активный каталог не меняет; `catalogId` для набора недопустим. Отдельный
  архив без `catalogId` добавляет новый активный каталог, с `catalogId` заменяет
  станции и обложки этого каталога, сохраняя название и положение; станции не
  объединяются. Всего не больше 64 каталогов и наборов, в наборе до 5000 городов.
  Настройки сохраняются. Ответ ждётся до 60 с; `catalogCount` — число городов набора.
- Снимок настроек перечисляет каталоги и наборы параллельными массивами `catalogIds`,
  `catalogNames`, `catalogStationCounts`, `catalogPackIds` и `catalogCityCounts`
  (первым идёт встроенный `builtin`; у отдельных каталогов `catalogPackIds` пуст)
  и полями `catalogActiveId`, `catalogActiveCityKey`, `catalogActiveCityName`,
  `catalogActiveRegion`. Города в снимок не входят: тысячи городов превысили бы лимит
  транзакции Binder. Их пишет в файловый дескриптор клиента `GET_RADIO_PACK_CITIES`
  как JSON `[{"key","name","region","stations"}]`.
- `ACTIVATE` набора требует `catalogCityKey`; у отдельного каталога его быть не
  должно. `RENAME` и замена через `catalogId` к набору не применяются, `DELETE`
  удаляет набор целиком, `EXPORT_RADIO_CATALOG` экспортирует его в формате набора.

Успешный update подтверждается после синхронного сохранения параметров и ревизии.
Несколько SharedPreferences не являются общей дисковой транзакцией. Журнал импорта
и повтор commit обеспечивают восстановление известных этапов, но не доказывают
атомарность при физическом отключении питания.

### [EN] Authorization, streams and recovery

Settings/file operations require the host UID or host package in the sender UID's
package list in both distributions; no privileged-permission bypass exists.
The client supplies a write PFD for export or read PFD for import, and both sides
close their own descriptor copies. Export replies acknowledge a completed write.
Settings and radio use separate archives. Legacy full backups remain readable and
validated, but their radio section is not applied by settings import. Settings
replace portable fields and default missing fields; Widget owns the exported UI
scale and derives the API scale during registration. Radio import replaces the
entire station/artwork catalog after validation. Staged settings imports use UUIDs,
tokens and persisted metadata; states are `IDLE`, `PREPARED`, `COMMITTING`,
`COMMITTED`, `FAILED`. A successful settings update follows synchronous preference
and revision writes; multiple preference files are not a single disk transaction.

---

## 9. Команды от AtlasLauncher / AtlasLauncher Commands

### [RU]
Жесты AtlasLauncher (`com.geely.atlaslauncher`) и кастомный статус-бар / медиапопап SystemUI
управляют воспроизведением через явный broadcast в приложение Widget, потому что
`AudioManager.dispatchMediaKeyEvent` на ГУ не работает (наблюдение на ГУ).

- `setPackage("com.mmwtl.atlasmediawidget")`, action
  `com.mmwtl.atlasmediawidget.action.MEDIA_COMMAND`;
- extra `command` (String): `PLAY_PAUSE`, `NEXT`, `PREVIOUS`, `OPEN`, `SEEK_TO` или
  `CUSTOM_ACTION`; другие значения игнорируются;
- для `SEEK_TO` обязателен extra `position_ms` (`long >= 0`); при отсутствии, неверном типе или
  отрицательном значении команда отбрасывается;
- для `CUSTOM_ACTION` обязателен непустой extra `custom_action` (`String`, до 128 символов) и
  допускается необязательный `package_name` (если указан, должен совпадать с текущим владельцем
  сессии); действие выполняется, только если оно присутствует в `customActions` активного
  нерадио-снимка;
- `LauncherMediaCommandReceiver` экспортирован без permission и работает в основном процессе
  рядом с `OverlayService`. Он открывает только play/pause/next/prev/open/seek и активные
  пользовательские кнопки плеера; signature-разрешение не используется, потому что debug-сборки
  лаунчера и виджета подписаны разными ключами.

Команда выполняется только запущенной `OverlayService` с подключённым `MediaBridgeClient` и
непустым снимком. Иначе она тихо отбрасывается (запись в лог): служба не запускается, Bridge не
привязывается заново, UI не показывается. `PLAY_PAUSE` переводится в `TOGGLE`/`PLAY`/`PAUSE`
через `PlayPauseActionPolicy` по текущему снимку, как кнопка карточки. `NEXT`/`PREVIOUS`
уходят тем же путём, что и кнопки карточки, включая навигацию по сохранённым станциям радио.
`OPEN` открывает активный источник через `MediaSourceLauncher` тем же путём, что и нажатие на
карточку (включая штатные FM/BT/USB, CarPlay/Open Headunit и Android-плееры).
`SEEK_TO` требует известную положительную длительность (`duration > 0`) и бит `CAP_SEEK` в маске
`capabilities` текущего снимка (как `can_seek`), ограничивает `position_ms` диапазоном
`[0, duration]` и отправляет `SEEK_TO` в Bridge (в режиме AppWidget дополнительно обновляет
локальную проекцию прогресса виджетов).
Команда, которой нет в маске `capabilities` текущего источника (или неподдерживаемый источник для
`OPEN`), отбрасывается, как и в режиме AppWidget. Результат транспортной команды подтверждает
только следующий снимок.

Ответ лаунчеру: AtlasLauncher отправляет broadcast через `sendOrderedBroadcast` с result receiver
и пустым начальным result data. Если команда отправлена в Bridge или источник открыт, приёмник при
`isOrderedBroadcast()` записывает в result data фактическую команду: `PLAY`, `PAUSE`, `NEXT`,
`PREVIOUS`, `OPEN`, `SEEK_TO` или `CUSTOM_ACTION`. `TOGGLE` сообщается как `PAUSE`, если снимок играл
(`isPlaying()`), иначе `PLAY`; навигация по сохранённым станциям радио сообщается исходными
`NEXT`/`PREVIOUS`. Отброшенная команда (служба не запущена, Bridge не подключён, нет снимка,
неверный `position_ms` или нет capability) оставляет result data пустым (null), и лаунчер
показывает «Недоступно». Ответ означает доставку команды, а не подтверждённый результат
воспроизведения. Обычный (неупорядоченный) broadcast по-прежнему принимается без ответа.

### [EN]
AtlasLauncher (`com.geely.atlaslauncher`) gestures and the custom SystemUI status bar / media popup
send an explicit broadcast to package `com.mmwtl.atlasmediawidget` with action
`com.mmwtl.atlasmediawidget.action.MEDIA_COMMAND` and a String extra `command` of `PLAY_PAUSE`,
`NEXT`, `PREVIOUS`, `OPEN`, `SEEK_TO` or `CUSTOM_ACTION`; other values are ignored. `SEEK_TO`
requires a non-negative `long` extra `position_ms` (missing, wrong-type or negative values are
dropped). `CUSTOM_ACTION` requires a non-blank `String` extra `custom_action` (up to 128 chars) and
accepts an optional `package_name` owner guard; it dispatches only when the current non-radio
snapshot publishes that action. The exported, permissionless `LauncherMediaCommandReceiver` runs in
the main process and forwards the command to the running `OverlayService` only while its existing
`MediaBridgeClient` is connected and a snapshot is present; otherwise it drops the command without
starting the service, rebinding the Bridge or showing UI. `PLAY_PAUSE` maps through
`PlayPauseActionPolicy` like the card button; `OPEN` opens the active source through
`MediaSourceLauncher` like tapping the card; `SEEK_TO` requires `duration > 0` and `CAP_SEEK`,
clamps `position_ms` to `[0, duration]`, and dispatches `SEEK_TO` to the Bridge; commands outside
the current capability mask are dropped, as in AppWidget mode.

Reply: AtlasLauncher sends the broadcast with `sendOrderedBroadcast`, a result receiver and empty
initial result data. When the command was sent to the Bridge or the source was opened, the receiver
calls `setResultData` (only if `isOrderedBroadcast()`) with the command actually sent: `PLAY`,
`PAUSE`, `NEXT`, `PREVIOUS`, `OPEN`, `SEEK_TO` or `CUSTOM_ACTION`. `TOGGLE` is reported as `PAUSE` when the
snapshot was playing (`isPlaying()`), otherwise `PLAY`; saved radio station navigation reports the
original `NEXT`/`PREVIOUS`. A dropped command (service not running, Bridge disconnected, no
snapshot, invalid `position_ms` or missing capability) leaves the result data null, and the
launcher shows it as unavailable. The reply means delivery, not a confirmed playback result. A
plain unordered broadcast is still accepted without a reply.

---

## 10. Публикация состояния для статус-бара и медиапопапа SystemUI / SystemUI Status Bar & Media Popup State

### [RU]
`OverlayService` публикует актуальное состояние активной медиасессии (как Android-плееров, так и
штатных источников OneOS: FM/AM, Bluetooth, USB, CarPlay/Android Auto) для верхнего статус-бара и
медиапопапа кастомных баров AtlasLauncher (`com.android.systemui` и debug preview
`com.ecarx.systemui.plugin`).

- **Broadcast:** action `com.mmwtl.atlasmediawidget.action.MEDIA_STATE_CHANGED`, адресная отправка
  через `setPackage(...)` в `com.android.systemui` и `com.ecarx.systemui.plugin`.
- **Поля (`Bundle`, обратная совместимость с `protocol_version = 1`):**
  - `protocol_version` (`int = 1`);
  - `active` (`boolean`);
  - `playing` (`boolean`);
  - `title` (`String`);
  - `artist` (`String`);
  - `source` (`String`);
  - `package_name` (`String`, пустая строка для штатных источников OneOS);
  - `player_icon_res_id` (необязательный `int`) — ресурс монохромного логотипа из
    `PlayerIconStyle.CURATED` в установленном APK AtlasMediaWidget. При отсутствии логотипа — 0.
    При добавлении плеера обновляйте каталог виджета. Идентификатор не сохраняйте между обновлениями APK;
  - `updated_at` (`long`, `System.currentTimeMillis()`);
  - `duration_ms` (`long`, длительность в мс или `-1`, если неизвестна / неактивно);
  - `position_ms` (`long`, позиция воспроизведения в мс на момент `position_elapsed_ms`, ограничена
    `duration_ms` при известной длительности, либо `-1`, если неизвестна / неактивно);
  - `position_elapsed_ms` (`long`, метка `SystemClock.elapsedRealtime()` в момент снятия `position_ms`,
    либо `0`, если позиция неизвестна / неактивно);
  - `can_seek` (`boolean`, `true` только при `active`, `duration_ms > 0` и наличии `CAP_SEEK`);
  - `artwork_uri` (`String`, `content://com.mmwtl.atlasmediawidget.media/artwork/<token>` для
    доступной SystemUI миниатюры обложки или `""`, если обложки нет / неактивно; `<token>` меняется
    при смене обложки или её ревизии и стабилен при повторных снимках той же обложки);
  - `custom_actions` (`String`, JSON-массив выбранных активных кнопок плеера в порядке настроек
    виджета, с учётом скрытых кнопок, привязок к стрелкам и лимита количества кнопок, либо `""` при
    их отсутствии / для радио / при неактивной сессии; каждый элемент содержит `action`, `name`,
    `icon_res_id`, `package_name`).
- **Дедупликация и отсутствие частых тяжёлых обновлений:**
  - повторные снимки с неизменными метаданными, `duration_ms`, `can_seek`, `artwork_uri`,
    `custom_actions` и нормальным линейным ходом позиции (расхождение не более `2000 мс` от линейной
    экстраполяции 1× относительно последнего отправленного broadcast; на паузе — до `500 мс` без
    сброса в `0`) не вызывают новых broadcast и `notifyChange`; при этом базовый `position_ms` /
    `position_elapsed_ms` для немедленного `getMediaState` тихо обновляется в памяти без смены
    `updated_at` и без сброса порога накопленного дрейфа;
  - скачок позиции (перемотка, рестарт трека, длительная буферизация или накопленный дрейф `> 2000 мс`),
    смена обложки, изменение состояния/набора `custom_actions`, пауза/воспроизведение, смена трека
    или источника публикуются сразу;
  - при потере соединения с Bridge или остановке `OverlayService` публикуется `active = false`
    (со сбросом `duration_ms = -1`, `position_ms = -1`, `position_elapsed_ms = 0`, `can_seek = false`,
    `artwork_uri = ""`, `custom_actions = ""`) и очищается реестр доступных обложек.
- **Read-only `ContentProvider` (`MediaStateProvider`):**
  - authority `com.mmwtl.atlasmediawidget.media` (`exported="true"`, без permission по причине разных
    ключей debug-сборок; операции `insert`/`update`/`delete` бросают
    `UnsupportedOperationException`, а `openFile` разрешает только режим `"r"` и бросает
    `SecurityException` для любых режимов записи);
  - состояние: URI `content://com.mmwtl.atlasmediawidget.media/state` (`notifyChange` при каждом
    опубликованном обновлении). Метод `call("getMediaState", null, null)` возвращает `Bundle` со
    всеми ключами выше; `query(uri, ...)` возвращает однострочный `MatrixCursor` с колонками
    `protocol_version`, `active` (`0`/`1`), `playing` (`0`/`1`), `title`, `artist`, `source`,
    `package_name`, `updated_at`, `duration_ms`, `position_ms`, `position_elapsed_ms`, `can_seek`
    (`0`/`1`), `artwork_uri`, `custom_actions`, `player_icon_res_id` и установленным `notificationUri`;
  - миниатюра обложки: URI `content://com.mmwtl.atlasmediawidget.media/artwork/<token>`
    (MIME `image/png`, только чтение через `openInputStream` / `openFileDescriptor(..., "r")`).
    Миниатюра до `256×256` px декодируется и сжимается **лениво** при первом обращении `openFile`
    в Binder-потоке (без декодирования на main thread при каждом снимке) и кэшируется в
    `cacheDir/systemui_artwork/` (до 4 файлов). Принимаются только валидные токены
    `<revision>_<16 hex>`, зарегистрированные для активной сессии (защита от path traversal и
    доступа к произвольным файлам; внутренний `FileProvider` остаётся `exported="false"`).

### [EN]
`OverlayService` publishes the active media session state (Android players and native OneOS
sources: FM/AM, Bluetooth, USB, CarPlay/Android Auto) for AtlasLauncher's custom SystemUI status
bar and media popup (`com.android.systemui` and debug preview `com.ecarx.systemui.plugin`).

- **Broadcast:** action `com.mmwtl.atlasmediawidget.action.MEDIA_STATE_CHANGED`, explicitly
  targeted via `setPackage(...)` to `com.android.systemui` and `com.ecarx.systemui.plugin`.
- **Payload (`Bundle`, backward compatible with `protocol_version = 1`):**
  - `protocol_version` (`int = 1`), `active` (`boolean`), `playing` (`boolean`), `title` (`String`),
    `artist` (`String`), `source` (`String`), `package_name` (`String`, empty for native OneOS
    sources), `updated_at` (`long`, `System.currentTimeMillis()`);
  - `player_icon_res_id` (optional `int`) identifies the monochrome logo in the installed
    AtlasMediaWidget APK using `PlayerIconStyle.CURATED`. Zero means no logo. Do not persist IDs across APK updates;
  - `duration_ms` (`long`, milliseconds or `-1` when unknown / inactive);
  - `position_ms` (`long`, playback position in ms at `position_elapsed_ms`, clamped to
    `duration_ms` when known, or `-1` when unknown / inactive);
  - `position_elapsed_ms` (`long`, `SystemClock.elapsedRealtime()` when `position_ms` was captured,
    or `0` when unknown / inactive);
  - `can_seek` (`boolean`, `true` only when `active`, `duration_ms > 0` and `CAP_SEEK` is set);
  - `artwork_uri` (`String`, `content://com.mmwtl.atlasmediawidget.media/artwork/<token>` for a
    SystemUI-readable cover thumbnail, or `""` when absent / inactive; `<token>` changes whenever
    the cover URI or revision changes and remains stable across repeated snapshots of the same art);
  - `custom_actions` (`String`, JSON array of active filtered/ordered player custom actions
    matching the widget's settings — excluding hidden and arrow-bound actions and capped by the
    active action limit — or `""` when empty / on radio / inactive; each item contains `action`,
    `name`, `icon_res_id`, `package_name`).
- **Deduplication and avoiding frequent heavy updates:**
  - snapshots whose metadata, `duration_ms`, `can_seek`, `artwork_uri`, `custom_actions` and
    timeline remain within `2000 ms` of 1× linear extrapolation from the last broadcast (or
    `<= 500 ms` while paused without resetting to `0`) do not emit broadcasts or `notifyChange`,
    while silently refreshing the in-memory pull baseline for `getMediaState` without shifting
    `updated_at` or masking cumulative drift;
  - timeline jumps (seek, track restart, long buffering or cumulative drift `> 2000 ms`), artwork
    changes, `custom_actions` changes, play/pause, track or source changes publish immediately;
  - Bridge disconnect or `OverlayService` shutdown publishes `active = false` (resetting
    `duration_ms = -1`, `position_ms = -1`, `position_elapsed_ms = 0`, `can_seek = false`,
    `artwork_uri = ""`, `custom_actions = ""`) and clears the active artwork registry.
- **Read-only `ContentProvider` (`MediaStateProvider`):**
  - authority `com.mmwtl.atlasmediawidget.media` (`exported="true"`, permissionless because debug
    builds use different keys; `insert`/`update`/`delete` throw `UnsupportedOperationException`,
    and `openFile` accepts only `"r"`, throwing `SecurityException` for write modes);
  - state: URI `content://com.mmwtl.atlasmediawidget.media/state` (`notifyChange` on each published
    update). `call("getMediaState", null, null)` returns the same `Bundle`; `query(uri, ...)`
    returns a single-row `MatrixCursor` with columns `protocol_version`, `active` (`0`/`1`),
    `playing` (`0`/`1`), `title`, `artist`, `source`, `package_name`, `updated_at`, `duration_ms`,
    `position_ms`, `position_elapsed_ms`, `can_seek` (`0`/`1`), `artwork_uri`, `custom_actions`,
    `player_icon_res_id` and `setNotificationUri`;
  - artwork thumbnail: URI `content://com.mmwtl.atlasmediawidget.media/artwork/<token>` (MIME
    `image/png`, read-only via `openInputStream` / `openFileDescriptor(..., "r")`). Thumbnails
    (max `256×256` px) are decoded and compressed lazily on first `openFile` on a Binder thread
    (no main-thread decode per snapshot) and cached in `cacheDir/systemui_artwork/` (up to 4 files).
    Only valid `<revision>_<16 hex>` tokens registered for the active session are served; the
    internal `FileProvider` remains `exported="false"`.
