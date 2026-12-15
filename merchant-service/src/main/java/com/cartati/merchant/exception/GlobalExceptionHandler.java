package com.cartati.merchant.exception;

import com.cartati.merchant.transaction.IdempotencyConflictException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Erreurs techniques au format RFC 7807 (ProblemDetail + code), comme le socle et les contrats. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(IdempotencyConflictException.class)
    ProblemDetail handleIdempotencyConflict(IdempotencyConflictException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Conflit d'idempotence");
        problem.setProperty("code", "IDEMPOTENCY_CONFLICT");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }
}
