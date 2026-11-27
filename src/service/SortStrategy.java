package service;

import model.Task;

import java.util.List;

/** One sort order. Add a new sort by writing a new class and registering it in SortStrategyFactory. */
public interface SortStrategy {
    /** Returns a new, sorted list; the input is not modified. */
    List<Task> sort(List<Task> tasks);
}
