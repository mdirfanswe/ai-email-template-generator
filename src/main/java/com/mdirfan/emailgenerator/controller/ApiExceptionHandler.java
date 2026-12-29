package com.mdirfan.emailgenerator.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import com.mdirfan.emailgenerator.client.AIException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalidFields(MethodArgumentNotValidException exception) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error -> {
            String field = "recipientName".equals(error.getField()) ? "recipient_name" : error.getField();
            String message = "NotBlank".equals(error.getCode()) ? "Must not be blank." : "Exceeds the length limit.";
            fields.put(field, message);
        });
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "invalid_request", "Check the request fields.");
        problem.setProperty("field_errors", fields);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail invalidJson() {
        return problem(HttpStatus.BAD_REQUEST, "invalid_json", "Supply a JSON object with string fields.");
    }

    @ExceptionHandler(AIException.class)
    ProblemDetail aiFailure(AIException exception) {
        return switch (exception.reason()) {
            case NOT_CONFIGURED -> problem(HttpStatus.SERVICE_UNAVAILABLE,
                    "ai_not_configured", "The AI provider is unavailable.");
            case UPSTREAM_FAILURE -> problem(HttpStatus.BAD_GATEWAY,
                    "ai_upstream_failure", "The AI provider request failed.");
            case TIMEOUT -> problem(HttpStatus.GATEWAY_TIMEOUT,
                    "ai_timeout", "The AI provider did not respond in time.");
            case INVALID_RESPONSE -> problem(HttpStatus.BAD_GATEWAY,
                    "ai_invalid_response", "The AI provider returned an invalid response.");
        };
    }

    private ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
