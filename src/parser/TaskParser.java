package parser;

/**
 * Strategy interface: turns free text into a ParsedTask. TaskService does not
 * care whether the implementation calls an LLM or uses simple rules.
 */
public interface TaskParser {
    /**
     * @param text  the user's plain-English request
     * @param today today's date as YYYY-MM-DD, so "next Friday" can be resolved
     * @throws exception.ApiException if the text cannot be turned into a task
     */
    ParsedTask parse(String text, String today);
}
