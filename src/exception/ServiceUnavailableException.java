package exception;

/** 503 - a required dependency is not available (e.g. LLM_API_KEY is missing). */
public class ServiceUnavailableException extends ApiException {
    private static final long serialVersionUID = 1L;

    public ServiceUnavailableException(String message) {
        super(503, "SERVICE_UNAVAILABLE", message);
    }
}
