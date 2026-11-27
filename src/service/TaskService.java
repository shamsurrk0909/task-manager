package service;

import event.TaskEventListener;
import event.TaskEvents;
import exception.BadGatewayException;
import exception.FieldIssue;
import exception.NotFoundException;
import exception.ValidationException;
import model.PagedResult;
import model.Priority;
import model.Task;
import model.TaskQuery;
import model.TaskRequest;
import parser.BreakdownStrategy;
import parser.ParsedTask;
import parser.TaskParser;
import repository.TaskRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Business logic. Depends only on interfaces (TaskRepository, TaskParser,
 * BreakdownStrategy) that are handed in through the constructor (Dependency
 * Inversion). Also the Observer subject: it announces task events to listeners.
 * Failures are reported by throwing ApiException subclasses.
 */
public class TaskService {
    static final int MAX_SUBTASKS = 20;
    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_TEXT_LENGTH = 2000;

    private final TaskRepository repository;
    private final TaskParser parser;
    private final BreakdownStrategy breakdownStrategy;
    private final Clock clock;
    private final List<TaskEventListener> listeners = new CopyOnWriteArrayList<>();

    public TaskService(TaskRepository repository, TaskParser parser, BreakdownStrategy breakdownStrategy) {
        this(repository, parser, breakdownStrategy, Clock.systemDefaultZone());
    }

    /** The clock can be fixed in tests so relative dates ("tomorrow") are predictable. */
    public TaskService(TaskRepository repository, TaskParser parser, BreakdownStrategy breakdownStrategy, Clock clock) {
        if (repository == null || parser == null || breakdownStrategy == null || clock == null) {
            throw new IllegalArgumentException("TaskService dependencies must not be null");
        }
        this.repository = repository;
        this.parser = parser;
        this.breakdownStrategy = breakdownStrategy;
        this.clock = clock;
    }

    // ------------------------------------------------------------ observer

    public void addListener(TaskEventListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(TaskEventListener listener) {
        listeners.remove(listener);
    }

    private void publish(String eventType, Task task) {
        for (TaskEventListener l : listeners) {
            try {
                l.onEvent(eventType, task);
            } catch (RuntimeException e) { // a faulty listener must never break the service
                System.err.println("Listener failed for " + eventType + ": " + e);
            }
        }
    }

    // ------------------------------------------------------------ CRUD

    public Task createTask(TaskRequest request) {
        Task saved = repository.save(TaskValidator.validate(request).build());
        publish(TaskEvents.CREATED, saved);
        return saved;
    }

    public Task getTask(int id) {
        return require(id);
    }

    public Task updateTask(int id, TaskRequest request) {
        Task existing = require(id);
        Task updated = TaskValidator.validate(request)
                .id(existing.getId())
                .parentId(existing.getParentId())
                .createdAt(existing.getCreatedAt())
                .build();
        Task saved = repository.save(updated);
        publish(TaskEvents.UPDATED, saved);
        if (!existing.isCompleted() && saved.isCompleted()) {
            publish(TaskEvents.COMPLETED, saved);
        }
        return saved;
    }

    /** Deletes the task and all of its subtasks. Returns every id that was removed. */
    public List<Integer> deleteTask(int id) {
        Task task = require(id);
        List<Integer> deletedIds = new ArrayList<>();
        for (Task sub : repository.findByParentId(id)) {
            repository.delete(sub.getId());
            deletedIds.add(sub.getId());
            publish(TaskEvents.DELETED, sub);
        }
        repository.delete(task.getId());
        deletedIds.add(task.getId());
        publish(TaskEvents.DELETED, task);
        return deletedIds;
    }

    // ------------------------------------------------------------ AI creation

    public Task createTaskFromText(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new ValidationException("text", "must not be empty");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new ValidationException("text", "must be at most " + MAX_TEXT_LENGTH + " characters");
        }
        ParsedTask parsed = parser.parse(text.trim(), LocalDate.now(clock).toString());
        if (parsed == null) {
            throw new BadGatewayException("Parser returned no result");
        }

        // The recurrence has no field of its own on Task, so it is kept in the description.
        String description = parsed.getDescription();
        String recurrence = parsed.getRecurrence();
        if (description != null && !description.trim().isEmpty() && recurrence != null && !recurrence.isBlank()) {
            description = description.trim() + " (Recurrence: " + recurrence.trim() + ")";
        }
        TaskRequest request = new TaskRequest(parsed.getTitle(), description, "false", parsed.getDueDate(), null);

        Task.Builder builder;
        try {
            builder = TaskValidator.validate(request); // "never trust the model"
        } catch (ValidationException e) {
            throw new BadGatewayException("AI output failed validation", e.getDetails());
        }
        Task saved = repository.save(builder.build());
        publish(TaskEvents.CREATED, saved);
        return saved;
    }

    // ------------------------------------------------------------ subtasks

    public Task createSubtask(int parentId, TaskRequest request) {
        Task parent = require(parentId);
        if (parent.isSubtask()) {
            throw new ValidationException("parentId", "a subtask cannot have subtasks");
        }
        Task saved = repository.save(TaskValidator.validate(request).parentId(parentId).build());
        publish(TaskEvents.CREATED, saved);
        return saved;
    }

    public List<Task> listSubtasks(int parentId) {
        require(parentId);
        return repository.findByParentId(parentId);
    }

    /** All-or-nothing: if any proposed subtask is invalid, nothing is saved and a 502 is raised. */
    public List<Task> breakDownTask(int id) {
        Task parent = require(id);
        if (parent.isSubtask()) {
            throw new ValidationException("id", "a subtask cannot be broken down");
        }
        List<TaskRequest> proposals = breakdownStrategy.breakDown(parent);
        if (proposals == null || proposals.isEmpty()) {
            throw new BadGatewayException("Breakdown produced no subtasks");
        }
        if (proposals.size() > MAX_SUBTASKS) {
            throw new BadGatewayException("Breakdown produced too many subtasks (max " + MAX_SUBTASKS + ")");
        }

        List<Task> toSave = new ArrayList<>();
        List<FieldIssue> issues = new ArrayList<>();
        for (int i = 0; i < proposals.size(); i++) {
            try {
                toSave.add(TaskValidator.validate(proposals.get(i)).parentId(id).build());
            } catch (ValidationException e) {
                for (FieldIssue fi : e.getDetails()) {
                    issues.add(new FieldIssue("subtasks[" + i + "]." + fi.getField(), fi.getIssue()));
                }
            }
        }
        if (!issues.isEmpty()) {
            throw new BadGatewayException("AI breakdown failed validation", issues);
        }

        List<Task> saved = new ArrayList<>();
        for (Task t : toSave) {
            Task s = repository.save(t);
            saved.add(s);
            publish(TaskEvents.CREATED, s);
        }
        return saved;
    }

    // ------------------------------------------------------------ queries

    public PagedResult<Task> listTasks(TaskQuery query) {
        TaskQuery q = query == null ? TaskQuery.builder().build() : query;
        List<FieldIssue> issues = new ArrayList<>();

        Priority priority = null;
        if (q.getPriority() != null) {
            priority = Priority.parse(q.getPriority());
            if (priority == null) {
                issues.add(new FieldIssue("priority", "must be one of LOW, MEDIUM, HIGH"));
            }
        }
        String sortBy = q.getSortBy() == null ? "createdAt" : q.getSortBy();
        if (!SortStrategyFactory.supports(sortBy)) {
            issues.add(new FieldIssue("sortBy", "must be one of " + String.join(", ", SortStrategyFactory.supportedNames())));
        }
        String order = q.getOrder() == null ? "asc" : q.getOrder().trim().toLowerCase(Locale.ROOT);
        if (!order.equals("asc") && !order.equals("desc")) {
            issues.add(new FieldIssue("order", "must be \"asc\" or \"desc\""));
        }
        if (q.getPage() < 1) {
            issues.add(new FieldIssue("page", "must be 1 or greater"));
        }
        if (q.getPageSize() < 1 || q.getPageSize() > MAX_PAGE_SIZE) {
            issues.add(new FieldIssue("pageSize", "must be between 1 and " + MAX_PAGE_SIZE));
        }
        if (!issues.isEmpty()) {
            throw new ValidationException(issues);
        }

        List<TaskFilter> filters = new ArrayList<>();
        if (q.getCompleted() != null) filters.add(new CompletedFilter(q.getCompleted()));
        if (priority != null) filters.add(new PriorityFilter(priority));
        if (q.getSearch() != null && !q.getSearch().trim().isEmpty()) filters.add(new SearchFilter(q.getSearch()));

        List<Task> matching = new ArrayList<>();
        for (Task t : repository.findAll()) {
            boolean keep = true;
            for (TaskFilter f : filters) {
                if (!f.matches(t)) {
                    keep = false;
                    break;
                }
            }
            if (keep) matching.add(t);
        }

        List<Task> sorted = SortStrategyFactory.create(sortBy, order.equals("asc")).sort(matching);

        long from = (long) (q.getPage() - 1) * q.getPageSize();
        List<Task> pageItems = new ArrayList<>();
        if (from < sorted.size()) {
            int end = (int) Math.min(sorted.size(), from + q.getPageSize());
            pageItems = sorted.subList((int) from, end);
        }
        return new PagedResult<>(pageItems, q.getPage(), q.getPageSize(), sorted.size());
    }

    public List<Task> listByPriority(String level) {
        Priority priority = Priority.parse(level);
        if (priority == null) {
            throw new ValidationException("level", "must be one of LOW, MEDIUM, HIGH");
        }
        PriorityFilter filter = new PriorityFilter(priority);
        List<Task> result = new ArrayList<>();
        for (Task t : repository.findAll()) {
            if (filter.matches(t)) result.add(t);
        }
        return result;
    }

    // ------------------------------------------------------------ helpers

    private Task require(int id) {
        return repository.findById(id)
                .orElseThrow(() -> new NotFoundException("Task " + id + " was not found"));
    }
}
