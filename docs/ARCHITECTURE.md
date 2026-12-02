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

- **SleepNight** — дата, bedtime, wakeTime, lastActivity, inactivityMinutes, estimatedSleepMinutes, awakenings, confidence, source (AUTO / MANUAL / HEALTH_CONNECT), intervals, note.
- **SleepInterval** — независимые интервалы неактивности экрана внутри ночи.

## Алгоритм

1. События (SCREEN_ON / SCREEN_OFF) читаются через UsageStatsManager.
2. События упорядочиваются, интервалы экрана разделяются.
3. Ночной сон — от последней неактивности до пробуждения с учётом latency.
4. Короткие периоды (< лимит) не считаются сном; недооценка фиксируется как confidence.

## Будильник

- Точное время: `AlarmManager.setAlarmClock()` с `AlarmClockInfo` и PendingIntent.
- Ресет: после срабатывания (повтор) или выключения.
- Рассвет: постепенная громкость через Handler.
- Reboot/time-change: `BootReceiver` / `TimeChangeReceiver`.
