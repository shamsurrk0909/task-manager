package exception;

/** 404 - the requested resource does not exist. */
public class NotFoundException extends ApiException {
    private static final long serialVersionUID = 1L;

    public NotFoundException(String message) {
        super(404, "NOT_FOUND", message);
    }
}
