package com.example.epoch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Turns every failure into an RFC 9457 problem-details response ({@code application/problem+json})
 * and is the single place where rejected requests are logged.
 *
 * <p>Spring's base class already maps its own exceptions (405, 411, 413, 415, ...) to the right
 * status; this class only overrides the messages that would be unclear and adds our own cases.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    static final String BAD_BODY = "request body must be a JSON object with a string field 'date'";
    static final String NOT_FOUND = "no endpoint matches this path";
    static final String INTERNAL = "internal server error";

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(InvalidDateException.class)
    ResponseEntity<Object> handleInvalidDate(InvalidDateException ex, WebRequest request) {
        return problem(ex, HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    /**
     * Last resort: anything unexpected is a 500 whose details stay in the logs, not the response.
     */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("unhandled error", ex);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL);
    }

    // Jackson's own message exposes parser internals; replace it with an actionable one.
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        return problem(ex, status, BAD_BODY, request);
    }

    // Spring's default says "No static resource ...", which is misleading for an API.
    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(
            NoResourceFoundException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        return problem(ex, status, NOT_FOUND, request);
    }

    /**
     * Every exception Spring maps itself, and our 400s, pass through here: 4xx are the client's
     * fault (WARN with the reason), 5xx are ours (ERROR with stack trace).
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex,
            Object body,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("server error: {}", status.value(), ex);
        } else {
            String detail =
                    body instanceof ProblemDetail problem ? problem.getDetail() : ex.getMessage();
            log.warn("request rejected: {} {}", status.value(), detail);
        }
        return super.handleExceptionInternal(ex, body, headers, status, request);
    }

    private ResponseEntity<Object> problem(
            Exception ex, HttpStatusCode status, String detail, WebRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        return handleExceptionInternal(ex, body, new HttpHeaders(), status, request);
    }
}
