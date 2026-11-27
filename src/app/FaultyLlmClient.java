package app;

import parser.LlmClient;

import java.io.IOException;

/** Test double that misbehaves in one chosen way, for both task creation and breakdown prompts. */
public class FaultyLlmClient implements LlmClient {
    public enum Fault {
        EMPTY_TITLE, IMPOSSIBLE_DATE, MALFORMED_TEXT, WRONG_TYPE, EMPTY_REPLY, THROWS_IO, THROWS_RUNTIME
    }

    private final Fault fault;
    private int callCount = 0;

    public FaultyLlmClient(Fault fault) {
        this.fault = fault;
    }

    public int getCallCount() { return callCount; }

    @Override
    public String complete(String prompt) throws IOException {
        callCount++;
        boolean breakdown = prompt.contains("break a task into smaller");
        switch (fault) {
            case EMPTY_TITLE:
                return breakdown
                        ? "|a description without a title\nWrite tests|check the edge cases"
                        : "{\"title\": \"\", \"description\": \"Pay the rent\", \"dueDate\": null, \"recurrence\": null}";
            case IMPOSSIBLE_DATE:
                return breakdown
                        ? "Plan|ok\nNo separator on this line"
                        : "{\"title\": \"Pay rent\", \"description\": \"Pay the rent\", \"dueDate\": \"2026-02-30\", \"recurrence\": null}";
            case MALFORMED_TEXT:
                return breakdown
                        ? "Here are some ideas without the required format"
                        : "Sure! I would create a task called pay rent for you.";
            case WRONG_TYPE:
                return breakdown
                        ? "Only a title and no description"
                        : "{\"title\": 42, \"description\": \"Pay the rent\", \"dueDate\": null, \"recurrence\": null}";
            case EMPTY_REPLY:
                return "   ";
            case THROWS_IO:
                throw new IOException("simulated network timeout");
            default:
                throw new IllegalStateException("simulated unexpected failure");
        }
    }
}
