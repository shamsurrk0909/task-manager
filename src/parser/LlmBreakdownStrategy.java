package parser;

import exception.ApiException;
import exception.BadGatewayException;
import model.Task;
import model.TaskRequest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Asks the model for one subtask per line in the format "title|description"
 * and parses the reply with plain String methods.
 */
public class LlmBreakdownStrategy implements BreakdownStrategy {
    private final LlmClient client;

    public LlmBreakdownStrategy(LlmClient client) {
        this.client = client;
    }

    @Override
    public List<TaskRequest> breakDown(Task task) {
        String reply;
        try {
            reply = client.complete(buildPrompt(task));
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            throw new BadGatewayException("AI model call failed: " + e.getMessage());
        } catch (RuntimeException e) {
            throw new BadGatewayException("AI model call failed unexpectedly");
        }
        if (reply == null || reply.isBlank()) {
            throw new BadGatewayException("AI returned an empty reply");
        }
        return parseLines(reply, task);
    }

    public static String buildPrompt(Task task) {
        return "You break a task into smaller, concrete subtasks.\n"
                + "Task title: " + task.getTitle() + "\n"
                + "Task description: " + task.getDescription() + "\n"
                + "Reply with 3 to 7 subtasks, ONE per line, in exactly this format:\n"
                + "title|description\n"
                + "Rules: no numbering, no bullets, no markdown, no blank lines, no commentary before or after. "
                + "Every line must contain both a title and a description separated by a single | character.";
    }

    /** Parses "title|description" lines; anything malformed is passed on so validation can reject it. */
    static List<TaskRequest> parseLines(String reply, Task parent) {
        List<TaskRequest> result = new ArrayList<>();
        for (String raw : reply.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("```")) {
                continue;
            }
            line = line.replaceFirst("^([-*\u2022]|\\d+[.)])\\s+", ""); // tolerate bullets / numbering
            int bar = line.indexOf('|');
            String title = bar < 0 ? line : line.substring(0, bar).trim();
            String description = bar < 0 ? "" : line.substring(bar + 1).trim();
            result.add(new TaskRequest(title, description, "false", null, parent.getPriority().name()));
        }
        return result;
    }
}
