# NReg

Система регистрации и входа игроков для Minecraft **1.21.1** в двух вариантах:

| Вариант | Где лежит | Готовый файл |
|---|---|---|
| Paper/Spigot плагин `NReg 2.3.0` | `src/`, `pom.xml` | `jars/NReg-2.3.0.jar` |
| Серверный мод NeoForge `nreg 1.1.0` | `mod/` | `jars/nreg-neoforge-1.1.0.jar` |

Мод для NeoForge — это порт плагина: те же команды, сообщения, конфиги и файлы данных.
Мод умеет работать вместе с серверным модом **NingSite** (NeoForge) — см. раздел
[Интеграция с NingSite](#интеграция-с-ningsite-neoforge).

## Возможности

- `/register` и `/login` с хешированием паролей (PBKDF2-HMAC-SHA256, соль на каждый пароль).
- Сессия по IP (`session.*`) — автовход при совпадении IP в течение заданного времени.
- Reconnect Grace (`reconnect-grace.*`) — премиум-функция: окно переподключения без пароля.
- Whitelist по нику или UUID (`whitelist.yml`, `/nr whitelist ...`).
- Bypass-список (`bypass-auth`, `/nr bypass ...`) — вход без пароля.
- Авто-вход лицензионных игроков через Mojang API (`premium-auto-login`).
- Автовход из лаунчера через NingSite (одноразовый пропуск ник + IP).
- Смена пароля со стороны сайта NingSite.
- Защита до входа: блокировка движения, команд, чата, инвентаря, ломания/установки блоков,
  взаимодействий, урона и агры мобов; кик по таймауту (`auth-timeout`).
- Премиум-функции в `premusers.yml` (сейчас: `reconnect-grace`), управление `/nr <функция> enable|disable`.
- Цветовые коды `&` в сообщениях, как в Bukkit.

## Команды

| Команда | Описание |
|---|---|
| `/login <пароль>` (алиасы `/l`, `/log`) | Войти |
| `/register <пароль> <подтверждение>` (алиасы `/r`, `/reg`) | Зарегистрироваться |
| `/nr` или `/nreg` | Список своих премиум-функций |
| `/nr cp <текущий> <новый>` | Сменить пароль |
| `/nr grace [enable\|disable]` | Управление своим reconnect-grace |
| `/nr help` | Справка |
| `/nr reload` | Перезагрузить конфиги (админ) |
| `/nr bypass <add\|remove\|list> [ник]` | Bypass-список (админ) |
| `/nr session [on\|off\|time <ч>]` | Сессия по IP (админ) |
| `/nr grace [on\|off\|time <сек>\|access <ник> <on\|off>]` | Reconnect Grace (админ) |
| `/nr whitelist [on\|off\|add\|remove\|list] [ник]` | Whitelist (админ) |
| `/nr debug` | Диагностика, в т.ч. статус интеграции с NingSite (админ) |

## Права

- `nreg.admin` — админ-команды. В NeoForge зарегистрирован через Permission API
  (по умолчанию — оператор, уровень прав 2). В Paper — `nreg.admin` (default: op).

## Установка

### Paper/Spigot плагин

1. Скопировать `jars/NReg-2.3.0.jar` в папку `plugins/` сервера Paper 1.21.1.
2. Запустить сервер: конфиги появятся в `plugins/NReg/`.
3. Мягкая зависимость: `NingSite` (автовход из лаунчера, если плагин установлен).

### NeoForge мод (только сервер)

1. Нужен сервер **NeoForge 21.1.x для Minecraft 1.21.1** (проверено на 21.1.268).
2. Скопировать `jars/nreg-neoforge-1.1.0.jar` в папку `mods/`.
   Мод чисто серверный — клиентам его устанавливать не нужно.
3. Запустить сервер: конфиги появятся в `config/NReg/`
   (`config.yml`, `messages.yml`, `premusers.yml`, `whitelist.yml`, `AuthData.yml`).

> **Внимание:** в стандартном `whitelist.yml` стоит `enabled: true` и пустой список игроков —
> как и в оригинальном плагине. Добавьте себя из консоли сервера:
> `nr whitelist add <ник>` или выключите whitelist: `nr whitelist off`.

## Интеграция с NingSite (NeoForge)

NReg 1.1.0+ и серверный мод **NingSite** (NeoForge, `modId = ningsite`, версия 8.0.0+)
находят друг друга автоматически, если оба `.jar` лежат в `mods/` одного сервера.
Жёсткой зависимости нет: без NingSite NReg полностью работоспособен.
В `neoforge.mods.toml` мода NReg зависимость от `ningsite` объявлена как `optional`.

### Что нужно знать для интеграции

1. **Путь к AuthData.yml.** NReg хранит данные в **`config/NReg/`** (папка `NReg`, как у
   старого Paper-плагина). NingSite в `config/NingSite/config.yml` по умолчанию имеет
   `auth.file: "NReg/AuthData.yml"` — путь считается от папки `config/`, то есть указывает
   на тот же файл `config/NReg/AuthData.yml`. Менять ничего не нужно; если `auth.file`
   в NingSite изменён — укажите `NReg/AuthData.yml`. Регистр букв теперь совпадает
   (`NReg`), поэтому работает и на Linux.
   При обновлении с NReg 1.0.x (папка `config/nreg`) на Linux папка автоматически
   переносится в `config/NReg` при первом запуске.
2. **Оба мода — серверные (NeoForge).** Никаких Bukkit-плагинов и `plugins/` не требуется.
   Клиентам ничего ставить не нужно.
3. **Формат AuthData.yml общий:** `ник: { password: "base64(salt):base64(hash)", last-ip, session-until }`,
   хеш PBKDF2WithHmacSHA256. Оба мода читают/пишут один и тот же файл.
4. **IP-адрес при автовходе из лаунчера.** NingSite выдаёт одноразовый пропуск на пару
   `ник + IP` (срок 3 минуты), а NReg при входе игрока проверяет пропуск по IP, который
   видит игровое соединение. IP лаунчера и игрового подключения должны совпадать
   (не используйте разные прокси/NAT); IPv4-mapped IPv6 (`::ffff:1.2.3.4`) NingSite нормализует.
5. **Настройки в NReg:** `config/NReg/config.yml` → `launcher-autologin.enabled: true`
   (включено по умолчанию) и `premium-auto-login` / `session` / `reconnect-grace` — по желанию.
6. **Проверка:** команда `/nr debug` в консоли показывает строку
   `NingSite: подключён` (или `не установлен`).

### Контракт вызовов (для разработки/отладки)

| Кто → кого | Вызов | Назначение |
|---|---|---|
| NingSite → NReg | `org.il0veminecraft.nreg.NReg.getInstance()` → `setPasswordFor(String nick, String newPassword)` | Смена пароля из ЛК/сайта; обновляет `AuthData.yml` и память, возвращает `boolean` |
| NingSite → NReg | `hasAccountFor(String nick)` | Проверка наличия игрового аккаунта |
| NReg → NingSite | `org.il0veminecraft.ningSite.NingSite.get()` → `consumeGameGrant(String nick, String ip)` | Забрать одноразовый пропуск автовхода при `PlayerLoggedInEvent` |
| NReg → NingSite | `refreshAuthCache()` | Попросить сайт перечитать `AuthData.yml` после регистрации/смены пароля |

- Пакет класса NingSite — `org.il0veminecraft.ningSite` (буква `S` заглавная), это важно для рефлексии.
- Вызовы идут через рефлексию в `SiteBridge` (NReg) и в `NingSite.applyGamePassword` (NingSite);
  при отсутствии соседнего мода методы возвращают `false`/ничего не делают.
- После смены пароля из игры (`/nr cp`, `/register`) NReg сам вызывает `refreshAuthCache()`,
  чтобы кеш NingSite не отдавал старый пароль.
- Если NReg не установлен, NingSite продолжает работать сам и пишет `AuthData.yml` напрямую.

## Отличия NeoForge-версии от плагина

- Интеграция с NingSite реализована через рефлексию к его классу
  `org.il0veminecraft.ningSite.NingSite` (а не через Bukkit `PluginManager`).
- Проверка лицензии через Mojang API выполняется асинхронно и не блокирует поток сервера.
  Если результат ещё не в кеше, игрок сначала получает обычное предложение войти, а после
  успешной проверки автоматически аутентифицируется.
- Whitelist проверяется в момент входа игрока: не прошедший проверку сразу отключается
  с сообщением `whitelist-kick`.
- Блокировка движения реализована возвратом игрока на точку входа при попытке сменить блок.

## Совместимость конфигов

Формат YAML-файлов (`config.yml`, `messages.yml`, `premusers.yml`, `whitelist.yml`,
`AuthData.yml`) совпадает с плагином — файлы можно переносить между `plugins/NReg/`
и `config/NReg/`. Хеши паролей (PBKDF2-HMAC-SHA256) одинаковые.

## Сборка

Требуется JDK 21.

Плагин (Maven):

```bash
mvn package
# результат: target/NReg-2.3.0.jar
```

Мод (Gradle + ModDevGradle, исходники в `mod/`):

```bash
cd mod
./gradlew build        # Windows: gradlew.bat build
# результат: mod/build/libs/nreg-neoforge-1.1.0.jar
```

Запуск тестового сервера мода: `gradlew runServer` (папка `mod/run/`).

## Структура репозитория

```
.
├── pom.xml                  Maven-проект плагина
├── src/                     исходники плагина (Paper 1.21.1)
├── mod/                     Gradle-проект мода (NeoForge 1.21.1)
│   ├── build.gradle
│   └── src/main/java/org/il0veminecraft/nreg/
│       ├── NReg.java            точка входа мода, конфиги, сообщения
│       ├── AuthManager.java     аккаунты, сессии, grace, premium, таймауты
│       ├── CommandHandler.java  команды и tab-completion (Brigadier)
│       ├── PlayerListener.java  события NeoForge, ограничения и защита
│       ├── PremiumManager.java  premusers.yml
│       ├── WhitelistManager.java whitelist.yml
│       ├── SiteBridge.java      интеграция с модом NingSite (рефлексия)
│       ├── Perms.java           права через Permission API
│       ├── Text.java            цвета & -> Component
│       └── Yaml.java / YamlConfig.java / PasswordUtil.java
└── jars/
    ├── NReg-2.3.0.jar
    └── nreg-neoforge-1.1.0.jar
```

## Лицензия

MIT (см. `LICENSE`).
