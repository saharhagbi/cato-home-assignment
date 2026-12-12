package com.example.epoch;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an ID (taken from {@code X-Request-ID} when the caller sends a safe one),
 * puts it on every log line of that request via the MDC, echoes it in the response, and writes one
 * access-log line per request.
 */
@Component
class RequestLoggingFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Request-ID";

    // Caller-supplied IDs end up in logs, so only accept short, plain tokens.
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    // Probes are polled every few seconds; logging them would drown real traffic.
    private static final Set<String> PROBE_PATHS = Set.of("/livez", "/readyz");

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        String requestId =
                incoming != null && SAFE_ID.matcher(incoming).matches()
                        ? incoming
                        : UUID.randomUUID().toString();
        MDC.put("requestId", requestId);
        response.setHeader(HEADER, requestId);
        long start = System.nanoTime();
        int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } catch (Throwable t) {
            // Escaped Spring MVC (e.g. failed while writing the response): the container will
            // answer 500, so log it here while the request ID is still in the MDC.
            log.error("unhandled error outside the MVC layer", t);
            throw t;
        } finally {
            long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            log.info("{} {} {} {}ms", request.getMethod(), request.getRequestURI(), status, millis);
            MDC.remove("requestId");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return PROBE_PATHS.contains(request.getRequestURI());
    }
}
