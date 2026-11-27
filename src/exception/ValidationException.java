package exception;

import java.util.ArrayList;
import java.util.List;

/** 400 - the input is invalid. Collects several field issues so one request can report all problems. */
public class ValidationException extends ApiException {
    private static final long serialVersionUID = 1L;

    public ValidationException(List<FieldIssue> issues) {
        super(400, "VALIDATION_ERROR", "Validation failed", issues);
    }

    public ValidationException(String field, String issue) {
        super(400, "VALIDATION_ERROR", "Validation failed", single(field, issue));
    }

    private static List<FieldIssue> single(String field, String issue) {
        List<FieldIssue> list = new ArrayList<>();
        list.add(new FieldIssue(field, issue));
        return list;
    }
}
