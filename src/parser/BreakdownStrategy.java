package parser;

import model.Task;
import model.TaskRequest;

import java.util.List;

/** Strategy interface: proposes subtasks for a task. Results are untrusted until validated. */
public interface BreakdownStrategy {
    /** @throws exception.ApiException if the proposal cannot be produced */
    List<TaskRequest> breakDown(Task task);
}
