package model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable task. All fields are private final, there are no setters and the
 * only way to create one is through {@link Builder}. Title, description and
 * completed are required; everything else is optional.
 */
public final class Task {
    private final int id;
    private final String title;
    private final String description;
    private final boolean completed;
    private final String dueDate;
    private final Priority priority;
    private final Integer parentId;
    private final long createdAt;

    private Task(Builder b) {
        this.id = b.id;
        this.title = b.title;
        this.description = b.description;
        this.completed = b.completed;
        this.dueDate = b.dueDate;
        this.priority = b.priority;
        this.parentId = b.parentId;
        this.createdAt = b.createdAt;
    }

    public int getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public boolean isCompleted() { return completed; }
    public String getDueDate() { return dueDate; }
    public Priority getPriority() { return priority; }
    public Integer getParentId() { return parentId; }
    public long getCreatedAt() { return createdAt; }

    public boolean isSubtask() { return parentId != null; }

    /** Returns a builder pre-filled with this task's values (used to "change" an immutable object). */
    public Builder toBuilder() {
        return new Builder(title, description, completed)
                .id(id).dueDate(dueDate).priority(priority).parentId(parentId).createdAt(createdAt);
    }

    /** JSON-friendly view of the task. */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("title", title);
        m.put("description", description);
        m.put("completed", completed);
        m.put("dueDate", dueDate);
        m.put("priority", priority.name());
        m.put("parentId", parentId);
        m.put("createdAt", createdAt);
        return m;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Task)) return false;
        Task t = (Task) o;
        return id == t.id && completed == t.completed && createdAt == t.createdAt
                && title.equals(t.title) && description.equals(t.description)
                && Objects.equals(dueDate, t.dueDate) && priority == t.priority
                && Objects.equals(parentId, t.parentId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, title, description, completed, dueDate, priority, parentId, createdAt);
    }

    @Override
    public String toString() {
        return "Task{id=" + id + ", title='" + title + "', completed=" + completed
                + ", dueDate=" + dueDate + ", priority=" + priority + ", parentId=" + parentId + "}";
    }

    /** Builder: required values go in the constructor, optional ones are chained. */
    public static final class Builder {
        private final String title;
        private final String description;
        private final boolean completed;
        private int id = 0; // 0 = not yet assigned; the repository assigns the real id
        private String dueDate = null;
        private Priority priority = Priority.MEDIUM;
        private Integer parentId = null;
        private long createdAt = System.currentTimeMillis();

        public Builder(String title, String description, boolean completed) {
            this.title = title;
            this.description = description;
            this.completed = completed;
        }

        public Builder id(int id) { this.id = id; return this; }
        public Builder dueDate(String dueDate) { this.dueDate = dueDate; return this; }
        public Builder priority(Priority priority) {
            this.priority = priority == null ? Priority.MEDIUM : priority;
            return this;
        }
        public Builder parentId(Integer parentId) { this.parentId = parentId; return this; }
        public Builder createdAt(long createdAt) { this.createdAt = createdAt; return this; }

        public Task build() {
            // Defence in depth: the service validates first, but an invalid Task must never exist.
            if (title == null || title.trim().isEmpty()) {
                throw new IllegalStateException("title is required");
            }
            if (description == null || description.trim().isEmpty()) {
                throw new IllegalStateException("description is required");
            }
            return new Task(this);
        }
    }
}
