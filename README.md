# ForkTube

YouTube-клиент на Kotlin для **Android (телефон)** и **Android TV** с общей логикой в `:core`.

## Структура проекта
- `:core` — общий модуль: `AdBlockEngine` (фильтр рекламных хостов/путей + косметический CSS + автопропуск рекламы + хук фонового воспроизведения), `SponsorBlockClient`, `SettingsStore`, `AccountHelper`, `ForkTubeTheme`.
- `:app-phone` (`ru.forktube.phone`) — мобильная версия:
  - вход в аккаунт Google / YouTube (локальное хранение cookies);
  - AdBlock + SponsorBlock;
  - фоновое воспроизведение (`BackgroundPlaybackService` + `MediaSessionCompat` + уведомление + `BackgroundAwareWebView`);
  - режим «Картинка в картинке» (PiP).
- `:app-tv` (`ru.forktube.tv`) — версия для Android TV:
  - Leanback манифест, баннер, горизонтальный режим, `youtube.com/tv` (поддержка D-pad и входа через TV-код);
  - AdBlock + SponsorBlock;
  - меню настроек по кнопкам пульта `MENU` / `INFO` / `SETTINGS` или по иконке щита в углу.

## Сборка
Сборка APK выполняется в GitHub Actions (`.github/workflows/build.yml`). Артефакты:
- `fork-tube-phone-debug`
- `fork-tube-tv-debug`
