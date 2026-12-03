# Сонный Ритм (Sleep Rhythm)

Нативное Android-приложение «Сонный Ритм» — трекер сна, мягкий будильник и утренние рекомендации. Приложение самостоятельно (на основе событий экрана) или вручную фиксирует ночные периоды отдыха и помогает просыпаться спокойно.

## Возможности

- **Автоматическая оценка сна** — по событиям включения/выключения экрана (UsageStatsManager) с выделением отдельных интервалов неактивности.
- **Ручной режим** — отметка начала сна и пробуждения вручную, данные помечаются как «ручные».
- **Точный будильник** — AlarmManager `setAlarmClock()` с точным временем, повторением по дням недели, звуком из локальных WAV-файлов, постепенным увеличением громкости и вибрацией.
- **Рассвет** — мягкий пробуждение и «выход на работу» без резких звуков.
- **Аналитика** — средний сон, регулярность, график «сон/ночь», рекомендации на основе собственных данных.
- **Health Connect** — опциональный импорт реальных снов из Health Connect (с указанием источника).
- **Приватность** — все данные остаются локально (Room + DataStore); нет серверов, микрофона и рекламы.

## Технологии

- Kotlin, Jetpack Compose, Material 3
- MVVM, Clean Architecture (data / domain / presentation)
- Room, DataStore Preferences, WorkManager
- Coroutines, Flow, AlarmManager, UsageStatsManager
- minSdk 26, targetSdk 36, compileSdk 37

## Скачать приложение

Последняя стабильная сборка: [Sleep Rhythm v1.0.1 — app-release.apk](https://github.com/orlovga56-sudo/sonny-ritm-android/releases/latest/download/app-release.apk).

История версий и дата публикации доступны на странице [GitHub Releases](https://github.com/orlovga56-sudo/sonny-ritm-android/releases).

## Сборка

Требования: JDK 17, Android SDK (platform 37, build-tools 36+), Gradle 9.x.

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Отладочный APK: `app/build/outputs/apk/debug/app-debug.apk`

## Тесты

- Unit-тесты алгоритма определения сна (`SleepDetectionAlgorithmTest`) — 4 теста.
- Инструментальные тесты Room (`SleepDatabaseTest`) — 1 тест.
- Lint — без ошибок.

## Скриншоты

См. каталог `docs/screenshots/`.

## Лицензия

MIT — см. [LICENSE](LICENSE).

## Контакт

Проект: Sleep Rhythm (ru.sonnyritm.app).
