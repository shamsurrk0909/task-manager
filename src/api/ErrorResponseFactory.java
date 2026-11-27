package api;

import exception.ApiException;
import exception.FieldIssue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Factory that builds the ONE error shape used by the whole API:
 * {"error": {"code": "...", "message": "...", "details": [{"field": "...", "issue": "..."}]}}.
 * code and message are always strings; details is always a list (possibly empty).
 */
public final class ErrorResponseFactory {
    private ErrorResponseFactory() { }

    public static ApiResponse from(ApiException e) {
        List<Object> details = new ArrayList<>();
        for (FieldIssue issue : e.getDetails()) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("field", issue.getField());
            d.put("issue", issue.getIssue());
            details.add(d);
        }
        return build(e.getStatus(), e.getCode(), e.getMessage(), details);
    }

    /** 500 for anything unexpected. The internal reason is not leaked to the client. */
    public static ApiResponse internalError() {
        return build(500, "INTERNAL_ERROR", "Internal server error", new ArrayList<>());
    }

    private static ApiResponse build(int status, String code, String message, List<Object> details) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", String.valueOf(code));
        error.put("message", String.valueOf(message));
        error.put("details", details);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", error);
        return new ApiResponse(status, body);
    }
}
