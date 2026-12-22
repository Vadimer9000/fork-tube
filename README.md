# ForkTube

Единый Android-клиент (один APK для **телефона** и **Android TV**) на Kotlin + Jetpack Compose с поддержкой **YouTube** и **RuTube**.

## Возможности
- **Один APK для двух форматов:** при первом запуске выбирается режим интерфейса (**Телефон** / **Android TV**) и платформа (**YouTube** / **RuTube**). Переключать интерфейс и платформу можно в любой момент в настройках.
- **YouTube:** `m.youtube.com` (телефон) и `youtube.com/tv` (ТВ с нативной навигацией пультом и входом через TV-код), AdBlock, SponsorBlock (спонсор, самореклама, интро, аутро, интерактивные вставки), вход в Google-аккаунт.
- **RuTube:** главная лента, Shorts, поиск, подписки, «Моё» / история, каналы, плейлисты, вход в аккаунт, AdBlock (рекламные домены/пути + автопропуск) и пространственная **D-pad навигация** для пульта в ТВ-режиме.
- **Телефон:** нижняя панель (`Главная`, `Shorts`, `Поиск`, `Подписки`, `Меню`), быстрая строка поиска, фоновое воспроизведение (`BackgroundPlaybackService` + `MediaSessionCompat` + wake lock), режим «Картинка в картинке» (PiP), скорость `0.75×–2×`.
- **Android TV:** Leanback манифест и баннер `320×180`, боковая панель настроек с чётким D-pad фокусом по кнопкам `MENU` / `INFO` / `SETTINGS` (или индикатору в правом верхнем углу), медиа-кнопки пульта (`Play/Pause`, `Rewind`, `Fast Forward`), управление плеером (`±10с`, полный экран, скорость).

## Структура проекта
- `:core` — `PlatformRoutes`, `SettingsStore`, `AdBlockEngine`, `SponsorBlockClient`, `AccountHelper`, `ForkTubeTheme`, юнит-тесты.
- `:app` (`ru.forktube.app`) — единое приложение с `ModeSelectorScreen`, `PhoneUi`, `TvUi`, `MainActivity`, `BackgroundPlaybackService`.

## Сборка
Сборка выполняется в GitHub Actions (`.github/workflows/build.yml`). Артефакт: `fork-tube-debug`.
