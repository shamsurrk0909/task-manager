package event;

import model.Task;

/** Observer: implement this to react to task events without touching TaskService. */
public interface TaskEventListener {
    void onEvent(String eventType, Task task);
}
