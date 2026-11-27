package repository;

import model.Task;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory TaskRepository written as a thread-safe Singleton
 * (double-checked locking with a volatile instance, synchronized operations).
 */
public final class InMemoryTaskRepository implements TaskRepository {
    private static volatile InMemoryTaskRepository instance;

    private final Map<Integer, Task> tasks = new LinkedHashMap<>();
    private int nextId = 1;

    private InMemoryTaskRepository() { }

    public static InMemoryTaskRepository getInstance() {
        if (instance == null) {
            synchronized (InMemoryTaskRepository.class) {
                if (instance == null) {
                    instance = new InMemoryTaskRepository();
                }
            }
        }
        return instance;
    }

    @Override
    public synchronized Task save(Task task) {
        Task toStore = task;
        if (task.getId() <= 0) {
            toStore = task.toBuilder().id(nextId++).build();
        }
        tasks.put(toStore.getId(), toStore);
        return toStore;
    }

    @Override
    public synchronized Optional<Task> findById(int id) {
        return Optional.ofNullable(tasks.get(id));
    }

    @Override
    public synchronized List<Task> findAll() {
        return new ArrayList<>(tasks.values());
    }

    @Override
    public synchronized List<Task> findByParentId(int parentId) {
        List<Task> result = new ArrayList<>();
        for (Task t : tasks.values()) {
            if (t.getParentId() != null && t.getParentId() == parentId) {
                result.add(t);
            }
        }
        return result;
    }

    @Override
    public synchronized boolean delete(int id) {
        return tasks.remove(id) != null;
    }

    @Override
    public synchronized void clear() {
        tasks.clear();
        nextId = 1;
    }
}
