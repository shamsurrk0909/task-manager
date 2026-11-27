package repository;

import model.Task;

import java.util.List;
import java.util.Optional;

/** Storage abstraction. The service depends on this interface, never on a concrete store (DIP). */
public interface TaskRepository {
    /** Stores a task. A task with id 0 is new: the repository assigns the next id (starting at 1). Returns the stored task. */
    Task save(Task task);

    Optional<Task> findById(int id);

    /** All tasks in insertion order. */
    List<Task> findAll();

    /** All direct subtasks of the given parent. */
    List<Task> findByParentId(int parentId);

    /** Removes one task. Returns true if it existed. */
    boolean delete(int id);

    /** Removes everything and restarts ids at 1 (used by demos and tests). */
    void clear();
}
