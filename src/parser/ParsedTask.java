package parser;

/** What a parser extracts from plain English. Raw and untrusted until the service validates it. */
public final class ParsedTask {
    private final String title;
    private final String description;
    private final String dueDate;
    private final String recurrence;

    public ParsedTask(String title, String description, String dueDate, String recurrence) {
        this.title = title;
        this.description = description;
        this.dueDate = dueDate;
        this.recurrence = recurrence;
    }

    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getDueDate() { return dueDate; }
    /** Optional, e.g. "every month"; null when the task does not repeat. */
    public String getRecurrence() { return recurrence; }
}
