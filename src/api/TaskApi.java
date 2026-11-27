package api;

import exception.ApiException;
import exception.ConflictException;
import model.PagedResult;
import model.Task;
import model.TaskQuery;
import model.TaskRequest;
import service.TaskService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The public "REST-like" surface. Every method calls TaskService and ALWAYS
 * returns an ApiResponse: success bodies on 200/201, and the one consistent
 * error shape for every failure. Nothing is ever thrown to the caller.
 */
public class TaskApi {
    private final TaskService service;
    private final IdempotencyStore idempotencyStore;

    public TaskApi(TaskService service, IdempotencyStore idempotencyStore) {
        this.service = service;
        this.idempotencyStore = idempotencyStore;
    }

    // ------------------------------------------------------------ CRUD

    /** 201. idempotencyKey may be null. */
    public ApiResponse createTask(TaskRequest request, String idempotencyKey) {
        return safely(() -> idempotent(idempotencyKey,
                "createTask|" + (request == null ? "<null>" : request.fingerprint()),
                () -> new ApiResponse(201, service.createTask(request).toMap())));
    }

    /** 200, or 404 if the id does not exist. */
    public ApiResponse getTask(int id) {
        return safely(() -> new ApiResponse(200, service.getTask(id).toMap()));
    }

    /** 200. Filtering, search, sorting and paging. A page beyond the last returns an empty item list. */
    public ApiResponse listTasks(TaskQuery query) {
        return safely(() -> {
            PagedResult<Task> result = service.listTasks(query);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("items", toMaps(result.getItems()));
            body.put("page", result.getPage());
            body.put("pageSize", result.getPageSize());
            body.put("totalItems", result.getTotalItems());
            body.put("totalPages", result.getTotalPages());
            return new ApiResponse(200, body);
        });
    }

    /** 200, or 404 if the id does not exist. */
    public ApiResponse updateTask(int id, TaskRequest request) {
        return safely(() -> new ApiResponse(200, service.updateTask(id, request).toMap()));
    }

    /** 200, or 404. Also deletes the task's subtasks. */
    public ApiResponse deleteTask(int id) {
        return safely(() -> {
            List<Integer> deleted = service.deleteTask(id);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("message", "Task deleted");
            body.put("deletedIds", deleted);
            return new ApiResponse(200, body);
        });
    }

    // ------------------------------------------------------------ AI

    /** 201. 502 if the AI fails or its output is invalid, 503 if LLM_API_KEY is missing. */
    public ApiResponse createTaskFromText(String text, String idempotencyKey) {
        return safely(() -> idempotent(idempotencyKey,
                "createTaskFromText|" + text,
                () -> new ApiResponse(201, service.createTaskFromText(text).toMap())));
    }

    /** 201 with the created subtasks. 400 if the task is itself a subtask, 502 on bad AI output. */
    public ApiResponse breakDownTask(int id, String idempotencyKey) {
        return safely(() -> idempotent(idempotencyKey,
                "breakDownTask|" + id,
                () -> new ApiResponse(201, listBody("parentId", id, service.breakDownTask(id)))));
    }

    // ------------------------------------------------------------ subtasks

    /** 201. 404 if the parent is unknown, 400 if the parent is itself a subtask. */
    public ApiResponse createSubtask(int parentId, TaskRequest request) {
        return safely(() -> new ApiResponse(201, service.createSubtask(parentId, request).toMap()));
    }

    /** 200, or 404 if the parent is unknown. */
    public ApiResponse listSubtasks(int parentId) {
        return safely(() -> new ApiResponse(200, listBody("parentId", parentId, service.listSubtasks(parentId))));
    }

    // ------------------------------------------------------------ priority shortcut

    /** 200, or 400 for an invalid level. */
    public ApiResponse listByPriority(String level) {
        return safely(() -> new ApiResponse(200,
                listBody("priority", level == null ? null : level.trim().toUpperCase(), service.listByPriority(level))));
    }

    // ------------------------------------------------------------ internals

    /** The one place where exceptions become the error shape. */
    private ApiResponse safely(Supplier<ApiResponse> operation) {
        try {
            return operation.get();
        } catch (ApiException e) {
            return ErrorResponseFactory.from(e);
        } catch (Exception e) {
            return ErrorResponseFactory.internalError();
        }
    }

    /**
     * Same key + same request: return the stored response (nothing is created, the parser is
     * not called again). Same key + different request: 422. Only successes are stored, so a
     * client can fix bad input and retry with the same key. Check-and-store happens under one
     * lock so two threads cannot both create for the same key.
     */
    private ApiResponse idempotent(String key, String fingerprint, Supplier<ApiResponse> operation) {
        if (key == null || key.trim().isEmpty()) {
            return operation.get();
        }
        String k = key.trim();
        synchronized (idempotencyStore) {
            IdempotencyStore.Record record = idempotencyStore.find(k);
            if (record != null) {
                if (record.getFingerprint().equals(fingerprint)) {
                    return record.getResponse();
                }
                throw new ConflictException("Idempotency key '" + k + "' was already used with a different request");
            }
            ApiResponse response = operation.get();
            if (response.isSuccess()) {
                idempotencyStore.save(k, fingerprint, response);
            }
            return response;
        }
    }

    private static List<Object> toMaps(List<Task> tasks) {
        List<Object> list = new ArrayList<>();
        for (Task t : tasks) {
            list.add(t.toMap());
        }
        return list;
    }

    private static Map<String, Object> listBody(String keyName, Object keyValue, List<Task> tasks) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(keyName, keyValue);
        body.put("items", toMaps(tasks));
        body.put("totalItems", tasks.size());
        return body;
    }
}
