# Подпись и выпуск релизов

## Почему нельзя использовать debug-ключ

Релиз `v1.2.0` был собран в GitHub Actions с debug-подписью. Debug-keystore
создаётся автоматически на каждом runner'е, поэтому его ключ не совпадает ни с
локальным ключом разработчика, ни с ключом следующего запуска CI. Проверка
опубликованного APK:

```
Signer #1 certificate DN: C=US, O=Android, CN=Android Debug
Signer #1 certificate SHA-256 digest:
c4ad172cd42786ed7b6fe044c7b39e88be6afafac5a6e9c6aad0e9d208f24b84
```

Локальный debug-ключ имеет другой отпечаток
`7F:57:67:D8:...:7E:4D:6E`. Значит:

- собрать `v1.3.0` тем же debug-ключом и гарантировать обновление поверх
  `v1.2.0` **нельзя**;
- без исходного ключа, которым подписан `v1.2.0`, обновление «поверх» невозможно;
- пользователю `v1.2.0` придётся один раз удалить старую версию и установить
  новую. Данные при удалении будут потеряны: в `v1.2.0` ещё нет экспорта
  резервной копии. Начиная с `v1.3.0` экспорт/импорт JSON уже встроен, поэтому
  дальнейшие обновления пройдут без потери данных.

Начиная с `v1.3.0` release-APK подписывается только постоянным ключом из
GitHub Secrets. Без этих секретов CI собирает **неподписанный** release APK для
проверки и **не публикует** его.

## 1. Создать постоянный ключ (один раз)

```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -alias sonnyritm \
  -keyalg RSA -keysize 4096 -validity 10000
```

Сохраните `release.jks` и пароли в надёжном месте. Потеря ключа означает, что
следующие версии больше не установятся поверх предыдущих. Файл `*.jks` уже
исключён из Git через `.gitignore`.

## 2. Добавить GitHub Secrets

Репозиторий → Settings → Secrets and variables → Actions → New repository secret:

| Secret | Значение |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | содержимое `release.jks`, закодированное в base64 |
| `ANDROID_KEYSTORE_PASSWORD` | пароль хранилища |
| `ANDROID_KEY_ALIAS` | `sonnyritm` |
| `ANDROID_KEY_PASSWORD` | пароль ключа |

Windows PowerShell:

```powershell
$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks"))
gh secret set ANDROID_KEYSTORE_BASE64 --body $b64

gh secret set ANDROID_KEYSTORE_PASSWORD --body "пароль хранилища"
gh secret set ANDROID_KEY_ALIAS --body "sonnyritm"
gh secret set ANDROID_KEY_PASSWORD --body "пароль ключа"

gh secret list
```

Пароли передавайте через `--body`, а не через интерактивный ввод: пустое
значение `gh secret set` принимает молча, и тогда CI соберёт неподписанный APK.
`gh secret list` показывает только имена и дату, но не значение, поэтому пустой
секрет по нему не виден. Проверка — запуск workflow и наличие
`app-release.apk` (без `-unsigned`) в артефакте `sleep-rhythm-release-apk`.

## 3. Как выпускается новая версия

1. Поднимите `versionCode` (обязательно больше предыдущего) и `versionName` в
   `app/build.gradle.kts`.
2. Убедитесь, что тег строго формата `vX.Y.Z` и совпадает с `versionName`: тег
   `v1.4.1` требует `versionName = "1.4.1"`. CI падает при несовпадении, а также
   если `versionCode` не больше последнего опубликованного.
3. Запушьте изменения в `main`, затем создайте и запушьте тег:

```bash
git tag v1.4.1
git push origin main
git push origin v1.4.1
```

Workflow `.github/workflows/android-ci.yml`:

- сначала выполняет отдельный этап `verify-release`: строгий SemVer-тег,
  совпадение с `versionName`, отсутствие уже опубликованного релиза, неизменность
  тега и рост `versionCode`;
- собирает debug APK и публикует его отдельным artifact
  `sleep-rhythm-debug-apk` (для тестирования, не для обновления);
- запускает unit-тесты, lint и инструментальные тесты на эмуляторе;
- собирает release APK, подписывая его ключом из секретов;
- публикует релиз только по тегу `vX.Y.Z` и отказывается перезаписывать
  существующий релиз или файл APK;
- сверяет SHA-256 сертификата подписи с ожидаемым отпечатком и при несовпадении
  останавливает публикацию;
- прикладывает SHA-256 APK и отпечаток сертификата в описание релиза.

Ожидаемый отпечаток сертификата (v1.3.0, v1.3.1 и новее):

```
5a99fb8cf71ebdfbf62bfeb3ac61274002982fa052df05ea79f579f3c3bbcc86
```

Он задан в `EXPECTED_CERT_SHA256` в workflow. Ротация ключа — осознанное
действие: новый ключ ломает установку обновлений поверх старых версий, поэтому
отпечаток меняют только вместе с отдельным документированным решением.

Обычный push в `main` запускает проверки, но **не** публикует релиз.

## 4. Проверить подпись и обновление

```bash
apksigner verify --print-certs app-release.apk
adb install -r app-release.apk
```

Обновление поверх предыдущей версии проходит, только если
`applicationId` совпадает и APK подписан тем же ключом. Начиная с `v1.3.0`
все последующие релизы используют один и тот же ключ из секретов.
