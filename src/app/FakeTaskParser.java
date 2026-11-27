package app;

import exception.BadGatewayException;
import parser.ParsedTask;
import parser.TaskParser;

import java.util.HashMap;
import java.util.Map;

/**
 * Mock TaskParser for tests: "for this text, return this ParsedTask".
 * No LLM, no API key, no internet. Unknown text gives a 502 like a failed model call.
 */
public class FakeTaskParser implements TaskParser {
    private final Map<String, ParsedTask> answers = new HashMap<>();
    private int callCount = 0;

    public FakeTaskParser when(String text, ParsedTask result) {
        answers.put(text, result);
        return this;
    }

    public int getCallCount() { return callCount; }

    @Override
    public ParsedTask parse(String text, String today) {
        callCount++;
        ParsedTask result = answers.get(text);
        if (result == null) {
            throw new BadGatewayException("FakeTaskParser has no answer for this text");
        }
        return result;
    }
}
