# Архитектура «Сонный Ритм»

## Структура

```
app/src/main/java/ru/sonnyritm/app
├── SleepRhythmApp.kt          # точка входа, AppContainer
├── MainActivity.kt             # Compose-хост
├── core/
│   ├── alarm/                  # AlarmManager, BroadcastReceiver, Service
│   ├── design/                  # тема, компоненты, форматтеры
│   ├── notifications/           # каналы и уведомления
│   └── tracking/               # UsageStats, алгоритм, WorkManager
├── data/
│   ├── local/                   # Room (entities, DAO, database)
│   ├── preferences/             # DataStore
│   ├── healthconnect/           # Health Connect
│   └── repository/              # реализации
├── domain/
│   ├── model/                   # доменные модели и алгоритмы (AlarmMath)
│   ├── repository/              # интерфейсы
│   └── usecase/                 # SleepAnalytics
└── presentation/
    └── ...                      # экраны (Compose)
```

## Данные

- **SleepNight** — дата, bedtime, wakeTime, lastActivity, inactivityMinutes, estimatedSleepMinutes (null = неизвестно), awakenings, confidence, source (AUTO / MANUAL / HEALTH_CONNECT), intervals, note, стадии и `manuallyEdited`.
- **SleepInterval** — независимые интервалы неактивности экрана внутри ночи.
- **backup_restore_journal** — одна строка на незавершённое восстановление: фаза `STARTED`/`DATABASE_COMMITTED`, предыдущие и целевые настройки в JSON. Настройки находятся в DataStore и не могут участвовать в Room-транзакции, поэтому журнал позволяет при следующем запуске откатить или завершить операцию.

## Резервное копирование

1. Файл декодируется и валидируется целиком до любых изменений.
2. В Room пишется журнал с фазой `STARTED` и предыдущими/целевыми настройками.
3. DataStore получает целевые настройки (временный маркер ручного сна сохраняется).
4. В одной Room-транзакции импортируются ночи, будильники, самочувствие и журнал переводится в `DATABASE_COMMITTED`.
5. Журнал удаляется. При аварийном завершении `AppContainer.recoverInterruptedRestore()` на старте откатывает настройки для `STARTED` или доводит их до целевых для `DATABASE_COMMITTED`.

## Алгоритм

1. События (SCREEN_ON / SCREEN_OFF) читаются через UsageStatsManager.
2. События упорядочиваются, интервалы экрана разделяются.
3. Ночной сон — от последней неактивности до пробуждения с учётом latency.
4. Короткие периоды (< лимит) не считаются сном; недооценка фиксируется как confidence.

## Будильник

- Точное время: `AlarmManager.setAlarmClock()` с `AlarmClockInfo` и PendingIntent.
  Без разрешения — `setAndAllowWhileIdle()` с предупреждением в интерфейсе.
- Smart Wake: отдельный broadcast за окно до основного времени. Он по-прежнему
  не содержит show-intent `setAlarmClock`; при наличии разрешения планируется
  `setExactAndAllowWhileIdle()`, иначе — `setAndAllowWhileIdle()`.
- Ресет: после срабатывания (повтор) или выключения.
- Рассвет: постепенная громкость через Handler; сигнал автоматически
  останавливается через 15 минут.
- Экран: основной будильник и Smart Wake берут `SCREEN_BRIGHT_WAKE_LOCK` с
  `ACQUIRE_CAUSES_WAKEUP` и показывают `AlarmActiveActivity` через full-screen
  intent поверх блокировки; активность дополнительно включает
  `FLAG_KEEP_SCREEN_ON`, поэтому экран загорается сам и не гаснет до Stop.
  В фазе Smart Wake на экране только текст тихого пробуждения и кнопка
  «Остановить звук» (без «Отложить»), а звук продолжает плавно нарастать
  (`startFull = false`). Когда приходит основной сигнал, та же `singleTop`
  активность переключается на основной экран с «Отложить» и «Выключить».
  Самопроверка экран не включает. На Android 14+ доступ
  `USE_FULL_SCREEN_INTENT` проверяется на экране разрешений.
- Звук: `USAGE_ALARM`, `AudioFocusRequest`, пауза/возобновление при временной
  потере фокуса, остановка при постоянной. Ресурсы `MediaPlayer` освобождаются.
- Звук будильника: ссылка на мелодию хранится в `AlarmEntity.soundKey` как единая
  строка (`dawn_light` — legacy встроенная, `app:<key>`, `system:<uri>`,
  `user:<uri>`). Все источники идут через общий `AlarmAudioFactory` (тот же
  `USAGE_ALARM`, тот же `MediaPlayer` без лишнего prepare), fallback на встроенную
  мелодию по умолчанию при недоступности, опциональный `LoudnessEnhancer` с
  ограничением +6 дБ (`LoudnessPolicy`). Встроенные WAV-мелодии выровнены по
  медленной огибающей громкости и имеют бесшовный стык петли, поэтому
  зацикленный сигнал не становится тише, а затем снова громче.
- Превью мелодии: отдельный `AlarmAudioRole.PREVIEW` — `USAGE_MEDIA` /
  `CONTENT_TYPE_MUSIC`, относительная громкость `MediaPlayer` 1.0f (обычная
  громкость мультимедиа), без `LoudnessEnhancer`. Настройки громкости будильника
  и «Громче» на превью не влияют. Тестовый режим превью плавно поднимает
  относительную громкость 0.05f → 1.0f за 12 с и останавливается сам; Stop
  отменяет ramp и освобождает плеер, Runnable и аудиофокус.
- Громкость: правая часть volume — отношение пользователя к целевой громкости
  сигнала; режим «Громче» — фиксированное усиление в `LoudnessPolicy`. Системная
  громкость потоков `STREAM_ALARM` приложение не меняет само.
- Reboot/time-change/date-change: `BootReceiver` / `TimeChangeReceiver`.
- Выдача разрешения на точные будильники: `ExactAlarmPermissionReceiver`
  пересобирает расписание.

### Поколения расписания (schedule revision)

- Каждая правка будильника увеличивает `scheduleRevision` в Room.
- PendingIntent всех событий (главный сигнал, Smart Wake, snooze) несут
  revision, актуальную на момент планирования.
- Главный сигнал и Smart Wake сверяются с текущей revision: устаревшее событие
  отбрасывается, новое планируется заново. Это защищает от срабатывания
  будильника по старому времени после изменения расписания.
- Нажатие «Отложить» в устаревшем уведомлении отклоняется. Уже запланированный
  snooze — это явный одноразовый таймер пользователя: он переживает правку
  будильника и автоматическое отключение одноразового будильника, но отменяется
  при удалении будильника или его выключении пользователем.
