# CORTEX AI — голосовой ассистент для Android

Приложение в папке `cortex-ai/` (Kotlin, без AndroidX, офлайн-распознавание речи Vosk).
APK собирается на GitHub: файл `.github/workflows/cortex-app.yml` запускается сам при каждом `git push`
(и вручную: вкладка Actions → «CORTEX app» → Run workflow).

Готовый APK появляется в **Releases → «CORTEX AI — сборка N»** (файл `CORTEX-AI.apk`).
Если сборка упала: Actions → нужный запуск → Summary — там короткий список ошибок, его можно скопировать.

Подпись постоянная (`cortex-ai/app/cortex.keystore`), поэтому новые сборки ставятся поверх старой с сохранением настроек.

Первый запуск: Настройки → Разрешения (мастер), Настройки → Голос → «Скачать модель», Настройки → ИИ → ключ.

Шрифт JetBrains Mono (res/font/jbmono.ttf) — SIL Open Font License 1.1, https://github.com/JetBrains/JetBrainsMono
