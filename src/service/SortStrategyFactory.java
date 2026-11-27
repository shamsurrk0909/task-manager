package service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Maps the sortBy text to a SortStrategy. To add a new sort order: write a new
 * SortStrategy class and add one line to the static block. No existing class changes.
 */
public final class SortStrategyFactory {
    private static final Map<String, Function<Boolean, SortStrategy>> REGISTRY = new LinkedHashMap<>();
    private static final List<String> NAMES = new ArrayList<>();

    static {
        register("createdAt", CreatedAtSort::new);
        register("dueDate", DueDateSort::new);
    }

    private SortStrategyFactory() { }

    private static void register(String name, Function<Boolean, SortStrategy> maker) {
        REGISTRY.put(name.toLowerCase(Locale.ROOT), maker);
        NAMES.add(name);
    }

    public static boolean supports(String sortBy) {
        return sortBy != null && REGISTRY.containsKey(sortBy.trim().toLowerCase(Locale.ROOT));
    }

    public static List<String> supportedNames() {
        return new ArrayList<>(NAMES);
    }

    public static SortStrategy create(String sortBy, boolean ascending) {
        return REGISTRY.get(sortBy.trim().toLowerCase(Locale.ROOT)).apply(ascending);
    }
}
