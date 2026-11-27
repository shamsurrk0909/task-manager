package service;

import model.Task;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Sorts by creation time; ties are broken by id so the order is always stable. */
public class CreatedAtSort implements SortStrategy {
    private final boolean ascending;

    public CreatedAtSort(boolean ascending) { this.ascending = ascending; }

    @Override
    public List<Task> sort(List<Task> tasks) {
        List<Task> copy = new ArrayList<>(tasks);
        Comparator<Task> cmp = Comparator.comparingLong(Task::getCreatedAt).thenComparingInt(Task::getId);
        copy.sort(ascending ? cmp : cmp.reversed());
        return copy;
    }
}
