package exception;

/** 422 - the request conflicts with earlier state (e.g. idempotency key reused with a different request). */
public class ConflictException extends ApiException {
    private static final long serialVersionUID = 1L;

    public ConflictException(String message) {
        super(422, "CONFLICT", message);
    }
}
