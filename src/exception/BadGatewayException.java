package exception;

import java.util.List;

/** 502 - the upstream AI model failed, timed out, or returned output we refuse to trust. */
public class BadGatewayException extends ApiException {
    private static final long serialVersionUID = 1L;

    public BadGatewayException(String message) {
        super(502, "BAD_GATEWAY", message);
    }

    public BadGatewayException(String message, List<FieldIssue> details) {
        super(502, "BAD_GATEWAY", message, details);
    }
}
