package model;

/**
 * Raw input for create/update. Every value is a String on purpose: the
 * service layer decides what is acceptable. A null completed means "default
 * false" and a null priority means "default MEDIUM".
 */
public class TaskRequest {
    private final String title;
    private final String description;
    private final String completed;
    private final String dueDate;
    private final String priority;

    public TaskRequest(String title, String description, String completed, String dueDate, String priority) {
        this.title = title;
        this.description = description;
        this.completed = completed;
        this.dueDate = dueDate;
        this.priority = priority;
    }

    /** Convenience: title + description only (completed=false, no date, default priority). */
    public TaskRequest(String title, String description) {
        this(title, description, "false", null, null);
    }

    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getCompleted() { return completed; }
    public String getDueDate() { return dueDate; }
    public String getPriority() { return priority; }

    /** All field values joined into one String; used to detect "same key, different request". */
    public String fingerprint() {
        return String.join("\u001F", s(title), s(description), s(completed), s(dueDate), s(priority));
    }

    private static String s(String v) {
        return v == null ? "<null>" : "\"" + v + "\"";
    }

    @Override
    public String toString() {
        return "TaskRequest{title=" + title + ", description=" + description + ", completed=" + completed
                + ", dueDate=" + dueDate + ", priority=" + priority + "}";
    }
}
