package parser;

/**
 * Factory that decides which strategy the service receives.
 * <ul>
 *   <li>LLM_API_KEY present: the LLM implementation.</li>
 *   <li>Key missing and offline fallback allowed: the rule-based implementation.</li>
 *   <li>Key missing and no fallback: the LLM implementation, whose first call answers 503 (no crash).</li>
 *   <li>Tests pass their own LlmClient (a fake) to the overloads below.</li>
 * </ul>
 */
public final class ParserFactory {
    private ParserFactory() { }

    public static TaskParser createTaskParser(boolean allowOfflineFallback) {
        if (HttpLlmClient.isKeyPresent()) {
            return new LlmTaskParser(new HttpLlmClient());
        }
        return allowOfflineFallback ? new RuleBasedTaskParser() : new LlmTaskParser(new HttpLlmClient(null));
    }

    public static TaskParser createTaskParser(LlmClient client) {
        return new LlmTaskParser(client);
    }

    public static BreakdownStrategy createBreakdownStrategy(boolean allowOfflineFallback) {
        if (HttpLlmClient.isKeyPresent()) {
            return new LlmBreakdownStrategy(new HttpLlmClient());
        }
        return allowOfflineFallback
                ? new RuleBasedBreakdownStrategy()
                : new LlmBreakdownStrategy(new HttpLlmClient(null));
    }

    public static BreakdownStrategy createBreakdownStrategy(LlmClient client) {
        return new LlmBreakdownStrategy(client);
    }
}
