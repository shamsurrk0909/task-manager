package event;

import model.Task;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Keeps a count of each event type. */
public class AuditTrailListener implements TaskEventListener {
    private final Map<String, Integer> counts = new LinkedHashMap<>();

    @Override
    public synchronized void onEvent(String eventType, Task task) {
        Integer current = counts.get(eventType);
        counts.put(eventType, current == null ? 1 : current + 1);
    }

    public synchronized int getCount(String eventType) {
        Integer c = counts.get(eventType);
        return c == null ? 0 : c;
    }

    public synchronized Map<String, Integer> getCounts() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(counts));
    }
}
