# ForkTube

Полностью нативный Android / Android TV клиент (один подписанный APK) на Kotlin + Jetpack Compose + **Media3 ExoPlayer** с поддержкой **YouTube** и **RuTube** и входом в аккаунты обеих платформ.

## Возможности
- **Один APK для телефона и Android TV:** выбор интерфейса (**Телефон** / **Android TV**) и платформы (**YouTube** / **RuTube**) при первом запуске и переключение в любой момент в настройках.
- **Нативный плеер (`Media3 / ExoPlayer` + `MediaSessionService`):** прямое воспроизведение HLS/DASH/MP4 (включая YouTube 1080p+ через `MergingMediaSource`), выбор качества и скорости (`1×–2×`), фоновое аудио, уведомление/блокировка экрана, PiP, `SponsorBlock` (YouTube), сохранение позиции просмотра.
- **YouTube (`YouTubeInnerTubeClient`):** главная лента, поиск, каналы, похожие видео, `ANDROID_VR`/`IOS`/`ANDROID` прямые потоки, вход в Google-аккаунт (`AuthDialog` + `SAPISIDHASH` для ленты подписок, истории и профиля).
- **RuTube (`RuTubeApiClient`):** топы/подборка, поиск, каналы, похожие видео, прямые HLS `.m3u8` потоки через `/api/play/options/`, вход в аккаунт RuTube через cookies (`WebViewCookieJar`).
- **Локальная библиотека (`LocalLibraryDb`, SQLite):** подписки, история с возобновлением, «Смотреть позже», история поиска — работает и без входа.
- **Резервный веб-плеер:** на случай видео с DRM/возрастным ограничением прямо в плеере есть кнопка «Веб-плеер».
- **Обновления:** подписанный release APK (`ru.forktube.app`, RSA 4096 PKCS12) с авто-инкрементом `versionCode`, публикацией в Release `latest` и отправкой в Telegram.

## Структура
- `:core` — модели, `WebViewCookieJar`, `AccountHelper`, `LocalLibraryDb`, `YouTubeInnerTubeClient`, `RuTubeApiClient`, `SponsorBlockClient`, `ForkTubeTheme`, `AdBlockEngine`, юнит-тесты.
- `:app` — `MainActivity`, `NativePlaybackService` (`PlayerHub`), `AuthDialog`, `FallbackWebPlayerDialog`, `ModeSelectorScreen`, `NativeComponents`, `PhoneNativeUi`, `TvNativeUi`.
