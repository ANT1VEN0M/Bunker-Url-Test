# Ротация ключа подписи Bunker URL Test

Статус на момент написания: релизный ключ (`app/bunker-release.jks`) и его
пароли лежат в репозитории и в git-истории, поэтому ключ нужно считать
скомпрометированным. Удаление файла из последнего коммита ключ не отзывает —
нужна перевыпуск подписи новым ключом.

## Что сделать владельцу (по порядку)

1. Создать новый ключ локально (не в репозитории):
   `keytool -genkeypair -v -keystore bunker-release-NEW.jks -alias bunker-url-test -keyalg RSA -keysize 2048 -validity 10000`
2. Добавить в GitHub Secrets репозитория (Settings → Secrets and variables → Actions):
   `BUNKER_URL_TEST_KEYSTORE_BASE64` (base64 от нового .jks),
   `BUNKER_URL_TEST_STORE_PASSWORD`, `BUNKER_URL_TEST_KEY_ALIAS`, `BUNKER_URL_TEST_KEY_PASSWORD`.
3. Перевести `app/build.gradle.kts` на чтение из окружения по образцу
   Bunker-Clipboard-Android (`System.getenv(...)` + проверка `signingReady`),
   убрать литеральные пароли.
4. В `.github/workflows/build.yml` заменить шаг «Verify release signing keystore»
   на декодирование секрета во временный файл и передачу пути через env
   (образец: `android-pr-check.yml` в BunkerParser).
5. Удалить старый `app/bunker-release.jks` из репозитория (`git rm`), убедиться,
   что `.gitignore` его покрывает.
6. Выпустить новый релиз новым ключом и предупредить пользователей:
   обновиться поверх старой версии не получится (другая подпись) — понадобится
   удалить приложение и установить заново.

До шагов 2–4 не удаляйте текущий ключ из репозитория: на нём собирается
текущий релизный CI, внезапное удаление сломает выпуск.
