package service;

import model.Task;

/** One filtering rule. Add a new filter by writing a new class; nothing else changes (Open/Closed). */
public interface TaskFilter {
    boolean matches(Task task);
}
