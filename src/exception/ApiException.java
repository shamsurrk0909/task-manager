package exception;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Base class of every error the API can report. It carries the HTTP-style
 * status, a machine readable error code, a human message and optional
 * per-field details. TaskApi converts it into the one consistent error shape.
 */
public class ApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int status;
    private final String code;
    private final transient List<FieldIssue> details;

    public ApiException(int status, String code, String message) {
        this(status, code, message, null);
    }

    public ApiException(int status, String code, String message, List<FieldIssue> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null
                ? Collections.<FieldIssue>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(details));
    }

    public int getStatus() { return status; }
    public String getCode() { return code; }
    public List<FieldIssue> getDetails() { return details; }
}
