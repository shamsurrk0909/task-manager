package app;

import api.ApiResponse;
import api.IdempotencyStore;
import api.TaskApi;
import event.AuditTrailListener;
import event.TaskEventListener;
import event.TaskEvents;
import model.DateUtil;
import model.Task;
import model.TaskQuery;
import model.TaskRequest;
import parser.HttpLlmClient;
import parser.LlmBreakdownStrategy;
import parser.LlmTaskParser;
import parser.ParsedTask;
import parser.ParserFactory;
import parser.RuleBasedBreakdownStrategy;
import parser.RuleBasedTaskParser;
import parser.SimpleJson;
import repository.InMemoryTaskRepository;
import service.TaskService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Self-contained test runner (no test library, no API key, no internet).
 * Prints PASS or FAIL per case and exits with code 1 if anything failed.
 * "Today" is fixed to 2026-11-26 so relative dates are predictable.
 *
 * Run: java -cp out app.TestRunner
 */
public class TestRunner {
    private static int passed = 0;
    private static int failed = 0;

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);
    private static final InMemoryTaskRepository REPO = InMemoryTaskRepository.getInstance();
    private static final IdempotencyStore STORE = IdempotencyStore.getInstance();

    private static TaskService service;
    private static TaskApi api;

    // ================================================================ helpers

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("PASS  " + name);
        } else {
            failed++;
            System.out.println("FAIL  " + name);
        }
    }

    private static void checkEquals(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("      expected <" + expected + "> but was <" + actual + ">");
        }
        check(name, ok);
    }

    /** Fresh stores and a fresh service/api wired with the given strategies. */
    private static void setUp(parser.TaskParser p, parser.BreakdownStrategy b, TaskEventListener... listeners) {
        REPO.clear();
        STORE.clear();
        service = new TaskService(REPO, p, b, CLOCK);
        for (TaskEventListener l : listeners) {
            service.addListener(l);
        }
        api = new TaskApi(service, STORE);
    }

    private static void setUpOffline() {
        setUp(new RuleBasedTaskParser(), new RuleBasedBreakdownStrategy());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> body(ApiResponse r) {
        return (Map<String, Object>) r.getBody();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> error(ApiResponse r) {
        return (Map<String, Object>) body(r).get("error");
    }

    private static String errorCode(ApiResponse r) {
        return r.isSuccess() ? null : (String) error(r).get("code");
    }

    @SuppressWarnings("unchecked")
    private static List<Object> details(ApiResponse r) {
        return (List<Object>) error(r).get("details");
    }

    @SuppressWarnings("unchecked")
    private static List<Object> items(ApiResponse r) {
        return (List<Object>) body(r).get("items");
    }

    @SuppressWarnings("unchecked")
    private static Object field(Object item, String name) {
        return ((Map<String, Object>) item).get(name);
    }

    private static List<Integer> ids(ApiResponse r) {
        List<Integer> result = new ArrayList<>();
        for (Object o : items(r)) {
            result.add(((Number) field(o, "id")).intValue());
        }
        return result;
    }

    private static boolean detailMentions(ApiResponse r, String fieldName) {
        for (Object d : details(r)) {
            if (fieldName.equals(field(d, "field"))) return true;
        }
        return false;
    }

    private static TaskRequest req(String title, String description, String completed, String due, String priority) {
        return new TaskRequest(title, description, completed, due, priority);
    }

    private static ApiResponse create(String title, String due, String priority, String completed) {
        return api.createTask(req(title, "Description of " + title, completed, due, priority), null);
    }

    // ================================================================ main

    public static void main(String[] args) {
        crudAndValidation();
        errorShape();
        subtasks();
        breakdown();
        aiCreation();
        aiFailures();
        idempotency();
        queries();
        observer();
        infrastructure();

        System.out.println();
        System.out.println("==== " + passed + " passed, " + failed + " failed ====");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ================================================================ groups

    private static void crudAndValidation() {
        System.out.println("\n--- CRUD and validation ---");
        setUpOffline();

        ApiResponse r = api.createTask(req("Buy milk", "2 litres", "false", null, null), null);
        checkEquals("create returns 201", 201, r.getStatus());
        checkEquals("first id is 1", 1, ((Number) body(r).get("id")).intValue());
        checkEquals("default priority is MEDIUM", "MEDIUM", body(r).get("priority"));
        checkEquals("completed false", false, body(r).get("completed"));
        check("createdAt is set", ((Number) body(r).get("createdAt")).longValue() > 0);
        check("parentId is null", body(r).get("parentId") == null);
        checkEquals("second id is 2", 2, ((Number) body(create("Second", null, null, "false")).get("id")).intValue());

        r = api.createTask(req("  Trim me  ", "  spaced  ", "true", "2024-02-29", "high"), null);
        checkEquals("title is trimmed", "Trim me", body(r).get("title"));
        checkEquals("lowercase priority accepted", "HIGH", body(r).get("priority"));
        checkEquals("leap day 2024-02-29 accepted", 201, r.getStatus());

        r = api.createTask(req("", "d", "false", null, null), null);
        checkEquals("empty title -> 400", 400, r.getStatus());
        checkEquals("empty title code", "VALIDATION_ERROR", errorCode(r));
        checkEquals("empty title issue text", "must not be empty", field(details(r).get(0), "issue"));
        checkEquals("empty title field", "title", field(details(r).get(0), "field"));
        check("null title -> 400", api.createTask(req(null, "d", "false", null, null), null).getStatus() == 400);
        check("blank title -> 400", api.createTask(req("   ", "d", "false", null, null), null).getStatus() == 400);
        check("blank description -> 400", api.createTask(req("t", "   ", "false", null, null), null).getStatus() == 400);
        check("null request -> 400", api.createTask(null, null).getStatus() == 400);

        check("completed 'TRUE' rejected", api.createTask(req("t", "d", "TRUE", null, null), null).getStatus() == 400);
        check("completed 'yes' rejected", api.createTask(req("t", "d", "yes", null, null), null).getStatus() == 400);
        check("completed '' rejected", api.createTask(req("t", "d", "", null, null), null).getStatus() == 400);
        check("completed null defaults to false", api.createTask(req("t", "d", null, null, null), null).getStatus() == 201);

        check("2026-02-30 rejected", api.createTask(req("t", "d", "false", "2026-02-30", null), null).getStatus() == 400);
        check("2025-02-29 rejected (not leap)", api.createTask(req("t", "d", "false", "2025-02-29", null), null).getStatus() == 400);
        check("1900-02-29 rejected (century rule)", api.createTask(req("t", "d", "false", "1900-02-29", null), null).getStatus() == 400);
        check("2000-02-29 accepted (400-year rule)", api.createTask(req("t", "d", "false", "2000-02-29", null), null).getStatus() == 201);
        check("2026-04-31 rejected", api.createTask(req("t", "d", "false", "2026-04-31", null), null).getStatus() == 400);
        check("2026-13-01 rejected", api.createTask(req("t", "d", "false", "2026-13-01", null), null).getStatus() == 400);
        check("2026-1-5 (bad format) rejected", api.createTask(req("t", "d", "false", "2026-1-5", null), null).getStatus() == 400);
        check("empty dueDate string rejected", api.createTask(req("t", "d", "false", "", null), null).getStatus() == 400);
        check("priority URGENT rejected", api.createTask(req("t", "d", "false", null, "URGENT"), null).getStatus() == 400);

        r = api.createTask(req("", "", "maybe", "2026-02-30", "URGENT"), null);
        checkEquals("several problems reported together", 5, details(r).size());

        checkEquals("get existing -> 200", 200, api.getTask(1).getStatus());
        r = api.getTask(999);
        checkEquals("get unknown -> 404", 404, r.getStatus());
        checkEquals("get unknown code", "NOT_FOUND", errorCode(r));
        checkEquals("get id 0 -> 404", 404, api.getTask(0).getStatus());
        checkEquals("get id -5 -> 404", 404, api.getTask(-5).getStatus());

        long createdAt = ((Number) body(api.getTask(1)).get("createdAt")).longValue();
        r = api.updateTask(1, req("Buy oat milk", "3 litres", "true", "2026-12-01", "LOW"));
        checkEquals("update -> 200", 200, r.getStatus());
        checkEquals("update changes title", "Buy oat milk", body(r).get("title"));
        checkEquals("update keeps id", 1, ((Number) body(r).get("id")).intValue());
        checkEquals("update keeps createdAt", createdAt, ((Number) body(r).get("createdAt")).longValue());
        checkEquals("update unknown -> 404", 404, api.updateTask(999, req("t", "d", "false", null, null)).getStatus());
        checkEquals("update invalid -> 400", 400, api.updateTask(1, req("", "d", "false", null, null)).getStatus());
        checkEquals("failed update changed nothing", "Buy oat milk", body(api.getTask(1)).get("title"));

        int before = REPO.findAll().size();
        checkEquals("delete -> 200", 200, api.deleteTask(2).getStatus());
        checkEquals("deleted task is gone", 404, api.getTask(2).getStatus());
        checkEquals("repo shrank by one", before - 1, REPO.findAll().size());
        checkEquals("delete unknown -> 404", 404, api.deleteTask(2).getStatus());
        checkEquals("list -> 200", 200, api.listTasks(null).getStatus());
    }

    private static void errorShape() {
        System.out.println("\n--- One consistent error shape ---");
        setUpOffline();
        ApiResponse[] errors = {
                api.createTask(req("", "d", "false", null, null), null),
                api.getTask(404),
                api.createTaskFromText("", null),
                api.createSubtask(404, req("t", "d", "false", null, null)),
                api.listTasks(TaskQuery.builder().page(0).build())
        };
        boolean shapeOk = true;
        for (ApiResponse e : errors) {
            Map<String, Object> b = body(e);
            Map<String, Object> err = error(e);
            shapeOk &= b.size() == 1 && b.containsKey("error")
                    && err.get("code") instanceof String
                    && err.get("message") instanceof String
                    && err.get("details") instanceof List;
        }
        check("every error is {error:{code:String,message:String,details:List}}", shapeOk);
        checkEquals("validation message", "Validation failed", error(errors[0]).get("message"));

        // the JSON that clients see must parse back to the same structure
        Map<String, Object> parsed = SimpleJson.parseObject(errors[0].toJson());
        checkEquals("error JSON round-trips", body(errors[0]), parsed);

        // unexpected failure -> 500 in the same shape (service that blows up)
        TaskService broken = new TaskService(REPO, new RuleBasedTaskParser(), new RuleBasedBreakdownStrategy(), CLOCK) {
            @Override
            public Task getTask(int id) {
                throw new IllegalStateException("boom");
            }
        };
        ApiResponse r = new TaskApi(broken, STORE).getTask(1);
        checkEquals("unexpected exception -> 500", 500, r.getStatus());
        checkEquals("500 code", "INTERNAL_ERROR", errorCode(r));
        check("500 does not leak the internal message", !r.toJson().contains("boom"));
    }

    private static void subtasks() {
        System.out.println("\n--- Subtasks ---");
        setUpOffline();
        create("Parent", null, null, "false");

        ApiResponse r = api.createSubtask(1, req("Child A", "first", "false", null, null));
        checkEquals("create subtask -> 201", 201, r.getStatus());
        checkEquals("subtask has parentId", 1, ((Number) body(r).get("parentId")).intValue());
        api.createSubtask(1, req("Child B", "second", "false", null, null));

        r = api.listSubtasks(1);
        checkEquals("list subtasks -> 200", 200, r.getStatus());
        checkEquals("two subtasks listed", 2, items(r).size());
        checkEquals("subtasks of a leaf are empty", 0, items(api.listSubtasks(2)).size());
        checkEquals("subtasks of unknown parent -> 404", 404, api.listSubtasks(99).getStatus());
        checkEquals("subtask of unknown parent -> 404", 404, api.createSubtask(99, req("x", "y", "false", null, null)).getStatus());

        r = api.createSubtask(2, req("Grandchild", "nope", "false", null, null));
        checkEquals("subtask of a subtask -> 400", 400, r.getStatus());
        checkEquals("subtask of a subtask code", "VALIDATION_ERROR", errorCode(r));
        checkEquals("invalid subtask body -> 400", 400, api.createSubtask(1, req("", "x", "false", null, null)).getStatus());
        checkEquals("break down a subtask -> 400", 400, api.breakDownTask(2, null).getStatus());

        // delete a single subtask leaves the parent alone
        api.deleteTask(3);
        check("deleting one subtask keeps parent and sibling", REPO.findById(1).isPresent() && REPO.findById(2).isPresent());

        api.createSubtask(1, req("Child C", "third", "false", null, null));
        create("Unrelated", null, null, "false");
        int before = REPO.findAll().size();
        r = api.deleteTask(1);
        checkEquals("delete parent -> 200", 200, r.getStatus());
        checkEquals("parent + its subtasks removed", before - 3, REPO.findAll().size());
        check("unrelated task survives", REPO.findById(5).isPresent());
        check("no orphan subtasks remain", REPO.findByParentId(1).isEmpty());
    }

    private static void breakdown() {
        System.out.println("\n--- Breakdown ---");
        FakeLlmClient good = new FakeLlmClient("Book venue|Find and book a place\n- Send invites|Email all guests\n3. Order cake|Pick a bakery");
        setUp(new RuleBasedTaskParser(), ParserFactory.createBreakdownStrategy(good));
        create("Plan party", null, "HIGH", "false");

        ApiResponse r = api.breakDownTask(1, null);
        checkEquals("breakdown -> 201", 201, r.getStatus());
        checkEquals("3 subtasks created", 3, items(r).size());
        checkEquals("subtasks point at parent", 1, ((Number) field(items(r).get(0), "parentId")).intValue());
        checkEquals("subtasks inherit priority", "HIGH", field(items(r).get(0), "priority"));
        checkEquals("bullets/numbering tolerated", "Send invites", field(items(r).get(1), "title"));
        checkEquals("repo holds parent + 3", 4, REPO.findAll().size());

        FakeLlmClient partlyBad = new FakeLlmClient("Good one|fine\nBad line with no separator\nAnother good|fine");
        setUp(new RuleBasedTaskParser(), ParserFactory.createBreakdownStrategy(partlyBad));
        create("Parent", null, null, "false");
        r = api.breakDownTask(1, null);
        checkEquals("one invalid item -> 502", 502, r.getStatus());
        checkEquals("502 code", "BAD_GATEWAY", errorCode(r));
        checkEquals("nothing saved when any item is invalid", 1, REPO.findAll().size());
        check("details point at the bad item", detailMentions(r, "subtasks[1].description"));

        for (FaultyLlmClient.Fault f : FaultyLlmClient.Fault.values()) {
            FaultyLlmClient faulty = new FaultyLlmClient(f);
            setUp(new RuleBasedTaskParser(), ParserFactory.createBreakdownStrategy(faulty));
            create("Parent", null, null, "false");
            r = api.breakDownTask(1, null);
            checkEquals("breakdown with " + f + " -> 502", 502, r.getStatus());
            checkEquals("breakdown with " + f + " saves nothing", 1, REPO.findAll().size());
        }

        FakeLlmClient unused = new FakeLlmClient("A|b");
        setUp(new RuleBasedTaskParser(), ParserFactory.createBreakdownStrategy(unused));
        create("Parent", null, null, "false");
        api.createSubtask(1, req("Child", "c", "false", null, null));
        api.breakDownTask(2, null);
        checkEquals("model is not called for a subtask", 0, unused.getCallCount());
        checkEquals("breakdown unknown id -> 404", 404, api.breakDownTask(77, null).getStatus());

        setUp(new RuleBasedTaskParser(), new LlmBreakdownStrategy(new HttpLlmClient(null)));
        create("Parent", null, null, "false");
        r = api.breakDownTask(1, null);
        checkEquals("missing API key -> 503", 503, r.getStatus());
        checkEquals("503 code", "SERVICE_UNAVAILABLE", errorCode(r));

        setUpOffline();
        api.createTask(req("Party", "buy balloons, send invites and order cake.", "false", null, null), null);
        r = api.breakDownTask(1, null);
        checkEquals("rule-based breakdown -> 201", 201, r.getStatus());
        checkEquals("rule-based finds 3 parts", 3, items(r).size());
        checkEquals("rule-based capitalises", "Buy balloons", field(items(r).get(0), "title"));
        checkEquals("rule-based strips 'and' and the dot", "Order cake", field(items(r).get(2), "title"));
    }

    private static void aiCreation() {
        System.out.println("\n--- AI task creation (fake model) ---");
        FakeLlmClient fake = new FakeLlmClient(
                "{\"title\": \"Pay rent\", \"description\": \"Pay the monthly rent\", \"dueDate\": \"2026-12-01\", \"recurrence\": \"every month\"}");
        setUp(ParserFactory.createTaskParser(fake), new RuleBasedBreakdownStrategy());
        ApiResponse r = api.createTaskFromText("Remind me to pay rent on the 1st of every month", null);
        checkEquals("fromText -> 201", 201, r.getStatus());
        checkEquals("title from model", "Pay rent", body(r).get("title"));
        checkEquals("dueDate from model", "2026-12-01", body(r).get("dueDate"));
        check("recurrence kept in description", String.valueOf(body(r).get("description")).contains("every month"));
        check("prompt contains today's date", fake.getLastPrompt().contains("2026-11-26"));
        check("prompt contains the user text", fake.getLastPrompt().contains("pay rent on the 1st"));

        FakeLlmClient fenced = new FakeLlmClient(
                "Here you go:\n```json\n{\"title\": \"Call Sam\", \"description\": \"Call Sam\", \"dueDate\": null, \"recurrence\": null}\n```");
        setUp(ParserFactory.createTaskParser(fenced), new RuleBasedBreakdownStrategy());
        r = api.createTaskFromText("call sam", null);
        checkEquals("code-fenced JSON is tolerated", 201, r.getStatus());
        check("null dueDate stays null", body(r).get("dueDate") == null);

        System.out.println("\n--- AI task creation (mocked parser: input/output pairs) ---");
        FakeTaskParser mock = new FakeTaskParser()
                .when("pay rent monthly", new ParsedTask("Pay rent", "Pay the rent", "2026-12-01", "monthly"))
                .when("bad date", new ParsedTask("Dentist", "Dentist visit", "2026-02-30", null))
                .when("no title", new ParsedTask("  ", "Something", null, null));
        setUp(mock, new RuleBasedBreakdownStrategy());
        r = api.createTaskFromText("pay rent monthly", null);
        checkEquals("mocked parser -> 201", 201, r.getStatus());
        checkEquals("mocked parser title", "Pay rent", body(r).get("title"));
        check("mocked recurrence 'monthly' kept", String.valueOf(body(r).get("description")).contains("monthly"));
        r = api.createTaskFromText("bad date", null);
        checkEquals("mocked impossible date (30 Feb) -> 502", 502, r.getStatus());
        check("30 Feb reported on dueDate", detailMentions(r, "dueDate"));
        checkEquals("mocked empty title -> 502", 502, api.createTaskFromText("no title", null).getStatus());
        checkEquals("unknown text -> 502", 502, api.createTaskFromText("something else", null).getStatus());
        checkEquals("only the valid mock created a task", 1, REPO.findAll().size());

        System.out.println("\n--- AI task creation (rule-based, offline) ---");
        setUpOffline();
        r = api.createTaskFromText("Remind me to pay rent on the 1st of every month", null);
        checkEquals("rule-based -> 201", 201, r.getStatus());
        checkEquals("rule-based title", "Pay rent", body(r).get("title"));
        checkEquals("rule-based 1st -> next 1st", "2026-12-01", body(r).get("dueDate"));
        check("rule-based recurrence kept", String.valueOf(body(r).get("description")).contains("every month"));

        r = api.createTaskFromText("Call mom tomorrow", null);
        checkEquals("'tomorrow' resolved", "2026-11-27", body(r).get("dueDate"));
        checkEquals("title without the date word", "Call mom", body(r).get("title"));
        r = api.createTaskFromText("Submit report on Friday", null);
        checkEquals("next Friday after Thu 2026-11-26", "2026-11-27", body(r).get("dueDate"));
        r = api.createTaskFromText("Water plants in 3 days", null);
        checkEquals("'in 3 days'", "2026-11-29", body(r).get("dueDate"));
        r = api.createTaskFromText("Pay tax on the 26th", null);
        checkEquals("ordinal equal to today is today", "2026-11-26", body(r).get("dueDate"));
        r = api.createTaskFromText("Review budget on the 31st", null);
        checkEquals("31st skips the 30-day month", "2026-12-31", body(r).get("dueDate"));
        r = api.createTaskFromText("Just a plain note", null);
        check("no date -> null dueDate", r.getStatus() == 201 && body(r).get("dueDate") == null);
        checkEquals("empty text -> 400", 400, api.createTaskFromText("   ", null).getStatus());
        checkEquals("null text -> 400", 400, api.createTaskFromText(null, null).getStatus());
    }

    private static void aiFailures() {
        System.out.println("\n--- Never trust the model: bad output, failures, missing key ---");
        for (FaultyLlmClient.Fault f : FaultyLlmClient.Fault.values()) {
            FaultyLlmClient faulty = new FaultyLlmClient(f);
            setUp(ParserFactory.createTaskParser(faulty), new RuleBasedBreakdownStrategy());
            ApiResponse r = api.createTaskFromText("Remind me to pay rent", null);
            checkEquals(f + " -> 502", 502, r.getStatus());
            checkEquals(f + " -> error code", "BAD_GATEWAY", errorCode(r));
            checkEquals(f + " saves nothing", 0, REPO.findAll().size());
            checkEquals(f + " model called once", 1, faulty.getCallCount());
        }

        FaultyLlmClient emptyTitle = new FaultyLlmClient(FaultyLlmClient.Fault.EMPTY_TITLE);
        setUp(ParserFactory.createTaskParser(emptyTitle), new RuleBasedBreakdownStrategy());
        check("empty title reported in details", detailMentions(api.createTaskFromText("x", null), "title"));
        FaultyLlmClient badDate = new FaultyLlmClient(FaultyLlmClient.Fault.IMPOSSIBLE_DATE);
        setUp(ParserFactory.createTaskParser(badDate), new RuleBasedBreakdownStrategy());
        check("impossible date reported in details", detailMentions(api.createTaskFromText("x", null), "dueDate"));
        FaultyLlmClient wrongType = new FaultyLlmClient(FaultyLlmClient.Fault.WRONG_TYPE);
        setUp(ParserFactory.createTaskParser(wrongType), new RuleBasedBreakdownStrategy());
        check("wrong type reported in details", detailMentions(api.createTaskFromText("x", null), "title"));

        setUp(new LlmTaskParser(new HttpLlmClient(null)), new RuleBasedBreakdownStrategy());
        ApiResponse r = api.createTaskFromText("Remind me to pay rent", null);
        checkEquals("missing API key -> 503", 503, r.getStatus());
        checkEquals("503 code", "SERVICE_UNAVAILABLE", errorCode(r));
        check("503 uses the error shape", body(r).size() == 1 && details(r) != null);
        checkEquals("503 saves nothing", 0, REPO.findAll().size());
        check("blank key counts as missing", new HttpLlmClient("   ") != null
                && new LlmTaskParser(new HttpLlmClient("   ")) != null);
        setUp(new LlmTaskParser(new HttpLlmClient("  ")), new RuleBasedBreakdownStrategy());
        checkEquals("blank API key -> 503", 503, api.createTaskFromText("x", null).getStatus());
    }

    private static void idempotency() {
        System.out.println("\n--- Idempotency ---");
        setUpOffline();
        TaskRequest same = req("Pay rent", "Monthly", "false", null, null);
        ApiResponse first = api.createTask(same, "key-1");
        ApiResponse second = api.createTask(req("Pay rent", "Monthly", "false", null, null), "key-1");
        checkEquals("first call -> 201", 201, first.getStatus());
        checkEquals("retry -> same status", 201, second.getStatus());
        checkEquals("retry returns the same body", first.toJson(), second.toJson());
        checkEquals("only one task exists", 1, REPO.findAll().size());

        ApiResponse conflict = api.createTask(req("Different", "Monthly", "false", null, null), "key-1");
        checkEquals("same key, different request -> 422", 422, conflict.getStatus());
        checkEquals("422 code", "CONFLICT", errorCode(conflict));
        checkEquals("conflict created nothing", 1, REPO.findAll().size());

        checkEquals("subtle difference (priority) -> 422", 422,
                api.createTask(req("Pay rent", "Monthly", "false", null, "HIGH"), "key-1").getStatus());

        // errors are not stored: fix the input and retry with the same key
        ApiResponse bad = api.createTask(req("", "d", "false", null, null), "key-2");
        checkEquals("invalid request -> 400", 400, bad.getStatus());
        check("failed response is not stored", STORE.find("key-2") == null);
        ApiResponse fixed = api.createTask(req("Fixed", "d", "false", null, null), "key-2");
        checkEquals("retry with fixed input and same key -> 201", 201, fixed.getStatus());

        // null / blank keys never deduplicate
        int before = REPO.findAll().size();
        api.createTask(same, null);
        api.createTask(same, null);
        api.createTask(same, "  ");
        checkEquals("null and blank keys create every time", before + 3, REPO.findAll().size());

        // same key used for a different operation
        checkEquals("same key, different operation -> 422", 422, api.breakDownTask(1, "key-1").getStatus());

        // fromText: the parser must not be called again
        FakeLlmClient fake = new FakeLlmClient(
                "{\"title\": \"Pay rent\", \"description\": \"Pay it\", \"dueDate\": null, \"recurrence\": null}");
        setUp(ParserFactory.createTaskParser(fake), new RuleBasedBreakdownStrategy());
        ApiResponse a = api.createTaskFromText("pay rent", "text-1");
        ApiResponse b = api.createTaskFromText("pay rent", "text-1");
        checkEquals("fromText retry returns stored response", a.toJson(), b.toJson());
        checkEquals("fake model called only once", 1, fake.getCallCount());
        checkEquals("only one task from fromText", 1, REPO.findAll().size());
        checkEquals("fromText same key, other text -> 422", 422, api.createTaskFromText("different", "text-1").getStatus());
        checkEquals("conflict did not call the model", 1, fake.getCallCount());

        // a failed AI call is not stored, so a retry may succeed
        FaultyLlmClient faulty = new FaultyLlmClient(FaultyLlmClient.Fault.THROWS_IO);
        setUp(ParserFactory.createTaskParser(faulty), new RuleBasedBreakdownStrategy());
        api.createTaskFromText("pay rent", "text-2");
        api.createTaskFromText("pay rent", "text-2");
        checkEquals("failures are retried (model called again)", 2, faulty.getCallCount());

        // breakdown idempotency
        FakeLlmClient lines = new FakeLlmClient("One|first\nTwo|second");
        setUp(new RuleBasedTaskParser(), ParserFactory.createBreakdownStrategy(lines));
        create("Parent", null, null, "false");
        api.breakDownTask(1, "bd-1");
        ApiResponse again = api.breakDownTask(1, "bd-1");
        checkEquals("breakdown retry -> same status", 201, again.getStatus());
        checkEquals("breakdown created only 2 subtasks", 3, REPO.findAll().size());
        checkEquals("breakdown model called once", 1, lines.getCallCount());

        // concurrency: many threads, same key, one task
        setUpOffline();
        AtomicInteger created = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            Thread t = new Thread(() -> {
                if (api.createTask(req("Race", "same", "false", null, null), "race-key").getStatus() == 201) {
                    created.incrementAndGet();
                }
            });
            threads.add(t);
            t.start();
        }
        for (Thread t : threads) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        checkEquals("16 concurrent retries create exactly one task", 1, REPO.findAll().size());
        checkEquals("all 16 callers got a 201", 16, created.get());
    }

    private static void queries() {
        System.out.println("\n--- Filtering, search, sorting, pagination ---");
        setUpOffline();
        create("Write report", "2026-12-05", "HIGH", "false");      // 1
        create("Buy groceries", "2026-12-01", "LOW", "true");       // 2
        create("Call Mom", null, "MEDIUM", "false");                // 3
        create("Fix REPORT typo", "2026-11-30", "HIGH", "true");    // 4
        create("Plan holiday", "2027-01-10", "MEDIUM", "false");    // 5
        create("Pay rent", "2026-12-01", "HIGH", "false");          // 6
        api.updateTask(3, req("Call Mom", "Phone call about report", "false", null, "MEDIUM"));

        checkEquals("default list returns everything", 6, items(api.listTasks(null)).size());
        checkEquals("completed=true", List.of(2, 4), ids(api.listTasks(TaskQuery.builder().completed(true).build())));
        checkEquals("completed=false", List.of(1, 3, 5, 6), ids(api.listTasks(TaskQuery.builder().completed(false).build())));
        checkEquals("priority=HIGH", List.of(1, 4, 6), ids(api.listTasks(TaskQuery.builder().priority("HIGH").build())));
        checkEquals("priority is case-insensitive", List.of(2), ids(api.listTasks(TaskQuery.builder().priority("low").build())));
        checkEquals("search is case-insensitive (title)", List.of(2), ids(api.listTasks(TaskQuery.builder().search("GROCER").build())));
        checkEquals("search matches title or description", List.of(1, 3, 4),
                ids(api.listTasks(TaskQuery.builder().search("report").build())));
        checkEquals("search without matches", 0, items(api.listTasks(TaskQuery.builder().search("zzz").build())).size());

        checkEquals("sort dueDate asc (nulls last)", List.of(4, 2, 6, 1, 5, 3),
                ids(api.listTasks(TaskQuery.builder().sortBy("dueDate").order("asc").build())));
        checkEquals("sort dueDate desc (nulls still last)", List.of(5, 1, 2, 6, 4, 3),
                ids(api.listTasks(TaskQuery.builder().sortBy("dueDate").order("desc").build())));
        checkEquals("sort createdAt asc", List.of(1, 2, 3, 4, 5, 6),
                ids(api.listTasks(TaskQuery.builder().sortBy("createdAt").order("asc").build())));
        checkEquals("sort createdAt desc", List.of(6, 5, 4, 3, 2, 1),
                ids(api.listTasks(TaskQuery.builder().sortBy("createdAt").order("desc").build())));
        checkEquals("sortBy/order are case-insensitive", List.of(6, 5, 4, 3, 2, 1),
                ids(api.listTasks(TaskQuery.builder().sortBy("CREATEDAT").order("DESC").build())));

        ApiResponse p1 = api.listTasks(TaskQuery.builder().pageSize(4).page(1).build());
        ApiResponse p2 = api.listTasks(TaskQuery.builder().pageSize(4).page(2).build());
        checkEquals("page 1 has 4 items", List.of(1, 2, 3, 4), ids(p1));
        checkEquals("page 2 has the rest", List.of(5, 6), ids(p2));
        checkEquals("totalItems", 6, ((Number) body(p1).get("totalItems")).intValue());
        checkEquals("totalPages", 2, ((Number) body(p1).get("totalPages")).intValue());
        ApiResponse beyond = api.listTasks(TaskQuery.builder().pageSize(4).page(9).build());
        checkEquals("page beyond the last -> 200", 200, beyond.getStatus());
        checkEquals("page beyond the last -> empty", 0, items(beyond).size());
        checkEquals("default page size is 10", 10, ((Number) body(api.listTasks(null)).get("pageSize")).intValue());
        checkEquals("default page is 1", 1, ((Number) body(api.listTasks(null)).get("page")).intValue());

        ApiResponse combo = api.listTasks(TaskQuery.builder()
                .completed(false).priority("HIGH").search("r").sortBy("dueDate").order("desc").pageSize(1).page(2).build());
        // open + HIGH + contains "r" -> tasks 1 ("Write report") and 6 ("Pay rent"); desc by due date -> 1 (12-05), 6 (12-01)
        checkEquals("combined filters + search + sort + paging", List.of(6), ids(combo));
        checkEquals("combined: totalItems", 2, ((Number) body(combo).get("totalItems")).intValue());

        checkEquals("invalid priority -> 400", 400, api.listTasks(TaskQuery.builder().priority("URGENT").build()).getStatus());
        checkEquals("invalid sortBy -> 400", 400, api.listTasks(TaskQuery.builder().sortBy("title").build()).getStatus());
        checkEquals("invalid order -> 400", 400, api.listTasks(TaskQuery.builder().order("sideways").build()).getStatus());
        checkEquals("page 0 -> 400", 400, api.listTasks(TaskQuery.builder().page(0).build()).getStatus());
        checkEquals("negative page -> 400", 400, api.listTasks(TaskQuery.builder().page(-1).build()).getStatus());
        checkEquals("pageSize 0 -> 400", 400, api.listTasks(TaskQuery.builder().pageSize(0).build()).getStatus());
        checkEquals("pageSize 101 -> 400", 400, api.listTasks(TaskQuery.builder().pageSize(101).build()).getStatus());
        checkEquals("huge page does not overflow", 200,
                api.listTasks(TaskQuery.builder().page(Integer.MAX_VALUE).pageSize(100).build()).getStatus());

        ApiResponse byPrio = api.listByPriority("HIGH");
        checkEquals("listByPriority -> 200", 200, byPrio.getStatus());
        checkEquals("listByPriority items", List.of(1, 4, 6), ids(byPrio));
        checkEquals("listByPriority lowercase", 200, api.listByPriority("high").getStatus());
        checkEquals("listByPriority invalid -> 400", 400, api.listByPriority("URGENT").getStatus());
        checkEquals("listByPriority null -> 400", 400, api.listByPriority(null).getStatus());
        checkEquals("listByPriority empty -> 400", 400, api.listByPriority("").getStatus());

        check("empty store + paging is fine", emptyListWorks());
    }

    private static boolean emptyListWorks() {
        REPO.clear();
        ApiResponse r = api.listTasks(TaskQuery.builder().page(3).build());
        return r.getStatus() == 200 && items(r).isEmpty()
                && ((Number) body(r).get("totalPages")).intValue() == 0;
    }

    private static void observer() {
        System.out.println("\n--- Observer ---");
        AuditTrailListener audit = new AuditTrailListener();
        List<String> seen = new ArrayList<>();
        TaskEventListener recorder = (type, task) -> seen.add(type + "#" + task.getId());
        setUp(new RuleBasedTaskParser(), new RuleBasedBreakdownStrategy(), audit, recorder);

        create("A", null, null, "false");
        checkEquals("created event counted", 1, audit.getCount(TaskEvents.CREATED));
        api.updateTask(1, req("A2", "d", "false", null, null));
        checkEquals("updated event counted", 1, audit.getCount(TaskEvents.UPDATED));
        checkEquals("no completed event yet", 0, audit.getCount(TaskEvents.COMPLETED));
        api.updateTask(1, req("A2", "d", "true", null, null));
        checkEquals("completing fires COMPLETED", 1, audit.getCount(TaskEvents.COMPLETED));
        api.updateTask(1, req("A3", "d", "true", null, null));
        checkEquals("already completed does not fire COMPLETED again", 1, audit.getCount(TaskEvents.COMPLETED));
        api.createSubtask(1, req("Sub", "d", "false", null, null));
        api.deleteTask(1);
        checkEquals("deleting parent + subtask fires 2 DELETED", 2, audit.getCount(TaskEvents.DELETED));
        check("listener saw events in order", seen.get(0).equals("TASK_CREATED#1"));

        int before = seen.size();
        service.removeListener(recorder);
        create("B", null, null, "false");
        checkEquals("removed listener gets no more events", before, seen.size());
        checkEquals("remaining listener still notified", 3, audit.getCount(TaskEvents.CREATED));

        api.createTask(req("", "d", "false", null, null), null);
        checkEquals("failed operations fire no events", 3, audit.getCount(TaskEvents.CREATED));

        service.addListener((type, task) -> {
            throw new IllegalStateException("listener bug");
        });
        checkEquals("a faulty listener does not break the service", 201, create("C", null, null, "false").getStatus());
        checkEquals("others are still notified after a faulty one", 4, audit.getCount(TaskEvents.CREATED));

        setUp(new RuleBasedTaskParser(), new RuleBasedBreakdownStrategy(), audit);
        int c = audit.getCount(TaskEvents.CREATED);
        api.createTaskFromText("Call mom tomorrow", null);
        checkEquals("AI creation fires CREATED", c + 1, audit.getCount(TaskEvents.CREATED));
    }

    private static void infrastructure() {
        System.out.println("\n--- Singletons, helpers, JSON ---");
        check("repository is a singleton", InMemoryTaskRepository.getInstance() == InMemoryTaskRepository.getInstance());
        check("idempotency store is a singleton", IdempotencyStore.getInstance() == IdempotencyStore.getInstance());
        REPO.clear();
        Task saved = REPO.save(new Task.Builder("t", "d", false).build());
        checkEquals("repository ids restart at 1 after clear", 1, saved.getId());

        check("leap years", DateUtil.isLeapYear(2024) && !DateUtil.isLeapYear(2100) && DateUtil.isLeapYear(2000));
        check("isValidDate rejects null and letters", !DateUtil.isValidDate(null) && !DateUtil.isValidDate("abcd-ef-gh"));

        try {
            new Task.Builder("", "d", false).build();
            check("Task builder rejects an empty title", false);
        } catch (IllegalStateException e) {
            check("Task builder rejects an empty title", true);
        }
        Task t = new Task.Builder("T", "D", false).priority(null).build();
        checkEquals("null priority falls back to MEDIUM", "MEDIUM", t.getPriority().name());
        Task changed = t.toBuilder().id(9).build();
        check("toBuilder copies instead of mutating", t.getId() == 0 && changed.getId() == 9);

        Map<String, Object> json = SimpleJson.parseObject(
                "{\"a\": [1, 2.5, true, null, \"x\\n\\u0041\"], \"b\": {\"c\": -3}}");
        checkEquals("JSON number/array parsing", 2.5, ((List<?>) json.get("a")).get(1));
        checkEquals("JSON escapes", "x\nA", ((List<?>) json.get("a")).get(4));
        checkEquals("JSON nested object", -3L, ((Map<?, ?>) json.get("b")).get("c"));
        String[] malformed = {"", "{", "{\"a\":}", "[1,2", "{\"a\" 1}", "nope", "{\"a\":1} extra", "\"unterminated"};
        boolean allRejected = true;
        for (String m : malformed) {
            try {
                SimpleJson.parse(m);
                allRejected = false;
            } catch (IllegalArgumentException expected) {
                // good
            }
        }
        check("malformed JSON is always rejected", allRejected);
        checkEquals("JSON writer escapes quotes", "\"a\\\"b\"", SimpleJson.toJson("a\"b"));
    }
}
