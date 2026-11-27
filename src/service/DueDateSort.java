package service;

import model.Task;

import java.util.ArrayList;
import java.util.List;

/** Sorts by due date (YYYY-MM-DD sorts correctly as text). Tasks without a due date always come last; equal dates are ordered by id. */
public class DueDateSort implements SortStrategy {
    private final boolean ascending;

    public DueDateSort(boolean ascending) { this.ascending = ascending; }

    @Override
    public List<Task> sort(List<Task> tasks) {
        List<Task> copy = new ArrayList<>(tasks);
        copy.sort((a, b) -> {
            String da = a.getDueDate();
            String db = b.getDueDate();
            if (da == null && db == null) return Integer.compare(a.getId(), b.getId());
            if (da == null) return 1;
            if (db == null) return -1;
            int cmp = da.compareTo(db);
            if (cmp != 0) return ascending ? cmp : -cmp;
            return Integer.compare(a.getId(), b.getId()); // ties: always lowest id first
        });
        return copy;
    }
}
