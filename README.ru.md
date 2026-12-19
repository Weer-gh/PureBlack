[English](README.md) · Русский

![Логотип SONIQ](docs/logo.svg)

# SONIQ

Офлайн-плеер для Android 9+ и macOS 13+. Слушайте музыку из своей коллекции без учётной записи.

**[Android APK](https://github.com/Weer-gh/SONIQ/releases/download/v1.15/SONIQ-1.15-release.apk) · [macOS ZIP](https://github.com/Weer-gh/SONIQ/releases/download/v1.15/SONIQ-1.15-macOS.zip)** · Версия 1.15

## macOS · Apple Silicon и Intel

![SONIQ на macOS с тестовой библиотекой](screenshots/macOS.png)

Распакуйте ZIP и переместите SONIQ в «Программы». Сборка с локальной подписью не прошла нотариальную проверку Apple. При первом запуске macOS может заблокировать приложение.

Нажмите ⌘O и выберите файлы или папку с музыкой. Для поиска нажмите ⌘F. Откройте альбом и нажмите на трек, чтобы запустить воспроизведение. Через контекстное меню трека можно создать плейлист. Язык меняется в Settings → Language.

Для сборки из исходников с установленным Xcode выполните `./macOS/build.sh`. Приложение и ZIP появятся в `macOS/build/`.

## Android

[Проверки](checks/README.md)

## Первое прослушивание

При первом запуске интерфейс на английском. Чтобы выбрать русский, откройте **Settings → Language → Русский**.

Установите APK и разрешите доступ к аудио. Откройте альбом или выберите отдельный файл через «Открыть аудио». После переноса файлов запустите «Обновить библиотеку» в настройках.

## Интерфейс

<img src="screenshots/library.png" width="23%" alt="library">
<img src="screenshots/album.png" width="23%" alt="album">
<img src="screenshots/player.png" width="23%" alt="player">
<img src="screenshots/queue.png" width="23%" alt="queue">

## Библиотека и звук

- Поиск по коллекции, альбомы, исполнители, жанры и встроенные обложки.
- Очередь, плейлисты, избранное, повтор и перемешивание.
- Сведения о формате записи, текущем потоке и подключённом устройстве. Параметры PCM плеера могут отличаться от параметров передачи по Bluetooth.
- Автоматический выбор вывода для Hi-Res записей. На Android 14 и новее плеер запрашивает bit-perfect у системы для совместимого USB-ЦАП при совпадении частоты, формата PCM и каналов. Доступность зависит от устройства и прошивки.

## Сборка

Откройте корень проекта в Android Studio. Установите JDK 17, Android SDK Platform 35 и Build Tools 35.0.0. Укажите SDK через Android Studio или ANDROID_HOME. Для первой загрузки зависимостей нужен интернет.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

В Windows используйте gradlew.bat. Готовая отладочная сборка находится в `app/build/outputs/apk/debug/`. Для своего выпуска используйте Generate Signed App Bundle or APK в Android Studio. Для обновления установленного приложения требуется прежний сертификат. Версия 1.15 подписана постоянным ключом SONIQ.

Проект использует Kotlin, Jetpack Compose, Material 3, Media3 ExoPlayer, Room, DataStore и Coil. [Устройство проекта](docs/architecture.md)

[Планы развития](docs/roadmap.md) · [GPL-3.0-only](LICENSE) · by weer
