package parser;

import java.io.IOException;

/**
 * The only thing the parsers need from a language model: send a prompt, get
 * text back. Real calls use {@link HttpLlmClient}; tests plug in fakes.
 */
public interface LlmClient {
    /** @throws IOException on network failure or timeout */
    String complete(String prompt) throws IOException;
}
