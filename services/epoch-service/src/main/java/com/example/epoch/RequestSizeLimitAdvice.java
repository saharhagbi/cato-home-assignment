package com.example.epoch;

import java.lang.reflect.Type;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * Enforces {@code epoch.max-request-bytes} just before a JSON body is read, so an oversized body is
 * never buffered or parsed.
 */
@ControllerAdvice
class RequestSizeLimitAdvice extends RequestBodyAdviceAdapter {

    private final long maxBytes;

    RequestSizeLimitAdvice(@Value("${epoch.max-request-bytes}") long maxBytes) {
        this.maxBytes = maxBytes;
    }

    // Applies to every @RequestBody; the epoch endpoint is the only one.
    @Override
    public boolean supports(
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public HttpInputMessage beforeBodyRead(
            HttpInputMessage message,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        long length = message.getHeaders().getContentLength();
        // A chunked body has no declared length, so the limit could not be enforced up front.
        if (length < 0) {
            throw new ResponseStatusException(
                    HttpStatus.LENGTH_REQUIRED, "Content-Length header is required");
        }
        if (length > maxBytes) {
            throw new ResponseStatusException(
                    HttpStatus.CONTENT_TOO_LARGE, "request body exceeds " + maxBytes + " bytes");
        }
        return message;
    }
}
