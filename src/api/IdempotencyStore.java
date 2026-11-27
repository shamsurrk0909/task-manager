package api;

import java.util.HashMap;
import java.util.Map;

/**
 * Remembers successful responses by idempotency key so that a client retry never
 * creates a duplicate. Singleton (thread-safe: double-checked locking + synchronized methods).
 * Each record keeps the request fingerprint so "same key, different request" can be detected.
 */
public final class IdempotencyStore {
    private static volatile IdempotencyStore instance;

    /** What is remembered for one key. */
    public static final class Record {
        private final String fingerprint;
        private final ApiResponse response;

        private Record(String fingerprint, ApiResponse response) {
            this.fingerprint = fingerprint;
            this.response = response;
        }

        public String getFingerprint() { return fingerprint; }
        public ApiResponse getResponse() { return response; }
    }

    private final Map<String, Record> records = new HashMap<>();

    private IdempotencyStore() { }

    public static IdempotencyStore getInstance() {
        if (instance == null) {
            synchronized (IdempotencyStore.class) {
                if (instance == null) {
                    instance = new IdempotencyStore();
                }
            }
        }
        return instance;
    }

    public synchronized Record find(String key) {
        return records.get(key);
    }

    public synchronized void save(String key, String fingerprint, ApiResponse response) {
        records.put(key, new Record(fingerprint, response));
    }

    public synchronized int size() {
        return records.size();
    }

    public synchronized void clear() {
        records.clear();
    }
}
