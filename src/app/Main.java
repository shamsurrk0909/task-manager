package app;

import api.ApiResponse;
import api.IdempotencyStore;
import api.TaskApi;
import event.AuditTrailListener;
import event.ConsoleLogListener;
import event.TaskEvents;
import model.Task;
import model.TaskQuery;
import model.TaskRequest;
import parser.BreakdownStrategy;
import parser.HttpLlmClient;
import parser.LlmBreakdownStrategy;
import parser.LlmTaskParser;
import parser.ParserFactory;
import parser.TaskParser;
import repository.InMemoryTaskRepository;
import service.TaskService;

/**
 * Walks through every feature and prints each ApiResponse.
 * Run: java -cp out app.Main
 * Without LLM_API_KEY the offline rule-based parsers are used; with it, the real LLM.
 */
public class Main {
    private static final InMemoryTaskRepository REPO = InMemoryTaskRepository.getInstance();
    private static final IdempotencyStore STORE = IdempotencyStore.getInstance();

    public static void main(String[] args) {
        System.out.println("Task Manager started");

        TaskParser parser = ParserFactory.createTaskParser(true);
        BreakdownStrategy breakdown = ParserFactory.createBreakdownStrategy(true);
        System.out.println("Task parser in use:    " + parser.getClass().getSimpleName());
        System.out.println("Breakdown in use:      " + breakdown.getClass().getSimpleName());

        step2Crud(parser, breakdown);
        step3Validation(parser, breakdown);
        step4AiCreation(parser, breakdown);
        step5Subtasks(parser, breakdown);
        step6Idempotency(parser, breakdown);
        step7Queries(parser, breakdown);
        step8Observer(parser, breakdown);

        System.out.println();
        System.out.println("Done. Run the full test suite with: java -cp out app.TestRunner");
    }

    // ------------------------------------------------------------------ steps

    private static void step2Crud(TaskParser parser, BreakdownStrategy breakdown) {
        header("STEP 2 - Task model and CRUD");
        TaskApi api = freshApi(parser, breakdown);

        show("createTask (title, description, completed only)",
                api.createTask(new TaskRequest("Buy milk", "2 litres of milk", "false", null, null), null));
        show("createTask (all fields)",
                api.createTask(new TaskRequest("Write report", "Quarterly numbers", "false", "2026-12-05", "HIGH"), null));
        show("getTask(1)", api.getTask(1));
        show("getTask(99) - unknown id", api.getTask(99));
        show("updateTask(1) - mark completed",
                api.updateTask(1, new TaskRequest("Buy milk", "2 litres of oat milk", "true", null, "LOW")));
        show("updateTask(99) - unknown id",
                api.updateTask(99, new TaskRequest("x", "y", "false", null, null)));
        show("listTasks (default query)", api.listTasks(null));
        printRepo("Repository before delete");
        show("deleteTask(2)", api.deleteTask(2));
        printRepo("Repository after delete");
    }

    private static void step3Validation(TaskParser parser, BreakdownStrategy breakdown) {
        header("STEP 3 - Validation and one consistent error shape");
        TaskApi api = freshApi(parser, breakdown);

        show("empty title", api.createTask(new TaskRequest("", "d", "false", null, null), null));
        show("several problems at once",
                api.createTask(new TaskRequest("  ", "", "maybe", "2026-02-30", "URGENT"), null));
        show("2026-02-30 is not a real date",
                api.createTask(new TaskRequest("t", "d", "false", "2026-02-30", null), null));
        show("2024-02-29 is a real date (leap year)",
                api.createTask(new TaskRequest("Leap day party", "d", "false", "2024-02-29", null), null));
        show("unknown id -> 404 in the same shape", api.getTask(404));
    }

    private static void step4AiCreation(TaskParser parser, BreakdownStrategy breakdown) {
        header("STEP 4 - AI-native task creation");
        TaskApi api = freshApi(parser, breakdown);

        show("createTaskFromText: \"Remind me to pay rent on the 1st of every month\"",
                api.createTaskFromText("Remind me to pay rent on the 1st of every month", null));
        show("createTaskFromText: \"Call mom tomorrow\"", api.createTaskFromText("Call mom tomorrow", null));
        show("createTaskFromText: empty text", api.createTaskFromText("  ", null));
        printRepo("Repository");

        System.out.println("\n-- Missing API key: 503 instead of a crash --");
        TaskApi noKey = freshApi(new LlmTaskParser(new HttpLlmClient(null)), breakdown);
        show("createTaskFromText with LLM parser and no key", noKey.createTaskFromText("Remind me to pay rent", null));

        System.out.println("\n-- Bad model output (FaultyLlmClient): 502 and nothing is saved --");
        for (FaultyLlmClient.Fault fault : new FaultyLlmClient.Fault[] {
                FaultyLlmClient.Fault.EMPTY_TITLE, FaultyLlmClient.Fault.IMPOSSIBLE_DATE,
                FaultyLlmClient.Fault.MALFORMED_TEXT, FaultyLlmClient.Fault.THROWS_IO}) {
            TaskApi faulty = freshApi(ParserFactory.createTaskParser(new FaultyLlmClient(fault)), breakdown);
            show("model fault: " + fault, faulty.createTaskFromText("Remind me to pay rent", null));
            System.out.println("   tasks in repository: " + REPO.findAll().size());
        }

        System.out.println("\n-- Good model output (FakeLlmClient) --");
        FakeLlmClient fake = new FakeLlmClient(
                "{\"title\": \"Pay rent\", \"description\": \"Pay the monthly rent\", "
                        + "\"dueDate\": \"2026-12-01\", \"recurrence\": \"every month\"}");
        TaskApi withFake = freshApi(ParserFactory.createTaskParser(fake), breakdown);
        show("createTaskFromText via FakeLlmClient", withFake.createTaskFromText("pay rent monthly", null));
        System.out.println("   prompt sent to the model:\n" + indent(fake.getLastPrompt()));
    }

    private static void step5Subtasks(TaskParser parser, BreakdownStrategy breakdown) {
        header("STEP 5 - Subtasks and breakdown");
        TaskApi api = freshApi(parser, breakdown);

        show("create parent", api.createTask(
                new TaskRequest("Plan birthday party", "book a venue, send invites and order a cake", "false", null, "HIGH"), null));
        show("createSubtask(1)", api.createSubtask(1, new TaskRequest("Pick a date", "Check with family", "false", null, null)));
        show("listSubtasks(1)", api.listSubtasks(1));
        show("createSubtask on a subtask -> 400", api.createSubtask(2, new TaskRequest("Nope", "nope", "false", null, null)));
        show("breakDownTask on a subtask -> 400", api.breakDownTask(2, null));
        show("breakDownTask(1)", api.breakDownTask(1, null));

        System.out.println("\n-- Invalid model breakdown: 502, none saved --");
        FakeLlmClient partlyBad = new FakeLlmClient("Good one|fine\nThis line has no separator\nAnother good|fine");
        TaskApi bad = freshApi(parser, ParserFactory.createBreakdownStrategy(partlyBad));
        bad.createTask(new TaskRequest("Parent", "d", "false", null, null), null);
        show("breakDownTask with one bad item", bad.breakDownTask(1, null));
        System.out.println("   tasks in repository: " + REPO.findAll().size());

        System.out.println("\n-- Valid LLM-format breakdown (FakeLlmClient) --");
        FakeLlmClient good = new FakeLlmClient("Book venue|Find and book a place\nSend invites|Email all guests\nOrder cake|Pick a bakery");
        TaskApi fakeApi = freshApi(parser, ParserFactory.createBreakdownStrategy(good));
        fakeApi.createTask(new TaskRequest("Plan party", "d", "false", null, "HIGH"), null);
        show("breakDownTask via FakeLlmClient", fakeApi.breakDownTask(1, null));
        System.out.println("   prompt sent to the model:\n"
                + indent(LlmBreakdownStrategy.buildPrompt(REPO.findById(1).get())));

        System.out.println("\n-- Deleting a parent deletes its subtasks --");
        printRepo("Repository BEFORE deleteTask(1)");
        show("deleteTask(1)", fakeApi.deleteTask(1));
        printRepo("Repository AFTER deleteTask(1)");
    }

    private static void step6Idempotency(TaskParser parser, BreakdownStrategy breakdown) {
        header("STEP 6 - Idempotent creation");
        TaskApi api = freshApi(parser, breakdown);
        TaskRequest rent = new TaskRequest("Pay rent", "Monthly rent", "false", null, null);

        show("createTask, key=order-1 (first call)", api.createTask(rent, "order-1"));
        show("createTask, key=order-1 (retry) -> stored response", api.createTask(rent, "order-1"));
        printRepo("Repository after two calls with the same key");
        show("same key, different request -> 422",
                api.createTask(new TaskRequest("Pay electricity", "Monthly", "false", null, null), "order-1"));
        show("invalid request with key=order-2 (not stored)",
                api.createTask(new TaskRequest("", "d", "false", null, null), "order-2"));
        show("retry key=order-2 with fixed input", api.createTask(rent, "order-2"));
        printRepo("Repository");

        System.out.println("\n-- createTaskFromText does not call the model twice --");
        FakeLlmClient fake = new FakeLlmClient(
                "{\"title\": \"Dentist\", \"description\": \"Dentist appointment\", \"dueDate\": null, \"recurrence\": null}");
        TaskApi fakeApi = freshApi(ParserFactory.createTaskParser(fake), breakdown);
        fakeApi.createTaskFromText("dentist appointment", "text-1");
        fakeApi.createTaskFromText("dentist appointment", "text-1");
        System.out.println("   model calls: " + fake.getCallCount() + " (expected 1)");
        printRepo("Repository");
    }

    private static void step7Queries(TaskParser parser, BreakdownStrategy breakdown) {
        header("STEP 7 - Filtering, search, sorting, pagination");
        TaskApi api = freshApi(parser, breakdown);
        api.createTask(new TaskRequest("Write report", "Quarterly numbers", "false", "2026-12-05", "HIGH"), null);
        api.createTask(new TaskRequest("Buy groceries", "Milk and bread", "true", "2026-12-01", "LOW"), null);
        api.createTask(new TaskRequest("Call Mom", "Ask about the report", "false", null, "MEDIUM"), null);
        api.createTask(new TaskRequest("Fix report typo", "Page 3", "true", "2026-11-30", "HIGH"), null);
        api.createTask(new TaskRequest("Plan holiday", "Flights and hotel", "false", "2027-01-10", "MEDIUM"), null);
        api.createTask(new TaskRequest("Pay rent", "Monthly", "false", "2026-12-01", "HIGH"), null);

        brief("completed=true", api.listTasks(TaskQuery.builder().completed(true).build()));
        brief("priority=HIGH", api.listTasks(TaskQuery.builder().priority("HIGH").build()));
        brief("search=REPORT (case-insensitive)", api.listTasks(TaskQuery.builder().search("REPORT").build()));
        brief("sortBy=dueDate order=asc", api.listTasks(TaskQuery.builder().sortBy("dueDate").order("asc").build()));
        brief("sortBy=createdAt order=desc", api.listTasks(TaskQuery.builder().sortBy("createdAt").order("desc").build()));
        brief("pageSize=4 page=2", api.listTasks(TaskQuery.builder().pageSize(4).page(2).build()));
        brief("page=9 (beyond the last page)", api.listTasks(TaskQuery.builder().pageSize(4).page(9).build()));
        brief("ALL TOGETHER: open + HIGH + search 'r' + dueDate desc + pageSize 1 + page 1",
                api.listTasks(TaskQuery.builder().completed(false).priority("HIGH").search("r")
                        .sortBy("dueDate").order("desc").pageSize(1).page(1).build()));
        show("invalid query (priority, page)", api.listTasks(TaskQuery.builder().priority("URGENT").page(0).build()));
        brief("listByPriority(\"LOW\")", api.listByPriority("LOW"));
        show("listByPriority(\"URGENT\") -> 400", api.listByPriority("URGENT"));
    }

    private static void step8Observer(TaskParser parser, BreakdownStrategy breakdown) {
        header("STEP 8 - Events (Observer)");
        REPO.clear();
        STORE.clear();
        ConsoleLogListener console = new ConsoleLogListener();
        AuditTrailListener audit = new AuditTrailListener();
        TaskService service = new TaskService(REPO, parser, breakdown);
        service.addListener(console);
        service.addListener(audit);
        TaskApi api = new TaskApi(service, STORE);

        System.out.println("-- both listeners attached --");
        api.createTask(new TaskRequest("Write report", "d", "false", null, null), null);
        api.updateTask(1, new TaskRequest("Write report", "d", "true", null, null));
        api.createSubtask(1, new TaskRequest("Proofread", "d", "false", null, null));
        api.deleteTask(1);

        System.out.println("-- ConsoleLogListener removed: only the audit trail keeps counting --");
        service.removeListener(console);
        api.createTask(new TaskRequest("Silent task", "d", "false", null, null), null);
        System.out.println("  (nothing was logged for the last create)");

        System.out.println("Audit trail counts: " + audit.getCounts());
        System.out.println("  CREATED=" + audit.getCount(TaskEvents.CREATED)
                + " UPDATED=" + audit.getCount(TaskEvents.UPDATED)
                + " COMPLETED=" + audit.getCount(TaskEvents.COMPLETED)
                + " DELETED=" + audit.getCount(TaskEvents.DELETED));
    }

    // ------------------------------------------------------------------ helpers

    /** Clears the singleton stores and wires a new service + api (dependencies are injected). */
    private static TaskApi freshApi(TaskParser parser, BreakdownStrategy breakdown) {
        REPO.clear();
        STORE.clear();
        return new TaskApi(new TaskService(REPO, parser, breakdown), STORE);
    }

    private static void header(String title) {
        System.out.println();
        System.out.println("==================================================================");
        System.out.println(title);
        System.out.println("==================================================================");
    }

    private static void show(String label, ApiResponse response) {
        System.out.println();
        System.out.println(">>> " + label);
        System.out.println("HTTP " + response.getStatus());
        System.out.println(response.toPrettyJson());
    }

    /** Compact one-line-per-task view of a list response. */
    @SuppressWarnings("unchecked")
    private static void brief(String label, ApiResponse response) {
        System.out.println();
        System.out.println(">>> " + label + "  -> HTTP " + response.getStatus());
        java.util.Map<String, Object> body = (java.util.Map<String, Object>) response.getBody();
        java.util.List<Object> items = (java.util.List<Object>) body.get("items");
        for (Object o : items) {
            java.util.Map<String, Object> t = (java.util.Map<String, Object>) o;
            System.out.println("    #" + t.get("id") + " " + t.get("title") + " | completed=" + t.get("completed")
                    + " | due=" + t.get("dueDate") + " | " + t.get("priority"));
        }
        System.out.println("    (" + items.size() + " item(s)"
                + (body.containsKey("totalPages") ? ", page " + body.get("page") + " of " + body.get("totalPages")
                + ", totalItems=" + body.get("totalItems") : "") + ")");
    }

    private static void printRepo(String label) {
        System.out.println();
        System.out.println(label + " (" + REPO.findAll().size() + " task(s)):");
        if (REPO.findAll().isEmpty()) {
            System.out.println("    (empty)");
        }
        for (Task t : REPO.findAll()) {
            System.out.println("    #" + t.getId() + (t.isSubtask() ? " (subtask of #" + t.getParentId() + ") " : " ")
                    + t.getTitle() + " | completed=" + t.isCompleted() + " | due=" + t.getDueDate() + " | " + t.getPriority());
        }
    }

    private static String indent(String text) {
        return "     | " + text.replace("\n", "\n     | ");
    }
}
