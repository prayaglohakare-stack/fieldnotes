package com.fieldnotes.api;

import java.util.Map;
import org.springframework.http.HttpStatus;

public class FieldnotesException extends RuntimeException {

    private final String code;
    private final HttpStatus status;
    private final Map<String, Object> details;

    public FieldnotesException(String code, String message, HttpStatus status) {
        this(code, message, status, Map.of());
    }

    public FieldnotesException(String code, String message, HttpStatus status, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.status = status;
        this.details = details == null ? Map.of() : details;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }

    public Map<String, Object> details() {
        return details;
    }
}
