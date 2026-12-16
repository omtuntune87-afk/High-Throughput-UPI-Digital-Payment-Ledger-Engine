package com.upiengine.ledger.security;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

import com.upiengine.ledger.common.error.ApiError;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.common.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {
    private final Clock clock;
    private final JsonMapper jsonMapper;

    public RestAuthenticationEntryPoint(Clock clock, JsonMapper jsonMapper) {
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        write(response, request, HttpStatus.UNAUTHORIZED, ErrorCode.AUTHENTICATION_REQUIRED, "Authentication required");
    }

    public void write(HttpServletResponse response, HttpServletRequest request, HttpStatus status,
            ErrorCode code, String message) throws IOException {
        String correlationId = correlationId(request);
        ApiError body = new ApiError(Instant.now(clock), status.value(), status.getReasonPhrase(),
                code.name(), message, request.getRequestURI(), correlationId, List.of());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(CorrelationIdFilter.HEADER_NAME, correlationId);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }

    private String correlationId(HttpServletRequest request) {
        Object attr = request.getAttribute(CorrelationIdFilter.REQUEST_ATTRIBUTE);
        if (attr instanceof String s && !s.isBlank()) {
            return s;
        }
        String mdc = MDC.get(CorrelationIdFilter.MDC_KEY);
        return (mdc == null || mdc.isBlank()) ? "unknown" : mdc;
    }
}
