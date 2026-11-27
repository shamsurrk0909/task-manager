# API Contract

The service exposes its operations as methods on `api.TaskApi`. Every method returns an `ApiResponse`
(`int status`, JSON-style `body`) and **never throws**. If this service is later put behind HTTP, each method maps to one
endpoint and this document becomes the OpenAPI file.

## Conventions

* Bodies are JSON. `id`, `createdAt`, `parentId` are numbers or `null`; `completed` is a boolean; everything else is a string or `null`.
* **Request values are strings** (`TaskRequest`): `title`, `description`, `completed`, `dueDate`, `priority`.
* A `null` `completed` means `"false"`; a `null` `priority` means `"MEDIUM"`; a `null` `dueDate` means "no due date".
* Ids are assigned by the repository, starting at 1. Subtasks are ordinary tasks with `parentId` set.

## Task object

```json
{
  "id": 1,
  "title": "Write report",
  "description": "Quarterly numbers",
  "completed": false,
  "dueDate": "2026-12-05",
  "priority": "HIGH",
  "parentId": null,
  "createdAt": 1795672674529
}
```

## Validation rules

| Field | Rule | Issue text |
|---|---|---|
| `title` | not null, not blank (trimmed before saving) | `must not be empty` |
| `description` | not null, not blank (trimmed before saving) | `must not be empty` |
| `completed` | exactly `"true"` or `"false"` (case-sensitive); null = false | `must be exactly "true" or "false"` |
| `dueDate` | null, or a real calendar date `YYYY-MM-DD` (month lengths and leap years checked: `2026-02-30` is rejected) | `must be a real date in YYYY-MM-DD format` |
| `priority` | `LOW`, `MEDIUM` or `HIGH` (case-insensitive, stored upper-case); null = MEDIUM | `must be one of LOW, MEDIUM, HIGH` |

All problems of one request are reported together in `details`.

## Error response

Every error from every operation has exactly this shape. `code` and `message` are always strings; `details` is always a list
(empty when there is nothing field-specific).

```json
{
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "Validation failed",
    "details": [ { "field": "title", "issue": "must not be empty" } ]
  }
}
```

| Status | `code` | Exception class | Meaning |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | `ValidationException` | Invalid input, invalid query, invalid priority level, or an illegal subtask operation |
| 404 | `NOT_FOUND` | `NotFoundException` | The task id (or parent id) does not exist |
| 422 | `CONFLICT` | `ConflictException` | The idempotency key was already used with a different request |
| 500 | `INTERNAL_ERROR` | (any other exception) | Unexpected failure. The message is generic; internal details are not exposed |
| 502 | `BAD_GATEWAY` | `BadGatewayException` | The AI call failed or timed out, or its output failed validation. Nothing was saved |
| 503 | `SERVICE_UNAVAILABLE` | `ServiceUnavailableException` | `LLM_API_KEY` is missing (or blank), so AI features are unavailable |

## Operations

### createTask(TaskRequest request, String idempotencyKey)
Creates a task. `idempotencyKey` may be null.
* **201** the created task.
* **400** validation failed (see rules). **422** key reused with a different request.

### getTask(int id)
* **200** the task. **404** unknown id.

### listTasks(TaskQuery query)
`query` may be null (defaults apply). Filtering, search, sorting and paging work together in one call; all tasks (including subtasks) are listed.
* **200**
  ```json
  { "items": [ <Task>, ... ], "page": 1, "pageSize": 10, "totalItems": 6, "totalPages": 1 }
  ```
  A page beyond the last returns an empty `items` list; `totalPages` is 0 when nothing matches.
* **400** invalid query.

| Query field | Rule |
|---|---|
| `completed` | `true` = only completed, `false` = only open, absent = both |
| `priority` | `LOW`/`MEDIUM`/`HIGH` (case-insensitive). Otherwise 400 (`field: "priority"`) |
| `search` | case-insensitive substring of title or description |
| `sortBy` | `createdAt` (default) or `dueDate`. Otherwise 400 (`field: "sortBy"`). Tasks without a due date are last in both directions; ties are ordered by id |
| `order` | `asc` (default) or `desc`. Otherwise 400 (`field: "order"`) |
| `page` | integer >= 1, default 1. Otherwise 400 (`field: "page"`) |
| `pageSize` | integer 1-100, default 10. Otherwise 400 (`field: "pageSize"`) |

### updateTask(int id, TaskRequest request)
Replaces title, description, completed, dueDate and priority. `id`, `parentId` and `createdAt` are kept.
* **200** the updated task. **400** validation failed. **404** unknown id.

### deleteTask(int id)
Deletes the task and all of its subtasks.
* **200** `{ "message": "Task deleted", "deletedIds": [3, 4, 1] }` (subtasks first, then the task).
* **404** unknown id.

### createTaskFromText(String text, String idempotencyKey)
Sends `text` and today's date to the parser (LLM or rule-based), validates the result with the same rules as `createTask`, and saves it.
A recurrence returned by the parser is appended to the description as `(Recurrence: ...)`.
* **201** the created task.
* **400** `text` is empty or longer than 2000 characters (`field: "text"`).
* **422** key reused with a different text.
* **502** model call failed or timed out, reply is not valid JSON, a field has the wrong type, or the resulting task fails validation (`details` lists the failing fields). Nothing is saved.
* **503** `LLM_API_KEY` missing.

### createSubtask(int parentId, TaskRequest request)
* **201** the created subtask (`parentId` set).
* **400** validation failed, or the parent is itself a subtask (`field: "parentId"`). **404** unknown parent.

### listSubtasks(int parentId)
* **200** `{ "parentId": 1, "items": [ <Task>, ... ], "totalItems": 2 }`. **404** unknown parent.

### breakDownTask(int id, String idempotencyKey)
Asks the breakdown strategy for subtasks, validates **every** item, then saves them all or none. Subtasks inherit the parent's priority.
* **201** `{ "parentId": 1, "items": [ <Task>, ... ], "totalItems": 3 }`.
* **400** the task is itself a subtask (`field: "id"`). **404** unknown id. **422** key reused with a different request.
* **502** model failed, returned nothing, returned more than 20 items, or any item is invalid (`details` fields look like `subtasks[1].description`). Nothing is saved.
* **503** `LLM_API_KEY` missing.

### listByPriority(String level)
* **200** `{ "priority": "HIGH", "items": [ <Task>, ... ], "totalItems": 3 }`.
* **400** `level` is null or not `LOW`/`MEDIUM`/`HIGH` (`field: "level"`).

## Idempotency

Applies to `createTask`, `createTaskFromText` and `breakDownTask` through the optional `idempotencyKey` (null or blank = no idempotency).

* Same key + same request: the **stored response is returned**; nothing is created and the parser/model is **not called again**.
* Same key + different request (including a different operation): **422** `CONFLICT`.
* Only **successful** (2xx) responses are stored, so a client can fix bad input and retry with the same key.
* The check and the store happen under one lock, so concurrent retries with one key create exactly one task.
* The store is in memory: keys are forgotten when the program ends.

## Events

`TaskService` notifies registered `TaskEventListener`s after a successful change:
`TASK_CREATED`, `TASK_UPDATED`, `TASK_COMPLETED` (an update that changes completed from false to true), `TASK_DELETED` (once per removed task, including subtasks).
Failed operations produce no events.
