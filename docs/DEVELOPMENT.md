# Быстрый старт для разработчиков

## Окружение

- JDK 17
- Android SDK: platform android-37, build-tools 36.0.0, platform-tools, emulator
- Gradle 9.x, AGP 9.1.1, Kotlin 2.2.10, Compose BOM 2025.06.01

## Сборка и запуск

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

Отладочный APK: `app/build/outputs/apk/debug/app-debug.apk`

## Тестовое устройство

1. Запустить AVD (Android 14+/API 36, x86_64, Google APIs).
2. Разрешить точные будильники и статистику использования (Settings → Apps → Sleep Rhythm → Special app access).

## Проверка через AndroidBuildMCP

```bash
opencode mcp add --global androidbuild -- npx -y @asjackson/androidbuild-mcp
```

После этого доступны инструменты `doctor`, `list_devices`, `build_app`, `build_run`, `test_app`, `lint`, `screenshot`, `get_logs`.
