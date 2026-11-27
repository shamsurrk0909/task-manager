package service;

import model.Task;

import java.util.Locale;

/** Case-insensitive text match on title or description. */
public class SearchFilter implements TaskFilter {
    private final String needle;

    public SearchFilter(String text) { this.needle = text.trim().toLowerCase(Locale.ROOT); }

    @Override
    public boolean matches(Task task) {
        return task.getTitle().toLowerCase(Locale.ROOT).contains(needle)
                || task.getDescription().toLowerCase(Locale.ROOT).contains(needle);
    }
}
