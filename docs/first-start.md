# «За ширмой» · Первый запуск с нуля

После установки откройте [http://127.0.0.1:8080](http://127.0.0.1:8080) в браузере на том же компьютере. Журнал сразу откроется под пользователем **session-manager**. Для локальной игры не нужны почта, регистрация и файл `.env`.

1. Выберите систему — [Windows](#windows) или [Linux](#linux).
2. После установки перейдите к [запуску](#start). Можно начать без ИИ.
3. [Проверьте журнал](#check) и создайте первую кампанию.

Понадобятся интернет для первой сборки, место для контейнеров и современный браузер. Docker сам установит внутри контейнеров Java, Node.js, базы данных и остальные зависимости. Отдельно устанавливать их на компьютер не нужно.

> Все, кто откроет локальный журнал, работают под одной учётной записью. Для публикации используйте [режим с авторизацией](../README.md#хостинг-и-вход-по-почте).

<a id="windows"></a>
## Windows

Используйте поддерживаемую версию Windows 10 или 11 с включённой аппаратной виртуализацией. В диспетчере задач откройте «Производительность → ЦП» и проверьте строку «Виртуализация». Если она отключена, включите Intel VT-x или AMD-V в BIOS/UEFI по инструкции производителя компьютера.

### 1. Установите WSL 2

Если WSL уже установлен, переходите к обновлению. Иначе запустите PowerShell **от имени администратора**, выполните команду и перезагрузите компьютер.

```powershell
wsl --install
```

Если после перезагрузки откроется Ubuntu, задайте имя и пароль Linux по подсказкам. При вводе пароля символы не отображаются. Затем вернитесь в PowerShell.

```powershell
wsl --update
wsl --version
```

Для Docker Desktop нужна версия WSL 2.1.5 или новее. При проблемах с установкой см. [инструкцию Microsoft](https://learn.microsoft.com/ru-ru/windows/wsl/install).

### 2. Установите Docker Desktop и Git

1. Скачайте [Docker Desktop для Windows](https://docs.docker.com/desktop/setup/install/windows-install/). При установке выберите WSL 2, если появится выбор. Запустите Docker Desktop из меню «Пуск» и дождитесь запуска движка. Проект использует Linux-контейнеры.
2. Установите [Git для Windows](https://git-scm.com/install/windows) с настройками по умолчанию.
3. Откройте новое обычное окно PowerShell. Все дальнейшие команды для Windows выполняйте в нём.

```powershell
git --version
docker version
docker compose version
docker info --format '{{.OSType}}'
```

Команда `docker version` должна показать разделы Client и Server, последняя команда — `linux`. Если видите `windows`, в меню Docker Desktop выберите **Switch to Linux containers**.

### 3. Скачайте проект

```powershell
Set-Location $HOME
git clone https://github.com/SiberianFoboZ/session-helper-dnd-master.git
Set-Location session-helper-dnd-master
```

Переходите к [запуску](#start). Если проект уже скачан, откройте его папку в PowerShell и пропустите клонирование.

<a id="linux"></a>
## Linux

Команды рассчитаны на Bash, доступ к `sudo` и систему с systemd. Узнать дистрибутив можно командой `cat /etc/os-release`. Если Git, Docker Engine и плагин Compose уже установлены, переходите к [проверке Docker](#linux-check).

### 1. Установите Git и Docker Engine

Выберите **один** блок для своего дистрибутива. Команды предназначены для чистой системы. Если уже есть Docker, Podman или containerd, сначала проверьте раздел о конфликтующих пакетах в инструкции Docker для вашего дистрибутива.

#### Ubuntu или Debian

Пример для официальных выпусков [Ubuntu](https://docs.docker.com/engine/install/ubuntu/) и [Debian](https://docs.docker.com/engine/install/debian/). Скопируйте блок целиком, включая строку `EOF` без отступов. При запросе подтверждения установки согласитесь.

```bash
sudo apt update
sudo apt install git ca-certificates curl
sudo install -d -m 0755 /etc/apt/keyrings
. /etc/os-release
sudo curl -fsSL "https://download.docker.com/linux/$ID/gpg" -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
sudo tee /etc/apt/sources.list.d/docker.sources >/dev/null <<EOF
Types: deb
URIs: https://download.docker.com/linux/$ID
Suites: ${UBUNTU_CODENAME:-$VERSION_CODENAME}
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF
sudo apt update
sudo apt install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

#### Fedora

Для современных выпусков [Fedora с DNF 5](https://docs.docker.com/engine/install/fedora/) выполните

```bash
sudo dnf install git dnf5-plugins
sudo dnf config-manager addrepo --from-repofile https://download.docker.com/linux/fedora/docker-ce.repo
sudo dnf install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

Для других дистрибутивов выберите [инструкцию Docker Engine](https://docs.docker.com/engine/install/) и установите Git, Docker Engine, Buildx и плагин Docker Compose.

<a id="linux-check"></a>
### 2. Запустите и проверьте Docker

```bash
sudo systemctl enable --now docker
git --version
sudo docker version
sudo docker compose version
```

Должны появиться версии клиента и сервера Docker, а также Compose. Если Docker уже настроен для вашего пользователя, выполняйте команды Docker без `sudo`.

### 3. Скачайте проект

```bash
cd "$HOME"
git clone https://github.com/SiberianFoboZ/session-helper-dnd-master.git
cd session-helper-dnd-master
```

Если проект уже скачан, перейдите в его каталог. Для команд Git права администратора не нужны.

<a id="start"></a>
## Запуск на обеих системах

Выполняйте команды из папки, где рядом лежат `compose.yaml` и `compose.override.yaml`. Понадобятся Compose 2.17 или новее и BuildKit. **На Linux добавляйте `sudo` перед каждой командой `docker`**, если оно требовалось при проверке. Например, `sudo docker compose ps`.

| Режим | Что доступно |
|---|---|
| Облегчённый | Кампании, персонажи, подготовка и проведение боя, справочник SRD, история, импорт PDF и распознавание сканов. Ollama не запускается. |
| Полный | Всё перечисленное плюс функции моделей, включая перевод и семантический поиск. При первом запуске Ollama скачает около 5 ГБ моделей дополнительно к образам Docker. |

Выберите один вариант. Для первой игры на компьютере с ограниченной памятью начните с облегчённого.

**Облегчённый запуск с нуля**

```sh
docker compose up -d --build --wait web session catalog history postgres catalog-db history-db redis kafka
```

**Полный запуск или добавление Ollama позже**

```sh
docker compose up -d --build --wait
```

Если Ollama уже запущена и вы хотите освободить память, выполните `docker compose stop ollama`. Выбор отдельных сервисов сам по себе не останавливает уже работающие контейнеры.

Первая сборка может занять несколько минут. Docker скачает образы, соберёт сервисы и подготовит базы. Дождитесь возврата приглашения терминала без ошибок. В полном режиме модели загружаются в фоне. Их готовность видна в меню «Модели Ollama». Журнал работает и во время загрузки.

<a id="check"></a>
## Как проверить, что всё работает

1. Выполните `docker compose ps`. При чистом запуске ожидается 9 работающих контейнеров без Ollama или 10 с ней. У сервисов с проверкой готовности появится `healthy`. У остальных достаточно статуса `Up`.
2. Откройте [журнал мастера](http://127.0.0.1:8080). Должна появиться надпись **Локально · session-manager**. Пустой список кампаний при первом запуске нормален.
3. Нажмите **Создать кампанию**, введите название и нажмите **Создать**. Выберите **Новая сессия**, задайте название и создайте её.
4. Запишите текст первой сцены, дождитесь отметки **Сохранено** и обновите страницу. Если текст остался, журнал сохраняет данные.

## Как остановить и открыть снова

После запуска можно закрыть терминал. Данные остаются в томах Docker. Для остановки выполните в папке проекта

```sh
docker compose stop
```

В следующий раз запустите Docker Desktop на Windows или убедитесь, что Docker Engine работает на Linux. Откройте терминал в папке проекта и запустите ранее созданные контейнеры

```sh
docker compose start
```

Если ранее отключали Ollama вручную, `start` запустит и её. Чтобы оставить её выключенной, повторите команду облегчённого запуска. После изменения исходного кода повторите выбранную команду с `--build`.

> **Не выполняйте `docker compose down -v` для обычной остановки.** Ключ `-v` удаляет тома проекта вместе с кампаниями и другими сохранёнными данными.

## Если что-то пошло не так

| Симптом | Что сделать |
|---|---|
| `git` или `docker` не найдены | После установки откройте новое окно терминала и повторите проверку версий. |
| `Cannot connect to the Docker daemon` | На Windows запустите Docker Desktop. На Linux выполните `sudo systemctl start docker`. |
| `permission denied` при доступе к Docker на Linux | Повторите команду Docker с `sudo`. |
| `no configuration file provided` | Перейдите в папку проекта, содержащую оба файла Compose. |
| Появилась форма входа | Проверьте наличие `compose.override.yaml`. Повторите команду запуска без `-f compose.yaml`, чтобы включить локальный режим. |
| Порт 8080 занят | В корне проекта создайте текстовый файл `.env` без расширения `.txt` или откройте существующий. Задайте отдельной строкой `WEB_PORT=18090`, повторите выбранную команду запуска и откройте [http://127.0.0.1:18090](http://127.0.0.1:18090). |
| `additional_contexts` не поддерживается | Обновите Docker Desktop или плагин Compose и проверьте `docker compose version`. |
| Сборка остановилась или страница не открывается | Выполните `docker compose ps -a` и `docker compose logs --tail=100 web session catalog history`. При нехватке памяти попробуйте облегчённый запуск. |

Если нужна помощь, сохраните текст первой ошибки и название сервиса. Не публикуйте содержимое `.env`, коды входа и пароли.
