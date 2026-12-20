# Контракты взаимодействия

## Вход и доступ к кампаниям

В профиле Spring `local` без `production` сервер подставляет постоянный аккаунт `session-manager`. GET /auth/me возвращает `account` и `local: true`. Cookie не требуется. POST /auth/code, /auth/verify и /auth/logout отключены и возвращают 404. Проверка владельца кампании остаётся обязательной. Ниже описан режим с авторизацией.

Вызовы `/api/v1/auth` не требуют ключа повтора или версии. Браузер должен сохранять cookie между запросом кода и подтверждением. Вход действует до выхода, перезапуска Session или 12 часов бездействия.

| Метод и путь | Данные и ответ |
|---|---|
| POST /auth/code | JSON с полями email и login. Отправка кода возвращает 200, превышение лимита 429, недоступная почта 503 |
| POST /auth/verify | Поле code содержит строку из шести цифр. Успешное подтверждение создаёт аккаунт при первом входе и возвращает id, email, login. Неверный или истёкший код даёт 401, несовпадение логина после подтверждения почты даёт 409 |
| GET /auth/me | Объект с полем account или пустой объект до входа |
| POST /auth/logout | Завершает текущий сеанс |
| GET /auth/scope | Список UUID кампаний текущего пользователя для фильтрации History |

Доступ к данным без входа возвращает 401. Обращение по ID чужой кампании или игры возвращает 404. Владелец определяется по сеансу, в том числе для импорта книг и архивов. Ключи повторов операций Session разделены по аккаунтам. При запросе истории фильтр владельца применяется до пагинации.

## Общие правила HTTP

Публичный префикс `/api/v1`, JSON UTF-8. В таблицах {id} обозначает UUID. Даты передавать как ISO 8601 с часовым поясом, ответы в UTC. Интервал времени [from, to) включает начало и исключает конец. Дни в фильтре клиент переводит из местного времени мастера в UTC.

GET возвращает 200. Списки принимают limit (по умолчанию 30, максимум 100) и непрозрачный cursor по последней паре ключей сортировки. Ответ содержит items и nextCursor, равный null в конце. При изменении фильтров начать с первой страницы. Для хронологии вместо cursor использовать seq.

Для всех изменений передавать `Idempotency-Key` с новым UUID на действие. При изменении существующей сущности передавать `If-Match: "9"`, где 9 — текущая version ресурса. Для подресурсов сессии использовать версию игры. Чтение сущности и успешная запись возвращают ETag с версией в кавычках. Создание возвращает 201, Location и объект с id, version. Прочие изменения возвращают 200 и компактный результат с id, version, применимыми status, revision, seq, noteId или deleted. Для точного повтора воспроизводить исходный код ответа и заголовки. Повторно запрашивать изменённые данные через GET.

| Код | Пример code | Действие |
|---|---|---|
| 400 | INVALID_JSON | Проверить синтаксис и параметры |
| 404 | NOT_FOUND | Уточнить идентификатор |
| 409 | ACTIVE_EXISTS, INVALID_STATE, KEY_REUSED, CARD_CHANGED, CARD_ARCHIVED, DUPLICATE_PIN | Показать причину, для ACTIVE_EXISTS вернуть activeSessionId |
| 412 | VERSION_MISMATCH | Перечитать сущность и согласовать изменения |
| 413 | PLAN_TOO_LARGE | Уменьшить объём плана |
| 422 | VALIDATION_FAILED, UNKNOWN_PAGE, CONFIRM_REQUIRED | Подсветить поле или запросить подтверждение |
| 428 | PRECONDITION_REQUIRED | Добавить недостающий If-Match |
| 503 | DEPENDENCY_UNAVAILABLE | Сохранить ввод, предложить повторить действие |

Пример ошибки

```json
{
  "code": "VALIDATION_FAILED",
  "message": "Проверьте характеристики монстра",
  "fields": [{"path": "details.stats.str", "message": "Введите целое число от 1 до 30"}],
  "requestId": "f3ac56aa-786c-4ff7-91cc-d7fab7d90acb"
}
```

[Контракты правил SRD и ссылок](srd.md#данные-и-api) расширяют Catalog и Session.

## Catalog

| Метод и путь | Вход и результат |
|---|---|
| GET /cards | q, type, tag, archived (по умолчанию false). Сортировка по lower(name), id. В списке id, name, type, краткое описание, tags, revision, version, archived |
| POST /cards | type, name, description, tags, details, customFields. Начальные version и revision равны 1. Для копии использовать содержимое исходной карточки с новым названием |
| GET /cards/{id} | Содержимое текущей версии, id, revision, version, archived |
| GET /cards/{id}/revisions/{revision} | Неизменяемая копия с id и revision, без изменяемых административных полей |
| PUT /cards/{id} | Полная форма с тем же type. Добавить редакцию. Архивную карточку сначала восстановить |
| PATCH /cards/{id} | Поле archived типа boolean |

Дискриминатор type определяет объект details. Общая форма и примеры всех типов приведены в [готовой игре](../examples/session.json) в plan.cards. В запросе создания исключить id и revision. Все перечисленные ниже поля обязательны, кроме колонки дополнений.

| type | Поля details | Дополнения |
|---|---|---|
| MONSTER | size, creatureType, cr, ac, hp, speed, stats со str/dex/con/int/wis/cha, actions | alignment, source, hitDice, resistances, immunities, vulnerabilities, skills, saves, senses, languages, traits, bonusActions, reactions, legendaryActions |
| ITEM | category, rarity, attunement, effects | attunementRequirement, weightLb, price, properties, charges с max и recovery |
| SPELL | level, school, castingTime, range, components, duration, concentration, ritual | — |
| ABILITY | activation | source, limits, recovery |

actions, traits, bonusActions, reactions, legendaryActions, effects — массивы объектов name и text. Для SPELL и ABILITY эффект задаётся непустым description. customFields — массив объектов label, type (TEXT, NUMBER, BOOLEAN), value. Все поля и ограничения проверяются по [F02–F05](product.md). Неизвестные ключи встроенных полей отклонять.

## Session

**Текущий рабочий экран.** GET /sessions/{id}/plan возвращает schemaVersion 2 и plan с массивом cards, который содержит неизменяемые копии. В PUT передаются pages и globalPins без cards. Для закрепления и обновления используются POST из таблицы ниже. Повторное закрепление на другой странице использует имеющуюся редакцию. Для чтения быстрых ссылок дополнительные запросы в Catalog не нужны.

GET /sessions/{id}/journal?compact=true показывает актуальный текст в позиции NOTE_ADDED, скрывает отдельные NOTE_EDITED и возвращает latestSeq. Для открытого журнала поддержаны pageId и beforeSeq, размер порции до 100 записей. Без compact возвращаются все события. Команда EDIT_NOTE принимает noteId и text, а привязку к странице сервер берёт из исходной записи. Одинаковый текст не создаёт новую редакцию. GET /sessions/{id}/notes/{noteId}/revisions возвращает items в порядке seq и nextCursor для следующей порции. Отдельный список /notes и параметр afterSeq остаются в целевом контракте.

| Метод и путь | Вход и результат |
|---|---|
| GET /campaigns | Список по name, id |
| POST /campaigns, PUT /campaigns/{id} | name, description |
| GET /campaigns/{id} | Данные, id, version |
| GET /sessions | campaignId и status необязательны. Сводки с прогрессом. Для FINISHED порядок по finishedAt и id убывающий |
| POST /sessions | campaignId, title, goal?, plannedAt?. Создать с первой страницей, вернуть также firstPageId |
| GET /sessions/{id} | Метаданные, campaign, version, status и progress. Без плана и журнала |
| PATCH /sessions/{id} | title, goal, plannedAt в черновике, пропущенные поля не менять |
| DELETE /sessions/{id} | Удалить черновик и его план |
| GET /sessions/{id}/plan | schemaVersion и plan со всеми копиями, доступно в любом состоянии |
| PUT /sessions/{id}/plan | pages и globalPins. В массивах pins только уже закреплённые ID. Удаление последней ссылки удаляет копию. Для удаления страниц с входящими ссылками передать confirmedPageRemovals с их ID |
| POST /sessions/{id}/pins | cardId, revision, pageId (null для всей игры). Добавить в конец выбранного списка |
| POST /sessions/{id}/pins/{cardId}/refresh | revision актуальной карточки. Обновить копию во всех областях |
| POST /sessions/{id}/commands | Одна команда из таблицы ниже |
| GET /sessions/{id}/journal | pageId?, afterSeq?, beforeSeq?, limit?. Границы исключаются, одновременно задать обе нельзя. По умолчанию последние записи. Ответ items по возрастанию seq, hasEarlier, hasLater, lastSeq |
| GET /sessions/{id}/notes | pageId?, limit?, cursor?. Последние редакции по createdSeq убыванию с id, pageId, text, createdSeq, latestSeq |
| GET /sessions/{id}/notes/{noteId}/revisions | Все редакции по seq, постранично |

При чтении согласованного экрана сверять ETag ответов. Если параллельная запись изменила версию, перечитать изменяемые части. После старта план не меняется. В журнале отобразить заметку по createdSeq, последнюю редакцию взять из notes, при необходимости дочитать по страницам. Сырые события правок доступны в хронологии.

### Команды сессии

Тело содержит type и указанные поля верхнего уровня. Для непереданных необязательных подтверждений считать значение false.

| type | Параметры | Событие |
|---|---|---|
| START | Только из DRAFT | STARTED |
| NAVIGATE | mode = NEXT, PREVIOUS, BACK или GOTO. Для GOTO обязателен pageId | NAVIGATED с целевой страницей и mode |
| SET_PAGE_STATUS | pageId, status, confirmOpenItems? | PAGE_STATUS |
| SET_ITEM | pageId, itemId, checked | ITEM_CHANGED |
| ADD_NOTE | pageId либо null, text | NOTE_ADDED с выданным noteId |
| EDIT_NOTE | noteId, text | NOTE_EDITED с прежней привязкой |
| FINISH | summary, confirmed = true | FINISHED |

Все команды после START разрешены только в ACTIVE. Для невозможного перехода вернуть 422. Для изменения отметки без смены значения вернуть текущую версию. Правила переходов описаны в [модели данных](data.md).

Пример добавления заметки из демонстрационной игры. После создания (1), сохранения структуры (2) и четырёх закреплений (6) мастер начал игру (7), завершил первую сцену (8) и перешёл на маяк (9).

```http
POST /api/v1/sessions/00000000-0000-4000-8000-000000000001/commands HTTP/1.1
Content-Type: application/json
Idempotency-Key: 96954688-cf2f-45a2-ac16-99640e2894db
If-Match: "9"

{
  "type": "ADD_NOTE",
  "pageId": "00000000-0000-4000-8000-000000000012",
  "text": "Группа зажгла фонарь."
}
```

```json
{
  "id": "00000000-0000-4000-8000-000000000001",
  "version": 10,
  "status": "ACTIVE",
  "seq": 4,
  "noteId": "00000000-0000-4000-8000-000000000050"
}
```

## History и внутренние чтения

- GET /history принимает campaignId, from, to, q, cursor, limit. Возвращает sessionId, campaignId, campaignName, title, startedAt, finishedAt, summary, doneCount, skippedCount, pageCount. Порядок по finishedAt DESC и sessionId DESC.
- GET /history/{id} возвращает сводку индекса или 404 при отсутствии в индексе. Для деталей клиент обращается к GET /sessions/{id}, /plan и /journal, включая случай задержки индекса. При недоступном поиске доступен список через GET /sessions?status=FINISHED.
- Только внутри сети Session предоставляет GET /internal/v1/finished?cursor=… и GET /internal/v1/finished/{id}. Первый возвращает страницы ID и версий завершённых игр, второй — сводку для индекса с sourceVersion и массивом noteTexts. Для длинных журналов читать noteTexts порциями по nextCursor до конца, публиковать полную сводку в индексе атомарно. При несовпадении версии сообщения и исходной сводки регистрировать ошибку.

## Kafka

Топик `session.finished.v1`, ключ — строка sessionId. Ровно один логический факт завершения на игру, доставка с возможными повторами. Событие примера

```json
{
  "eventId": "0dfa02b8-8443-4dbe-8824-baf485f5b8a8",
  "type": "SessionFinished",
  "schemaVersion": 1,
  "occurredAt": "2026-12-19T12:25:00Z",
  "sessionId": "00000000-0000-4000-8000-000000000001",
  "sourceVersion": 14
}
```

Все поля обязательны. sourceVersion равен версии после FINISH. eventId сохраняется при повторной отправке. Допускается добавлять необязательные поля. Ломающие изменения требуют новой версии топика и схемы. В DLQ сохранять исходное сообщение, код ошибки и координаты исходной записи.
