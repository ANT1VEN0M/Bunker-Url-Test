# Подпись релизов Bunker URL Test

Release APK подписывается в GitHub Actions. Keystore и пароли не должны храниться в Git или исходном коде.

## Настройка GitHub Actions

В настройках репозитория открой **Settings → Secrets and variables → Actions** и добавь repository secrets:

- `ANDROID_KEYSTORE_BASE64` — содержимое файла keystore в Base64 одной строкой.
- `ANDROID_KEYSTORE_PASSWORD` — пароль keystore.
- `ANDROID_KEY_ALIAS` — alias ключа (для текущего keystore: `bunker`).
- `ANDROID_KEY_PASSWORD` — пароль ключа.

Base64 можно получить локально, не отправляя файл в чат:

**Linux / Termux**
```bash
base64 app/bunker-release.jks | tr -d '\n'
```

**PowerShell**
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("app/bunker-release.jks"))
```

Вставь результат только в secret `ANDROID_KEYSTORE_BASE64`. Не публикуй Base64, keystore или пароли в Issues, Pull Requests и сообщениях.

После настройки запусти workflow вручную или выпусти новую версию. Если хотя бы один secret отсутствует, workflow остановится до сборки и не опубликует неподписанный APK.

## Важно о совместимости и раскрытии ключа

Ранее keystore и пароль находились в публичной истории репозитория. Удаление файла из текущей версии не удаляет его из Git history и не делает старый ключ снова секретным. Считай этот ключ раскрытым.

Текущая конфигурация принимает тот же keystore и те же учётные данные, чтобы не менять сертификат подписи автоматически и не ломать обновление уже установленных копий. Это временная мера совместимости, а не устранение компрометации.

Перед ротацией ключа нужен отдельный план миграции: новая подпись без корректной цепочки ротации может сделать APK несовместимым с установленной версией. Не создавай новый keystore вместо старого без проверки стратегии обновления.
