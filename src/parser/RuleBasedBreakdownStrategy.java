package parser;

import model.Task;
import model.TaskRequest;

import java.util.ArrayList;
import java.util.List;

/** Offline breakdown: splits the task description on commas and the word "and". */
public class RuleBasedBreakdownStrategy implements BreakdownStrategy {
    @Override
    public List<TaskRequest> breakDown(Task task) {
        List<TaskRequest> result = new ArrayList<>();
        String text = task.getDescription().replace(" And ", " and ");
        for (String part : text.split(",| and ")) {
            String piece = part.trim();
            while (piece.endsWith(".")) {
                piece = piece.substring(0, piece.length() - 1).trim();
            }
            if (piece.toLowerCase().startsWith("and ")) {
                piece = piece.substring(4).trim();
            }
            if (piece.isEmpty()) {
                continue;
            }
            String title = Character.toUpperCase(piece.charAt(0)) + piece.substring(1);
            result.add(new TaskRequest(title, "Subtask of \"" + task.getTitle() + "\"",
                    "false", null, task.getPriority().name()));
        }
        return result;
    }
}
