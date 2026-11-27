package service;

import exception.FieldIssue;
import exception.ValidationException;
import model.DateUtil;
import model.Priority;
import model.Task;
import model.TaskRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * All input rules in one place (Single Responsibility). Collects every problem
 * so one request can report several issues at once, then throws a ValidationException.
 */
final class TaskValidator {
    private TaskValidator() { }

    /** Validates the request and returns a builder holding the cleaned values. */
    static Task.Builder validate(TaskRequest request) {
        List<FieldIssue> issues = new ArrayList<>();
        if (request == null) {
            issues.add(new FieldIssue("request", "must not be null"));
            throw new ValidationException(issues);
        }

        String title = request.getTitle();
        if (title == null || title.trim().isEmpty()) {
            issues.add(new FieldIssue("title", "must not be empty"));
        }

        String description = request.getDescription();
        if (description == null || description.trim().isEmpty()) {
            issues.add(new FieldIssue("description", "must not be empty"));
        }

        boolean completed = false; // default when the client sends nothing
        String completedText = request.getCompleted();
        if (completedText != null) {
            if (completedText.equals("true")) {
                completed = true;
            } else if (!completedText.equals("false")) {
                issues.add(new FieldIssue("completed", "must be exactly \"true\" or \"false\""));
            }
        }

        String dueDate = request.getDueDate();
        if (dueDate != null && !DateUtil.isValidDate(dueDate)) {
            issues.add(new FieldIssue("dueDate", "must be a real date in YYYY-MM-DD format"));
        }

        Priority priority = Priority.MEDIUM; // default
        if (request.getPriority() != null) {
            priority = Priority.parse(request.getPriority());
            if (priority == null) {
                issues.add(new FieldIssue("priority", "must be one of LOW, MEDIUM, HIGH"));
            }
        }

        if (!issues.isEmpty()) {
            throw new ValidationException(issues);
        }
        return new Task.Builder(title.trim(), description.trim(), completed)
                .dueDate(dueDate)
                .priority(priority);
    }
}
