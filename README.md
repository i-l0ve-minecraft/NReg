# NReg

Система регистрации и входа игроков для Minecraft **1.21.1** в двух вариантах:

| Вариант | Где лежит | Готовый файл |
|---|---|---|
| Paper/Spigot плагин `NReg 2.3.0` | `src/`, `pom.xml` | `jars/NReg-2.3.0.jar` |
| Серверный мод NeoForge `nreg 1.0.0` | `mod/` | `jars/nreg-neoforge-1.0.0.jar` |

Мод для NeoForge — это порт плагина: те же команды, сообщения, конфиги и файлы данных.

## Возможности

- `/register` и `/login` с хешированием паролей (PBKDF2-HMAC-SHA256, соль на каждый пароль).
- Сессия по IP (`session.*`) — автовход при совпадении IP в течение заданного времени.
- Reconnect Grace (`reconnect-grace.*`) — премиум-функция: окно переподключения без пароля.
- Whitelist по нику или UUID (`whitelist.yml`, `/nr whitelist ...`).
- Bypass-список (`bypass-auth`, `/nr bypass ...`) — вход без пароля.
- Авто-вход лицензионных игроков через Mojang API (`premium-auto-login`).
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
| `/nr debug` | Диагностика (админ) |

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
2. Скопировать `jars/nreg-neoforge-1.0.0.jar` в папку `mods/`.
   Мод чисто серверный — клиентам его устанавливать не нужно.
3. Запустить сервер: конфиги появятся в `config/nreg/`
   (`config.yml`, `messages.yml`, `premusers.yml`, `whitelist.yml`).

> **Внимание:** в стандартном `whitelist.yml` стоит `enabled: true` и пустой список игроков —
> как и в оригинальном плагине. Добавьте себя из консоли сервера:
> `nr whitelist add <ник>` или выключите whitelist: `nr whitelist off`.

## Отличия NeoForge-версии от плагина

- `SiteBridge` (интеграция с плагином NingSite) в NeoForge недоступен: Bukkit-плагинов нет,
  поэтому автовход из лаунчера по одноразовому пропуску не срабатывает (остальные способы
  автовхода работают).
- Проверка лицензии через Mojang API выполняется асинхронно и не блокирует поток сервера.
  Если результат ещё не в кеше, игрок сначала получает обычное предложение войти, а после
  успешной проверки автоматически аутентифицируется.
- Whitelist проверяется в момент входа игрока: не прошедший проверку сразу отключается
  с сообщением `whitelist-kick`.
- Блокировка движения реализована возвратом игрока на точку входа при попытке сменить блок.

## Совместимость конфигов

Формат YAML-файлов (`config.yml`, `messages.yml`, `premusers.yml`, `whitelist.yml`,
`AuthData.yml`) совпадает с плагином — файлы можно переносить между `plugins/NReg/`
и `config/nreg/`. Хеши паролей (PBKDF2-HMAC-SHA256) одинаковые.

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
# результат: mod/build/libs/nreg-neoforge-1.0.0.jar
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
│       ├── Perms.java           права через Permission API
│       ├── Text.java            цвета & -> Component
│       └── Yaml.java / YamlConfig.java / PasswordUtil.java
└── jars/
    ├── NReg-2.3.0.jar
    └── nreg-neoforge-1.0.0.jar
```

## Лицензия

MIT (см. `LICENSE`).
