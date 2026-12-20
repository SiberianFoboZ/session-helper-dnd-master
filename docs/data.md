# Модель данных

**Реализация рабочего экрана.** В [миграции V2](../session-service/src/main/resources/db/migration/V2__workspace.sql) снимки закреплений хранятся в session_card с ключом (session_id, card_id). Поля globalPins, pins и links входят в game_session.plan. При чтении старых планов отсутствующие массивы считаются пустыми. GET плана объединяет структуру и копии в рамках одного снимка БД. Изменение прогресса и запись заметки обходятся без загрузки тел карточек. При сохранении структуры проверяются связи и размер плана с копиями. Для изменений заметок используется индекс по session_id, noteId в payload и seq в journal_entry. Состояние игры хранится в game_session.progress. Отдельные таблицы plan, run_state, note и note_revision ниже описывают целевой проект.

Идентификаторы — UUID, время — timestamptz в UTC, версии и номера журнала — bigint. Начальная версия сущности 1. Значения перечислений проверять ограничениями CHECK. Имена JSON в API записываются в camelCase, столбцы SQL в snake_case. Внешние ключи действуют в пределах одной базы.

[Дополнительные таблицы SRD и снимки ссылок](srd.md#данные-и-api) принадлежат Catalog и Session.

## catalog_db

| Таблица | Ключи и поля |
|---|---|
| card | id PK, type, current_revision, archived_at, version, created_at, updated_at |
| card_revision | (card_id, revision) PK, name, description, tags text[], details jsonb, custom_fields jsonb, created_at |

card.type принимает MONSTER, ITEM, SPELL, ABILITY. Состав деталей приведён в [контрактах](contracts.md). Ссылка (id, current_revision) на card_revision откладывается до конца транзакции. Сохранение содержимого вставляет новую строку и меняет указатель. Архивация меняет только archived_at и version. revision обозначает редакцию текста, version учитывает также административные изменения. Старые редакции сохраняются.

Индексы по типу и признаку архива, GIN по tags, GIN с pg_trgm по lower(name) для поиска подстроки. Для редактирования использовать ожидаемую version, для закрепления — revision.

## session_db

```mermaid
erDiagram
    CAMPAIGN ||--o{ GAME_SESSION : contains
    GAME_SESSION ||--|| PLAN : owns
    GAME_SESSION ||--o| RUN_STATE : tracks
    GAME_SESSION ||--o{ JOURNAL_ENTRY : records
    GAME_SESSION ||--o{ NOTE : contains
    NOTE ||--|{ NOTE_REVISION : retains
    JOURNAL_ENTRY ||--o| NOTE_REVISION : describes
    GAME_SESSION ||--o| OUTBOX : completes
```

| Таблица | Ключи и поля |
|---|---|
| campaign | id PK, name, description, version, created_at, updated_at |
| game_session | id PK, campaign_id FK, title, goal, planned_at, status, version, last_seq, started_at, finished_at, campaign_name_at_finish, summary |
| plan | session_id PK/FK, schema_version, body jsonb |
| run_state | session_id PK/FK, current_page_id, back_stack uuid[], page_states jsonb, checked_item_ids uuid[] |
| journal_entry | (session_id, seq) PK, at, type, page_id nullable, payload jsonb |
| note | (session_id, id) PK, page_id nullable, created_seq, latest_seq |
| note_revision | (session_id, note_id, seq) PK, FK на note и на journal_entry, UNIQUE(session_id, seq) |
| outbox | event_id PK, session_id FK UNIQUE, event_type, body jsonb, created_at, attempts, available_at, lease_until, published_at |

Тела редакций заметок хранятся в payload соответствующей записи. note_revision связывает последовательность правок с журналом. note.latest_seq указывает на актуальную редакцию. Для общей записи page_id равен null. Журнал доступен только на добавление. Порядок определяет seq, включая две записи с одинаковым временем.

### Состав плана

В plan.body хранить объект plan из [примера](../examples/session.json). Порядок массивов определяет порядок отображения. pages содержит страницы, items — пункты, links — ID целевых страниц, pins и globalPins — ID карточек, cards — полный набор использованных копий. При чтении старых схем выполнять адаптацию по schema_version, сохраняя исходные данные.

Ограниченный объём плана позволяет заменить его одной транзакцией при сохранении. Обновление прогресса и добавление заметок не переписывают JSON плана. При редактировании структуры сервер принимает только ссылки на сохранённые копии. Вставка и обновление самих копий проходят через Catalog. Для каждой записи проверять уникальность ID страниц и пунктов в пределах плана, принадлежность целей, отсутствие висячих ссылок, порядок и лимиты. Новые ID страниц и пунктов создаёт клиент. Удаление страницы удаляет ссылки на неё в рамках той же операции.

### Состояния и транзакции

```mermaid
stateDiagram-v2
  [*] --> DRAFT : создание
  DRAFT --> DRAFT : правка или закрепление
  DRAFT --> ACTIVE : START
  DRAFT --> [*] : удалить черновик
  ACTIVE --> ACTIVE : переход, отметка, заметка
  ACTIVE --> FINISHED : FINISH
  FINISHED --> [*] : только чтение
```

- DRAFT имеет план и last_seq = 0. START создаёт run_state, устанавливает started_at, первую страницу IN_PROGRESS, остальные NOT_STARTED, пустые стек и отметки. Первая запись STARTED получает seq = 1.
- NAVIGATE кладёт старую страницу в стек, BACK снимает вершину. Новый статус при первом посещении меняется внутри того же события NAVIGATED. PAGE_STATUS принимает IN_PROGRESS, DONE или SKIPPED. ITEM_CHANGED задаёт конечное значение флага. Для любого действия с ID проверять принадлежность этой сессии. Прямые переходы разрешены на любую страницу.
- FINISH фиксирует время, итог и название кампании, добавляет FINISHED, сохраняет outbox и закрывает запись в сессию. Снятие запрета на старт другой игры происходит в том же коммите. Подробности остаются в исходной базе.
- При изменении заблокировать строку игры через SELECT FOR UPDATE, сверить ожидаемую версию и допустимость операции. В одной транзакции обновить данные, увеличить version на 1 и, для команды проведения, last_seq на 1, добавить запись и результат повтора. Команда без изменения возвращает прежнюю версию и не порождает событие. Внешние вызовы не выполнять под блокировкой.

Ключевые индексы и ограничение параллельного старта для одного владельца

```sql
CREATE UNIQUE INDEX one_active_per_owner ON game_session (owner_id)
    WHERE status = 'ACTIVE';
CREATE INDEX games_by_campaign ON game_session (campaign_id, status, planned_at);
CREATE INDEX finished_games ON game_session (finished_at DESC, id DESC)
    WHERE status = 'FINISHED';
CREATE INDEX journal_by_page ON journal_entry (session_id, page_id, seq);
CREATE INDEX pending_events ON outbox (available_at, created_at)
    WHERE published_at IS NULL;
```

## Защита от повторной записи

В обеих пишущих базах используется собственная таблица request_result(key UUID PK, fingerprint, http_status, response jsonb, created_at). Хранить только компактные ответы изменений. Уникальный ключ резервировать в начале транзакции. При гонке второй запрос дожидается результата первого. Сначала проверять повтор, затем версию объекта. Для точного повтора вернуть исходный ответ, даже когда сессия уже завершена. Тот же ключ с другим методом, путём, телом или If-Match даёт 409. Откат освобождает ключ. Хранить успешные ключи весь срок жизни локальной установки. При предварительном вызове Catalog сначала проверять наличие сохранённого результата, повторно проверить внутри транзакции.

## history_db

Текущая реализация хранит уникальные лексемы каждой игры в terms text[] с индексом GIN и число заметок в note_count. Каждая заметка разбирается отдельно. Применяется та же конфигурация russian, что и в целевой модели ниже. См. [миграцию History](../history-service/src/main/resources/db/migration/V1__history.sql).

| Таблица | Ключи и поля |
|---|---|
| session_index | session_id PK, source_version, campaign_id, campaign_name, title, started_at, finished_at, summary, done_count, skipped_count, page_count, search_document tsvector |
| inbox | event_id PK, processed_at, session_id, source_version |

Индекс GIN по search_document, B-tree по (campaign_id, finished_at DESC, session_id DESC) и по (finished_at DESC, session_id DESC). Для текста использовать одинаковую конфигурацию russian при индексации и поиске. Все значимые слова запроса должны присутствовать. Допускать разные формы слов. Если значимых слов нет, показать подсказку. Индексировать название, итог и последние редакции заметок. Для больших журналов разбивать поисковый документ на строки отдельной таблицы по заметкам и объединять совпадения на уровне session_id до пагинации. При перестроении брать исходные сводки независимо от inbox.
