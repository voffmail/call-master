# Протокол

Приложение — обычный клиент HTTP API opencode 2.x. Ничего на сервере не патчится.

## Авторизация

HTTP Basic, пользователь всегда `opencode`, пароль — пароль сервера (из
`~/.config/opencode/service.json`, `opencode service get password`, либо напечатанный
`opencode serve`).

```
Authorization: Basic base64("opencode:<password>")
```

## Спаривание

`opencode pair --url http://<ip>:<port>` печатает одноразовую ссылку
`http://<ip>:<port>/auth/connect/<code>` (живёт 5 минут). Запрос с `Accept: application/json`:

```bash
curl -H 'Accept: application/json' http://192.168.1.10:4096/auth/connect/<code>
# {"token":"..."}
```

Токен используется как пароль Basic-авторизации. Приложение также умеет создавать новый код
через `POST /api/pair` (с авторизацией), чтобы открыть веб-интерфейс с cookie в браузере.

## Поток событий

```
GET /api/event?types=session.step.ended&types=session.idle
Accept: text/event-stream
```

Формат SSE: строки `data: <json>`, пустая строка завершает событие, `: heartbeat` — пинг.
Сервер всегда присылает `server.connected` при подписке. Подписка живая, без replay; после
обрыва клиент переподключается с backoff.

Используемые типы:

| Тип | Что берём |
|---|---|
| `session.step.started` | `data.sessionID`, `data.assistantMessageID`, `data.started` |
| `session.step.ended` | `data.sessionID`, `data.assistantMessageID` — только для журнала и текста ответа |
| `session.step.failed` | `data.sessionID`, `data.error` |
| `session.idle` | `data.sessionID` |
| `session.execution.failed` | `data.sessionID`, `data.error.message` |
| `permission.asked` | `data.id`, `data.sessionID`, `data.action`, `data.resources` |
| `form.created` | `data.form.id`, `data.form.title`, `data.form.fields[].title` |
| `form.replied` / `form.cancelled` | `data.id` — закрыть уведомление |
| `permission.replied` | `data.sessionID`, `data.requestID`, `data.reply` |
| `session.created` / `session.renamed` | заголовок сессии для уведомлений |

Сниппет ответа не течёт через SSE: при `session.step.ended` приложение точечно запрашивает
сообщение по `assistantMessageID`, чтобы не гонять `session.text.delta`.

## Остальные запросы

```
GET  /api/info                                   # версия и hostname
GET  /api/session?limit=50&order=desc             # заголовки сессий
GET  /api/session/{sessionID}/message/{messageID} # content[].text
POST /api/session/{sessionID}/permission/{requestID}/reply
     {"decision":"once"|"always"|"reject"}       # 204 No Content
POST /api/pair                                   # {"code","expires_in"}
```

## Локальный сервис и LAN

Фоновый сервер opencode по умолчанию слушает `127.0.0.1`. Настройки:

```bash
opencode service set hostname 0.0.0.0
opencode service set port 4096
opencode service restart
```

Альтернатива — отдельный сервер (`opencode serve --hostname 0.0.0.0 --port 4096`) и клиент
`opencode --server http://opencode:<password>@127.0.0.1:4096`. В этом случае события видны
только для сессий этого процесса.

## Логика уведомлений в приложении

- Уведомления только для действий пользователя: вопросы (`form.created`), разрешения (`permission.asked`), завершение хода (`session.idle` / `session.execution.succeeded`). Шаги не уведомляют.
- `permission.asked` — отдельное уведомление с тремя действиями; после ответа (в том числе из
  TUI, по `permission.replied`) уведомление закрывается.
- Тихие часы → уведомление без звука.
- «Только при выключенном экране» → события не показываются, но попадают в журнал приложения.
- Автостоп: дедлайн сессии и таймер тишины (по умолчанию 10 минут, продлевается каждым
  событием).
