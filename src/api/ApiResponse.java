package api;

import parser.SimpleJson;

/**
 * What every TaskApi operation returns: a status code (200, 201, 400, 404, 422,
 * 500, 502, 503) and a JSON-style body (Map / List / String / number / boolean / null).
 * Stand-in for the instructor-supplied ApiResponse.
 */
public final class ApiResponse {
    private final int status;
    private final Object body;

    public ApiResponse(int status, Object body) {
        this.status = status;
        this.body = body;
    }

    public int getStatus() { return status; }
    public Object getBody() { return body; }
    public boolean isSuccess() { return status >= 200 && status < 300; }

    /** Compact JSON of the body. */
    public String toJson() { return SimpleJson.toJson(body); }

    /** Indented JSON of the body, for printing. */
    public String toPrettyJson() { return SimpleJson.toPrettyJson(body); }

    @Override
    public String toString() { return "HTTP " + status + " " + toJson(); }
}
