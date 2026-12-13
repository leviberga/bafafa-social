package com.leviberga.bafafa.discovery.web;

import com.leviberga.bafafa.discovery.application.DiscoveryErrors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class DiscoveryExceptionHandler {

    @ExceptionHandler(DiscoveryErrors.InvalidQuery.class)
    ProblemDetail invalidQuery() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "A busca deve ter pelo menos 2 caracteres.");
    }
}
