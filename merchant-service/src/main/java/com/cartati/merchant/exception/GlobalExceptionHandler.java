package com.cartati.merchant.exception;

import com.cartati.merchant.customer.AccountLockedException;
import com.cartati.merchant.customer.EmailAlreadyUsedException;
import com.cartati.merchant.customer.InvalidCredentialsException;
import com.cartati.merchant.customer.UnauthenticatedException;
import com.cartati.merchant.transaction.IdempotencyConflictException;
import com.cartati.merchant.transaction.InvalidTransactionStateException;
import com.cartati.merchant.transaction.SwitchCallException;
import com.cartati.merchant.transaction.TransactionNotFoundException;

import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Erreurs techniques au format RFC 7807 (ProblemDetail + code), comme le socle et les contrats. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(IdempotencyConflictException.class)
    public ProblemDetail handleIdempotencyConflict(IdempotencyConflictException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Conflit d'idempotence");
        problem.setProperty("code", "IDEMPOTENCY_CONFLICT");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(SwitchCallException.class)
    public ProblemDetail handleSwitchTimeout(SwitchCallException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
        problem.setTitle("Switch injoignable");
        problem.setProperty("code", "SWITCH_UNAVAILABLE");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(TransactionNotFoundException.class)
    public ProblemDetail handleNotFound(TransactionNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Transaction introuvable");
        problem.setProperty("code", "TRANSACTION_NOT_FOUND");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(InvalidTransactionStateException.class)
    public ProblemDetail handleInvalidState(InvalidTransactionStateException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("État de transaction incompatible");
        problem.setProperty("code", "INVALID_STATE");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(EmailAlreadyUsedException.class)
    public ProblemDetail handleEmailUsed(EmailAlreadyUsedException ex) {
        return problem(HttpStatus.CONFLICT, "Compte existant", "EMAIL_ALREADY_USED", ex.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ProblemDetail handleInvalidCredentials(InvalidCredentialsException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Identifiants invalides", "INVALID_CREDENTIALS", ex.getMessage());
    }

    @ExceptionHandler(AccountLockedException.class)
    public ProblemDetail handleLocked(AccountLockedException ex) {
        return problem(HttpStatus.LOCKED, "Compte bloqué", "ACCOUNT_LOCKED", ex.getMessage());
    }

    @ExceptionHandler(UnauthenticatedException.class)
    public ProblemDetail handleUnauthenticated(UnauthenticatedException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Non connecté", "UNAUTHENTICATED", ex.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setProperty("code", code);
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }
}
